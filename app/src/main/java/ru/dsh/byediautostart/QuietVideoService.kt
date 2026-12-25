package ru.dsh.byediautostart

import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.util.Log

/**
 * «Молчать во время видео»: пока идёт видео, уведомления приходят без звука и вибрации — иначе система
 * на каждый звук приглушает ролик. Звонков не касается и от VPN-автоматизации не зависит.
 *
 * Сами уведомления не нужны: их типы отключены в манифесте, содержимое нигде не читается.
 * Доступ требуется системе, чтобы разрешить тишину и показать, какой плеер играет.
 */
class QuietVideoService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private val check = Runnable { apply() }
    private var listening = false
    private var quiet: Boolean? = null
    private var onScreen = false

    private val sound = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = checkSoon()
    }

    private fun audio() = getSystemService(AudioManager::class.java)

    override fun onListenerConnected() {
        instance = this
        quiet = null // после переподключения система подсказку не помнит
        update()
    }

    override fun onListenerDisconnected() = stop()

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun stop() {
        if (instance === this) instance = null
        listen(false)
    }

    /** Переключатель выключен — за звуком не следим совсем. */
    private fun update() {
        listen(Prefs(this).quietVideo)
        if (listening) checkSoon() else setQuiet(false)
    }

    private fun listen(on: Boolean) {
        main.removeCallbacks(check)
        if (on == listening) return
        listening = on
        if (on) audio().registerAudioPlaybackCallback(sound, main) else audio().unregisterAudioPlaybackCallback(sound)
    }

    /** Секунда задержки: плеер меняет состояние чуть позже звука, а между роликами ленты звук прерывается. */
    private fun checkSoon() {
        main.removeCallbacks(check)
        main.postDelayed(check, CHECK_DELAY_MS)
    }

    private fun apply() {
        val playing = try {
            getSystemService(MediaSessionManager::class.java).getActiveSessions(component(this))
                .filter { it.playbackState?.state in ACTIVE }.map { it.packageName }
        } catch (e: SecurityException) { // доступ только что отозвали
            emptyList()
        }
        val media = audio().activePlaybackConfigurations.any { it.audioAttributes.usage in MEDIA }
        // Во время анимации окон не видно: прежнее состояние в силе, проверяем ещё раз.
        val visible = if (media) AppWatcherService.instance?.visiblePackages() else null
        if (visible != null) {
            if (visible.isEmpty()) checkSoon() else onScreen = visible.any { it in VIDEO }
        } else {
            onScreen = false
        }
        setQuiet(videoPlaying(media, onScreen, playing))
    }

    private fun setQuiet(now: Boolean) {
        if (now == quiet) return
        try {
            // Не HINT_HOST_DISABLE_EFFECTS: тот глушит и звонки.
            requestListenerHints(if (now) HINT_HOST_DISABLE_NOTIFICATION_EFFECTS else 0)
            quiet = now
        } catch (e: Exception) {
            Log.w(TAG, "Система не приняла режим тишины", e)
        }
    }

    companion object {
        private const val TAG = "QuietVideoService"
        private const val CHECK_DELAY_MS = 1_000L
        private val ACTIVE = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING)
        private val MEDIA = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN)

        private val VIDEO = setOf(
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go",
            "com.instagram.android",
            "com.google.android.youtube", "app.revanced.android.youtube", "com.vk.vkvideo", "live.vkplay.app",
            "ru.kinopoisk", "ru.ivi.client", "ru.rutube.app", "gpm.tnt_premier", "ru.rt.video.app", "ru.okko.client",
            "com.google.android.videos", "com.hihonor.hnvideoplayer", "org.videolan.vlc",
            "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro", "films.android", "ru.more.play",
        )

        private var instance: QuietVideoService? = null

        fun component(context: Context) = ComponentName(context, QuietVideoService::class.java)

        fun hasAccess(context: Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners",
            ) ?: return false
            return flat.split(':').any { ComponentName.unflattenFromString(it) == component(context) }
        }

        /** Переключатель изменили — применяем сразу. */
        fun reload() {
            instance?.update()
        }

        /**
         * [media] — звучит ли медиа, [onScreen] — видно ли видеоприложение, [playing] — чьи плееры играют.
         * TikTok, Instagram и короткие ролики YouTube о своём плеере не сообщают, поэтому смотрим ещё и на экран.
         */
        fun videoPlaying(media: Boolean, onScreen: Boolean, playing: List<String>): Boolean =
            media && (playing.any { it in VIDEO } || onScreen && playing.isEmpty()) // иначе звучит музыка поверх ленты
    }
}

package ru.dsh.byediautostart

import android.content.Context
import org.json.JSONObject

/** Настройки приложения: что считаем целевыми приложениями и включена ли автоматизация. */
class Prefs(context: Context) {

    private val appContext = context.applicationContext
    private val sp = appContext.getSharedPreferences("byedpi_autostart", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, false)
        set(value) = sp.edit().putBoolean(KEY_ENABLED, value).apply()

    var targets: Set<String>
        get() = (sp.getStringSet(KEY_TARGETS, DEFAULT_TARGETS)?.toSet() ?: DEFAULT_TARGETS) - TargetPackages.BROWSERS
        set(value) = sp.edit().putStringSet(KEY_TARGETS, value - TargetPackages.BROWSERS).apply()

    /** Приложения, для которых запускается выбранный пользовательский VPN. */
    var vpnTargets: Set<String>
        get() = (sp.getStringSet(KEY_VPN_TARGETS, DEFAULT_VPN_TARGETS)?.toSet() ?: DEFAULT_VPN_TARGETS) - TargetPackages.BROWSERS
        set(value) = sp.edit().putStringSet(KEY_VPN_TARGETS, value - TargetPackages.BROWSERS).apply()

    /** Какой список целей относится к текущему режиму. */
    fun targetsForMode(): Set<String> =
        targetsFor(vpnMode, customVpnPackage != null, targets, vpnTargets, browserPackage.takeIf { browserVpn })

    /** Всё, что сейчас идёт через ByeByeDPI: список [list] и браузер, если он действует. Для счётчиков на экранах. */
    fun withBrowser(
        list: Set<String> = targets,
        mode: String = vpnMode,
        customVpn: String? = customVpnPackage,
    ): Set<String> = withBrowser(mode, customVpn != null, list, browserPackage.takeIf { browserVpn })

    /** Включать ByeByeDPI при открытии браузера [browserPackage]. В списки браузеры по-прежнему не попадают. */
    var browserVpn: Boolean
        get() = sp.getBoolean(KEY_BROWSER_VPN, false)
        set(value) = sp.edit().putBoolean(KEY_BROWSER_VPN, value).apply()

    var browserPackage: String?
        get() = sp.getString(KEY_BROWSER_PACKAGE, null)?.takeIf { it in TargetPackages.BROWSERS }
        set(value) = sp.edit().putString(KEY_BROWSER_PACKAGE, value).apply()

    /** Пакет ByeByeDPI, найденный при первом запуске. */
    var byeDpiPackage: String?
        get() = sp.getString(KEY_BYE_DPI_PACKAGE, null)
        set(value) = sp.edit().putString(KEY_BYE_DPI_PACKAGE, value).apply()

    /** Светлая (false) или тёмная (true) тема MagicOS 11. */
    var darkTheme: Boolean
        get() = sp.getBoolean(KEY_DARK_THEME, true)
        set(value) = sp.edit().putBoolean(KEY_DARK_THEME, value).apply()

    /** Оформление: classic — текущий вид, neon — космический неон по референсу. */
    var themeStyle: String
        get() = sp.getString(KEY_THEME_STYLE, "classic")?.takeIf { it == "neon" || it == "classic" } ?: "classic"
        set(value) = sp.edit().putString(KEY_THEME_STYLE, if (value == "neon") "neon" else "classic").apply()

    /** Переливается ли кольцо на главном экране (тема «Неон»). */
    var ringAnimation: Boolean
        get() = sp.getBoolean(KEY_RING_ANIMATION, true)
        set(value) = sp.edit().putBoolean(KEY_RING_ANIMATION, value).apply()

    /** Уведомления без звука и вибрации, пока идёт видео. Нужен доступ к уведомлениям, поэтому по умолчанию выключено. */
    var quietVideo: Boolean
        get() = sp.getBoolean(KEY_QUIET_VIDEO, false)
        set(value) = sp.edit().putBoolean(KEY_QUIET_VIDEO, value).apply()

    /** Убирать рекламу в VK Видео. Нужно разрешение на VPN, поэтому по умолчанию выключено. */
    var vkNoAds: Boolean
        get() = sp.getBoolean(KEY_VK_NO_ADS, false)
        set(value) = sp.edit().putBoolean(KEY_VK_NO_ADS, value).apply()

    /** Нажимать «Пропустить» в рекламе VK Видео. Пока не выбрано — как сам фильтр: выключен у новых, включён у тех, кто им уже пользовался. */
    var vkSkipAds: Boolean
        get() = sp.getBoolean(KEY_VK_SKIP_ADS, vkNoAds)
        set(value) = sp.edit().putBoolean(KEY_VK_SKIP_ADS, value).apply()

    /** Смахивать в VK Видео надпись «Лучше без VPN». Пока не выбрано — как сам фильтр. */
    var vkCloseNote: Boolean
        get() = sp.getBoolean(KEY_VK_CLOSE_NOTE, vkNoAds)
        set(value) = sp.edit().putBoolean(KEY_VK_CLOSE_NOTE, value).apply()

    /** Вести видеосерверы YouTube на рабочий адрес. Меняет стратегию ByeByeDPI, поэтому по умолчанию выключено. */
    var videoFix: Boolean
        get() = sp.getBoolean(KEY_VIDEO_FIX, false)
        set(value) = sp.edit().putBoolean(KEY_VIDEO_FIX, value).apply()

    /** Обычная стратегия ByeByeDPI: её читает StrategyReader с экрана или вписывает пользователь. */
    var videoStrategy: String
        get() = sp.getString(KEY_VIDEO_STRATEGY, "") ?: ""
        set(value) = sp.edit().putString(KEY_VIDEO_STRATEGY, value).apply()

    /** Адрес, на который сейчас ведём видеосерверы; пусто — работает обычная стратегия. */
    var videoIp: String
        get() = sp.getString(KEY_VIDEO_IP, "") ?: ""
        set(value) = sp.edit().putString(KEY_VIDEO_IP, value).apply()

    /** В ByeByeDPI стоит стратегия с нашим адресом, и обычную нужно будет вернуть. */
    var videoRouted: Boolean
        get() = sp.getBoolean(KEY_VIDEO_ROUTED, videoIp.isNotEmpty())
        set(value) = sp.edit().putBoolean(KEY_VIDEO_ROUTED, value).apply()

    /** Работавшие адреса: «сеть адрес|время». */
    var videoSaved: Set<String>
        get() = sp.getStringSet(KEY_VIDEO_SAVED, emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet(KEY_VIDEO_SAVED, value).apply()

    /** С какой занятой подкачки (ГБ) предлагать перезагрузку; 0 — не напоминать. */
    var rebootLimitGb: Int
        get() = sp.getLong(KEY_REBOOT_LIMIT, 0L).toInt().takeIf { it in RebootReminder.LIMITS } ?: 0
        set(value) = sp.edit().putLong(KEY_REBOOT_LIMIT, value.toLong()).apply()

    /** Номер загрузки телефона, к которой относятся срок и «порог достигнут»: после перезагрузки он другой. */
    val rebootBoot: Long get() = sp.getLong(KEY_REBOOT_BOOT, -1L)

    /** Когда проверять память, в миллисекундах с загрузки телефона. */
    val rebootDue: Long get() = sp.getLong(KEY_REBOOT_DUE, 0L)
    val rebootReached: Boolean get() = sp.getBoolean(KEY_REBOOT_REACHED, false)

    fun startReboot(boot: Long, due: Long) =
        sp.edit().putLong(KEY_REBOOT_BOOT, boot).putLong(KEY_REBOOT_DUE, due).putBoolean(KEY_REBOOT_REACHED, false).apply()

    fun saveReboot(due: Long, reached: Boolean) =
        sp.edit().putLong(KEY_REBOOT_DUE, due).putBoolean(KEY_REBOOT_REACHED, reached).apply()

    /** Выбор VPN: auto / byedpi / custom. */
    var vpnMode: String
        get() = sp.getString(KEY_VPN_MODE, VPN_MODE_AUTO) ?: VPN_MODE_AUTO
        set(value) = sp.edit().putString(KEY_VPN_MODE, value).apply()

    /** Пакет VPN, выбранного в настройках (Prizrak/Incy/Happ). */
    var customVpnPackage: String?
        get() = sp.getString(KEY_CUSTOM_VPN, null)
        set(value) = sp.edit().putString(KEY_CUSTOM_VPN, value).apply()

    /** Пауза после ухода из приложения: 15000, 10000, 5000 или 0. */
    var shutdownDelayMs: Long
        get() = sp.getLong(KEY_SHUTDOWN_DELAY, 15_000L)
        set(value) = sp.edit().putLong(KEY_SHUTDOWN_DELAY, value).apply()

    /** Оставлять VPN при погашенном экране. По умолчанию выключаем. */
    var screenOffKeepVpn: Boolean
        get() = sp.getBoolean(KEY_SCREEN_OFF_KEEP, false)
        set(value) = sp.edit().putBoolean(KEY_SCREEN_OFF_KEEP, value).apply()

    /** Индивидуальные задержки после выхода из приложения; -1 = не выключать. */
    var perAppDelays: Map<String, Long>
        get() = try {
            val json = JSONObject(sp.getString(KEY_PER_APP_DELAYS, "{}") ?: "{}")
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, json.optLong(key, 0L))
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }
        set(value) {
            val json = JSONObject()
            value.forEach { (pkg, delay) -> json.put(pkg, delay) }
            sp.edit().putString(KEY_PER_APP_DELAYS, json.toString()).apply()
        }

    /** Расписание включено. */
    var scheduleEnabled: Boolean
        get() = sp.getBoolean(KEY_SCHEDULE_ENABLED, false)
        set(value) = sp.edit().putBoolean(KEY_SCHEDULE_ENABLED, value).apply()

    /** Профиль выбран вручную: до этого переключения (мс) расписание его не меняет; 0 — не выбран. */
    var manualProfileUntil: Long
        get() = sp.getLong(KEY_MANUAL_UNTIL, 0L)
        set(value) = sp.edit().putLong(KEY_MANUAL_UNTIL, value).apply()

    var activeProfileId: String
        get() = sp.getString(KEY_ACTIVE_PROFILE_ID, "main") ?: "main"
        set(value) = sp.edit().putString(KEY_ACTIVE_PROFILE_ID, value).apply()

    var lastAccessibilityPromptVersion: String?
        get() = sp.getString(KEY_A11Y_PROMPT_VERSION, null)
        set(value) = sp.edit().putString(KEY_A11Y_PROMPT_VERSION, value).apply()

    /** Обои телефона как фон приложения. */
    var wallpaperBackground: Boolean
        get() = sp.getBoolean(KEY_WALLPAPER, true)
        set(value) = sp.edit().putBoolean(KEY_WALLPAPER, value).apply()

    /**
     * Прямая ссылка на APK в релизе GitHub для QR. Изменить её в интерфейсе больше нельзя,
     * поэтому сохранённое в 1.31 произвольное значение принимается только как настоящий адрес
     * GitHub: иначе опечатка навсегда ломала бы QR.
     */
    val githubApkUrl: String
        get() {
            val stored = sp.getString(KEY_GITHUB_APK_URL, "") ?: ""
            return if (stored.startsWith("https://") && "github.com" in stored) {
                stored
            } else {
                DEFAULT_GITHUB_APK_URL
            }
        }

    var lastUpdateCheck: Long
        get() = sp.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()

    /** Когда последний раз предлагали установить ByeByeDPI. */
    var lastByeDpiPrompt: Long
        get() = sp.getLong(KEY_LAST_BYE_DPI_PROMPT, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_BYE_DPI_PROMPT, value).apply()

    var downloadedVersion: String?
        get() = sp.getString(KEY_DOWNLOADED_VERSION, null)
        set(value) = sp.edit().putString(KEY_DOWNLOADED_VERSION, value).apply()

    var downloadedPath: String?
        get() = sp.getString(KEY_DOWNLOADED_PATH, null)
        set(value) = sp.edit().putString(KEY_DOWNLOADED_PATH, value).apply()

    /** VPN, который включила автоматизация: «провайдер|номер загрузки телефона|приложение». */
    var ownVpn: String?
        get() = sp.getString(KEY_OWN_VPN, null)
        set(value) = sp.edit().putString(KEY_OWN_VPN, value).apply()

    /** Пауза после ухода из приложения: чтобы YouTube → Instagram не рвали VPN. */
    val graceMs: Long
        get() = shutdownDelayMs

    /** Как часто пробуем поднять упавший VPN. */
    val reconnectMs: Long = 5_000L

    init {
        // Старые режимы prizrak/incy превращаем в пользовательский выбор VPN.
        val mode = sp.getString(KEY_VPN_MODE, VPN_MODE_AUTO)
        if (mode == "prizrak" || mode == "incy") {
            sp.edit()
                .putString(KEY_VPN_MODE, VPN_MODE_CUSTOM)
                .putString(
                    KEY_CUSTOM_VPN,
                    if (mode == "prizrak") PrizrakClient.PACKAGE else IncyClient.PACKAGE,
                )
                .apply()
        }
        // Списки должны быть взаимоисключающими: приоритет у списка ByeByeDPI.
        val overlap = vpnTargets intersect targets
        if (overlap.isNotEmpty()) vpnTargets = vpnTargets - overlap
    }

    /**
     * Начальные списки: новые установки получают Telegram в VPN-списке.
     * Старые установки не меняем — у них остаются их текущие настройки.
     */
    fun initializeDefaults() {
        if (sp.getBoolean(KEY_DEFAULTS_INITIALIZED, false)) return
        val existing = sp.all.isNotEmpty()
        if (existing) {
            if (!sp.contains(KEY_TARGETS)) {
                targets = LEGACY_TARGETS + "org.telegram.messenger"
            }
            if (!sp.contains(KEY_VPN_TARGETS)) {
                vpnTargets = emptySet()
            }
        } else {
            targets = DEFAULT_TARGETS
            vpnTargets = DEFAULT_VPN_TARGETS
        }
        sp.edit().putBoolean(KEY_DEFAULTS_INITIALIZED, true).apply()
    }

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TARGETS = "targets"
        private const val KEY_VPN_TARGETS = "vpn_targets"
        private const val KEY_BYE_DPI_PACKAGE = "byedpi_package"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_THEME_STYLE = "theme_style"
        private const val KEY_RING_ANIMATION = "ring_animation"
        private const val KEY_QUIET_VIDEO = "quiet_video"
        private const val KEY_VK_NO_ADS = "vk_no_ads"
        private const val KEY_VK_SKIP_ADS = "vk_skip_ads"
        private const val KEY_VK_CLOSE_NOTE = "vk_close_note"
        private const val KEY_VIDEO_FIX = "video_fix"
        private const val KEY_VIDEO_STRATEGY = "video_strategy"
        private const val KEY_VIDEO_IP = "video_ip"
        private const val KEY_VIDEO_ROUTED = "video_routed"
        private const val KEY_VIDEO_SAVED = "video_saved"
        private const val KEY_BROWSER_VPN = "browser_vpn"
        private const val KEY_BROWSER_PACKAGE = "browser_package"
        private const val KEY_REBOOT_LIMIT = "reboot_limit_gb"
        private const val KEY_REBOOT_BOOT = "reboot_boot"
        private const val KEY_REBOOT_DUE = "reboot_due"
        private const val KEY_REBOOT_REACHED = "reboot_reached"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        private const val KEY_LAST_BYE_DPI_PROMPT = "last_byedpi_prompt"
        private const val KEY_DOWNLOADED_VERSION = "downloaded_version"
        private const val KEY_DOWNLOADED_PATH = "downloaded_path"
        private const val KEY_DEFAULTS_INITIALIZED = "defaults_initialized"
        private const val KEY_VPN_MODE = "vpn_mode"
        private const val KEY_OWN_VPN = "own_vpn"
        private const val KEY_CUSTOM_VPN = "custom_vpn_package"
        private const val KEY_SHUTDOWN_DELAY = "shutdown_delay_ms"
        private const val KEY_SCREEN_OFF_KEEP = "screen_off_keep_vpn"
        private const val KEY_PER_APP_DELAYS = "per_app_delays"
        private const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        private const val KEY_MANUAL_UNTIL = "manual_profile_until"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_A11Y_PROMPT_VERSION = "a11y_prompt_version"
        private const val KEY_WALLPAPER = "wallpaper_background"
        const val DEFAULT_GITHUB_APK_URL =
            "https://github.com/Bayan1377/ByeDpiAutostart/releases/latest/download/ByeDpiAutostart.apk"
        private const val KEY_GITHUB_APK_URL = "github_apk_url"

        const val VPN_MODE_AUTO = "auto"
        const val VPN_MODE_BYEDPI = "byedpi"
        const val VPN_MODE_CUSTOM = "custom"
        const val DELAY_NEVER = -1L

        internal fun withBrowser(mode: String, hasCustomVpn: Boolean, targets: Set<String>, browser: String?): Set<String> =
            if (browser == null || mode == VPN_MODE_CUSTOM && hasCustomVpn) targets else targets + browser

        /** [browser] — выбранный браузер: он идёт через ByeByeDPI, поэтому в режиме «Свой VPN» не действует. */
        internal fun targetsFor(
            mode: String,
            hasCustomVpn: Boolean,
            targets: Set<String>,
            vpnTargets: Set<String>,
            browser: String?,
        ): Set<String> {
            val byeDpi = withBrowser(mode, hasCustomVpn, targets, browser)
            return when (mode) {
                VPN_MODE_CUSTOM -> if (hasCustomVpn) vpnTargets else byeDpi
                // «Авто» — все приложения из обоих списков: для каждого выбирается свой VPN.
                VPN_MODE_AUTO -> byeDpi + vpnTargets
                else -> byeDpi
            }
        }

        private val LEGACY_TARGETS: Set<String> = setOf(
            "com.google.android.youtube",
            "com.instagram.android",
        )

        private val TELEGRAM_PACKAGES: Set<String> = TargetPackages.TELEGRAM.toSet()

        val DEFAULT_TARGETS: Set<String> = LEGACY_TARGETS
        val DEFAULT_VPN_TARGETS: Set<String> = TELEGRAM_PACKAGES
    }
}

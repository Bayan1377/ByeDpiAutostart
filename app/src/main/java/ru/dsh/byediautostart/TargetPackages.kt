package ru.dsh.byediautostart

import android.content.Context

/** Пакеты целевых приложений, для которых есть особые правила. */
object TargetPackages {

    val TELEGRAM: Set<String> = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "com.telegram.messenger",
    )

    fun isTelegram(pkg: String): Boolean = pkg in TELEGRAM

    /** Установлен ли пакет на устройстве (для честных счётчиков без невидимых вариантов). */
    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }

    /** Отключённое в настройках телефона приложение открыть нельзя, поэтому в счёт оно не идёт. */
    private fun isUsable(context: Context, pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (_: Exception) {
        false
    }

    fun installed(context: Context, packages: Set<String>): Set<String> =
        packages.filterTo(linkedSetOf()) { isUsable(context, it) }

    fun installedCount(context: Context, packages: Set<String>): Int =
        packages.count { isUsable(context, it) }

    /**
     * Браузеры не попадают в списки приложений: открытие браузера должно выключать VPN,
     * а не запускать его. Это защищает и от старых настроек, где браузер был отмечен.
     * Исключение — один браузер, выбранный в настройках ([Prefs.browserVpn]).
     */
    val BROWSERS: Set<String> = setOf(
        "com.yandex.browser",
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.sec.android.app.sbrowser",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.brave.browser",
        "com.duckduckgo.mobile.android",
        "com.hihonor.browserhomepage",
    )
}

package ru.dsh.byediautostart

import android.content.Context
import android.content.pm.PackageManager

/** VPN-приложения, которые умеют управляться без открытия интерфейса. */
object VpnAppRegistry {

    enum class Kind { PRIZRAK, INCY, HAPP, HAPP_PLUS }

    data class App(
        val packageName: String,
        val label: String,
        val kind: Kind,
        val installed: Boolean = true,
        /** Репозиторий GitHub с APK; null — автор выкладывает его только на своём сайте. */
        val repo: String? = null,
    )

    private const val PRIZRAK_REPO = "legiz-ru/Prizrak-Box"
    private const val INCY_REPO = "INCY-DEV/incy-platforms"
    private const val HAPP_REPO = "Happ-proxy/happ-android"
    const val HAPP_PLUS_URL = "https://happ.living/plus/download"

    /** Все поддерживаемые VPN, включая неустановленные — их можно скачать. */
    fun supported(context: Context): List<App> {
        val result = mutableListOf<App>()
        addApp(context, result, PrizrakClient.PACKAGE, "Призрак Box", Kind.PRIZRAK, PRIZRAK_REPO)
        addApp(context, result, IncyClient.PACKAGE, "INCY", Kind.INCY, INCY_REPO)
        HappClient.findPackage(context)?.let { pkg ->
            result += App(pkg, label(context, pkg), Kind.HAPP, repo = HAPP_REPO)
        } ?: run {
            result += App("su.happ.proxyutility", "Happ", Kind.HAPP, installed = false, repo = HAPP_REPO)
        }
        if (HappPlusClient.isInstalled(context)) {
            result += App(
                HappPlusClient.PACKAGE,
                label(context, HappPlusClient.PACKAGE),
                Kind.HAPP_PLUS,
            )
        } else {
            result += App(
                HappPlusClient.PACKAGE,
                "Happ Plus",
                Kind.HAPP_PLUS,
                installed = false,
            )
        }
        return result.distinctBy { it.packageName }
    }

    fun installed(context: Context): List<App> = supported(context).filter { it.installed }

    fun find(context: Context, packageName: String?): App? {
        if (packageName.isNullOrBlank()) return null
        return installed(context).firstOrNull { it.packageName == packageName }
    }

    private fun addApp(
        context: Context,
        out: MutableList<App>,
        pkg: String,
        fallbackLabel: String,
        kind: Kind,
        repo: String,
    ) {
        try {
            context.packageManager.getPackageInfo(pkg, 0)
            out += App(pkg, label(context, pkg), kind, repo = repo)
        } catch (e: PackageManager.NameNotFoundException) {
            out += App(pkg, fallbackLabel, kind, installed = false, repo = repo)
        }
    }

    private fun label(context: Context, pkg: String): String = try {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        pkg
    }
}

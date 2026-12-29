package ru.dsh.byediautostart

import android.content.Context
import android.content.pm.PackageManager
import ru.dsh.byediautostart.AutomationController.Provider

/** VPN-приложения, которые умеют управляться без открытия интерфейса. */
object VpnAppRegistry {

    data class App(
        val packageName: String,
        val label: String,
        val provider: Provider,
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
        addApp(context, result, PrizrakClient.PACKAGE, "Призрак Box", Provider.PRIZRAK, PRIZRAK_REPO)
        addApp(context, result, IncyClient.PACKAGE, "INCY", Provider.INCY, INCY_REPO)
        HappClient.findPackage(context)?.let { pkg ->
            result += App(pkg, label(context, pkg), Provider.HAPP, repo = HAPP_REPO)
        } ?: run {
            result += App("su.happ.proxyutility", "Happ", Provider.HAPP, installed = false, repo = HAPP_REPO)
        }
        if (HappPlusClient.isInstalled(context)) {
            result += App(
                HappPlusClient.PACKAGE,
                label(context, HappPlusClient.PACKAGE),
                Provider.HAPP_PLUS,
            )
        } else {
            result += App(
                HappPlusClient.PACKAGE,
                "Happ Plus",
                Provider.HAPP_PLUS,
                installed = false,
            )
        }
        Provider.entries.forEach { provider ->
            provider.extra?.let { addApp(context, result, it.packageName, provider.title, provider, it.repo) }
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
        provider: Provider,
        repo: String,
    ) {
        try {
            context.packageManager.getPackageInfo(pkg, 0)
            out += App(pkg, label(context, pkg), provider, repo = repo)
        } catch (e: PackageManager.NameNotFoundException) {
            out += App(pkg, fallbackLabel, provider, installed = false, repo = repo)
        }
    }

    private fun label(context: Context, pkg: String): String = try {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        pkg
    }
}

package ru.dsh.byediautostart

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** Раздел настроек: свой VPN, экран, оформление, резервная копия, обновление и «О приложении». */
class SettingsActivity : BaseScreenActivity() {
    override val screenTitle: String get() = getString(R.string.settings_title)
    override val navItem = R.id.nav_settings
    override val screenIcon = R.drawable.ic_settings

    private lateinit var prefs: Prefs
    private var updating = false
    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                val count = BackupManager.exportTo(this, uri)
                Toast.makeText(this, "Резервная копия сохранена ($count параметров)", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Не удалось сохранить: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val count = BackupManager.importFrom(this, uri)
                Toast.makeText(this, "Импортировано ($count параметров). Настройки применены.", Toast.LENGTH_LONG).show()
                recreate()
            } catch (e: Exception) {
                Toast.makeText(this, "Не удалось импортировать: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onScreenReady() {
        prefs = Prefs(this)
    }

    override fun refresh() {
        contentView.removeAllViews()
        val (left, right) = columns()
        buildDelaySection(left)
        buildScreenSection(left)
        buildVpnSection(left)
        buildBrowserSection(left)
        buildVideoSection(left)
        buildDataSection(left)
        buildRebootSection(right)
        // «Как начать» всегда доступна в настройках, независимо от состояния автоматизации и разрешений.
        val howTo = addCard("Как начать", right)
        hint(getString(R.string.hint_body), howTo)
        buildAppearanceSection(right)
        addRowCard(
            R.drawable.ic_refresh,
            getString(R.string.action_app_update),
            getString(R.string.settings_about_version, appVersion()),
            right,
        ) { AppUpdateChecker.checkNow(this) }
        addRowCard(R.drawable.ic_apps, getString(R.string.settings_share_title), "QR-код со ссылкой на приложение", right) {
            ToolsActions.showQrShare(this)
        }
        val setup = addCard(getString(R.string.byedpi_setup_title), right)
        hint(getString(R.string.byedpi_setup_text), setup)
        addButton(setup, getString(R.string.byedpi_open)) { ToolsActions.openByeDpi(this) }
    }

    override fun onPause() {
        super.onPause()
        ProfileStore.syncCurrent(this, prefs)
    }

    /** Общая задержка активного профиля; у остальных профилей она меняется в их редакторе. */
    private fun buildDelaySection(parent: LinearLayout) {
        val body = addCard("Когда выключать VPN", parent)
        hint("После выхода из приложения. Для профиля «${ProfileStore.activeName(this, prefs)}».", body)
        delayChoices(body, prefs.shutdownDelayMs) { ms ->
            prefs.shutdownDelayMs = ms
            ProfileStore.syncCurrent(this, prefs)
            AutomationController.reloadSettings()
            refresh()
        }
    }

    private fun buildScreenSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.settings_screen_title), parent)
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.settings_screen_keep)
            isChecked = prefs.screenOffKeepVpn
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked ->
                prefs.screenOffKeepVpn = checked
                AutomationController.reloadSettings()
            }
        })
        hint("Если выключено, VPN гаснет сразу при блокировке или сне.", body)
    }

    private fun buildRebootSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.reboot_title), parent)
        val limits = RebootReminder.LIMITS
        choices(body, limits.map { if (it == 0) "Нет" else "$it ГБ" }, limits.indexOf(prefs.rebootLimitGb)) {
            RebootReminder.setLimit(this, limits[it])
            refresh()
        }
        val used = RebootReminder.usedGb()
        val now = if (used == null) getString(R.string.reboot_unknown) else getString(R.string.reboot_used, RebootReminder.gb(used))
        val next = if (prefs.rebootLimitGb == 0) "" else " " + getString(R.string.reboot_next, RebootReminder.date(prefs.rebootDue))
        hint(now + next, body)
        hint(getString(R.string.reboot_hint), body)
        if (intent.getBooleanExtra(EXTRA_REBOOT, false)) {
            // Пришли из уведомления: на узком экране карточка ниже края. Один раз, дальше не прокручиваем.
            intent.removeExtra(EXTRA_REBOOT)
            body.post { body.requestRectangleOnScreen(Rect(0, 0, body.width, body.height), true) }
        }
    }

    private fun buildDataSection(parent: LinearLayout) {
        val body = addCard("Резервная копия", parent)
        hint("Настройки, профили, расписание, история и виджеты. Службу доступности после импорта включите вручную.", body)
        addRow(
            body,
            button("Экспорт") {
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.getDefault()).format(java.util.Date())
                ProfileStore.syncCurrent(this, prefs)
                try {
                    exportBackup.launch("ByeDpiAutostart-backup-$stamp.json")
                } catch (e: Exception) {
                    Toast.makeText(this, "Не удалось открыть выбор файла", Toast.LENGTH_LONG).show()
                }
            },
            button("Импорт") {
                try {
                    importBackup.launch(arrayOf("application/json", "text/plain"))
                } catch (e: Exception) {
                    Toast.makeText(this, "Не удалось открыть выбор файла", Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    private fun buildVpnSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.settings_vpn_title), parent)
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val apps = VpnAppRegistry.supported(this)
        val byPackage = apps.associateBy { it.packageName }
        val noneId = View.generateViewId()
        val none = radio(getString(R.string.settings_vpn_none), noneId, null)
        group.addView(none)

        var selectedId = noneId
        for (app in apps) {
            val id = View.generateViewId()
            val title = if (app.installed) {
                app.label
            } else {
                getString(R.string.settings_vpn_not_installed, app.label)
            }
            val item = radio(title, id, app.packageName)
            group.addView(item)
            if (app.installed && app.packageName == prefs.customVpnPackage) selectedId = id
        }
        hint(getString(R.string.settings_vpn_hint), body)
        if (apps.none { it.installed }) {
            hint(getString(R.string.settings_vpn_download_hint), body)
        }

        var currentId = selectedId
        updating = true
        group.check(selectedId)
        updating = false
        group.setOnCheckedChangeListener { _, id ->
            if (updating) return@setOnCheckedChangeListener
            val button = group.findViewById<RadioButton>(id)
            val pkg = button?.tag as? String
            val app = pkg?.let { byPackage[it] }
            if (app != null && !app.installed) {
                updating = true
                group.check(currentId)
                updating = false
                showVpnDownloadDialog(app)
                return@setOnCheckedChangeListener
            }
            currentId = id
            prefs.customVpnPackage = pkg
            // Режим выбирают на главном экране; здесь его меняем, только если пришли оттуда по кнопке «Свой».
            if (pkg == null && prefs.vpnMode == Prefs.VPN_MODE_CUSTOM) prefs.vpnMode = Prefs.VPN_MODE_AUTO
            if (pkg != null && intent.getBooleanExtra(EXTRA_PICK_VPN, false)) prefs.vpnMode = Prefs.VPN_MODE_CUSTOM
            AutomationController.reloadMode()
            // Режим мог смениться, а от него зависит карточка «Замедленные сайты».
            group.post { if (!isDestroyed) refresh() }
        }
        body.addView(group)
    }

    /** Сайты, которые провайдер замедляет: ByeByeDPI включается при открытии выбранного браузера. */
    private fun buildBrowserSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.browser_title), parent)
        val browsers = TargetPackages.BROWSERS
            .filter { packageManager.getLaunchIntentForPackage(it) != null }
            .map { it to appLabel(it) }
            .sortedBy { it.second.lowercase() }
        val chosen = browsers.firstOrNull { it.first == prefs.browserPackage }
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.browser_switch)
            isChecked = prefs.browserVpn && chosen != null
            isEnabled = browsers.isNotEmpty()
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked ->
                if (checked && chosen == null) {
                    isChecked = false
                    askBrowser(browsers)
                    return@setOnCheckedChangeListener
                }
                if (checked == (prefs.browserVpn && chosen != null)) return@setOnCheckedChangeListener
                setBrowser(checked, prefs.browserPackage)
            }
        })
        val on = prefs.browserVpn && chosen != null
        val state = when {
            browsers.isEmpty() -> getString(R.string.browser_state_none)
            prefs.browserVpn && chosen == null -> getString(R.string.browser_state_missing)
            !on -> getString(R.string.browser_state_off)
            prefs.vpnMode == Prefs.VPN_MODE_CUSTOM && prefs.customVpnPackage != null -> getString(
                R.string.browser_state_custom,
                VpnAppRegistry.find(this, prefs.customVpnPackage)?.label ?: getString(R.string.browser_state_own),
            )
            else -> getString(R.string.browser_state_on, chosen?.second)
        }
        hint(state, body)
        if (browsers.isEmpty()) return
        // Без этого шага функция не действует, поэтому он всегда развёрнут.
        hint(getString(R.string.browser_first), body)
        addFoldedHint(getString(R.string.browser_hint), body)
        if (browsers.size > 1 && on) addButton(body, getString(R.string.browser_pick)) { askBrowser(browsers) }
        addButton(body, getString(R.string.byedpi_open)) { ToolsActions.openByeDpi(this) }
    }

    private fun setBrowser(on: Boolean, pkg: String?) {
        prefs.browserPackage = pkg
        prefs.browserVpn = on
        AutomationController.reloadTargets()
        refresh()
    }

    private fun askBrowser(browsers: List<Pair<String, String>>) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.browser_pick)
            .setSingleChoiceItems(
                browsers.map { it.second }.toTypedArray(),
                browsers.indexOfFirst { it.first == prefs.browserPackage },
            ) { dialog, index ->
                dialog.dismiss()
                setBrowser(true, browsers[index].first)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun buildVideoSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.video_title), parent)
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.video_switch)
            isChecked = prefs.videoFix
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked ->
                if (checked && !VideoRoute.isStrategy(prefs.videoStrategy)) {
                    isChecked = false
                    askStrategy(enable = true)
                    return@setOnCheckedChangeListener
                }
                if (checked == prefs.videoFix) return@setOnCheckedChangeListener
                prefs.videoFix = checked
                VideoServers.reload(context)
                refresh()
            }
        })
        val state = when {
            !prefs.videoFix -> R.string.video_state_off
            prefs.videoIp.isEmpty() -> R.string.video_state_waiting
            else -> R.string.video_state_on
        }
        hint(getString(state), body)
        // Пока функция выключена, шаги настройки развёрнуты: они нужны сейчас.
        val first = getString(R.string.video_first)
        if (prefs.videoFix) addFoldedHint(first, body) else hint(first, body)
        addFoldedHint(getString(R.string.video_later), body)
        addFoldedHint(getString(R.string.video_hint), body)
        addButton(body, getString(R.string.video_strategy)) { askStrategy(enable = false) }
        if (!prefs.videoFix) return
        addButton(body, getString(R.string.video_check)) {
            Toast.makeText(this, R.string.video_checking, Toast.LENGTH_SHORT).show()
            VideoServers.checkNow(this) { result ->
                val text = when (result) {
                    VideoServers.Result.OK -> R.string.video_result_ok
                    VideoServers.Result.CHANGED -> R.string.video_result_changed
                    VideoServers.Result.NOTHING_WORKS -> R.string.notif_video_title
                    VideoServers.Result.NOT_RUNNING -> R.string.video_result_not_running
                }
                Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
                if (!isDestroyed) refresh()
            }
        }
    }

    private fun askStrategy(enable: Boolean) {
        val input = EditText(this).apply {
            setText(prefs.videoStrategy)
            hint = "-o1 -a1"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.video_strategy)
            .setMessage(R.string.video_strategy_message)
            .setView(box)
            .setPositiveButton(R.string.video_strategy_save) { _, _ ->
                val value = input.text.toString().trim()
                if (!VideoRoute.isStrategy(value)) {
                    Toast.makeText(this, R.string.video_strategy_wrong, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                prefs.videoStrategy = value
                if (enable) prefs.videoFix = true
                if (prefs.videoFix) VideoServers.reload(this)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showVpnDownloadDialog(app: VpnAppRegistry.App) {
        MaterialAlertDialogBuilder(this)
            .setTitle(app.label)
            .setMessage(
                if (app.repo != null) R.string.settings_vpn_download_message else R.string.settings_vpn_download_site,
            )
            .setPositiveButton(R.string.settings_vpn_download) { _, _ ->
                if (app.repo != null) {
                    AppUpdateDownloader.downloadApp(this, app.label, app.repo)
                    return@setPositiveButton
                }
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(VpnAppRegistry.HAPP_PLUS_URL)))
                } catch (e: Exception) {
                    Toast.makeText(this, R.string.settings_vpn_download_failed, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun buildAppearanceSection(parent: LinearLayout) {
        val body = addCard(getString(R.string.settings_appearance_title), parent)
        hint("Тема оформления", body)
        val themes = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val classic = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Классическая — простые карточки, светлая или тёмная"
            textSize = 15f
            setTextColor(color(R.color.text_primary))
            buttonTintList = ColorStateList.valueOf(accent)
            isChecked = prefs.themeStyle != "neon"
        }
        val neon = RadioButton(this).apply {
            id = View.generateViewId()
            text = "Неон — космический фон и стеклянные карточки"
            textSize = 15f
            setTextColor(color(R.color.text_primary))
            buttonTintList = ColorStateList.valueOf(accent)
            isChecked = prefs.themeStyle == "neon"
        }
        themes.addView(classic)
        themes.addView(neon)
        themes.setOnCheckedChangeListener { _, checkedId ->
            val wanted = if (checkedId == neon.id) "neon" else "classic"
            if (wanted != prefs.themeStyle) {
                prefs.themeStyle = wanted
                ThemeManager.apply(prefs)
                recreate()
            }
        }
        body.addView(themes)
        if (prefs.themeStyle == "neon") {
            hint(
                "Неоновая тема всегда тёмная: космический фон с туманностями и созвездиями, " +
                    "стеклянные карточки с неоновой обводкой, парящая навигация и светящаяся лента.",
                body,
            )
            val animation = MaterialSwitch(this).apply {
                text = getString(R.string.settings_ring_animation)
                isChecked = prefs.ringAnimation
                minHeight = dp(48)
                setTextColor(color(R.color.text_primary))
            }
            animation.setOnCheckedChangeListener { _, checked -> prefs.ringAnimation = checked }
            body.addView(animation)
            hint(getString(R.string.settings_ring_animation_hint), body)
            return
        }
        val dark = MaterialSwitch(this).apply {
            text = getString(R.string.settings_dark_theme)
            isChecked = prefs.darkTheme
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
        }
        dark.setOnCheckedChangeListener { _, checked ->
            if (checked == prefs.darkTheme) return@setOnCheckedChangeListener
            prefs.darkTheme = checked
            ThemeManager.apply(prefs)
            recreate()
        }
        body.addView(dark)

        val wallpaper = MaterialSwitch(this).apply {
            text = getString(R.string.settings_wallpaper)
            isChecked = prefs.wallpaperBackground
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
        }
        wallpaper.setOnCheckedChangeListener { _, checked ->
            prefs.wallpaperBackground = checked
            if (checked && android.os.Build.VERSION.SDK_INT >= 30 &&
                !android.os.Environment.isExternalStorageManager()
            ) {
                Toast.makeText(this, R.string.settings_wallpaper_permission, Toast.LENGTH_LONG).show()
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                } catch (e: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (ignored: Exception) {
                        // останется системный фон
                    }
                }
            }
            recreate()
        }
        body.addView(wallpaper)
    }

    /** Версия установленного пакета — та же, что видит система и магазин. */
    private fun appVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        // Экран настроек не должен падать из-за номера версии.
        "?"
    }

    private fun radio(label: String, id: Int, tag: Any?): RadioButton =
        RadioButton(this).apply {
            this.id = id
            text = label
            this.tag = tag
            setTextColor(color(R.color.text_primary))
            buttonTintList = ColorStateList.valueOf(accent)
        }

    companion object {
        const val EXTRA_REBOOT = "reboot"
        const val EXTRA_PICK_VPN = "pick_vpn"
    }
}

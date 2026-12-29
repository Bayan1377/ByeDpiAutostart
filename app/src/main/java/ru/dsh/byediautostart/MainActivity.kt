package ru.dsh.byediautostart

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator

/** Главный раздел: состояние VPN, автоматизация, выбор VPN, списки приложений и разрешения. */
class MainActivity : BaseScreenActivity() {
    override val screenTitle: String get() = getString(R.string.app_name)
    override val navItem = R.id.nav_home
    override val screenIcon = R.drawable.ic_shield

    private lateinit var prefs: Prefs
    private lateinit var vpnMonitor: VpnMonitor

    private var ribbon: NeonRibbonView? = null
    private var classicRing: View? = null
    private var ringIcon: ImageView? = null
    private var tvVpn: TextView? = null
    private var tvTarget: TextView? = null
    private var tvService: TextView? = null
    private var tvVkState: TextView? = null
    private var tvMemory: TextView? = null
    private var tvMemoryNote: TextView? = null
    private var ringHolder: FrameLayout? = null
    private lateinit var updateBody: LinearLayout
    private lateinit var tvUpdateTitle: TextView
    private lateinit var tvUpdateText: TextView
    private lateinit var progressUpdate: LinearProgressIndicator
    private lateinit var btnUpdate: MaterialButton

    private var shownEnabled: Boolean? = null
    private var shownUpdate: UpdateChecker.UiState? = null
    private var countedTargets: Set<String>? = null
    private var targetCount = 0
    private var memoryAt = 0L
    private var permissionsExpanded = false
    private var dndWarned = false

    private val handler = Handler(Looper.getMainLooper())
    private val statusTicker = object : Runnable {
        override fun run() {
            updateState()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val accessibilityPrompt = Runnable { maybePromptAccessibility() }

    override fun onScreenReady() {
        AutomationController.attach(this)
        prefs = Prefs(this)
        vpnMonitor = VpnMonitor(this)
        UpdateChecker.init(this)
        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        ScheduleManager.applyDue(this)
        UpdateChecker.refreshAfterInstall(this)
        super.onResume()
        AppUpdateChecker.checkIfDue(this)
        UpdateChecker.maybeCheck(this)
        HealthMonitor.onPermissions(this, AppWatcherService.isOperational(this), prefs.enabled)
        ByeDpiInstaller.maybeOffer(this)
        warnIfDoNotDisturb()
        Notifications.clearProblems(this)
        maybePromptAccessibility()
        handler.removeCallbacks(statusTicker)
        handler.post(statusTicker)
    }

    override fun onPause() {
        handler.removeCallbacks(statusTicker)
        handler.removeCallbacks(accessibilityPrompt)
        ProfileStore.syncCurrent(this, prefs)
        super.onPause()
    }

    override fun refresh() {
        contentView.removeAllViews()
        shownEnabled = null
        shownUpdate = null
        countedTargets = null
        memoryAt = 0L
        val (left, right) = columns()
        addRing(left)
        if (!ThemeManager.isNeon(this)) addAutomation(left)
        addQuietVideo(left)
        addVkNoAds(left)
        addUpdateCard(right)
        addVpnChoice(right)
        addRowCard(
            R.drawable.ic_apps,
            "${getString(R.string.pick_apps)}\u00A0·\u00A0${TargetPackages.installedCount(this, prefs.targets)}",
            null,
            right,
        ) { startActivity(Intent(this, AppPickerActivity::class.java)) }
        addRowCard(
            R.drawable.ic_vpn_key,
            "${getString(R.string.pick_vpn_apps)}\u00A0·\u00A0${TargetPackages.installedCount(this, prefs.vpnTargets)}",
            null,
            right,
        ) {
            startActivity(
                Intent(this, AppPickerActivity::class.java)
                    .putExtra(AppPickerActivity.EXTRA_LIST, AppPickerActivity.LIST_VPN),
            )
        }
        addRowCard(R.drawable.ic_bell, getString(R.string.alerts_title), alertsSummary(), right) {
            startActivity(Intent(this, AlertsActivity::class.java))
        }
        addMemory(right)
        val allGranted = addPermissions(right)
        if (!prefs.enabled || !allGranted) {
            hint(getString(R.string.hint_body), addCard("Как начать", left))
        }
        updateState()
    }

    private fun addRing(parent: LinearLayout) {
        val screen = resources.configuration.screenWidthDp
        val available = if (isWide) (screen - RAIL_DP - 32 - COLUMN_GAP_DP) / 2 else screen - 32
        val size = dp(available.coerceAtMost(if (isWide) 340 else 272))
        val holder = FrameLayout(this)
        ringHolder = holder
        if (ThemeManager.isNeon(this)) {
            val r = NeonRibbonView(this).apply {
                // Фон приложения должен просвечивать — не рисуем непрозрачный квадрат под лентой.
                backgroundColorInt = android.graphics.Color.TRANSPARENT
                ribbonCount = 6
                ribbonThicknessScale = 1.75f
                glowBrightness = 1.15f
                stardustCount = 340
                cycleDurationMs = 13000L
            }
            ribbon = r
            holder.addView(r, FrameLayout.LayoutParams(MATCH, MATCH))
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            ringIcon = iconView(R.drawable.ic_shield_neon, accent)
            content.addView(ringIcon, LinearLayout.LayoutParams(dp(42), dp(42)).apply { bottomMargin = dp(6) })
            tvVpn = titleText("").apply {
                textSize = 17f
                gravity = Gravity.CENTER
                maxLines = 2
            }
            content.addView(tvVpn)
            tvTarget = hint("", content).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                textSize = 12f
            }
            holder.addView(content, FrameLayout.LayoutParams(dp(150), MATCH, Gravity.CENTER))
            // В неоновой теме сам круг — большая кнопка включения/выключения автоматизации.
            holder.isClickable = true
            holder.isFocusable = true
            holder.setOnClickListener { toggleAutomation() }
        } else {
            // Классическая тема: обычный векторный круг, без лент и анимации.
            classicRing = View(this).also { v ->
                holder.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
            }
        }
        parent.addView(holder, LinearLayout.LayoutParams(MATCH, size).apply {
            bottomMargin = dp(8)
        })
    }

    private fun addAutomation(parent: LinearLayout) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(titleText(getString(R.string.automation_title)))
        val service = hint("", texts).apply { setPadding(0, 0, 0, 0) }
        tvService = service
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(MaterialSwitch(this).apply {
            contentDescription = getString(R.string.automation_title)
            isChecked = prefs.enabled
            setOnCheckedChangeListener { _, checked ->
                AutomationController.setEnabled(checked)
                updateState()
                if (checked && !AppWatcherService.isOperational(context)) showAccessibilityDialog()
            }
        })
        addCard(null, parent).addView(row)
    }

    private fun addQuietVideo(parent: LinearLayout) {
        val body = addCard(getString(R.string.quiet_video_title), parent)
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.quiet_video_switch)
            isChecked = prefs.quietVideo
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked ->
                prefs.quietVideo = checked
                QuietVideoService.reload()
                if (checked && !QuietVideoService.hasAccess(this@MainActivity)) askNotificationAccess()
                // Перестраиваем карточку, когда переключатель закончит анимацию.
                body.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 300L)
            }
        })
        addFoldedHint(getString(R.string.quiet_video_hint), body)
        if (prefs.quietVideo && !QuietVideoService.hasAccess(this)) {
            hint(getString(R.string.quiet_video_no_access), body)
            addButton(body, getString(R.string.quiet_video_grant)) { openNotificationAccess() }
        }
    }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) setVkNoAds(true)
        refresh()
    }

    private fun addVkNoAds(parent: LinearLayout) {
        if (packageManager.getLaunchIntentForPackage(VkAdFilter.PACKAGE) == null) return
        val body = addCard(getString(R.string.vk_ads_title), parent)
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.vk_ads_switch)
            isChecked = prefs.vkNoAds
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked -> if (checked) askVpnConsent() else setVkNoAds(false) }
        })
        addFoldedHint(getString(R.string.vk_ads_hint), body)
        tvVkState = hint("", body).apply { setTextColor(color(R.color.text_primary)) }
        if (prefs.vkNoAds && VkAdFilterService.noConsent) {
            addButton(body, getString(R.string.quiet_video_grant)) { askVpnConsent() }
        }
    }

    /** Разрешение на VPN Android спрашивает один раз. */
    private fun askVpnConsent() {
        // prepare() отобрал бы VPN у работающего приложения; разрешение тогда проверим при первом включении фильтра.
        val ask = if (vpnMonitor.isVpnUp() && !VkAdFilterService.noConsent) null else VpnService.prepare(this)
        if (ask == null) {
            setVkNoAds(true)
            return
        }
        try {
            vpnConsent.launch(ask)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.vk_ads_no_dialog, Toast.LENGTH_LONG).show()
        }
    }

    private fun setVkNoAds(on: Boolean) {
        prefs.vkNoAds = on
        if (on) VkAdFilterService.noConsent = false
        VkAdFilter.reload(this)
    }

    private fun askNotificationAccess() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.quiet_video_access_title)
            .setMessage(R.string.quiet_video_access_text)
            .setPositiveButton(R.string.action_open_accessibility) { _, _ -> openNotificationAccess() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openNotificationAccess() {
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val own = if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                QuietVideoService.component(this).flattenToString(),
            )
        } else {
            list
        }
        try {
            startActivity(own)
        } catch (e: Exception) {
            try {
                startActivity(list)
            } catch (ignored: Exception) {
                Toast.makeText(this, R.string.quiet_video_no_settings, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun toggleAutomation() {
        val next = !prefs.enabled
        AutomationController.setEnabled(next)
        updateState()
        if (next && !AppWatcherService.isOperational(this)) showAccessibilityDialog()
    }

    private fun addVpnChoice(parent: LinearLayout) {
        val custom = VpnAppRegistry.find(this, prefs.customVpnPackage)
        val card = addCard(getString(R.string.vpn_choice_title), parent)
        hint(vpnChoiceHint().replaceFirstChar { it.uppercase() }, card)
        val modes = listOf(Prefs.VPN_MODE_AUTO, Prefs.VPN_MODE_BYEDPI, Prefs.VPN_MODE_CUSTOM)
        val labels = listOf(
            getString(R.string.vpn_choice_auto),
            getString(R.string.vpn_choice_byedpi),
            custom?.label ?: getString(R.string.vpn_choice_custom),
        )
        val selected = modes.indexOf(prefs.vpnMode).let { if (it == 2 && custom == null) 0 else it.coerceAtLeast(0) }
        choices(card, labels, selected) { index ->
            if (index == 2 && custom == null) {
                openSection(R.id.nav_settings, SettingsActivity.EXTRA_PICK_VPN)
                return@choices
            }
            prefs.vpnMode = modes[index]
            AutomationController.reloadMode()
            refresh()
        }
    }

    private fun vpnChoiceHint(): String {
        val custom = VpnAppRegistry.find(this, prefs.customVpnPackage)
        val vpnTargets = TargetPackages.installed(this, prefs.vpnTargets)
        val vpnCount = vpnTargets.size
        val byedpiTargets = TargetPackages.installed(this, prefs.targets)
        val byedpiCount = byedpiTargets.size
        val singleVpn = vpnTargets.singleOrNull()?.let { appLabel(it) }
        val singleByeDpi = byedpiTargets.singleOrNull()?.let { appLabel(it) }

        return when (prefs.vpnMode) {
            Prefs.VPN_MODE_BYEDPI -> when {
                byedpiCount == 1 -> getString(R.string.vpn_choice_single, singleByeDpi, "ByeByeDPI")
                else -> getString(R.string.vpn_choice_byedpi_count, byedpiCount)
            }

            Prefs.VPN_MODE_CUSTOM -> when {
                custom == null && !prefs.customVpnPackage.isNullOrBlank() ->
                    getString(R.string.vpn_choice_selected_missing)
                custom == null -> getString(R.string.vpn_choice_hint_none)
                vpnCount == 0 -> getString(R.string.vpn_choice_custom_empty, custom.label)
                vpnCount == 1 -> getString(R.string.vpn_choice_single, singleVpn, custom.label)
                else -> getString(R.string.vpn_choice_custom_count, vpnCount, custom.label)
            }

            else -> {
                val parts = mutableListOf<String>()
                val telegramSelected = byedpiTargets.any { TargetPackages.isTelegram(it) }
                if (telegramSelected && PrizrakClient.isInstalled(this)) {
                    parts += getString(R.string.vpn_choice_auto_telegram)
                }
                if (custom == null && !prefs.customVpnPackage.isNullOrBlank()) {
                    parts += getString(R.string.vpn_choice_selected_missing)
                } else if (custom != null && vpnCount == 1) {
                    parts += getString(R.string.vpn_choice_single, singleVpn, custom.label)
                } else if (custom != null && vpnCount > 1) {
                    parts += getString(R.string.vpn_choice_auto_custom, vpnCount, custom.label)
                }
                val byeDpiRest = byedpiTargets.any { !TargetPackages.isTelegram(it) }
                if (byeDpiRest) parts += getString(R.string.vpn_choice_auto_rest)
                when {
                    parts.isNotEmpty() -> parts.joinToString(", ")
                    byedpiCount == 1 -> getString(R.string.vpn_choice_single, singleByeDpi, "ByeByeDPI")
                    else -> getString(R.string.vpn_choice_all_byedpi)
                }
            }
        }
    }

    private fun alertsSummary(): String {
        val unread = AlertLog.unreadCount(this)
        if (unread == 0) return getString(R.string.alerts_none)
        return listOfNotNull(getString(R.string.alerts_new, unread), AlertLog.latest(this)?.title).joinToString(" · ")
    }

    private class Permission(
        val granted: Boolean,
        val state: String,
        val why: Int,
        val action: Int,
        val open: () -> Unit,
    )

    /** Всё выдано — одна строка (нажатие раскрывает список), иначе карточка с недостающим. */
    private fun addPermissions(parent: LinearLayout): Boolean {
        val accessibility = AppWatcherService.isEnabled(this)
        val overlay = Settings.canDrawOverlays(this)
        val battery = isBatteryOptimizationIgnored()
        val notifications = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val byeDpi = ByeDpiClient.findPackage(this)
        prefs.byeDpiPackage = byeDpi
        val all = listOf(
            Permission(
                accessibility,
                getString(if (accessibility) R.string.accessibility_ok else R.string.accessibility_no),
                R.string.permission_accessibility_why, R.string.btn_fix, ::openAccessibilitySettings,
            ),
            Permission(
                overlay,
                getString(if (overlay) R.string.overlay_ok else R.string.overlay_no),
                R.string.permission_overlay_why, R.string.btn_fix, ::openOverlaySettings,
            ),
            Permission(
                battery,
                getString(if (battery) R.string.battery_ok else R.string.battery_no),
                R.string.permission_battery_why, R.string.btn_fix, ::openBatterySettings,
            ),
            Permission(
                byeDpi != null,
                getString(if (byeDpi != null) R.string.byedpi_ok else R.string.byedpi_no),
                R.string.permission_byedpi_why, R.string.btn_install, ::openByeDpi,
            ),
            Permission(
                notifications,
                getString(if (notifications) R.string.notifications_ok else R.string.notifications_no),
                R.string.permission_notifications_why, R.string.btn_fix, ::openNotificationSettings,
            ),
        )
        val missing = all.filterNot { it.granted }
        if (missing.isEmpty()) {
            addRowCard(R.drawable.ic_check_circle, "Все разрешения выданы", null, parent, color(R.color.ok)) {
                permissionsExpanded = !permissionsExpanded
                refresh()
            }
            if (!permissionsExpanded) return true
        }
        val warn = color(R.color.warn)
        val card = addCard(
            if (missing.isEmpty()) getString(R.string.permissions_title) else "Нужны разрешения: ${missing.size}",
            parent,
            if (missing.isEmpty()) null else warn,
        )
        missing.ifEmpty { all }.forEach { p ->
            hint(p.state, card).apply {
                setTextColor(if (p.granted) color(R.color.text_primary) else warn)
                textSize = 15f
                setPadding(0, dp(10), 0, 0)
            }
            if (!p.granted) hint(getString(p.why), card)
            val button = addButton(card, getString(if (p.granted) R.string.btn_byedpi else p.action), p.open)
            if (!p.granted) button.asMain()
        }
        return missing.isEmpty()
    }

    private fun openNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /** Сколько занято подкачки — то же число, что в «Настройках» и в напоминании о перезагрузке. */
    private fun addMemory(parent: LinearLayout) {
        val texts = addRowCard(R.drawable.ic_memory, "", "", parent) {
            openSection(R.id.nav_settings, SettingsActivity.EXTRA_REBOOT)
        }
        tvMemory = texts.getChildAt(0) as TextView
        tvMemoryNote = texts.getChildAt(1) as TextView
    }

    private fun updateMemory() {
        val now = SystemClock.elapsedRealtime()
        if (memoryAt != 0L && now - memoryAt < MEMORY_MS) return
        memoryAt = now
        val used = RebootReminder.usedGb()
        val next = RebootReminder.date(prefs.rebootDue)
        tvMemory?.setTextIfChanged(RebootReminder.usedTitle(used))
        tvMemoryNote?.setTextIfChanged(RebootReminder.summary(used, prefs.rebootLimitGb, prefs.rebootReached, next))
    }

    /** Экран обновляется раз в секунду: одинаковый текст заново не раскладываем. */
    private fun TextView.setTextIfChanged(value: String) {
        if (text.toString() != value) text = value
    }

    private fun updateState() {
        val up = vpnMonitor.isVpnUp()
        AutomationState.vpnUp = up
        val enabled = prefs.enabled
        if (enabled != shownEnabled) {
            shownEnabled = enabled
            if (ThemeManager.isNeon(this)) {
                ribbon?.isActive = enabled
                ribbon?.contentDescription = if (enabled) {
                    "Автоматизация включена — лента светится"
                } else {
                    "Автоматизация выключена — лента не светится"
                }
            } else {
                classicRing?.let { v ->
                    v.background = RingDrawable(
                        from = if (enabled) accent else color(R.color.card_stroke),
                        to = if (enabled) ThemeManager.ringEndColor(this) else color(R.color.card_stroke),
                        stroke = dp(12).toFloat(),
                        inset = dp(18).toFloat(),
                        glow = if (enabled && prefs.darkTheme) dp(16).toFloat() else 0f,
                    )
                    v.contentDescription = if (enabled) "Автоматизация включена" else "Автоматизация выключена"
                }
            }
        }
        val targets = prefs.targetsForMode()
        if (targets != countedTargets) {
            countedTargets = targets.toSet()
            targetCount = TargetPackages.installedCount(this, targets)
        }
        val serviceText = when {
            !enabled -> "Выключена"
            AutomationState.watchdogRunning -> "Служба работает · $targetCount прил."
            else -> "Служба спит · $targetCount прил."
        }
        if (tvVpn != null) {
            tvVpn?.setTextIfChanged(if (enabled) "Автоматизация включена" else "Автоматизация выключена")
            tvTarget?.setTextIfChanged(if (enabled) serviceText.replace(" · ", "\n") else "Нажмите, чтобы включить")
            tvTarget?.setTextColor(if (enabled) accent else color(R.color.text_secondary))
            ringIcon?.imageTintList = if (enabled) null else ColorStateList.valueOf(color(R.color.text_secondary))
            ringHolder?.contentDescription = if (enabled) {
                "Автоматизация включена, $serviceText. Нажмите, чтобы выключить"
            } else {
                "Автоматизация выключена. Нажмите, чтобы включить"
            }
        }
        tvService?.setTextIfChanged(serviceText)
        tvVkState?.isVisible = prefs.vkNoAds
        tvVkState?.setTextIfChanged(getString(VkAdFilter.status(this, up)))
        updateMemory()
        val update = UpdateChecker.state
        if (update != shownUpdate) {
            shownUpdate = update
            renderUpdate(update)
        }
    }

    private fun addUpdateCard(parent: LinearLayout) {
        updateBody = addCard(null, parent)
        tvUpdateTitle = titleText("")
        updateBody.addView(tvUpdateTitle)
        tvUpdateText = hint("", updateBody)
        progressUpdate = LinearProgressIndicator(this)
        updateBody.addView(progressUpdate, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        btnUpdate = addButton(updateBody, "") {}.asMain()
    }

    private fun renderUpdate(state: UpdateChecker.UiState) {
        (updateBody.parent as View).isVisible = state.status != UpdateChecker.Status.IDLE
        val checking = state.status == UpdateChecker.Status.CHECKING
        val downloading = state.status == UpdateChecker.Status.DOWNLOADING
        progressUpdate.isVisible = checking || downloading
        btnUpdate.isVisible = !checking && !downloading

        when (state.status) {
            UpdateChecker.Status.CHECKING -> {
                tvUpdateTitle.setText(R.string.update_checking_title)
                tvUpdateText.setText(R.string.update_checking_text)
                setIndeterminate(true)
            }

            UpdateChecker.Status.DOWNLOADING -> {
                tvUpdateTitle.text = getString(R.string.update_downloading_title, state.version)
                tvUpdateText.text = getString(R.string.update_downloading_text, state.progress)
                setIndeterminate(false)
                progressUpdate.progress = state.progress
            }

            UpdateChecker.Status.READY -> {
                tvUpdateTitle.setText(R.string.update_ready_title)
                tvUpdateText.text = getString(R.string.update_ready_text, state.version)
                btnUpdate.setText(R.string.btn_update_install)
                btnUpdate.setOnClickListener { UpdateChecker.install(this) }
            }

            UpdateChecker.Status.NEED_PERMISSION -> {
                tvUpdateTitle.setText(R.string.update_permission_title)
                tvUpdateText.setText(R.string.update_permission_text)
                btnUpdate.setText(R.string.btn_update_allow)
                btnUpdate.setOnClickListener { UpdateChecker.install(this) }
            }

            UpdateChecker.Status.ERROR -> {
                tvUpdateTitle.setText(R.string.update_error_title)
                tvUpdateText.text = getString(R.string.update_error_text, state.message)
                btnUpdate.setText(R.string.btn_update_retry)
                btnUpdate.setOnClickListener { UpdateChecker.retry(this) }
            }

            UpdateChecker.Status.IDLE -> Unit
        }
    }

    /** Material запрещает включать бесконечный режим у видимого индикатора. */
    private fun setIndeterminate(value: Boolean) {
        if (progressUpdate.isIndeterminate == value) return
        progressUpdate.isVisible = false
        progressUpdate.isIndeterminate = value
        progressUpdate.isVisible = true
    }

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.toast_settings_missing, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openByeDpi() = ToolsActions.openByeDpi(this)

    private fun showAccessibilityDialog() {
        prefs.lastAccessibilityPromptVersion = appVersionName()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_accessibility_title)
            .setMessage(R.string.dialog_accessibility_text)
            .setPositiveButton(R.string.dialog_open) { _, _ -> openAccessibilitySettings() }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** После обновления APK Honor сбрасывает службу — сразу объясняем, что включить заново. */
    private fun maybePromptAccessibility() {
        if (!prefs.enabled || AppWatcherService.isOperational(this)) return
        val version = appVersionName()
        if (prefs.lastAccessibilityPromptVersion == version) return
        if (HealthMonitor.isServiceConnecting(this)) {
            handler.removeCallbacks(accessibilityPrompt)
            handler.postDelayed(accessibilityPrompt, HealthMonitor.STARTUP_MS)
            return
        }
        showAccessibilityDialog()
    }

    private fun warnIfDoNotDisturb() {
        if (!prefs.enabled || dndWarned) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) return
        dndWarned = true
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dnd_title)
            .setMessage(R.string.dnd_text)
            .setPositiveButton(R.string.dnd_settings) { _, _ ->
                try {
                    startActivity(Intent("android.settings.ZEN_MODE_SETTINGS"))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            }
            .setNegativeButton(R.string.dnd_ok, null)
            .show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty().ifBlank { "?" }
    } catch (e: Exception) {
        "?"
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 100
        /** Как часто перечитывать занятую память. */
        const val MEMORY_MS = 10_000L
    }
}

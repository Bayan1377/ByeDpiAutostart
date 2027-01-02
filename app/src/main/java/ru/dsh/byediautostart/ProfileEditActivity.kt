package ru.dsh.byediautostart

import android.content.Intent
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ProfileEditActivity : BaseScreenActivity() {
    override val screenTitle: String = "Профиль"
    private lateinit var prefs: Prefs
    private var profileId: String? = null
    private var profile: AutomationProfile? = null
    private var changed = false

    override fun onScreenReady() {
        prefs = Prefs(this)
        profileId = intent?.getStringExtra(EXTRA_PROFILE_ID)
        profile = profileId?.let { ProfileStore.get(this, prefs, it) }
        if (profile == null) {
            finish()
        }
    }

    /** Списки приложений меняет соседний экран, поэтому при возврате читаем профиль заново. */
    override fun onResume() {
        profile = profileId?.let { ProfileStore.get(this, prefs, it) }
        super.onResume()
        if (profile == null) finish()
    }

    override fun onPause() {
        super.onPause()
        save(silent = true)
    }

    override fun refresh() {
        if (!::prefs.isInitialized) return
        val p = profile ?: return
        contentView.removeAllViews()
        contentView.addView(EditText(this).apply {
            hint = "Название профиля"
            setTextColor(color(R.color.text_primary))
            setText(p.name)
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    p.name = s?.toString().orEmpty().trim().ifBlank { "Профиль" }
                    changed = true
                }
            })
        })

        val lists = addCard("Списки приложений")
        addRow(
            lists,
            button("ByeByeDPI: ${TargetPackages.installedCount(this, prefs.withBrowser(p.targets, p.vpnMode, p.customVpnPackage))}") { openPicker(p.id, false) },
            button("VPN: ${TargetPackages.installedCount(this, p.vpnTargets)}") { openPicker(p.id, true) },
        )
        hint("ByeByeDPI — приложения, для которых запускается ByeByeDPI. VPN — приложения, для которых запускается выбранный «Свой VPN». В режиме «Авто» используются оба списка.", lists)
        TargetPackages.installed(this, prefs.withBrowser(p.targets, p.vpnMode, p.customVpnPackage) - p.targets)
            .firstOrNull()
            ?.let { hint(getString(R.string.pick_apps_browser, appLabel(it)), lists) }

        val vpnCard = addCard("Режим VPN")
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = mutableListOf<Triple<String, String?, String>>()
        options += Triple(Prefs.VPN_MODE_AUTO, null, "Авто — свой VPN для каждого списка")
        options += Triple(Prefs.VPN_MODE_BYEDPI, null, "Только ByeByeDPI")
        VpnAppRegistry.installed(this).forEach { app ->
            options += Triple(Prefs.VPN_MODE_CUSTOM, app.packageName, "Только ${app.label}")
        }
        options.forEach { (mode, pkg, label) ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                tag = mode to pkg
                isChecked = p.vpnMode == mode && (mode != Prefs.VPN_MODE_CUSTOM || p.customVpnPackage == pkg)
                buttonTintList = ColorStateList.valueOf(ThemeManager.accentColor(this@ProfileEditActivity))
                setOnClickListener {
                    p.vpnMode = mode
                    // «Авто» тоже пользуется выбранным VPN: его не стираем.
                    if (mode == Prefs.VPN_MODE_CUSTOM) p.customVpnPackage = pkg
                    changed = true
                    save()
                    // От режима зависит, считается ли браузер.
                    group.post { if (!isDestroyed) refresh() }
                }
            }
            group.addView(rb)
        }
        vpnCard.addView(group)

        val delayCard = addCard("Общая задержка после выхода")
        delayChoices(delayCard, p.shutdownDelayMs) { ms ->
            p.shutdownDelayMs = ms
            changed = true
            save(reloadFull = false)
            refresh()
        }
        hint("Эта задержка — только после выхода из приложения. При блокировке экрана VPN выключается сразу, если в настройках не выбрано «Оставить VPN включённым».", delayCard)

        val perCard = addCard("Индивидуальные задержки")
        val allTargets = (p.targets + p.vpnTargets).toList()
        if (allTargets.isEmpty()) hint("Сначала добавьте целевые приложения.", perCard)
        allTargets.forEach { pkg ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val label = android.widget.TextView(this).apply {
                text = appLabel(pkg)
                textSize = 15f
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(label)
            val delay = p.perAppDelays[pkg]
            row.addView(button(delayLabel(p, delay)) { chooseDelay(p, pkg) })
            perCard.addView(row)
        }
        addButton(contentView, "Сохранить") {
            save()
            finish()
        }
    }

    private fun openPicker(profileId: String, vpn: Boolean) {
        save(silent = true)
        val i = Intent(this, AppPickerActivity::class.java)
            .putExtra(AppPickerActivity.EXTRA_PROFILE_ID, profileId)
        if (vpn) i.putExtra(AppPickerActivity.EXTRA_LIST, AppPickerActivity.LIST_VPN)
        startActivity(i)
    }

    private fun delayLabel(p: AutomationProfile, delay: Long?): String = when {
        delay == null -> "Как общая (${formatDelay(p.shutdownDelayMs)})"
        delay == Prefs.DELAY_NEVER -> "Не выключать"
        else -> formatDelay(delay)
    }

    private fun chooseDelay(p: AutomationProfile, pkg: String) {
        val values = listOf<Long?>(null, 15_000L, 10_000L, 5_000L, 0L, Prefs.DELAY_NEVER)
        val labels = arrayOf("Как общая (${formatDelay(p.shutdownDelayMs)})", "15 секунд", "10 секунд", "5 секунд", "Сразу", "Не выключать")
        val current = values.indexOf(p.perAppDelays[pkg])
        MaterialAlertDialogBuilder(this)
            .setTitle("Задержка для ${appLabel(pkg)}")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                val v = values[which]
                // Пока окно было открыто, профиль могли прочитать заново.
                val p = profile ?: return@setSingleChoiceItems
                val map = p.perAppDelays.toMutableMap()
                if (v == null) map.remove(pkg) else map[pkg] = v
                p.perAppDelays = map
                changed = true
                save(reloadFull = false)
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save(silent: Boolean = false, reloadFull: Boolean = true) {
        val p = profile ?: return
        if (!changed && silent) return
        ProfileStore.update(this, prefs, p)
        changed = false
        if (prefs.activeProfileId == p.id) {
            if (silent || !reloadFull) AutomationController.reloadSettings() else AutomationController.reloadMode()
            TileHelper.requestUpdate(this)
            AutomationWidgetProvider.updateAll(this)
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
    }
}

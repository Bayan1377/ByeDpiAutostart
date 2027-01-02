package ru.dsh.byediautostart

import android.content.Intent
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ProfilesActivity : BaseScreenActivity() {
    override val screenTitle: String = "Профили"
    override val navItem = R.id.nav_profiles
    override val screenIcon = R.drawable.ic_people
    private lateinit var prefs: Prefs

    override fun onScreenReady() {
        prefs = Prefs(this)
        saveCurrent()
    }

    override fun refresh() {
        contentView.removeAllViews()
        val profiles = ProfileStore.load(this, prefs)
        val (left, right) = columns()

        profiles.forEach { addProfile(it, left) }
        addButton(left, "Новый профиль") { askNewProfile() }.apply {
            setIconResource(R.drawable.ic_add)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            (layoutParams as ViewGroup.MarginLayoutParams).apply { topMargin = 0; bottomMargin = dp(12) }
        }

        addRowCard(R.drawable.ic_history, "Расписание", scheduleSummary(profiles), right) {
            startActivity(Intent(this, ScheduleActivity::class.java))
        }
        hint(
            "Профиль хранит списки приложений, режим VPN, общую и индивидуальные задержки. " +
                "Расписание переключает профили по дням и времени.",
            right,
        )
    }

    private fun addProfile(p: AutomationProfile, parent: LinearLayout) {
        val active = p.id == prefs.activeProfileId
        val body = addCard(null, parent, if (active) accent else null)
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            titleText(p.name).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
        if (active) {
            header.addView(TextView(this).apply {
                text = "Активен"
                textSize = 14f
                setTextColor(accent)
            })
        }
        body.addView(header)

        val mode = when (p.vpnMode) {
            Prefs.VPN_MODE_BYEDPI -> "ByeByeDPI"
            Prefs.VPN_MODE_CUSTOM ->
                VpnAppRegistry.find(this, p.customVpnPackage)?.label ?: "свой VPN не выбран"
            else -> "Авто"
        }
        hint(
            "Приложения: ByeByeDPI ${TargetPackages.installedCount(this, prefs.withBrowser(p.targets, p.vpnMode, p.customVpnPackage))}, VPN ${TargetPackages.installedCount(this, p.vpnTargets)}\n" +
                "Режим: $mode\nВыключение: ${formatDelay(p.shutdownDelayMs)}",
            body,
        )

        val edit = button("Изменить") {
            saveCurrent()
            startActivity(
                Intent(this, ProfileEditActivity::class.java)
                    .putExtra(ProfileEditActivity.EXTRA_PROFILE_ID, p.id),
            )
        }
        if (active) addRow(body, edit) else addRow(body, button("Выбрать") { activate(p.id) }, edit)
        if (p.id != ProfileStore.DEFAULT_ID) {
            addButton(body, "Удалить профиль") { confirmDelete(p) }
        }
    }

    private fun scheduleSummary(profiles: List<AutomationProfile>): String {
        val rules = ScheduleManager.load(this)
        if (rules.isEmpty()) return "Правил пока нет"
        val first = rules.first()
        val name = profiles.firstOrNull { it.id == first.profileId }?.name ?: "профиль удалён"
        val rule = "%02d:%02d–%02d:%02d → %s".format(
            first.startMinute / 60, first.startMinute % 60,
            first.endMinute / 60, first.endMinute % 60, name,
        )
        val more = if (rules.size > 1) " и ещё ${rules.size - 1}" else ""
        return if (prefs.scheduleEnabled) rule + more else "Выключено. $rule$more"
    }

    private fun saveCurrent() {
        ProfileStore.syncCurrent(this, prefs)
    }

    private fun activate(id: String) {
        saveCurrent()
        if (ProfileStore.activate(this, prefs, id)) {
            ScheduleManager.holdManual(this, prefs)?.let {
                Toast.makeText(this, "Дальше по расписанию: ${ScheduleManager.label(it)}", Toast.LENGTH_LONG).show()
            }
            AutomationController.reloadMode()
            TileHelper.requestUpdate(this)
            AutomationWidgetProvider.updateAll(this)
        }
        refresh()
    }

    private fun askNewProfile() {
        val input = EditText(this).apply { hint = "Название профиля"; setSingleLine(true) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Новый профиль")
            .setView(input)
            .setPositiveButton("Создать") { _, _ ->
                saveCurrent()
                val name = input.text.toString().trim().ifBlank { "Профиль" }
                ProfileStore.newProfile(this, prefs, name, copyCurrent = true)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(profile: AutomationProfile) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Удалить профиль «${profile.name}»?")
            .setMessage("Его списки и настройки будут удалены. Правила расписания, ссылающиеся на этот профиль, будут применять «Основной».")
            .setPositiveButton("Удалить") { _, _ ->
                saveCurrent()
                val wasActive = prefs.activeProfileId == profile.id
                if (ProfileStore.delete(this, prefs, profile.id) && wasActive) {
                    // Выбранного вручную профиля больше нет: дальше решает расписание.
                    prefs.manualProfileUntil = 0L
                    ScheduleManager.applyDue(this)
                    if (prefs.activeProfileId == ProfileStore.DEFAULT_ID) AutomationController.reloadMode()
                    AutomationWidgetProvider.updateAll(this)
                }
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

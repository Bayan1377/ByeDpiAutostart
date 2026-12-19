package ru.dsh.byediautostart

import android.content.Intent
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ProfilesActivity : BaseScreenActivity() {
    override val screenTitle: String = "Профили"
    private lateinit var prefs: Prefs

    override fun onScreenReady() {
        prefs = Prefs(this)
        ProfileStore.syncCurrent(this, prefs)
        refresh()
    }

    override fun refresh() {
        if (!::prefs.isInitialized) return
        contentView.removeAllViews()
        hint(
            "Профиль хранит списки приложений, режим VPN, общую и индивидуальные задержки. " +
                "Расписание переключает профили по дням и времени. Ручной VPN профили не трогают.",
            contentView,
        )
        addButton(contentView, "Новый профиль") { askNewProfile() }
        ProfileStore.load(this, prefs).forEach { p ->
            val active = p.id == prefs.activeProfileId
            val body = addCard(if (active) "${p.name}  •  активный" else p.name)
            val mode = when (p.vpnMode) {
                Prefs.VPN_MODE_BYEDPI -> "ByeByeDPI"
                Prefs.VPN_MODE_CUSTOM -> "VPN: ${p.customVpnPackage ?: "не выбран"}"
                else -> "Авто"
            }
            hint(
                "ByeDpi: ${p.targets.size}  •  VPN-список: ${p.vpnTargets.size}  •  $mode  •  " +
                    "задержка ${formatDelay(p.shutdownDelayMs)}",
                body,
            )
            val chooseBtn = button(if (active) "Активен" else "Выбрать") {
                if (!active) activate(p.id)
            }.apply { isEnabled = !active }
            val editBtn = button("Изменить") {
                saveCurrent()
                startActivity(
                    Intent(this, ProfileEditActivity::class.java)
                        .putExtra(ProfileEditActivity.EXTRA_PROFILE_ID, p.id),
                )
            }
            val deleteBtn = button("Удалить") { confirmDelete(p) }.apply {
                isEnabled = p.id != ProfileStore.DEFAULT_ID
            }
            addRow(body, chooseBtn, editBtn, deleteBtn)
        }
    }

    private fun formatDelay(ms: Long): String = when (ms) {
        Prefs.DELAY_NEVER -> "не выключать"
        0L -> "сразу"
        else -> "${ms / 1000} с"
    }

    private fun saveCurrent() {
        ProfileStore.syncCurrent(this, prefs)
    }

    private fun activate(id: String) {
        saveCurrent()
        if (ProfileStore.activate(this, prefs, id)) {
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
                if (ProfileStore.delete(this, prefs, profile.id)) {
                    AutomationController.reloadMode()
                    AutomationWidgetProvider.updateAll(this)
                }
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

package ru.dsh.byediautostart

import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import com.google.android.material.materialswitch.MaterialSwitch

/** Раздел «ВблоК»: фильтр рекламы в VK Видео, его состояние, счётчик и настройки. */
class VblokActivity : BaseScreenActivity() {
    override val screenTitle: String get() = getString(R.string.nav_vblok)
    override val navItem = R.id.nav_vblok
    override val screenIcon = R.drawable.ic_block

    private val prefs by lazy { Prefs(this) }
    private val vpnMonitor by lazy { VpnMonitor(this) }
    private var tvState: TextView? = null
    private var tvBlocked: TextView? = null
    private var tvSkipped: TextView? = null
    private var options: List<MaterialSwitch> = emptyList()

    /** Чего не хватало, когда экран строили: изменилось — строим заново. */
    private var shown: List<Need>? = null

    private enum class Need { VPN, WATCHER, VK }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            if (needs() != shown) refresh() else updateState()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) setFilter(true)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1_000L)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun needs() = listOfNotNull(
        Need.VPN.takeIf { prefs.vkNoAds && VkAdFilterService.noConsent },
        Need.WATCHER.takeIf { !AppWatcherService.isEnabled(this) },
        Need.VK.takeIf { vkIntent() == null },
    )

    override fun refresh() {
        contentView.removeAllViews()
        val needs = needs()
        shown = needs
        val (left, right) = columns()
        addSwitch(left)
        addNeeds(left, needs)
        addCounter(left)
        if (Need.VK !in needs) addRowCard(R.drawable.ic_apps, getString(R.string.vblok_open_vk), null, left) { vkIntent()?.let(::open) }
        val card = addCard(getString(R.string.vblok_options), right)
        options = listOf(
            option(card, R.string.vblok_skip, R.string.vblok_skip_hint, prefs.vkSkipAds) { prefs.vkSkipAds = it },
            option(card, R.string.vblok_note, R.string.vblok_note_hint, prefs.vkCloseNote) { prefs.vkCloseNote = it },
        )
        addFoldedHint(getString(R.string.vk_ads_hint), addCard(getString(R.string.vblok_about), right))
        updateState()
    }

    private fun addSwitch(parent: LinearLayout) {
        val body = addCard(getString(R.string.vk_ads_title), parent)
        body.addView(MaterialSwitch(this).apply {
            text = getString(R.string.vk_ads_switch)
            isChecked = prefs.vkNoAds
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, checked ->
                if (checked) askVpnConsent() else setFilter(false)
                updateState()
            }
        })
        tvState = hint("", body)
    }

    private fun addNeeds(parent: LinearLayout, needs: List<Need>) {
        if (needs.isEmpty()) return
        val warn = color(R.color.warn)
        val card = addCard(getString(R.string.vblok_missing, needs.size), parent, warn)
        needs.forEach { need ->
            when (need) {
                Need.VPN -> need(card, R.string.vblok_vpn_no, R.string.vblok_need_vpn, R.string.vblok_allow) { askVpnConsent() }
                Need.WATCHER -> need(card, R.string.accessibility_no, R.string.permission_accessibility_why, R.string.btn_fix) {
                    open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                Need.VK -> need(card, R.string.vblok_vk_no, R.string.vblok_need_vk, R.string.btn_install) {
                    open(Intent(Intent.ACTION_VIEW, "market://details?id=${VkAdFilter.PACKAGE}".toUri()))
                }
            }
        }
    }

    private fun need(card: LinearLayout, state: Int, why: Int, action: Int, onClick: () -> Unit) {
        hint(getString(state), card).apply {
            setTextColor(color(R.color.warn))
            textSize = 15f
            setPadding(0, dp(10), 0, 0)
        }
        hint(getString(why), card)
        addButton(card, getString(action), onClick).asMain()
    }

    /** Числа подставляет [updateState]. */
    private fun addCounter(parent: LinearLayout) {
        val texts = addRowCard(R.drawable.ic_shield, "", "", parent, onClick = null)
        tvBlocked = texts.getChildAt(0) as TextView
        tvSkipped = texts.getChildAt(1) as TextView
    }

    private fun option(card: LinearLayout, title: Int, about: Int, checked: Boolean, onChange: (Boolean) -> Unit): MaterialSwitch {
        val switch = MaterialSwitch(this).apply {
            text = getString(title)
            isChecked = checked
            isEnabled = prefs.vkNoAds
            minHeight = dp(48)
            setTextColor(color(R.color.text_primary))
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        card.addView(switch, LinearLayout.LayoutParams(MATCH, WRAP))
        hint(getString(about), card)
        return switch
    }

    private fun updateState() {
        val state = when {
            !prefs.vkNoAds -> R.string.vk_ads_state_off
            Need.VK in shown.orEmpty() -> R.string.vk_ads_state_no_app
            else -> VkAdFilter.status(this, vpnMonitor.isVpnUp())
        }
        tvState?.setTextIfChanged(getString(state))
        tvState?.setTextColor(if (state == R.string.vk_ads_state_on) accent else color(R.color.text_secondary))
        tvBlocked?.setTextIfChanged(getString(R.string.vblok_blocked, VkStats.blocked(this)))
        tvSkipped?.setTextIfChanged(getString(R.string.vblok_skipped, VkStats.skipped(this)))
    }

    /** Разрешение на VPN Android спрашивает один раз. */
    private fun askVpnConsent() {
        // prepare() отобрал бы VPN у работающего приложения; разрешение тогда проверим при первом включении фильтра.
        val ask = if (vpnMonitor.isVpnUp() && !VkAdFilterService.noConsent) null else VpnService.prepare(this)
        if (ask == null) {
            setFilter(true)
            return
        }
        try {
            vpnConsent.launch(ask)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.vk_ads_no_dialog, Toast.LENGTH_LONG).show()
            refresh()
        }
    }

    /** «Дополнительно» включается и выключается вместе с фильтром; пока он включён, каждое можно менять отдельно. */
    private fun setFilter(on: Boolean) {
        if (prefs.vkNoAds != on) {
            prefs.vkSkipAds = on
            prefs.vkCloseNote = on
            prefs.vkNoAds = on
            options.forEach {
                it.isEnabled = on
                it.isChecked = on
            }
        }
        if (on) VkAdFilterService.noConsent = false
        VkAdFilter.reload(this)
    }

    private fun vkIntent() = packageManager.getLaunchIntentForPackage(VkAdFilter.PACKAGE)

    private fun open(intent: Intent) = try {
        startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(this, R.string.vblok_open_failed, Toast.LENGTH_SHORT).show()
    }
}

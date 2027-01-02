package ru.dsh.byediautostart

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Рабочий профиль автоматизации: списки, VPN, задержки. */
data class AutomationProfile(
    val id: String,
    var name: String,
    var targets: Set<String>,
    var vpnTargets: Set<String>,
    var vpnMode: String,
    var customVpnPackage: String?,
    var shutdownDelayMs: Long,
    var perAppDelays: Map<String, Long>,
)

object ProfileStore {
    const val DEFAULT_ID = "main"
    private const val KEY_PROFILES = "profiles_json"
    private const val PREFS = "byedpi_autostart"

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context, prefs: Prefs): MutableList<AutomationProfile> {
        val list = mutableListOf<AutomationProfile>()
        var dirty = false
        try {
            val raw = sp(context).getString(KEY_PROFILES, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list += AutomationProfile(
                        id = o.optString("id"),
                        name = o.optString("name", "Профиль"),
                        targets = o.optJSONArray("targets").toStringSet(),
                        vpnTargets = o.optJSONArray("vpnTargets").toStringSet() - TargetPackages.BROWSERS,
                        vpnMode = o.optString("vpnMode", Prefs.VPN_MODE_AUTO),
                        customVpnPackage = o.optString("customVpnPackage").takeIf { it.isNotBlank() && it != "null" },
                        shutdownDelayMs = o.optLong("shutdownDelayMs", 15_000L),
                        perAppDelays = o.optJSONObject("perAppDelays").toLongMap(),
                    )
                }
            } else {
                dirty = true
            }
        } catch (e: Exception) {
            list.clear()
            dirty = true
        }
        if (list.none { it.id == DEFAULT_ID }) {
            list.add(
                0,
                AutomationProfile(
                    id = DEFAULT_ID,
                    name = "Основной",
                    targets = prefs.targets,
                    vpnTargets = prefs.vpnTargets,
                    vpnMode = prefs.vpnMode,
                    customVpnPackage = prefs.customVpnPackage,
                    shutdownDelayMs = prefs.shutdownDelayMs,
                    perAppDelays = prefs.perAppDelays,
                ),
            )
            dirty = true
        }
        if (list.none { it.id == prefs.activeProfileId }) {
            prefs.activeProfileId = DEFAULT_ID
            dirty = true
        }
        // Чтение не должно каждый раз перезаписывать SharedPreferences.
        if (dirty) save(context, list)
        return list
    }

    /** Один раз после обновления с 3.10 и старше: выбранный там браузер становится обычной отметкой в списках. */
    fun moveBrowserToList(context: Context, prefs: Prefs) {
        if (prefs.browsersInList) return
        val browser = prefs.oldBrowser
        val list = load(context, prefs)
        list.forEach { it.targets = withOldBrowser(it.targets, browser) }
        save(context, list)
        prefs.browserMoved(withOldBrowser(prefs.targets, browser))
    }

    /** Отметки браузеров из версий до 1.39 давно не действовали, поэтому и теперь не оживают. */
    internal fun withOldBrowser(targets: Set<String>, browser: String?): Set<String> =
        targets - TargetPackages.BROWSERS + setOfNotNull(browser)

    fun save(context: Context, list: List<AutomationProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("targets", JSONArray(p.targets.toList()))
            o.put("vpnTargets", JSONArray(p.vpnTargets.toList()))
            o.put("vpnMode", p.vpnMode)
            o.put("customVpnPackage", p.customVpnPackage ?: JSONObject.NULL)
            o.put("shutdownDelayMs", p.shutdownDelayMs)
            val delays = JSONObject()
            p.perAppDelays.forEach { (pkg, ms) -> delays.put(pkg, ms) }
            o.put("perAppDelays", delays)
            arr.put(o)
        }
        sp(context).edit().putString(KEY_PROFILES, arr.toString()).apply()
    }

    fun newProfile(context: Context, prefs: Prefs, name: String, copyCurrent: Boolean): AutomationProfile {
        val base = currentSnapshot(prefs, DEFAULT_ID, "Основной")
        val p = if (copyCurrent) base.copy(id = UUID.randomUUID().toString(), name = name)
        else base.copy(
            id = UUID.randomUUID().toString(),
            name = name,
            targets = emptySet(),
            vpnTargets = emptySet(),
            perAppDelays = emptyMap(),
        )
        val list = load(context, prefs)
        list.add(p)
        save(context, list)
        return p
    }

    fun currentSnapshot(prefs: Prefs, id: String, name: String): AutomationProfile =
        AutomationProfile(
            id = id,
            name = name,
            targets = prefs.targets,
            vpnTargets = prefs.vpnTargets,
            vpnMode = prefs.vpnMode,
            customVpnPackage = prefs.customVpnPackage,
            shutdownDelayMs = prefs.shutdownDelayMs,
            perAppDelays = prefs.perAppDelays,
        )

    /** Сохраняет текущие настройки в активный профиль (после правки в основном UI). */
    fun syncCurrent(context: Context, prefs: Prefs) {
        val list = load(context, prefs)
        val idx = list.indexOfFirst { it.id == prefs.activeProfileId }
        if (idx < 0) return
        val old = list[idx]
        val fresh = currentSnapshot(prefs, old.id, old.name)
        if (old == fresh) return
        list[idx] = fresh
        save(context, list)
    }

    fun get(context: Context, prefs: Prefs, id: String): AutomationProfile? =
        load(context, prefs).firstOrNull { it.id == id }

    fun applyProfile(prefs: Prefs, profile: AutomationProfile) {
        prefs.targets = profile.targets
        prefs.vpnTargets = profile.vpnTargets
        prefs.vpnMode = profile.vpnMode
        prefs.customVpnPackage = profile.customVpnPackage
        prefs.shutdownDelayMs = profile.shutdownDelayMs
        prefs.perAppDelays = profile.perAppDelays
        prefs.activeProfileId = profile.id
    }

    /** Переключает активный профиль. Вызывающий затем пересчитывает автоматизацию. */
    fun activate(context: Context, prefs: Prefs, id: String): Boolean {
        val p = get(context, prefs, id) ?: return false
        applyProfile(prefs, p)
        return true
    }

    fun activeName(context: Context, prefs: Prefs): String =
        get(context, prefs, prefs.activeProfileId)?.name ?: "Основной"

    fun update(context: Context, prefs: Prefs, profile: AutomationProfile) {
        val list = load(context, prefs)
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(profile)
        save(context, list)
        if (prefs.activeProfileId == profile.id) {
            applyProfile(prefs, profile)
        }
    }

    fun delete(context: Context, prefs: Prefs, id: String): Boolean {
        if (id == DEFAULT_ID) return false
        val list = load(context, prefs)
        list.removeAll { it.id == id }
        save(context, list)
        if (prefs.activeProfileId == id) {
            activate(context, prefs, DEFAULT_ID)
        }
        return true
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        val set = mutableSetOf<String>()
        for (i in 0 until length()) {
            val s = optString(i, "")
            if (s.isNotBlank()) set += s
        }
        return set
    }

    private fun JSONObject?.toLongMap(): Map<String, Long> {
        if (this == null) return emptyMap()
        val map = mutableMapOf<String, Long>()
        val keys = keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = optLong(k, 0L)
        }
        return map
    }
}

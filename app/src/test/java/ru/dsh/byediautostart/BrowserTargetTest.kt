package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTargetTest {

    private val chrome = "com.android.chrome"

    private fun targets(mode: String, custom: Boolean, browser: String?) =
        Prefs.targetsFor(mode, custom, setOf("youtube"), setOf("telegram"), browser)

    @Test
    fun `выбранный браузер становится целью ByeByeDPI`() {
        assertEquals(setOf("youtube", "telegram", chrome), targets(Prefs.VPN_MODE_AUTO, true, chrome))
        assertEquals(setOf("youtube", chrome), targets(Prefs.VPN_MODE_BYEDPI, true, chrome))
        assertEquals(setOf("youtube", chrome), targets(Prefs.VPN_MODE_CUSTOM, false, chrome))
    }

    @Test
    fun `в режиме своего VPN браузер не действует`() {
        assertEquals(setOf("telegram"), targets(Prefs.VPN_MODE_CUSTOM, true, chrome))
    }

    @Test
    fun `без выбранного браузера всё как раньше`() {
        assertEquals(setOf("youtube", "telegram"), targets(Prefs.VPN_MODE_AUTO, true, null))
        assertEquals(setOf("youtube"), targets(Prefs.VPN_MODE_BYEDPI, true, null))
        assertEquals(setOf("telegram"), targets(Prefs.VPN_MODE_CUSTOM, true, null))
        assertEquals(setOf("youtube"), targets(Prefs.VPN_MODE_CUSTOM, false, null))
    }

    @Test
    fun `переключатель выключили при открытом браузере — после выхода VPN гаснет`() {
        val before = AutomationCore(targets(Prefs.VPN_MODE_AUTO, true, chrome), emptySet(), 5_000L)
        before.onForeground(chrome, 0)
        val after = AutomationCore(targets(Prefs.VPN_MODE_AUTO, true, null), emptySet(), 5_000L)
        after.restore(before.targetActive, before.lastTargetPackage, before.pendingStopAt())
        assertEquals(AutomationCore.Foreground.LEFT_TARGET, after.onForeground(chrome, 1_000))
        assertFalse(after.shouldStop(5_000))
        assertTrue(after.shouldStop(6_000))
    }
}

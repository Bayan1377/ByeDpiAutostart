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
    fun `счёт ByeByeDPI сходится с общим счётом`() {
        for (mode in listOf(Prefs.VPN_MODE_AUTO, Prefs.VPN_MODE_BYEDPI, Prefs.VPN_MODE_CUSTOM)) {
            for (browser in listOf(chrome, null)) {
                val byeDpi = Prefs.withBrowser(mode, true, setOf("youtube"), browser)
                val all = targets(mode, true, browser)
                val expected = when (mode) {
                    Prefs.VPN_MODE_AUTO -> byeDpi + "telegram"
                    Prefs.VPN_MODE_BYEDPI -> byeDpi
                    else -> setOf("telegram")
                }
                assertEquals(expected, all)
                assertEquals(browser in all, browser in byeDpi)
            }
        }
        assertEquals(setOf("youtube", chrome), Prefs.withBrowser(Prefs.VPN_MODE_CUSTOM, false, setOf("youtube"), chrome))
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

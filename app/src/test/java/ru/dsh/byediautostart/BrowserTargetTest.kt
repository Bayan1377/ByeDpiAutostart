package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTargetTest {

    private val chrome = "com.android.chrome"
    private val brave = "com.brave.browser"

    private fun targets(mode: String, custom: Boolean, vararg byeDpi: String) =
        Prefs.targetsFor(mode, custom, byeDpi.toSet(), setOf("telegram"))

    @Test
    fun `отмеченный браузер — обычная цель ByeByeDPI`() {
        assertEquals(setOf("youtube", "telegram", chrome), targets(Prefs.VPN_MODE_AUTO, true, "youtube", chrome))
        assertEquals(setOf("youtube", chrome), targets(Prefs.VPN_MODE_BYEDPI, true, "youtube", chrome))
        assertEquals(setOf("youtube", chrome), targets(Prefs.VPN_MODE_CUSTOM, false, "youtube", chrome))
    }

    @Test
    fun `в режиме своего VPN список ByeByeDPI не действует`() {
        assertEquals(setOf("telegram"), targets(Prefs.VPN_MODE_CUSTOM, true, "youtube", chrome))
    }

    @Test
    fun `браузер из настройки версии 3_10 переходит в список`() {
        assertEquals(setOf("youtube", brave), ProfileStore.withOldBrowser(setOf("youtube"), brave))
        assertEquals(setOf(brave), ProfileStore.withOldBrowser(emptySet(), brave))
    }

    @Test
    fun `старые отметки браузеров не оживают`() {
        assertEquals(setOf("youtube"), ProfileStore.withOldBrowser(setOf("youtube", chrome), null))
        assertEquals(setOf("youtube", brave), ProfileStore.withOldBrowser(setOf("youtube", chrome), brave))
    }

    @Test
    fun `отметку сняли при открытом браузере — после выхода VPN гаснет`() {
        val before = AutomationCore(targets(Prefs.VPN_MODE_AUTO, true, "youtube", chrome), emptySet(), 5_000L)
        before.onForeground(chrome, 0)
        val after = AutomationCore(targets(Prefs.VPN_MODE_AUTO, true, "youtube"), emptySet(), 5_000L)
        after.restore(before.targetActive, before.lastTargetPackage, before.pendingStopAt())
        assertEquals(AutomationCore.Foreground.LEFT_TARGET, after.onForeground(chrome, 1_000))
        assertFalse(after.shouldStop(5_000))
        assertTrue(after.shouldStop(6_000))
    }
}

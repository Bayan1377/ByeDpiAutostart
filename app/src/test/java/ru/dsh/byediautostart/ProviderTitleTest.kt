package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.dsh.byediautostart.AutomationController.Provider

class ProviderTitleTest {
    @Test
    fun `VPN назван понятным именем, а неизвестный — просто VPN`() {
        assertEquals("INCY", Provider.INCY.title)
        assertEquals("ByeByeDPI", Provider.BYEDPI.title)
        assertEquals("VPN", Provider.NONE.title)
    }

    @Test
    fun `названия VPN не повторяются`() {
        assertEquals(Provider.entries.size, Provider.entries.map { it.title }.toSet().size)
    }
}

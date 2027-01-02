package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {

    @Test
    fun `настройки читаются в своём типе`() {
        assertEquals(true, BackupManager.convert("enabled", true))
        assertEquals(false, BackupManager.convert("vk_skip_ads", false))
        assertEquals(false, BackupManager.convert("vk_close_note", false))
        assertEquals(true, BackupManager.convert("video_fix", true))
        assertEquals(true, BackupManager.convert("browsers_in_list", true))
        assertEquals(true, BackupManager.convert("browser_vpn", true))
        assertEquals("com.android.chrome", BackupManager.convert("browser_package", "com.android.chrome"))
        assertEquals("-o1 -a1", BackupManager.convert("video_strategy", "-o1 -a1"))
        assertEquals(15_000L, BackupManager.convert("shutdown_delay_ms", 15_000))
        assertEquals(6L, BackupManager.convert("reboot_limit_gb", 6))
        assertNull(BackupManager.convert("reboot_due", 5L))
        assertEquals(setOf("a", "b"), BackupManager.convert("targets", listOf("a", "b")))
    }

    @Test
    fun `испорченная копия отклоняется`() {
        assertThrows(IllegalArgumentException::class.java) { BackupManager.convert("enabled", "да") }
        assertThrows(IllegalArgumentException::class.java) { BackupManager.convert("shutdown_delay_ms", "15") }
        assertThrows(IllegalArgumentException::class.java) { BackupManager.convert("browser_vpn", "true") }
        assertThrows(IllegalArgumentException::class.java) { BackupManager.convert("browser_package", 5) }
        assertThrows(IllegalArgumentException::class.java) { BackupManager.convert("targets", listOf("a", 1)) }
    }

    @Test
    fun `служебные и незнакомые настройки не переносятся`() {
        assertNull(BackupManager.convert("downloaded_path", "/data/x.apk"))
        assertNull(BackupManager.convert("card_transparency", 28)) // настройка старых версий
        assertNull(BackupManager.convert("manual_profile_until", 5L))
        assertNull(BackupManager.convert("video_ip", "1.2.3.4"))
        assertNull(BackupManager.convert("own_vpn", "BYEDPI|1|x"))
        assertNull(BackupManager.convert("github_apk_url", "https://github.com.example.org/x.apk"))
    }
}

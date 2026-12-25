package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Test

class GitHubReleasesTest {

    private fun release(vararg names: String) = GitHubReleases.Release("1", names.map { it to "https://x/$it" })

    @Test
    fun `APK берётся под процессор, а не самый большой`() {
        val prizrak = release("box-universal.apk", "box-arm64-v8a.apk", "box-x86_64.apk")
        assertEquals("box-arm64-v8a.apk", prizrak.apkNameFor("arm64-v8a"))
        assertEquals("Happ.apk", release("Happ.apk", "Happ_beta.apk").apkNameFor("arm64-v8a"))
    }

    @Test
    fun `описание релиза без разметки`() {
        assertEquals(
            "Что нового\n\n• Кольцо \u2014 легче\nВажно: включите службу",
            GitHubReleases.plainNotes("\uFEFF## Что нового\r\n\r\n\r\n\r\n- Кольцо \u2014 легче\r\n**Важно:** включите `службу`\n"),
        )
        assertEquals("", GitHubReleases.plainNotes(""))
    }
}

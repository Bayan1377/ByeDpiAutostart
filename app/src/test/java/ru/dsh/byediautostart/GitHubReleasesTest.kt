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
    fun `APK новых VPN выбирается по настоящим именам файлов`() {
        val v2ray = release(
            "v2rayNG_2.3.15-fdroid_arm64-v8a.apk", "v2rayNG_2.3.15-fdroid_universal.apk",
            "v2rayNG_2.3.15_arm64-v8a.apk", "v2rayNG_2.3.15_armeabi-v7a.apk", "v2rayNG_2.3.15_universal.apk",
        )
        assertEquals("v2rayNG_2.3.15_arm64-v8a.apk", v2ray.apkNameFor("arm64-v8a"))
        assertEquals("v2rayNG_2.3.15_universal.apk", v2ray.apkNameFor("riscv64"))
        val hiddify = release("Hiddify-Android-arm64.apk", "Hiddify-Android-arm7.apk", "Hiddify-Android-universal.apk")
        assertEquals("Hiddify-Android-arm64.apk", hiddify.apkNameFor("arm64-v8a"))
        assertEquals("Hiddify-Android-arm7.apk", hiddify.apkNameFor("armeabi-v7a"))
        val flclash = release("FlClash-0.9.7-android-amd64.apk", "FlClash-0.9.7-android-arm64.apk", "FlClash-0.9.7-android-armv7.apk")
        assertEquals("FlClash-0.9.7-android-arm64.apk", flclash.apkNameFor("arm64-v8a"))
        assertEquals("FlClash-0.9.7-android-armv7.apk", flclash.apkNameFor("armeabi-v7a"))
        val karing = release("karing_1.2.29.3212_android_arm.apk", "karing_1.2.29.3212_android_arm64-v8a.apk")
        assertEquals("karing_1.2.29.3212_android_arm64-v8a.apk", karing.apkNameFor("arm64-v8a"))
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

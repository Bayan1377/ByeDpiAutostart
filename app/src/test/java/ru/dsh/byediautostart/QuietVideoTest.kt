package ru.dsh.byediautostart

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietVideoTest {

    private fun quiet(media: Boolean, onScreen: Boolean, vararg playing: String) =
        QuietVideoService.videoPlaying(media, onScreen, playing.toList())

    @Test
    fun quietDuringVideoAndFeed() {
        assertTrue(quiet(true, false, YOUTUBE))
        assertTrue(quiet(true, true))
    }

    @Test
    fun soundReturnsOnPause() = assertFalse(quiet(false, true, YOUTUBE))

    @Test
    fun musicIsNotVideo() {
        assertFalse(quiet(true, false, MUSIC))
        assertFalse(quiet(true, true, MUSIC))
        assertFalse(quiet(true, false))
    }

    private companion object {
        const val YOUTUBE = "com.google.android.youtube"
        const val MUSIC = "ru.yandex.music"
    }
}

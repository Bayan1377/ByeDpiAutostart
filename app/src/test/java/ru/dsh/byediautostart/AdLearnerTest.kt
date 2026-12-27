package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdLearnerTest {

    @Test
    fun adNameIsBlockedAtOnce() {
        val l = AdLearner()
        l.onAsked("ads.example.ru", 0)
        assertEquals(setOf("ads.example.ru"), l.onAd(5_000))
        assertTrue(l.isBlocked("ads.example.ru"))
    }

    @Test
    fun adAMinuteAfterOpeningIsStillLinked() {
        val l = AdLearner()
        l.onAsked("r.newadx.ru", 0)
        for (t in 1_500L..60_000L step 1_500) l.settle(t)
        assertEquals(setOf("r.newadx.ru"), l.onAd(61_000))
        assertFalse(AdLearner.looksLikeAd("upload.example.ru"))
        assertFalse(AdLearner.looksLikeAd("admin.example.ru"))
    }

    @Test
    fun videoServersAreNeverBlocked() {
        val l = AdLearner()
        repeat(3) {
            for (n in listOf("vkvd1.okcdn.ru", "api.vkvideo.ru", "ads.vk.com", "vk7-7.vkuser.net")) l.onAsked(n, it * 60_000L)
            assertTrue(l.onAd(it * 60_000L + 1_000).isEmpty())
        }
    }

    @Test
    fun plainNameNeedsTwoAds() {
        val l = AdLearner()
        l.onAsked("cdn.example.ru", 0)
        assertTrue(l.onAd(5_000).isEmpty())
        l.onAsked("cdn.example.ru", 100_000)
        assertEquals(setOf("cdn.example.ru"), l.onAd(105_000))
    }

    @Test
    fun usualNameIsNotSuspected() {
        val l = AdLearner()
        l.onAsked("stat.example.ru", 0)
        assertTrue(l.settle(100_000))
        repeat(3) {
            l.onAsked("stat.example.ru", 110_000L + it * 60_000)
            assertTrue(l.onAd(111_000L + it * 60_000).isEmpty())
        }
    }

    @Test
    fun namesAskedDuringAdAreIgnored() {
        val l = AdLearner()
        l.onAd(0)
        l.onAsked("shop.example.ru", 1_000)
        l.onAdGoesOn(2_000)
        assertFalse(l.settle(60_000))
        assertTrue(l.onAd(61_000).isEmpty())
    }

    @Test
    fun brokenVideoOpensAddressForGood() {
        val l = AdLearner()
        l.onAsked("ads.example.ru", 0)
        l.onAd(1_000)
        assertEquals(setOf("ads.example.ru"), l.onBroken(60_000))
        assertFalse(l.isBlocked("ads.example.ru"))
        l.onAsked("ads.example.ru", 100_000)
        assertTrue(l.onAd(101_000).isEmpty())
    }

    @Test
    fun oldAddressIsNotBlamedForError() {
        val l = AdLearner()
        l.onAsked("ads.example.ru", 0)
        l.onAd(1_000)
        assertTrue(l.onBroken(600_000).isEmpty())
        assertTrue(l.isBlocked("ads.example.ru"))
    }

    @Test
    fun wrongAddressIsOpenedAfterRestart() {
        val old = AdLearner()
        old.onAsked("ads.example.ru", 0)
        old.onAd(1_000)
        val l = AdLearner(old.clean, old.learned, old.unproven, now = 5_000_000)
        assertEquals(setOf("ads.example.ru"), l.onBroken(5_010_000))
        assertFalse(l.isBlocked("ads.example.ru"))
    }

    @Test
    fun provenAddressStaysBlockedAfterRestart() {
        val old = AdLearner()
        old.onAsked("ads.example.ru", 0)
        old.onAd(1_000)
        assertTrue(old.settle(200_000))
        val l = AdLearner(old.clean, old.learned, old.unproven, now = 5_000_000)
        assertTrue(l.onBroken(5_010_000).isEmpty())
        assertTrue(l.isBlocked("ads.example.ru"))
    }

    @Test
    fun watchTimeAddsUpAcrossRestarts() {
        val old = AdLearner()
        old.onAsked("ads.example.ru", 0)
        old.onAd(1_000)
        val l = AdLearner(old.clean, old.learned, old.unproven, old.provenMs(121_000), now = 5_000_000)
        assertTrue(l.onBroken(5_070_000).isEmpty())
    }

    @Test
    fun bothRecentAddressesCanBeOpened() {
        val l = AdLearner()
        l.onAsked("ads.example.ru", 0)
        l.onAd(1_000)
        l.onAsked("ads.second.ru", 60_000)
        l.onAd(61_000)
        assertEquals(setOf("ads.example.ru", "ads.second.ru"), l.onBroken(70_000))
    }

    @Test
    fun skipWaitsForCountdown() {
        assertTrue(AdLearner.canSkip(listOf("Пропустить")))
        assertFalse(AdLearner.canSkip(listOf("Пропустить через 5")))
        assertFalse(AdLearner.canSkip(listOf("Перейти")))
        assertFalse(AdLearner.canSkip(emptyList()))
    }
}

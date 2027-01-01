package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRouteTest {

    @Test
    fun `видео идёт на рабочий адрес, остальное по обычной стратегии`() {
        assertEquals(
            "-H :googlevideo.com -C tcp://1.2.3.4:443 -d1 -s1+s -a1 -An -d1 -s1+s -a1 -As -o1 -a1",
            VideoRoute.strategy("-d1 -s1+s -a1 -As -o1 -a1", "1.2.3.4"),
        )
    }

    @Test
    fun `без верного адреса остаётся обычная стратегия`() {
        listOf("", "1.2.3", "1.2.3.999", "1.2.3.4 -x").forEach { assertEquals("-o1 -a1", VideoRoute.strategy("-o1 -a1", it)) }
    }

    @Test
    fun `из стратегии с нашим адресом получается обычная`() {
        listOf("-d1 -s1+s -a1 -As -o1 -a1", "-o1", "-d1 -An -o1 -An -s1", "-Ku -An -H :googlevideo.com -a1").forEach {
            assertEquals(it, VideoRoute.base(it))
            assertEquals(it, VideoRoute.base(VideoRoute.strategy(it, "1.2.3.4")))
            assertEquals(it, VideoRoute.base(VideoRoute.strategy(it, "1.2.3.4") + " "))
        }
    }

    @Test
    fun `имена серверов берутся из ответа Google`() {
        assertEquals(
            listOf("rr1---abc12s3.googlevideo.com", "rr4---abc12s3.googlevideo.com"),
            VideoRoute.hosts("10.0.0.1 => abc12s3 (10.0.0.0/24)").let { listOf(it.first(), it.last()) },
        )
        assertEquals(emptyList<String>(), VideoRoute.hosts("<html>404</html>"))
    }

    @Test
    fun `стратегия — одна строка с ключами`() {
        assertTrue(VideoRoute.isStrategy("-o1 -a1"))
        listOf("", "-", "o1", "-o1\n-a1").forEach { assertFalse(it, VideoRoute.isStrategy(it)) }
    }
}

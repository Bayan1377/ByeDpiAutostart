package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChecksumTest {
    @Test
    fun `sha256 файла совпадает с эталоном`() {
        val f = File.createTempFile("checksum", ".bin")
        try {
            f.writeText("abc")
            val hash = Checksum.sha256Hex(f)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
            assertTrue(Checksum.matches("sha256:$hash", hash))
            assertTrue(Checksum.matches(hash.uppercase(), hash))
            assertFalse(Checksum.matches("sha256:" + "0".repeat(64), hash))
        } finally {
            f.delete()
        }
    }

    @Test
    fun `некорректный формат digest отклоняется`() {
        assertNull(Checksum.normalizeExpected(null))
        assertNull(Checksum.normalizeExpected("sha256:xyz"))
        assertEquals("a".repeat(64), Checksum.normalizeExpected("SHA256:" + "A".repeat(64)))
    }
}

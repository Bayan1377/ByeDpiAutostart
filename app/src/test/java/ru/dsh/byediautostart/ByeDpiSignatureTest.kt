package ru.dsh.byediautostart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ByeDpiSignatureTest {

    @Test
    fun `sha256 в нижнем hex`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ByeDpiClient.sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun `чужой или пустой сертификат отклоняется`() {
        assertFalse(ByeDpiClient.isGenuineCert(emptyList()))
        assertFalse(ByeDpiClient.isGenuineCert(listOf("подделка".toByteArray())))
    }

    /** Положительный контроль: DER сертификата из подписи настоящего ByeByeDPI 1.8.2. */
    @Test
    fun `сертификат romanvht принимается`() {
        val der = requireNotNull(javaClass.getResourceAsStream("/byedpi-cert.der")) {
            "нет byedpi-cert.der в тестовых ресурсах"
        }.use { it.readBytes() }
        assertEquals(
            "77451075acea406406475d74d459883a49a64051faf32e42f718f3f9777a8dfb",
            ByeDpiClient.sha256Hex(der),
        )
        assertTrue(ByeDpiClient.isGenuineCert(listOf(der)))
    }
}

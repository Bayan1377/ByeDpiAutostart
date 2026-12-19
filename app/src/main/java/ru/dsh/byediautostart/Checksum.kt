package ru.dsh.byediautostart

import java.io.File
import java.security.MessageDigest

/** SHA-256 для проверки скачанного APK перед запуском системного установщика. */
object Checksum {
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Принимает "sha256:<hex>" или просто 64 hex-символа. */
    fun normalizeExpected(value: String?): String? {
        if (value == null) return null
        val hex = value.trim().removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()
        return hex.takeIf { Regex("^[0-9a-f]{64}$").matches(it) }
    }

    fun matches(expected: String?, actualHex: String?): Boolean {
        val exp = normalizeExpected(expected) ?: return false
        val actual = actualHex?.trim()?.lowercase() ?: return false
        return MessageDigest.isEqual(exp.toByteArray(), actual.toByteArray())
    }
}

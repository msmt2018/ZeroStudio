package me.rerere.workspace.rootfs.installer

import java.io.File
import java.security.MessageDigest

class RootfsChecksumVerifier {
    fun parseSha256Sums(contents: String, archiveName: String): String? =
        contents.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .firstNotNullOfOrNull { line ->
                val match = Regex("^([a-fA-F0-9]{64})\\s+\\*?(.+)$").matchEntire(line) ?: return@firstNotNullOfOrNull null
                match.groupValues[2].trim().takeIf { it == archiveName }?.let { match.groupValues[1].lowercase() }
            }

    fun verify(file: File, expectedHex: String): Boolean {
        require(expectedHex.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid SHA-256 value" }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(actual.toByteArray(), expectedHex.lowercase().toByteArray())
    }
}

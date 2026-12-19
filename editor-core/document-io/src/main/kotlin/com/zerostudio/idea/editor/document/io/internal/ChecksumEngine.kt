package com.zerostudio.idea.editor.document.io.internal

import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

class ChecksumEngine {
  fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

  fun crc32(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

  fun sha256(input: InputStream, bufferSize: Int = 128 * 1024): Pair<String, Long> {
    require(bufferSize > 0)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(bufferSize)
    var total = 0L
    input.use {
      while (true) {
        val count = it.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        digest.update(buffer, 0, count)
        total = Math.addExact(total, count.toLong())
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) } to total
  }
}
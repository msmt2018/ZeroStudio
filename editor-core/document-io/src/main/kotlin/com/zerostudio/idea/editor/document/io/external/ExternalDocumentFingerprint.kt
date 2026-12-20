package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class ExternalDocumentFingerprint(
  val algorithm: String,
  val digestHex: String,
  val bytesRead: Long,
) {
  init { require(algorithm.isNotBlank() && digestHex.isNotBlank() && bytesRead >= 0L) }
}

object ExternalFingerprintCalculator {
  suspend fun calculate(
    input: InputStream,
    maximumBytes: Long? = null,
    runtime: DocumentIoRuntime = DocumentIoRuntime(),
  ): ExternalDocumentFingerprint {
    require(maximumBytes == null || maximumBytes >= 0L)
    return runtime.execute(
      stage = DocumentIoStage.VERIFYING,
      bytes = ExternalDocumentFingerprint::bytesRead,
    ) {
      val digest = MessageDigest.getInstance("SHA-256")
      val buffer = ByteArray(128 * 1024)
      var total = 0L
      input.use { stream ->
        while (maximumBytes == null || total < maximumBytes) {
          coroutineContext.ensureActive()
          val limit = if (maximumBytes == null) buffer.size else minOf(buffer.size.toLong(), maximumBytes - total).toInt()
          if (limit == 0) break
          val count = stream.read(buffer, 0, limit)
          if (count < 0) break
          if (count == 0) continue
          digest.update(buffer, 0, count)
          total = Math.addExact(total, count.toLong())
        }
      }
      ExternalDocumentFingerprint(
        "SHA-256",
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) },
        total,
      )
    }
  }
}

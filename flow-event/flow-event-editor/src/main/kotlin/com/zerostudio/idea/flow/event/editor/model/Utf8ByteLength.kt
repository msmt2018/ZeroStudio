package com.zerostudio.idea.flow.event.editor.model

/**
 * Counts the UTF-8 encoded length without allocating an intermediate ByteArray.
 *
 * Unpaired UTF-16 surrogates follow the JDK UTF-8 encoder's one-byte replacement behavior.
 */
internal object Utf8ByteLength {
  fun count(value: String): Long {
    var bytes = 0L
    var index = 0
    while (index < value.length) {
      val current = value[index]
      when {
        current.code < 0x80 -> bytes += 1L
        current.code < 0x800 -> bytes += 2L
        current.isHighSurrogate() -> {
          if (index + 1 < value.length && value[index + 1].isLowSurrogate()) {
            bytes += 4L
            index++
          } else {
            bytes += 1L
          }
        }
        current.isLowSurrogate() -> bytes += 1L
        else -> bytes += 3L
      }
      index++
    }
    return bytes
  }
}

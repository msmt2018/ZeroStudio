package com.zerostudio.idea.editor.document.io.encoding

import java.util.Collections
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Explicitly bounded opaque-byte retention. Exceeding the budget fails instead of dropping bytes. */
class LosslessByteSpanStore(private val maximumRetainedBytes: Long) {
  data class Span(val sourceByteOffset: Long, val bytes: ByteArray) {
    init { require(sourceByteOffset >= 0L && bytes.isNotEmpty()) }
    fun copyBytes(): ByteArray = bytes.copyOf()
  }

  private val lock = ReentrantReadWriteLock()
  private val spans = ArrayList<Span>()
  private var retained = 0L

  init { require(maximumRetainedBytes >= 0L) }

  fun append(sourceByteOffset: Long, bytes: ByteArray) = lock.write {
    require(sourceByteOffset >= 0L && bytes.isNotEmpty())
    val next = Math.addExact(retained, bytes.size.toLong())
    check(next <= maximumRetainedBytes) { "Lossless byte-span budget exceeded" }
    val previous = spans.lastOrNull()
    require(previous == null || sourceByteOffset >= previous.sourceByteOffset + previous.bytes.size) {
      "Opaque byte spans must be appended in source order without overlap"
    }
    spans += Span(sourceByteOffset, bytes.copyOf())
    retained = next
  }

  fun find(sourceByteOffset: Long): Span? = lock.read {
    spans.firstOrNull { sourceByteOffset >= it.sourceByteOffset &&
      sourceByteOffset < it.sourceByteOffset + it.bytes.size }?.let { Span(it.sourceByteOffset, it.copyBytes()) }
  }

  fun snapshot(): List<Span> = lock.read {
    Collections.unmodifiableList(spans.map { Span(it.sourceByteOffset, it.copyBytes()) })
  }

  fun retainedBytes(): Long = lock.read { retained }

  fun clear() = lock.write {
    spans.forEach { it.bytes.fill(0) }
    spans.clear()
    retained = 0L
  }
}
package com.zerostudio.idea.flow.event.contracts.common

/** Non-negative byte count; does not accept character counts or scaled units. */
@JvmInline
public value class ByteQuantity(public val bytes: Long) : Comparable<ByteQuantity> {
  init {
    require(bytes >= 0L) { "bytes must be non-negative" }
  }

  override fun compareTo(other: ByteQuantity): Int = bytes.compareTo(other.bytes)
}

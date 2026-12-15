package com.zerostudio.idea.editor.document.paging

/** Byte-exact admission policy for resident page payloads; metadata is budgeted separately. */
data class PageCacheBudget(val maximumResidentBytes: Long) {
  init { require(maximumResidentBytes > 0L) }
  fun admits(currentResidentBytes: Long, incomingBytes: Long): Boolean {
    require(currentResidentBytes >= 0L && incomingBytes >= 0L)
    return incomingBytes <= maximumResidentBytes && currentResidentBytes <= maximumResidentBytes - incomingBytes
  }
}

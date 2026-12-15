package com.zerostudio.idea.flow.event.editor.journal
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentCursor
import java.time.Instant
public data class JournalCursor(public val documentCursor: DocumentCursor)
public data class JournalEntry(public val change: DocumentChange, public val recordedAt: Instant)
public data class JournalRetentionPolicy(public val maxEntries: Int) { init { require(maxEntries > 0) } }
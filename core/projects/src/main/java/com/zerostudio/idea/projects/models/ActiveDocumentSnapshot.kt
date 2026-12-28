package com.zerostudio.idea.projects.models

import java.nio.file.Path
import java.time.Instant

/**
 * Immutable point-in-time metadata and content reference for an active editor document.
 *
 * String content is immutable on the JVM. The snapshot never exposes the mutable ActiveDocument.
 */
data class ActiveDocumentSnapshot(
  val file: Path,
  val version: Int,
  val modified: Instant,
  val content: String,
)

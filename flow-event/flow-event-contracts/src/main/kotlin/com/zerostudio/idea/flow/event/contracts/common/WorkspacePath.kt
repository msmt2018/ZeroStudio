package com.zerostudio.idea.flow.event.contracts.common

/** Lexical path relative to a workspace root; this is not a realpath or symlink security check. */
@JvmInline
public value class WorkspacePath(public val value: String) {
  init {
    require(value.isNotBlank()) { "WorkspacePath must not be blank" }
    require(value.length <= 4_096) { "WorkspacePath must be at most 4096 characters" }
    val normalized = value.replace('\\\\', '/')
    val drivePrefix = normalized.length >= 2 &&
      normalized[0].isLetter() && normalized[1] == ':'
    require(!normalized.startsWith('/') && !drivePrefix) { "WorkspacePath must be relative" }
    require(normalized.none { Character.isISOControl(it) }) { "WorkspacePath must not contain control characters" }
    require(normalized.split('/').none { it == ".." }) { "WorkspacePath must not contain parent traversal" }
  }

  public companion object {
    /** Java-friendly checked factory. */
    @JvmStatic
    public fun of(value: String): WorkspacePath = WorkspacePath(value)
  }
}

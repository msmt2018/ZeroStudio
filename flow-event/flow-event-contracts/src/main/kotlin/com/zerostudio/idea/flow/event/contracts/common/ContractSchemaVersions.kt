package com.zerostudio.idea.flow.event.contracts.common

/**
 * Canonical schema-version registry for the aggregate domain Topics.
 *
 * A version identifies the payload contract revision for one Topic; it is not an event sequence,
 * domain revision, serialization format version, or proof of wire compatibility. A payload-
 * incompatible change must deliberately advance the affected constant after its producer and
 * consumer migration has been reviewed. Do not silently reuse a version for a different schema.
 */
public object ContractSchemaVersions {
  public const val INTERACTION: Int = 2
  public const val EDITOR: Int = 1
  public const val WORKSPACE: Int = 2
  public const val PROJECT_BUILD: Int = 2
  public const val TERMINAL: Int = 2
  public const val DEBUGGER: Int = 2
  public const val NETWORK: Int = 2
  public const val STORAGE: Int = 2
  public const val SETTINGS: Int = 2
  public const val PLUGIN: Int = 2
  public const val LANGUAGE_SERVER: Int = 1
  public const val GIT: Int = 2
  public const val SEARCH: Int = 2
  public const val ASSISTANT: Int = 2
  public const val SECURITY: Int = 2
  public const val PREVIEW: Int = 2
  public const val LIFECYCLE: Int = 1
  public const val COLLABORATION: Int = 1
}

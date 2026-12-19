package com.zerostudio.idea.flow.event.contracts.common

/** Stable opaque TaskId identity; it does not grant access or authorization. */
@JvmInline
public value class TaskId(public val value: String) {
  init { requireStableId(value, "TaskId") }
}

/** Stable opaque BuildId identity; it does not grant access or authorization. */
@JvmInline
public value class BuildId(public val value: String) {
  init { requireStableId(value, "BuildId") }
}

/** Stable opaque TestRunId identity; it does not grant access or authorization. */
@JvmInline
public value class TestRunId(public val value: String) {
  init { requireStableId(value, "TestRunId") }
}

/** Stable opaque OperationId identity; it does not grant access or authorization. */
@JvmInline
public value class OperationId(public val value: String) {
  init { requireStableId(value, "OperationId") }
}

/** Stable opaque RequestId identity; it does not grant access or authorization. */
@JvmInline
public value class RequestId(public val value: String) {
  init { requireStableId(value, "RequestId") }
}

/** Stable opaque SessionId identity; it does not grant access or authorization. */
@JvmInline
public value class SessionId(public val value: String) {
  init { requireStableId(value, "SessionId") }
}

/** Stable opaque TransferId identity; it does not grant access or authorization. */
@JvmInline
public value class TransferId(public val value: String) {
  init { requireStableId(value, "TransferId") }
}

/** Stable opaque SearchId identity; it does not grant access or authorization. */
@JvmInline
public value class SearchId(public val value: String) {
  init { requireStableId(value, "SearchId") }
}

/** Stable opaque ConversationId identity; it does not grant access or authorization. */
@JvmInline
public value class ConversationId(public val value: String) {
  init { requireStableId(value, "ConversationId") }
}

/** Stable opaque AgentId identity; it does not grant access or authorization. */
@JvmInline
public value class AgentId(public val value: String) {
  init { requireStableId(value, "AgentId") }
}

/** Stable opaque ToolCallId identity; it does not grant access or authorization. */
@JvmInline
public value class ToolCallId(public val value: String) {
  init { requireStableId(value, "ToolCallId") }
}

/** Stable opaque JobId identity; it does not grant access or authorization. */
@JvmInline
public value class JobId(public val value: String) {
  init { requireStableId(value, "JobId") }
}

/** Stable opaque MacroId identity; it does not grant access or authorization. */
@JvmInline
public value class MacroId(public val value: String) {
  init { requireStableId(value, "MacroId") }
}

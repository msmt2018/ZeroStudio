package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.common.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommonTypesTest {
  @Test
  fun stableIdentifiersRejectBlankOversizedAndControlValues() {
    assertRejected { DocumentId("  ") }
    assertRejected { DocumentId("x".repeat(257)) }
    assertRejected { DocumentId("valid\u0000invalid") }
    assertEquals("doc:1", DocumentId("doc:1").value)
  }

  @Test
  fun everyCoreStableIdentifierRejectsBlankOversizedAndControlValues() {
    val invalidIds = listOf<() -> Any>(
      { WorkspaceId(" ") }, { ProjectId(" ") }, { ModuleId(" ") }, { DocumentId(" ") },
      { EditorInstanceId(" ") }, { FileId(" ") }, { RepositoryId(" ") }, { WindowId(" ") },
      { PreviewId(" ") }, { PluginId(" ") }, { ExtensionId(" ") }, { ServerId(" ") },
      { AccountId(" ") }, { ActorId(" ") }, { DeviceId(" ") }, { TaskId(" ") },
      { BuildId(" ") }, { OperationId(" ") }, { RequestId(" ") }, { SessionId(" ") },
      { TransferId(" ") }, { SearchId(" ") }, { ConversationId(" ") }, { AgentId(" ") },
      { ToolCallId(" ") }, { ResourceId(" ") }, { CapabilityId(" ") }, { PermissionId(" ") },
      { BreakpointId(" ") }, { ConflictId(" ") }, { NotificationId(" ") }, { DiagnosticId(" ") },
      { MessageId(" ") }, { ComponentId(" ") }, { SettingKey(" ") }, { PropertyKey(" ") }, { ActionId(" ") },
      { RouteId(" ") }, { SnapshotId(" ") }, { BranchId(" ") }, { StashId(" ") },
      { SymbolId(" ") }, { WarningCode(" ") }, { MetricId(" ") }, { DiffResourceId(" ") },
    )
    invalidIds.forEach { factory -> assertRejected { factory() } }

    val oversizedIds = listOf<() -> Any>(
      { WorkspaceId("x".repeat(257)) }, { ProjectId("x".repeat(257)) },
      { ModuleId("x".repeat(257)) }, { DocumentId("x".repeat(257)) },
      { EditorInstanceId("x".repeat(257)) }, { FileId("x".repeat(257)) },
      { RepositoryId("x".repeat(257)) }, { WindowId("x".repeat(257)) },
      { PreviewId("x".repeat(257)) }, { PluginId("x".repeat(257)) },
      { ExtensionId("x".repeat(257)) }, { ServerId("x".repeat(257)) },
      { AccountId("x".repeat(257)) }, { ActorId("x".repeat(257)) },
      { DeviceId("x".repeat(257)) }, { TaskId("x".repeat(257)) },
      { BuildId("x".repeat(257)) }, { OperationId("x".repeat(257)) },
      { RequestId("x".repeat(257)) }, { SessionId("x".repeat(257)) },
      { TransferId("x".repeat(257)) }, { SearchId("x".repeat(257)) },
      { ConversationId("x".repeat(257)) }, { AgentId("x".repeat(257)) },
      { ToolCallId("x".repeat(257)) }, { ResourceId("x".repeat(257)) },
      { CapabilityId("x".repeat(257)) }, { PermissionId("x".repeat(257)) },
      { BreakpointId("x".repeat(257)) }, { ConflictId("x".repeat(257)) },
      { NotificationId("x".repeat(257)) }, { DiagnosticId("x".repeat(257)) },
      { MessageId("x".repeat(257)) }, { ComponentId("x".repeat(257)) },
      { SettingKey("x".repeat(257)) }, { PropertyKey("x".repeat(257)) }, { ActionId("x".repeat(257)) },
      { RouteId("x".repeat(257)) }, { SnapshotId("x".repeat(257)) },
      { BranchId("x".repeat(257)) }, { StashId("x".repeat(257)) },
      { SymbolId("x".repeat(257)) }, { WarningCode("x".repeat(257)) },
      { MetricId("x".repeat(257)) }, { DiffResourceId("x".repeat(257)) },
    )
    oversizedIds.forEach { factory -> assertRejected { factory() } }

    val controlIds = listOf<() -> Any>(
      { WorkspaceId("x\\u0001") }, { ProjectId("x\\u0001") }, { ModuleId("x\\u0001") },
      { DocumentId("x\\u0001") }, { EditorInstanceId("x\\u0001") }, { FileId("x\\u0001") },
      { RepositoryId("x\\u0001") }, { WindowId("x\\u0001") }, { PreviewId("x\\u0001") },
      { PluginId("x\\u0001") }, { ExtensionId("x\\u0001") }, { ServerId("x\\u0001") },
      { AccountId("x\\u0001") }, { ActorId("x\\u0001") }, { DeviceId("x\\u0001") },
      { TaskId("x\\u0001") }, { BuildId("x\\u0001") }, { OperationId("x\\u0001") },
      { RequestId("x\\u0001") }, { SessionId("x\\u0001") }, { TransferId("x\\u0001") },
      { SearchId("x\\u0001") }, { ConversationId("x\\u0001") }, { AgentId("x\\u0001") },
      { ToolCallId("x\\u0001") }, { ResourceId("x\\u0001") }, { CapabilityId("x\\u0001") },
      { PermissionId("x\\u0001") }, { BreakpointId("x\\u0001") }, { ConflictId("x\\u0001") },
      { NotificationId("x\\u0001") }, { DiagnosticId("x\\u0001") }, { MessageId("x\\u0001") },
      { ComponentId("x\\u0001") }, { SettingKey("x\\u0001") }, { PropertyKey("x\\u0001") }, { ActionId("x\\u0001") },
      { RouteId("x\\u0001") }, { SnapshotId("x\\u0001") }, { BranchId("x\\u0001") },
      { StashId("x\\u0001") }, { SymbolId("x\\u0001") }, { WarningCode("x\\u0001") },
      { MetricId("x\\u0001") }, { DiffResourceId("x\\u0001") },
    )
    controlIds.forEach { factory -> assertRejected { factory() } }

    assertEquals(256, DocumentId("x".repeat(256)).value.length)
  }

  @Test
  fun workspacePathRejectsAbsoluteDriveAndParentTraversal() {
    assertRejected { WorkspacePath("/etc/passwd") }
    assertRejected { WorkspacePath("C:/private/file") }
    assertRejected { WorkspacePath("src/../secret") }
    assertRejected { WorkspacePath("a".repeat(4_097)) }
    assertEquals("src/main.kt", WorkspacePath.of("src/main.kt").value)
  }

  @Test
  fun numericSnapshotsValidateBoundariesAndOverflow() {
    assertEquals(ProgressSnapshot(2, 4), ProgressSnapshot(2, 4))
    assertRejected { ProgressSnapshot(-1) }
    assertRejected { ProgressSnapshot(5, 4) }
    assertEquals(SequenceRange(4, 3).lastSequence, 6L)
    assertRejected { SequenceRange(Long.MAX_VALUE, 2) }
    assertRejected { SequenceRange(0, 0) }
    assertEquals(12L, ByteQuantity(12).bytes)
    assertRejected { ByteQuantity(-1) }
  }

  @Test
  fun immutableSetSnapshotDoesNotLeakSourceOrMutableView() {
    val source = linkedSetOf("one", "two")
    val snapshot = immutableSetCopy(source)
    source.add("three")
    assertFalse("three" in snapshot)
    assertTrue("one" in snapshot)
    try {
      @Suppress("UNCHECKED_CAST")
      (snapshot as MutableSet<String>).add("four")
      throw AssertionError("snapshot must be immutable")
    } catch (_: UnsupportedOperationException) {
      // Expected.
    }
  }

  private inline fun assertRejected(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}

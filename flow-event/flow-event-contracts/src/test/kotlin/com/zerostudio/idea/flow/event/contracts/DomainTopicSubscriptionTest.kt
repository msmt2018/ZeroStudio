package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.ai.AssistantTopics
import com.zerostudio.idea.flow.event.contracts.ai.ConversationChanged
import com.zerostudio.idea.flow.event.contracts.ai.ConversationTransition
import com.zerostudio.idea.flow.event.contracts.collaboration.CollaborationTopics
import com.zerostudio.idea.flow.event.contracts.collaboration.Presence
import com.zerostudio.idea.flow.event.contracts.collaboration.PresenceChanged
import com.zerostudio.idea.flow.event.contracts.common.ActionId
import com.zerostudio.idea.flow.event.contracts.common.ActorId
import com.zerostudio.idea.flow.event.contracts.common.BreakpointId
import com.zerostudio.idea.flow.event.contracts.common.ConversationId
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.FileId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.PermissionId
import com.zerostudio.idea.flow.event.contracts.common.PluginId
import com.zerostudio.idea.flow.event.contracts.common.PreviewId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.contracts.common.RepositoryId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.SearchId
import com.zerostudio.idea.flow.event.contracts.common.SessionId
import com.zerostudio.idea.flow.event.contracts.common.ServerId
import com.zerostudio.idea.flow.event.contracts.common.SettingKey
import com.zerostudio.idea.flow.event.contracts.common.WorkspaceId
import com.zerostudio.idea.flow.event.contracts.common.WorkspacePath
import com.zerostudio.idea.flow.event.contracts.debugger.BreakpointChanged
import com.zerostudio.idea.flow.event.contracts.debugger.BreakpointTransition
import com.zerostudio.idea.flow.event.contracts.debugger.DebuggerTopics
import com.zerostudio.idea.flow.event.contracts.editor.DocumentDirtyChanged
import com.zerostudio.idea.flow.event.contracts.editor.DocumentSaveCompleted
import com.zerostudio.idea.flow.event.contracts.editor.EditorTopics
import com.zerostudio.idea.flow.event.contracts.editor.SaveOutcome
import com.zerostudio.idea.flow.event.contracts.git.GitTopics
import com.zerostudio.idea.flow.event.contracts.git.RepositoryLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.git.RepositoryTransition
import com.zerostudio.idea.flow.event.contracts.interaction.ActionTriggered
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.contracts.lifecycle.AppMode
import com.zerostudio.idea.flow.event.contracts.lifecycle.AppModeChanged
import com.zerostudio.idea.flow.event.contracts.lifecycle.LifecycleTopics
import com.zerostudio.idea.flow.event.contracts.lsp.DiagnosticsRevisionPublished
import com.zerostudio.idea.flow.event.contracts.lsp.LanguageServerTopics
import com.zerostudio.idea.flow.event.contracts.network.Connectivity
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkTopics
import com.zerostudio.idea.flow.event.contracts.plugin.PluginLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.plugin.PluginTopics
import com.zerostudio.idea.flow.event.contracts.plugin.PluginTransition
import com.zerostudio.idea.flow.event.contracts.preview.PreviewLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.preview.PreviewStatus
import com.zerostudio.idea.flow.event.contracts.preview.PreviewTopics
import com.zerostudio.idea.flow.event.contracts.project.ProjectBuildTopics
import com.zerostudio.idea.flow.event.contracts.project.ProjectLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.project.ProjectTransition
import com.zerostudio.idea.flow.event.contracts.search.SearchLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.search.SearchStatus
import com.zerostudio.idea.flow.event.contracts.search.SearchTopics
import com.zerostudio.idea.flow.event.contracts.security.PermissionChanged
import com.zerostudio.idea.flow.event.contracts.security.PermissionDecision
import com.zerostudio.idea.flow.event.contracts.security.SecurityTopics
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceRemoved
import com.zerostudio.idea.flow.event.contracts.settings.SettingsTopics
import com.zerostudio.idea.flow.event.contracts.storage.CacheChanged
import com.zerostudio.idea.flow.event.contracts.storage.CacheTransition
import com.zerostudio.idea.flow.event.contracts.storage.StorageTopics
import com.zerostudio.idea.flow.event.contracts.terminal.TerminalLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.terminal.CommandStatus
import com.zerostudio.idea.flow.event.contracts.terminal.CommandLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.terminal.TerminalTopics
import com.zerostudio.idea.flow.event.contracts.terminal.TerminalTransition
import com.zerostudio.idea.flow.event.contracts.workspace.FileChanged
import com.zerostudio.idea.flow.event.contracts.workspace.FileTransition
import com.zerostudio.idea.flow.event.contracts.workspace.WorkspaceTopics
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.EventVersion
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTopicSubscriptionTest {
  @Test
  fun allBusinessDomainTopicsAreUniqueAndDeliverTypedEvents() = runBlocking {
    val topics = listOf<EventTopic<out Event>>(
      InteractionTopics.events,
      EditorTopics.events,
      WorkspaceTopics.events,
      ProjectBuildTopics.events,
      TerminalTopics.events,
      DebuggerTopics.events,
      NetworkTopics.events,
      StorageTopics.events,
      SettingsTopics.events,
      PluginTopics.events,
      LanguageServerTopics.events,
      GitTopics.events,
      SearchTopics.events,
      AssistantTopics.events,
      SecurityTopics.events,
      PreviewTopics.events,
      LifecycleTopics.events,
      CollaborationTopics.events,
    )
    assertEquals(18, topics.map { it.id }.toSet().size)

    val bus = InMemoryEventBus()
    try {
      assertTopicDelivers(bus, InteractionTopics.events, ActionTriggered(ActionId("open.command.palette")))
      assertTopicDelivers(
        bus,
        EditorTopics.events,
        DocumentDirtyChanged(DocumentId("document:1"), EventVersion(1), dirty = true),
      )
      assertTopicDelivers(
        bus,
        WorkspaceTopics.events,
        FileChanged(
          workspaceId = WorkspaceId("workspace:1"),
          fileId = FileId("file:1"),
          transition = FileTransition.MODIFIED,
          path = WorkspacePath("src/Main.kt"),
          metadataRevision = EventVersion(1),
        ),
      )
      assertTopicDelivers(
        bus,
        ProjectBuildTopics.events,
        ProjectLifecycleChanged(
          ProjectId("project:1"),
          ProjectTransition.OPENED,
          EventVersion(1),
        ),
      )
      assertTopicDelivers(
        bus,
        TerminalTopics.events,
        TerminalLifecycleChanged(ResourceId("terminal:1"), TerminalTransition.CREATED),
      )
      assertTopicDelivers(
        bus,
        DebuggerTopics.events,
        BreakpointChanged(
          SessionId("debug:1"),
          BreakpointId("breakpoint:1"),
          BreakpointTransition.ADDED,
        ),
      )
      assertTopicDelivers(bus, NetworkTopics.events, ConnectivityChanged(Connectivity.CONNECTED))
      assertTopicDelivers(
        bus,
        StorageTopics.events,
        CacheChanged(ResourceId("cache:1"), CacheTransition.INVALIDATED, EventVersion(1)),
      )
      assertTopicDelivers(
        bus,
        SettingsTopics.events,
        PreferenceRemoved(SettingKey("editor.word-wrap"), EventVersion(1)),
      )
      assertTopicDelivers(
        bus,
        PluginTopics.events,
        PluginLifecycleChanged(PluginId("plugin:1"), PluginTransition.ENABLED),
      )
      assertTopicDelivers(
        bus,
        LanguageServerTopics.events,
        DiagnosticsRevisionPublished(
          ServerId("lsp:1"),
          DocumentId("document:1"),
          EventVersion(1),
          diagnosticCount = 0,
        ),
      )
      assertTopicDelivers(
        bus,
        GitTopics.events,
        RepositoryLifecycleChanged(RepositoryId("repository:1"), RepositoryTransition.OPENED),
      )
      assertTopicDelivers(
        bus,
        SearchTopics.events,
        SearchLifecycleChanged(SearchId("search:1"), SearchStatus.STARTED),
      )
      assertTopicDelivers(
        bus,
        AssistantTopics.events,
        ConversationChanged(ConversationId("conversation:1"), ConversationTransition.CREATED),
      )
      assertTopicDelivers(
        bus,
        SecurityTopics.events,
        PermissionChanged(
          PermissionId("files.read"),
          PermissionDecision.GRANTED,
          RequestId("permission:1"),
        ),
      )
      assertTopicDelivers(
        bus,
        PreviewTopics.events,
        PreviewLifecycleChanged(
          PreviewId("preview:1"),
          PreviewStatus.STARTED,
        ),
      )
      assertTopicDelivers(bus, LifecycleTopics.events, AppModeChanged(AppMode.NORMAL))
      assertTopicDelivers(
        bus,
        CollaborationTopics.events,
        PresenceChanged(
          SessionId("collaboration:1"),
          ActorId("actor:1"),
          Presence.ACTIVE,
          EventVersion(1),
        ),
      )
    } finally {
      bus.close()
    }
  }

  @Test
  fun allBusinessDomainTopicsDeliverFromLeafScopesToAllowedAncestors() = runBlocking {
    val bus = InMemoryEventBus()
    try {
      assertHierarchicalTopicDelivers(
        bus, InteractionTopics.events, ActionTriggered(ActionId("open.command.palette")),
        EventScopeType.APPLICATION, EventScopeType.WINDOW,
      )
      assertHierarchicalTopicDelivers(
        bus, InteractionTopics.events, ActionTriggered(ActionId("activity.command.palette")),
        EventScopeType.APPLICATION, EventScopeType.ACTIVITY,
      )
      assertHierarchicalTopicDelivers(
        bus, EditorTopics.events,
        DocumentDirtyChanged(DocumentId("document:hierarchy"), EventVersion(2), dirty = true),
        EventScopeType.PROJECT, EventScopeType.DOCUMENT,
      )
      assertHierarchicalTopicDelivers(
        bus, WorkspaceTopics.events,
        FileChanged(WorkspaceId("workspace:hierarchy"), FileId("file:hierarchy"),
          FileTransition.MODIFIED, WorkspacePath("src/Hierarchy.kt"), metadataRevision = EventVersion(2)),
        EventScopeType.APPLICATION, EventScopeType.WORKSPACE,
      )
      assertHierarchicalTopicDelivers(
        bus, ProjectBuildTopics.events,
        ProjectLifecycleChanged(ProjectId("project:hierarchy"), ProjectTransition.OPENED, EventVersion(2)),
        EventScopeType.WORKSPACE, EventScopeType.PROJECT,
      )
      assertHierarchicalTopicDelivers(
        bus, TerminalTopics.events,
        TerminalLifecycleChanged(ResourceId("terminal:hierarchy"), TerminalTransition.CREATED),
        EventScopeType.PROJECT, EventScopeType.TERMINAL_SESSION,
      )
      assertHierarchicalTopicDelivers(
        bus, DebuggerTopics.events,
        BreakpointChanged(SessionId("debug:hierarchy"), BreakpointId("breakpoint:hierarchy"), BreakpointTransition.ADDED),
        EventScopeType.PROJECT, EventScopeType.DEBUG_SESSION,
      )
      assertHierarchicalTopicDelivers(
        bus, NetworkTopics.events, ConnectivityChanged(Connectivity.CONNECTED),
        EventScopeType.APPLICATION, EventScopeType.SESSION,
      )
      assertHierarchicalTopicDelivers(
        bus, StorageTopics.events,
        CacheChanged(ResourceId("cache:hierarchy"), CacheTransition.INVALIDATED, EventVersion(2)),
        EventScopeType.APPLICATION, EventScopeType.PROJECT,
      )
      assertHierarchicalTopicDelivers(
        bus, SettingsTopics.events,
        PreferenceRemoved(SettingKey("editor.hierarchy"), EventVersion(2)),
        EventScopeType.APPLICATION, EventScopeType.WORKSPACE,
      )
      assertHierarchicalTopicDelivers(
        bus, PluginTopics.events,
        PluginLifecycleChanged(PluginId("plugin:hierarchy"), PluginTransition.ENABLED),
        EventScopeType.APPLICATION, EventScopeType.PLUGIN,
      )
      assertHierarchicalTopicDelivers(
        bus, LanguageServerTopics.events,
        DiagnosticsRevisionPublished(ServerId("lsp:hierarchy"), DocumentId("document:lsp-hierarchy"),
          EventVersion(2), diagnosticCount = 0),
        EventScopeType.PROJECT, EventScopeType.LANGUAGE_SERVER,
      )
      assertHierarchicalTopicDelivers(
        bus, GitTopics.events,
        RepositoryLifecycleChanged(RepositoryId("repository:hierarchy"), RepositoryTransition.OPENED),
        EventScopeType.WORKSPACE, EventScopeType.PROJECT,
      )
      assertHierarchicalTopicDelivers(
        bus, SearchTopics.events,
        SearchLifecycleChanged(SearchId("search:hierarchy"), SearchStatus.STARTED),
        EventScopeType.WORKSPACE, EventScopeType.PROJECT,
      )
      assertHierarchicalTopicDelivers(
        bus, AssistantTopics.events,
        ConversationChanged(ConversationId("conversation:hierarchy"), ConversationTransition.CREATED),
        EventScopeType.APPLICATION, EventScopeType.SESSION,
      )
      assertHierarchicalTopicDelivers(
        bus, SecurityTopics.events,
        PermissionChanged(PermissionId("files.read"), PermissionDecision.GRANTED, RequestId("permission:hierarchy")),
        EventScopeType.APPLICATION, EventScopeType.ACCOUNT,
      )
      assertHierarchicalTopicDelivers(
        bus, PreviewTopics.events,
        PreviewLifecycleChanged(PreviewId("preview:hierarchy"), PreviewStatus.STARTED),
        EventScopeType.WINDOW, EventScopeType.CUSTOM,
      )
      assertHierarchicalTopicDelivers(
        bus, LifecycleTopics.events, AppModeChanged(AppMode.NORMAL),
        EventScopeType.APPLICATION, EventScopeType.WINDOW,
      )
      assertHierarchicalTopicDelivers(
        bus, LifecycleTopics.events, AppModeChanged(AppMode.NORMAL),
        EventScopeType.APPLICATION, EventScopeType.ACTIVITY,
      )
      assertHierarchicalTopicDelivers(
        bus, CollaborationTopics.events,
        PresenceChanged(SessionId("collaboration:hierarchy"), ActorId("actor:hierarchy"),
          Presence.ACTIVE, EventVersion(2)),
        EventScopeType.WORKSPACE, EventScopeType.SESSION,
      )
    } finally {
      bus.close()
    }
  }

  private suspend fun <T : Event> assertHierarchicalTopicDelivers(
    bus: InMemoryEventBus,
    topic: EventTopic<T>,
    event: T,
    ancestorType: EventScopeType,
    leafType: EventScopeType,
  ) = coroutineScope {
    val scopeSuffix = "${topic.id}:${ancestorType.name}:${leafType.name}"
    val parent = EventScope(ScopeId("contracts:parent:$scopeSuffix"), ancestorType)
    val leaf = EventScope(ScopeId("contracts:leaf:$scopeSuffix"), leafType, parent)
    val collector = async(start = CoroutineStart.UNDISPATCHED) {
      bus.eventsScoped(topic, parent, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, parent, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS) == 0) yield()
    }
    val result = bus.publishScoped(topic, event, leaf, EventMetadata(
      source = "flow-event-contracts-hierarchy-test",
      scopeId = leaf.id,
      schemaVersion = topic.schemaVersion,
    ))
    assertEquals(ScopedDeliveryResult.Accepted(1), result)
    assertEquals(event, withTimeout(2_000) { collector.await() }.payload)
  }

  private suspend fun <T : Event> assertTopicDelivers(
    bus: InMemoryEventBus,
    topic: EventTopic<T>,
    event: T,
  ) = coroutineScope {
    val scopeId = ScopeId("contracts:${topic.id}")
    val collector = async(start = CoroutineStart.UNDISPATCHED) {
      bus.events(topic, scopeId).first()
    }

    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) == 0) yield()
    }
    val result = bus.publish(
      topic,
      event,
      EventMetadata(
        source = "flow-event-contracts-test",
        scopeId = scopeId,
        schemaVersion = topic.schemaVersion,
      ),
    )

    assertTrue(result is DeliveryResult.Accepted)
    assertEquals(event, withTimeout(2_000) { collector.await() }.payload)
    assertEquals(0, bus.subscriberCount(topic, scopeId))
  }

  @Test
  fun domainContractsRejectInvalidValuesAndAllowCancellationWithoutFailure() {
    assertRejected { WorkspacePath("../outside") }
    assertRejected { WorkspacePath("src/\u0000file") }
    assertEquals("x", WorkspacePath("x").value)
    assertRejected { ProgressSnapshot(completedUnits = 2, totalUnits = 1) }
    assertRejected {
      CommandLifecycleChanged(
        SessionId("terminal-session:1"),
        OperationId("command:1"),
        CommandStatus.FAILED,
      )
    }

    val cancelledSave = DocumentSaveCompleted(
      RequestId("save:1"),
      DocumentId("document:1"),
      SaveOutcome.CANCELLED,
    )
    assertEquals(SaveOutcome.CANCELLED, cancelledSave.outcome)
    val failedCommandWithoutExitCode = CommandLifecycleChanged(
      SessionId("terminal-session:1"),
      OperationId("command:2"),
      CommandStatus.FAILED,
      failureCode = FailureCode.INTERNAL,
    )
    assertEquals(CommandStatus.FAILED, failedCommandWithoutExitCode.status)
  }

  private fun assertRejected(block: () -> Unit) {
    try {
      block()
    } catch (_: IllegalArgumentException) {
      return
    }
    throw AssertionError("Expected an IllegalArgumentException")
  }
}

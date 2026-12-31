package com.zerostudio.idea.flow.event.contracts.common

import com.zerostudio.idea.flow.event.contracts.ai.AssistantTopics
import com.zerostudio.idea.flow.event.contracts.collaboration.CollaborationTopics
import com.zerostudio.idea.flow.event.contracts.debugger.DebuggerTopics
import com.zerostudio.idea.flow.event.contracts.editor.EditorTopics
import com.zerostudio.idea.flow.event.contracts.git.GitTopics
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.contracts.lifecycle.LifecycleTopics
import com.zerostudio.idea.flow.event.contracts.lsp.LanguageServerTopics
import com.zerostudio.idea.flow.event.contracts.network.NetworkTopics
import com.zerostudio.idea.flow.event.contracts.plugin.PluginTopics
import com.zerostudio.idea.flow.event.contracts.preview.PreviewTopics
import com.zerostudio.idea.flow.event.contracts.project.ProjectBuildTopics
import com.zerostudio.idea.flow.event.contracts.search.SearchTopics
import com.zerostudio.idea.flow.event.contracts.security.SecurityTopics
import com.zerostudio.idea.flow.event.contracts.settings.SettingsTopics
import com.zerostudio.idea.flow.event.contracts.storage.StorageTopics
import com.zerostudio.idea.flow.event.contracts.terminal.TerminalTopics
import com.zerostudio.idea.flow.event.contracts.workspace.WorkspaceTopics
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryMode
import com.zerostudio.idea.flow.event.core.delivery.ReliabilityLevel
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import java.util.Collections
import java.util.EnumMap
import java.util.EnumSet

/** Stable business domains represented by the Contracts shared kernel. */
public enum class BusinessEventDomain {
  INTERACTION,
  EDITOR,
  WORKSPACE,
  PROJECT_BUILD,
  TERMINAL,
  DEBUGGER,
  NETWORK,
  STORAGE,
  SETTINGS,
  PLUGIN,
  LANGUAGE_SERVER,
  GIT,
  SEARCH,
  ASSISTANT,
  SECURITY,
  PREVIEW,
  LIFECYCLE,
  COLLABORATION,
}

/**
 * Governance metadata for one typed Topic. The descriptor declares policy; it does not enforce
 * delivery, authorization, payload size, persistence, or privacy at runtime.
 */
public class DomainContractDescriptor<T : Event>(
  public val domain: BusinessEventDomain,
  public val topic: EventTopic<T>,
  public val primaryScopeType: EventScopeType,
  allowedScopeTypes: Set<EventScopeType>,
  public val deliveryMode: DeliveryMode,
  public val reliabilityLevel: ReliabilityLevel,
  public val payloadBudget: DomainPayloadBudget,
  public val privacyTier: PrivacyTier,
  public val requiresDedicatedBulkStream: Boolean,
  public val prohibitedContentSummary: String,
) {
  /** Defensive immutable snapshot of the allowed scope categories. */
  public val allowedScopeTypes: Set<EventScopeType> =
    Collections.unmodifiableSet(EnumSet.copyOf(allowedScopeTypes))

  init {
    require(this.allowedScopeTypes.isNotEmpty()) { "allowedScopeTypes must not be empty" }
    require(primaryScopeType in this.allowedScopeTypes) {
      "primaryScopeType must be included in allowedScopeTypes"
    }
    require(prohibitedContentSummary.isNotBlank()) { "prohibitedContentSummary must not be blank" }
  }
}

/** Immutable O(1) lookup index for all 18 first-party business Topic contracts. */
public object DomainContractCatalog {
  private val descriptors: List<DomainContractDescriptor<out Event>> = listOf(
    descriptor(BusinessEventDomain.INTERACTION, InteractionTopics.events, EventScopeType.WINDOW,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACTIVITY, EventScopeType.WINDOW), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, false, "No UI handles, titles, route arguments, or clipboard content."),
    descriptor(BusinessEventDomain.EDITOR, EditorTopics.events, EventScopeType.DOCUMENT,
      setOf(EventScopeType.PROJECT, EventScopeType.DOCUMENT, EventScopeType.EDITOR_INSTANCE), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 4_096, PrivacyTier.OPAQUE_IDENTIFIER, true, "No document text, mutable buffers, cursor coordinates, or edit deltas."),
    descriptor(BusinessEventDomain.WORKSPACE, WorkspaceTopics.events, EventScopeType.WORKSPACE,
      setOf(EventScopeType.APPLICATION, EventScopeType.WORKSPACE, EventScopeType.FILE), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 8_192, PrivacyTier.LEXICAL_LOCAL, true, "No absolute paths, file contents, or filesystem handles."),
    descriptor(BusinessEventDomain.PROJECT_BUILD, ProjectBuildTopics.events, EventScopeType.PROJECT,
      setOf(EventScopeType.WORKSPACE, EventScopeType.PROJECT, EventScopeType.BUILD_TASK), DeliveryMode.BROADCAST, ReliabilityLevel.ORDERED, 4_096, PrivacyTier.OPAQUE_IDENTIFIER, true, "No build logs, source contents, credentials, or environment secrets."),
    descriptor(BusinessEventDomain.TERMINAL, TerminalTopics.events, EventScopeType.TERMINAL_SESSION,
      setOf(EventScopeType.PROJECT, EventScopeType.TERMINAL_SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.ORDERED, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, true, "No command text, stdout/stderr text, or PTY handles."),
    descriptor(BusinessEventDomain.DEBUGGER, DebuggerTopics.events, EventScopeType.DEBUG_SESSION,
      setOf(EventScopeType.PROJECT, EventScopeType.DEBUG_SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 4_096, PrivacyTier.OPAQUE_IDENTIFIER, true, "No variable values, memory contents, or raw stack traces."),
    descriptor(BusinessEventDomain.NETWORK, NetworkTopics.events, EventScopeType.APPLICATION,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACCOUNT, EventScopeType.SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.PUBLIC_STRUCTURAL, false, "No URLs, query strings, headers, cookies, tokens, or bodies."),
    descriptor(BusinessEventDomain.STORAGE, StorageTopics.events, EventScopeType.APPLICATION,
      setOf(EventScopeType.APPLICATION, EventScopeType.WORKSPACE, EventScopeType.PROJECT), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, false, "No SQL values, database handles, transaction bodies, or absolute paths."),
    descriptor(BusinessEventDomain.SETTINGS, SettingsTopics.events, EventScopeType.APPLICATION,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACCOUNT, EventScopeType.WORKSPACE), DeliveryMode.BROADCAST, ReliabilityLevel.ORDERED, 1_024, PrivacyTier.OPAQUE_IDENTIFIER, false, "No untyped setting values, credentials, or secret configuration values."),
    descriptor(BusinessEventDomain.PLUGIN, PluginTopics.events, EventScopeType.PLUGIN,
      setOf(EventScopeType.APPLICATION, EventScopeType.PLUGIN), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, false, "No plugin instances, class loaders, or capability credentials."),
    descriptor(BusinessEventDomain.LANGUAGE_SERVER, LanguageServerTopics.events, EventScopeType.LANGUAGE_SERVER,
      setOf(EventScopeType.PROJECT, EventScopeType.DOCUMENT, EventScopeType.LANGUAGE_SERVER), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, true, "No source code, hover text, or JSON-RPC payloads."),
    descriptor(BusinessEventDomain.GIT, GitTopics.events, EventScopeType.PROJECT,
      setOf(EventScopeType.WORKSPACE, EventScopeType.PROJECT), DeliveryMode.BROADCAST, ReliabilityLevel.ORDERED, 4_096, PrivacyTier.OPAQUE_IDENTIFIER, true, "No remote URLs, credentials, commit messages, or diff text."),
    descriptor(BusinessEventDomain.SEARCH, SearchTopics.events, EventScopeType.WORKSPACE,
      setOf(EventScopeType.WORKSPACE, EventScopeType.PROJECT), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, true, "No search terms, code excerpts, or complete index contents."),
    descriptor(BusinessEventDomain.ASSISTANT, AssistantTopics.events, EventScopeType.SESSION,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACCOUNT, EventScopeType.SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, true, "No prompts, completions, tool arguments, results, or private context."),
    descriptor(BusinessEventDomain.SECURITY, SecurityTopics.events, EventScopeType.ACCOUNT,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACCOUNT, EventScopeType.SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 1_024, PrivacyTier.OPAQUE_IDENTIFIER, false, "No passwords, private keys, tokens, certificate PEM, or personal data."),
    descriptor(BusinessEventDomain.PREVIEW, PreviewTopics.events, EventScopeType.CUSTOM,
      setOf(EventScopeType.WINDOW, EventScopeType.WORKSPACE, EventScopeType.DOCUMENT, EventScopeType.CUSTOM), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 2_048, PrivacyTier.OPAQUE_IDENTIFIER, false, "No WebView/renderer objects, DOM trees, private URLs, or property values."),
    descriptor(BusinessEventDomain.LIFECYCLE, LifecycleTopics.events, EventScopeType.APPLICATION,
      setOf(EventScopeType.APPLICATION, EventScopeType.ACTIVITY, EventScopeType.WINDOW, EventScopeType.SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 1_024, PrivacyTier.PUBLIC_STRUCTURAL, false, "No Android lifecycle owners, Activity, Context, or platform handles."),
    descriptor(BusinessEventDomain.COLLABORATION, CollaborationTopics.events, EventScopeType.SESSION,
      setOf(EventScopeType.WORKSPACE, EventScopeType.DOCUMENT, EventScopeType.SESSION), DeliveryMode.BROADCAST, ReliabilityLevel.EPHEMERAL, 4_096, PrivacyTier.OPAQUE_IDENTIFIER, true, "No collaboration text, CRDT/OT payloads, or personal profiles."),
  )

  private val byDomain: Map<BusinessEventDomain, DomainContractDescriptor<out Event>> =
    Collections.unmodifiableMap(EnumMap<BusinessEventDomain, DomainContractDescriptor<out Event>>(BusinessEventDomain::class.java).apply {
      descriptors.forEach { put(it.domain, it) }
    })

  private val byTopicId: Map<String, DomainContractDescriptor<out Event>> =
    Collections.unmodifiableMap(descriptors.associateBy { it.topic.id })

  /** All registered domain descriptors in enum declaration order. */
  public val all: List<DomainContractDescriptor<out Event>> =
    Collections.unmodifiableList(descriptors)

  /** Returns the single registered policy descriptor for a business domain. */
  public fun forDomain(domain: BusinessEventDomain): DomainContractDescriptor<out Event> =
    checkNotNull(byDomain[domain]) { "No contract descriptor registered for $domain" }

  /** Returns a descriptor by its exact stable Topic ID, or null when the ID is not registered. */
  public fun findByTopicId(topicId: String): DomainContractDescriptor<out Event>? =
    byTopicId[topicId]

  private fun <T : Event> descriptor(
    domain: BusinessEventDomain,
    topic: EventTopic<T>,
    primary: EventScopeType,
    allowed: Set<EventScopeType>,
    mode: DeliveryMode,
    reliability: ReliabilityLevel,
    maxBytes: Int,
    privacy: PrivacyTier,
    bulk: Boolean,
    prohibited: String,
  ): DomainContractDescriptor<T> = DomainContractDescriptor(
    domain = domain,
    topic = topic,
    primaryScopeType = primary,
    allowedScopeTypes = allowed,
    deliveryMode = mode,
    reliabilityLevel = reliability,
    payloadBudget = DomainPayloadBudget(maxBytes),
    privacyTier = privacy,
    requiresDedicatedBulkStream = bulk,
    prohibitedContentSummary = prohibited,
  )
}

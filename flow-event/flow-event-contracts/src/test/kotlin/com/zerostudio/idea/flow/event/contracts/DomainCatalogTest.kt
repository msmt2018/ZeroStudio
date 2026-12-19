package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.common.BusinessEventDomain
import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.contracts.common.DomainContractCatalog
import com.zerostudio.idea.flow.event.contracts.common.DomainContractDescriptor
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.delivery.DeliveryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainCatalogTest {
  @Test
  fun allEighteenDomainsHaveUniqueTopicsAndConsistentIndexes() {
    val all = DomainContractCatalog.all
    assertEquals(BusinessEventDomain.entries.size, all.size)
    assertEquals(18, all.map { it.topic.id }.toSet().size)
    assertEquals(BusinessEventDomain.entries.toSet(), all.map { it.domain }.toSet())

    all.forEach { descriptor ->
      assertEquals(descriptor.topic.schemaVersion, schemaVersionFor(descriptor.domain))
      assertTrue(descriptor.primaryScopeType in descriptor.allowedScopeTypes)
      assertTrue(descriptor.payloadBudget.maxBytes > 0)
      assertNotNull(DomainContractCatalog.findByTopicId(descriptor.topic.id))
      assertEquals(descriptor, DomainContractCatalog.forDomain(descriptor.domain))
      assertTrue(descriptor.deliveryMode == DeliveryMode.BROADCAST)
    }
  }

  @Test
  fun scopeSetIsDefensivelyImmutable() {
    val descriptor = DomainContractCatalog.forDomain(BusinessEventDomain.NETWORK)
    try {
      @Suppress("UNCHECKED_CAST")
      (descriptor.allowedScopeTypes as MutableSet<Any?>).clear()
      throw AssertionError("scope set must be immutable")
    } catch (_: UnsupportedOperationException) {
      // Expected: catalog policy cannot be mutated by consumers.
    }
    assertTrue(descriptor.primaryScopeType in descriptor.allowedScopeTypes)
  }

  private fun schemaVersionFor(domain: BusinessEventDomain): Int = when (domain) {
    BusinessEventDomain.INTERACTION -> ContractSchemaVersions.INTERACTION
    BusinessEventDomain.EDITOR -> ContractSchemaVersions.EDITOR
    BusinessEventDomain.WORKSPACE -> ContractSchemaVersions.WORKSPACE
    BusinessEventDomain.PROJECT_BUILD -> ContractSchemaVersions.PROJECT_BUILD
    BusinessEventDomain.TERMINAL -> ContractSchemaVersions.TERMINAL
    BusinessEventDomain.DEBUGGER -> ContractSchemaVersions.DEBUGGER
    BusinessEventDomain.NETWORK -> ContractSchemaVersions.NETWORK
    BusinessEventDomain.STORAGE -> ContractSchemaVersions.STORAGE
    BusinessEventDomain.SETTINGS -> ContractSchemaVersions.SETTINGS
    BusinessEventDomain.PLUGIN -> ContractSchemaVersions.PLUGIN
    BusinessEventDomain.LANGUAGE_SERVER -> ContractSchemaVersions.LANGUAGE_SERVER
    BusinessEventDomain.GIT -> ContractSchemaVersions.GIT
    BusinessEventDomain.SEARCH -> ContractSchemaVersions.SEARCH
    BusinessEventDomain.ASSISTANT -> ContractSchemaVersions.ASSISTANT
    BusinessEventDomain.SECURITY -> ContractSchemaVersions.SECURITY
    BusinessEventDomain.PREVIEW -> ContractSchemaVersions.PREVIEW
    BusinessEventDomain.LIFECYCLE -> ContractSchemaVersions.LIFECYCLE
    BusinessEventDomain.COLLABORATION -> ContractSchemaVersions.COLLABORATION
  }
}

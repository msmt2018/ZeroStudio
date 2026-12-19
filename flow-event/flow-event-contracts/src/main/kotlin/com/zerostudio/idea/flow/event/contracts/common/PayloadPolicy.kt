package com.zerostudio.idea.flow.event.contracts.common

/** Semantic category of a contract payload. */
public enum class ContractKind { FACT, STATE, PROGRESS, COORDINATION, TERMINAL_OUTCOME }

/** Privacy classification for contract metadata and payload fields. */
public enum class PrivacyTier { PUBLIC_STRUCTURAL, OPAQUE_IDENTIFIER, LEXICAL_LOCAL, SENSITIVE_EXCLUDED }

/** Soft upper bound for one event payload; it is a governance budget, not runtime enforcement. */
public data class DomainPayloadBudget(public val maxBytes: Int) {
  init { require(maxBytes > 0) { "maxBytes must be positive" } }
}

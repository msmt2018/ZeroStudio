# AI Model Registry

An independent model metadata registry inspired by the behavior of the legacy ChatAI ModelDsl and ModelRegistry. This module does not copy legacy source and has no dependency on core/chatai/ai.

## Rule model

- Exact model ID match.
- Ordered token sequence matching with case-insensitive alternatives.
- Token regex matching.
- Explicit include/exclude matching.
- Priority, then match specificity, then stable rule ID ordering.
- Rule metadata can supply model kind, modalities, capabilities and optional limits.

## Evidence precedence

1. Explicit user overrides (overriddenFields) are immutable to inference.
2. Provider-supplied capabilities (PROVIDER_METADATA / PROTOCOL_VERIFIED) are authoritative.
3. Heuristic registry rules fill only unknown metadata.
4. Heuristic capabilities retain CapabilityEvidence.UNKNOWN; callers must not present them as verified facts.

The default rules intentionally avoid inventing context-window and output-token limits. They provide conservative family hints only. Provider metadata or explicit user input must supply exact limits.

## Usage

    val resolution = DefaultModelRules.registry.resolve(providerModel)
    val modelWithHints = resolution.model
    val matchedRuleIds = resolution.matchedRules.map { it.ruleId }

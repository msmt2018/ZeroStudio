package com.zerostudio.idea.editor.api.language

/**
 * Result of resolving a local syntax provider for a language session.
 *
 * Unavailable is distinct from a successful empty token result: it means no provider can serve
 * this language/session and the caller may choose another rendering strategy.
 */
sealed interface SyntaxHighlightDispatchResult {
  data object Unavailable : SyntaxHighlightDispatchResult

  data class Completed(
    val result: SyntaxHighlightResult,
  ) : SyntaxHighlightDispatchResult
}

/** Raised when a provider violates the versioned syntax result contract. */
class SyntaxHighlightProviderContractException(message: String) : IllegalStateException(message)

/** Raised when a provider returns a result for a superseded request. */
class StaleSyntaxHighlightResultException(
  val request: SyntaxHighlightRequest,
  val result: SyntaxHighlightResult,
) : IllegalStateException(
  "Syntax provider returned document version/range " +
    result.documentVersion + "/" + result.requestedRange + " for request " +
    request.documentVersion + "/" + request.range,
)

/**
 * Resolves and validates syntax-provider execution for a language session.
 *
 * This class deliberately does not own parser state or document snapshots. The selected provider
 * (the Windbell TSH adapter for local parsing) must obtain a stable snapshot for the requested
 * version and perform native-coordinate mapping without flattening the document. The router is
 * the publication boundary: it rejects late results and provider identity mismatches before
 * exposing tokens to editor rendering.
 */
class SyntaxHighlightRouter {
  suspend fun highlight(
    session: LanguageSession,
    request: SyntaxHighlightRequest,
  ): SyntaxHighlightDispatchResult {
    val provider = session.syntaxHighlightProvider
    if (provider == null) {
      if (session.capabilities.syntaxHighlighting) {
        throw SyntaxHighlightProviderContractException(
          "Language session advertises syntax highlighting without a provider",
        )
      }
      return SyntaxHighlightDispatchResult.Unavailable
    }

    if (!session.capabilities.syntaxHighlighting) {
      throw SyntaxHighlightProviderContractException(
        "Language session exposes a syntax provider while syntax highlighting is disabled",
      )
    }
    if (!provider.supports(session.descriptor)) {
      return SyntaxHighlightDispatchResult.Unavailable
    }

    val result = provider.highlight(request)
    if (!result.isFor(request)) {
      throw StaleSyntaxHighlightResultException(request, result)
    }
    if (result.tokens.size > request.maximumTokens) {
      throw SyntaxHighlightProviderContractException(
        "Provider returned " + result.tokens.size + " tokens; request budget is " +
          request.maximumTokens,
      )
    }
    if (result.estimatedResultBytes > request.maximumEstimatedResultBytes) {
      throw SyntaxHighlightProviderContractException(
        "Provider result estimate " + result.estimatedResultBytes +
          " bytes exceeds request budget " + request.maximumEstimatedResultBytes,
      )
    }
    if (result.providerId != provider.providerId) {
      throw SyntaxHighlightProviderContractException(
        "Result provider ID '" + result.providerId + "' does not match '" +
          provider.providerId + "'",
      )
    }
    return SyntaxHighlightDispatchResult.Completed(result)
  }
}

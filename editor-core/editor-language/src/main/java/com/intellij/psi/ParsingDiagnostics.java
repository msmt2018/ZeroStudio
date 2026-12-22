package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.PsiBuilder;
import com.zerostudio.idea.editor.language.psi.runtime.PsiExtensionRegistry;

/**
 * Reports parser timing to explicitly registered ZeroStudio diagnostics sinks.
 * The API does not look up ApplicationManager or an IDE service container.
 */
public final class ParsingDiagnostics {
  private ParsingDiagnostics() {
  }

  public static PsiExtensionRegistry.Registration registerHandler(
      ParserDiagnosticsHandler handler, int priority) {
    return PsiExtensionRegistry.global().registerGlobal(
        ParserDiagnosticsHandler.class, handler, priority);
  }

  public static void registerParse(PsiBuilder builder, Language language, long parsingTimeNs) {
    if (builder == null) throw new NullPointerException("builder");
    if (language == null) throw new NullPointerException("language");
    if (parsingTimeNs < 0) throw new IllegalArgumentException("parsingTimeNs must be non-negative");
    for (ParserDiagnosticsHandler handler :
        PsiExtensionRegistry.global().extensions(ParserDiagnosticsHandler.class)) {
      handler.registerParse(builder, language, parsingTimeNs);
    }
  }

  @FunctionalInterface
  public interface ParserDiagnosticsHandler {
    void registerParse(PsiBuilder builder, Language language, long parsingTimeNs);
  }
}

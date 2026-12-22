package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

import java.util.Objects;

/**
 * Converts host-language literal text into decoded embedded-language text and
 * maps decoded offsets back to the original host range.
 */
public abstract class LiteralTextEscaper<T extends PsiLanguageInjectionHost> {
  protected final T myHost;

  protected LiteralTextEscaper(T host) {
    myHost = Objects.requireNonNull(host, "host");
  }

  public abstract boolean decode(TextRange rangeInsideHost, StringBuilder outChars);

  public abstract int getOffsetInHost(int offsetInDecoded, TextRange rangeInsideHost);

  public TextRange getRelevantTextRange() {
    return TextRange.from(0, myHost.getTextLength());
  }

  public abstract boolean isOneLine();

  public static <T extends PsiLanguageInjectionHost> LiteralTextEscaper<T> createSimple(T element) {
    return createSimple(element, true);
  }

  public static <T extends PsiLanguageInjectionHost> LiteralTextEscaper<T> createSimple(
      T element, boolean isOneLine) {
    Objects.requireNonNull(element, "element");
    return new LiteralTextEscaper<T>(element) {
      @Override
      public boolean decode(TextRange rangeInsideHost, StringBuilder outChars) {
        Objects.requireNonNull(rangeInsideHost, "rangeInsideHost");
        Objects.requireNonNull(outChars, "outChars");
        if (!getRelevantTextRange().contains(rangeInsideHost)) {
          throw new IllegalArgumentException("Decode range is outside the host's relevant text range");
        }
        outChars.append(rangeInsideHost.substring(myHost.getText()));
        return true;
      }

      @Override
      public int getOffsetInHost(int offsetInDecoded, TextRange rangeInsideHost) {
        if (offsetInDecoded < 0 || offsetInDecoded >= rangeInsideHost.getLength()) return -1;
        if (!getRelevantTextRange().contains(rangeInsideHost)) return -1;
        return rangeInsideHost.getStartOffset() + offsetInDecoded;
      }

      @Override
      public boolean isOneLine() {
        return isOneLine;
      }
    };
  }
}

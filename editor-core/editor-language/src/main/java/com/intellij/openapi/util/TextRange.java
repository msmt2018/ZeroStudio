package com.intellij.openapi.util;

import java.io.Serializable;
import java.util.Objects;

/**
 * Immutable half-open range in UTF-16 document coordinates.
 *
 * <p>This is a ZeroStudio-owned value type. It deliberately has no dependency on
 * IntelliJ Platform classes or document storage. The owning Document snapshot
 * remains responsible for translating offsets to encoded byte positions.</p>
 */
public final class TextRange implements Serializable {
  private static final long serialVersionUID = 1L;

  public static final TextRange EMPTY_RANGE = new TextRange(0, 0);

  private final int startOffset;
  private final int endOffset;

  public TextRange(int startOffset, int endOffset) {
    if (startOffset < 0) {
      throw new IllegalArgumentException("startOffset must be non-negative: " + startOffset);
    }
    if (endOffset < startOffset) {
      throw new IllegalArgumentException(
          "endOffset must be greater than or equal to startOffset: "
              + startOffset + ".." + endOffset);
    }
    this.startOffset = startOffset;
    this.endOffset = endOffset;
  }

  public static TextRange create(int startOffset, int endOffset) {
    return startOffset == 0 && endOffset == 0
        ? EMPTY_RANGE
        : new TextRange(startOffset, endOffset);
  }

  public static TextRange from(int startOffset, int length) {
    if (length < 0) {
      throw new IllegalArgumentException("length must be non-negative: " + length);
    }
    return create(startOffset, Math.addExact(startOffset, length));
  }

  public int getStartOffset() {
    return startOffset;
  }

  public int getEndOffset() {
    return endOffset;
  }

  public int getLength() {
    return endOffset - startOffset;
  }

  public boolean isEmpty() {
    return startOffset == endOffset;
  }

  public boolean contains(int offset) {
    return offset >= startOffset && offset < endOffset;
  }

  public boolean contains(TextRange range) {
    Objects.requireNonNull(range, "range");
    return range.startOffset >= startOffset && range.endOffset <= endOffset;
  }

  public boolean intersects(TextRange range) {
    Objects.requireNonNull(range, "range");
    return startOffset < range.endOffset && range.startOffset < endOffset;
  }

  public TextRange intersection(TextRange range) {
    Objects.requireNonNull(range, "range");
    int start = Math.max(startOffset, range.startOffset);
    int end = Math.min(endOffset, range.endOffset);
    return end < start ? null : create(start, end);
  }

  public TextRange shiftRight(int delta) {
    if (delta == 0) return this;
    return create(Math.addExact(startOffset, delta), Math.addExact(endOffset, delta));
  }

  public TextRange grown(int delta) {
    int start = Math.subtractExact(startOffset, delta);
    int end = Math.addExact(endOffset, delta);
    return create(start, end);
  }

  public TextRange cutOut(TextRange subRange) {
    Objects.requireNonNull(subRange, "subRange");
    if (!contains(subRange)) {
      throw new IllegalArgumentException("Subrange is outside this range: " + subRange);
    }
    return create(subRange.startOffset - startOffset, subRange.endOffset - startOffset);
  }

  public String substring(CharSequence text) {
    Objects.requireNonNull(text, "text");
    if (endOffset > text.length()) {
      throw new IndexOutOfBoundsException(
          "Range " + this + " exceeds text length " + text.length());
    }
    return text.subSequence(startOffset, endOffset).toString();
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) return true;
    if (!(other instanceof TextRange)) return false;
    TextRange that = (TextRange) other;
    return startOffset == that.startOffset && endOffset == that.endOffset;
  }

  @Override
  public int hashCode() {
    return 31 * startOffset + endOffset;
  }

  @Override
  public String toString() {
    return "[" + startOffset + "," + endOffset + ")";
  }
}

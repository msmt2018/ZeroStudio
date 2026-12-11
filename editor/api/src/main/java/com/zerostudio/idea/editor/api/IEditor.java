/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.editor.api;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.zerostudio.idea.models.Position;
import com.zerostudio.idea.models.Range;
import io.github.rosemoe.sora.text.CharPosition;
import java.io.File;

/**
 * Legacy editor access contract.
 *
 * <p>This interface is retained for compatibility with the deprecated View/Sora editor stack.
 * The Compose editor uses the independent contracts in {@code editor-core/editor-api}; new
 * capabilities must not be added here as a substitute for that API.
 *
 * @author Akash Yadav
 */
public interface IEditor {

  String KEY_FILE = "ide.editor.file";

  /** @return The file currently associated with this editor, or {@code null} when untitled. */
  @Nullable
  File getFile();

  /**
   * Whether the current in-memory content differs from the last saved state.
   *
   * @return {@code true} when modified.
   */
  boolean isModified();

  /**
   * Returns the logical line count.
   *
   * @return A positive line count while the editor is available, or {@code -1} after release.
   */
  int getLineCount();

  /**
   * Returns the number of UTF-16 code units in a logical line, excluding its line separator.
   *
   * @param line Zero-based logical line.
   * @return The column count, or {@code -1} when the line is invalid or the editor is unavailable.
   */
  int getColumnCount(int line);

  /** Set the cursor/selection to the supplied zero-based document position. */
  void setSelection(@NonNull Position position);

  /** Set the selection to the supplied range, preserving its anchor/caret direction. */
  default void setSelection(@NonNull Range range) {
    setSelection(range.getStart(), range.getEnd());
  }

  /** Set the selection to the supplied start and end positions. */
  void setSelection(@NonNull Position start, @NonNull Position end);

  /** Set the selection around a Sora character position. */
  default void setSelectionAround(@NonNull CharPosition position) {
    setSelectionAround(position.getLine(), position.getColumn());
  }

  /** Set the selection around a document position. */
  default void setSelectionAround(@NonNull Position position) {
    setSelectionAround(position.getLine(), position.getColumn());
  }

  /**
   * Place the cursor at the requested line/column, clamping both coordinates to the document.
   *
   * @param line Zero-based logical line.
   * @param column Zero-based UTF-16 column.
   */
  void setSelectionAround(int line, int column);

  /** @return The current selection range, or {@link Range#NONE} when unavailable. */
  @NonNull
  Range getSelectionRange();

  /** @return The current cursor position, or {@link Position#NONE} when unavailable. */
  @NonNull
  Position getCursorPosition();

  /**
   * Clamp the supplied range's line, column and derived index coordinates to the current document.
   * The supplied range is updated in place; its anchor/caret direction is preserved.
   */
  void validateRange(@NonNull Range range);

  /** @return Whether the supplied range is valid and non-empty in the current document. */
  default boolean isValidRange(@NonNull Range range) {
    return isValidRange(range, false);
  }

  /**
   * Checks whether both endpoints are valid and ordered.
   *
   * @param range Range to validate; {@code null} is invalid.
   * @param allowColumnEqual Whether a column equal to its line's column count is allowed.
   */
  boolean isValidRange(@Nullable Range range, boolean allowColumnEqual);

  /** @return Whether the supplied position is valid in the current document. */
  default boolean isValidPosition(@NonNull Position position) {
    return isValidPosition(position, false);
  }

  /**
   * Checks whether the supplied line/column pair is valid.
   *
   * @param position Position to validate; {@code null} is invalid.
   * @param allowColumnEqual Whether a column equal to its line's column count is allowed.
   */
  boolean isValidPosition(@Nullable Position position, boolean allowColumnEqual);

  /** @return Whether the zero-based line exists in the current document. */
  boolean isValidLine(int line);

  /** @return Whether the zero-based column exists in the requested line. */
  default boolean isValidColumn(int line, int column) {
    return isValidColumn(line, column, false);
  }

  /**
   * Checks whether the requested line/column pair is valid.
   *
   * @param line Zero-based logical line.
   * @param column Zero-based UTF-16 column.
   * @param allowColumnEqual Whether the column may equal the line's column count.
   */
  boolean isValidColumn(int line, int column, boolean allowColumnEqual);

  /**
   * Append a snapshot of the supplied text at the end of the document.
   *
   * <p>The returned value is the zero-based line where the append began when it was committed
   * synchronously. {@code -1} means the editor is unavailable or the append was queued for retry;
   * callers must not interpret that value as a successful immediate append.
   *
   * @param text Text to append; {@code null} is treated as empty input.
   * @return The starting line, or {@code -1} when the append is deferred/unavailable.
   */
  int append(@Nullable CharSequence text);

  /**
   * Replaces the complete document content. Implementations must snapshot mutable input before
   * applying it so subsequent caller mutations cannot change the committed text.
   *
   * @param newContent Replacement content; {@code null} is treated as empty content.
   */
  void replaceContent(@Nullable CharSequence newContent);

  /** Move the primary cursor to the end of the document. */
  void goToEnd();
}

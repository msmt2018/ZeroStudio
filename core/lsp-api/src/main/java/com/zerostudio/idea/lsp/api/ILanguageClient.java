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

package com.zerostudio.idea.lsp.api;

import androidx.annotation.Nullable;
import com.zerostudio.idea.lsp.models.CodeActionItem;
import com.zerostudio.idea.lsp.models.Command;
import com.zerostudio.idea.lsp.models.DiagnosticItem;
import com.zerostudio.idea.lsp.models.DiagnosticResult;
import com.zerostudio.idea.lsp.models.PerformCodeActionParams;
import com.zerostudio.idea.lsp.models.LogMessageParams;
import com.zerostudio.idea.lsp.models.ShowMessageParams;
import com.zerostudio.idea.lsp.models.WorkDoneProgressBegin;
import com.zerostudio.idea.lsp.models.WorkDoneProgressEnd;
import com.zerostudio.idea.lsp.models.WorkDoneProgressReport;
import com.zerostudio.idea.lsp.models.WorkspaceEdit;
import com.zerostudio.idea.lsp.models.ShowDocumentParams;
import com.zerostudio.idea.lsp.models.ShowDocumentResult;
import com.zerostudio.idea.models.Location;
import java.io.File;
import java.util.List;

/**
 * A language client handles notifications and events from a {@link ILanguageServer}.
 *
 * @author Akash Yadav
 */
public interface ILanguageClient {

  /**
   * Publish the diagnostics result (allow the user to see them).
   *
   * @param result The diagnostic result.
   */
  void publishDiagnostics(DiagnosticResult result);

  /**
   * Get the diagnostic item in the given file at the given character position.
   *
   * @param file   The file to search diagnostics in.
   * @param line   The line.
   * @param column The column.
   * @return The diagnostic item or <code>null</code> if none was found.
   */
  @Nullable
  DiagnosticItem getDiagnosticAt(File file, int line, int column);

  /**
   * Perform the given code action.
   *
   * @param params The parameters describing the actions to perform.
   */
  void performCodeAction(PerformCodeActionParams params);

  default void performCodeAction(CodeActionItem actionItem) {
    if (actionItem == null) {
      return;
    }
    performCodeAction(new PerformCodeActionParams(actionItem));
  }

  /**
   * Perform the given code action.
   *
   * @param file       The file in which the given action must be performed.
   * @param actionItem The action item describing the action.
   */
  @Deprecated
  default void performCodeAction(File file, CodeActionItem actionItem) {
    performCodeAction(actionItem);
  }

  /**
   * Notification sent by the language server to tell the client that it should open the given file
   * and select the range from the params.
   *
   * @param params The params for showing the document.
   * @return The result of the show document request. Servers can use this result to perform further
   * action.
   */
  ShowDocumentResult showDocument(ShowDocumentParams params);

  /**
   * Notification sent by the language server to tell teh client client to show the given locations
   * to the user.
   *
   * @param locations The location to show.
   */
  void showLocations(List<Location> locations);


  /** Execute a command returned by server (completion/codeAction/codeLens/etc). */
  default void executeCommand(@Nullable Command command) {}

  /** Apply a workspace edit (documentChanges/resource operations). */
  default boolean applyWorkspaceEdit(WorkspaceEdit edit) {
    return false;
  }

  /** Show a user-visible message from server. */
  default void showMessage(ShowMessageParams params) {}

  /** Log message from server. */
  default void logMessage(LogMessageParams params) {}

  /** Work done progress lifecycle. */
  default void workDoneProgressBegin(WorkDoneProgressBegin params) {}

  default void workDoneProgressReport(WorkDoneProgressReport params) {}

  default void workDoneProgressEnd(WorkDoneProgressEnd params) {}

}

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

package com.zerostudio.idea.editor.ui;

import static com.zerostudio.idea.editor.R.attr;

import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.zerostudio.idea.lsp.models.MarkupContent;
import com.zerostudio.idea.lsp.models.SignatureHelp;
import com.zerostudio.idea.lsp.models.SignatureInformation;
import com.zerostudio.idea.utils.ResourceUtilsKt;
import io.github.rosemoe.sora.event.SelectionChangeEvent;
import io.github.rosemoe.sora.widget.base.EditorPopupWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An {@link EditorPopupWindow} used to show signature help.
 *
 * @author Akash Yadav
 */
public class SignatureHelpWindow extends BaseEditorWindow {

  private static final Logger LOG = LoggerFactory.getLogger(SignatureHelpWindow.class);

  private static final int SIGNATURE_KEYWORD_COLOR = 0xFF5C1D27;
  private static final int ACTIVE_PARAMETER_KEYWORD_COLOR = 0xFF1D205C;

  /**
   * Create a signature help popup window for editor
   *
   * @param editor The editor.
   */
  public SignatureHelpWindow(@NonNull IDEEditor editor) {
    super(editor);

    editor.subscribeEvent(
        SelectionChangeEvent.class,
        (event, unsubscribe) -> {
          if (isShowing()) {
            dismiss();
          }
        });
  }

  public void setupAndDisplay(SignatureHelp signature) {
    if (signature == null || signature.getSignatures().isEmpty()) {
      if (isShowing()) {
        dismiss();
      }

      return;
    }

    final var signatureText = createSignatureText(signature);

    if (signatureText == null) {
      return;
    }

    this.text.setText(signatureText);
    displayWindow();
  }

  @Nullable
  private CharSequence createSignatureText(@NonNull SignatureHelp signature) {
    final var signatures = signature.getSignatures();
    final var activeSignature = signature.getActiveSignature();
    final var activeParameter = signature.getActiveParameter();
    final SpannableStringBuilder sb = new SpannableStringBuilder();

    if (activeSignature < 0) {
      LOG.debug("activeSignature is invalid: {}", activeSignature);
      return null;
    }

    var count = signatures.size();
    if (activeSignature >= count) {
      LOG.debug("Active signature is invalid. Size is {}", count);
      return null;
    }

    // remove all with non-applicable signatures
    signatures.removeIf(
        info -> {
          final var remove = activeParameter >= info.getParameters().size();
          if (remove) {
            LOG.debug("Removing {} params={} active={}", info, info.getParameters().size(),
                activeParameter);
          }
          return remove;
        });

    count = signatures.size();
    for (var i = 0; i < count; i++) {
      final var info = signatures.get(i);
      formatSignature(info, activeParameter, sb);
      appendDocumentation(info.getDocumentation(), sb);
      if (i != count - 1) {
        sb.append('\n').append('\n');
      }
    }

    return sb;
  }

  /**
   * Formats (highlights) a method signature
   *
   * @param signature  Signature information
   * @param paramIndex Currently active parameter index
   * @param result     The builder to append spanned text to.
   */
  private void formatSignature(
      @NonNull SignatureInformation signature,
      int paramIndex,
      SpannableStringBuilder result) {

    String name = signature.getLabel();
    final var indexOfParen = name.indexOf("(");
    if (indexOfParen > 0) {
      name = name.substring(0, indexOfParen);
    }

    final var foreground = SIGNATURE_KEYWORD_COLOR;
    final var paramSelected = ACTIVE_PARAMETER_KEYWORD_COLOR;
    final var operators = foreground;

    result.append(
        name, new ForegroundColorSpan(foreground), SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
    result.append(
        "(", new ForegroundColorSpan(operators), SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);

    var params = signature.getParameters();
    for (int i = 0; i < params.size(); i++) {
      int color = i == paramIndex ? paramSelected : foreground;
      final var info = params.get(i);
      if (i == params.size() - 1) {
        result.append(
            info.getLabel(),
            new ForegroundColorSpan(color),
            SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
      } else {
        result.append(
            info.getLabel(),
            new ForegroundColorSpan(color),
            SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        result.append(
            ",",
            new ForegroundColorSpan(operators),
            SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        result.append(" ");
      }
    }
    result.append(
        ")", new ForegroundColorSpan(operators), SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
  }

  private void appendDocumentation(@Nullable MarkupContent documentation, @NonNull SpannableStringBuilder result) {
    if (documentation == null || documentation.getValue() == null || documentation.getValue().isBlank()) {
      return;
    }

    final var foreground =
        ResourceUtilsKt.resolveAttr(getEditor().getContext(), attr.colorOnSecondaryContainer);
    result.append('\n');
    result.append(
        documentation.getValue(),
        new ForegroundColorSpan(foreground),
        SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
  }
}

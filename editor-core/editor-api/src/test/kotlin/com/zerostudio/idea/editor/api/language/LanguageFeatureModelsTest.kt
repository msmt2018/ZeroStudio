package com.zerostudio.idea.editor.api.language

import org.junit.Assert.assertThrows
import org.junit.Test

class LanguageFeatureModelsTest {
  @Test
  fun characterTriggerRequiresTriggerCharacter() {
    assertThrows(IllegalArgumentException::class.java) {
      SignatureHelpContext(SignatureTriggerKind.CHARACTER)
    }
  }

  @Test
  fun activeSignatureParameterMustBeInRange() {
    assertThrows(IllegalArgumentException::class.java) {
      SignatureHelp(
        signatures = listOf(SignatureInformation("f(x)", parameters = listOf(ParameterInformation("x")))),
        activeParameter = 1,
      )
    }
  }

  @Test
  fun completionRequiresVisibleLabel() {
    assertThrows(IllegalArgumentException::class.java) {
      CompletionItem(label = "")
    }
  }

  @Test
  fun codeActionRequiresTitle() {
    assertThrows(IllegalArgumentException::class.java) {
      CodeAction(title = "")
    }
  }

  @Test
  fun hoverRequiresAtLeastOneContentBlock() {
    assertThrows(IllegalArgumentException::class.java) {
      HoverInformation(emptyList())
    }
  }
}

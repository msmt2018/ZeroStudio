package com.zerostudio.idea.editor.language.psi

/** Context selecting a provider-specific description of an element. */
open class ElementDescriptionLocation {
  open fun getDefaultProvider(): ElementDescriptionProvider? = null
}

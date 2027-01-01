package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.Language

/**
 * Per-editor Language facade that applies EditorConfig indentation semantics without requiring
 * host languages to implement a ZeroStudio-specific interface.
 *
 * All analysis, completion, formatting, symbol-pair and lifecycle behavior remains delegated to
 * the original Sora Language instance. Only useTab() is overridden for generic languages.
 */
internal class ZeroEditorLanguageAdapter(
    val delegate: Language,
    useTabs: Boolean? = null,
) : Language by delegate {

    @Volatile
    private var configuredUseTabs: Boolean? = useTabs

    fun configureIndentation(useTabs: Boolean?, tabSize: Int) {
        require(tabSize in 1..32) { "tabSize must be between 1 and 32" }
        configuredUseTabs = useTabs
        if (useTabs != null && delegate is ZeroEditorConfigurableLanguage) {
            delegate.applyIndentation(useTabs, tabSize)
        }
    }

    override fun useTab(): Boolean = configuredUseTabs ?: delegate.useTab()
}

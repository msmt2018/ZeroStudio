package com.zerostudio.idea.actions.core.presentation

import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface

/** Resolves the final renderer-neutral style for a registered action. */
object ActionPresentationResolver {
  fun resolve(
    definition: ActionDefinition,
    surface: ActionSurface,
    tokens: ActionPresentationTokens,
    reducedMotion: Boolean = false,
  ): ActionStyleTokens = tokens.resolve(
    surface = surface,
    kind = definition.presentationKind,
    actionOverride = definition.presentationOverride,
    reducedMotion = reducedMotion,
  )
}

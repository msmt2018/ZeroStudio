package com.zerostudio.idea.actions.compose.menubar.registry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Feature-owned contribution contract.
 *
 * Each feature implements this interface in its own source file and registers only its own menu
 * contribution. The returned handle is closed automatically when the provider leaves composition.
 */
fun interface ActionMenuBarMenuProvider {
    fun register(registry: ActionMenuBarRegistry): ActionMenuBarRegistration
}

/**
 * Installs one feature-owned provider for the lifetime of the current composition scope.
 *
 * This helper is intentionally small: it does not discover providers, enumerate features, or
 * centralize menu definitions in an Activity. The feature chooses where its provider is mounted.
 */
@Composable
fun RegisterActionMenuBarProvider(
    registry: ActionMenuBarRegistry,
    provider: ActionMenuBarMenuProvider,
) {
    DisposableEffect(registry, provider) {
        val registration = provider.register(registry)
        onDispose { registration.close() }
    }
}

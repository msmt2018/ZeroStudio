package com.zerostudio.idea.editor.api

import com.zerostudio.idea.actions.core.provider.ActionProviderRegistration
import com.zerostudio.idea.actions.core.runtime.ActionRuntime

/**
 * Registers ZeroEditor's multi-cursor commands in the host-owned Actions Core runtime.
 *
 * The host owns the returned registration and must close it when the corresponding editor feature
 * scope ends. The provider retains only the gateway contract; editor/session resolution remains
 * the host gateway's responsibility. Calling this function does not enable multi-cursor editing.
 */
fun ActionRuntime.registerZeroEditorMultiCursorActions(
    gateway: ZeroEditorMultiCursorActionGateway,
): ActionProviderRegistration = registerProvider(
    ZeroEditorMultiCursorActionProvider(gateway),
)

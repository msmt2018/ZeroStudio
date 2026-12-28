package com.zerostudio.idea.terminal.runtime.backend.api

data class TerminalBackendDescriptor(
    val id: TerminalBackendId,
    val requiresRoot: Boolean,
    val supportsInteractiveSessions: Boolean,
    val supportsRootfsMounts: Boolean,
)

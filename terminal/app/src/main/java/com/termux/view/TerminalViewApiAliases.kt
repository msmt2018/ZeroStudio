package com.termux.view

import com.zerostudio.idea.terminal.view.TerminalView as ZeroTerminalView
import com.zerostudio.idea.terminal.view.TerminalViewClient as ZeroTerminalViewClient

/**
 * Source-compatibility aliases for the legacy terminal view package.
 *
 * The actual Android View and client contract are owned by the ZeroStudio terminal-view module.
 */
typealias TerminalView = ZeroTerminalView
typealias TerminalViewClient = ZeroTerminalViewClient

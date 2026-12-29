package com.termux.terminal

import com.zerostudio.idea.terminal.terminal.TerminalColors as ZeroTerminalColors
import com.zerostudio.idea.terminal.terminal.TerminalEmulator as ZeroTerminalEmulator
import com.zerostudio.idea.terminal.terminal.TerminalSession as ZeroTerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient as ZeroTerminalSessionClient

/**
 * Source-compatibility aliases for the legacy terminal package.
 *
 * The implementation lives in the ZeroStudio-owned terminal emulator module. Keeping these
 * aliases at the app boundary lets existing Kotlin consumers migrate incrementally without
 * duplicating emulator classes or changing runtime type identity.
 */
typealias TerminalColors = ZeroTerminalColors
typealias TerminalEmulator = ZeroTerminalEmulator
typealias TerminalSession = ZeroTerminalSession
typealias TerminalSessionClient = ZeroTerminalSessionClient

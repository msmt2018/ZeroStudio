@file:Suppress("unused")

package com.zerostudio.idea

/**
 * Compatibility alias for source files that still import the former shared R package.
 *
 * The connection library now owns its resources under
 * `com.zerostudio.idea.adb.connection`. Keeping this typealias avoids duplicating
 * resource declarations or rewriting unrelated feature source files while allowing
 * all existing Kotlin imports of `com.zerostudio.idea.R` to resolve to the
 * connection module's generated resource class.
 */
typealias R = com.zerostudio.idea.adb.connection.R

package com.zerostudio.idea.terminal

import android.content.Context
import com.zerostudio.idea.utils.Environment
import java.util.LinkedHashMap

/**
 * Compatibility adapter for legacy call sites.
 * All variable names and values are owned by core/common Environment.
 * New terminal code should call Environment.putEnvironment() directly.
 */
@Deprecated("Use core/common Environment directly")
internal object TerminalProcessEnvironment {
    fun create(context: Context): LinkedHashMap<String, String> {
        Environment.init(context.applicationContext)
        return LinkedHashMap<String, String>().apply {
            Environment.putEnvironment(this, false)
        }
    }

    fun buildPath(vararg values: String?): String = Environment.buildPath(*values)

    fun putAssignments(target: MutableMap<String, String>, assignments: Iterable<String>) {
        Environment.putAssignments(target, assignments)
    }
}

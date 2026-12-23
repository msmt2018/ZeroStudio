package com.zerostudio.idea.terminal

import com.zerostudio.idea.terminal.libcommons.application
import java.io.File

/**
 * Small compatibility surface for terminal code that previously lived in the
 * standalone Termux application module.
 */
object App {
    companion object {
        @JvmStatic
        fun getTempDir(): File {
            val app = requireNotNull(application) {
                "Terminal application has not been attached"
            }
            return File(app.cacheDir, "terminal/tmp").apply {
                if (!exists() && !mkdirs()) {
                    throw IllegalStateException("Unable to create terminal temp directory: $absolutePath")
                }
            }
        }
    }
}

package com.zerostudio.idea.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.zerostudio.idea.terminal.ui.TerminalProductScreen

/** Host entry point for the terminal product; Linux processes remain owned by Terminal Runtime. */
class TerminalRuntimeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                TerminalProductScreen(onBack = { finish() })
            }
        }
    }
}

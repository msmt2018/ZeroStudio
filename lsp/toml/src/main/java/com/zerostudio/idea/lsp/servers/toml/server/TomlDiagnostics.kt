package com.zerostudio.idea.lsp.servers.toml.server

import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import java.nio.file.Path

/** Lightweight TOML syntax diagnostics independent of the generic LSP model module. */
object TomlDiagnostics {
    fun compute(file: Path, content: String): List<TomlDiagnostic> {
        if (content.isBlank()) return emptyList()
        val diagnostics = mutableListOf<TomlDiagnostic>()
        val definedKeys = mutableSetOf<String>()
        var currentTablePrefix = ""

        content.lines().forEachIndexed { lineIndex, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed

            if (line.startsWith("[")) {
                if (line.endsWith("]")) {
                    val tableName = line.substring(1, line.length - 1).trim()
                    currentTablePrefix = if (tableName.startsWith("[")) {
                        tableName.substring(1, tableName.length - 1).trim() + "."
                    } else {
                        "$tableName."
                    }
                    definedKeys.clear()
                } else {
                    diagnostics += createDiagnostic(
                        lineIndex,
                        rawLine,
                        "Unclosed table header. Expected ']'",
                        "toml.unclosed.table",
                        TomlDiagnosticSeverity.ERROR,
                        rawLine.indexOf('[').coerceAtLeast(0),
                    )
                }
                return@forEachIndexed
            }

            val equalsCount = rawLine.count { it == '=' }
            if (equalsCount == 0) {
                diagnostics += createDiagnostic(lineIndex, rawLine, "Expected '=' in key-value pair", "toml.missing.equals", TomlDiagnosticSeverity.ERROR)
            } else if (equalsCount > 1) {
                diagnostics += createDiagnostic(lineIndex, rawLine, "Multiple '=' characters in a key-value pair are not allowed", "toml.too.many.equals", TomlDiagnosticSeverity.WARNING)
            } else {
                val equalsIndex = rawLine.indexOf('=')
                val key = rawLine.substring(0, equalsIndex).trim()
                val value = rawLine.substring(equalsIndex + 1).trim()

                if (key.isBlank()) {
                    diagnostics += createDiagnostic(lineIndex, rawLine, "Missing key before '='", "toml.missing.key", TomlDiagnosticSeverity.ERROR, equalsIndex, 1)
                } else {
                    val fullKey = if (currentTablePrefix.isEmpty()) key else "$currentTablePrefix$key"
                    if (!definedKeys.add(fullKey)) {
                        diagnostics += createDiagnostic(lineIndex, rawLine, "Duplicate key '$key'", "toml.duplicate.key", TomlDiagnosticSeverity.ERROR, 0, key.length)
                    }
                }
                if (value.isBlank()) {
                    diagnostics += createDiagnostic(lineIndex, rawLine, "Missing value after '='", "toml.missing.value", TomlDiagnosticSeverity.ERROR, equalsIndex, 1)
                }
            }
        }
        return diagnostics
    }

    private fun createDiagnostic(
        line: Int,
        lineText: String,
        message: String,
        code: String,
        severity: TomlDiagnosticSeverity,
        startColumn: Int = 0,
        length: Int = lineText.length,
    ) = TomlDiagnostic(
        message = message,
        code = code,
        range = Range(
            Position(line, startColumn.coerceIn(0, lineText.length)),
            Position(line, (startColumn + length).coerceIn(0, lineText.length)),
        ),
        severity = severity,
    )
}

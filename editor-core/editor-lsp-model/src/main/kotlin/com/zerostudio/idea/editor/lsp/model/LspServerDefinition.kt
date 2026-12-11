package com.zerostudio.idea.editor.lsp.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

enum class LspServerConnectionType { AUTO, PROCESS, SOCKET }

sealed interface LspServerConnectionConfig {
  data class Auto(
    val command: List<String>,
    val environment: Map<String, String> = emptyMap(),
    val host: String = "127.0.0.1",
    val port: Int,
  ) : LspServerConnectionConfig {
    init {
      require(command.isNotEmpty())
      require(port in 1..65535)
      require(host.isNotBlank())
    }
  }

  data class Process(
    val command: List<String>,
    val environment: Map<String, String> = emptyMap(),
  ) : LspServerConnectionConfig {
    init { require(command.isNotEmpty()) }
  }

  data class Socket(
    val host: String = "127.0.0.1",
    val port: Int,
    val termux: TermuxCommandConfig? = null,
  ) : LspServerConnectionConfig {
    init {
      require(host.isNotBlank())
      require(port in 1..65535)
    }
  }
}

data class TermuxCommandConfig(
  val command: String,
  val arguments: List<String> = emptyList(),
  val workingDirectory: String? = null,
) {
  init { require(command.isNotBlank()) }
}

data class LspServerDefinition(
  val id: String,
  val enabled: Boolean = false,
  val extensions: Set<String>,
  val languageIds: Map<String, String> = emptyMap(),
  val root: String? = null,
  val rootMarkers: List<String> = DEFAULT_ROOT_MARKERS,
  val initializationOptions: JsonElement? = null,
  val initializeTimeoutMillis: Long? = null,
  val connection: LspServerConnectionConfig,
) {
  init {
    require(isValidServerId(id)) { "Invalid LSP server id: $id" }
    require(extensions.all { it.isNotBlank() && it == it.lowercase() && !it.startsWith('.') }) {
      "Extensions must be lower-case names without a leading dot"
    }
    require(initializeTimeoutMillis == null || initializeTimeoutMillis > 0L)
    require(!enabled || extensions.isNotEmpty()) {
      "Enabled LSP servers must declare at least one file extension"
    }
  }

  fun languageIdForExtension(extension: String): String {
    val normalized = extension.removePrefix(".").lowercase()
    return languageIds[normalized] ?: DEFAULT_LANGUAGE_IDS[normalized] ?: normalized
  }

  fun handlesFileName(fileName: String): Boolean =
    enabled && extensions.contains(fileName.substringAfterLast('.', "").lowercase())

  companion object {
    val DEFAULT_ROOT_MARKERS = listOf(
      ".git", "compile_commands.json", "compile_flags.txt", ".clangd", "CMakeLists.txt",
      "package.json", "tsconfig.json", "pyproject.toml", "setup.py", "Cargo.toml", "go.mod",
      "settings.gradle", "settings.gradle.kts", "build.gradle", "build.gradle.kts", "pom.xml",
      ".luarc.json",
    )

    val DEFAULT_LANGUAGE_IDS = mapOf(
      "c" to "c", "h" to "c", "cc" to "cpp", "cpp" to "cpp", "cxx" to "cpp",
      "hpp" to "cpp", "hh" to "cpp", "hxx" to "cpp", "m" to "objective-c",
      "mm" to "objective-cpp", "py" to "python", "rs" to "rust", "go" to "go",
      "js" to "javascript", "mjs" to "javascript", "jsx" to "javascriptreact",
      "ts" to "typescript", "tsx" to "typescriptreact", "java" to "java",
      "kt" to "kotlin", "kts" to "kotlin", "lua" to "lua", "sh" to "shellscript",
      "bash" to "shellscript", "json" to "json", "html" to "html", "css" to "css",
      "md" to "markdown", "yaml" to "yaml", "yml" to "yaml", "toml" to "toml",
      "zig" to "zig", "dart" to "dart", "swift" to "swift", "rb" to "ruby",
      "php" to "php", "cs" to "csharp",
    )

    fun defaultAutoPort(id: String, command: List<String>): Int =
      5100 + Math.floorMod((id + "\u0000" + command.joinToString("\u0000")).hashCode(), 800)

    fun isValidServerId(id: String): Boolean =
      id.isNotBlank() && id.length <= 96 && !id.startsWith(".") &&
        id.none { it == '/' || it == '\\' || it == ':' || it == '*' || it == '?' ||
          it == '"' || it == '<' || it == '>' || it == '|' || it.isISOControl() }

    fun parse(id: String, source: String, json: Json = JSONC): LspServerDefinition {
      require(isValidServerId(id)) { "Invalid LSP server id: $id" }
      val root = json.parseToJsonElement(source) as? JsonObject
        ?: throw IllegalArgumentException("LSP server definition must be a JSON object")
      val connectionObject = root.objectValue("connection")
        ?: throw IllegalArgumentException("$id: missing connection object")
      val connection = when (connectionObject.stringValue("type")) {
        "auto" -> {
          val command = connectionObject.stringList("command")
          require(command.isNotEmpty()) { "$id: auto connection requires a command" }
          val port = connectionObject.intValue("port") ?: defaultAutoPort(id, command)
          require(port in 1..65535) { "$id: auto connection port must be between 1 and 65535" }
          LspServerConnectionConfig.Auto(
            command = command,
            environment = connectionObject.stringMap("env"),
            host = connectionObject.stringValue("host") ?: "127.0.0.1",
            port = port,
          )
        }
        "process" -> {
          val command = connectionObject.stringList("command")
          require(command.isNotEmpty()) { "$id: process connection requires a command" }
          LspServerConnectionConfig.Process(command, connectionObject.stringMap("env"))
        }
        "socket" -> {
          val port = connectionObject.intValue("port")
            ?: throw IllegalArgumentException("$id: socket connection requires a valid port")
          require(port in 1..65535) { "$id: socket port must be between 1 and 65535" }
          val termuxObject = connectionObject.objectValue("termux")
          val termux = termuxObject?.let {
            val command = it.stringValue("command")
              ?: throw IllegalArgumentException("$id: termux command is missing")
            TermuxCommandConfig(
              command = command,
              arguments = it.stringList("arguments"),
              workingDirectory = it.stringValue("workdir"),
            )
          }
          LspServerConnectionConfig.Socket(
            host = connectionObject.stringValue("host") ?: "127.0.0.1",
            port = port,
            termux = termux,
          )
        }
        else -> throw IllegalArgumentException("$id: connection.type must be auto, process or socket")
      }

      val extensions = root.stringList("extensions")
        .map { it.removePrefix(".").lowercase() }
        .filter(String::isNotBlank)
        .toSet()
      val languageIds = root.objectValue("languageIds")?.mapNotNull { (key, value) ->
        value.stringOrNull()?.let { key.removePrefix(".").lowercase() to it }
      }?.toMap().orEmpty()

      return LspServerDefinition(
        id = id,
        enabled = root["enabled"]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: false,
        extensions = extensions,
        languageIds = languageIds,
        root = root.stringValue("root"),
        rootMarkers = root.stringList("rootMarkers").ifEmpty { DEFAULT_ROOT_MARKERS },
        initializationOptions = root["initializationOptions"],
        initializeTimeoutMillis = root["initializeTimeout"]?.primitiveString()?.toDoubleOrNull()
          ?.takeIf { it > 0.0 }?.let { (it * 1000.0).toLong() },
        connection = connection,
      )
    }

    private val JSONC = Json {
      ignoreUnknownKeys = true
      isLenient = true
      allowComments = true
      allowTrailingComma = true
      prettyPrint = true
      prettyPrintIndent = "  "
    }

    private fun JsonObject.objectValue(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.stringValue(key: String): String? = this[key]?.stringOrNull()
    private fun JsonObject.intValue(key: String): Int? = this[key]?.primitiveString()?.toIntOrNull()
    private fun JsonObject.stringList(key: String): List<String> =
      (this[key] as? JsonArray)?.mapNotNull { it.stringOrNull() }.orEmpty()
    private fun JsonObject.stringMap(key: String): Map<String, String> =
      (this[key] as? JsonObject)?.mapNotNull { (key, value) ->
        value.stringOrNull()?.let { key to it }
      }?.toMap().orEmpty()
    private fun JsonElement.stringOrNull(): String? =
      (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.primitiveString(): String? =
      (this as? JsonPrimitive)?.content
  }
}

/** Produces the socat command that bridges a Termux server to the app's loopback socket. */
fun LspServerConnectionConfig.Auto.termuxBridge(): TermuxCommandConfig =
  TermuxCommandConfig(
    command = "socat",
    arguments = listOf(
      "TCP-LISTEN:$port,bind=127.0.0.1,reuseaddr,fork",
      "EXEC:" + (
        if (environment.isEmpty()) command
        else listOf("env") + environment.toSortedMap().map { (key, value) -> "$key=$value" } + command
      ).joinToString(" ") { it.shellQuote() },
    ),
  )

private fun String.shellQuote(): String = "'" + replace("'", "'\\''") + "'"

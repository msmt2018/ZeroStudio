package com.zerostudio.idea.editor.lsp.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

enum class LspServerConnectionType { AUTO, PROCESS, SOCKET }

/**
 * Declarative transport configuration for a registered language server.
 * Commands are strictly argv arrays executed without shell interpolation.
 */
sealed interface LspServerConnectionConfig {
  data class Auto(
    val command: List<String>,
    val environment: Map<String, String> = emptyMap(),
    val host: String = DEFAULT_LOOPBACK_HOST,
    val port: Int? = null,
    val allowNonLoopback: Boolean = false,
  ) : LspServerConnectionConfig {
    init {
      require(command.isNotEmpty() && command.all(String::isNotBlank)) {
        "Auto connection requires a non-empty command array"
      }
      require(host.isNotBlank())
      require(port == null || port in 1..65535)
    }
  }

  data class Process(
    val command: List<String>,
    val environment: Map<String, String> = emptyMap(),
  ) : LspServerConnectionConfig {
    init {
      require(command.isNotEmpty() && command.all(String::isNotBlank)) {
        "Process connection requires a non-empty command array"
      }
    }
  }

  data class Socket(
    val host: String = DEFAULT_LOOPBACK_HOST,
    val port: Int,
    val allowNonLoopback: Boolean = false,
  ) : LspServerConnectionConfig {
    init {
      require(host.isNotBlank())
      require(port in 1..65535)
    }
  }

  companion object {
    const val DEFAULT_LOOPBACK_HOST = "127.0.0.1"
  }
}

/**
 * Declarative LSP Server Registry entry:
 * binds `(languageIds / extensions / fileNames)` + `rootMarkers` + `connection`.
 */
data class LspServerDefinition(
  val id: String,
  val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
  val enabled: Boolean = false,
  val extensions: Set<String> = emptySet(),
  val fileNames: Set<String> = emptySet(),
  val languageIds: Map<String, String> = emptyMap(),
  val declaredLanguageIds: Set<String> = emptySet(),
  val root: String? = null,
  val rootMarkers: List<String> = DEFAULT_ROOT_MARKERS,
  val initializationOptions: JsonElement? = null,
  val initializeTimeoutMillis: Long? = null,
  val connection: LspServerConnectionConfig,
) {
  init {
    require(isValidServerId(id)) { "Invalid LSP server id: $id" }
    require(schemaVersion == CURRENT_SCHEMA_VERSION) {
      "Unsupported LSP server definition schemaVersion: $schemaVersion"
    }
    require(extensions.all { it.isNotBlank() && it == it.lowercase() && !it.startsWith('.') }) {
      "Extensions must be lower-case names without a leading dot"
    }
    require(fileNames.all { it.isNotBlank() && '/' !in it && '\\' !in it }) {
      "Target fileNames must be plain base names without path separators"
    }
    require(declaredLanguageIds.all { it.isNotBlank() && it == it.lowercase() }) {
      "Declared languageIds must be lower-case non-blank identifiers"
    }
    require(initializeTimeoutMillis == null || initializeTimeoutMillis > 0L)
    require(!enabled || extensions.isNotEmpty() || fileNames.isNotEmpty() || declaredLanguageIds.isNotEmpty()) {
      "Enabled LSP servers must declare at least one extension, fileName, or languageId"
    }
  }

  fun languageIdForExtension(extension: String): String {
    val normalized = extension.removePrefix(".").lowercase()
    return languageIds[normalized] ?: DEFAULT_LANGUAGE_IDS[normalized] ?: normalized
  }

  fun languageIdForFile(fileName: String): String {
    val exact = languageIds[fileName] ?: languageIds[fileName.lowercase()]
    if (exact != null) return exact
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return if (extension.isNotEmpty()) languageIdForExtension(extension) else fileName.lowercase()
  }

  fun allLanguageIds(): Set<String> = buildSet {
    addAll(declaredLanguageIds)
    addAll(languageIds.values.map { it.lowercase() })
    extensions.forEach { add(languageIdForExtension(it).lowercase()) }
  }

  fun matches(fileName: String, languageId: String? = null): Boolean {
    if (!enabled) return false
    val normalizedLang = languageId?.trim()?.lowercase()
    if (normalizedLang != null && normalizedLang in allLanguageIds()) return true
    if (fileNames.any { it.equals(fileName, ignoreCase = false) }) return true
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return extension.isNotEmpty() && extension in extensions
  }

  fun handlesFileName(fileName: String): Boolean = matches(fileName)

  companion object {
    const val CURRENT_SCHEMA_VERSION = 1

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

    fun isValidServerId(id: String): Boolean =
      id.isNotBlank() && id.length <= 96 && !id.startsWith(".") &&
        id.none {
          it == '/' || it == '\\' || it == ':' || it == '*' || it == '?' ||
            it == '"' || it == '<' || it == '>' || it == '|' || it.isISOControl()
        }

    fun parse(id: String, source: String, json: Json = JSONC): LspServerDefinition {
      require(isValidServerId(id)) { "Invalid LSP server id: $id" }
      val root = json.parseToJsonElement(source) as? JsonObject
        ?: throw IllegalArgumentException("LSP server definition must be a JSON object")

      val schemaVersion = root["schemaVersion"]?.strictIntOrNull() ?: CURRENT_SCHEMA_VERSION
      val connectionObject = root.objectValue("connection")
        ?: throw IllegalArgumentException("$id: missing connection object")

      val connection = when (connectionObject.strictString("type")) {
        "auto" -> {
          val command = connectionObject.strictStringList("command")
          require(command.isNotEmpty()) { "$id: auto connection requires a command array" }
          val port = connectionObject["port"]?.let { element ->
            element.strictIntOrNull() ?: throw IllegalArgumentException("$id: auto.port must be an integer")
          }
          val allowNonLoopback = connectionObject["allowNonLoopback"]?.strictBooleanOrNull() ?: false
          LspServerConnectionConfig.Auto(
            command = command,
            environment = connectionObject.strictStringMap("env"),
            host = connectionObject.strictString("host") ?: LspServerConnectionConfig.DEFAULT_LOOPBACK_HOST,
            port = port,
            allowNonLoopback = allowNonLoopback,
          )
        }
        "process" -> {
          val command = connectionObject.strictStringList("command")
          require(command.isNotEmpty()) { "$id: process connection requires a command array" }
          LspServerConnectionConfig.Process(
            command = command,
            environment = connectionObject.strictStringMap("env"),
          )
        }
        "socket" -> {
          val port = connectionObject["port"]?.strictIntOrNull()
            ?: throw IllegalArgumentException("$id: socket connection requires an integer port")
          val allowNonLoopback = connectionObject["allowNonLoopback"]?.strictBooleanOrNull() ?: false
          LspServerConnectionConfig.Socket(
            host = connectionObject.strictString("host") ?: LspServerConnectionConfig.DEFAULT_LOOPBACK_HOST,
            port = port,
            allowNonLoopback = allowNonLoopback,
          )
        }
        else -> throw IllegalArgumentException("$id: connection.type must be auto, process or socket")
      }

      val extensions = root.strictStringList("extensions")
        .map { it.removePrefix(".").lowercase() }
        .filter(String::isNotBlank)
        .toSet()
      val fileNames = root.strictStringList("fileNames")
        .filter(String::isNotBlank)
        .toSet()
      val languageIds = root.objectValue("languageIds")?.mapValues { (_, value) ->
        value.strictStringValue()
      }.orEmpty().mapKeys { (key, _) ->
        if ('.' in key) key else key.lowercase()
      }
      val declaredLanguageIds = root.strictStringList("languages")
        .map { it.lowercase() }
        .filter(String::isNotBlank)
        .toSet()

      val enabled = root["enabled"]?.let { element ->
        element.strictBooleanOrNull() ?: throw IllegalArgumentException("$id: enabled must be a boolean")
      } ?: false

      val timeoutMillis = root["initializeTimeout"]?.let { element ->
        val seconds = element.strictFiniteDoubleOrNull()
          ?: throw IllegalArgumentException("$id: initializeTimeout must be a finite positive number")
        require(seconds > 0.0) { "$id: initializeTimeout must be positive" }
        (seconds * 1000.0).toLong().coerceAtLeast(1L)
      }

      return LspServerDefinition(
        id = id,
        schemaVersion = schemaVersion,
        enabled = enabled,
        extensions = extensions,
        fileNames = fileNames,
        languageIds = languageIds,
        declaredLanguageIds = declaredLanguageIds,
        root = root.strictString("root"),
        rootMarkers = root.strictStringList("rootMarkers").ifEmpty { DEFAULT_ROOT_MARKERS },
        initializationOptions = root["initializationOptions"],
        initializeTimeoutMillis = timeoutMillis,
        connection = connection,
      )
    }

    private val JSONC = Json {
      ignoreUnknownKeys = true
      isLenient = false
      allowComments = true
      allowTrailingComma = true
      prettyPrint = true
      prettyPrintIndent = "  "
    }

    private fun JsonObject.objectValue(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.strictString(key: String): String? = this[key]?.strictStringValue()

    private fun JsonElement.strictStringValue(): String {
      val primitive = this as? JsonPrimitive
      require(primitive != null && primitive.isString) { "Expected JSON string value" }
      return primitive.content
    }

    private fun JsonElement.strictBooleanOrNull(): Boolean? {
      val primitive = this as? JsonPrimitive ?: return null
      return if (primitive.isString) null else primitive.booleanOrNull
    }

    private fun JsonElement.strictIntOrNull(): Int? {
      val primitive = this as? JsonPrimitive ?: return null
      return if (primitive.isString) null else primitive.contentOrNull?.toIntOrNull()
    }

    private fun JsonElement.strictFiniteDoubleOrNull(): Double? {
      val primitive = this as? JsonPrimitive ?: return null
      if (primitive.isString) return null
      return primitive.contentOrNull?.toDoubleOrNull()?.takeIf(Double::isFinite)
    }

    private fun JsonObject.strictStringList(key: String): List<String> {
      val element = this[key] ?: return emptyList()
      val array = element as? JsonArray
        ?: throw IllegalArgumentException("$key must be a JSON string array")
      return array.map { item -> item.strictStringValue() }
    }

    private fun JsonObject.strictStringMap(key: String): Map<String, String> {
      val element = this[key] ?: return emptyMap()
      val obj = element as? JsonObject
        ?: throw IllegalArgumentException("$key must be a JSON string object")
      return obj.mapValues { (_, value) -> value.strictStringValue() }
    }
  }
}
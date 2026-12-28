package com.zerostudio.ai.agent.application.workspace

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

fun interface WorkspaceRootResolver {
    /** Returns the root directory for this exact workspace identity, or null when unavailable. */
    fun resolve(workspaceId: String): Path?
}

/**
 * Opens workspace content for Agent reads. Hosts may prefer an unsaved editor buffer when one
 * exists; the default implementation reads the canonical file from disk.
 */
fun interface WorkspaceContentReader {
    fun openInputStream(path: Path): InputStream
}

object DiskWorkspaceContentReader : WorkspaceContentReader {
    override fun openInputStream(path: Path): InputStream = Files.newInputStream(path)
}

/**
 * Bounded, read-only workspace tools. All filesystem paths are resolved against a canonical
 * workspace root; symbolic links are not followed during enumeration and resolved targets must
 * remain beneath that root. Writes are intentionally not exposed until a document transaction
 * adapter is available.
 */
class WorkspaceAgentTools(
    private val rootResolver: WorkspaceRootResolver,
    private val contentReader: WorkspaceContentReader = DiskWorkspaceContentReader,
) {
    fun all(): List<AgentTool> = listOf(
        WorkspaceListTool(rootResolver, contentReader),
        WorkspaceReadFileTool(rootResolver, contentReader),
        WorkspaceSearchTool(rootResolver, contentReader),
    )

    private abstract class WorkspaceReadTool(
        private val rootResolver: WorkspaceRootResolver,
        protected val contentReader: WorkspaceContentReader,
        toolName: String,
        title: String,
        description: String,
        inputSchema: JsonObject,
        timeoutMillis: Long,
        maxOutputBytes: Long,
    ) : AgentTool {
        final override val descriptor = AgentToolDescriptor(
            id = AgentToolId("workspace.$toolName"),
            version = "1.0.0",
            title = title,
            description = description,
            inputSchema = inputSchema,
            requiredCapabilities = setOf(CAPABILITY_READ),
            risk = AgentToolRisk.READ_ONLY,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = timeoutMillis,
            maxOutputBytes = maxOutputBytes,
            requiresApproval = false,
        )

        final override suspend fun execute(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
        ): AgentToolResult {
            if (invocation.toolId != descriptor.id) return error("TOOL_ID_MISMATCH")
            if (invocation.workspaceId != context.workspaceId) return error("WORKSPACE_ID_MISMATCH")
            if (CAPABILITY_READ !in context.grantedCapabilities) return error("CAPABILITY_NOT_GRANTED")
            if (System.currentTimeMillis() > context.deadlineEpochMillis) return error("DEADLINE_EXCEEDED")
            val root = rootResolver.resolve(context.workspaceId) ?: return error("WORKSPACE_NOT_AVAILABLE")

            return try {
                withContext(Dispatchers.IO) {
                    currentCoroutineContext().ensureActive()
                    val canonicalRoot = root.toAbsolutePath().normalize().toRealPath()
                    if (!Files.isDirectory(canonicalRoot, LinkOption.NOFOLLOW_LINKS)) {
                        return@withContext error("WORKSPACE_ROOT_NOT_DIRECTORY")
                    }
                    executeInWorkspace(invocation, context, canonicalRoot)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: InvalidPathException) {
                error("INVALID_PATH")
            } catch (failure: SecurityException) {
                error("PATH_ACCESS_DENIED")
            } catch (failure: IOException) {
                error("WORKSPACE_IO_ERROR")
            } catch (failure: IllegalArgumentException) {
                error(failure.message?.takeIf(String::isNotBlank) ?: "INVALID_ARGUMENT")
            }
        }

        protected abstract suspend fun executeInWorkspace(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
            canonicalRoot: Path,
        ): AgentToolResult

        protected fun resolveExistingPath(root: Path, rawRelativePath: String): Path {
            require(rawRelativePath.length <= MAX_PATH_LENGTH) { "PATH_TOO_LONG" }
            require('\u0000' !in rawRelativePath) { "INVALID_PATH" }
            val supplied = if (rawRelativePath.isBlank()) Paths.get("") else Paths.get(rawRelativePath)
            require(!supplied.isAbsolute) { "ABSOLUTE_PATH_NOT_ALLOWED" }
            val candidate = root.resolve(supplied).normalize()
            require(candidate.startsWith(root)) { "PATH_OUTSIDE_WORKSPACE" }
            val real = candidate.toRealPath()
            require(real.startsWith(root)) { "PATH_OUTSIDE_WORKSPACE" }
            return real
        }

        protected fun argumentString(arguments: JsonObject, key: String, default: String? = null): String {
            val value = arguments[key]?.let { (it as? JsonPrimitive)?.contentOrNull }
            return value ?: default ?: throw IllegalArgumentException("MISSING_ARGUMENT_$key")
        }

        protected fun argumentInt(arguments: JsonObject, key: String, default: Int): Int {
            val raw = arguments[key] ?: return default
            val value = (raw as? JsonPrimitive)?.intOrNull
                ?: throw IllegalArgumentException("INVALID_ARGUMENT_$key")
            return value
        }

        protected fun error(code: String): AgentToolResult = AgentToolResult(
            isError = true,
            content = code,
            structuredContent = buildJsonObject { put("code", code) },
        )

        protected fun success(content: String, structured: JsonObject, truncated: Boolean = false) =
            AgentToolResult(
                isError = false,
                content = content,
                structuredContent = structured,
                truncated = truncated,
            )
    }

    private class WorkspaceListTool(rootResolver: WorkspaceRootResolver, contentReader: WorkspaceContentReader) : WorkspaceReadTool(
        rootResolver = rootResolver,
        contentReader = contentReader,
        toolName = "list",
        title = "List workspace entries",
        description = "List files and directories beneath the active workspace, with bounded depth and result count.",
        inputSchema = schema(
            properties = buildJsonObject {
                put("path", stringSchema("Workspace-relative directory path; empty means workspace root."))
                put("maxEntries", integerSchema(1, MAX_LIST_ENTRIES))
            },
        ),
        timeoutMillis = 10_000L,
        maxOutputBytes = 128L * 1024L,
    ) {
        override suspend fun executeInWorkspace(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
            canonicalRoot: Path,
        ): AgentToolResult {
            val relative = argumentString(invocation.arguments, "path", "")
            val maxEntries = argumentInt(invocation.arguments, "maxEntries", DEFAULT_LIST_ENTRIES)
                .coerceIn(1, MAX_LIST_ENTRIES)
            val directory = resolveExistingPath(canonicalRoot, relative)
            require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) { "NOT_A_DIRECTORY" }

            val entries = mutableListOf<Triple<String, String, Pair<Boolean, Long?>>>()
            var truncated = false
            Files.newDirectoryStream(directory).use { stream ->
                val iterator = stream.iterator()
                while (iterator.hasNext()) {
                    currentCoroutineContext().ensureActive()
                    val path = iterator.next()
                    if (Files.isSymbolicLink(path)) continue
                    val real = runCatching { path.toRealPath() }.getOrNull() ?: continue
                    if (!real.startsWith(canonicalRoot)) continue
                    val name = path.fileName?.toString() ?: continue
                    val isDirectory = Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)
                    val size = if (isDirectory) null else runCatching { Files.size(real) }.getOrNull()
                    entries += Triple(name, canonicalRoot.relativize(real).toString().replace('\\', '/'), isDirectory to size)
                    if (entries.size > MAX_LIST_SCAN_ENTRIES) {
                        truncated = true
                        break
                    }
                }
            }
            val selected = entries
                .sortedBy { it.first.lowercase(Locale.ROOT) }
                .take(maxEntries)
            if (entries.size > maxEntries) truncated = true
            val jsonEntries = buildJsonArray {
                selected.forEach { (name, path, attributes) ->
                    add(buildJsonObject {
                        put("name", name)
                        put("path", path)
                        put("type", if (attributes.first) "directory" else "file")
                        attributes.second?.let { put("sizeBytes", it) }
                    })
                }
            }
            val structured = buildJsonObject {
                put("path", canonicalRoot.relativize(directory).toString().replace('\\', '/'))
                put("entries", jsonEntries)
                put("truncated", truncated)
            }
            return success(structured.toString(), structured, truncated)
        }
    }

    private class WorkspaceReadFileTool(rootResolver: WorkspaceRootResolver, contentReader: WorkspaceContentReader) : WorkspaceReadTool(
        rootResolver = rootResolver,
        contentReader = contentReader,
        toolName = "read_file",
        title = "Read workspace file",
        description = "Read a UTF-8 workspace file or its active editor buffer, bounded to 256 KiB.",
        inputSchema = schema(
            properties = buildJsonObject {
                put("path", stringSchema("Workspace-relative file path."))
            },
            required = listOf("path"),
        ),
        timeoutMillis = 10_000L,
        maxOutputBytes = MAX_FILE_BYTES.toLong() + 1024L,
    ) {
        override suspend fun executeInWorkspace(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
            canonicalRoot: Path,
        ): AgentToolResult {
            val relative = argumentString(invocation.arguments, "path")
            val file = resolveExistingPath(canonicalRoot, relative)
            require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { "NOT_A_REGULAR_FILE" }
            val bytes = readBounded(file, MAX_FILE_BYTES)
            require(bytes != null) { "FILE_EXCEEDS_SIZE_LIMIT" }
            val text = bytes.toString(StandardCharsets.UTF_8)
            val structured = buildJsonObject {
                put("path", canonicalRoot.relativize(file).toString().replace('\\', '/'))
                put("byteLength", bytes.size)
                put("text", text)
            }
            return success(text, structured)
        }

        private suspend fun readBounded(file: Path, limit: Int): ByteArray? {
            val output = ByteArrayOutputStream(minOf(limit, 16 * 1024))
            contentReader.openInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > limit) return null
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        }
    }

    private class WorkspaceSearchTool(rootResolver: WorkspaceRootResolver, contentReader: WorkspaceContentReader) : WorkspaceReadTool(
        rootResolver = rootResolver,
        contentReader = contentReader,
        toolName = "search",
        title = "Search workspace text",
        description = "Search text files under the workspace using bounded file, byte, depth and match budgets.",
        inputSchema = schema(
            properties = buildJsonObject {
                put("query", stringSchema("Case-insensitive literal text to find."))
                put("path", stringSchema("Optional workspace-relative directory.", nullable = true))
                put("maxResults", integerSchema(1, MAX_SEARCH_RESULTS))
            },
            required = listOf("query"),
        ),
        timeoutMillis = 30_000L,
        maxOutputBytes = 128L * 1024L,
    ) {
        override suspend fun executeInWorkspace(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
            canonicalRoot: Path,
        ): AgentToolResult {
            val query = argumentString(invocation.arguments, "query").trim()
            require(query.isNotEmpty() && query.length <= MAX_QUERY_LENGTH) { "INVALID_QUERY" }
            val start = resolveExistingPath(canonicalRoot, argumentString(invocation.arguments, "path", ""))
            require(Files.isDirectory(start, LinkOption.NOFOLLOW_LINKS)) { "NOT_A_DIRECTORY" }
            val maxResults = argumentInt(invocation.arguments, "maxResults", DEFAULT_SEARCH_RESULTS)
                .coerceIn(1, MAX_SEARCH_RESULTS)
            val needle = query.lowercase(Locale.ROOT)
            val matches = mutableListOf<SearchMatch>()
            var scannedFiles = 0
            var scannedBytes = 0L
            var truncated = false

            Files.walk(start, MAX_SEARCH_DEPTH).use { paths ->
                val iterator = paths.iterator()
                while (iterator.hasNext() && matches.size < maxResults) {
                    currentCoroutineContext().ensureActive()
                    val path = iterator.next()
                    if (path == start) continue
                    if (start.relativize(path).any { segment -> segment.toString() in IGNORED_DIRECTORIES }) continue
                    if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue
                    if (++scannedFiles > MAX_SEARCH_FILES) {
                        truncated = true
                        break
                    }
                    val real = runCatching { path.toRealPath() }.getOrNull() ?: continue
                    if (!real.startsWith(canonicalRoot)) continue
                    val remainingBudget = (MAX_SEARCH_TOTAL_BYTES - scannedBytes).coerceAtLeast(0L).toInt()
                    if (remainingBudget == 0) {
                        truncated = true
                        break
                    }
                    val perFileLimit = minOf(MAX_SEARCH_FILE_BYTES, remainingBudget)
                    val contentBytes = readForSearch(real, perFileLimit)
                    if (contentBytes == null) {
                        scannedBytes += perFileLimit
                        truncated = true
                        if (scannedBytes >= MAX_SEARCH_TOTAL_BYTES) break
                        continue
                    }
                    scannedBytes += contentBytes.size
                    if (contentBytes.any { it == 0.toByte() }) continue
                    val content = contentBytes.toString(StandardCharsets.UTF_8)
                    val relative = canonicalRoot.relativize(real).toString().replace('\\', '/')
                    content.lineSequence().forEachIndexed { index, line ->
                        if (matches.size >= maxResults) return@forEachIndexed
                        if (line.lowercase(Locale.ROOT).contains(needle)) {
                            matches += SearchMatch(
                                path = relative,
                                line = index + 1,
                                preview = line.take(MAX_PREVIEW_LENGTH),
                            )
                        }
                    }
                    if (scannedBytes >= MAX_SEARCH_TOTAL_BYTES) {
                        truncated = true
                        break
                    }
                }
            }
            if (matches.size >= maxResults) truncated = true
            val jsonMatches = buildJsonArray {
                matches.forEach { match ->
                    add(buildJsonObject {
                        put("path", match.path)
                        put("line", match.line)
                        put("preview", match.preview)
                    })
                }
            }
            val structured = buildJsonObject {
                put("query", query)
                put("matches", jsonMatches)
                put("scannedFiles", scannedFiles.coerceAtMost(MAX_SEARCH_FILES))
                put("scannedBytes", scannedBytes)
                put("truncated", truncated)
            }
            return success(structured.toString(), structured, truncated)
        }

        private suspend fun readForSearch(file: Path, limit: Int): ByteArray? {
            val output = ByteArrayOutputStream(minOf(limit, 8 * 1024))
            contentReader.openInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > limit) return null
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        }
    }

    private data class SearchMatch(
        val path: String,
        val line: Int,
        val preview: String,
    )

    private companion object {
        const val CAPABILITY_READ = "workspace.read"
        const val MAX_PATH_LENGTH = 4_096
        const val MAX_LIST_ENTRIES = 100
        const val MAX_LIST_SCAN_ENTRIES = 1_000
        const val DEFAULT_LIST_ENTRIES = 50
        const val MAX_FILE_BYTES = 256 * 1024
        const val MAX_QUERY_LENGTH = 200
        const val MAX_SEARCH_RESULTS = 40
        const val DEFAULT_SEARCH_RESULTS = 20
        const val MAX_SEARCH_DEPTH = 8
        const val MAX_SEARCH_FILES = 500
        const val MAX_SEARCH_FILE_BYTES = 64 * 1024
        const val MAX_SEARCH_TOTAL_BYTES = 8L * 1024L * 1024L
        const val MAX_PREVIEW_LENGTH = 500
        val IGNORED_DIRECTORIES = setOf(".git", ".gradle", ".idea", "build", "node_modules", "vendor")

        fun schema(
            properties: JsonObject,
            required: List<String> = emptyList(),
        ): JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", properties)
            put("required", JsonArray(required.map { JsonPrimitive(it) }))
            put("additionalProperties", false)
        }

        fun stringSchema(description: String, nullable: Boolean = false): JsonObject =
            buildJsonObject {
                put("type", if (nullable) JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))) else JsonPrimitive("string"))
                put("description", description)
            }

        fun integerSchema(minimum: Int, maximum: Int): JsonObject = buildJsonObject {
            put("type", "integer")
            put("minimum", minimum)
            put("maximum", maximum)
        }
    }
}

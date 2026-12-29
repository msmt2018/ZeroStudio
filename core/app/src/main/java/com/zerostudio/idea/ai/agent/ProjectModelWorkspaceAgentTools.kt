package com.zerostudio.idea.ai.agent

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.idea.projects.FileManager
import com.zerostudio.idea.projects.GradleProject
import com.zerostudio.idea.projects.IProjectManager
import com.zerostudio.idea.projects.IWorkspace
import com.zerostudio.idea.projects.ModuleProject
import com.zerostudio.idea.projects.WorkspaceFileAccessLimits
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Path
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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Agent workspace tools backed exclusively by the active core/projects model.
 *
 * Directory entries and searchable files come from IWorkspace/ModuleProject source indexes.
 * File contents are read through FileManager so open, unsaved editor buffers remain authoritative.
 * This adapter intentionally does not walk the filesystem or open arbitrary paths.
 */
class ProjectModelWorkspaceAgentTools(
    private val projectManager: IProjectManager = IProjectManager.getInstance(),
) {
    fun all(): List<AgentTool> = listOf(ListTool(), ReadFileTool(), SearchTool())

    private abstract inner class WorkspaceTool(
        name: String,
        title: String,
        description: String,
        schema: JsonObject,
        timeoutMillis: Long,
        maxOutputBytes: Long,
    ) : AgentTool {
        final override val descriptor = AgentToolDescriptor(
            id = AgentToolId("workspace.$name"),
            version = "1.0.0",
            title = title,
            description = description,
            inputSchema = schema,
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
            if (invocation.toolId != descriptor.id) return failure("TOOL_ID_MISMATCH")
            if (invocation.workspaceId != context.workspaceId) return failure("WORKSPACE_ID_MISMATCH")
            if (CAPABILITY_READ !in context.grantedCapabilities) return failure("CAPABILITY_NOT_GRANTED")
            if (System.currentTimeMillis() > context.deadlineEpochMillis) return failure("DEADLINE_EXCEEDED")

            val root = projectManager.projectDir?.canonicalFile?.toPath()
                ?: return failure("WORKSPACE_NOT_AVAILABLE")
            if (root.toString() != context.workspaceId) return failure("WORKSPACE_ID_MISMATCH")
            val workspace = projectManager.getWorkspace() ?: return failure("PROJECT_MODEL_NOT_READY")

            return try {
                withContext(Dispatchers.IO) {
                    currentCoroutineContext().ensureActive()
                    executeInProjectModel(invocation, workspace, root)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: SecurityException) {
                failure("PROJECT_ACCESS_DENIED")
            } catch (failure: IOException) {
                failure("PROJECT_IO_ERROR")
            } catch (failure: IllegalArgumentException) {
                failure(failure.message?.takeIf(String::isNotBlank) ?: "INVALID_ARGUMENT")
            } catch (failure: IllegalStateException) {
                failure(failure.message?.takeIf(String::isNotBlank) ?: "PROJECT_MODEL_UNAVAILABLE")
            }
        }

        protected abstract suspend fun executeInProjectModel(
            invocation: AgentToolInvocation,
            workspace: IWorkspace,
            root: Path,
        ): AgentToolResult

        protected fun resolveModelPath(root: Path, relative: String): Path {
            require(relative.length <= MAX_PATH_LENGTH) { "PATH_TOO_LONG" }
            require('\u0000' !in relative) { "INVALID_PATH" }
            val supplied = File(relative)
            require(!supplied.isAbsolute) { "ABSOLUTE_PATH_NOT_ALLOWED" }
            val resolved = root.resolve(relative).toFile().canonicalFile.toPath()
            require(resolved.startsWith(root)) { "PATH_OUTSIDE_WORKSPACE" }
            return resolved
        }

        /**
         * Include the root project as well as subprojects. A workspace may itself be a single
         * Android/Java module, in which case getSubProjects() is empty and excluding the root
         * silently hides every source from list/search.
         */
        protected fun modules(workspace: IWorkspace): List<ModuleProject> =
            (sequenceOf(workspace.getRootProject()) + workspace.getSubProjects().asSequence())
                .filterIsInstance<ModuleProject>()
                .distinctBy { it.projectDir.absoluteFile.normalize().path }
                .toList()

        protected fun allProjectModels(workspace: IWorkspace): List<GradleProject> =
            listOf(workspace.getRootProject()) + workspace.getSubProjects()

        protected fun isModelFile(file: Path, workspace: IWorkspace): Boolean {
            if (allProjectModels(workspace).any { it.buildScript.canonicalFile.toPath() == file }) return true
            val module = workspace.findModuleForFile(file, false) ?: return false
            return module.compileJavaSourceClasses.findSource(file) != null
        }

        protected suspend fun readBounded(file: Path, limit: Int): ByteArray? {
            val output = ByteArrayOutputStream(minOf(limit, 16 * 1024))
            FileManager.getInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) return null
                    output.write(buffer, 0, count)
                }
            }
            return output.toByteArray()
        }

        protected fun failure(code: String): AgentToolResult = AgentToolResult(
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

    private inner class ListTool : WorkspaceTool(
        name = "list",
        title = "List project model entries",
        description = "List Gradle projects, module source roots, and indexed source entries from the active project model.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("path", stringSchema("Workspace-relative path; empty lists project and module model entries."))
                put("maxEntries", integerSchema(1, MAX_LIST_ENTRIES))
                put("maxDepth", integerSchema(0, MAX_DIRECTORY_DEPTH))
            },
        ),
        timeoutMillis = 10_000L,
        maxOutputBytes = 128L * 1024L,
    ) {
        override suspend fun executeInProjectModel(
            invocation: AgentToolInvocation,
            workspace: IWorkspace,
            root: Path,
        ): AgentToolResult {
            val relative = stringArgument(invocation.arguments, "path", "")
            val limit = intArgument(invocation.arguments, "maxEntries", DEFAULT_LIST_ENTRIES)
                .coerceIn(1, MAX_LIST_ENTRIES)
            val depth = intArgument(invocation.arguments, "maxDepth", 3).coerceIn(0, MAX_DIRECTORY_DEPTH)
            val listing = workspace.getFileAccess().listDirectory(
                relativePath = relative,
                limits = com.zerostudio.idea.projects.WorkspaceFileAccessLimits(
                    maxDepth = depth,
                    maxEntries = limit,
                ),
            )
            val jsonEntries = buildJsonArray {
                listing.entries.forEach { entry ->
                    add(buildJsonObject {
                        put("name", entry.name)
                        put("path", entry.relativePath)
                        put("type", entry.kind.name.lowercase(Locale.ROOT))
                        entry.sizeBytes?.let { put("sizeBytes", it) }
                    })
                }
            }
            val structured = buildJsonObject {
                put("path", listing.relativePath)
                put("entries", jsonEntries)
                put("truncated", listing.truncated)
                put("source", "core.projects.IWorkspaceFileAccess")
            }
            return success(structured.toString(), structured, listing.truncated)
        }
    }

    private inner class ReadFileTool : WorkspaceTool(
        name = "read_file",
        title = "Read project model file",
        description = "Read a source-indexed file or Gradle build script through FileManager, preferring unsaved editor content.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("path", stringSchema("Workspace-relative source file or Gradle build script path."))
            },
            required = listOf("path"),
        ),
        timeoutMillis = 10_000L,
        maxOutputBytes = MAX_FILE_BYTES.toLong() + 1024L,
    ) {
        override suspend fun executeInProjectModel(
            invocation: AgentToolInvocation,
            workspace: IWorkspace,
            root: Path,
        ): AgentToolResult {
            val relative = stringArgument(invocation.arguments, "path")
            val content = workspace.getFileAccess().readTextFile(
                relativePath = relative,
                maxBytes = MAX_FILE_BYTES,
            )
            val structured = buildJsonObject {
                put("path", content.relativePath)
                put("byteLength", content.byteLength)
                put("text", content.text)
                put("fromActiveEditor", content.fromActiveEditor)
                put("source", "core.projects.IWorkspaceFileAccess")
            }
            return success(content.text, structured)
        }
    }

    private inner class SearchTool : WorkspaceTool(
        name = "search",
        title = "Search indexed project sources",
        description = "Search source files already indexed by ModuleProject; no filesystem traversal is performed.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("query", stringSchema("Case-insensitive literal text to find."))
                put("path", stringSchema("Optional workspace-relative source directory."))
                put("maxResults", integerSchema(1, MAX_SEARCH_RESULTS))
            },
            required = listOf("query"),
        ),
        timeoutMillis = 30_000L,
        maxOutputBytes = 128L * 1024L,
    ) {
        override suspend fun executeInProjectModel(
            invocation: AgentToolInvocation,
            workspace: IWorkspace,
            root: Path,
        ): AgentToolResult {
            val query = stringArgument(invocation.arguments, "query").trim()
            val pathValue = stringArgument(invocation.arguments, "path", "")
            val limit = intArgument(invocation.arguments, "maxResults", DEFAULT_SEARCH_RESULTS)
                .coerceIn(1, MAX_SEARCH_RESULTS)
            val result = workspace.getFileAccess().searchText(
                query = query,
                relativePath = pathValue,
                limits = com.zerostudio.idea.projects.WorkspaceFileAccessLimits(
                    maxSearchResults = limit,
                    maxSearchFiles = MAX_SEARCH_FILES,
                    maxSearchFileBytes = MAX_SEARCH_FILE_BYTES,
                    maxSearchTotalBytes = MAX_SEARCH_TOTAL_BYTES,
                ),
            )
            val jsonMatches = buildJsonArray {
                result.matches.forEach { match ->
                    add(buildJsonObject {
                        put("path", match.relativePath)
                        put("line", match.lineNumber)
                        put("preview", match.preview)
                    })
                }
            }
            val structured = buildJsonObject {
                put("query", result.query)
                put("matches", jsonMatches)
                put("scannedFiles", result.scannedFiles)
                put("scannedBytes", result.scannedBytes)
                put("truncated", result.truncated)
                put("source", "core.projects.IWorkspaceFileAccess")
            }
            return success(structured.toString(), structured, result.truncated)
        }
    }

    private data class ProjectEntry(
        val name: String,
        val path: String,
        val type: String,
        val sizeBytes: Long?,
    )

    private data class SearchMatch(val path: String, val line: Int, val preview: String)

    private companion object {
        const val CAPABILITY_READ = "workspace.read"
        const val MAX_PATH_LENGTH = 4_096
        const val MAX_LIST_ENTRIES = 100
        const val MAX_DIRECTORY_DEPTH = 8
        const val DEFAULT_LIST_ENTRIES = 50
        const val MAX_FILE_BYTES = 256 * 1024
        const val MAX_QUERY_LENGTH = 200
        const val MAX_SEARCH_RESULTS = 40
        const val DEFAULT_SEARCH_RESULTS = 20
        const val MAX_SEARCH_FILES = 500
        const val MAX_SEARCH_FILE_BYTES = 64 * 1024
        const val MAX_SEARCH_TOTAL_BYTES = 8L * 1024L * 1024L
        const val MAX_PREVIEW_LENGTH = 500

        fun objectSchema(properties: JsonObject, required: List<String> = emptyList()): JsonObject =
            buildJsonObject {
                put("type", "object")
                put("properties", properties)
                put("required", JsonArray(required.map { JsonPrimitive(it) }))
                put("additionalProperties", false)
            }

        fun stringSchema(description: String): JsonObject = buildJsonObject {
            put("type", "string")
            put("description", description)
        }

        fun integerSchema(minimum: Int, maximum: Int): JsonObject = buildJsonObject {
            put("type", "integer")
            put("minimum", minimum)
            put("maximum", maximum)
        }

        fun stringArgument(arguments: JsonObject, name: String, default: String? = null): String =
            arguments[name]?.jsonPrimitive?.contentOrNull ?: default
            ?: throw IllegalArgumentException("MISSING_ARGUMENT_$name")

        fun intArgument(arguments: JsonObject, name: String, default: Int): Int =
            arguments[name]?.jsonPrimitive?.intOrNull ?: default
    }
}

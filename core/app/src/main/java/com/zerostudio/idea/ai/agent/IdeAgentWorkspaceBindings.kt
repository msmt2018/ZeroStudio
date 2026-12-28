package com.zerostudio.idea.ai.agent

import com.zerostudio.ai.agent.application.editor.AgentEditorByteEdit
import com.zerostudio.ai.agent.application.editor.AgentEditorDocument
import com.zerostudio.ai.agent.application.editor.AgentEditorDocumentId
import com.zerostudio.ai.agent.application.editor.AgentEditorDocumentSnapshot
import com.zerostudio.ai.agent.application.editor.AgentEditorEditResult
import com.zerostudio.ai.agent.application.editor.AgentEditorTextChunk
import com.zerostudio.ai.agent.application.editor.AgentEditorTextRange
import com.zerostudio.ai.agent.application.editor.AgentEditorDocumentInfo
import com.zerostudio.ai.agent.application.editor.OpenEditorDocumentsResolver
import com.zerostudio.ai.agent.application.workspace.WorkspaceContentReader
import com.zerostudio.ai.agent.application.workspace.WorkspaceRootResolver
import com.zerostudio.idea.projects.FileManager
import com.zerostudio.idea.projects.IProjectManager
import java.io.IOException
import java.io.InputStream
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Adapts the currently active ZeroStudio project and FileManager document cache to Agent tools.
 *
 * Workspace identity is the canonical project-root path. Open-document identity is the
 * canonical absolute file path. The editor cache is used for reads so unsaved text is visible.
 * Editing deliberately remains disabled until the legacy Sora host exposes atomic,
 * version-checked multi-edit transactions.
 */
class IdeAgentWorkspaceBindings(
    private val projectManager: IProjectManager = IProjectManager.getInstance(),
) : WorkspaceRootResolver, WorkspaceContentReader, OpenEditorDocumentsResolver {

    override fun resolve(workspaceId: String): Path? {
        val root = canonicalWorkspaceRoot() ?: return null
        return root.takeIf { it.toString() == workspaceId }
    }

    override fun openInputStream(path: Path): InputStream = FileManager.getInputStream(path)

    override fun listOpenDocuments(workspaceId: String): List<AgentEditorDocumentInfo> {
        val root = canonicalWorkspaceRoot() ?: return emptyList()
        if (root.toString() != workspaceId) return emptyList()

        return FileManager.snapshotActiveDocuments().mapNotNull { document ->
            val canonicalFile = try {
                document.file.toAbsolutePath().normalize().toRealPath()
            } catch (_: IOException) {
                return@mapNotNull null
            } catch (_: SecurityException) {
                return@mapNotNull null
            }
            if (!canonicalFile.startsWith(root) || canonicalFile == root) return@mapNotNull null

            val relativePath = root.relativize(canonicalFile).toString().replace('\\\\', '/')
            AgentEditorDocumentInfo(
                documentId = AgentEditorDocumentId(relativePath),
                displayName = canonicalFile.fileName?.toString() ?: relativePath,
                version = document.version.toLong(),
                modifiedAtEpochMillis = document.modified.toEpochMilli(),
            )
        }.sortedBy { it.documentId.value }.take(MAX_OPEN_DOCUMENTS + 1)
    }

    override fun resolve(
        workspaceId: String,
        documentId: AgentEditorDocumentId,
    ): AgentEditorDocument? {
        val root = canonicalWorkspaceRoot() ?: return null
        if (root.toString() != workspaceId) return null

        val requested = try {
            Paths.get(documentId.value)
        } catch (_: InvalidPathException) {
            return null
        }
        val candidate = if (requested.isAbsolute) requested else root.resolve(requested)
        val canonicalFile = try {
            candidate.normalize().toRealPath()
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        if (!canonicalFile.startsWith(root) || canonicalFile == root) return null

        val activeDocument = FileManager.snapshotActiveDocuments().firstOrNull { document ->
            runCatching { document.file.toAbsolutePath().normalize().toRealPath() == canonicalFile }
                .getOrDefault(false)
        } ?: return null
        return FileManagerAgentEditorDocument(
            documentId = AgentEditorDocumentId(canonicalFile.toString()),
            version = activeDocument.version.toLong(),
            text = activeDocument.content,
        )
    }

    private fun canonicalWorkspaceRoot(): Path? {
        val directory = projectManager.projectDir ?: return null
        return try {
            directory.toPath().toRealPath(LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private class FileManagerAgentEditorDocument(
        override val id: AgentEditorDocumentId,
        override val version: Long,
        private val text: String,
    ) : AgentEditorDocument {
        override val isReadOnly: Boolean = true

        override fun snapshot(): AgentEditorDocumentSnapshot {
            val immutableBytes = text.toByteArray(Charsets.UTF_8)
            return object : AgentEditorDocumentSnapshot {
                override val documentId: AgentEditorDocumentId = id
                override val version: Long = this@FileManagerAgentEditorDocument.version
                override val byteLength: Long = immutableBytes.size.toLong()

                override fun readUtf8(
                    range: AgentEditorTextRange,
                    maxBytes: Int,
                ): AgentEditorTextChunk {
                    require(maxBytes > 0) { "INVALID_READ_BUDGET" }
                    require(range.endByte <= immutableBytes.size.toLong()) { "RANGE_OUT_OF_BOUNDS" }
                    val start = range.startByte.toInt()
                    val requestedEnd = range.endByte.toInt()
                    require(isUtf8Boundary(immutableBytes, start)) { "RANGE_START_NOT_UTF8_BOUNDARY" }
                    require(isUtf8Boundary(immutableBytes, requestedEnd)) { "RANGE_END_NOT_UTF8_BOUNDARY" }

                    var actualEnd = minOf(requestedEnd, start + maxBytes)
                    while (actualEnd > start && !isUtf8Boundary(immutableBytes, actualEnd)) {
                        actualEnd -= 1
                    }
                    val bytes = immutableBytes.copyOfRange(start, actualEnd)
                    return AgentEditorTextChunk(
                        range = AgentEditorTextRange(start.toLong(), actualEnd.toLong()),
                        text = bytes.toString(Charsets.UTF_8),
                        isComplete = actualEnd == requestedEnd,
                    )
                }

                override fun close() = Unit
            }
        }

        override fun applyEdits(
            expectedVersion: Long,
            edits: List<AgentEditorByteEdit>,
            operationId: String,
        ): AgentEditorEditResult = AgentEditorEditResult.Rejected(
            "The IDE editor host does not yet expose atomic version-checked edits",
        )
    }

    private companion object {
        const val MAX_OPEN_DOCUMENTS = 100

        fun isUtf8Boundary(bytes: ByteArray, offset: Int): Boolean {
            if (offset == 0 || offset == bytes.size) return true
            if (offset !in 0 until bytes.size) return false
            return (bytes[offset].toInt() and 0xC0) != 0x80
        }
    }
}

package com.zerostudio.idea.editorcore.filesystem.memory

import android.net.Uri
import com.zerostudio.idea.editorcore.filesystem.FileMetadata
import com.zerostudio.idea.editorcore.filesystem.FileResource
import com.zerostudio.idea.editorcore.filesystem.FileSystemException
import com.zerostudio.idea.editorcore.filesystem.FileSystemProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** In-memory provider intended for temporary documents and deterministic tests. */
class MemoryFileSystemProvider : FileSystemProvider {
  override val scheme: String = "memory"

  private data class Node(
    val name: String,
    val directory: Boolean,
    var bytes: ByteArray = ByteArray(0),
    var modifiedMillis: Long = System.currentTimeMillis(),
  )

  private val lock = Any()
  private val nodes = LinkedHashMap<String, Node>()

  init {
    nodes["memory:///"] = Node(name = "", directory = true)
  }

  override suspend fun stat(resource: FileResource): FileMetadata? = synchronized(lock) {
    val node = nodes[normalize(resource)] ?: return@synchronized null
    FileMetadata(
      name = node.name,
      isDirectory = node.directory,
      isFile = !node.directory,
      sizeBytes = if (node.directory) null else node.bytes.size.toLong(),
      lastModifiedMillis = node.modifiedMillis,
      mimeType = null,
      canRead = true,
      canWrite = true,
    )
  }

  override suspend fun list(directory: FileResource): List<FileResource> = synchronized(lock) {
    val parentKey = normalize(directory)
    val parent = nodes[parentKey]
      ?: throw FileSystemException("Memory directory does not exist: $directory")
    if (!parent.directory) throw FileSystemException("Not a memory directory: $directory")
    val prefix = if (parentKey == "memory:///") parentKey else "$parentKey/"
    nodes.keys.asSequence()
      .filter { it.startsWith(prefix) && it != parentKey }
      .filter { it.removePrefix(prefix).isNotEmpty() && '/' !in it.removePrefix(prefix) }
      .map { FileResource(Uri.parse(it)) }
      .toList()
  }

  override suspend fun openRead(resource: FileResource): InputStream = synchronized(lock) {
    val node = nodes[normalize(resource)]
      ?: throw FileSystemException("Memory resource does not exist: $resource")
    if (node.directory) throw FileSystemException("Cannot read a directory: $resource")
    ByteArrayInputStream(node.bytes.copyOf())
  }

  override suspend fun openWrite(resource: FileResource, truncate: Boolean): OutputStream {
    val key = normalize(resource)
    synchronized(lock) {
      val existing = nodes[key]
      if (existing?.directory == true) throw FileSystemException("Cannot write a directory: $resource")
      ensureParentExists(key)
    }
    val initial = synchronized(lock) {
      if (truncate) ByteArray(0) else nodes[key]?.bytes?.copyOf() ?: ByteArray(0)
    }
    return object : ByteArrayOutputStream(initial.size.coerceAtLeast(32)) {
      init {
        write(initial)
      }

      override fun close() {
        super.close()
        synchronized(lock) {
          val name = resource.uri.lastPathSegment.orEmpty()
          nodes[key] = Node(name = name, directory = false, bytes = toByteArray())
        }
      }
    }
  }

  override suspend fun createDirectory(directory: FileResource): FileResource = synchronized(lock) {
    val key = normalize(directory)
    val existing = nodes[key]
    if (existing != null) {
      if (existing.directory) return@synchronized directory
      throw FileSystemException("A file already exists at: $directory")
    }
    ensureParentExists(key)
    nodes[key] = Node(
      name = directory.uri.lastPathSegment.orEmpty(),
      directory = true,
    )
    directory
  }

  override suspend fun delete(resource: FileResource): Boolean = synchronized(lock) {
    val key = normalize(resource)
    if (key == "memory:///") return@synchronized false
    val node = nodes[key] ?: return@synchronized false
    val prefix = key.trimEnd('/') + "/"
    if (node.directory && nodes.keys.any { it.startsWith(prefix) }) {
      throw FileSystemException("Directory is not empty: $resource")
    }
    nodes.remove(key) != null
  }

  override suspend fun move(source: FileResource, target: FileResource): FileResource =
    synchronized(lock) {
      val sourceKey = normalize(source)
      val targetKey = normalize(target)
      if (sourceKey == "memory:///") throw FileSystemException("Cannot move memory root")
      val node = nodes[sourceKey] ?: throw FileSystemException("Source does not exist: $source")
      if (nodes.containsKey(targetKey)) throw FileSystemException("Target already exists: $target")
      ensureParentExists(targetKey)
      if (node.directory && targetKey.startsWith(sourceKey.trimEnd('/') + "/")) {
        throw FileSystemException("Cannot move a directory into itself")
      }
      val descendants = nodes.entries.filter {
        it.key == sourceKey || it.key.startsWith(sourceKey.trimEnd('/') + "/")
      }
      val moved = descendants.map { (key, value) ->
        val movedValue = if (key == sourceKey) {
          value.copy(name = Uri.parse(targetKey).lastPathSegment.orEmpty())
        } else {
          value
        }
        targetKey + key.removePrefix(sourceKey) to movedValue
      }
      descendants.forEach { nodes.remove(it.key) }
      moved.forEach { (key, value) -> nodes[key] = value }
      target
    }

  private fun ensureParentExists(key: String) {
    val path = Uri.parse(key).encodedPath.orEmpty()
    val parentPath = path.substringBeforeLast('/', "").ifEmpty { "/" }
    val parentKey = "memory://$parentPath"
    val parent = nodes[parentKey] ?: throw FileSystemException("Parent directory does not exist: $parentKey")
    if (!parent.directory) throw FileSystemException("Parent is not a directory: $parentKey")
  }

  private fun normalize(resource: FileResource): String {
    require(resource.scheme == scheme) { "Expected memory URI, got: $resource" }
    val path = resource.uri.encodedPath.orEmpty().trimStart('/')
    return if (path.isEmpty()) "memory:///" else "memory:///$path"
  }

  private fun FileResourceFromString(value: String): FileResource = FileResource(Uri.parse(value))
}

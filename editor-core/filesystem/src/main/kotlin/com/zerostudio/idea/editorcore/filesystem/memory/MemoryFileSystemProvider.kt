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

  override suspend fun createFile(
    parent: FileResource,
    name: String,
    mimeType: String?,
  ): FileResource = synchronized(lock) {
    requireValidName(name)
    val parentKey = normalize(parent)
    val parentNode = nodes[parentKey]
      ?: throw FileSystemException("Memory parent does not exist: $parent")
    if (!parentNode.directory) throw FileSystemException("Not a memory directory: $parent")
    val child = childResource(parent, name)
    val childKey = normalize(child)
    if (nodes.containsKey(childKey)) throw FileSystemException("Resource already exists: $child")
    nodes[childKey] = Node(name = name, directory = false)
    child
  }

  override suspend fun createDirectory(parent: FileResource, name: String): FileResource =
    synchronized(lock) {
      requireValidName(name)
      val parentKey = normalize(parent)
      val parentNode = nodes[parentKey]
        ?: throw FileSystemException("Memory parent does not exist: $parent")
      if (!parentNode.directory) throw FileSystemException("Not a memory directory: $parent")
      val child = childResource(parent, name)
      val childKey = normalize(child)
      if (nodes.containsKey(childKey)) throw FileSystemException("Resource already exists: $child")
      nodes[childKey] = Node(name = name, directory = true)
      child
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

  override suspend fun move(
    source: FileResource,
    targetParent: FileResource,
    newName: String?,
  ): FileResource = synchronized(lock) {
    val sourceKey = normalize(source)
    val targetParentKey = normalize(targetParent)
    if (sourceKey == "memory:///") throw FileSystemException("Cannot move memory root")
    val sourceNode = nodes[sourceKey] ?: throw FileSystemException("Source does not exist: $source")
    val parentNode = nodes[targetParentKey]
      ?: throw FileSystemException("Target parent does not exist: $targetParent")
    if (!parentNode.directory) throw FileSystemException("Target parent is not a directory: $targetParent")
    val targetName = newName ?: sourceNode.name
    requireValidName(targetName)
    val target = childResource(targetParent, targetName)
    val targetKey = normalize(target)
    if (nodes.containsKey(targetKey)) throw FileSystemException("Target already exists: $target")
    if (sourceNode.directory && targetKey.startsWith(sourceKey.trimEnd('/') + "/")) {
      throw FileSystemException("Cannot move a directory into itself")
    }
    val descendants = nodes.entries.filter {
      it.key == sourceKey || it.key.startsWith(sourceKey.trimEnd('/') + "/")
    }
    val moved = descendants.map { (key, value) ->
      val movedValue = if (key == sourceKey) value.copy(name = targetName) else value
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

  private fun childResource(parent: FileResource, name: String): FileResource =
    FileResource(parent.uri.buildUpon().appendPath(name).build())

  private fun normalize(resource: FileResource): String {
    require(resource.scheme == scheme) { "Expected memory URI, got: $resource" }
    val path = resource.uri.encodedPath.orEmpty().trimStart('/')
    return if (path.isEmpty()) "memory:///" else "memory:///$path"
  }

  private fun requireValidName(name: String) {
    require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
      "Invalid resource name: $name"
    }
  }
}

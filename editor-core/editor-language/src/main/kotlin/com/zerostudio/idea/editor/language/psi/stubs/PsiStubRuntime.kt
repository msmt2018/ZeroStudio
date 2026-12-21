package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubIndex
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.LinkedHashMap
import java.util.zip.CRC32

/**
 * Immutable, validated stub tree for one exact document/frontend revision.
 *
 * Stub records contain compact declaration metadata only. They never retain PSI facades,
 * parser-native nodes, document buffers, or frontend session objects.
 */
class PsiStubTree(
  val fileIdentity: LanguageFileIdentity,
  val stubVersion: Int,
  records: Collection<PsiStubRecord>,
) {
  val records: List<PsiStubRecord>
  val root: PsiStubRecord
  private val byId: Map<PsiStubId, PsiStubRecord>
  private val childrenByParent: Map<PsiStubId, List<PsiStubRecord>>

  init {
    require(stubVersion > 0)
    require(records.isNotEmpty()) { "A stub tree must contain a file root record" }

    val normalized = records.map { record ->
      require(record.id.fileIdentity == fileIdentity) {
        "Stub record belongs to a different file identity"
      }
      require(record.id.stubVersion == stubVersion) {
        "Stub record version does not match the tree version"
      }
      val parent = record.parentId
      require(parent == null || parent.fileIdentity == fileIdentity) {
        "Stub parent belongs to a different file identity"
      }
      require(parent == null || parent.stubVersion == stubVersion) {
        "Stub parent version does not match the tree version"
      }
      require(record.attributes.keys.none { it.isBlank() }) {
        "Stub attribute keys must not be blank"
      }
      record.copy(attributes = Collections.unmodifiableMap(LinkedHashMap(record.attributes)))
    }
    val index = LinkedHashMap<PsiStubId, PsiStubRecord>(normalized.size)
    normalized.forEach { record ->
      require(index.put(record.id, record) == null) {
        "Duplicate stub ID: ${record.id.elementId.value}"
      }
    }

    val roots = normalized.filter { it.parentId == null }
    require(roots.size == 1) { "A stub tree must contain exactly one root record" }
    root = roots.single()

    val mutableChildren = LinkedHashMap<PsiStubId, MutableList<PsiStubRecord>>()
    normalized.forEach { record ->
      val parentId = record.parentId ?: return@forEach
      require(parentId != record.id) { "A stub cannot be its own parent" }
      require(parentId in index) { "Stub parent does not exist: ${parentId.elementId.value}" }
      mutableChildren.getOrPut(parentId) { ArrayList() }.add(record)
    }

    val visited = HashSet<PsiStubId>(normalized.size)
    val pending = java.util.ArrayDeque<PsiStubId>()
    pending.addLast(root.id)
    while (pending.isNotEmpty()) {
      val current = pending.removeLast()
      require(visited.add(current)) { "Cycle detected in stub tree" }
      mutableChildren[current].orEmpty().forEach { pending.addLast(it.id) }
    }
    require(visited.size == normalized.size) {
      "Stub tree contains records that are not reachable from the file root"
    }

    this.records = Collections.unmodifiableList(normalized)
    byId = Collections.unmodifiableMap(index)
    childrenByParent = Collections.unmodifiableMap(
      mutableChildren.mapValues { (_, values) -> Collections.unmodifiableList(values.toList()) },
    )
  }

  fun find(id: PsiStubId): PsiStubRecord? = byId[id]

  fun children(parent: PsiStubId, limit: Int): List<PsiStubRecord> {
    require(limit > 0)
    require(parent in byId) { "Unknown stub parent: ${parent.elementId.value}" }
    return Collections.unmodifiableList(childrenByParent[parent].orEmpty().take(limit))
  }
}

/**
 * Versioned bounded binary codec.
 *
 * The envelope contains a magic value, format version, payload length and CRC32. Decode requires
 * the caller's expected LanguageFileIdentity and stub schema version, preventing a valid blob
 * from being attached to another document revision or language frontend.
 */
object PsiStubCodec {
  const val CURRENT_FORMAT_VERSION: Int = 1
  const val DEFAULT_MAX_PAYLOAD_BYTES: Int = 64 * 1024 * 1024
  const val DEFAULT_MAX_RECORDS: Int = 1_000_000
  private const val MAGIC: Int = 0x5A505349
  private const val ENVELOPE_BYTES: Int = 4 + 4 + 4 + 8
  private const val MAX_STRING_BYTES: Int = 1 * 1024 * 1024
  private const val MAX_ATTRIBUTES_PER_RECORD: Int = 256

  fun encode(
    tree: PsiStubTree,
    maxPayloadBytes: Int = DEFAULT_MAX_PAYLOAD_BYTES,
  ): ByteArray {
    require(maxPayloadBytes > 0)
    val payloadBuffer = ByteArrayOutputStream()
    DataOutputStream(payloadBuffer).use { output ->
      writeString(output, tree.fileIdentity.documentId.toString())
      writeString(output, tree.fileIdentity.documentVersion.toString())
      writeString(output, tree.fileIdentity.languageId)
      writeString(output, tree.fileIdentity.frontendId.value)
      writeString(output, tree.fileIdentity.frontendRevision)
      output.writeInt(tree.stubVersion)
      output.writeInt(tree.records.size)
      tree.records.forEach { record ->
        writeString(output, record.id.elementId.value)
        output.writeBoolean(record.parentId != null)
        record.parentId?.let { writeString(output, it.elementId.value) }
        writeString(output, record.kind)
        writeNullableString(output, record.name)
        writeNullableString(output, record.qualifiedName)
        require(record.attributes.size <= MAX_ATTRIBUTES_PER_RECORD) {
          "Stub record has too many attributes"
        }
        output.writeInt(record.attributes.size)
        record.attributes.toSortedMap().forEach { (key, value) ->
          writeString(output, key)
          writeString(output, value)
        }
      }
    }

    val payload = payloadBuffer.toByteArray()
    require(payload.size <= maxPayloadBytes) {
      "Encoded stub payload exceeds maxPayloadBytes=$maxPayloadBytes"
    }
    val checksum = CRC32().apply { update(payload) }.value
    val result = ByteArrayOutputStream(ENVELOPE_BYTES + payload.size)
    DataOutputStream(result).use { output ->
      output.writeInt(MAGIC)
      output.writeInt(CURRENT_FORMAT_VERSION)
      output.writeInt(payload.size)
      output.write(payload)
      output.writeLong(checksum)
    }
    return result.toByteArray()
  }

  fun decode(
    bytes: ByteArray,
    expectedIdentity: LanguageFileIdentity,
    expectedStubVersion: Int,
    maxPayloadBytes: Int = DEFAULT_MAX_PAYLOAD_BYTES,
    maxRecords: Int = DEFAULT_MAX_RECORDS,
  ): PsiStubTree {
    require(expectedStubVersion > 0)
    require(maxPayloadBytes > 0)
    require(maxRecords > 0)
    require(bytes.size >= ENVELOPE_BYTES) { "Truncated stub envelope" }
    require(bytes.size.toLong() <= maxPayloadBytes.toLong() + ENVELOPE_BYTES) {
      "Stub envelope exceeds configured size limit"
    }

    var payload: ByteArray? = null
    var expectedChecksum = -1L
    DataInputStream(ByteArrayInputStream(bytes)).use { input ->
      require(input.readInt() == MAGIC) { "Invalid stub magic" }
      require(input.readInt() == CURRENT_FORMAT_VERSION) { "Unsupported stub codec version" }
      val payloadLength = input.readInt()
      require(payloadLength >= 0 && payloadLength <= maxPayloadBytes) {
        "Invalid stub payload length"
      }
      require(bytes.size == ENVELOPE_BYTES + payloadLength) {
        "Stub envelope length does not match its payload header"
      }
      val payloadBytes = ByteArray(payloadLength)
      input.readFully(payloadBytes)
      payload = payloadBytes
      expectedChecksum = input.readLong()
      require(input.available() == 0) { "Unexpected trailing stub envelope bytes" }
    }

    val payloadBytes = requireNotNull(payload)
    val actualChecksum = CRC32().apply { update(payloadBytes) }.value
    require(actualChecksum == expectedChecksum) { "Stub payload checksum mismatch" }

    val decodedRecords = ArrayList<PsiStubRecord>()
    DataInputStream(ByteArrayInputStream(payloadBytes)).use { input ->
      require(readString(input) == expectedIdentity.documentId.toString()) {
        "Stub document ID does not match the requested file"
      }
      require(readString(input) == expectedIdentity.documentVersion.toString()) {
        "Stub document version does not match the requested file"
      }
      require(readString(input) == expectedIdentity.languageId) {
        "Stub language does not match the requested file"
      }
      require(readString(input) == expectedIdentity.frontendId.value) {
        "Stub frontend ID does not match the requested file"
      }
      require(readString(input) == expectedIdentity.frontendRevision) {
        "Stub frontend revision does not match the requested file"
      }
      val stubVersion = input.readInt()
      require(stubVersion == expectedStubVersion) { "Stub schema version mismatch" }
      val recordCount = input.readInt()
      require(recordCount in 1..maxRecords) { "Invalid stub record count" }

      repeat(recordCount) {
        val elementId = ElementId(readString(input))
        val parentId = if (input.readBoolean()) {
          PsiStubId(expectedIdentity, ElementId(readString(input)), stubVersion)
        } else {
          null
        }
        val kind = readString(input)
        val name = readNullableString(input)
        val qualifiedName = readNullableString(input)
        val attributeCount = input.readInt()
        require(attributeCount in 0..MAX_ATTRIBUTES_PER_RECORD) {
          "Invalid stub attribute count"
        }
        val attributes = LinkedHashMap<String, String>(attributeCount)
        repeat(attributeCount) {
          val key = readString(input)
          val value = readString(input)
          require(attributes.put(key, value) == null) { "Duplicate stub attribute key: $key" }
        }
        decodedRecords += PsiStubRecord(
          id = PsiStubId(expectedIdentity, elementId, stubVersion),
          parentId = parentId,
          kind = kind,
          name = name,
          qualifiedName = qualifiedName,
          attributes = attributes,
        )
      }
      require(input.available() == 0) { "Unexpected trailing stub payload bytes" }
    }
    return PsiStubTree(expectedIdentity, expectedStubVersion, decodedRecords)
  }

  private fun writeString(output: DataOutputStream, value: String) {
    val encoded = value.toByteArray(StandardCharsets.UTF_8)
    require(encoded.size <= MAX_STRING_BYTES) { "Stub string exceeds maximum UTF-8 size" }
    output.writeInt(encoded.size)
    output.write(encoded)
  }

  private fun writeNullableString(output: DataOutputStream, value: String?) {
    output.writeBoolean(value != null)
    if (value != null) writeString(output, value)
  }

  private fun readString(input: DataInputStream): String {
    val length = input.readInt()
    require(length in 0..MAX_STRING_BYTES) { "Invalid stub string length" }
    val encoded = ByteArray(length)
    input.readFully(encoded)
    return StandardCharsets.UTF_8.newDecoder()
      .onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT)
      .decode(ByteBuffer.wrap(encoded))
      .toString()
  }

  private fun readNullableString(input: DataInputStream): String? =
    if (input.readBoolean()) readString(input) else null
}

/**
 * In-memory implementation of the public stub index contract.
 *
 * File replacement validates the complete new tree before mutating any index. Readers observe
 * either the previous file generation or the new generation, never a partially indexed tree.
 */
class DefaultPsiStubIndex : PsiStubIndex {
  private val lock = Any()
  private val files = LinkedHashMap<LanguageFileIdentity, PsiStubTree>()
  private val byName = LinkedHashMap<Pair<String, String>, LinkedHashMap<PsiStubId, PsiStubRecord>>()
  private val byQualifiedName =
    LinkedHashMap<Pair<String, String>, LinkedHashMap<PsiStubId, PsiStubRecord>>()
  private val byParent = LinkedHashMap<PsiStubId, LinkedHashMap<PsiStubId, PsiStubRecord>>()

  override suspend fun findByName(
    languageId: String,
    name: String,
    limit: Int,
  ): List<PsiStubRecord> {
    require(languageId.isNotBlank())
    require(name.isNotEmpty())
    require(limit > 0)
    return synchronized(lock) {
      immutableLimited(byName[languageId to name]?.values, limit)
    }
  }

  override suspend fun findByQualifiedName(
    languageId: String,
    qualifiedName: String,
    limit: Int,
  ): List<PsiStubRecord> {
    require(languageId.isNotBlank())
    require(qualifiedName.isNotEmpty())
    require(limit > 0)
    return synchronized(lock) {
      immutableLimited(byQualifiedName[languageId to qualifiedName]?.values, limit)
    }
  }

  override suspend fun findChildren(parent: PsiStubId, limit: Int): List<PsiStubRecord> {
    require(limit > 0)
    return synchronized(lock) {
      immutableLimited(byParent[parent]?.values, limit)
    }
  }

  override suspend fun replaceFile(
    fileIdentity: LanguageFileIdentity,
    records: List<PsiStubRecord>,
  ) {
    val version = records.firstOrNull()?.id?.stubVersion
      ?: throw IllegalArgumentException("A file stub replacement cannot be empty")
    val newTree = PsiStubTree(fileIdentity, version, records)
    synchronized(lock) {
      files.remove(fileIdentity)?.let(::removeTreeFromIndexes)
      files[fileIdentity] = newTree
      addTreeToIndexes(newTree)
    }
  }

  override suspend fun removeFile(fileIdentity: LanguageFileIdentity) {
    synchronized(lock) {
      files.remove(fileIdentity)?.let(::removeTreeFromIndexes)
    }
  }

  fun tree(fileIdentity: LanguageFileIdentity): PsiStubTree? =
    synchronized(lock) { files[fileIdentity] }

  fun fileCount(): Int = synchronized(lock) { files.size }

  private fun addTreeToIndexes(tree: PsiStubTree) {
    tree.records.forEach { record ->
      val languageId = record.id.fileIdentity.languageId
      record.name?.let { name ->
        byName.getOrPut(languageId to name) { LinkedHashMap() }[record.id] = record
      }
      record.qualifiedName?.let { qualifiedName ->
        byQualifiedName.getOrPut(languageId to qualifiedName) { LinkedHashMap() }[record.id] = record
      }
      record.parentId?.let { parent ->
        byParent.getOrPut(parent) { LinkedHashMap() }[record.id] = record
      }
    }
  }

  private fun removeTreeFromIndexes(tree: PsiStubTree) {
    tree.records.forEach { record ->
      val languageId = record.id.fileIdentity.languageId
      record.name?.let { name ->
        removeIndexEntry(byName, languageId to name, record.id)
      }
      record.qualifiedName?.let { qualifiedName ->
        removeIndexEntry(byQualifiedName, languageId to qualifiedName, record.id)
      }
      record.parentId?.let { parent ->
        removeIndexEntry(byParent, parent, record.id)
      }
    }
  }

  private fun <K> removeIndexEntry(
    index: MutableMap<K, LinkedHashMap<PsiStubId, PsiStubRecord>>,
    key: K,
    id: PsiStubId,
  ) {
    val values = index[key] ?: return
    values.remove(id)
    if (values.isEmpty()) index.remove(key)
  }

  private fun immutableLimited(
    values: Collection<PsiStubRecord>?,
    limit: Int,
  ): List<PsiStubRecord> = Collections.unmodifiableList(values?.take(limit).orEmpty())
}

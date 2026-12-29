/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.projects

import com.zerostudio.idea.eventbus.events.editor.DocumentChangeEvent
import com.zerostudio.idea.eventbus.events.editor.DocumentCloseEvent
import com.zerostudio.idea.eventbus.events.editor.DocumentOpenEvent
import com.zerostudio.idea.eventbus.events.file.FileDeletionEvent
import com.zerostudio.idea.eventbus.events.file.FileRenameEvent
import com.zerostudio.idea.progress.ProgressManager
import com.zerostudio.idea.projects.models.ActiveDocument
import com.zerostudio.idea.projects.models.ActiveDocumentSnapshot
import java.io.BufferedReader
import java.io.InputStream
import java.net.URI
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import org.apache.commons.io.FileUtils
import org.slf4j.LoggerFactory

/**
 * Manages active documents.
 *
 * @author Akash Yadav
 */
object FileManager {

  private val log = LoggerFactory.getLogger(FileManager::class.java)
  private val activeDocuments = ConcurrentHashMap<Path, ActiveDocument>()
  private val activeDocumentsLock = Any()

  fun isActive(uri: URI): Boolean {
    return isActive(Paths.get(uri))
  }

  fun isActive(file: Path): Boolean {
    return this.activeDocuments.containsKey(file.normalize())
  }

  fun getActiveDocument(file: Path): ActiveDocument? {
    return this.activeDocuments[file.normalize()]
  }

  fun getActiveDocumentCount(): Int {
    return this.activeDocuments.size
  }

  /** Returns an immutable, point-in-time copy of all currently open editor documents. */
  fun snapshotActiveDocuments(): List<ActiveDocumentSnapshot> = synchronized(activeDocumentsLock) {
    activeDocuments.values.map { document ->
      ActiveDocumentSnapshot(
        file = document.file,
        version = document.version,
        modified = document.modified,
        content = document.content,
      )
    }.sortedBy { it.file.toString() }
  }

  fun getDocumentContents(file: Path): String {
    val document = getActiveDocument(file)
    if (document != null) {
      return document.content
    }

    return getFileContents(file)
  }

  fun getLastModified(file: Path): Instant {
    val document = getActiveDocument(file)
    if (document != null) {
      return document.modified
    }

    return getLastModifiedFromDisk(file)
  }

  fun getReader(file: Path): BufferedReader {
    val document = getActiveDocument(file)
    if (document != null) {
      return document.reader()
    }

    return createFileReader(file)
  }

  fun getInputStream(file: Path): InputStream {
    val document = getActiveDocument(file)
    if (document != null) {
      return document.inputStream()
    }

    return createFileInputStream(file)
  }

  fun onDocumentOpen(event: DocumentOpenEvent): Unit = synchronized(activeDocumentsLock) {
    activeDocuments[event.openedFile.normalize()] = createDocument(event)
  }

  fun onDocumentContentChange(event: DocumentChangeEvent): Unit = synchronized(activeDocumentsLock) {
    val document = activeDocuments[event.changedFile.normalize()]

    if (document == null) {
      // create document if not already created
      // this should not happen under normal circumstances
      activeDocuments[event.changedFile.normalize()] = createDocument(event)
      log.warn("Document change event received before open event for file {}", event.changedFile)
      return
    }

    document.version = event.version
    document.modified = Instant.now()
    document.content = event.newText ?: document.content
  }

  fun onDocumentClose(event: DocumentCloseEvent): Unit = synchronized(activeDocumentsLock) {
    activeDocuments.remove(event.closedFile.normalize())
  }

  fun onFileRenamed(event: FileRenameEvent): Unit = synchronized(activeDocumentsLock) {
    val oldPath = event.file.toPath().normalize()
    val newPath = event.newFile.toPath().normalize()
    val document = activeDocuments.remove(oldPath)
    if (document != null) {
      // ActiveDocument.file is immutable; create a new value so snapshots report the renamed path.
      activeDocuments[newPath] = ActiveDocument(
        file = newPath,
        version = document.version,
        modified = document.modified,
        content = document.content,
      )
    }
  }

  fun onFileDeleted(event: FileDeletionEvent): Unit = synchronized(activeDocumentsLock) {
    // If the file was an active document, remove the document cache
    activeDocuments.remove(event.file.toPath().normalize())
  }

  private fun createDocument(event: DocumentOpenEvent): ActiveDocument {
    return ActiveDocument(
        file = event.openedFile,
        version = event.version,
        modified = Instant.now(),
        content = event.text,
    )
  }

  private fun createDocument(event: DocumentChangeEvent): ActiveDocument {
    val initialContent = event.newText ?: getFileContents(event.changedFile)
    return ActiveDocument(
        file = event.changedFile,
        version = event.version,
        modified = Instant.now(),
        content = initialContent,
    )
  }

  private fun createFileReader(file: Path): BufferedReader {
    return try {
      Files.newBufferedReader(file)
    } catch (noFile: java.nio.file.NoSuchFileException) {
      log.warn("No such file", noFile)
      "".reader().buffered()
    } catch (cancelled: CancellationException) {
      "".reader().buffered()
    }
  }

  private fun createFileInputStream(file: Path): InputStream {
    return try {
      Files.newInputStream(file)
    } catch (noFile: java.nio.file.NoSuchFileException) {
      log.warn("No such file", noFile)
      "".byteInputStream()
    } catch (cancelled: CancellationException) {
      "".byteInputStream()
    }
  }

  private fun getLastModifiedFromDisk(file: Path): Instant {
    return Files.getLastModifiedTime(file).toInstant()
  }

  private fun getFileContents(file: Path): String {
    return try {
      ProgressManager.abortIfCancelled()
      FileUtils.readFileToString(file.toFile(), Charset.defaultCharset())
    } catch (noFile: java.nio.file.NoSuchFileException) {
      log.warn("No such file", noFile)
      ""
    } catch (cancelled: CancellationException) {
      ""
    }
  }
}

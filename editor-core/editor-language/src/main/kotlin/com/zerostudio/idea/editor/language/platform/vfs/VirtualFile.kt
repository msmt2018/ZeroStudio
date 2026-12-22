package com.zerostudio.idea.editor.language.platform.vfs

import com.zerostudio.idea.editor.language.psi.PsiVirtualFile
import java.net.URI

/**
 * Typed VFS handle preserving provider URI identity. No java.io.File conversion is performed,
 * so SAF/content:// and other virtual providers remain first-class.
 */
class VirtualFile(val psiVirtualFile: PsiVirtualFile) {
  val identity: String
    get() = psiVirtualFile.stableId?.takeIf(String::isNotBlank) ?: psiVirtualFile.uri.toString()
  val uri: URI get() = psiVirtualFile.uri
  val name: String get() = psiVirtualFile.name
  val isValid: Boolean get() = psiVirtualFile.isValid
  val isWritable: Boolean get() = psiVirtualFile.isWritable
  val isDirectory: Boolean get() = psiVirtualFile.isDirectory
  val modificationStamp: Long get() = psiVirtualFile.modificationStamp
  override fun equals(other: Any?): Boolean = other is VirtualFile && identity == other.identity
  override fun hashCode(): Int = identity.hashCode()
  override fun toString(): String = "VirtualFile($identity)"
}

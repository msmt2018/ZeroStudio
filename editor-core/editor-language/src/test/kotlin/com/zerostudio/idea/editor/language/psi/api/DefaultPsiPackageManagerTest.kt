package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiPackageManagerTest {
  private class TestPackage(
    override val id: PsiPackageId,
  ) : PsiPackage {
    override val name = id.qualifiedName.substringAfterLast('.')
    override val qualifiedName = id.qualifiedName
    override val parentPackage: PsiPackage? = null
    override val directories = object : PsiDirectoryContainer {
      override val directories: List<PsiDirectory> = emptyList()
      override suspend fun files(
        scope: PsiFileScope?,
        pageSize: Int,
        maxFiles: Int,
      ): List<PsiSourceFile> = emptyList()
    }
    override val subPackages: List<PsiPackage> = emptyList()
  }

  private class Provider(
    override val id: String,
    override val languageId: String,
    private val values: List<PsiPackage>,
  ) : PsiPackageProvider {
    override suspend fun findPackage(qualifiedName: String): PsiPackage? =
      values.firstOrNull { it.qualifiedName == qualifiedName }

    override suspend fun findPackages(directory: PsiDirectory): List<PsiPackage> = values

    override fun allPackages(scope: PsiFileScope?): Sequence<PsiPackage> = values.asSequence()
  }

  @Test
  fun providerOrderingAndPackageDeduplicationAreDeterministic() = runBlocking {
    val manager = DefaultPsiPackageManager()
    val shared = TestPackage(PsiPackageId("kotlin", "sample"))
    val first = Provider("z.provider", "kotlin", listOf(shared))
    val second = Provider(
      "a.provider",
      "kotlin",
      listOf(TestPackage(PsiPackageId("kotlin", "sample")), TestPackage(PsiPackageId("kotlin", "sample.child"))),
    )
    val firstRegistration = manager.register(first)
    val secondRegistration = manager.register(second)

    assertEquals("sample", manager.findPackage("kotlin", "sample")?.name)
    assertEquals(
      listOf("sample", "sample.child"),
      manager.allPackages("kotlin").map { it.name }.toList(),
    )
    assertEquals(2, manager.findPackages("kotlin", object : PsiDirectory {
      override val metadata = PsiFileMetadata(PsiFileId("root"), "root", "/", true, false)
      override val parent: PsiDirectory? = null
      override suspend fun listChildren(continuation: String?, pageSize: Int) =
        PsiDirectoryPage(emptyList(), null, true)
      override suspend fun findFile(name: String): PsiSourceFile? = null
      override suspend fun findDirectory(name: String): PsiDirectory? = null
    }).size)

    secondRegistration.close()
    secondRegistration.close()
    assertEquals(listOf("sample"), manager.allPackages("kotlin").map { it.name }.toList())
    firstRegistration.close()
    manager.close()
    assertNull(manager.findPackageAfterClose())
  }

  private fun DefaultPsiPackageManager.findPackageAfterClose(): PsiPackage? =
    try {
      runBlocking { findPackage("kotlin", "sample") }
    } catch (_: IllegalStateException) {
      null
    }
}

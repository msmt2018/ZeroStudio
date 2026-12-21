package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.psi.stubs.FilePsiStubPersistenceStore
import java.nio.file.Files
import org.junit.Assert.assertThrows
import org.junit.Test

class PsiRuntimeServicesLifecycleTest {
  @Test
  fun closesOwnedServicesAndRejectsFurtherRegistration() {
    val directory = Files.createTempDirectory("psi-runtime-services")
    try {
      val runtime = DefaultPsiRuntimeServices(
        textProvider = { null },
        persistenceStore = FilePsiStubPersistenceStore(directory),
      )
      runtime.close()
      runtime.close()

      assertThrows(IllegalStateException::class.java) {
        runtime.referenceRegistrar.register(
          PsiReferenceProviderRegistration(
            id = "after-close",
            pattern = PsiElementPattern<PsiElement> { _, _ -> true },
            provider = object : PsiReferenceProvider<PsiElement> {
              override fun references(
                element: PsiElement,
                context: PsiReferenceContext,
              ): List<PsiReference> = emptyList()
            },
          ),
        )
      }
      assertThrows(IllegalStateException::class.java) {
        runtime.modificationTracker.advance(
          com.zerostudio.idea.editor.api.model.DocumentId("closed-runtime"),
        )
      }
      assertThrows(IllegalStateException::class.java) {
        kotlinx.coroutines.runBlocking {
          runtime.packageManager.findPackage("kotlin", "sample")
        }
      }
      assertThrows(IllegalStateException::class.java) {
        kotlinx.coroutines.runBlocking {
          runtime.searchService.search(
            PsiSearchRequest(query = PsiSearchQuery.KindIs("class")),
          )
        }
      }
    } finally {
      directory.toFile().deleteRecursively()
    }
  }
}

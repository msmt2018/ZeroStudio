package com.zerostudio.idea.editor.api.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorExtensionContractTest {

  @Test
  fun descriptorAcceptsStableIdsAndSemanticVersions() {
    val descriptor = EditorExtensionDescriptor(
      id = "com.zerostudio.kotlin",
      version = "1.4.0-rc.2+build.17",
      requiredCapabilities = setOf("editor.document.transactions", "editor.language.providers"),
    )

    assertEquals("com.zerostudio.kotlin", descriptor.id)
    assertEquals("1.4.0-rc.2+build.17", descriptor.version)
    assertEquals(2, descriptor.requiredCapabilities.size)
  }

  @Test
  fun descriptorRejectsMalformedIdentityVersionAndCapabilityIds() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorExtensionDescriptor("Com.ZeroStudio.Kotlin", "1.0.0")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorExtensionDescriptor("com.zerostudio.kotlin", "01.0.0")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorExtensionDescriptor("com.zerostudio.kotlin", "1.0")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorExtensionDescriptor(
        "com.zerostudio.kotlin",
        "1.0.0",
        requiredCapabilities = setOf("Editor.Search"),
      )
    }
  }

  @Test
  fun descriptorDefensivelyCopiesRequiredCapabilities() {
    val source = linkedSetOf("editor.search", "editor.document.transactions")
    val descriptor = EditorExtensionDescriptor(
      "com.zerostudio.search",
      "2.0.0",
      source,
    )
    source.clear()

    assertEquals(2, descriptor.requiredCapabilities.size)
    assertNotSame(source, descriptor.requiredCapabilities)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (descriptor.requiredCapabilities as MutableSet<String>).clear()
    }
  }

  @Test
  fun capabilityResolutionReportsEveryMissingRequirement() {
    val descriptor = EditorExtensionDescriptor(
      "com.zerostudio.kotlin",
      "1.0.0",
      setOf("editor.document.transactions", "editor.language.providers"),
    )

    val result = descriptor.resolveCapabilities(
      setOf("editor.document.transactions", "editor.search"),
    )

    assertFalse(result.isSatisfied)
    assertEquals(setOf("editor.language.providers"), result.missing)
    assertEquals(descriptor.requiredCapabilities, result.required)
  }

  @Test
  fun capabilityResolutionDoesNotTreatUnknownRequirementsAsAvailable() {
    val descriptor = EditorExtensionDescriptor(
      "com.zerostudio.kotlin",
      "1.0.0",
      setOf("editor.document.transactions"),
    )

    val result = descriptor.resolveCapabilities(emptySet())

    assertFalse(result.isSatisfied)
    assertEquals(descriptor.requiredCapabilities, result.missing)
  }

  @Test
  fun capabilityResolutionReturnsSatisfiedOnlyWhenAllRequirementsExist() {
    val descriptor = EditorExtensionDescriptor(
      "com.zerostudio.kotlin",
      "1.0.0",
      setOf("editor.document.transactions"),
    )

    val result = descriptor.resolveCapabilities(
      setOf("editor.document.transactions", "editor.search"),
    )

    assertTrue(result.isSatisfied)
    assertTrue(result.missing.isEmpty())
  }

  @Test
  fun registrationRequiresImplementationAndDescriptorIdentityToMatch() {
    val extension = extension(id = "com.zerostudio.kotlin")
    val descriptor = EditorExtensionDescriptor("com.zerostudio.java", "1.0.0")

    assertThrows(IllegalArgumentException::class.java) {
      EditorExtensionRegistration(extension, descriptor)
    }
  }

  @Test
  fun registrationOrderIsPriorityDescendingThenStableId() {
    val registrations = listOf(
      registration("com.zerostudio.zeta", priority = 10),
      registration("com.zerostudio.beta", priority = 10),
      registration("com.zerostudio.alpha", priority = 20),
      registration("com.zerostudio.low", priority = -1),
    )

    val ordered = registrations.sortedWith(EditorExtensionRegistration.ORDER)

    assertEquals(
      listOf(
        "com.zerostudio.alpha",
        "com.zerostudio.beta",
        "com.zerostudio.zeta",
        "com.zerostudio.low",
      ),
      ordered.map { it.descriptor.id },
    )
  }

  @Test
  fun registrationSnapshotsPriorityAtPublicationTime() {
    var mutablePriority = 10
    val extension = object : EditorExtension {
      override val id: String = "com.zerostudio.mutable"
      override val displayName: String = id
      override val priority: Int get() = mutablePriority
    }
    val registration = EditorExtensionRegistration(
      extension,
      EditorExtensionDescriptor(extension.id, "1.0.0"),
    )

    mutablePriority = -10

    assertEquals(10, registration.priority)
  }

  private fun registration(id: String, priority: Int): EditorExtensionRegistration =
    EditorExtensionRegistration(
      extension = extension(id, priority),
      descriptor = EditorExtensionDescriptor(id, "1.0.0"),
    )

  private fun extension(
    id: String,
    priority: Int = 0,
  ): EditorExtension = object : EditorExtension {
    override val id: String = id
    override val displayName: String = id
    override val priority: Int = priority
  }
}

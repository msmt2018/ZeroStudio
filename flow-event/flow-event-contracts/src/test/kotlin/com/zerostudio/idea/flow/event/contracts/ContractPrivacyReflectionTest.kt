package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.common.DomainContractCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.lang.reflect.Modifier

class ContractPrivacyReflectionTest {
  @Test
  fun eventPayloadsDoNotRetainPlatformHandlesThrowableOrConcreteMutableCollections() {
    val eventClasses = DomainContractCatalog.all.flatMap { descriptor ->
      descriptor.topic.eventClass.getPermittedSubclasses()?.toList().orEmpty()
    }
    assertFalse("Every domain Topic must expose sealed event implementations", eventClasses.isEmpty())
    eventClasses.forEach { type -> assertSafeFields(type) }

    val stateNames = listOf(
      "interaction.SelectionState",
      "editor.DocumentState",
      "workspace.FileTreeState",
      "project.BuildState",
    )
    stateNames.forEach { name ->
      val type = Class.forName("com.zerostudio.idea.flow.event.contracts.$name")
      assertSafeFields(type)
    }
  }

  private fun assertSafeFields(type: Class<*>) {
    type.declaredFields
      .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
      .forEach { field ->
        val fieldType = field.type
        assertFalse("${type.name}.${field.name} must not be Any/Object", fieldType == Any::class.java)
        assertFalse("${type.name}.${field.name} must not retain Throwable", Throwable::class.java.isAssignableFrom(fieldType))
        assertFalse("${type.name}.${field.name} must not retain File", java.io.File::class.java.isAssignableFrom(fieldType))
        assertFalse("${type.name}.${field.name} must not retain Path", java.nio.file.Path::class.java.isAssignableFrom(fieldType))
        assertFalse("${type.name}.${field.name} must not retain Android types", fieldType.name.startsWith("android."))
        assertFalse(
          "${type.name}.${field.name} must not expose concrete mutable collections",
          fieldType == java.util.ArrayList::class.java ||
            fieldType == java.util.HashMap::class.java ||
            fieldType == java.util.HashSet::class.java,
        )
      }
  }
}

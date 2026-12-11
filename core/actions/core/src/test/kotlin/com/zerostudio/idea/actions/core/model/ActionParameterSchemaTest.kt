package com.zerostudio.idea.actions.core.model

import com.zerostudio.idea.actions.core.context.ActionValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionParameterSchemaTest {
  @Test
  fun appliesDefaultsAndValidatesRequiredTypedValues() {
    val schema = ActionParameterSchema(
      id = "file.open.parameters",
      version = 2,
      fields = listOf(
        ActionParameterField("path", ActionParameterType.TEXT, required = true),
        ActionParameterField(
          "readOnly",
          ActionParameterType.BOOLEAN,
          defaultValue = ActionValue.Flag(false),
        ),
        ActionParameterField(
          "encoding",
          ActionParameterType.TEXT,
          defaultValue = ActionValue.Text("UTF-8"),
        ),
      ),
    )

    val parameters = com.zerostudio.idea.actions.core.execution.ActionParameters.from(
      schema,
      mapOf("path" to ActionValue.Text("project/main.kt")),
    )

    assertEquals("file.open.parameters", parameters.schemaId)
    assertEquals(2, parameters.schemaVersion)
    assertEquals(ActionValue.Flag(false), parameters["readOnly"])
    assertEquals(ActionValue.Text("UTF-8"), parameters["encoding"])
    assertTrue(parameters.validate(schema).isEmpty())
  }

  @Test
  fun rejectsMissingRequiredUnknownAndWronglyTypedParameters() {
    val schema = ActionParameterSchema(
      id = "editor.replace.parameters",
      version = 1,
      fields = listOf(
        ActionParameterField("search", ActionParameterType.TEXT, required = true),
        ActionParameterField("replace", ActionParameterType.TEXT, required = true),
      ),
    )
    val violations = schema.validate(
      mapOf(
        "search" to ActionValue.Flag(true),
        "unexpected" to ActionValue.Text("value"),
      )
    )

    assertEquals(3, violations.size)
    assertTrue(violations.any { it.key == "search" && it.message.contains("Expected") })
    assertTrue(violations.any { it.key == "replace" && it.message.contains("Required") })
    assertTrue(violations.any { it.key == "unexpected" && it.message.contains("not declared") })
  }

  @Test
  fun rejectsDuplicateFieldsAndInvalidDefaultTypes() {
    assertThrows(IllegalArgumentException::class.java) {
      ActionParameterSchema(
        "duplicate",
        1,
        listOf(
          ActionParameterField("path", ActionParameterType.TEXT),
          ActionParameterField("path", ActionParameterType.TEXT),
        ),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      ActionParameterField(
        "count",
        ActionParameterType.INTEGER,
        defaultValue = ActionValue.Text("not-an-integer"),
      )
    }
  }

  @Test
  fun rejectsPayloadsCreatedForStaleSchemaVersions() {
    val current = ActionParameterSchema(
      id = "project.import",
      version = 3,
      fields = listOf(ActionParameterField("uri", ActionParameterType.TEXT, required = true)),
    )
    val stale = com.zerostudio.idea.actions.core.execution.ActionParameters(
      mapOf("uri" to ActionValue.Text("content://source")),
      schemaId = "project.import",
      schemaVersion = 2,
    )

    assertThrows(
      com.zerostudio.idea.actions.core.execution.ActionParameterSchemaMismatchException::class.java
    ) {
      stale.withDefaults(current)
    }
  }

  @Test
  fun supportsExplicitExtensionParametersOnlyWhenDeclared() {
    val schema = ActionParameterSchema(
      id = "extension.command",
      version = 1,
      fields = listOf(ActionParameterField("input", ActionParameterType.TEXT)),
      allowUnknownParameters = true,
    )

    assertTrue(schema.validate(
      mapOf("input" to ActionValue.Text("source"), "extension.option" to ActionValue.Flag(true))
    ).isEmpty())
  }
}

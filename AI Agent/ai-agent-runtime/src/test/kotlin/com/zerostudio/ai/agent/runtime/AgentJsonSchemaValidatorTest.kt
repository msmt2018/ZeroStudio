package com.zerostudio.ai.agent.runtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentJsonSchemaValidatorTest {
    private val validator = AgentJsonSchemaValidator()

    @Test
    fun validatesNestedObjectsStringsNumbersAndArrays() {
        val schema = Json.parseToJsonElement(
            """
            {
              "type": "object",
              "required": ["name", "age"],
              "properties": {
                "name": {"type": "string", "minLength": 2, "pattern": "^[A-Z]"},
                "age": {"type": "integer", "minimum": 18, "maximum": 120},
                "tags": {
                  "type": "array",
                  "minItems": 1,
                  "maxItems": 3,
                  "uniqueItems": true,
                  "items": {"type": "string", "minLength": 1}
                }
              },
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject

        val valid = Json.parseToJsonElement(
            """{"name":"ZeroStudio","age":18,"tags":["android","agent"]}""",
        )
        assertTrue(validator.validate(valid, schema).isEmpty())

        val invalid = Json.parseToJsonElement(
            """{"name":"zero","age":17,"tags":["duplicate","duplicate"],"extra":true}""",
        )
        val violations = validator.validate(invalid, schema)
        assertTrue(violations.any { it.contains("pattern") })
        assertTrue(violations.any { it.contains("minimum") })
        assertTrue(violations.any { it.contains("unique") })
        assertTrue(violations.any { it.contains("additional property") })
    }

    @Test
    fun resolvesLocalDefinitionsAndEvaluatesApplicators() {
        val schema = Json.parseToJsonElement(
            """
            {
              "${'": {
                "configuration": {
                  "type": "object",
                  "required": ["enabled"],
                  "properties": {"enabled": {"type": "boolean"}},
                  "additionalProperties": false
                }
              },
              "type": "object",
              "properties": {
                "config": {"${'": "#/\$defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs": {
                "configuration": {
                  "type": "object",
                  "required": ["enabled"],
                  "properties": {"enabled": {"type": "boolean"}},
                  "additionalProperties": false
                }
              },
              "type": "object",
              "properties": {
                "config": {"\$ref": "#/${'/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}ref": "#/\$defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","${'":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs": {
                "configuration": {
                  "type": "object",
                  "required": ["enabled"],
                  "properties": {"enabled": {"type": "boolean"}},
                  "additionalProperties": false
                }
              },
              "type": "object",
              "properties": {
                "config": {"\$ref": "#/${'/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs": {
                "configuration": {
                  "type": "object",
                  "required": ["enabled"],
                  "properties": {"enabled": {"type": "boolean"}},
                  "additionalProperties": false
                }
              },
              "type": "object",
              "properties": {
                "config": {"${'": "#/${'/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}ref": "#/${'/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","${'":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","\$ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}defs/configuration"},
                "mode": {
                  "oneOf": [
                    {"const": "safe"},
                    {"const": "strict"}
                  ]
                }
              },
              "required": ["config", "mode"],
              "additionalProperties": false
            }
            """.trimIndent(),
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"config":{"enabled":true},"mode":"strict"}""")
        val invalid = Json.parseToJsonElement("""{"config":{},"mode":"unsafe"}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertFalse(validator.validate(invalid, schema).isEmpty())
    }

    @Test
    fun rejectsRemoteReferencesAndMalformedPatterns() {
        val remoteReference = Json.parseToJsonElement(
            """{"type":"object","${'":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}
}ref":"https://example.invalid/schema.json"}""",
        ).jsonObject
        val remoteFailure = runCatching {
            validator.validate(Json.parseToJsonElement("{}"), remoteReference)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", remoteFailure.code)

        val malformedPattern = Json.parseToJsonElement(
            """{"type":"string","pattern":"["}""",
        ).jsonObject
        val patternFailure = runCatching {
            validator.validate(Json.parseToJsonElement(""""value""""), malformedPattern)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", patternFailure.code)
    }

    @Test
    fun appliesFormatAndNumericExclusiveBounds() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"email":{"type":"string","format":"email"},"score":{"type":"number","exclusiveMinimum":0,"exclusiveMaximum":1}},"required":["email","score"]}""",
        ).jsonObject
        val valid = Json.parseToJsonElement("""{"email":"dev@example.com","score":0.5}""")
        val invalid = Json.parseToJsonElement("""{"email":"not-an-email","score":1}""")

        assertTrue(validator.validate(valid, schema).isEmpty())
        assertEquals(2, validator.validate(invalid, schema).size)
    }

    @Test
    fun enforcesInputAndTraversalBudgets() {
        val smallValidator = AgentJsonSchemaValidator(maxInstanceBytes = 8, maxDepth = 2, maxNodes = 20)
        val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
        val oversized = runCatching {
            smallValidator.validate(Json.parseToJsonElement("""{"payload":"too large"}"""), schema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_ARGUMENTS", oversized.code)

        val nestedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"a":{"type":"object","properties":{"b":{"type":"object"}}}}}""",
        ).jsonObject
        val deepArguments = Json.parseToJsonElement("""{"a":{"b":{}}}""")
        val depthFailure = runCatching {
            AgentJsonSchemaValidator(maxDepth = 1).validate(deepArguments, nestedSchema)
        }.exceptionOrNull() as AgentJsonSchemaException
        assertEquals("INVALID_TOOL_SCHEMA", depthFailure.code)
    }
}

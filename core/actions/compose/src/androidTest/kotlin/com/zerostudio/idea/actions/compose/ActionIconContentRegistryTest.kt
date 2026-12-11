package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.zerostudio.idea.actions.core.model.ActionIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionIconContentRegistryTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dispatchesDescriptorToItsExactRegisteredResolver() {
        val registry = ActionIconContentRegistry()
        val key = ActionIconResolverKey.Vector("editor.copy")
        registry.register(
            object : ActionIconResolver {
                override val key = key

                @androidx.compose.runtime.Composable
                override fun Content(
                    icon: ActionIcon,
                    modifier: Modifier,
                    contentDescription: String?,
                ) {
                    Text("resolved-vector")
                }
            },
        )

        composeRule.setContent {
            MaterialTheme {
                registry.Content(
                    icon = ActionIcon.Vector("editor.copy"),
                    modifier = Modifier,
                    contentDescription = "Copy",
                )
            }
        }

        composeRule.onNodeWithText("resolved-vector").assertExists()
        assertEquals(1L, registry.version)
        assertEquals(setOf(key), registry.registeredKeys)
        registry.close()
    }

    @Test
    fun rendersAccessibleFallbackForUnregisteredDescriptor() {
        val registry = ActionIconContentRegistry()

        composeRule.setContent {
            MaterialTheme {
                registry.Content(
                    icon = ActionIcon.Provider("missing.extension.icon"),
                    modifier = Modifier,
                    contentDescription = "Extension action",
                )
            }
        }

        composeRule.onNodeWithText("◇").assertExists()
        registry.close()
    }

    @Test
    fun resolverRegistrationAndUnregistrationInvalidateComposeConsumers() {
        val registry = ActionIconContentRegistry()
        val icon = ActionIcon.Vector("runtime.plugin.icon")

        composeRule.setContent {
            MaterialTheme {
                registry.Content(
                    icon = icon,
                    modifier = Modifier,
                    contentDescription = "Plugin action",
                )
            }
        }
        composeRule.onNodeWithText("◇").assertExists()

        lateinit var registration: ActionIconContentRegistry.Registration
        composeRule.runOnIdle {
            registration = registry.register(
                object : ActionIconResolver {
                    override val key = ActionIconResolverKey.Vector("runtime.plugin.icon")

                    @androidx.compose.runtime.Composable
                    override fun Content(
                        icon: ActionIcon,
                        modifier: Modifier,
                        contentDescription: String?,
                    ) {
                        Text("plugin-icon-loaded")
                    }
                },
            )
        }
        composeRule.onNodeWithText("plugin-icon-loaded").assertExists()

        composeRule.runOnIdle { registration.unregister() }
        composeRule.onNodeWithText("◇").assertExists()
        registry.close()
    }

    @Test
    fun rejectsDuplicateResolverKeyAndRegistrationHandleIsIdempotent() {
        val registry = ActionIconContentRegistry()
        val key = ActionIconResolverKey.Resource("app:drawable/edit")
        val resolver = object : ActionIconResolver {
            override val key = key

            @androidx.compose.runtime.Composable
            override fun Content(
                icon: ActionIcon,
                modifier: Modifier,
                contentDescription: String?,
            ) {
                Text("resource")
            }
        }
        val registration = registry.register(resolver)

        assertThrows(IllegalArgumentException::class.java) {
            registry.register(resolver)
        }
        assertTrue(registration.unregister())
        assertFalse(registration.unregister())
        assertEquals(emptySet<ActionIconResolverKey>(), registry.registeredKeys)
        registry.close()
    }
}

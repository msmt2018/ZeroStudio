package com.zerostudio.idea.actions.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.core.model.ActionIcon

/**
 * Resolves an immutable Core icon descriptor into host-owned Compose content.
 *
 * The resolver is presentation-only: it must not invoke actions, retain a Composition, or capture
 * short-lived Android UI objects. Resource lookup and extension icon lifetimes are host concerns.
 * Callers should provide a stable registry instance owned by the Application/Project/Editor scope.
 */
fun interface ActionIconContent {
    @Composable
    fun Content(
        icon: ActionIcon,
        modifier: Modifier,
        contentDescription: String?,
    )
}

/**
 * Stable typed route for a host icon resolver. The route is deliberately separate from Android
 * resource IDs so Core definitions remain portable and serializable.
 */
sealed interface ActionIconResolverKey {
    data class Resource(val key: String) : ActionIconResolverKey {
        init { require(key.isNotBlank()) }
    }

    data class Vector(val key: String) : ActionIconResolverKey {
        init { require(key.isNotBlank()) }
    }

    data class IconFont(val key: String) : ActionIconResolverKey {
        init { require(key.isNotBlank()) }
    }

    data class Provider(val key: String) : ActionIconResolverKey {
        init { require(key.isNotBlank()) }
    }
}

/** Maps a route to the exact Core icon descriptor type. */
fun ActionIcon.resolverKey(): ActionIconResolverKey = when (this) {
    is ActionIcon.Resource -> ActionIconResolverKey.Resource(key)
    is ActionIcon.Vector -> ActionIconResolverKey.Vector(key)
    is ActionIcon.IconFont -> ActionIconResolverKey.IconFont(key)
    is ActionIcon.Provider -> ActionIconResolverKey.Provider(providerKey)
}

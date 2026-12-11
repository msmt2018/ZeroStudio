package com.zerostudio.idea.actions.core.identity

/** Stable, globally unique identity for an action; never use localized text or integer hashes. */
@JvmInline
value class ActionId private constructor(val value: String) {
    companion object {
        operator fun invoke(value: String): ActionId = ActionId(validateIdentifier(value, "action"))
    }
    override fun toString(): String = value
}

/** Stable identity of the feature/provider that owns an action registration. */
@JvmInline
value class ActionProviderId private constructor(val value: String) {
    companion object {
        operator fun invoke(value: String): ActionProviderId =
            ActionProviderId(validateIdentifier(value, "provider"))
    }
    override fun toString(): String = value
}

/** Stable identity of a project/editor/window execution context. */
@JvmInline
value class ActionContextId private constructor(val value: String) {
    companion object {
        operator fun invoke(value: String): ActionContextId =
            ActionContextId(validateIdentifier(value, "context"))
    }
    override fun toString(): String = value
}

/** Stable identity of an optional action group. */
@JvmInline
value class ActionGroupId private constructor(val value: String) {
    companion object {
        operator fun invoke(value: String): ActionGroupId =
            ActionGroupId(validateIdentifier(value, "group"))
    }
    override fun toString(): String = value
}

/** Stable identity of one invocation, suitable for logs and task correlation. */
@JvmInline
value class ActionInvocationId private constructor(val value: String) {
    companion object {
        operator fun invoke(value: String): ActionInvocationId =
            ActionInvocationId(validateIdentifier(value, "invocation"))
    }
    override fun toString(): String = value
}

private fun validateIdentifier(value: String, kind: String): String {
    require(value.isNotBlank()) { "$kind identifier must not be blank" }
    require(value.length <= 256) { "$kind identifier must not exceed 256 characters" }
    require(value.first().isLetterOrDigit()) { "$kind identifier must start with a letter or digit" }
    require(value.all { it.isLetterOrDigit() || it in "._:-" }) {
        "$kind identifier contains unsupported characters: $value"
    }
    return value
}

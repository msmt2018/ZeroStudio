package com.zerostudio.idea.terminal.runtime.api

import java.util.UUID

@JvmInline
value class RootfsId(val value: String) {
    init {
        require(value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")))
        require(value != "." && value != "..")
    }
    override fun toString(): String = value
}

@JvmInline
value class RuntimeSessionId(val value: String) {
    init { require(value.matches(Regex("[A-Za-z0-9_-]{1,80}"))) }
    override fun toString(): String = value
}

@JvmInline
value class RuntimeCommandId(val value: String) {
    init { require(value.matches(Regex("[A-Za-z0-9_-]{1,100}"))) }
    override fun toString(): String = value

    companion object {
        fun new(): RuntimeCommandId = RuntimeCommandId(UUID.randomUUID().toString())
    }
}

@JvmInline
value class DeploymentTaskId(val value: String) {
    init { require(value.isNotBlank() && value.length <= 128) }
    override fun toString(): String = value
}

@JvmInline
value class RuntimeClientId(val value: String) {
    init { require(value.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) }
    override fun toString(): String = value
}

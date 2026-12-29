package com.zerostudio.idea.terminal

import com.zerostudio.idea.utils.Environment
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalProcessEnvironmentTest {
    @Test
    fun coreEnvironmentOwnsPathNormalization() {
        assertEquals(
            "/system/bin:/data/local/bin:/opt/jdk/bin",
            Environment.buildPath(
                "/system/bin:/data/local/bin",
                "",
                null,
                "/data/local/bin:/opt/jdk/bin",
            ),
        )
    }

    @Test
    fun coreEnvironmentOwnsAssignmentMerging() {
        val environment = linkedMapOf("HOME" to "/default")
        Environment.putAssignments(
            environment,
            listOf("HOME=/custom", "TOKEN=a=b=c", "INVALID", "=empty-name", "BAD NAME=value"),
        )
        assertEquals("/custom", environment["HOME"])
        assertEquals("a=b=c", environment["TOKEN"])
        assertEquals(2, environment.size)
    }
    @Test
    fun buildPathPreservesOrderAndRemovesDuplicatesAndBlankEntries() {
        assertEquals(
            "/system/bin:/data/local/bin:/opt/jdk/bin",
            TerminalProcessEnvironment.buildPath(
                "/system/bin:/data/local/bin",
                "",
                null,
                "/data/local/bin:/opt/jdk/bin",
            ),
        )
    }

    @Test
    fun putAssignmentsUsesLastValueAndPreservesEqualsInValue() {
        val environment = linkedMapOf("HOME" to "/default")

        TerminalProcessEnvironment.putAssignments(
            environment,
            listOf("HOME=/custom", "TOKEN=a=b=c", "INVALID", "=empty-name", "BAD NAME=value"),
        )

        assertEquals("/custom", environment["HOME"])
        assertEquals("a=b=c", environment["TOKEN"])
        assertEquals(2, environment.size)
    }
}

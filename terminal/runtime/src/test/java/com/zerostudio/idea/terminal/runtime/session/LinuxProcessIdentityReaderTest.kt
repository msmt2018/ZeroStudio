package com.zerostudio.idea.terminal.runtime.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class LinuxProcessIdentityReaderTest {
    @Test
    fun readsStartTimeAndProcessGroupWhenCommandContainsSpacesAndParentheses() {
        val procRoot = Files.createTempDirectory("runtime-proc-test").toFile()
        try {
            val pid = 4242
            val fields = listOf("S", "100", "200") + List(16) { "0" } + "987654"
            procRoot.resolve("$pid").mkdirs()
            procRoot.resolve("$pid/stat").writeText("$pid (worker (pty) process) ${fields.joinToString(" ")}")

            val identity = LinuxProcessIdentityReader.read(pid, procRoot)

            assertEquals(pid, identity?.processId ?: -1)
            assertEquals(100, identity?.parentProcessId ?: -1)
            assertEquals(200, identity?.processGroupId ?: -1)
            assertEquals(987654L, identity?.startTimeTicks ?: -1L)
        } finally {
            procRoot.deleteRecursively()
        }
    }

    @Test
    fun returnsNullForMissingOrMalformedProcessStat() {
        val procRoot = Files.createTempDirectory("runtime-proc-invalid-test").toFile()
        try {
            procRoot.resolve("7").mkdirs()
            procRoot.resolve("7/stat").writeText("not-a-proc-stat")

            assertNull(LinuxProcessIdentityReader.read(7, procRoot))
            assertNull(LinuxProcessIdentityReader.read(0, procRoot))
        } finally {
            procRoot.deleteRecursively()
        }
    }
}

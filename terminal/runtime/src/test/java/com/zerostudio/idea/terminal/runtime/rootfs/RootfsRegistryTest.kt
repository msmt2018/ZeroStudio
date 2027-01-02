package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RootfsRegistryTest {
    @Test
    fun listInstalledFailsFastWhenAnotherProcessHoldsRegistryLock() {
        val context = RuntimeEnvironment.getApplication<android.app.Application>()
        val registry = RootfsRegistry(context, registryLockTimeoutMillis = 75L)
        val lockFile = File(
            context.filesDir,
            "LinuxSystem/rootfs-registry/registry.lock",
        )
        assertTrue(lockFile.parentFile?.isDirectory == true)

        FileOutputStream(lockFile, true).use { output ->
            val lock = output.channel.lock()
            try {
                val failure = runCatching { registry.listInstalled() }.exceptionOrNull()
                assertTrue(failure is IllegalStateException)
                assertTrue(failure?.message?.contains("Timed out waiting for the Rootfs registry lock") == true)
            } finally {
                lock.release()
            }
        }
    }
}

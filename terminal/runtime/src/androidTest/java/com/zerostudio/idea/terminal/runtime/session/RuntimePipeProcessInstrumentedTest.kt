package com.zerostudio.idea.terminal.runtime.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zerostudio.idea.terminal.terminal.PipeProcess
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RuntimePipeProcessInstrumentedTest {

    @Test
    fun commandProcessKeepsStdoutAndStderrSeparateAndReleasesAllResources() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val outputStreams = CountDownLatch(2)
        val processExited = CountDownLatch(1)
        val stdoutReceived = AtomicBoolean(false)
        val stderrReceived = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>(null)
        var exitCode = Int.MIN_VALUE

        val process = PipeProcess.start(
            executable = "/system/bin/sh",
            workingDirectory = context.filesDir.absolutePath,
            arguments = arrayOf(
                "/system/bin/sh",
                "-c",
                "printf 'stdout-value'; printf 'stderr-value' >&2",
            ),
            environment = arrayOf("PATH=/system/bin"),
            listener = object : PipeProcess.Listener {
                override fun onOutput(
                    stream: PipeProcess.Stream,
                    bytes: ByteArray,
                    length: Int,
                ) {
                    synchronized(this) {
                        when (stream) {
                            PipeProcess.Stream.STDOUT -> {
                                stdout.write(bytes, 0, length)
                                if (stdoutReceived.compareAndSet(false, true)) outputStreams.countDown()
                            }
                            PipeProcess.Stream.STDERR -> {
                                stderr.write(bytes, 0, length)
                                if (stderrReceived.compareAndSet(false, true)) outputStreams.countDown()
                            }
                        }
                    }
                }

                override fun onStarted(processId: Int, processGroupId: Int) {
                    assertTrue(processId > 0)
                    assertEquals(processId, processGroupId)
                }

                override fun onExited(processId: Int, code: Int) {
                    exitCode = code
                    processExited.countDown()
                }

                override fun onError(processId: Int, message: String, cause: Throwable?) {
                    failure.compareAndSet(null, cause ?: IllegalStateException(message))
                }
            },
        )

        try {
            assertTrue("Process did not exit", processExited.await(10, TimeUnit.SECONDS))
            assertTrue("Output pipes did not both produce output", outputStreams.await(10, TimeUnit.SECONDS))
            assertNull("Native process reported an error", failure.get())
            assertEquals(0, exitCode)
            assertEquals(
                "stdout-value",
                String(stdout.toByteArray(), StandardCharsets.UTF_8),
            )
            assertEquals(
                "stderr-value",
                String(stderr.toByteArray(), StandardCharsets.UTF_8),
            )
        } finally {
            process.close()
        }

        assertTrue("Process descriptors or worker threads remain active", process.areResourcesClosed())
    }
}

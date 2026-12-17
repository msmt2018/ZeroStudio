/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.environment

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.EnvironmentCapability
import com.zerostudio.idea.utils.executioncommand.TermuxCommand
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs the legacy sdkresources.tar.gz offline bundle installation as durable background work.
 * The caller must grant persistable read access to the selected document URI before enqueueing.
 */
class EnvironmentOfflineInstallWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val source = inputData.getString(KEY_SOURCE_URI)?.let(Uri::parse)
        ?: return Result.failure(workDataOf(KEY_LOG to "No offline package URI was provided."))
    if (source.scheme != "content") {
      return Result.failure(workDataOf(KEY_LOG to "Offline package must be selected from a document provider."))
    }

    val manager = EnvironmentManagerProvider.get(applicationContext)
    val archive = File(Environment.HOME, "sdkresources.tar.gz")
    val scriptFile = File(Environment.TMP_DIR, "offline_install_${id}.sh")
    return try {
      TerminalRuntimeBootstrap.ensureInitialized(applicationContext)
      manager.prepareBaseDirectories().getOrThrow()
      manager.markPreparing(EnvironmentCapability.JAVA, "Installing offline SDK bundle")
      manager.markPreparing(EnvironmentCapability.ANDROID_SDK, "Installing offline SDK bundle")
      withContext(Dispatchers.IO) {
        archive.parentFile?.let {
          if (!it.isDirectory && !it.mkdirs()) throw IOException("Unable to create offline install directory: $it")
        }
        applicationContext.contentResolver.openInputStream(source)?.use { input ->
          archive.outputStream().buffered().use { output -> input.copyTo(output) }
        } ?: throw IOException("The selected offline package is no longer readable.")
      }
      setProgress(workDataOf(KEY_PROGRESS to 0.25f, KEY_LOG to "Offline bundle copied to app environment."))

      val prerequisites = TermuxCommand.run(applicationContext) {
        label("Offline package prerequisites")
        executable("sh")
        args("-c", "pkg install tar dpkg -y")
      }
      if (!prerequisites.isSuccess) {
        throw IOException("Unable to install tar/dpkg prerequisites: ${prerequisites.stderr}")
      }
      setProgress(workDataOf(KEY_PROGRESS to 0.4f, KEY_LOG to "Termux archive prerequisites are ready."))

      val script = """
        #!/system/bin/sh
        set -eu
        HOME_DIR="${Environment.HOME.absolutePath}"
        PREFIX_DIR="${Environment.PREFIX.absolutePath}"
        CACHE_DIR="${'$'}HOME_DIR/Installcache"
        PKG_DIR="${'$'}CACHE_DIR/packages"
        PROPS_DIR="${'$'}PREFIX_DIR/etc"
        PROPS_FILE="${'$'}PROPS_DIR/ide-environment.properties"

        cleanup() {
          rm -rf "${'$'}CACHE_DIR"
          rm -f "${'$'}HOME_DIR/sdkresources.tar.gz"
        }
        trap cleanup EXIT

        cd "${'$'}HOME_DIR"
        echo "Extracting sdkresources.tar.gz to Installcache..."
        mkdir -p "${'$'}CACHE_DIR"
        tar -xzf sdkresources.tar.gz -C "${'$'}CACHE_DIR"

        echo "Extracting android-sdk.tar.gz..."
        if [ -f "${'$'}CACHE_DIR/android-sdk.tar.gz" ]; then
          tar -xzf "${'$'}CACHE_DIR/android-sdk.tar.gz" -C "${'$'}HOME_DIR"
        else
          echo "WARN: android-sdk.tar.gz not found"
        fi

        echo "Extracting packages.tar.gz..."
        mkdir -p "${'$'}PKG_DIR"
        if [ -f "${'$'}CACHE_DIR/packages.tar.gz" ]; then
          tar -xzf "${'$'}CACHE_DIR/packages.tar.gz" -C "${'$'}PKG_DIR"
          cd "${'$'}PKG_DIR"
          for deb in *.deb; do
            [ -f "${'$'}deb" ] || continue
            dpkg -i "${'$'}deb" || apt install -y "${'$'}deb"
          done
        else
          echo "WARN: packages.tar.gz not found"
        fi

        echo "Updating ide-environment.properties..."
        mkdir -p "${'$'}PROPS_DIR"
        JDK_DIR=""
        for candidate in "${'$'}PREFIX_DIR"/lib/jvm/* "${'$'}PREFIX_DIR"/opt/openjdk*; do
          [ -d "${'$'}candidate" ] || continue
          JDK_DIR="${'$'}candidate"
          break
        done
        if [ -n "${'$'}JDK_DIR" ]; then
          printf 'JAVA_HOME=%s\n' "${'$'}JDK_DIR" > "${'$'}PROPS_FILE"
          echo "JAVA_HOME=${'$'}JDK_DIR"
        else
          echo "WARN: Could not find JDK installation directory"
        fi
        echo "Offline installation completed."
      """.trimIndent()

      withContext(Dispatchers.IO) {
        scriptFile.parentFile?.let {
          if (!it.isDirectory && !it.mkdirs()) throw IOException("Unable to create worker temp directory: $it")
        }
        scriptFile.writeText(script)
        if (!scriptFile.setExecutable(true)) throw IOException("Unable to mark offline install script executable.")
      }
      setProgress(workDataOf(KEY_PROGRESS to 0.55f, KEY_LOG to "Starting offline package extraction and installation."))
      val install = TermuxCommand.run(applicationContext) {
        label("Offline SDK bundle installation")
        executable("sh")
        args(scriptFile.absolutePath)
      }
      val combinedLog = listOf(install.stdout, install.stderr).filter(String::isNotBlank).joinToString("\n")
      setProgress(workDataOf(KEY_PROGRESS to 0.9f, KEY_LOG to combinedLog.takeLast(MAX_LOG_CHARS)))
      if (!install.isSuccess) {
        throw IOException("Offline installation command failed with exit code ${install.exitCode}.")
      }

      val states = manager.verifyRequired()
      val javaReady = states[EnvironmentCapability.JAVA]?.isReady == true
      val sdkReady = states[EnvironmentCapability.ANDROID_SDK]?.isReady == true
      if (!javaReady || !sdkReady) {
        throw IOException("Offline bundle installed but validation failed: " +
          listOfNotNull(
            states[EnvironmentCapability.JAVA]?.detail,
            states[EnvironmentCapability.ANDROID_SDK]?.detail,
          ).joinToString("; "))
      }
      setProgress(workDataOf(KEY_PROGRESS to 1f, KEY_LOG to "Offline installation and environment validation completed."))
      Result.success(workDataOf(KEY_LOG to "Offline installation completed successfully."))
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Throwable) {
      if (runAttemptCount < MAX_RETRIES) {
        Result.retry()
      } else {
        manager.markFailed(EnvironmentCapability.JAVA, error.message)
        manager.markFailed(EnvironmentCapability.ANDROID_SDK, error.message)
        Result.failure(workDataOf(KEY_LOG to (error.message ?: error.javaClass.simpleName)))
      }
    } finally {
      withContext(Dispatchers.IO) {
        scriptFile.delete()
        // The script removes its own cache on normal exit; clean it on failures/cancellation too.
        File(Environment.HOME, "Installcache").deleteRecursively()
        archive.delete()
      }
    }
  }

  companion object {
    const val KEY_SOURCE_URI = "environment.offline.sourceUri"
    const val KEY_PROGRESS = "environment.offline.progress"
    const val KEY_LOG = "environment.offline.log"
    private const val MAX_RETRIES = 2
    private const val MAX_LOG_CHARS = 6000

    fun enqueue(context: Context, sourceUri: Uri) {
      val request = OneTimeWorkRequestBuilder<EnvironmentOfflineInstallWorker>()
        .setInputData(workDataOf(KEY_SOURCE_URI to sourceUri.toString()))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()
      WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork("environment-offline-install", ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
      WorkManager.getInstance(context.applicationContext)
        .cancelUniqueWork("environment-offline-install")
    }
  }
}

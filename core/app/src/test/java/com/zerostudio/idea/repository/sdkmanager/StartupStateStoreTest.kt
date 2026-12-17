package com.zerostudio.idea.repository.sdkmanager

import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartupStateStoreTest {
  private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
  private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(context) }
  private val root by lazy { File(context.cacheDir, "startup-state-test").apply { mkdirs() } }
  private val javaExecutable by lazy { File(root, "jdk/bin/java") }
  private val sdkAnchor by lazy { File(root, "sdk/platform-tools") }

  @Before
  fun setUp() {
    javaExecutable.parentFile?.mkdirs()
    javaExecutable.writeText("test")
    javaExecutable.setExecutable(true)
    sdkAnchor.mkdirs()
    prefs.edit().clear().commit()
  }

  @After
  fun tearDown() {
    prefs.edit().clear().commit()
    root.deleteRecursively()
  }

  private fun persistValidRecord(schema: Int = 1) {
    prefs.edit()
        .putBoolean("startup.onboarding.completed", true)
        .putInt("startup.onboarding.schema", schema)
        .putString("startup.environment.jdkExecutable", javaExecutable.absolutePath)
        .putString("startup.environment.sdkAnchor", sdkAnchor.absolutePath)
        .commit()
  }

  @Test
  fun missingCompletionMarkerKeepsOnboardingRequired() {
    assertThat(StartupStateStore.isSetupComplete(context)).isFalse()
  }

  @Test
  fun validPersistedMarkerAndAnchorsSkipOnboarding() {
    persistValidRecord()
    assertThat(StartupStateStore.isSetupComplete(context)).isTrue()
  }

  @Test
  fun missingJdkExecutableInvalidatesReadiness() {
    persistValidRecord()
    javaExecutable.delete()
    assertThat(StartupStateStore.isSetupComplete(context)).isFalse()
  }

  @Test
  fun missingSdkAnchorInvalidatesReadiness() {
    persistValidRecord()
    sdkAnchor.deleteRecursively()
    assertThat(StartupStateStore.isSetupComplete(context)).isFalse()
  }

  @Test
  fun unsupportedSchemaInvalidatesOldReadinessRecord() {
    persistValidRecord(schema = 0)
    assertThat(StartupStateStore.isSetupComplete(context)).isFalse()
  }

  @Test
  fun invalidateClearsCompletionMarker() {
    persistValidRecord()
    StartupStateStore.invalidate(context)
    assertThat(StartupStateStore.isSetupComplete(context)).isFalse()
  }
}
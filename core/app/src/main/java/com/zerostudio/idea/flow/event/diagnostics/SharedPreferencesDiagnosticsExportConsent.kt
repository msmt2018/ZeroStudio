package com.zerostudio.idea.flow.event.diagnostics

import android.content.Context
import com.zerostudio.idea.flow.event.runtime.monitoring.DiagnosticsExportConsent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Durable, explicit opt-in for local diagnostics export.
 *
 * The default is disabled. The preference contains only the user's consent decision; diagnostic
 * snapshots are not written to SharedPreferences. Export and revocation are serialized so that
 * once revocation returns, no earlier sink write remains in flight.
 */
@Singleton
public class SharedPreferencesDiagnosticsExportConsent @Inject constructor(
  @ApplicationContext context: Context,
) : DiagnosticsExportConsent {
  private val preferences =
    context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
  private val gate = Mutex()

  override fun isGranted(): Boolean =
    preferences.getBoolean(KEY_EXPORT_ENABLED, false)

  override suspend fun setGranted(granted: Boolean) {
    gate.withLock {
      val committed = withContext(Dispatchers.IO) {
        preferences.edit().putBoolean(KEY_EXPORT_ENABLED, granted).commit()
      }
      check(committed) { "Unable to persist diagnostics export consent" }
    }
  }

  override suspend fun <T> withGrantedConsent(block: suspend () -> T): T? =
    gate.withLock {
      if (!isGranted()) return@withLock null
      block()
    }

  public companion object {
    public const val PREFERENCES_NAME: String = "flow_event_diagnostics_consent"
    public const val KEY_EXPORT_ENABLED: String = "export_enabled"
  }
}

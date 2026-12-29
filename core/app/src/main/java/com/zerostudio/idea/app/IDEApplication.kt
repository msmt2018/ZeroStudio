/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * AndroidIDE is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 *
 */

package com.zerostudio.idea.app

import android.content.Intent
import android.net.Uri
import android.os.Trace
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.zerostudio.idea.BuildConfig
import com.zerostudio.idea.activities.editor.IDELogcatReader
import com.zerostudio.idea.ai.agent.IdeAgentRuntimeSessionManager
import com.zerostudio.idea.buildinfo.BuildInfo
import com.zerostudio.idea.events.AppEventsIndex
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceChanged
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceRemoved
import com.zerostudio.idea.flow.event.contracts.settings.SettingsEvent
import com.zerostudio.idea.flow.event.contracts.settings.SettingsSnapshotChanged
import com.zerostudio.idea.flow.event.di.FlowEventApplicationScope
import com.zerostudio.idea.flow.event.diagnostics.ApplicationDiagnosticsController
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import com.zerostudio.idea.flow.event.runtime.startup.RuntimeStartupCompensation
import com.zerostudio.idea.flow.event.runtime.startup.RuntimeStartupStep
import com.zerostudio.idea.flow.event.runtime.startup.RuntimeStartupTransaction
import com.zerostudio.idea.flow.event.network.ConnectivityEventBridge
import com.zerostudio.idea.flow.event.settings.SettingsEventBridge
import com.zerostudio.idea.preferences.internal.DevOpsPreferences
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.resources.localization.LocaleProvider
import com.zerostudio.idea.utils.RecyclableObjectPool
import com.zerostudio.idea.terminal.shared.termux.TermuxRuntimePaths
import com.zerostudio.idea.utils.flashError
import dagger.hilt.android.HiltAndroidApp
import kotlin.system.exitProcess
import javax.inject.Inject
import javax.inject.Provider
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus
import org.slf4j.LoggerFactory

/**
 * Main Application class for AndroidIDE. Initializes global environment, tools, and event bus.
 *
 * 标注 @HiltAndroidApp 以启用 Hilt 依赖注入:
 *   - 设备连接管理 connection 模块用 @HiltViewModel + @Inject + @Module 装配
 *   - Hilt 在编译期生成 Hilt_IDEApplication 并注入到 onCreate 之前
 *   - 所有 SingletonComponent 作用域的 @Provides 都会被装配
 *
 * @author android_zero
 */
@HiltAndroidApp
class IDEApplication : BaseApplication() {

  private var ideLogcatReader: IDELogcatReader? = null

  @Inject lateinit var settingsEventBridgeProvider: Provider<SettingsEventBridge>

  @Inject lateinit var connectivityEventBridgeProvider: Provider<ConnectivityEventBridge>

  @Inject lateinit var flowEventRuntimeProvider: Provider<ApplicationEventRuntime>

  private val activeFlowEventRuntime = AtomicReference<ApplicationEventRuntime?>(null)
  private val flowEventRuntimeStartRequested = AtomicBoolean(false)

  @Inject lateinit var diagnosticsControllerProvider: Provider<ApplicationDiagnosticsController>

  /**
   * Application-owned parent scope for Agent interaction sessions. The manager is lazy so
   * Application startup never initializes providers, opens databases, or starts Agent recovery.
   * Feature hosts must explicitly open and close each session through this manager.
   */
  private val agentRuntimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  val agentRuntimeSessionManager: IdeAgentRuntimeSessionManager by lazy(
    LazyThreadSafetyMode.SYNCHRONIZED
  ) {
    IdeAgentRuntimeSessionManager(this, agentRuntimeScope)
  }

  @Inject
  @FlowEventApplicationScope
  lateinit var flowEventScope: CoroutineScope

  init {
    RecyclableObjectPool.DEBUG = BuildConfig.DEBUG
  }

  override fun onCreate() {
    val bootStart = System.currentTimeMillis()

    instance = this
    super.onCreate()
    TermuxRuntimePaths.initialize(applicationContext)

    // ChatAI's Koin graph and QuickJS native runtime are owned by
    // RikkaHubRuntime and are started when a ChatAI entry point is opened.

    traceStartupSection("App.CrashHandler") {
      val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
      Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
        log.error("Uncaught exception on thread ${thread.name}", failure)
        if (previousHandler != null) {
          previousHandler.uncaughtException(thread, failure)
        } else {
          android.os.Process.killProcess(android.os.Process.myPid())
          exitProcess(10)
        }
      }
    }

    if (BuildConfig.DEBUG) {
      // LeakCanary 2.14 的 RootViewWatcher 在监听到 WebView 的 SelectPopup
      // 弹窗 (chromium 内部 Dialog.show) 时, 会尝试读取一个 bool 资源
      // (leak_canary_watcher_ignore_select_popup), 该资源在某些打包配置
      // 下会从 resource table 中丢失, 导致 Resources$NotFoundException 崩溃.
      // RootViewWatcher 是 LeakCanary 中误报率最高的 watcher (Dialog/Toast
      // 都会触发), 关闭它不影响 Activity/Fragment/ViewModel 泄漏检测.
      // LeakCanary 2.14 的 AppWatcher.Config 不再提供 watchRootViews 字段,
      // RootViewWatcher 会自动安装且无法通过 config 关闭。此处保留注释说明意图:
      // 若需禁用 RootViewWatcher, 应升级 LeakCanary 或通过反射操作内部开关。
      // leakcanary.AppWatcher.config =
      //     leakcanary.AppWatcher.config.copy(watchRootViews = false)

      if (DevOpsPreferences.dumpLogs) {
        startLogcatReader()
      }
    }

    val eventBusBuilder = EventBus.builder().addIndex(AppEventsIndex())
    runCatching {
      Class.forName("com.zerostudio.idea.events.EditorEventsIndex")
          .getDeclaredConstructor()
          .newInstance() as org.greenrobot.eventbus.meta.SubscriberInfoIndex
    }.onSuccess(eventBusBuilder::addIndex)
        .onFailure { log.warn("Editor EventBus index is unavailable; using reflective subscriber lookup", it) }
    eventBusBuilder.installDefaultEventBus(true)

    // Event bridges and optional diagnostics are not part of the first-frame critical path.
    // Start them on the application background dispatcher through the transactional owner.
    // Long-lived event infrastructure is started by MainActivity after its first frame.


    log.info("IDEApplication onCreate completed in {} ms", System.currentTimeMillis() - bootStart)
  }

  fun startDeferredRuntime() {
    if (!flowEventRuntimeStartRequested.compareAndSet(false, true)) return
    flowEventScope.launch(Dispatchers.Default) {
      try {
        startFlowEventRuntime()
      } catch (cancelled: CancellationException) {
        closeFlowEventRuntime()
        flowEventRuntimeStartRequested.set(false)
        throw cancelled
      } catch (failure: Throwable) {
        closeFlowEventRuntime()
        flowEventRuntimeStartRequested.set(false)
        log.error("Unable to start the deferred Flow Event runtime", failure)
      }
    }
  }

  fun showChangelog() {
    val intent = Intent(Intent.ACTION_VIEW)
    var version = BuildInfo.VERSION_NAME_SIMPLE
    if (!version.startsWith('v')) {
      version = "v${version}"
    }
    intent.data = Uri.parse("${BuildInfo.REPO_URL}/releases/tag/${version}")
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
      startActivity(intent)
    } catch (th: Throwable) {
      log.error("Unable to start activity to show changelog", th)
      flashError("Unable to start activity")
    }
  }

  /** Starts the application event domain and its long-lived bridges as one rollback unit. */
  private suspend fun startFlowEventRuntime() {
    val transaction = RuntimeStartupTransaction()
    val startedBridges = ArrayList<StartedEventBridge>(2)
    val runtime = flowEventRuntimeProvider.get()
    activeFlowEventRuntime.set(runtime)
    transaction.start(
      listOf(
        RuntimeStartupStep("application-domain") {
          runtime.applicationDomain()
          RuntimeStartupCompensation { closeFlowEventRuntime() }
        },
        RuntimeStartupStep("settings-event-bridge") {
          startEventBridge("Settings") { onStarted ->
            settingsEventBridgeProvider.get().run(
              setPreferenceFlowEventSink = { sink -> prefManager.setPreferenceFlowEventSink(sink) },
              onEvent = ::onSettingsEvent,
              onStarted = onStarted,
            )
          }.also { startedBridges += it }
        },
        RuntimeStartupStep("connectivity-event-bridge") {
          startEventBridge("Connectivity") { onStarted ->
            connectivityEventBridgeProvider.get().run(onStarted)
          }.also { startedBridges += it }
        },
      )
    )
    // The transaction verifies readiness before commit. This second owner watches the
    // long-lived bridge lifetime after commit and tears down the Runtime if one exits.
    superviseEventBridges(startedBridges.toList())
    try {
      diagnosticsControllerProvider.get().startIfConsented()
    } catch (failure: Exception) {
      log.warn("Flow Event diagnostics sampling could not be started", failure)
    }
  }

  private fun closeFlowEventRuntime() {
    val runtime = activeFlowEventRuntime.getAndSet(null) ?: return
    try {
      runtime.close()
    } finally {
      flowEventRuntimeStartRequested.set(false)
    }
  }

  /**
   * Waits until a bridge has completed its subscription/source initialization. If it terminates
   * before readiness (or this startup coroutine is cancelled), the step releases its own Job
   * before propagating the failure; the transaction has not registered a compensation yet.
   */
  private suspend fun startEventBridge(
    name: String,
    run: suspend (onStarted: () -> Unit) -> Unit,
  ): StartedEventBridge {
    val ready = CompletableDeferred<Unit>()
    val termination = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
    val job =
      flowEventScope.launch(start = CoroutineStart.UNDISPATCHED) {
        run { ready.complete(Unit) }
      }
    job.invokeOnCompletion { cause ->
      val terminalCause =
        cause ?: IllegalStateException("$name event bridge completed normally")
      termination.set(terminalCause)
      if (!ready.isCompleted) {
        ready.completeExceptionally(
          cause ?: IllegalStateException("$name event bridge completed before becoming ready")
        )
      }
    }

    try {
      ready.await()
    } catch (failure: Throwable) {
      withContext(NonCancellable) { job.cancelAndJoin() }
      throw failure
    }

    return StartedEventBridge(name, job, termination)
  }

  private fun superviseEventBridges(bridges: List<StartedEventBridge>) {
    if (bridges.isEmpty()) return
    flowEventScope.launch(start = CoroutineStart.UNDISPATCHED) {
      val terminated = Channel<StartedEventBridge>(Channel.UNLIMITED)
      val completionHandles = bridges.map { bridge ->
        bridge.job.invokeOnCompletion { terminated.trySend(bridge) }
      }
      val terminatedBridge = terminated.receive()
      completionHandles.forEach { it.dispose() }
      terminated.close()
      val cause = terminatedBridge.terminationCause.get()
        ?: IllegalStateException("${terminatedBridge.name} event bridge terminated unexpectedly")
      log.error(
        "Flow Event bridge {} terminated after startup; shutting down the Runtime",
        terminatedBridge.name,
        cause,
      )
      withContext(NonCancellable) {
        bridges.filterNot { it === terminatedBridge }.forEach { bridge ->
          bridge.job.cancelAndJoin()
        }
        try {
          closeFlowEventRuntime()
        } catch (closeFailure: Throwable) {
          log.error("Flow Event Runtime close failed after bridge termination", closeFailure)
        }
      }
    }
  }

  private class StartedEventBridge(
    val name: String,
    val job: Job,
    val terminationCause: java.util.concurrent.atomic.AtomicReference<Throwable?>,
  ) : RuntimeStartupCompensation {
    override suspend fun verify() {
      val cause = terminationCause.get()
      if (cause != null) {
        throw IllegalStateException("$name event bridge terminated before startup committed", cause)
      }
      check(job.isActive) { "$name event bridge is not active at startup commit" }
    }

    override suspend fun rollback() {
      job.cancelAndJoin()
    }
  }

  private suspend fun onSettingsEvent(event: SettingsEvent) {
    val keys =
        when (event) {
          is PreferenceChanged -> listOf(event.key.value)
          is PreferenceRemoved -> listOf(event.key.value)
          is SettingsSnapshotChanged ->
              listOf(
                  DevOpsPreferences.KEY_DEVOPTS_DEBUGGING_DUMPLOGS,
                  GeneralPreferences.UI_MODE,
                  GeneralPreferences.SELECTED_LOCALE,
              )
          else -> return
        }
    withContext(Dispatchers.Main.immediate) {
      keys.forEach(::applyPreference)
    }
  }

  private fun applyPreference(key: String) {
    when (key) {
      DevOpsPreferences.KEY_DEVOPTS_DEBUGGING_DUMPLOGS -> {
        if (DevOpsPreferences.dumpLogs) {
          startLogcatReader()
        } else {
          stopLogcatReader()
        }
      }
      GeneralPreferences.UI_MODE -> Unit // Compose appearance is driven by ZeroStudioThemePreferenceStore.
      GeneralPreferences.SELECTED_LOCALE -> {
        val selectedLocale = GeneralPreferences.selectedLocale
        val localeListCompat =
            selectedLocale?.let { locale ->
              LocaleProvider.getLocale(locale)?.let { LocaleListCompat.create(it) }
            } ?: LocaleListCompat.getEmptyLocaleList()
        AppCompatDelegate.setApplicationLocales(localeListCompat)
      }
    }
  }

  private fun startLogcatReader() {
    if (ideLogcatReader != null) {
      // already started
      return
    }

    log.info("Starting logcat reader...")
    ideLogcatReader = IDELogcatReader().also { it.start() }
  }

  private fun stopLogcatReader() {
    log.info("Stopping logcat reader...")
    ideLogcatReader?.stop()
    ideLogcatReader = null
  }

  override fun attachBaseContext(base: android.content.Context?) {
    traceStartupSection("App.attachBaseContext") {
      if (base != null) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(base)
        val selectedLocaleKey = prefs.getString(GeneralPreferences.SELECTED_LOCALE, null)
        val localeListCompat =
            selectedLocaleKey?.let { key ->
              LocaleProvider.getLocale(key)?.let { LocaleListCompat.create(it) }
            } ?: LocaleListCompat.getEmptyLocaleList()
        AppCompatDelegate.setApplicationLocales(localeListCompat)
      }
      super.attachBaseContext(base)
    }
  }

  companion object {
    private val log = LoggerFactory.getLogger(IDEApplication::class.java)
    @JvmStatic
    lateinit var instance: IDEApplication
      private set
  }
}


/**
 * Adds stable Perfetto sections around synchronous startup work.
 * Section names must remain short and must not contain user data.
 */
internal inline fun <T> traceStartupSection(name: String, block: () -> T): T {
  Trace.beginSection(name)
  return try {
    block()
  } finally {
    Trace.endSection()
  }
}

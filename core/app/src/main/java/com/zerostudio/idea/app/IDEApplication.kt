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
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.blankj.utilcode.util.ThrowableUtils.getFullStackTrace
import com.google.android.material.color.DynamicColors
import com.zerostudio.idea.BuildConfig
import com.zerostudio.idea.activities.CrashHandlerActivity
import com.zerostudio.idea.activities.editor.IDELogcatReader
import com.zerostudio.idea.buildinfo.BuildInfo
import com.zerostudio.idea.events.AppEventsIndex
import com.zerostudio.idea.events.EditorEventsIndex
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
import com.zerostudio.idea.syntax.colorschemes.SchemeAndroidIDE
import com.zerostudio.idea.ui.themes.IDETheme
import com.zerostudio.idea.ui.themes.IThemeManager
import com.zerostudio.idea.utils.RecyclableObjectPool
import com.zerostudio.idea.utils.flashError
import com.zerostudio.idea.terminal.shared.logger.Logger
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants
import com.zerostudio.idea.terminal.shared.termux.file.TermuxFileUtils
import com.zerostudio.idea.terminal.shared.termux.settings.preferences.TermuxAppSharedPreferences
import com.zerostudio.idea.terminal.shared.termux.settings.properties.TermuxAppSharedProperties
import com.zerostudio.idea.terminal.shared.termux.shell.TermuxShellManager
import com.zerostudio.idea.terminal.shared.termux.shell.am.TermuxAmSocketServer
import com.zerostudio.idea.terminal.shared.termux.shell.command.environment.TermuxShellEnvironment
import com.zerostudio.idea.terminal.shared.termux.theme.TermuxThemeUtils
import com.whl.quickjs.android.QuickJSLoader
import com.zerostudio.idea.terminal.libcommons.application as termuxApplication
import com.zerostudio.idea.terminal.resources.Res as TermuxRes
import dagger.hilt.android.HiltAndroidApp
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import java.lang.Thread.UncaughtExceptionHandler
import kotlin.system.exitProcess
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onJoin
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.di.appModule
import me.rerere.rikkahub.di.dataSourceModule
import me.rerere.rikkahub.di.repositoryModule
import me.rerere.rikkahub.di.viewModelModule
import org.greenrobot.eventbus.EventBus
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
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

  private var uncaughtExceptionHandler: UncaughtExceptionHandler? = null
  private var ideLogcatReader: IDELogcatReader? = null

  @Inject lateinit var settingsEventBridge: SettingsEventBridge

  @Inject lateinit var connectivityEventBridge: ConnectivityEventBridge

  @Inject lateinit var flowEventRuntime: ApplicationEventRuntime

  @Inject lateinit var diagnosticsController: ApplicationDiagnosticsController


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
    initializeTermuxRuntime()

    // 初始化 ZeroStudio-Terminal 模块的全局 Application 引用。
    // 该模块的 libcommons.application 和 resources.Res.application 两个全局变量
    // 原本由 com.zerostudio.idea.terminal.App.onCreate() 赋值, 但 App 类未注册到
    // 任何 AndroidManifest (最终 manifest 用的是 IDEApplication), 所以从未被
    // 实例化, application 一直是 null。
    // 当系统通过 AppComponentFactory 反射实例化 SessionService 时, SessionService
    // 构造函数会访问 Settings.working_Mode, 触发 Preference object 的 <clinit>,
    // 其中 `application!!.getSharedPreferences(...)` 会因 application 为 null 抛
    // NullPointerException -> ExceptionInInitializerError, 导致 SessionService
    // 创建失败。在 super.onCreate() 之后立即赋值, 保证后续所有代码路径都能拿到。
    termuxApplication = this
    TermuxRes.application = this

    applyPersistedLocale()

    // 启动 chatai 模块的 Koin 容器。
    // 原本是 me.rerere.rikkahub.RikkaHubRuntime.ensureKoinStarted(this),
    // 但 RikkaHubRuntime 已被移除, 而 chatai 模块的 Application 类
    // (RikkaHubApp) 没有被注册到 AndroidManifest (manifest 里只有 IDEApplication),
    // 所以原来这条链路下 Koin 根本不会启动, chatai 的 Compose UI
    // (RouteFragment -> RikkahubTheme -> rememberUserSettingsState) 第一次
    // 访问 Koin 就会抛 "KoinApplication has not been started"。
    // 把 startKoin 直接放在这里, 用 chatai 模块的 4 个 module 装配。
    // Robolectric creates a fresh Application instance for multiple tests while the
    // process-wide Koin GlobalContext survives between them. Avoid starting Koin twice.
    if (GlobalContext.getOrNull() == null) {
      startKoin {
        androidLogger()
        androidContext(this@IDEApplication)
        workManagerFactory()
        modules(appModule, viewModelModule, dataSourceModule, repositoryModule)
      }
    }

    // 初始化 QuickJS 原生库。
    // chatai 模块的 Highlighter / CustomJsSearchService / LocalTools 等会在运行时
    // 通过 QuickJSContext.create() 创建 JS 运行时, 而 create() 要求 .so 已加载,
    // 否则抛出 "The so library must be initialized before createContext!"。
    // 原本这行在 RikkaHubApp.onCreate() 中, 但 RikkaHubApp 未注册到 manifest
    // (manifest 里只有 IDEApplication), 所以这条初始化链路被漏掉了。
    // 放在 startKoin 之后、其他业务初始化之前执行。
    // QuickJS native binaries are not loaded in the local JVM/Robolectric test runtime.
    if (android.os.Build.FINGERPRINT != "robolectric") {
      QuickJSLoader.init()
    }

    uncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, th -> handleCrash(thread, th) }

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

    EventBus.builder()
        .addIndex(AppEventsIndex())
        .addIndex(EditorEventsIndex())
        .installDefaultEventBus(true)

    flowEventScope.launch {
      try {
        startFlowEventRuntime()
      } catch (failure: kotlinx.coroutines.CancellationException) {
        throw failure
      } catch (failure: Throwable) {
        log.error("Flow Event application startup failed; completed startup steps were rolled back", failure)
      }
    }

    AppCompatDelegate.setDefaultNightMode(GeneralPreferences.uiMode)

    if (IThemeManager.getInstance().getCurrentTheme() == IDETheme.MATERIAL_YOU) {
      DynamicColors.applyToActivitiesIfAvailable(this)
    }

    EditorColorScheme.setDefault(SchemeAndroidIDE.newInstance(null))

    log.info("IDEApplication onCreate completed in {} ms", System.currentTimeMillis() - bootStart)
  }

  /**
   * Initializes the Termux shared runtime services required by ZeroStudio's
   * terminal integration. Terminal UI and session lifecycle are owned by
   * :terminal:app; this class initializes shared shell/environment services.
   */
  private fun initializeTermuxRuntime() {
    val context = applicationContext

    Logger.setDefaultLogTag(TermuxConstants.TERMUX_APP_NAME)
    Logger.logDebug("Starting Application")

    TermuxAppSharedPreferences.build(context)?.let { preferences ->
      preferences.setLogLevel(null, preferences.logLevel)
    }

    val properties = TermuxAppSharedProperties.init(context)
    TermuxShellManager.init(context)
    TermuxThemeUtils.setAppNightMode(properties.nightMode)

    val filesDirectoryError =
        TermuxFileUtils.isTermuxFilesDirectoryAccessible(this, true, true)
    val isTermuxFilesDirectoryAccessible = filesDirectoryError == null

    if (isTermuxFilesDirectoryAccessible) {
      Logger.logInfo(TERMUX_LOG_TAG, "Termux files directory is accessible")

      val appsDirectoryError = TermuxFileUtils.isAppsTermuxAppDirectoryAccessible(true, true)
      if (appsDirectoryError != null) {
        Logger.logErrorExtended(
            TERMUX_LOG_TAG,
            "Create apps/termux-app directory failed\n$appsDirectoryError",
        )
        return
      }

      TermuxAmSocketServer.setupTermuxAmSocketServer(context)
    } else {
      Logger.logErrorExtended(
          TERMUX_LOG_TAG,
          "Termux files directory is not accessible\n$filesDirectoryError",
      )
    }

    TermuxShellEnvironment.init(this)
    if (isTermuxFilesDirectoryAccessible) {
      TermuxShellEnvironment.writeEnvironmentToFile(this)
    }
  }

  /**
   * Reads the saved locale key and applies it globally to prevent the system from resetting the app
   * language to the device default on cold start.
   */
  private fun applyPersistedLocale() {
    val selectedLocaleKey = GeneralPreferences.selectedLocale
    val localeListCompat =
        selectedLocaleKey?.let { key ->
          LocaleProvider.getLocale(key)?.let { LocaleListCompat.create(it) }
        } ?: LocaleListCompat.getEmptyLocaleList()
    AppCompatDelegate.setApplicationLocales(localeListCompat)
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
    transaction.start(
      listOf(
        RuntimeStartupStep("application-domain") {
          flowEventRuntime.applicationDomain()
          RuntimeStartupCompensation { flowEventRuntime.close() }
        },
        RuntimeStartupStep("settings-event-bridge") {
          startEventBridge("Settings") { onStarted ->
            settingsEventBridge.run(
              setPreferenceFlowEventSink = { sink -> prefManager.setPreferenceFlowEventSink(sink) },
              onEvent = ::onSettingsEvent,
              onStarted = onStarted,
            )
          }.also { startedBridges += it }
        },
        RuntimeStartupStep("connectivity-event-bridge") {
          startEventBridge("Connectivity") { onStarted ->
            connectivityEventBridge.run(onStarted)
          }.also { startedBridges += it }
        },
      )
    )
    // The transaction verifies readiness before commit. This second owner watches the
    // long-lived bridge lifetime after commit and tears down the Runtime if one exits.
    superviseEventBridges(startedBridges.toList())
    try {
      diagnosticsController.startIfConsented()
    } catch (failure: Exception) {
      log.warn("Flow Event diagnostics sampling could not be started", failure)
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

  @OptIn(ExperimentalCoroutinesApi::class)
  private fun superviseEventBridges(bridges: List<StartedEventBridge>) {
    if (bridges.isEmpty()) return
    flowEventScope.launch(start = CoroutineStart.UNDISPATCHED) {
      val terminatedBridge = select {
        bridges.forEach { bridge ->
          bridge.job.onJoin { bridge }
        }
      }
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
          flowEventRuntime.close()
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
      GeneralPreferences.UI_MODE -> {
        val mode = GeneralPreferences.uiMode
        if (mode != AppCompatDelegate.getDefaultNightMode()) {
          AppCompatDelegate.setDefaultNightMode(mode)
        }
      }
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

  private fun handleCrash(thread: Thread, th: Throwable) {
    writeException(th)

    try {
      val intent = Intent()
      intent.action = CrashHandlerActivity.REPORT_ACTION
      intent.putExtra(CrashHandlerActivity.TRACE_KEY, getFullStackTrace(th))
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      startActivity(intent)
      if (uncaughtExceptionHandler != null) {
        uncaughtExceptionHandler!!.uncaughtException(thread, th)
      }

      exitProcess(1)
    } catch (error: Throwable) {
      log.error("Unable to show crash handler activity", error)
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

  companion object {
    private val log = LoggerFactory.getLogger(IDEApplication::class.java)
    private const val TERMUX_LOG_TAG = "ZeroStudio-Terminal"

    @JvmStatic
    lateinit var instance: IDEApplication
      private set
  }
}

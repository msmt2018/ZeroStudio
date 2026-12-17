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
import com.google.android.material.color.DynamicColors
import com.zerostudio.idea.BuildConfig
import com.zerostudio.idea.activities.editor.IDELogcatReader
import com.zerostudio.idea.buildinfo.BuildInfo
import com.zerostudio.idea.events.AppEventsIndex
import com.zerostudio.idea.events.EditorEventsIndex
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceChanged
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceRemoved
import com.zerostudio.idea.flow.event.contracts.settings.SettingsEvent
import com.zerostudio.idea.flow.event.contracts.settings.SettingsSnapshotChanged
import com.zerostudio.idea.flow.event.di.FlowEventApplicationScope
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
import com.zerostudio.idea.terminal.runtime.TerminalRuntimeInitializer
import com.whl.quickjs.android.QuickJSLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

  private var ideLogcatReader: IDELogcatReader? = null

  @Inject lateinit var settingsEventBridge: SettingsEventBridge

  @Inject lateinit var connectivityEventBridge: ConnectivityEventBridge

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
    TerminalRuntimeInitializer.initialize(this)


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

    flowEventScope.launch(start = CoroutineStart.UNDISPATCHED) {
      settingsEventBridge.run(
        setPreferenceFlowEventSink = { sink -> prefManager.setPreferenceFlowEventSink(sink) },
        onEvent = ::onSettingsEvent,
      )
    }
    flowEventScope.launch { connectivityEventBridge.run() }

    AppCompatDelegate.setDefaultNightMode(GeneralPreferences.uiMode)

    if (IThemeManager.getInstance().getCurrentTheme() == IDETheme.MATERIAL_YOU) {
      DynamicColors.applyToActivitiesIfAvailable(this)
    }

    EditorColorScheme.setDefault(SchemeAndroidIDE.newInstance(null))

    log.info("IDEApplication onCreate completed in {} ms", System.currentTimeMillis() - bootStart)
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

    @JvmStatic
    lateinit var instance: IDEApplication
      private set
  }
}

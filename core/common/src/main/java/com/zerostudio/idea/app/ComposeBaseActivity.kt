/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultContract
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemePreferenceStore
import com.zerostudio.idea.common.ui.adaptive.AdaptiveWindowInfo
import com.zerostudio.idea.common.ui.adaptive.calculateWindowHeightClass
import com.zerostudio.idea.common.ui.adaptive.calculateWindowWidthClass
import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Whether the current Activity window contains a separating fold/hinge.
 *
 * The value is collected from WindowManager while the Activity is STARTED and is
 * provided to the entire Compose tree. Screen layouts remain responsible for
 * deciding how to use the hinge and for consuming their own WindowInsets.
 */
val LocalHasSeparatingHinge = staticCompositionLocalOf { false }

/** Shared window-size and fold posture snapshot for all descendants of ComposeBaseActivity. */
val LocalAdaptiveWindowInfo = staticCompositionLocalOf<AdaptiveWindowInfo> {
  error("LocalAdaptiveWindowInfo is available only inside ComposeBaseActivity content")
}

/**
 * Compose and Material 3 host for ZeroStudio Activities.
 *
 * Subclasses provide only [ScreenContent] and optional lifecycle hooks. This class
 * owns the Activity-scoped task scheduler, the Compose root, edge-to-edge setup,
 * theme application, window-feature observation and lifecycle-bound event hook.
 *
 * It deliberately does not register Activities with the legacy Greenrobot EventBus.
 * New Activity event subscriptions belong in [collectStartedEvents] and must use
 * lifecycle-bound Flow collection. Application-wide event infrastructure remains
 * owned by the application runtime.
 */
abstract class ComposeBaseActivity : AppCompatActivity() {

  private val taskScheduler = ActivityTaskScheduler(
    lifecycle = lifecycle,
    onFailure = ::onActivityTaskFailure,
  )

  private val separatingHinge = mutableStateOf(false)

  /** Enables edge-to-edge by default. A page may opt out only for a documented reason. */
  protected open val edgeToEdgeEnabled: Boolean = true

  /**
   * Called before ComponentActivity/AppCompatActivity onCreate.
   *
   * Use only for APIs that explicitly require execution before super.onCreate,
   * such as SplashScreen.installSplashScreen(). Activity services and Window are
   * not yet ready at this point.
   */
  protected open fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) = Unit

  /** Called after the platform Activity has been created and before Compose is installed. */
  protected open fun onComposeHostCreated(savedInstanceState: Bundle?) = Unit

  /**
   * Collect Activity-visible events while STARTED.
   *
   * The supplied scope is cancelled on STOP and recreated on the next START.
   * Do not launch application-lifetime work from this scope. State that must
   * survive configuration changes belongs in a ViewModel or repository.
   */
  protected open suspend fun collectStartedEvents(scope: CoroutineScope) = Unit

  /** Receives uncaught failures from tasks launched through [activityTasks]. */
  protected open fun onActivityTaskFailure(failure: Throwable) {
    logger.error("Uncaught Activity task failure in {}", javaClass.name, failure)
  }

  /**
   * Activity-owned task scheduler. Every job launched through this scheduler is
   * cancelled when the Activity is destroyed. Use ViewModel/repository scopes for
   * work that must survive Activity recreation.
   */
  protected val activityTasks: ActivityTaskScheduler
    get() = taskScheduler

  @Composable
  protected abstract fun ScreenContent()

  /**
   * Registers a typed Activity Result callback before the Activity reaches STARTED.
   * Call from a subclass property initializer, not from a Composable or lifecycle callback.
   */
  protected fun <I, O> registerActivityResult(
    contract: ActivityResultContract<I, O>,
    callback: ActivityResultCallback<O>,
  ): ActivityResultLauncher<I> = registerForActivityResult(contract, callback)

  /** Registers a lifecycle-bound Back handler, including predictive Back integration. */
  protected fun registerBackHandler(
    enabled: Boolean = true,
    onBack: () -> Unit,
  ): OnBackPressedCallback {
    return object : OnBackPressedCallback(enabled) {
      override fun handleOnBackPressed() = onBack()
    }.also { callback ->
      onBackPressedDispatcher.addCallback(this, callback)
    }
  }

  final override fun onCreate(savedInstanceState: Bundle?) {
    onBeforeSuperOnCreate(savedInstanceState)
    super.onCreate(savedInstanceState)

    installWindowBehavior()
    onComposeHostCreated(savedInstanceState)
    observeWindowFeatures()
    observeStartedEvents()

    setContent {
      val settings by ZeroStudioThemePreferenceStore.observe(applicationContext)
        .collectAsStateWithLifecycle()
      val systemDark = isSystemInDarkTheme()
      val darkTheme = when (settings.colorMode) {
        ZeroStudioColorMode.SYSTEM -> systemDark
        ZeroStudioColorMode.LIGHT -> false
        ZeroStudioColorMode.DARK -> true
      }
      val hasSeparatingHinge by separatingHinge

      SideEffect {
        updateSystemBarAppearance(darkTheme)
      }

      ZeroStudioTheme(
        colorMode = settings.colorMode,
        preset = settings.preset,
        monet = settings.monet,
        dynamicColor = settings.dynamicColor,
        amoledDark = settings.amoledDark,
        seedColor = settings.customSeedColor,
      ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
          val adaptiveInfo = AdaptiveWindowInfo(
            widthClass = calculateWindowWidthClass(maxWidth),
            heightClass = calculateWindowHeightClass(maxHeight),
            isLandscape = maxWidth > maxHeight,
            hasSeparatingHinge = hasSeparatingHinge,
          )
          CompositionLocalProvider(
            LocalHasSeparatingHinge provides hasSeparatingHinge,
            LocalAdaptiveWindowInfo provides adaptiveInfo,
          ) {
            Surface(modifier = Modifier.fillMaxSize()) {
              ScreenContent()
            }
          }
        }
      }
    }
  }

  final override fun onDestroy() {
    taskScheduler.close()
    super.onDestroy()
  }

  private fun installWindowBehavior() {
    if (edgeToEdgeEnabled) {
      enableEdgeToEdge()
    } else {
      WindowCompat.setDecorFitsSystemWindows(window, true)
    }
  }

  private fun updateSystemBarAppearance(darkTheme: Boolean) {
    val controller = WindowInsetsControllerCompat(window, window.decorView)
    controller.isAppearanceLightStatusBars = !darkTheme
    controller.isAppearanceLightNavigationBars = !darkTheme
  }

  private fun observeWindowFeatures() {
    activityTasks.launchStarted {
      WindowInfoTracker.getOrCreate(this@ComposeBaseActivity)
        .windowLayoutInfo(this@ComposeBaseActivity)
        .collect { layoutInfo ->
          separatingHinge.value = layoutInfo.displayFeatures.any { feature ->
            feature is FoldingFeature && feature.isSeparating
          }
        }
    }
  }

  private fun observeStartedEvents() {
    activityTasks.launchMain {
      lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        collectStartedEvents(this)
      }
    }
  }

  companion object {
    private val logger = LoggerFactory.getLogger(ComposeBaseActivity::class.java)
  }
}

/**
 * A single cancellation owner for Activity work.
 *
 * The scheduler uses a SupervisorJob so one failed child task does not cancel
 * unrelated Activity tasks. Exceptions are reported through the Activity callback.
 * close() is idempotent and is called from onDestroy.
 */
class ActivityTaskScheduler internal constructor(
  private val lifecycle: Lifecycle,
  private val onFailure: (Throwable) -> Unit,
) : Closeable {

  private val closed = AtomicBoolean(false)
  private val rootJob = SupervisorJob()
  private val mainHandler = Handler(Looper.getMainLooper())
  private val exceptionHandler = CoroutineExceptionHandler { _, failure ->
    if (!closed.get()) {
      if (Looper.myLooper() == Looper.getMainLooper()) {
        onFailure(failure)
      } else {
        mainHandler.post {
          if (!closed.get()) onFailure(failure)
        }
      }
    }
  }
  private val scope = CoroutineScope(
    rootJob + Dispatchers.Main.immediate + exceptionHandler,
  )

  fun launchMain(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.Main.immediate,
    start = start,
    block = block,
  )

  fun launchDefault(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.Default,
    start = start,
    block = block,
  )

  fun launchIo(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.IO,
    start = start,
    block = block,
  )

  /**
   * Runs [block] only while the Activity is STARTED. The child block is cancelled
   * on STOP and restarted on the next START without accumulating collectors.
   */
  fun launchStarted(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(start = start) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      block(this)
    }
  }

  /** Switches to the main dispatcher without creating an unmanaged scope. */
  suspend fun onMain(block: () -> Unit) {
    withContext(Dispatchers.Main.immediate) {
      block()
    }
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      rootJob.cancel(CancellationException("Activity destroyed"))
    }
  }

  val isClosed: Boolean
    get() = closed.get()
}

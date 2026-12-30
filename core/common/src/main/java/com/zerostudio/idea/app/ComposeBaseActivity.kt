/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultContract
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import java.io.Closeable
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

/**
 * Thin Compose/Material 3 Activity host for ZeroStudio.
 *
 * The base class owns platform lifecycle entry points and composes independent runtime
 * controllers. Theme calculation, window/fold handling and task scheduling are delegated
 * to dedicated components so this class does not become a page or application service.
 *
 * New Compose Activities must not inherit BaseIDEActivity and must not auto-register with
 * Greenrobot EventBus. Activity-visible Flow collection belongs in collectStartedEvents;
 * application-wide event infrastructure remains owned by the Application runtime.
 */
abstract class ComposeBaseActivity : AppCompatActivity() {

  private val taskScheduler = ActivityTaskScheduler(
    lifecycle = lifecycle,
    onFailure = ::onActivityTaskFailure,
  )

  private val activityResources = ActivityResourceScope()

  private val windowController = activityResources.own(
    ComposeActivityWindowController(
      activity = this,
      taskScheduler = taskScheduler,
    ),
  )

  /** Edge-to-edge is the default for all new Compose Activities. */
  protected open val edgeToEdgeEnabled: Boolean = true

  /**
   * Called before super.onCreate. Use only for APIs that explicitly require this timing,
   * such as SplashScreen.installSplashScreen().
   */
  protected open fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) = Unit

  /** Called after super.onCreate and before the Compose content is installed. */
  protected open fun onComposeHostCreated(savedInstanceState: Bundle?) = Unit

  /**
   * Collect Activity-visible events while STARTED. This scope is cancelled on STOP and
   * restarted on the next START. Application-lifetime work must not be launched here.
   */
  protected open suspend fun collectStartedEvents(scope: CoroutineScope) = Unit

  /** Receives uncaught failures from ActivityTaskScheduler on the main thread. */
  protected open fun onActivityTaskFailure(failure: Throwable) {
    logger.error("Uncaught Activity task failure in {}", javaClass.name, failure)
  }

  /** Activity-owned structured-concurrency entry point. */
  protected val activityTasks: ActivityTaskScheduler
    get() = taskScheduler

  /** Transfers ownership of a listener/observer/handle to this Activity. */
  protected fun <T : Closeable> ownActivityResource(resource: T): T =
    activityResources.own(resource)

  /** Registers an idempotent cleanup action for an Activity-bound platform resource. */
  protected fun registerActivityCleanup(cleanup: () -> Unit): Closeable =
    activityResources.register(cleanup)

  @Composable
  protected abstract fun ScreenContent()

  /**
   * Register a typed Activity Result callback before STARTED, preferably in a property
   * initializer. ActivityResultRegistry restores pending results across recreation.
   */
  protected fun <I, O> registerActivityResult(
    contract: ActivityResultContract<I, O>,
    callback: ActivityResultCallback<O>,
  ): ActivityResultLauncher<I> = registerForActivityResult(contract, callback)

  /** Register a lifecycle-bound Back callback with platform predictive-Back support. */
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
    windowController.install(edgeToEdgeEnabled)
    super.onCreate(savedInstanceState)

    onComposeHostCreated(savedInstanceState)
    windowController.startObserving()
    observeStartedEvents()

    setContent {
      ComposeActivityRoot(
        applicationContext = applicationContext,
        windowLayoutInfo = windowController.windowLayoutInfo,
        onSystemBarAppearanceChanged = windowController::updateSystemBarAppearance,
      ) {
        ScreenContent()
      }
    }
  }

  final override fun onDestroy() {
    taskScheduler.close()
    try {
      activityResources.close()
    } catch (failure: Throwable) {
      logger.error("Activity resource cleanup failed in {}", javaClass.name, failure)
    } finally {
      super.onDestroy()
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

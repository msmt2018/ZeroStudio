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
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.Composable
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import org.slf4j.LoggerFactory

/**
 * Thin Compose/Material 3 Activity host for ZeroStudio.
 *
 * The base class owns platform lifecycle entry points and composes independent runtime
 * controllers. Theme calculation, window/fold handling, Flow Event domains and task scheduling
 * are delegated to dedicated components so this class does not become a page or application
 * service.
 *
 * AppCompatActivity is intentional: it is a ComponentActivity Compose host and also supplies
 * AppCompatDelegate integration for the application's language and resource configuration.
 * Compose content is installed with activity-compose; Jetpack Compose has no separate platform
 * ComposeActivity base class.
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

  private val diagnostics = ComposeActivityDiagnostics()

  private val windowController = activityResources.own(
    ComposeActivityWindowController(
      activity = this,
      taskScheduler = taskScheduler,
    ),
  )

  private val eventCoordinator = activityResources.own(
    ComposeActivityEventCoordinator(
      activity = this,
      taskScheduler = taskScheduler,
    ),
  )

  private val permissionCoordinatorDelegate =
    lazy(LazyThreadSafetyMode.NONE) {
      activityResources.own(ComposeActivityPermissionCoordinator(this))
    }

  private val specialAccessCoordinatorDelegate =
    lazy(LazyThreadSafetyMode.NONE) {
      activityResources.own(ComposeActivitySpecialAccessCoordinator(this))
    }

  /** Edge-to-edge is the default for all new Compose Activities. */
  protected open val edgeToEdgeEnabled: Boolean = true

  /** Activity-scoped permission state and request API. */
  protected val activityPermissions: ComposeActivityPermissionCoordinator
    get() = permissionCoordinatorDelegate.value

  /** Activity-scoped overlay, exact-alarm and all-files special access state/navigation. */
  protected val activitySpecialAccess: ComposeActivitySpecialAccessCoordinator
    get() = specialAccessCoordinatorDelegate.value

  /** Privacy-safe Activity-local startup, frame and cleanup diagnostics. */
  protected val activityDiagnosticsSnapshot: StateFlow<ComposeActivityDiagnosticsSnapshot>
    get() = diagnostics.snapshot

  /** StateFlow exposing the process Application event domain owned by ApplicationEventRuntime. */
  protected val applicationEventDomain: StateFlow<EventDomain?>
    get() = eventCoordinator.applicationDomain

  /** StateFlow exposing Pending, Ready, Failed and Closed Activity event-domain states. */
  protected val activityEventState: StateFlow<ComposeActivityEventState>
    get() = eventCoordinator.state

  /**
   * Called before super.onCreate. Use only for APIs that explicitly require this timing,
   * such as SplashScreen.installSplashScreen().
   */
  protected open fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) = Unit

  /** Called after super.onCreate and before the Compose content is installed. */
  protected open fun onComposeHostCreated(savedInstanceState: Bundle?) = Unit

  /**
   * Collect Activity-visible events while STARTED. This scope is cancelled on STOP and
   * restarted on the next START. Use [collectActivityEvents] so subscriptions are always
   * cancelled and joined when the STARTED scope stops.
   */
  protected open suspend fun collectStartedEvents(scope: CoroutineScope) = Unit

  /** Called after the Activity resumes and shared platform state has been refreshed. */
  protected open fun onActivityResumed() = Unit

  /** Receives uncaught failures from ActivityTaskScheduler on the main thread. */
  protected open fun onActivityTaskFailure(failure: Throwable) {
    diagnostics.recordTaskFailure(failure)
    logger.error(
      "Uncaught Activity task failure in {}; type={}",
      javaClass.name,
      failure.javaClass.name,
    )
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

  /** Waits for the shared Application domain; this Activity never closes it. */
  protected suspend fun awaitApplicationEventDomain(): EventDomain =
    checkNotNull(eventCoordinator.awaitApplicationDomain()) {
      "Application event domain is no longer available"
    }

  /** Waits until this Activity's child event domain is ready. */
  protected suspend fun awaitActivityEventDomain(): EventDomain =
    checkNotNull(eventCoordinator.awaitDomain()) {
      "Activity event domain is no longer available"
    }

  /**
   * Collects one topic for the lifetime of the caller's STARTED scope.
   *
   * This method owns the returned subscription handle and always cancels/joins it on STOP.
   */
  protected suspend fun <T : Event> collectActivityEvents(
    topic: EventTopic<T>,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
    onEvent: suspend (EventEnvelope<T>) -> Unit,
  ) = eventCoordinator.collect(topic, mode, options, onEvent)

  /** Awaits the first matching event and cancels its subscription immediately afterward. */
  protected suspend fun <T : Event> awaitOneShotActivityEvent(
    topic: EventTopic<T>,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
  ): EventEnvelope<T> = eventCoordinator.awaitOneShot(topic, mode, options)

  /** Creates a UI effect token whose payload can be consumed successfully only once. */
  protected fun <T> oneShotActivityEvent(payload: T): ComposeActivityOneShotEvent<T> =
    eventCoordinator.oneShot(payload)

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

  override fun onCreate(savedInstanceState: Bundle?) {
    diagnostics.start()
    onBeforeSuperOnCreate(savedInstanceState)
    super.onCreate(savedInstanceState)
    windowController.install(edgeToEdgeEnabled)

    ComposeActivityLocaleController.refreshFromPlatform()
    permissionCoordinatorDelegate.value.refresh()
    specialAccessCoordinatorDelegate.value.refresh()
    onComposeHostCreated(savedInstanceState)
    lifecycle.addObserver(
      LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
          if (permissionCoordinatorDelegate.isInitialized()) {
            permissionCoordinatorDelegate.value.refresh()
          }
          if (specialAccessCoordinatorDelegate.isInitialized()) {
            specialAccessCoordinatorDelegate.value.refresh()
          }
          onActivityResumed()
        }
      },
    )
    windowController.startObserving()
    eventCoordinator.start()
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
    diagnostics.markHostReady()
    diagnostics.observeFirstFrame(window.decorView)
  }

  override fun onDestroy() {
    taskScheduler.close()
    try {
      activityResources.close()
    } catch (failure: Throwable) {
      diagnostics.recordResourceReleaseFailure(failure)
    } finally {
      diagnostics.close()
      super.onDestroy()
    }
  }

  private fun observeStartedEvents() {
    activityTasks.launchStarted {
      collectStartedEvents(this)
    }
  }

  companion object {
    private val logger = LoggerFactory.getLogger(ComposeBaseActivity::class.java)
  }
}

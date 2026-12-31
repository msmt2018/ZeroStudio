/*
 * ZeroStudio single-Activity application entry point.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.livedata.observeAsState
import androidx.core.provider.DocumentsContractCompat
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.zerostudio.idea.R
import com.zerostudio.idea.resources.R as ResourcesR
import com.zerostudio.idea.activities.editor.EditorActivityKt
import com.zerostudio.idea.app.ComposeBaseActivity
import com.zerostudio.idea.app.IDEApplication
import com.zerostudio.idea.startup.bootstrap.StartupDestination
import com.zerostudio.idea.startup.bootstrap.StartupViewModel
import com.zerostudio.idea.ui.screens.home.TemplateDetailsScreen
import com.zerostudio.idea.ui.screens.home.TemplateListScreen
import com.zerostudio.idea.ui.screens.onboarding.OnboardingFlowScreen
import com.zerostudio.idea.ui.screens.home.MainHomeScreenState
import com.zerostudio.idea.ui.screens.startup.StartupRootScreen
import com.zerostudio.idea.ui.screens.startup.StartupLoadingScreen
import com.zerostudio.idea.ui.screens.recovery.RecoveryScreen
import com.zerostudio.idea.utils.DialogUtils
import com.zerostudio.idea.utils.flashError
import com.zerostudio.idea.utils.flashInfo
import com.zerostudio.idea.utils.flashSuccess
import com.zerostudio.idea.viewmodel.MainEvent
import com.zerostudio.idea.viewmodel.MainViewModel
import com.zerostudio.idea.viewmodel.onboarding.OnboardingHostViewModel
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import java.io.File

/**
 * The only launcher Activity. Installation onboarding, recovery and IDE home are
 * rendered as root destinations inside this Activity.
 */
class MainActivity : ComposeBaseActivity() {

  // MainActivity uses lifecycle-aware Flow events and has no legacy EventBus subscribers.
  // Do not register this Activity with EventBus during onStart().
  override val subscribeToEvents: Boolean = false

  private val viewModel by viewModels<MainViewModel>()
  private val startupViewModel by viewModels<StartupViewModel>()
  private val setupViewModel by viewModels<ToolchainInstallViewModel>()
  private val terminalViewModel by viewModels<TerminalInitializationViewModel>()
  private val onboardingHostViewModel by viewModels<OnboardingHostViewModel>()
  private var directoryCallback: ((File) -> Unit)? = null
  private var didStartIdeHome = false
  private var didLaunchTerminalAfterOnboarding = false

  private val directoryPicker =
    registerForActivityResult(StartActivityForResult()) { result ->
      val callback = directoryCallback
      directoryCallback = null
      val uri = result.data?.data ?: return@registerForActivityResult

      lifecycleScope.launch {
        val resolution = withContext(Dispatchers.IO) {
          runCatching {
            val pickedDirectory = DocumentFile.fromTreeUri(this@MainActivity, uri)
            check(pickedDirectory != null && pickedDirectory.exists()) {
              "The selected document tree is unavailable."
            }
            val treeDocumentId = DocumentsContractCompat.getTreeDocumentId(uri)
              ?: error("The selected document tree has no document ID.")
            val documentUri = DocumentsContractCompat.buildDocumentUriUsingTree(uri, treeDocumentId)
              ?: error("Unable to resolve the selected document URI.")
            val documentId = DocumentsContractCompat.getDocumentId(documentUri)
              ?: error("The selected document has no ID.")
            when (documentUri.authority) {
              ANDROIDIDE_DOCUMENTS_AUTHORITY -> File(documentId)
              ANDROID_DOCUMENTS_AUTHORITY -> {
                val segments = documentId.split(':')
                require(segments.size >= 2 && segments[0] == "primary") {
                  "Select a directory from primary shared storage."
                }
                @Suppress("DEPRECATION")
                File(
                  Environment.getExternalStorageDirectory(),
                  segments.drop(1).joinToString(":")
                )
              }
              else -> error(
                getString(
                  ResourcesR.string.err_authority_not_allowed,
                  documentUri.authority.orEmpty()
                )
              )
            }.also { directory ->
              check(directory.isDirectory) { "The selected path is not a directory." }
            }
          }
        }

        resolution.onSuccess { directory ->
          callback?.invoke(directory)
        }.onFailure { failure ->
          flashError(
            failure.message?.takeIf(String::isNotBlank)
              ?: getString(ResourcesR.string.err_invalid_data_by_intent)
          )
        }
      }
    }

  private val onBackPressedCallback =
    object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        if (startupViewModel.uiState.value.destination != StartupDestination.IDE_HOME) {
          isEnabled = false
          onBackPressedDispatcher.onBackPressed()
          isEnabled = true
          return
        }
        if (viewModel.creatingProject.value == true) return

        val current = viewModel.currentScreen.value ?: MainViewModel.SCREEN_MAIN
        val newScreen = when (current) {
          MainViewModel.SCREEN_TEMPLATE_DETAILS -> MainViewModel.SCREEN_TEMPLATE_LIST
          MainViewModel.SCREEN_TEMPLATE_LIST -> MainViewModel.SCREEN_MAIN
          else -> MainViewModel.SCREEN_MAIN
        }

        if (current != newScreen) {
          viewModel.setScreen(newScreen)
        } else {
          isEnabled = false
          onBackPressedDispatcher.onBackPressed()
          isEnabled = true
        }
      }
    }

  private var splashScreen: SplashScreen? = null

  override fun onBeforeSuperOnCreate(savedInstanceState: Bundle?) {
    splashScreen = installSplashScreen()
  }

  override fun onComposeHostCreated(savedInstanceState: Bundle?) {
    splashScreen?.setKeepOnScreenCondition {
      startupViewModel.uiState.value.destination == StartupDestination.BOOTSTRAPPING
    }
    onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
    didLaunchTerminalAfterOnboarding =
      savedInstanceState?.getBoolean(KEY_TERMINAL_NAVIGATION_DISPATCHED) ?: false
  }

    didLaunchTerminalAfterOnboarding =
      savedInstanceState?.getBoolean(STATE_TERMINAL_LAUNCHED_AFTER_ONBOARDING) == true

    setContent {
      val startup by startupViewModel.uiState.collectAsStateWithLifecycle()
      val onboardingHost by onboardingHostViewModel.uiState.collectAsStateWithLifecycle()

      LaunchedEffect(onboardingHost.navigateToMain) {
        if (onboardingHost.navigateToMain && !didLaunchTerminalAfterOnboarding) {
          val rootfsId = terminalViewModel.selectedRootfsId()
          if (rootfsId.isNullOrBlank()) {
            didLaunchTerminalAfterOnboarding = true
            flashError("安装完成，但无法解析所选 Rootfs，未能自动启动终端。")
          } else {
            didLaunchTerminalAfterOnboarding = true
            startActivity(
              Intent(this@MainActivity, TerminalRuntimeActivity::class.java).apply {
                putExtra(TerminalRuntimeActivity.EXTRA_ROOTFS_ID, rootfsId)
                putExtra(
                  TerminalRuntimeActivity.EXTRA_BACKEND_ID,
                  terminalViewModel.selectedBackendId(),
                )
                putExtra(TerminalRuntimeActivity.EXTRA_AUTO_START_SESSION, true)
                putExtra(
                  TerminalRuntimeActivity.EXTRA_ROOT_ACCESS_CONFIRMED,
                  terminalViewModel.isChrootRootAccessConfirmed(),
                )
              },
            )
          }
        }
      }

      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          StartupRootScreen(
            destination = startup.destination,
            loading = { StartupLoadingScreen() },
            onboarding = {
              val hostState by onboardingHostViewModel.uiState.collectAsStateWithLifecycle()
              OnboardingFlowScreen(
                setupViewModel = setupViewModel,
                terminalViewModel = terminalViewModel,
                hostState = hostState,
                onFinish = onboardingHostViewModel::completeSetup,
                onExit = { finish() },
                onClearCompletionError = onboardingHostViewModel::clearCompletionError,
                onStepChanged = { step -> onboardingHostViewModel.updateStepProgress(step) },
                onStepCompleted = { step ->
                  onboardingHostViewModel.updateStepProgress(hostState.currentStepId ?: step, step)
                },
                onToolchainOptionsConfirmed = onboardingHostViewModel::confirmToolchainSelection
              )
            },
            ideHome = {
              val mainViewModel = viewModel
              val currentScreen by mainViewModel.currentScreen.observeAsState(MainViewModel.SCREEN_MAIN)
              val homeScreen = remember(this, mainViewModel) {
                MainHomeScreenState(
                  activity = this,
                  viewModel = mainViewModel,
                  onPickDirectory = ::pickDirectory
                )
              }

  override fun onActivityResumed() {
    if (startupViewModel.uiState.value.destination == StartupDestination.ONBOARDING) {
      onboardingHostViewModel.validateAndNavigateIfReady()
    }
  }

  @Composable
  override fun ScreenContent() {
    val startup by startupViewModel.uiState.collectAsStateWithLifecycle()
    val onboardingHostState by onboardingHostViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(onboardingHostState.navigateToMain) {
      if (
        onboardingHostState.navigateToMain &&
        !didLaunchTerminalAfterOnboarding &&
        !isLaunchingTerminalAfterOnboarding
      ) {
        isLaunchingTerminalAfterOnboarding = true
        try {
          terminalViewModel.handoffTerminalSessionToProduct()
        } catch (cancelled: CancellationException) {
          isLaunchingTerminalAfterOnboarding = false
          throw cancelled
        } catch (failure: Throwable) {
          flashError(
            failure.message?.takeIf(String::isNotBlank)
              ?: "Unable to transfer the onboarding Linux session."
          )
        }
        startActivity(
          Intent(this@MainActivity, TerminalRuntimeActivity::class.java)
            .putExtra(TerminalRuntimeActivity.EXTRA_START_SESSION_AFTER_ONBOARDING, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        didLaunchTerminalAfterOnboarding = true
        isLaunchingTerminalAfterOnboarding = false
      }
    }

    StartupRootScreen(
      destination = startup.destination,
      loading = { StartupLoadingScreen() },
      onboarding = {
        OnboardingFlowScreen(
          setupViewModel = setupViewModel,
          terminalViewModel = terminalViewModel,
          hostState = onboardingHostState,
          onFinish = onboardingHostViewModel::completeSetup,
          onExit = { finish() },
          onClearCompletionError = onboardingHostViewModel::clearCompletionError,
          onStepChanged = { step -> onboardingHostViewModel.updateStepProgress(step) },
          onStepCompleted = { step ->
            onboardingHostViewModel.updateStepProgress(onboardingHostState.currentStepId ?: step, step)
          },
          onToolchainOptionsConfirmed = onboardingHostViewModel::confirmToolchainSelection,
          specialAccess = activitySpecialAccess,
        )
      },
      ideHome = {
        val mainViewModel = viewModel
        val currentScreen by mainViewModel.currentScreen.observeAsState(MainViewModel.SCREEN_MAIN)
        val homeScreen = remember(this, mainViewModel) {
          MainHomeScreenState(
            activity = this,
            viewModel = mainViewModel,
            onPickDirectory = ::pickDirectory,
          )
        }

        LaunchedEffect(Unit) {
          if (mainViewModel.currentScreen.value == -1) {
            mainViewModel.setScreen(MainViewModel.SCREEN_MAIN)
          }
          if (!didStartIdeHome) {
            didStartIdeHome = true
            withFrameNanos { }
            (application as? IDEApplication)?.startDeferredRuntime()
            mainViewModel.checkAndOpenLastProject()
          }
          lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            mainViewModel.mainEvents.collect { event ->
              when (event) {
                is MainEvent.OpenProjectSuccess -> {
                  val intent = Intent(this@MainActivity, EditorActivityKt::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                  }
                  startActivity(intent)
                }
                is MainEvent.ShowMessage -> {
                  if (event.isError) flashError(event.messageResId) else flashInfo(event.messageResId)
                }
                is MainEvent.RequestConfirmOpen -> askProjectOpenPermission(event.projectDir)
              }
            }
          }
        }

  override fun onSaveInstanceState(outState: Bundle) {
    outState.putBoolean(
      STATE_TERMINAL_LAUNCHED_AFTER_ONBOARDING,
      didLaunchTerminalAfterOnboarding,
    )
    super.onSaveInstanceState(outState)
  }

  override fun onResume() {
    super.onResume()
    if (startupViewModel.uiState.value.destination == StartupDestination.ONBOARDING) {
      onboardingHostViewModel.validateAndNavigateIfReady()
    }
  }


  private fun pickDirectory(onPicked: (File) -> Unit) {
    directoryCallback = onPicked
    try {
      directoryPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
    } catch (failure: Exception) {
      directoryCallback = null
      flashError(getString(ResourcesR.string.msg_dir_picker_failed, failure.message))
    }
  }

  private fun askProjectOpenPermission(root: File) {
    DialogUtils.newMaterialDialogBuilder(this)
      .setTitle(R.string.title_confirm_open_project)
      .setMessage(getString(R.string.msg_confirm_open_project, root.absolutePath))
      .setCancelable(false)
      .setPositiveButton(R.string.yes) { _, _ -> openProject(root) }
      .setNegativeButton(R.string.no, null)
      .show()
  }

  fun openProject(root: File) {
    viewModel.openProject(this, root)
  }

  private companion object {
    const val KEY_TERMINAL_NAVIGATION_DISPATCHED = "terminal_navigation_dispatched"
    const val ANDROID_DOCUMENTS_AUTHORITY = "com.android.externalstorage.documents"
    const val ANDROIDIDE_DOCUMENTS_AUTHORITY = "com.zerostudio.idea.documents"
    const val STATE_TERMINAL_LAUNCHED_AFTER_ONBOARDING =
      "main_activity.terminal_launched_after_onboarding"
  }
}

/*
 * ZeroStudio single-Activity application entry point.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.activities

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.provider.DocumentsContractCompat
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.R
import com.zerostudio.idea.resources.R as ResourcesR
import com.zerostudio.idea.activities.editor.EditorActivityKt
import com.zerostudio.idea.app.EdgeToEdgeIDEActivity
import com.zerostudio.idea.fragments.TemplateDetailsFragment
import com.zerostudio.idea.fragments.TemplateListFragment
import com.zerostudio.idea.startup.bootstrap.StartupDestination
import com.zerostudio.idea.startup.bootstrap.StartupViewModel
import com.zerostudio.idea.ui.onboarding.OnboardingFlowScreen
import com.zerostudio.idea.ui.screens.home.MainHomeScreenState
import com.zerostudio.idea.ui.screens.startup.StartupRootScreen
import com.zerostudio.idea.utils.DialogUtils
import com.zerostudio.idea.utils.flashError
import com.zerostudio.idea.utils.flashInfo
import com.zerostudio.idea.viewmodel.MainEvent
import com.zerostudio.idea.viewmodel.MainViewModel
import com.zerostudio.idea.viewmodel.onboarding.OnboardingHostViewModel
import com.zerostudio.idea.viewmodel.onboarding.TerminalInitializationViewModel
import com.zerostudio.idea.viewmodel.onboarding.ToolchainInstallViewModel
import java.io.File
import kotlinx.coroutines.launch

/**
 * The only launcher Activity. Installation onboarding, recovery and IDE home are
 * rendered as root destinations inside this Activity.
 */
class MainActivity : EdgeToEdgeIDEActivity() {

  private val viewModel by viewModels<MainViewModel>()
  private val startupViewModel by viewModels<StartupViewModel>()
  private val setupViewModel by viewModels<ToolchainInstallViewModel>()
  private val terminalViewModel by viewModels<TerminalInitializationViewModel>()
  private val onboardingHostViewModel by viewModels<OnboardingHostViewModel>()

  private var directoryCallback: ((File) -> Unit)? = null
  private var didStartIdeHome = false

  private val directoryPicker =
    registerForActivityResult(StartActivityForResult()) { result ->
      val uri = result.data?.data ?: return@registerForActivityResult
      val pickedDirectory = DocumentFile.fromTreeUri(this, uri)
      if (pickedDirectory == null || !pickedDirectory.exists()) {
        flashError(ResourcesR.string.err_invalid_data_by_intent)
        return@registerForActivityResult
      }

      val documentUri = DocumentsContractCompat.buildDocumentUriUsingTree(
        uri,
        DocumentsContractCompat.getTreeDocumentId(uri)!!
      )!!
      val documentId = DocumentsContractCompat.getDocumentId(documentUri)!!
      val authority = documentUri.authority
      val directory = when (authority) {
        ANDROIDIDE_DOCUMENTS_AUTHORITY -> File(documentId)
        ANDROID_DOCUMENTS_AUTHORITY -> {
          val segments = documentId.split(':')
          if (segments.size < 2 || segments[0] != "primary") {
            flashError(ResourcesR.string.msg_select_from_primary_storage)
            return@registerForActivityResult
          }
          File(Environment.getExternalStorageDirectory(), segments.drop(1).joinToString(":"))
        }
        else -> {
          flashError(getString(ResourcesR.string.err_authority_not_allowed, authority))
          return@registerForActivityResult
        }
      }

      if (!directory.isDirectory) {
        flashError(ResourcesR.string.err_invalid_data_by_intent)
        return@registerForActivityResult
      }
      directoryCallback?.invoke(directory)
      directoryCallback = null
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

  override fun bindLayout(): View = FrameLayout(this).apply {
    id = android.R.id.content
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    onBackPressedDispatcher.addCallback(this, onBackPressedCallback)


    setContent {
      val startup by startupViewModel.uiState.collectAsStateWithLifecycle()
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
                onToolchainOptionsChanged = onboardingHostViewModel::updateToolchainSelection
              )
            },
            ideHome = {
              val mainViewModel = viewModel
              val currentScreen by mainViewModel.currentScreen.observeAsState(MainViewModel.SCREEN_MAIN)
              val legacyContainerId = remember { View.generateViewId() }
              val homeScreen = remember(this, mainViewModel) {
                MainHomeScreenState(
                  activity = this,
                  viewModel = mainViewModel,
                  onPickDirectory = ::pickDirectory
                )
              }

              LaunchedEffect(currentScreen, legacyContainerId) {
                if (currentScreen == MainViewModel.SCREEN_MAIN && !supportFragmentManager.isStateSaved) {
                  supportFragmentManager.findFragmentById(legacyContainerId)?.let { fragment ->
                    supportFragmentManager.beginTransaction().remove(fragment).commit()
                  }
                }
              }

              LaunchedEffect(Unit) {
                if (mainViewModel.currentScreen.value == -1) {
                  mainViewModel.setScreen(MainViewModel.SCREEN_MAIN)
                }
                if (!didStartIdeHome) {
                  didStartIdeHome = true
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

              when (currentScreen) {
                MainViewModel.SCREEN_MAIN -> homeScreen.Content()
                MainViewModel.SCREEN_TEMPLATE_LIST,
                MainViewModel.SCREEN_TEMPLATE_DETAILS -> {
                  LegacyTemplateScreenHost(
                    screen = currentScreen,
                    containerId = legacyContainerId
                  )
                }
                else -> homeScreen.Content()
              }
            },
            recovery = {
              StartupMessageScreen(
                title = getString(R.string.app_name),
                message = startup.initializationFailure
                  ?: "安装状态或关键组件完整性验证失败。请检查安装状态并执行恢复。"
              )
            },
            migration = {
              StartupMessageScreen(
                title = "需要迁移安装数据",
                message = "当前安装状态版本需要迁移。应用已停止自动进入 IDE，避免使用不兼容的安装元数据。"
              )
            }
          )
        }
      }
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
                onToolchainOptionsChanged = onboardingHostViewModel::updateToolchainSelection
              )
            },
            ideHome = {
              when (currentScreen) {
                MainViewModel.SCREEN_MAIN -> homeScreen.Content()
                MainViewModel.SCREEN_TEMPLATE_LIST,
                MainViewModel.SCREEN_TEMPLATE_DETAILS -> {
                  LegacyTemplateScreenHost(
                    screen = currentScreen,
                    containerId = legacyContainerId
                  )
                }
                else -> homeScreen.Content()
              }
            },
            recovery = {
              StartupMessageScreen(
                title = getString(R.string.app_name),
                message = startup.initializationFailure
                  ?: "安装状态或关键组件完整性验证失败。请检查安装状态并执行恢复。"
              )
            },
            migration = {
              StartupMessageScreen(
                title = "需要迁移安装数据",
                message = "当前安装状态版本需要迁移。应用已停止自动进入 IDE，避免使用不兼容的安装元数据。"
              )
            }
          )
        }
      }
    }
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

  @Composable
  private fun StartupLoadingScreen() {
    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.Center
    ) {
      Text("正在恢复 ZeroStudio…", style = MaterialTheme.typography.bodyMedium)
    }
  }

  @Composable
  private fun StartupMessageScreen(title: String, message: String) {
    Column(
      modifier = Modifier.fillMaxSize().padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Text(title, style = MaterialTheme.typography.titleLarge)
      Text(message, style = MaterialTheme.typography.bodyMedium)
    }
  }

  @Composable
  private fun LegacyTemplateScreenHost(screen: Int, containerId: Int)
    val fragment = remember(screen) {
      when (screen) {
        MainViewModel.SCREEN_TEMPLATE_LIST -> TemplateListFragment()
        MainViewModel.SCREEN_TEMPLATE_DETAILS -> TemplateDetailsFragment()
        else -> TemplateListFragment()
      }
    }

    AndroidView(
      factory = { context ->
        FragmentContainerView(context).apply { id = containerId }
      },
      modifier = Modifier.fillMaxSize()
    )

    LaunchedEffect(screen, containerId) {
      val manager = supportFragmentManager
      if (!manager.isStateSaved) {
        manager.beginTransaction()
          .setReorderingAllowed(true)
          .replace(containerId, fragment, "legacy-template-screen-$screen")
          .commit()
      }
    }
  }

  private companion object {
    const val ANDROID_DOCUMENTS_AUTHORITY = "com.android.externalstorage.documents"
    const val ANDROIDIDE_DOCUMENTS_AUTHORITY = "com.zerostudio.idea.documents"
  }
}

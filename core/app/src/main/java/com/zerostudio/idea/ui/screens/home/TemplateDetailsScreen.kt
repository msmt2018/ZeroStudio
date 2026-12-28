/*
 * ZeroStudio Compose template configuration screen.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.home

import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.templates.ITemplateWidgetViewProvider
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.ProjectTemplateRecipeResult
import com.zerostudio.idea.templates.StringParameter
import com.zerostudio.idea.templates.Template
import com.zerostudio.idea.templates.impl.ConstraintVerifier
import com.zerostudio.idea.utils.TemplateRecipeExecutor
import com.zerostudio.idea.viewmodel.MainViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TemplateDetailsScreen(
  mainViewModel: MainViewModel,
  onBack: () -> Unit,
  onProjectCreated: (File) -> Unit,
  modifier: Modifier = Modifier,
) {
  val template by mainViewModel.template.observeAsState()
  val creatingProject by mainViewModel.creatingProject.observeAsState(false)
  var errorMessage by remember(template?.templateId) { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()

  Column(modifier = modifier.fillMaxSize()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      TextButton(onClick = onBack, enabled = !creatingProject) { Text("上一步") }
      Text("配置项目", style = MaterialTheme.typography.titleLarge)
      Spacer(Modifier.height(1.dp))
    }

    if (template == null) {
      Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text("没有选择项目模板")
        TextButton(onClick = onBack) { Text("返回模板列表") }
      }
      return@Column
    }

    val selectedTemplate = template
    if (selectedTemplate !is ProjectTemplate) {
      Text(
        "当前模板类型暂不支持项目创建。",
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(24.dp),
      )
      return@Column
    }

    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
          Text(
            text = stringResource(selectedTemplate.templateName),
            style = MaterialTheme.typography.headlineSmall,
          )
          selectedTemplate.description?.let { description ->
            Spacer(Modifier.height(6.dp))
            Text(
              text = stringResource(description),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        }
      }
      itemsIndexed(
        items = selectedTemplate.widgets,
        key = { index, _ -> "${selectedTemplate.templateId}-widget-$index" },
      ) { _, widget ->
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
          AndroidView(
            factory = { context ->
              ITemplateWidgetViewProvider.getInstance().createView(context, widget).apply {
                layoutParams = ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.WRAP_CONTENT,
                )
              }
            },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
          )
        }
      }
    }

    errorMessage?.let { message ->
      Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      horizontalArrangement = Arrangement.End,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Button(
        enabled = !creatingProject,
        onClick = {
          val current = selectedTemplate
          val valid = current.parameters.filterIsInstance<StringParameter>().all { parameter ->
            ConstraintVerifier.isValid(parameter.value, parameter.constraints)
          }
          if (!valid) {
            errorMessage = "项目参数校验失败，请检查名称、包名和路径。"
            return@Button
          }
          errorMessage = null
          mainViewModel.creatingProject.value = true
          scope.launch {
            try {
              val result = withContext(Dispatchers.IO) {
                current.recipe.execute(TemplateRecipeExecutor())
              }
              check(result is ProjectTemplateRecipeResult) {
                "模板没有返回有效的项目创建结果。"
              }
              mainViewModel.setScreen(MainViewModel.SCREEN_MAIN)
              onProjectCreated(result.data.projectDir)
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (failure: Exception) {
              errorMessage = failure.cause?.message ?: failure.message ?: "项目创建失败"
            } finally {
              mainViewModel.creatingProject.value = false
            }
          }
        },
      ) {
        if (creatingProject) {
          CircularProgressIndicator(
            modifier = Modifier.padding(end = 8.dp),
            strokeWidth = 2.dp,
          )
          Text("正在创建")
        } else {
          Text("创建项目")
        }
      }
    }
  }
}

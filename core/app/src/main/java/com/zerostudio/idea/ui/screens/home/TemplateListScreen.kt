/*
 * ZeroStudio Compose template browser.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zerostudio.idea.templates.Template
import com.zerostudio.idea.templates.TemplateCategory
import com.zerostudio.idea.viewmodel.GridLayoutType
import com.zerostudio.idea.viewmodel.MainViewModel
import com.zerostudio.idea.viewmodel.TemplateListViewModel

@Composable
fun TemplateListScreen(
  mainViewModel: MainViewModel,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
  templateViewModel: TemplateListViewModel = viewModel(),
) {
  val categories by templateViewModel.categories.collectAsStateWithLifecycle()
  val templatesByCategory by templateViewModel.templatesByCategory.collectAsStateWithLifecycle()
  val subCategoriesByCategory by templateViewModel.subCategoriesByCategory.collectAsStateWithLifecycle()
  val templatesBySubCategory by templateViewModel.templatesBySubCategory.collectAsStateWithLifecycle()
  val gridLayout by templateViewModel.gridLayoutType.collectAsStateWithLifecycle()
  val isLoading by templateViewModel.isLoading.collectAsStateWithLifecycle()
  val loadError by templateViewModel.error.collectAsStateWithLifecycle()

  var selectedCategory by remember { mutableStateOf<TemplateCategory?>(null) }
  var selectedSubCategory by remember { mutableStateOf<TemplateCategory.SubCategory?>(null) }

  LaunchedEffect(categories) {
    if (categories.isNotEmpty() && (selectedCategory == null || categories.none { it == selectedCategory })) {
      selectedCategory = categories.first()
    }
  }

  val activeCategory = selectedCategory
  val subCategories = activeCategory?.let { subCategoriesByCategory[it].orEmpty() }.orEmpty()
  LaunchedEffect(activeCategory, subCategories) {
    if (subCategories.isNotEmpty() && (selectedSubCategory == null || subCategories.none { it == selectedSubCategory })) {
      selectedSubCategory = subCategories.first()
    }
  }

  val activeSubCategory = selectedSubCategory
  val templates = when {
    activeCategory == null -> emptyList()
    activeSubCategory == null || activeSubCategory.key == TemplateCategory.All.key ->
      templatesByCategory[activeCategory].orEmpty()
    else -> templatesBySubCategory[activeSubCategory].orEmpty()
  }.filterIsInstance<com.zerostudio.idea.templates.ProjectTemplate>()

  Column(modifier = modifier.fillMaxSize()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      TextButton(onClick = onBack) { Text("返回") }
      Text("项目模板", style = MaterialTheme.typography.titleLarge)
      TextButton(
        onClick = {
          templateViewModel.setGridLayoutType(
            if (gridLayout == GridLayoutType.FOUR_GRID) GridLayoutType.SIX_GRID
            else GridLayoutType.FOUR_GRID
          )
        }
      ) {
        Text(if (gridLayout == GridLayoutType.FOUR_GRID) "三列" else "两列")
      }
    }

    if (categories.isNotEmpty()) {
      ScrollableTabRow(
        selectedTabIndex = categories.indexOf(activeCategory).coerceAtLeast(0),
        edgePadding = 12.dp,
      ) {
        categories.forEach { category ->
          Tab(
            selected = category == activeCategory,
            onClick = {
              selectedCategory = category
              selectedSubCategory = null
            },
            text = { Text(category.title) },
            icon = {
              category.icon?.let { icon ->
                Image(
                  painter = painterResource(icon),
                  contentDescription = null,
                  modifier = Modifier.size(20.dp),
                )
              }
            },
          )
        }
      }
    }

    if (subCategories.size > 1) {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        subCategories.forEach { subCategory ->
          FilterChip(
            selected = subCategory == activeSubCategory,
            onClick = { selectedSubCategory = subCategory },
            label = { Text(subCategory.title) },
          )
        }
      }
    }

    when {
      isLoading -> {
        Column(
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          CircularProgressIndicator()
          Spacer(Modifier.height(12.dp))
          Text("正在加载模板目录")
        }
      }
      loadError != null -> {
        Column(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(loadError ?: "模板目录加载失败", color = MaterialTheme.colorScheme.error)
          Spacer(Modifier.height(12.dp))
          Button(onClick = templateViewModel::loadTemplates) { Text("重试") }
        }
      }
      templates.isEmpty() -> {
        Column(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text("当前分类暂无可用项目模板", style = MaterialTheme.typography.bodyLarge)
        }
      }
      else -> {
        LazyVerticalGrid(
          columns = GridCells.Fixed(gridLayout.columns),
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(12.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          items(templates, key = { template -> template.templateId }) { template ->
            TemplateCard(template = template) {
              mainViewModel.template.value = template
              mainViewModel.setScreen(MainViewModel.SCREEN_TEMPLATE_DETAILS)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TemplateCard(
  template: Template<*>,
  onClick: () -> Unit,
) {
  Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
      if (template.thumb > 0) {
        Image(
          painter = painterResource(template.thumb),
          contentDescription = null,
          modifier = Modifier.fillMaxWidth().height(112.dp),
          contentScale = ContentScale.Fit,
        )
        Spacer(Modifier.height(8.dp))
      }
      Text(
        text = stringResource(template.templateName),
        style = MaterialTheme.typography.titleMedium,
        maxLines = 2,
      )
      template.description?.let { description ->
        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(description),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 3,
        )
      }
    }
  }
}

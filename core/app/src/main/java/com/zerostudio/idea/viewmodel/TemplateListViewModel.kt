/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 *
 * @author android_zero
 */
package com.zerostudio.idea.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.templates.ITemplateProvider
import com.zerostudio.idea.templates.Template
import com.zerostudio.idea.templates.TemplateCategory
import com.zerostudio.idea.templates.impl.TemplateProviderImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Defines the grid layout styles for the template list.
 *
 * @param columns The number of columns in the grid.
 */
enum class GridLayoutType(val columns: Int) {
  FOUR_GRID(2),
  SIX_GRID(3),
}

/** Loads the registered template catalog lazily when the template screen is first entered. */
class TemplateListViewModel : ViewModel() {

  private val _categories = MutableStateFlow<List<TemplateCategory>>(emptyList())
  val categories = _categories.asStateFlow()

  private val _templatesByCategory =
    MutableStateFlow<Map<TemplateCategory, List<Template<*>>>>(emptyMap())
  val templatesByCategory = _templatesByCategory.asStateFlow()

  private val _subCategoriesByCategory =
    MutableStateFlow<Map<TemplateCategory, List<TemplateCategory.SubCategory>>>(emptyMap())
  val subCategoriesByCategory = _subCategoriesByCategory.asStateFlow()

  private val _templatesBySubCategory =
    MutableStateFlow<Map<TemplateCategory.SubCategory, List<Template<*>>>>(emptyMap())
  val templatesBySubCategory = _templatesBySubCategory.asStateFlow()

  private val _gridLayoutType = MutableStateFlow(GridLayoutType.FOUR_GRID)
  val gridLayoutType = _gridLayoutType.asStateFlow()

  private val _isLoading = MutableStateFlow(true)
  val isLoading = _isLoading.asStateFlow()

  private val _error = MutableStateFlow<String?>(null)
  val error = _error.asStateFlow()

  init {
    loadTemplates()
  }

  fun setGridLayoutType(gridType: GridLayoutType) {
    _gridLayoutType.value = gridType
  }

  fun loadTemplates() {
    if (!_isLoading.value && _categories.value.isNotEmpty()) return
    viewModelScope.launch {
      _isLoading.value = true
      _error.value = null
      try {
        val loaded = withContext(Dispatchers.IO) {
          val provider = ITemplateProvider.getInstance(reload = true)
          val categories = provider.getRegisteredCategories()
          val templates = categories.associateWith(provider::getTemplatesFor)
          val subCategories = categories.associateWith { category -> TemplateCategory.getSubCategories(category) }
          val templatesBySubCategory = (provider as? TemplateProviderImpl)
            ?.let { implementation ->
              subCategories.values.flatten().associateWith { subCategory ->
                implementation.getTemplatesForSubCategory(subCategory)
              }
            }
            .orEmpty()
          Triple(categories, templates, subCategories to templatesBySubCategory)
        }
        _categories.value = loaded.first
        _templatesByCategory.value = loaded.second
        _subCategoriesByCategory.value = loaded.third.first
        _templatesBySubCategory.value = loaded.third.second
      } catch (failure: Exception) {
        _error.value = failure.message ?: "Unable to load project templates"
      } finally {
        _isLoading.value = false
      }
    }
  }
}

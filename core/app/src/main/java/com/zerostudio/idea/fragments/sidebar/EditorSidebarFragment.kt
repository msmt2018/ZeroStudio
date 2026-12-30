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
 */

package com.zerostudio.idea.fragments.sidebar

import android.os.Bundle
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import androidx.core.graphics.Insets
import androidx.core.view.marginBottom
import androidx.core.view.marginTop
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMarginsRelative
import androidx.core.view.updatePadding
import com.zerostudio.idea.databinding.FragmentEditorSidebarBinding
import com.zerostudio.idea.fragments.FragmentWithBinding
import com.zerostudio.idea.utils.EditorSidebarActions

/**
 * Fragment for showing the default items in the editor activity's sidebar.
 *
 * @author Akash Yadav
 */
class EditorSidebarFragment :
    FragmentWithBinding<FragmentEditorSidebarBinding>(FragmentEditorSidebarBinding::inflate) {

  private data class InsetsBaseline(
    val titleMarginTop: Int,
    val fragmentContainerMarginBottom: Int,
    val navigationPaddingTop: Int,
    val navigationPaddingBottom: Int,
    val navigationPaddingLeft: Int,
  )

  private var insetsBaseline: InsetsBaseline? = null

  internal fun onApplyWindowInsets(insets: Insets) {
    _binding?.apply {
      val baseline = insetsBaseline ?: InsetsBaseline(
        titleMarginTop = title.marginTop,
        fragmentContainerMarginBottom = fragmentContainer.marginBottom,
        navigationPaddingTop = navigation.paddingTop,
        navigationPaddingBottom = navigation.paddingBottom,
        navigationPaddingLeft = navigation.paddingLeft,
      ).also { insetsBaseline = it }

      title.updateLayoutParams<MarginLayoutParams> {
        updateMarginsRelative(top = baseline.titleMarginTop + insets.top)
      }
      fragmentContainer.updateLayoutParams<MarginLayoutParams> {
        updateMarginsRelative(bottom = baseline.fragmentContainerMarginBottom + insets.bottom)
      }
      navigation.updatePadding(
        top = baseline.navigationPaddingTop + insets.top,
        bottom = baseline.navigationPaddingBottom + insets.bottom,
        left = baseline.navigationPaddingLeft + insets.left,
      )
    }
  }

  override fun onDestroyView() {
    insetsBaseline = null
    super.onDestroyView()
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    EditorSidebarActions.setup(this)
  }

  /** Get the (nullable) binding object for this fragment. */
  internal fun getBinding() = _binding
}

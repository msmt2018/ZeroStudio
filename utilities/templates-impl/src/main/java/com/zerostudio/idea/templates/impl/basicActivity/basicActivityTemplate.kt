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

package com.zerostudio.idea.templates.impl.basicActivity

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.base.util.AndroidModuleResManager.ResourceType.LAYOUT
import com.zerostudio.idea.templates.base.util.SourceWriter
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.emptyThemesAndColors
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl

/**
 * @author Akash Yadav
 * @author android_zero
 */
fun basicActivityProject(): ProjectTemplate {
  return baseProjectImpl {
    templateName = R.string.template_basic
    thumb = R.drawable.template_basic_activity
    description = string.title_template_description_basicactivity
    defaultAppModule {
      recipe = createRecipe {
        sources { writeBasicActivitySrc(this) }

        res {
          writeBasicActivityLayout()
          emptyThemesAndColors()
        }
      }
    }
  }
}

private fun AndroidModuleTemplateBuilder.writeBasicActivitySrc(writer: SourceWriter) {
  writeMainActivity(writer = writer, ktSrc = ::basicActivitySrcKt, javaSrc = ::basicActivitySrcJava)
}

internal fun AndroidModuleTemplateBuilder.writeBasicActivityLayout() {
  res.apply { writeXmlResource("activity_main", LAYOUT, source = ::basicActivityLayout) }
}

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

package com.zerostudio.idea.templates.impl

import androidx.annotation.StringRes
import com.zerostudio.idea.templates.BooleanParameter
import com.zerostudio.idea.templates.CmakeVersion
import com.zerostudio.idea.templates.EnumParameter
import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.NdkVersion
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.ProjectVersionData
import com.zerostudio.idea.templates.Sdk
import com.zerostudio.idea.templates.StringParameter
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.ProjectTemplateBuilder
import com.zerostudio.idea.templates.base.baseProject
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.minSdkParameter
import com.zerostudio.idea.templates.packageNameParameter
import com.zerostudio.idea.templates.projectCmakeVersionParameter
import com.zerostudio.idea.templates.projectLanguageParameter
import com.zerostudio.idea.templates.projectNameParameter
import com.zerostudio.idea.templates.projectNdkVersionParameter
import com.zerostudio.idea.templates.useCmakeParameter
import com.zerostudio.idea.templates.useKtsParameter
import com.zerostudio.idea.templates.useNdkParameter
import com.zerostudio.idea.templates.useTomlParameter

/** Indents the given string for the given [indentation level][level]. */
fun String.indentToLevel(level: Int): String {
  val lines = split(Regex("[\r\n]"))
  return StringBuilder()
      .apply {
        for (line in lines) {
          append(line)
          append(" ".repeat(level * 4))
        }
      }
      .toString()
}

@Suppress("UnusedReceiverParameter")
internal fun AndroidModuleTemplateBuilder.templateAsset(name: String, path: String): String {
  return "templates/${name}/${path}"
}

internal inline fun baseProjectImpl(
    projectName: StringParameter = projectNameParameter(),
    packageName: StringParameter = packageNameParameter(),
    useKts: BooleanParameter = useKtsParameter(),
    useToml: BooleanParameter = useTomlParameter(),
    useNdk: BooleanParameter = useNdkParameter(),
    useCmake: BooleanParameter = useCmakeParameter(),
    minSdk: EnumParameter<Sdk> = minSdkParameter(),
    language: EnumParameter<Language> = projectLanguageParameter(),
    ndkVersion: EnumParameter<NdkVersion> = projectNdkVersionParameter(),
    cmakeVersion: EnumParameter<CmakeVersion> = projectCmakeVersionParameter(),
    projectVersionData: ProjectVersionData = ProjectVersionData(),
    @StringRes description: Int? = null,
    crossinline block: ProjectTemplateBuilder.() -> Unit,
): ProjectTemplate =
    baseProject(
        projectName = projectName,
        packageName = packageName,
        useKts = useKts,
        useToml = useToml,
        useNdk = useNdk,
        useCmake = useCmake,
        minSdk = minSdk,
        language = language,
        ndkVersion = ndkVersion,
        cmakeVersion = cmakeVersion,
        projectVersionData = projectVersionData,
        description = description,
    ) {
      block()

      // make sure we return a proper result
      if (!isRecipeSet) {
        recipe = createRecipe {}
      }
    }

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

package com.zerostudio.idea.templates.base

import android.content.Context
import android.util.Log
import android.view.View
import androidx.annotation.StringRes
import com.zerostudio.idea.templates.*
import com.zerostudio.idea.templates.BooleanParameter
import com.zerostudio.idea.templates.CheckBoxWidget
import com.zerostudio.idea.templates.EnumParameter
import com.zerostudio.idea.templates.FileTemplate
import com.zerostudio.idea.templates.FileTemplateRecipeResult
import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.ModuleTemplate
import com.zerostudio.idea.templates.ModuleTemplateData
import com.zerostudio.idea.templates.ModuleType
import com.zerostudio.idea.templates.ModuleType.AndroidApp
import com.zerostudio.idea.templates.ModuleType.AndroidLibrary
import com.zerostudio.idea.templates.ParameterConstraint.DIRECTORY
import com.zerostudio.idea.templates.ParameterConstraint.EXISTS
import com.zerostudio.idea.templates.ParameterConstraint.MODULE_NAME
import com.zerostudio.idea.templates.ParameterConstraint.NONEMPTY
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.ProjectTemplateData
import com.zerostudio.idea.templates.ProjectVersionData
import com.zerostudio.idea.templates.R
import com.zerostudio.idea.templates.Sdk
import com.zerostudio.idea.templates.SpinnerWidget
import com.zerostudio.idea.templates.StringParameter
import com.zerostudio.idea.templates.TextFieldWidget
import com.zerostudio.idea.templates.base.util.getNewProjectName
import com.zerostudio.idea.templates.base.util.moduleNameToDir
import com.zerostudio.idea.templates.enumParameter
import com.zerostudio.idea.templates.minSdkParameter
import com.zerostudio.idea.templates.packageNameParameter
import com.zerostudio.idea.templates.projectCmakeVersionParameter
import com.zerostudio.idea.templates.projectLanguageParameter
import com.zerostudio.idea.templates.projectNameParameter
import com.zerostudio.idea.templates.projectNdkVersionParameter
import com.zerostudio.idea.templates.stringParameter
import com.zerostudio.idea.templates.useKtsParameter
import com.zerostudio.idea.templates.useNdkParameter
import com.zerostudio.idea.utils.AndroidUtils
import com.zerostudio.idea.utils.Environment
import java.io.File

typealias AndroidModuleTemplateConfigurator = AndroidModuleTemplateBuilder.() -> Unit

internal const val PREFS_NAME = "project_template_prefs"
internal const val ANDROIDIDE_KEY_LAST_SAVE_LOCATION = "last_save_location"

/** Get the last saved location from androidide.properties */
@PublishedApi
internal fun getLastSaveLocation(context: Context?): String {
  val androidideFile = Environment.ANDROIDIDE
  if (androidideFile?.isFile == true) {
    try {
      val props = java.util.Properties()
      androidideFile.inputStream().use { props.load(it) }
      val savedLocation = props.getProperty(ANDROIDIDE_KEY_LAST_SAVE_LOCATION)
      if (savedLocation != null && File(savedLocation).isDirectory) {
        return savedLocation
      }
    } catch (failure: Exception) {
      Log.w("TemplatePreferences", "Unable to read the last project location", failure)
    }
  }
  return Environment.PROJECTS_DIR.absolutePath
}

/**
 * Persist the last project location only when a project-creation recipe is prepared.
 * Template catalog construction must not perform filesystem writes.
 */
@PublishedApi
internal fun saveLastSaveLocation(context: Context?, location: String) {
  val androidideFile = Environment.ANDROIDIDE ?: return
  val parent = androidideFile.parentFile ?: return
  val temporaryFile = File(parent, androidideFile.name + ".tmp")
  try {
    if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
      throw java.io.IOException(
        "Unable to create template configuration directory: ${parent.absolutePath}"
      )
    }

    val props = java.util.Properties()
    if (androidideFile.isFile) {
      androidideFile.inputStream().use { props.load(it) }
    }
    props.setProperty(ANDROIDIDE_KEY_LAST_SAVE_LOCATION, location)

    temporaryFile.outputStream().buffered().use { output ->
      props.store(output, "ZeroStudio Project Configuration")
      output.flush()
    }

    if (!temporaryFile.renameTo(androidideFile)) {
      androidideFile.outputStream().buffered().use { output ->
        temporaryFile.inputStream().buffered().use { input -> input.copyTo(output) }
        output.flush()
      }
      if (!temporaryFile.delete()) {
        Log.w(
          "TemplatePreferences",
          "Unable to remove temporary configuration file: ${temporaryFile.absolutePath}"
        )
      }
    }
  } catch (failure: Exception) {
    temporaryFile.delete()
    Log.w("TemplatePreferences", "Unable to persist the last project location", failure)
  }
}

/** File browser callback interface that should be implemented by the UI layer */
interface FileBrowserCallback {
  fun openFileBrowser(currentPath: String, parameter: StringParameter)
}

@PublishedApi internal var _fileBrowserCallback: FileBrowserCallback? = null

@PublishedApi internal var _currentBrowseParameter: StringParameter? = null

/** Set the file browser callback. This should be called from the UI layer. */
fun setFileBrowserCallback(callback: FileBrowserCallback?) {
  _fileBrowserCallback = callback
}

/** Create a click listener for the browse button */
@PublishedApi
internal fun createBrowseClickListener(): View.OnClickListener {
  return View.OnClickListener {
    _currentBrowseParameter?.let { param ->
      _fileBrowserCallback?.openFileBrowser(param.value, param)
    }
  }
}

/** Update the browse click listener with the parameter reference */
@PublishedApi
internal fun updateBrowseClickListener(parameter: StringParameter) {
  _currentBrowseParameter = parameter
}

/**
 * Setup base files for project templates.
 *
 * @param description Optional description for the template.
 * @param block Function to configure the template.
 * @author android_zero
 */
inline fun baseProject(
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
    context: Context? = null,
    crossinline block: ProjectTemplateBuilder.() -> Unit,
): ProjectTemplate {
  return ProjectTemplateBuilder()
      .apply {
        // Assign the passed description to the builder
        this.description = description

        // When project name is changed, change the package name accordingly
        projectName.observe { name ->
          val newPackage = AndroidUtils.appNameToPackageName(name.value, packageName.value)
          packageName.setValue(newPackage)
        }


        // Create the click listener that will be used
        val browseClickListener = View.OnClickListener {
          _currentBrowseParameter?.let { param ->
            _fileBrowserCallback?.openFileBrowser(param.value, param)
          }
        }

        val saveLocation = stringParameter {
          name = R.string.wizard_save_location
          default = getLastSaveLocation(context)
          constraints = listOf(NONEMPTY, DIRECTORY, EXISTS)
          endIcon = { R.drawable.ic_folder }
          onEndIconClick = browseClickListener
        }

        // Store reference to saveLocation for the click listener
        saveLocation.doAfterCreateView { param ->
          updateBrowseClickListener(param as StringParameter)
        }

        projectName.doBeforeCreateView {
          it.setValue(getNewProjectName(saveLocation.value, projectName.value))
        }

        val useCmakeToggleVisible = useCmake.isVisible
        ndkVersion.isVisible = useNdk.default
        useCmake.isVisible = useNdk.default && useCmakeToggleVisible
        cmakeVersion.isVisible = useNdk.default && useCmake.default

        useNdk.observe { ndkParam ->
          val nativeEnabled = ndkParam.value
          ndkVersion.isVisible = nativeEnabled
          useCmake.isVisible = nativeEnabled && useCmakeToggleVisible
          cmakeVersion.isVisible = nativeEnabled && useCmake.value
        }
        useCmake.observe { cmakeParam ->
          cmakeVersion.isVisible = useNdk.value && cmakeParam.value
        }

        widgets(
            TextFieldWidget(projectName),
            TextFieldWidget(packageName),
            TextFieldWidget(saveLocation),
            SpinnerWidget(language),
            SpinnerWidget(minSdk),
            SwitchWidget(useKts),
            SwitchWidget(useToml),
            SwitchWidget(useNdk),
            SpinnerWidget(ndkVersion),
            SwitchWidget(useCmake),
            SpinnerWidget(cmakeVersion),
        )

        // Persist the selected path only when the project recipe is prepared.
        

        // Setup the required properties before executing the recipe
        preRecipe = {
          this@apply._executor = this

          // Save the selected location for future use
          saveLastSaveLocation(context, saveLocation.value)

          this@apply._data =
              ProjectTemplateData(
                  projectName.value,
                  File(saveLocation.value, projectName.value),
                  projectVersionData,
                  language = language.value,
                  useKts = useKts.value,
                  useToml = useToml.value,
                  useNdk = useNdk.value,
                  ndkVersion = ndkVersion.value.version,
                  useCmake = useCmake.value,
                  cmakeVersion = cmakeVersion.value.version,
              )

          if (data.projectDir.exists() && data.projectDir.listFiles()?.isNotEmpty() == true) {
            throw IllegalArgumentException("Project directory already exists")
          }

          setDefaultModuleData(
              ModuleTemplateData(
                  ":app",
                  appName = data.name,
                  packageName.value,
                  data.moduleNameToDir(":app"),
                  type = AndroidApp,
                  language = language.value,
                  minSdk = minSdk.value,
                  useKts = data.useKts,
                  useToml = data.useToml,
                  useNdk = data.useNdk,
                  ndkVersion = data.ndkVersion,
                  useCmake = data.useCmake,
                  cmakeVersion = data.cmakeVersion,
              )
          )
        }

        // After the recipe is executed, finalize the project creation
        postRecipe = {
          // settings.gradle[.kts]
          settingsGradle()

          // gradle.properties
          gradleProps()

          // gradlew
          // gradlew.bat
          // gradle/wrapper/gradle-wrapper.jar
          // gradle/wrapper/gradle-wrapper.properties
          gradleWrapper()

          // .gitignore
          gitignore()

          // generateToml和buildGradle因为执行顺序导致bug，所以已经迁移到ProjectTemplateBuilder.kt ->
          // buildInternal(): ProjectTemplate
          // Automatically generate TOML
          // generateToml()
          // build.gradle[.kts] - Call this LAST after modules have been processed
          // buildGradle()
        }

        block()
      }
      .build() as ProjectTemplate
}

/**
 * Create a new module project in this project.
 *
 * @param block The module configurator.
 */
inline fun baseAndroidModule(
    isLibrary: Boolean = false,
    context: Context? = null,
    projectBuilder: ProjectTemplateBuilder? = null,
    crossinline block: AndroidModuleTemplateConfigurator,
): ModuleTemplate {
  return AndroidModuleTemplateBuilder()
      .apply {
        this.context = context
        this.projectBuilder = projectBuilder

        projectBuilder?.moduleBuilders?.add(this)

        val appName = if (isLibrary) null else projectNameParameter()
        val language = projectLanguageParameter()
        val ndkVersion = projectNdkVersionParameter()
        val cmakeVersion = projectCmakeVersionParameter()
        val minSdk = minSdkParameter()
        val packageName = packageNameParameter()
        val useKts = useKtsParameter()
        val useNdk = useNdkParameter()

        val moduleName = stringParameter {
          name = R.string.wizard_module_name
          default = ":app"
          constraints = listOf(NONEMPTY, MODULE_NAME)
        }

        val type =
            enumParameter<ModuleType> {
              name = R.string.wizard_module_type
              default = AndroidLibrary
              startIcon = { R.drawable.ic_android }
              displayName = ModuleType::typeName
            }

        widgets(TextFieldWidget(moduleName))

        appName?.let { widgets(TextFieldWidget(it)) }

        widgets(
            TextFieldWidget(packageName),
            SpinnerWidget(minSdk),
            SpinnerWidget(type),
            SpinnerWidget(language),
            CheckBoxWidget(useKts),
            CheckBoxWidget(useNdk),
            SpinnerWidget(ndkVersion),
            SpinnerWidget(cmakeVersion),
        )

        preRecipe = commonPreRecipe {
          ModuleTemplateData(
              name = moduleName.value,
              appName = appName?.value,
              packageName = packageName.value,
              projectDir = requireProjectData().moduleNameToDir(moduleName.value),
              type = type.value,
              language = language.value,
              minSdk = minSdk.value,
              useKts = useKts.value,
              useNdk = useNdk.value,
              ndkVersion = ndkVersion.value.version,
              cmakeVersion = cmakeVersion.value.version,
          )
        }
        postRecipe = commonPostRecipe()

        block()
      }
      .build() as ModuleTemplate
}

/**
 * Creates a template for a file.
 *
 * @param dir The directory in which the file will be created.
 * @param configurator The configurator to configure the template.
 * @return The [FileTemplate].
 */
inline fun <R : FileTemplateRecipeResult> baseFile(
    dir: File,
    crossinline configurator: FileTemplateBuilder<R>.() -> Unit,
): FileTemplate<R> {
  return FileTemplateBuilder<R>(dir).apply(configurator).build() as FileTemplate<R>
}

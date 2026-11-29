package com.zerostudio.idea.templates.impl.lithoClassic

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.base.util.AndroidModuleResManager.ResourceType.LAYOUT
import com.zerostudio.idea.templates.base.util.SourceWriter
import com.zerostudio.idea.templates.base.util.AndroidManifestBuilder.ConfigurationType.APPLICATION_ATTR
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.emptyThemesAndColors
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl

fun lithoClassicProject(): ProjectTemplate = baseProjectImpl {
  templateName = string.template_litho_classic
  thumb = R.drawable.template_empty_activity
  description = string.title_template_description_litho_classic

  defaultAppModule {
    manifest {
      configure(APPLICATION_ATTR) { androidAttribute("name", ".MyApplication") }
    }
    recipe = createRecipe {
      addDependency("com.facebook.litho", "litho-core", "0.50.2")
      addDependency("com.facebook.litho", "litho-widget", "0.50.2")
      addDependency("com.facebook.soloader", "soloader", "0.10.5")

      sources { writeLithoClassicSources(this) }

      res {
        writeXmlResource("activity_main", LAYOUT) {
          "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\" />"
        }
        emptyThemesAndColors()
      }
    }
  }
}

private fun AndroidModuleTemplateBuilder.writeLithoClassicSources(writer: SourceWriter) {
  writeMainActivity(writer, ::mainActivityKt, ::mainActivityJava)
  writer.apply {
    if (data.language == Language.Kotlin) {
      writeKtSrc(data.packageName, "MyApplication", source = { appKt() })
    } else {
      writeJavaSrc(data.packageName, "MyApplication", source = { appJava() })
    }
  }
}

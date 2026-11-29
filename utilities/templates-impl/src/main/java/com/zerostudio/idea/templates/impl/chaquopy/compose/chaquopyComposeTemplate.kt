package com.zerostudio.idea.templates.impl.chaquopy.compose

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.projectLanguageParameter
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyTemplateSpec
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyUiKind
import com.zerostudio.idea.templates.impl.chaquopy.base.writeChaquopyTemplate

fun chaquopyComposeDemoProject(): ProjectTemplate =
    baseProjectImpl(
        language = projectLanguageParameter {
          default = Language.Kotlin
          filter = { it == Language.Kotlin }
        },
    ) {
  templateName = R.string.template_chaquopy_compose
  thumb = R.drawable.template_compose_empty_activity
  description = string.title_template_description_chaquopy_compose

  defaultAppModule {
    isComposeModule = true
    recipe = createRecipe {
      sources { writeMainActivity(this, ::mainActivityKt, ::mainActivityJava) }
      writeChaquopyTemplate(
          ChaquopyTemplateSpec(
              uiKind = ChaquopyUiKind.Compose,
              pythonModuleName = "main",
              pythonMessageArgument = "Compose Demo",
          )
      )
    }
  }
}

private fun com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder.mainActivityKt() =
    """package ${data.packageName}

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class MainActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    Python.start(AndroidPlatform(this))
    val message = Python.getInstance().getModule("main").callAttr("get_message", "Compose Demo").toString()

    setContent {
      MaterialTheme {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(text = message)
        }
      }
    }
  }
}
"""

private fun com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder.mainActivityJava() =
    """package ${data.packageName};

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.chaquo.python.Python;

public class MainActivity extends AppCompatActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    TextView textView = new TextView(this);
    textView.setText(Python.getInstance().getModule("main").callAttr("get_message", "Compose Java host").toString());
    setContentView(textView);
  }
}
"""

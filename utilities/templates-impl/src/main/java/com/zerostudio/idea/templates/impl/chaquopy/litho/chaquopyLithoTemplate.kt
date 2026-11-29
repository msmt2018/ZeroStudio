package com.zerostudio.idea.templates.impl.chaquopy.litho

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyTemplateSpec
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyUiKind
import com.zerostudio.idea.templates.impl.chaquopy.base.writeChaquopyTemplate

fun chaquopyLithoDemoProject(): ProjectTemplate = baseProjectImpl {
  templateName = R.string.template_chaquopy_litho
  thumb = R.drawable.template_basic_activity
  description = string.title_template_description_chaquopy_litho

  defaultAppModule {
    recipe = createRecipe {
      sources { writeMainActivity(this, ::mainActivityKt, ::mainActivityJava) }
      writeChaquopyTemplate(
          ChaquopyTemplateSpec(
              uiKind = ChaquopyUiKind.Litho,
              pythonModuleName = "main",
              pythonMessageArgument = "Litho Demo",
          )
      )
    }
  }
}

private fun com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder.mainActivityKt() =
    """package ${data.packageName}

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python

class MainActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    Python.start(AndroidPlatform(this))\n    val message = Python.getInstance().getModule("main").callAttr("get_message", "Litho Demo").toString()
    setContentView(TextView(this).apply { text = message })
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
    textView.setText(Python.getInstance().getModule("main").callAttr("get_message", "Litho Demo").toString());
    setContentView(textView);
  }
}
"""

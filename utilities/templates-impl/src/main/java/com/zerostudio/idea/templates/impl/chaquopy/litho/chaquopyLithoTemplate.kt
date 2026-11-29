package com.zerostudio.idea.templates.impl.chaquopy.litho

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.emptyThemesAndColors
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
    projectBuilder?.enableChaquopySupport()
    recipe = createRecipe {
      res { emptyThemesAndColors() }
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
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.facebook.litho.ComponentContext
import com.facebook.litho.LithoView
import com.facebook.litho.widget.Text
import com.facebook.soloader.SoLoader

class MainActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    SoLoader.init(this, false)
    if (!Python.isStarted()) Python.start(AndroidPlatform(this))
    val message = Python.getInstance().getModule("main").callAttr("get_message", "Litho Demo").toString()
    val component = Text.create(ComponentContext(this)).text(message).textSizeDip(24f).build()
    setContentView(LithoView.create(this, component))
  }
}
"""

private fun com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder.mainActivityJava() =
    """package ${data.packageName};

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import com.facebook.litho.ComponentContext;
import com.facebook.litho.LithoView;
import com.facebook.litho.widget.Text;
import com.facebook.soloader.SoLoader;

public class MainActivity extends AppCompatActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    SoLoader.init(this, false);
    if (!Python.isStarted()) Python.start(new AndroidPlatform(this));
    String message = Python.getInstance().getModule("main").callAttr("get_message", "Litho Demo").toString();
    ComponentContext componentContext = new ComponentContext(this);
    LithoView lithoView = LithoView.create(this, Text.create(componentContext).text(message).textSizeDip(24f).build());
    setContentView(lithoView);
  }
}
"""

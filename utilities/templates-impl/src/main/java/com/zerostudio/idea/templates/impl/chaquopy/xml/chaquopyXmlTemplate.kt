package com.zerostudio.idea.templates.impl.chaquopy.xml

import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.base.util.AndroidModuleResManager.ResourceType.LAYOUT
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.emptyThemesAndColors
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyTemplateSpec
import com.zerostudio.idea.templates.impl.chaquopy.base.ChaquopyUiKind
import com.zerostudio.idea.templates.impl.chaquopy.base.writeChaquopyTemplate

fun chaquopyXmlDemoProject(): ProjectTemplate = baseProjectImpl {
  templateName = R.string.template_chaquopy_xml
  thumb = R.drawable.template_empty_activity
  description = string.title_template_description_chaquopy_xml

  defaultAppModule {
    projectBuilder?.enableChaquopySupport()
    recipe = createRecipe {
      sources { writeMainActivity(this, ::mainActivityKt, ::mainActivityJava) }
      res {
        writeXmlResource("activity_main", LAYOUT, source = ::activityMainXml)
        emptyThemesAndColors()
      }
      writeChaquopyTemplate(
          ChaquopyTemplateSpec(
              uiKind = ChaquopyUiKind.Xml,
              pythonModuleName = "main",
              pythonMessageArgument = "XML Demo",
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
import com.chaquo.python.android.AndroidPlatform

class MainActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.activity_main)

    if (!Python.isStarted()) Python.start(AndroidPlatform(this))
    val message = Python.getInstance().getModule("main").callAttr("get_message", "XML Demo").toString()
    findViewById<TextView>(R.id.message).text = message
  }
}
"""

private fun com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder.mainActivityJava() =
    """package ${data.packageName};

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

public class MainActivity extends AppCompatActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.activity_main);

    if (!Python.isStarted()) Python.start(new AndroidPlatform(this));
    String message = Python.getInstance().getModule("main").callAttr("get_message", "XML Demo").toString();
    ((TextView) findViewById(R.id.message)).setText(message);
  }
}
"""

private fun activityMainXml() =
    """<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

  <TextView
      android:id="@+id/message"
      android:layout_width="wrap_content"
      android:layout_height="wrap_content"
      android:layout_gravity="center"
      android:text="Loading Python..." />
</FrameLayout>
"""

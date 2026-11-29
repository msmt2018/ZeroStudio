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

package com.zerostudio.idea.templates.impl.nativeTemplate.imguiActivityProject

import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.NdkVersion
import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.defaultAppModuleWithNdk
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.baseProjectImpl
import com.zerostudio.idea.templates.projectNdkVersionParameter
import com.zerostudio.idea.templates.useCmakeParameter
import com.zerostudio.idea.templates.useNdkParameter
import java.io.File

/**
 * ImGui Native Build Project Template.
 *
 * @author android_zero
 */
fun imguiActivityProject(): ProjectTemplate =
    baseProjectImpl(
        useNdk = useNdkParameter { default = true }.apply { isVisible = false },
        // This archive contains Android.mk/Application.mk, not CMakeLists.txt.
        useCmake = useCmakeParameter { default = false }.apply { isVisible = false },
        ndkVersion = projectNdkVersionParameter { default = NdkVersion.R29C },
    ) {
      templateName = R.string.title_template_native_build_imgui
      thumb = R.drawable.template_ndk_native_imgui

      var nativeLibraryName = "ImGuiExample"
      defaultAppModuleWithNdk(addAndroidX = false) {
        postRecipe = commonPostRecipe {
          copyDefaultRes()
          // 使用ImGui 专用的 AndroidManifest.xml
          save(imguiManifestXml(data.packageName, "MainActivity", nativeLibraryName), manifestFile())
        }

        recipe = createRecipe {
          val mainDir = File(data.projectDir, "src/main")
          mainDir.mkdirs()

          // 解压jni源码压缩包
          extractAssetWithDialog(
              path = "templates/imgui/jni/imgui-NdkSource-Jni.tar.xz",
              destDir = mainDir,
              stripPaths = 0,
              dialogTitle = "Extracting NDK Sources",
              dialogMessage = "Please wait while the ImGui NDK sources are being extracted...",
          )
          nativeLibraryName = normalizeNdkBuildDirectory(mainDir)

          val activityClass = "MainActivity"
          sources {
            if (data.language == Language.Kotlin) {
              writeKtSrc(
                  data.packageName,
                  activityClass,
                  source = imguiActivitySrcKt(data.packageName, activityClass),
              )
            } else {
              writeJavaSrc(
                  data.packageName,
                  activityClass,
                  source = imguiActivitySrcJava(data.packageName, activityClass),
              )
            }
          }

          res { putStringRes("app_name", data.appName ?: "ImGui App") }
        }
      }
    }

internal fun imguiActivitySrcKt(packageName: String, activityClass: String): String =
    """
package ${packageName}

import android.app.NativeActivity
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import java.util.concurrent.LinkedBlockingQueue

class ${activityClass} : NativeActivity() {
    private val unicodeCharacterQueue = LinkedBlockingQueue<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    fun showSoftInput() {
        val systemService = getSystemService(INPUT_METHOD_SERVICE)
        if (systemService != null) {
            val inputMethodManager = systemService as InputMethodManager
            inputMethodManager.showSoftInput(window.decorView, 0)
            return
        }
        throw NullPointerException("null cannot be cast to non-null type android.view.inputmethod.InputMethodManager")
    }

    fun hideSoftInput() {
        val systemService = getSystemService(INPUT_METHOD_SERVICE)
        if (systemService != null) {
            val inputMethodManager = systemService as InputMethodManager
            inputMethodManager.hideSoftInputFromWindow(window.decorView.windowToken, 0)
            return
        }
        throw NullPointerException("null cannot be cast to non-null type android.view.inputmethod.InputMethodManager")
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            unicodeCharacterQueue.offer(event.getUnicodeChar(event.metaState))
        }
        return super.dispatchKeyEvent(event)
    }

    fun pollUnicodeChar(): Int {
        return unicodeCharacterQueue.poll() ?: 0
    }
}
"""
        .trimIndent()

internal fun imguiActivitySrcJava(packageName: String, activityClass: String): String =
    """
package ${packageName};

import android.app.NativeActivity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import java.util.concurrent.LinkedBlockingQueue;

public final class ${activityClass} extends NativeActivity {
    private LinkedBlockingQueue<Integer> unicodeCharacterQueue = new LinkedBlockingQueue<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    public final void showSoftInput() {
        Object systemService = getSystemService("input_method");
        if (systemService != null) {
            InputMethodManager inputMethodManager = (InputMethodManager) systemService;
            inputMethodManager.showSoftInput(getWindow().getDecorView(), 0);
            return;
        }
        throw new NullPointerException("null cannot be cast to non-null type android.view.inputmethod.InputMethodManager");
    }

    public final void hideSoftInput() {
        Object systemService = getSystemService("input_method");
        if (systemService != null) {
            InputMethodManager inputMethodManager = (InputMethodManager) systemService;
            inputMethodManager.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
            return;
        }
        throw new NullPointerException("null cannot be cast to non-null type android.view.inputmethod.InputMethodManager");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == 0) {
            this.unicodeCharacterQueue.offer(Integer.valueOf(event.getUnicodeChar(event.getMetaState())));
        }
        return super.dispatchKeyEvent(event);
    }

    public final int pollUnicodeChar() {
        Integer poll = this.unicodeCharacterQueue.poll();
        if (poll == null) {
            return 0;
        }
        return poll.intValue();
    }
}
"""
        .trimIndent()

internal fun AndroidModuleTemplateBuilder.imguiManifestXml(
    packageName: String,
    activityClass: String,
    nativeLibraryName: String,
) =
    """
<?xml version='1.0' encoding='utf-8'?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

     <application
          android:allowBackup="true"
          android:icon="@mipmap/ic_launcher"
          android:label="@string/app_name"
          android:largeHeap="true"
          android:hasCode="true"
          android:resizeableActivity="true">

          <activity
               android:name="${packageName}.${activityClass}"
               android:exported="true"
               android:theme="@android:style/Theme.NoTitleBar.Fullscreen">
               <meta-data
                    android:name="android.app.lib_name"
                    android:value="$nativeLibraryName" />
               <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                    <category android:name="android.intent.category.LAUNCHER" />
               </intent-filter>
          </activity>
          <meta-data
               android:name="android.max_aspect"
               android:value="4.0" />
     </application>
</manifest>
"""
        .trimIndent()


/**
 * The NDK archive has existed with different top-level directory prefixes.
 * Normalize it to the exact path consumed by NdkModuleTemplateBuilder:
 * app/src/main/jni/Android.mk.
 */
private fun normalizeNdkBuildDirectory(mainDir: File): String {
  val androidMk =
      mainDir.walkTopDown().firstOrNull { it.isFile && it.name.equals("Android.mk", ignoreCase = true) }
          ?: error("ImGui NDK archive is missing Android.mk")

  val targetJniDir = File(mainDir, "jni")
  val sourceJniDir = androidMk.parentFile
  checkNotNull(sourceJniDir) { "Android.mk has no parent directory" }

  if (sourceJniDir.canonicalFile != targetJniDir.canonicalFile) {
    targetJniDir.mkdirs()
    if (sourceJniDir.canonicalFile == mainDir.canonicalFile) {
      mainDir.listFiles().orEmpty().filter { it != targetJniDir }.forEach { source ->
        val destination = File(targetJniDir, source.name)
        if (source.isDirectory) source.copyRecursively(destination, overwrite = true)
        else source.copyTo(destination, overwrite = true)
        source.deleteRecursively()
      }
    } else {
      sourceJniDir.copyRecursively(targetJniDir, overwrite = true)
      sourceJniDir.deleteRecursively()
      var parent = sourceJniDir.parentFile
      while (parent != null && parent != mainDir && parent.listFiles().isNullOrEmpty()) {
        val next = parent.parentFile
        parent.delete()
        parent = next
      }
    }
  }

  val normalizedAndroidMk = File(targetJniDir, "Android.mk")
  check(normalizedAndroidMk.isFile) {
    "ImGui NDK archive did not produce app/src/main/jni/Android.mk"
  }
  val moduleName =
      Regex("(?m)^\\s*LOCAL_MODULE\\s*:?=\\s*([A-Za-z0-9_]+)")
          .find(normalizedAndroidMk.readText())
          ?.groupValues
          ?.get(1)
          ?: error("ImGui Android.mk does not declare LOCAL_MODULE")
  return moduleName
}

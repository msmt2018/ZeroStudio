package com.zerostudio.idea.templates.impl.template.library.baselineProfile

import com.zerostudio.idea.templates.ProjectTemplate
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.modules.android.defaultAppModule
import com.zerostudio.idea.templates.base.util.AndroidManifestBuilder.ConfigurationType.APPLICATION_ATTR
import com.zerostudio.idea.templates.impl.R
import com.zerostudio.idea.templates.impl.base.createRecipe
import com.zerostudio.idea.templates.impl.base.emptyThemesAndColors
import com.zerostudio.idea.templates.impl.base.writeMainActivity
import com.zerostudio.idea.templates.impl.baseProjectImpl

/**
 * Baseline Profile library project template.
 *
 * 生成包含 `:app` 主模块与 `:baselineprofile` 基线性能模块的 Android 项目。
 * 基线模块使用 `com.android.test` + `androidx.baselineprofile` 插件，
 * 自动生成 `BaselineProfileGenerator` 与 `StartupBenchmarks` 源文件，
 * 并写入 `libs.versions.toml` 中的相关依赖与插件。
 */
fun baselineProfileLibraryProject(): ProjectTemplate =
    baseProjectImpl {
      templateName = R.string.template_baseline_profile
      thumb = R.drawable.ic_bolt_boost
      description = R.string.title_template_description_baseline_profile

      // 默认 :app 模块
      defaultAppModule {
        recipe = createRecipe {
          sources { writeMainActivity(this, ::mainActivityKt, ::mainActivityJava) }
          res { emptyThemesAndColors() }
        }
        addDependency("androidx.profileinstaller", "profileinstaller", "1.4.1")
        postRecipe = commonPostRecipe {
          copyDefaultRes()
          manifest {
            configure(APPLICATION_ATTR) {
              androidAttribute("dataExtractionRules", "@xml/data_extraction_rules")
              androidAttribute("fullBackupContent", "@xml/backup_rules")
            }
          }

          val appGradle = buildGradleFile()
          val source = appGradle.readText()
          val profilePlugin =
              if (data.useToml) {
                if (data.useKts) "alias(libs.plugins.baselineprofile)"
                else "alias libs.plugins.baselineprofile"
              } else {
                if (data.useKts) "id(\"androidx.baselineprofile\")"
                else "id 'androidx.baselineprofile'"
              }
          val withPlugin = source.replaceFirst("plugins {", "plugins {\n    $profilePlugin")
          val profileDependency =
              if (data.useKts) "baselineProfile(project(\":baselineprofile\"))"
              else "baselineProfile project(\":baselineprofile\")"
          val dependenciesBlock = Regex("(?m)^dependencies\\s*\\{")
          check(dependenciesBlock.containsMatchIn(withPlugin)) {
            "Generated app Gradle file has no dependencies block"
          }
          val dependenciesMatch = checkNotNull(dependenciesBlock.find(withPlugin)) {
            "Generated app Gradle file has no dependencies block"
          }
          val updated =
              withPlugin.replaceRange(
                  dependenciesMatch.range,
                  dependenciesMatch.value + "\n    " + profileDependency,
              )
          save(updated, appGradle)
        }
      }

      // 新增 :baselineprofile 模块（包含完整的依赖、清单与 DSL 生成）
      addBaselineProfileModule()
    }


private fun AndroidModuleTemplateBuilder.mainActivityKt() =
    """package ${data.packageName}

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(TextView(this).apply {
      text = "Baseline Profile sample app"
      textSize = 20f
    })
  }
}
"""

private fun AndroidModuleTemplateBuilder.mainActivityJava() =
    """package ${data.packageName};

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    TextView content = new TextView(this);
    content.setText("Baseline Profile sample app");
    content.setTextSize(20f);
    setContentView(content);
  }
}
"""

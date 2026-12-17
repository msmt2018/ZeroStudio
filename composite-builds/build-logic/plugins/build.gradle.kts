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

import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { `kotlin-dsl` }

repositories {
  google()
  maven("https://maven-central.storage-download.googleapis.com/maven2/")
  gradlePluginPortal()
  maven("https://repo1.maven.org/maven2/")
  mavenCentral()
}

tasks.withType<KotlinCompile>().configureEach { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }

dependencies {
  implementation(projects.buildLogic.common)
  implementation(projects.buildLogic.propertiesParser)

  implementation("com.android.tools.build:gradle:${libs.versions.agp.asProvider().get()}")
  implementation(libs.maven.publish)

  // Match Gradle 9.6.0 kotlin-dsl embedded Kotlin to avoid mixing Kotlin DSL runtimes.
  implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.21")

  // JetBrains-maintained Grammar-Kit tasks (lexer/JFlex and parser/BNF generation).
  implementation("org.jetbrains.intellij.platform.grammarkit:org.jetbrains.intellij.platform.grammarkit.gradle.plugin:2.20.1")

  implementation(libs.common.jkotlin)
  implementation(libs.common.antlr4)
  implementation(libs.google.gson)
  implementation(libs.google.java.format)

  // Official JetBrains Grammar-Kit Gradle sub-plugin (replaces archived org.jetbrains.grammarkit).
  implementation("org.jetbrains.intellij.platform.grammarkit:org.jetbrains.intellij.platform.grammarkit.gradle.plugin:2.20.1")
}

gradlePlugin {
  plugins {
    create("com.zerostudio.idea.android-sdk") {
      id = "com.zerostudio.idea.android-sdk"
      implementationClass = "com.zerostudio.idea.plugins.AndroidSdkConventionPlugin"
    }
    create("com.zerostudio.idea.build") {
      id = "com.zerostudio.idea.build"
      implementationClass = "com.zerostudio.idea.plugins.AndroidIDEPlugin"
    }
    create("com.zerostudio.idea.core-app") {
      id = "com.zerostudio.idea.core-app"
      implementationClass = "com.zerostudio.idea.plugins.AndroidIDECoreAppPlugin"
    }
    create("com.zerostudio.idea.build.propsparser") {
      id = "com.zerostudio.idea.build.propsparser"
      implementationClass = "com.zerostudio.idea.plugins.PropertiesParserPlugin"
    }
    create("com.zerostudio.idea.build.lexergenerator") {
      id = "com.zerostudio.idea.build.lexergenerator"
      implementationClass = "com.zerostudio.idea.plugins.LexerGeneratorPlugin"
    }
    create("com.zerostudio.idea.editor-grammar-kit") {
      id = "com.zerostudio.idea.editor-grammar-kit"
      implementationClass = "com.zerostudio.idea.plugins.GrammarKitConventionPlugin"
    }
  }
}

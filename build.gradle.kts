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

@file:Suppress("UnstableApiUsage")

import com.zerostudio.idea.build.config.BuildConfig
import com.zerostudio.idea.build.config.FDroidConfig
import com.zerostudio.idea.build.config.publishingVersion
import com.zerostudio.idea.plugins.AndroidIDEPlugin
import com.zerostudio.idea.plugins.conf.configureAndroidModule
import com.zerostudio.idea.plugins.conf.configureJavaModule
import com.zerostudio.idea.plugins.conf.configureMavenPublish
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.gradle.api.artifacts.VersionCatalogsExtension


plugins {
  // 全局变量环境
  id("build-logic.root-project")

  // Whole-build dependency usage and Version Catalog maintenance.
  alias(libs.plugins.com.autonomousapps.dependency.analysis)
  alias(libs.plugins.nl.littlerobots.version.catalog.update)

  // Android/Google
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.android.test) apply false
  alias(libs.plugins.protobuf) apply false
  alias(libs.plugins.com.google.devtools.ksp) apply false
  // Hilt 插件必须在根项目与 KSP 同一作用域声明 (apply false),
  // 否则 Hilt 插件检测 KSP 时会因 classloader 不一致报错 (Dagger #3965)
  alias(libs.plugins.hilt) apply false
  alias(libs.plugins.google.services) apply false
  alias(libs.plugins.firebase.crashlytics) apply false

  // kotlin相关
  alias(libs.plugins.kotlin.android) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose) apply false
  alias(libs.plugins.org.jetbrains.kotlin.plugin.serialization) apply false

  // maven插件
  alias(libs.plugins.maven.publish) apply false
  alias(libs.plugins.gradle.publish) apply false

  // 其它插件
  alias(libs.plugins.androidx.room) apply false
  alias(libs.plugins.benchmark) apply false
  alias(libs.plugins.baselineprofile) apply false
}

// Resolve the version-catalog accessor in the root script scope before entering subprojects.
val kotlinCompilerVersion =
    rootProject.extensions.getByType<VersionCatalogsExtension>()
        .named("libs")
        .findVersion("kotlin")
        .get()
        .requiredVersion

buildscript {
  repositories {
    google()
    // Maven Central is rate-limiting GitHub-hosted runners (HTTP 429).
    // Use Google's Maven Central mirror before falling back to the canonical endpoint.
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    mavenCentral()
    gradlePluginPortal()
  }
  dependencies {
    classpath(libs.kotlin.gradle.plugin)
    // AboutLibraries 15.3.0 resolves Maven parent POMs with Plexus XML pull APIs.
    // Keep the parser visible to its plugin classloader when resolving library metadata.
    classpath("org.codehaus.plexus:plexus-utils:3.6.1")
    // Keep the Commons Compress runtime used by AGP CMake extraction paired with a compatible IO API.
    classpath("commons-io:commons-io:2.22.0")
    classpath("org.apache.commons:commons-compress:1.28.0")
    classpath(libs.nav.safe.args.gradle.plugin)
    classpath("io.realm:realm-gradle-plugin:${libs.versions.iorealm.get()}")
  }
}

// Root project has 'com.zerostudio.idea' as the group ID
project.group = BuildConfig.packageName

subprojects {
  if (project != rootProject) {
    var group = project.parent!!.group
    if (project.parent != rootProject) {
      group = "${group}.${project.parent!!.name}"
    }
    project.group = group
  }

  // Always load the F-Droid config
  FDroidConfig.load(project)

  afterEvaluate { apply { plugin(AndroidIDEPlugin::class.java) } }

  project.version = rootProject.version

  configurations.all {
    // Keep kotlin-metadata-jvm aligned with the active Kotlin compiler to avoid metadata parser skew.
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:$kotlinCompilerVersion")
  }

  plugins.withId("com.android.application") { configureAndroidModule(libs.androidx.libDesugaring) }
  plugins.withId("com.android.library") { configureAndroidModule(libs.androidx.libDesugaring) }
  plugins.withId("java-library") { configureJavaModule() }
  plugins.withId("com.vanniktech.maven.publish.base") { configureMavenPublish() }

  plugins.withId("com.gradle.plugin-publish") {
    configure<GradlePluginDevelopmentExtension> { version = project.publishingVersion }
  }

  tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
      jvmTarget.set(JvmTarget.fromTarget(BuildConfig.javaVersion.toString()))
      freeCompilerArgs.add("-Xstring-concat=inline")
    }
  }
}

tasks.register<Delete>("clean") { delete(rootProject.layout.buildDirectory) }


// Keep assertion details visible in CI logs; test reports may be unavailable if a runner stops early.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  testLogging {
    events("failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    showCauses = true
    showExceptions = true
    showStackTraces = true
  }
}

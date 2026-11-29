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

import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
  id("kotlin-kapt")
  id("com.google.devtools.ksp") version libs.versions.ksp
}

android { namespace = "${BuildConfig.packageName}.editor" }

kapt { arguments { arg("eventBusIndex", "${BuildConfig.packageName}.events.EditorEventsIndex") } }

val treeSitterCatalog =
    extensions.getByType<org.gradle.api.artifacts.VersionCatalogsExtension>().named("libs")

dependencies {
  api(libs.androidide.ts)
  api(treeSitterCatalog.findLibrary("androidide-ts-aidl").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-arm64").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-asciidoc").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-asm").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-bash").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-c").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-cmake").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-containerfile").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-cpp").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-csharp").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-csv").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-dart").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-diff").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-disassembly").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-dockerfile").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-gdb").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-git-rebase").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-gitattributes").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-gitcommit").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-gitignore").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-go").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-gomod").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-graphql").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-groovy").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-ini").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-java").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-javascript").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-jsdoc").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-json").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-kotlin").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-llvm").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-llvm-mir").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-logcat").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-lua").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-make").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-php").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-properties").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-proto").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-python").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-regex").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-requirements").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-rst").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-ruby").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-rust").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-scss").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-smali").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-sql").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-ssh").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-starlark").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-svelte").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-swift").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-toml").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-tsh").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-typescript").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-vue").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-xml").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-yaml").get())
  api(treeSitterCatalog.findLibrary("androidide-ts-zsh").get())
  api(libs.androidx.collection)
  api(libs.common.editor)

  api(projects.editor.api)

  implementation(libs.common.editor)

  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  implementation("com.squareup.okio:okio:3.9.0")

  implementation(libs.common.org.eclipse.lsp4j)
  implementation(libs.common.lsp4j.jsonrpc)

  implementation(libs.androidx.annotation)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.constraintlayout)
  implementation(libs.androidx.tracing)
  implementation(libs.androidx.tracing.ktx)

  implementation(libs.common.utilcode)
  implementation(libs.composite.jdt)

  implementation(libs.google.material)

  implementation(projects.annotation.annotations)
  implementation(projects.core.actions)
  implementation(projects.core.common)
  implementation(projects.core.lspApi)
  implementation(projects.core.resources)
  implementation(projects.editor.lexers)
  implementation(projects.event.eventbusAndroid)
  implementation(projects.event.eventbusEvents)
  implementation(projects.java.lsp)
  implementation(projects.utilities.shared)
  implementation(projects.xml.lsp)
  implementation(projects.lsp.kotlin)
  implementation(projects.lsp.toml)
  // implementation(projects.lsp.clangd)

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.google.truth)
  testImplementation(libs.tests.robolectric)
}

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

dependencies {
  api(libs.androidide.ts)
  api(libs.findLibrary("androidide-ts-aidl").get())
  api(libs.findLibrary("androidide-ts-arm64").get())
  api(libs.findLibrary("androidide-ts-asciidoc").get())
  api(libs.findLibrary("androidide-ts-asm").get())
  api(libs.findLibrary("androidide-ts-bash").get())
  api(libs.findLibrary("androidide-ts-c").get())
  api(libs.findLibrary("androidide-ts-cmake").get())
  api(libs.findLibrary("androidide-ts-containerfile").get())
  api(libs.findLibrary("androidide-ts-cpp").get())
  api(libs.findLibrary("androidide-ts-csharp").get())
  api(libs.findLibrary("androidide-ts-csv").get())
  api(libs.findLibrary("androidide-ts-dart").get())
  api(libs.findLibrary("androidide-ts-diff").get())
  api(libs.findLibrary("androidide-ts-disassembly").get())
  api(libs.findLibrary("androidide-ts-dockerfile").get())
  api(libs.findLibrary("androidide-ts-gdb").get())
  api(libs.findLibrary("androidide-ts-git-rebase").get())
  api(libs.findLibrary("androidide-ts-gitattributes").get())
  api(libs.findLibrary("androidide-ts-gitcommit").get())
  api(libs.findLibrary("androidide-ts-gitignore").get())
  api(libs.findLibrary("androidide-ts-go").get())
  api(libs.findLibrary("androidide-ts-gomod").get())
  api(libs.findLibrary("androidide-ts-graphql").get())
  api(libs.findLibrary("androidide-ts-groovy").get())
  api(libs.findLibrary("androidide-ts-ini").get())
  api(libs.findLibrary("androidide-ts-java").get())
  api(libs.findLibrary("androidide-ts-javascript").get())
  api(libs.findLibrary("androidide-ts-jsdoc").get())
  api(libs.findLibrary("androidide-ts-json").get())
  api(libs.findLibrary("androidide-ts-kotlin").get())
  api(libs.findLibrary("androidide-ts-llvm").get())
  api(libs.findLibrary("androidide-ts-llvm-mir").get())
  api(libs.findLibrary("androidide-ts-logcat").get())
  api(libs.findLibrary("androidide-ts-lua").get())
  api(libs.findLibrary("androidide-ts-make").get())
  api(libs.findLibrary("androidide-ts-php").get())
  api(libs.findLibrary("androidide-ts-properties").get())
  api(libs.findLibrary("androidide-ts-proto").get())
  api(libs.findLibrary("androidide-ts-python").get())
  api(libs.findLibrary("androidide-ts-regex").get())
  api(libs.findLibrary("androidide-ts-requirements").get())
  api(libs.findLibrary("androidide-ts-rst").get())
  api(libs.findLibrary("androidide-ts-ruby").get())
  api(libs.findLibrary("androidide-ts-rust").get())
  api(libs.findLibrary("androidide-ts-scss").get())
  api(libs.findLibrary("androidide-ts-smali").get())
  api(libs.findLibrary("androidide-ts-sql").get())
  api(libs.findLibrary("androidide-ts-ssh").get())
  api(libs.findLibrary("androidide-ts-starlark").get())
  api(libs.findLibrary("androidide-ts-svelte").get())
  api(libs.findLibrary("androidide-ts-swift").get())
  api(libs.findLibrary("androidide-ts-toml").get())
  api(libs.findLibrary("androidide-ts-tsh").get())
  api(libs.findLibrary("androidide-ts-typescript").get())
  api(libs.findLibrary("androidide-ts-vue").get())
  api(libs.findLibrary("androidide-ts-xml").get())
  api(libs.findLibrary("androidide-ts-yaml").get())
  api(libs.findLibrary("androidide-ts-zsh").get())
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

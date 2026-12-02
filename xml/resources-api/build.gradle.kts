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
  alias(libs.plugins.kotlin.android)
  id("com.google.protobuf")
}

android { namespace = "${BuildConfig.packageName}.xml.resapi" }

protobuf {
  protoc { artifact = "com.google.protobuf:protoc:${libs.versions.protobufVersion.get()}" }

  generateProtoTasks {
    all().forEach { task ->
      task.builtins {
        create("java") { option("lite") }
        // Kotlin generated DSL code is layered on the Java message classes; lite is
        // selected on the Java builtin above, so the Kotlin builtin needs no option.
        create("kotlin")
      }
    }
  }
}

dependencies {
  api(libs.aapt2.annotations)
  api(libs.aapt2.common)
  api(libs.google.protobuf)
  api(libs.google.protobuf.kotlin.lite)

  api(libs.composite.layoutlibApi)
  api(libs.composite.jaxp)

  implementation(projects.utilities.shared)
}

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

package com.zerostudio.idea.repository.sdkmanager

import com.zerostudio.idea.utils.Environment
import java.io.File

/**
 * 统一的环境验证与检查中心
 *
 * @author android_zero
 */
object SdkChecker {

  /** 同步检查是否满足基础开发环境要求。 */
  fun isEnvironmentReadySync(): Boolean {
    return hasValidJdk() && hasValidSdk()
  }

  /**
   * Performs the one-time directory scan used when completing onboarding.
   * The returned executable path is persisted as an integrity anchor so normal
   * launches do not enumerate every installed JDK directory.
   */
  fun findValidJdkExecutable(): File? {
    val jvmDir = File(Environment.PREFIX, "lib/jvm")
    jvmDir.listFiles()?.forEach { jdk ->
      val javaBin = File(jdk, "bin/java")
      if (javaBin.isFile && javaBin.canExecute()) return javaBin
    }

    val optDir = File(Environment.PREFIX, "opt")
    optDir.listFiles { _, name -> name.startsWith("openjdk") }?.forEach { jdk ->
      val javaBin = File(jdk, "bin/java")
      if (javaBin.isFile && javaBin.canExecute()) return javaBin
    }
    return null
  }

  fun hasValidJdk(): Boolean = findValidJdkExecutable() != null

  /**
   * Returns one existing SDK component directory to use as a cheap integrity anchor.
   * A full SDK inventory is intentionally not performed on the launcher path.
   */
  fun findValidSdkAnchor(): File? {
    val sdkDir = Environment.ANDROID_HOME
    if (!sdkDir.isDirectory) return null
    return listOf("build-tools", "platform-tools", "cmdline-tools", "platforms")
        .asSequence()
        .map { File(sdkDir, it) }
        .firstOrNull { it.isDirectory }
  }

  fun hasValidSdk(): Boolean = findValidSdkAnchor() != null
}

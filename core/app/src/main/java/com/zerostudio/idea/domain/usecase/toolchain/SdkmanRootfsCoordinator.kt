/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.utils.Environment
import java.io.File

/**
 * Starts SDKMAN operations through the selected Terminal RootFS session.
 *
 * SDKMAN itself and its Java candidates live in the shared app-private mount,
 * never in a distro's writable RootFS layer.
 */
class SdkmanRootfsCoordinator(context: Context) {

  private val appContext = context.applicationContext

  fun installSdkman(): String? {
    val mode = selectedRootfsMode() ?: return "请先在 Terminal 初始化页面选择 Linux RootFS。"
    if (!Rootfs.isFilesDownloaded(mode)) return "当前 Linux RootFS 尚未安装完成，请先完成终端初始化。"

    TerminalRuntimeBootstrap.attach(appContext)
    Environment.init(appContext)
    Environment.SDKMAN_INSTALL_MARKER.delete()
    Environment.SDKMAN_INSTALL_ERROR.delete()

    return launch(mode, buildSdkmanBootstrapCommand())
  }

  fun installJava(version: String): String? {
    if (!SdkmanJavaCatalog.contains(version)) return "该 Java 版本不在 ZeroStudio 固定版本目录中。"
    val mode = selectedRootfsMode() ?: return "请先在 Terminal 初始化页面选择 Linux RootFS。"
    if (!Rootfs.isFilesDownloaded(mode)) return "当前 Linux RootFS 尚未安装完成。"

    TerminalRuntimeBootstrap.attach(appContext)
    Environment.init(appContext)
    javaDoneMarker(version).delete()
    javaErrorMarker(version).delete()
    return launch(mode, buildJavaInstallCommand(version))
  }

  private fun selectedRootfsMode(): Int? =
    TerminalSettings.working_Mode.takeUnless { it == WorkingMode.ANDROID }

  private fun launch(mode: Int, rootfsCommand: String): String? = runCatching {
    launchInternalTerminal(
      appContext,
      TerminalCommand(
        alpine = mode == WorkingMode.ALPINE || mode == WorkingMode.ALPINE_ROOT,
        shell = "/system/bin/sh",
        args = emptyArray(),
        id = "sdkman-rootfs-${System.currentTimeMillis()}",
        workingMode = mode,
        workingDir = appContext.filesDir.absolutePath,
        rootfsCommand = rootfsCommand
      )
    )
  }.exceptionOrNull()?.message

  fun javaDoneMarker(version: String): File =
    File(Environment.SDKMAN_DIR, ".zerostudio-java-${safeVersion(version)}.done")

  fun javaErrorMarker(version: String): File =
    File(Environment.SDKMAN_DIR, ".zerostudio-java-${safeVersion(version)}.error")

  private fun buildSdkmanBootstrapCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    mkdir -p "${'$'}SDKMAN_DIR"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.done" "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    trap 'echo "SDKMAN bootstrap failed" > "${'$'}SDKMAN_DIR/.zerostudio-install.error"' ERR

    run_as_root() {
      if [ "$(id -u)" -eq 0 ]; then
        "${'$'}@"
      elif command -v sudo >/dev/null 2>&1; then
        sudo "${'$'}@"
      elif command -v su >/dev/null 2>&1; then
        su -c "$(printf '%q ' "${'$'}@")"
      else
        echo "Package installation needs root privileges; enable Root mode or install sudo." >&2
        return 77
      fi
    }

    if command -v apt-get >/dev/null 2>&1; then
      run_as_root apt-get update
      run_as_root env DEBIAN_FRONTEND=noninteractive apt install -y unzip zip curl wget tar git ca-certificates bash
    else
      echo "SDKMAN! onboarding supports Ubuntu and Debian RootFS with apt." >&2
      exit 127
    fi

    if [ ! -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk i "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String =
    version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
  }
}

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

  fun refreshJavaVersions(): String? {
    val mode = selectedRootfsMode() ?: return "请先在 Terminal 初始化页面选择 Linux RootFS。"
    if (!Rootfs.isFilesDownloaded(mode)) return "当前 Linux RootFS 尚未安装完成。"

    TerminalRuntimeBootstrap.attach(appContext)
    Environment.init(appContext)
    File(Environment.SDKMAN_DIR, JAVA_LIST_REFRESH_MARKER).delete()
    return launch(mode, buildJavaListCommand())
  }

  fun installJava(version: String): String? {
    if (!version.matches(VERSION_PATTERN)) return "无效的 SDKMAN Java 版本标识。"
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

  fun javaListRefreshMarker(): File =
    File(Environment.SDKMAN_DIR, JAVA_LIST_REFRESH_MARKER)

  private fun buildSdkmanBootstrapCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    mkdir -p "${'SDKMAN_DIR"}SDKMAN_DIR"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.done" "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    trap 'echo "SDKMAN bootstrap failed" > "${'$'}SDKMAN_DIR/.zerostudio-install.error"' ERR

    if command -v apt-get >/dev/null 2>&1; then
      apt-get update
      DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
    elif command -v apk >/dev/null 2>&1; then
      apk add --no-cache curl zip unzip ca-certificates bash
    elif command -v pacman >/dev/null 2>&1; then
      pacman -Sy --noconfirm curl zip unzip ca-certificates bash
    else
      echo "Unsupported Linux package manager: install curl, zip, unzip and bash manually." >&2
      exit 127
    fi

    if [ ! -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR"
    rm -f "${'/.zerostudio-install.done" "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    trap 'echo "SDKMAN bootstrap failed" > "${'$'}SDKMAN_DIR/.zerostudio-install.error"' ERR

    if command -v apt-get >/dev/null 2>&1; then
      apt-get update
      DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
    elif command -v apk >/dev/null 2>&1; then
      apk add --no-cache curl zip unzip ca-certificates bash
    elif command -v pacman >/dev/null 2>&1; then
      pacman -Sy --noconfirm curl zip unzip ca-certificates bash
    else
      echo "Unsupported Linux package manager: install curl, zip, unzip and bash manually." >&2
      exit 127
    fi

    if [ ! -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-install.done" "${'/.zerostudio-install.error"
    trap 'echo "SDKMAN bootstrap failed" > "${'$'}SDKMAN_DIR/.zerostudio-install.error"' ERR

    if command -v apt-get >/dev/null 2>&1; then
      apt-get update
      DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
    elif command -v apk >/dev/null 2>&1; then
      apk add --no-cache curl zip unzip ca-certificates bash
    elif command -v pacman >/dev/null 2>&1; then
      pacman -Sy --noconfirm curl zip unzip ca-certificates bash
    else
      echo "Unsupported Linux package manager: install curl, zip, unzip and bash manually." >&2
      exit 127
    fi

    if [ ! -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-install.error"
    trap 'echo "SDKMAN bootstrap failed" > "${'/.zerostudio-install.error"' ERR

    if command -v apt-get >/dev/null 2>&1; then
      apt-get update
      DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
    elif command -v apk >/dev/null 2>&1; then
      apk add --no-cache curl zip unzip ca-certificates bash
    elif command -v pacman >/dev/null 2>&1; then
      pacman -Sy --noconfirm curl zip unzip ca-certificates bash
    else
      echo "Unsupported Linux package manager: install curl, zip, unzip and bash manually." >&2
      exit 127
    fi

    if [ ! -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-install.error"' ERR

    if command -v apt-get >/dev/null 2>&1; then
      apt-get update
      DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
    elif command -v apk >/dev/null 2>&1; then
      apk add --no-cache curl zip unzip ca-certificates bash
    elif command -v pacman >/dev/null 2>&1; then
      pacman -Sy --noconfirm curl zip unzip ca-certificates bash
    else
      echo "Unsupported Linux package manager: install curl, zip, unzip and bash manually." >&2
      exit 127
    fi

    if [ ! -s "${'/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/bin/sdkman-init.sh" ]; then
      curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
    fi

    test -s "${'/bin/sdkman-init.sh"
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/bin/sdkman-init.sh"
    source "${'/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-versions.txt"
    test -s "${'/java-versions.txt"
    rm -f "${'$'}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-versions.txt"
    rm -f "${'/.zerostudio-install.error"
    touch "${'$'}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-install.error"
    touch "${'/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-install.done"
  """.trimIndent()

  private fun buildJavaListCommand(): String = """
    set -Eeuo pipefail
    export SDKMAN_DIR=/opt/zerostudio/sdkman
    source "${'/bin/sdkman-init.sh"
    sdk list java | tee "${'$'}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/bin/sdkman-init.sh"
    sdk list java | tee "${'/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'$'}SDKMAN_DIR/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \t]+|[ \t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "${'/java-versions.txt"
    test -s "${'$'}SDKMAN_DIR/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-versions.txt"
    test -s "${'/java-versions.txt"
    touch "${'$'}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-versions.txt"
    touch "${'/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'$'}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-java-list.done"
  """.trimIndent()

  private fun buildJavaInstallCommand(version: String): String {
    val safe = safeVersion(version)
    return """
      set -Eeuo pipefail
      export SDKMAN_DIR=/opt/zerostudio/sdkman
      source "${'/bin/sdkman-init.sh"
      rm -f "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/bin/sdkman-init.sh"
      rm -f "${'/.zerostudio-java-$safe.done" "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-java-$safe.done" "${'/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-java-$safe.error"
      trap 'echo "SDKMAN Java installation failed: $version" > "${'/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'$'}SDKMAN_DIR/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-java-$safe.error"' ERR
      sdk install java "$version"
      printf '%s\n' "$version" > "${'/java-selected.txt"
      touch "${'$'}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/java-selected.txt"
      touch "${'/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}
}SDKMAN_DIR/.zerostudio-java-$safe.done"
    """.trimIndent()
  }

  private fun safeVersion(version: String): String = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")

  private companion object {
    const val JAVA_LIST_REFRESH_MARKER = ".zerostudio-java-list.done"
    val VERSION_PATTERN = Regex("[0-9][A-Za-z0-9._+\\-]*")
  }
}

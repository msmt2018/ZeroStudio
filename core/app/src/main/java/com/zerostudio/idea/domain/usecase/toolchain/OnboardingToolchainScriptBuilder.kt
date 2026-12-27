package com.zerostudio.idea.domain.usecase.toolchain

import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import java.net.URI
import java.util.Locale

object OnboardingToolchainScriptBuilder {
  fun build(
    tasks: List<SdkTreeNode>,
    options: ToolchainInstallOptions,
    successMarker: String,
    errorMarker: String,
    progressMarker: String,
  ): String {
    require(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }
    require(SdkmanJavaCatalog.contains(options.jdkVersion)) {
      "The selected JDK is not in the pinned SDKMAN catalog: " + options.jdkVersion
    }
    require(options.sdkApi.matches(Regex("[0-9]+"))) { "Invalid Android SDK API: " + options.sdkApi }
    require(options.buildTools.matches(Regex("[A-Za-z0-9._+-]+"))) { "Invalid Build-Tools revision" }
    require(options.ndkRevision.matches(Regex("[A-Za-z0-9._+-]+"))) { "Invalid NDK revision" }
    require(options.cmakeRevision.matches(Regex("[A-Za-z0-9._+-]+"))) { "Invalid CMake revision" }

    tasks.forEach { node ->
      val uri = URI(node.downloadUrl)
      require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
        "SDK manifest contains an invalid download URL for " + node.name
      }
      require(node.revision.matches(Regex("[A-Za-z0-9._+-]+"))) {
        "Invalid SDK component revision for " + node.name
      }
      require(node.componentType in SUPPORTED_COMPONENTS) {
        "Unsupported SDK component type: " + node.componentType
      }
    }

    val d = "$"
    return buildString {
      appendLine("#!/bin/bash")
      appendLine("set -Eeuo pipefail")
      appendLine("export DEBIAN_FRONTEND=noninteractive")
      appendLine("export SDKMAN_DIR=/opt/zerostudio/sdkman")
      appendLine("export ANDROID_HOME=/opt/zerostudio/android-sdk")
      appendLine("export ANDROID_SDK_ROOT=" + d + "ANDROID_HOME")
      appendLine("export PATH=" + d + "SDKMAN_DIR/candidates/java/current/bin:" + d + "ANDROID_HOME/cmdline-tools/latest/bin:" + d + "ANDROID_HOME/platform-tools:" + d + "PATH")
      appendLine("SUCCESS_MARKER=" + shellQuote(successMarker))
      appendLine("ERROR_MARKER=" + shellQuote(errorMarker))
      appendLine("PROGRESS_MARKER=" + shellQuote(progressMarker))
      appendLine("rm -f \"" + d + "SUCCESS_MARKER\" \"" + d + "ERROR_MARKER\"")
      appendLine("printf '0.05\\n' > \"" + d + "PROGRESS_MARKER\"")
      appendLine("printf '__ZEROSTUDIO_PROGRESS__:0.05\\n'")
      appendLine("trap 'status=" + d + "?; printf \\"%s\\\\n\\" \\"" + d + "status\\" > \\"" + d + "ERROR_MARKER\\"; printf \\"__ZEROSTUDIO_ERROR__:%s\\\\n\\" \\"" + d + "status\\" >&2; exit \\"" + d + "status\\"' ERR")
      appendLine("mkdir -p \"" + d + "ANDROID_HOME/.temp\" \"" + d + "ANDROID_HOME/build-tools\" \"" + d + "ANDROID_HOME/ndk\" \"" + d + "ANDROID_HOME/cmake\" \"" + d + "ANDROID_HOME/cmdline-tools\"")
      appendLine("echo '[jdk] Preparing SDKMAN!'")
      appendLine("if [ ! -s \"" + d + "SDKMAN_DIR/bin/sdkman-init.sh\" ]; then curl -fsSL 'https://get.sdkman.io?ci=true&rcupdate=false' | bash; fi")
      appendLine("test -s \"" + d + "SDKMAN_DIR/bin/sdkman-init.sh\"")
      appendLine("source \"" + d + "SDKMAN_DIR/bin/sdkman-init.sh\"")
      appendLine("if [ ! -d \"" + d + "SDKMAN_DIR/candidates/java/" + options.jdkVersion + "\" ]; then sdk install java " + shellQuote(options.jdkVersion) + "; fi")
      appendLine("sdk default java " + shellQuote(options.jdkVersion))
      appendLine("printf '%s\\n' " + shellQuote(options.jdkVersion) + " > \"" + d + "SDKMAN_DIR/java-selected.txt\"")
      appendLine("java -version")
      appendLine("printf '0.20\\n' > \"" + d + "PROGRESS_MARKER\"")
      appendLine("printf '__ZEROSTUDIO_PROGRESS__:0.20\\n'")

      appendLine("install_component() {")
      appendLine("  local component=\"" + d + "1\" revision=\"" + d + "2\" url=\"" + d + "3\"")
      appendLine("  local archive_url=\"" + d + "url\"")
      appendLine("  local archive_name=" + d + "{archive_url%%\\?*}")
      appendLine("  archive_name=" + d + "{archive_name##*/}")
      appendLine("  local archive=\"" + d + "ANDROID_HOME/.temp/" + d + "{component}-" + d + "{revision}-" + d + "{archive_name}\"")
      appendLine("  local work=\"" + d + "ANDROID_HOME/.temp/" + d + "{component}-" + d + "{revision}.extract\"")
      appendLine("  local source=\"" + d + "work\" candidate destination top_count")
      appendLine("  echo \"[sdk] Downloading " + d + "component " + d + "revision\"")
      appendLine("  rm -rf \"" + d + "work\"; mkdir -p \"" + d + "work\"")
      appendLine("  curl -fL --retry 3 --retry-delay 2 \"" + d + "url\" -o \"" + d + "archive\"")
      appendLine("  case \"" + d + "archive\" in")
      appendLine("    *.zip) unzip -q \"" + d + "archive\" -d \"" + d + "work\" ;;")
      appendLine("    *.tar.gz|*.tgz) tar -xzf \"" + d + "archive\" -C \"" + d + "work\" ;;")
      appendLine("    *.tar.xz|*.txz) tar -xJf \"" + d + "archive\" -C \"" + d + "work\" ;;")
      appendLine("    *) echo \"Unsupported SDK archive format: " + d + "archive\" >&2; return 2 ;;")
      appendLine("  esac")
      appendLine("  top_count=$(find \"" + d + "work\" -mindepth 1 -maxdepth 1 | wc -l)")
      appendLine("  if [ \"" + d + "top_count\" -eq 1 ]; then candidate=$(find \"" + d + "work\" -mindepth 1 -maxdepth 1 | head -n 1); [ ! -d \"" + d + "candidate\" ] || source=\"" + d + "candidate\"; fi")
      appendLine("  case \"" + d + "component\" in")
      appendLine("    build-tools) destination=\"" + d + "ANDROID_HOME/build-tools/" + d + "revision\" ;;")
      appendLine("    platform-tools) destination=\"" + d + "ANDROID_HOME/platform-tools\" ;;")
      appendLine("    ndk) destination=\"" + d + "ANDROID_HOME/ndk/" + d + "revision\" ;;")
      appendLine("    cmake) destination=\"" + d + "ANDROID_HOME/cmake/" + d + "revision\" ;;")
      appendLine("    cmdline-tools) destination=\"" + d + "ANDROID_HOME/cmdline-tools/latest\" ;;")
      appendLine("    android-sdk) destination=\"" + d + "ANDROID_HOME\" ;;")
      appendLine("    *) echo \"Unsupported SDK component: " + d + "component\" >&2; return 2 ;;")
      appendLine("  esac")
      appendLine("  rm -rf \"" + d + "destination\"; mkdir -p \"" + d + "destination\"")
      appendLine("  cp -a \"" + d + "source\"/. \"" + d + "destination\"/")
      appendLine("  rm -rf \"" + d + "work\" \"" + d + "archive\"")
      appendLine("  echo \"[sdk] Installed " + d + "component " + d + "revision\"")
      appendLine("}")

      tasks.forEachIndexed { index, node ->
        appendLine(
          "install_component " + shellQuote(node.componentType) + " " +
            shellQuote(node.revision) + " " + shellQuote(node.downloadUrl)
        )
        val progress = 0.22f + 0.52f * (index + 1).toFloat() / tasks.size.toFloat()
        appendLine(
          "printf '%s\\n' " + shellQuote(String.format(Locale.ROOT, "%.3f", progress)) +
            " > \"" + d + "PROGRESS_MARKER\""
        )
        appendLine("printf '__ZEROSTUDIO_PROGRESS__:%s\\n' " + shellQuote(String.format(Locale.ROOT, "%.3f", progress)))
      }

      if (options.applyNdkFix) {
        appendLine("echo '[ndk] Applying NDK compatibility fixes'")
        appendLine("NDK_DIR=\"" + d + "ANDROID_HOME/ndk/" + options.ndkRevision + "\"")
        appendLine("for prebuilt in \"" + d + "NDK_DIR/toolchains/llvm/prebuilt\" \"" + d + "NDK_DIR/prebuilt\"; do")
        appendLine("  if [ -d \"" + d + "prebuilt/linux-aarch64\" ] && [ ! -e \"" + d + "prebuilt/linux-x86_64\" ]; then ln -s linux-aarch64 \"" + d + "prebuilt/linux-x86_64\"; fi")
        appendLine("  if [ -d \"" + d + "prebuilt/linux-arm64\" ] && [ ! -e \"" + d + "prebuilt/linux-aarch64\" ]; then ln -s linux-arm64 \"" + d + "prebuilt/linux-aarch64\"; fi")
        appendLine("done")
        appendLine("if [ -d \"" + d + "NDK_DIR/shader-tools/linux-arm64\" ] && [ ! -e \"" + d + "NDK_DIR/shader-tools/linux-aarch64\" ]; then ln -s linux-arm64 \"" + d + "NDK_DIR/shader-tools/linux-aarch64\"; fi")
        appendLine("for cmake_file in \"" + d + "NDK_DIR/build/cmake/android-legacy.toolchain.cmake\" \"" + d + "NDK_DIR/build/cmake/android.toolchain.cmake\"; do")
        appendLine("  if [ -f \"" + d + "cmake_file\" ]; then")
        appendLine("    sed -i 's/if(CMAKE_HOST_SYSTEM_NAME STREQUAL Linux)/if(CMAKE_HOST_SYSTEM_NAME STREQUAL Android)\\nset(ANDROID_HOST_TAG linux-aarch64)\\nelseif(CMAKE_HOST_SYSTEM_NAME STREQUAL Linux)/g' \"" + d + "cmake_file\"")
        appendLine("  fi")
        appendLine("done")
      }

      if (options.applyCmakePatch) {
        appendLine("echo '[cmake] Applying CMake compatibility patches'")
        appendLine("CMAKE_DIR=\"" + d + "ANDROID_HOME/cmake/" + options.cmakeRevision + "\"")
        appendLine("PATCH_ZIP=/opt/zerostudio/cmake_patches.zip")
        appendLine("PATCH_DIR=\"" + d + "ANDROID_HOME/.temp/cmake-patches\"")
        appendLine("if [ -f \"" + d + "PATCH_ZIP\" ]; then")
        appendLine("  rm -rf \"" + d + "PATCH_DIR\"; mkdir -p \"" + d + "PATCH_DIR\"; unzip -q \"" + d + "PATCH_ZIP\" -d \"" + d + "PATCH_DIR\"")
        appendLine("  chmod -R +x \"" + d + "CMAKE_DIR/bin\" 2>/dev/null || true")
        appendLine("  while IFS= read -r cmake_share; do")
        appendLine("    for patch_file in \"" + d + "PATCH_DIR\"/*.patch; do [ ! -f \"" + d + "patch_file\" ] || (cd \"" + d + "cmake_share\" && patch -p1 < \"" + d + "patch_file\") || true; done")
        appendLine("  done < <(find \"" + d + "CMAKE_DIR/share\" -mindepth 1 -maxdepth 1 -type d -name 'cmake*' 2>/dev/null)")
        appendLine("else echo 'WARN: CMake patch asset is unavailable'; fi")
      }

      appendLine("SDKMANAGER=" + d + "ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager")
      appendLine("test -x \"" + d + "SDKMANAGER\"")
      appendLine("echo '[sdk] Accepting Android SDK licenses'")
      appendLine("if yes | \"" + d + "SDKMANAGER\" --sdk_root=\"" + d + "ANDROID_HOME\" --licenses >/dev/null; then :; else sdk_status=" + d + "{PIPESTATUS[1]}; [ \"" + d + "sdk_status\" -eq 0 ] || exit \"" + d + "sdk_status\"; fi")
      appendLine("if yes | \"" + d + "SDKMANAGER\" --sdk_root=\"" + d + "ANDROID_HOME\" " + shellQuote("platforms;android-" + options.sdkApi) + "; then :; else sdk_status=" + d + "{PIPESTATUS[1]}; [ \"" + d + "sdk_status\" -eq 0 ] || exit \"" + d + "sdk_status\"; fi")
      appendLine("test -f \"" + d + "ANDROID_HOME/platforms/android-" + options.sdkApi + "/android.jar\"")
      appendLine("test -d \"" + d + "ANDROID_HOME/build-tools/" + options.buildTools + "\"")
      appendLine("test -d \"" + d + "ANDROID_HOME/ndk/" + options.ndkRevision + "\"")
      appendLine("test -d \"" + d + "ANDROID_HOME/cmake/" + options.cmakeRevision + "\"")
      appendLine("test -x \"" + d + "JAVA_HOME/bin/java\"")
      appendLine("printf '1.0\\n' > \"" + d + "PROGRESS_MARKER\"")
      appendLine("printf '__ZEROSTUDIO_PROGRESS__:1.0\\n'")
      appendLine("touch \"" + d + "SUCCESS_MARKER\"")
      appendLine("echo '[done] RootFS, SDKMAN JDK, Android SDK, NDK and CMake are ready'")
    }
  }

  private fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\"'\"'") + "'"

  private val SUPPORTED_COMPONENTS = setOf(
    "android-sdk", "cmdline-tools", "build-tools", "platform-tools", "ndk", "cmake"
  )
}

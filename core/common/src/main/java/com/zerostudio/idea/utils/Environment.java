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
package com.zerostudio.idea.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Trace;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.blankj.utilcode.util.FileUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.UUID;
import com.zerostudio.idea.app.BaseApplication;

/**
 * AndroidIDE Environment configuration.
 * Configures file paths and Java system properties to support global JDK and SDK access.
 *
 * <p>NOTE: This class no longer calls {@code android.system.Os.setenv}. The native environment
 * is intentionally <em>not</em> injected into the process — the only real consumer that needs
 * {@code JAVA_HOME}/{@code PATH} (the {@code IJdkDistributionProvider}) calls {@code Os.setenv}
 * itself when the JDK is selected. All other consumers build their env map via
 * {@link #putEnvironment(Map, boolean)} and pass it explicitly to {@code ProcessBuilder}.
 *
 * @author android_zero
 */
@SuppressLint("SdCardPath")
public final class Environment {
  // Publishes the path table only. Filesystem work is scheduled separately.
  private static volatile boolean INITIALIZED = false;
  private static volatile EnvironmentPaths PATHS;

  private static final ExecutorService PREPARATION_EXECUTOR =
      Executors.newSingleThreadExecutor(
          runnable -> {
            Thread thread = new Thread(runnable, "ZeroStudio-Environment-Preparation");
            thread.setDaemon(true);
            return thread;
          });

  private static CompletableFuture<Void> DIRECTORY_PREPARATION;
  private static CompletableFuture<Void> BASE_PREPARATION;
  private static CompletableFuture<Void> SECONDARY_PREPARATION;

  public static final String PROJECTS_FOLDER = "AndroidIDEProjects";
  private static final Logger LOG = LoggerFactory.getLogger(Environment.class);
  public static File ROOT;
  public static File PREFIX;
  public static File HOME;
  public static File ANDROIDIDE_HOME;
  public static File ANDROID_NDK_HOME;
  public static File NDK_HOME;
  public static File ANDROIDIDE_UI;
  public static File JAVA_HOME;
  public static File ANDROID_HOME;
  public static File KOTLINC_HOME;
  public static File KOTLIN_LSP_HOME;
  public static File COMPOSE_HOME;
  public static File PLUGIN_HOME;
  public static File TMP_DIR;
  public static File BIN_DIR;
  public static File LIB_DIR;
  public static File PROJECTS_DIR;
  public static File REALM_DB_DIR;
  public static File MAVEN_REPOSITORY;
  public static File PROJETS_JAVA2KOTLIN_BAK;
  public static File PROTOC_BIN; // Protobuf 编译器
  public static File CMAKE_HOME;
  public static File CMAKE_BIN;
  /** Shared app-private Linux development environment, mounted at /opt/zerostudio. */
  public static File DEVELOPMENT_ENVIRONMENT_HOME;
  /** SDKMAN installation shared by all supported Linux RootFS instances. */
  public static File SDKMAN_DIR;
  public static File SDKMAN_INIT_SCRIPT;
  public static File SDKMAN_JAVA_LIST_FILE;
  public static File SDKMAN_JAVA_VERSIONS_FILE;
  public static File SDKMAN_INSTALL_MARKER;
  public static File SDKMAN_INSTALL_ERROR;
  
  // plugin
  public static File FORMAT_KOTLIN_KTFMT;


  public static final String PLUGIN_API_JAR_RELATIVE_PATH = "libs/plugin-api.jar";


  /**
   * Used by Java LSP until the project is initialized.
   */
  public static File ANDROID_JAR;

  public static File TOOLING_API_JAR;

  public static File INIT_SCRIPT;
  public static File GRADLE_USER_HOME;
  public static File AAPT2;
  public static File JAVA;
  // public static File SHELL_KOTLIN_LSP;
  public static File BASH_SHELL;
  public static File LOGIN_SHELL;
  
  // KtLsp specific
  public static File KOTLIN_LSP_LIBS_JAR_DIR;
  public static File KOTLIN_LSP_LAUNCHER;
  public static File SERVERS_DIR;
  public static File SERVERS_C_CPP_DIR;
  public static File SERVERS_KOTLIN_DIR;
  public static File SERVER_CONFIG_DIR;
    
  public static File ANDROIDIDE;

  /**
   * Publishes the path table without performing filesystem probes, mkdirs, chmod or directory
   * enumeration on the caller thread. The small property publication is kept synchronous because
   * JVM consumers may read user.home/android.home while constructing their runtime.
   *
   * <p>Directory creation and executable repair run on a dedicated, serialized background queue.
   */
  public static void init(Context context) {
    if (INITIALIZED && ROOT != null) {
      return;
    }

    synchronized (Environment.class) {
      if (!INITIALIZED || ROOT == null) {
        final Context appContext = context.getApplicationContext();
        ROOT = appContext.getFilesDir();
        DEVELOPMENT_ENVIRONMENT_HOME = new File(ROOT.getParentFile(), "dev-environment");
        SDKMAN_DIR = new File(DEVELOPMENT_ENVIRONMENT_HOME, "sdkman");
        SDKMAN_INIT_SCRIPT = new File(SDKMAN_DIR, "bin/sdkman-init.sh");
        SDKMAN_JAVA_LIST_FILE = new File(SDKMAN_DIR, "java-list.txt");
        SDKMAN_JAVA_VERSIONS_FILE = new File(SDKMAN_DIR, "java-versions.txt");
        SDKMAN_INSTALL_MARKER = new File(SDKMAN_DIR, ".zerostudio-install.done");
        SDKMAN_INSTALL_ERROR = new File(SDKMAN_DIR, ".zerostudio-install.error");
        PREFIX = new File(ROOT, "usr");
        HOME = new File(ROOT, "home");
        ANDROIDIDE_HOME = new File(HOME, ".androidide");
        TMP_DIR = new File(PREFIX, "tmp");
        BIN_DIR = new File(PREFIX, "bin");
        LIB_DIR = new File(PREFIX, "lib");
        PROJETS_JAVA2KOTLIN_BAK = new File(PROJECTS_FOLDER, ".j2k_bak");
        PROJECTS_DIR =
            new File(FileUtil.getExternalStorageDir(), PROJECTS_FOLDER);
        PATHS = new EnvironmentPaths(ROOT, PROJECTS_DIR);

        ANDROID_JAR = new File(ANDROIDIDE_HOME, "android.jar");
        TOOLING_API_JAR =
            new File(new File(ANDROIDIDE_HOME, "tooling-api"), "tooling-api-all.jar");
        AAPT2 = new File(ANDROIDIDE_HOME, "aapt2");
        ANDROIDIDE_UI = new File(ANDROIDIDE_HOME, "ui");
        REALM_DB_DIR = new File(ROOT, "realm-dbs");
        COMPOSE_HOME = new File(ANDROIDIDE_HOME, "compose");
        INIT_SCRIPT = new File(new File(ANDROIDIDE_HOME, "init"), "init.gradle");
        GRADLE_USER_HOME = new File(HOME, ".gradle");
        MAVEN_REPOSITORY = new File(HOME, ".m2");

        ANDROID_HOME = new File(HOME, "android-sdk");
        ANDROID_NDK_HOME = new File(ANDROID_HOME, "ndk");
        NDK_HOME = ANDROID_NDK_HOME;
        CMAKE_HOME = new File(ANDROID_HOME, "cmake");
        CMAKE_BIN = new File(CMAKE_HOME, "bin");
        PROTOC_BIN = BIN_DIR;

        KOTLINC_HOME = new File(HOME, ".kotlinc");
        File idePluginDir = new File(ANDROIDIDE_HOME, "ideplugin");
        PLUGIN_HOME = new File(ANDROIDIDE_HOME, "plugin");
        KOTLIN_LSP_HOME = new File(idePluginDir, "kotlinLanguageServices");
        KOTLIN_LSP_LAUNCHER = new File(KOTLIN_LSP_HOME, "bin/kotlin-language-server");
        KOTLIN_LSP_LIBS_JAR_DIR = new File(KOTLIN_LSP_HOME, "lib");
        SERVERS_DIR = new File(ANDROIDIDE_HOME, "servers");
        SERVERS_C_CPP_DIR = new File(SERVERS_DIR, "c-cpp");
        SERVERS_KOTLIN_DIR = KOTLIN_LSP_HOME;
        SERVER_CONFIG_DIR = new File(HOME, ".config/kotlin-language-server");
        FORMAT_KOTLIN_KTFMT = new File(idePluginDir, "ktfmt");

        JAVA_HOME = new File(PREFIX, "opt/openjdk");
        ANDROIDIDE = new File(PREFIX, "share/AndroidIDE.properties");
        JAVA = new File(JAVA_HOME, "bin/java");
        BASH_SHELL = new File(BIN_DIR, "bash");
        LOGIN_SHELL = new File(BIN_DIR, "login");

        // Keep only the JVM home properties required by generic libraries on the early
        // application path. Toolchain-specific properties are published by the worker stage.
        setSystemProperty("user.home", HOME);
        setSystemProperty("android.home", ANDROID_HOME);
        setSystemProperty("ANDROID_HOME", ANDROID_HOME);
        INITIALIZED = true;
      }
    }

  }

  private static void publishSystemProperties() {
    setSystemProperty("ANDROID_NDK", ANDROID_NDK_HOME);
    setSystemProperty("ANDROID_NDK_ROOT", ANDROID_NDK_HOME);
    setSystemProperty("ANDROID_NDK_HOME", ANDROID_NDK_HOME);
    setSystemProperty("NDK_HOME", NDK_HOME);
    setSystemProperty("cmake.dir", CMAKE_HOME);
    setSystemProperty("CMAKE_HOME", CMAKE_HOME);
    setSystemProperty("protoc", new File(PROTOC_BIN, "protoc"));
    setSystemProperty("gradle.user.home", GRADLE_USER_HOME);
    setSystemProperty("kotlin.home", KOTLINC_HOME);
    setSystemProperty("kotlin.lsp.home", KOTLIN_LSP_HOME);
    setSystemProperty("java.io.tmpdir", TMP_DIR);
  }

  private static void setSystemProperty(String key, File value) {
    if (value == null) return;
    String path = value.getAbsolutePath();
    if (!path.equals(System.getProperty(key))) {
      System.setProperty(key, path);
    }
  }

  /**
   * Schedules the base directory and executable preparation pipeline. Repeated callers share one
   * in-flight/completed future; failures clear the cached future so a later feature request retries.
   */
  /**
   * Creates only the base directory tree. This operation is opt-in and must be requested by the
   * feature that needs disk-backed Environment paths, not by Application startup.
   */
  public static CompletableFuture<Void> prepareDirectoriesAsync() {
    ensureInitialized();
    synchronized (Environment.class) {
      if (DIRECTORY_PREPARATION != null && !DIRECTORY_PREPARATION.isCompletedExceptionally()
          && !DIRECTORY_PREPARATION.isCancelled()) {
        return DIRECTORY_PREPARATION;
      }

      final CompletableFuture<Void> task =
          CompletableFuture.runAsync(
              () -> {
                Trace.beginSection("Environment.createBaseDirectories");
                try {
                  createDirectory(PREFIX);
                  createDirectory(HOME);
                  createDirectory(ANDROIDIDE_HOME);
                  createDirectory(TMP_DIR);
                  createDirectory(BIN_DIR);
                  createDirectory(LIB_DIR);
                  createDirectory(DEVELOPMENT_ENVIRONMENT_HOME);
                  createDirectory(SDKMAN_DIR);
                } finally {
                  Trace.endSection();
                }
              },
              PREPARATION_EXECUTOR);
      DIRECTORY_PREPARATION = task;
      task.whenComplete(
          (unused, error) -> {
            if (error != null) {
              synchronized (Environment.class) {
                if (DIRECTORY_PREPARATION == task) DIRECTORY_PREPARATION = null;
              }
              LOG.error("Environment directory preparation failed; it can be retried", error);
            }
          });
      return task;
    }
  }

  /**
   * Ensures the optional shared projects root when the Project Manager is actually opened.
   * This is intentionally a feature-scoped operation because Android scoped-storage policy may
   * deny direct access to the shared-storage root.
   */
  public static CompletableFuture<File> ensureProjectsDirectoryAsync() {
    return prepareDirectoriesAsync()
        .thenApplyAsync(
            unused -> {
              createDirectory(PROJECTS_DIR);
              return PROJECTS_DIR;
            },
            PREPARATION_EXECUTOR);
  }

  /**
   * Validates toolchain metadata after the base directories exist. Consumers that only need paths
   * should not request this stage; build/tooling consumers should await it on their worker thread.
   */
  public static CompletableFuture<Void> prepareBaseDirectoriesAsync() {
    CompletableFuture<Void> directories = prepareDirectoriesAsync();
    synchronized (Environment.class) {
      if (BASE_PREPARATION != null && !BASE_PREPARATION.isCompletedExceptionally()
          && !BASE_PREPARATION.isCancelled()) {
        return BASE_PREPARATION;
      }

      final CompletableFuture<Void> task =
          directories.thenRunAsync(
              () -> {
                Trace.beginSection("Environment.validateToolchain");
                try {
                  publishSystemProperties();
                  repairExecutable(JAVA);
                  repairExecutable(BASH_SHELL);
                  repairExecutable(new File(CMAKE_BIN, "cmake"));
                  repairExecutable(new File(CMAKE_BIN, "ninja"));
                  repairExecutable(new File(PROTOC_BIN, "protoc"));
                } finally {
                  Trace.endSection();
                }
              },
              PREPARATION_EXECUTOR);
      BASE_PREPARATION = task;
      task.whenComplete(
          (unused, error) -> {
            // Cache only in-flight validation. A later tool-install/repair request must be able
            // to re-check executable metadata without forcing a full directory rescan.
            synchronized (Environment.class) {
              if (BASE_PREPARATION == task) BASE_PREPARATION = null;
            }
            if (error != null) {
              LOG.error("Environment toolchain validation failed; it can be retried", error);
            }
          });
      return task;
    }
  }

  /**
   * Schedules less frequently used IDE directories after the base directory stage. This stage is
   * not part of launcher readiness and may be requested by the owning feature.
   */
  public static CompletableFuture<Void> prepareSecondaryDirectoriesAsync() {
    CompletableFuture<Void> base = prepareBaseDirectoriesAsync();
    synchronized (Environment.class) {
      if (SECONDARY_PREPARATION != null
          && !SECONDARY_PREPARATION.isCompletedExceptionally()
          && !SECONDARY_PREPARATION.isCancelled()) {
        return SECONDARY_PREPARATION;
      }

      final CompletableFuture<Void> task =
          base.thenRunAsync(
              () -> {
                Trace.beginSection("Environment.prepareSecondaryDirectories");
                try {
                  createDirectory(ANDROIDIDE_UI);
                  createDirectory(REALM_DB_DIR);
                  createDirectory(COMPOSE_HOME);
                  createDirectory(INIT_SCRIPT.getParentFile());
                  createDirectory(KOTLINC_HOME);
                  createDirectory(PLUGIN_HOME);
                  createDirectory(KOTLIN_LSP_HOME);
                  createDirectory(SERVER_CONFIG_DIR);
                  createDirectory(FORMAT_KOTLIN_KTFMT);
                  createFile(ANDROIDIDE);
                } finally {
                  Trace.endSection();
                }
              },
              PREPARATION_EXECUTOR);
      SECONDARY_PREPARATION = task;
      task.whenComplete(
          (unused, error) -> {
            if (error != null) {
              synchronized (Environment.class) {
                if (SECONDARY_PREPARATION == task) SECONDARY_PREPARATION = null;
              }
              LOG.error("Environment secondary preparation failed; it can be retried", error);
            }
          });
      return task;
    }
  }

  private static void createDirectory(File directory) {
    if (directory == null) return;
    if (!directory.mkdirs() && !directory.isDirectory()) {
      throw new IllegalStateException(
          "Unable to create environment directory: " + directory.getAbsolutePath());
    }
  }

  private static void createFile(File file) {
    if (file == null || file.isFile()) {
      return;
    }

    createDirectory(file.getParentFile());
    try {
      if (!file.createNewFile() && !file.isFile()) {
        throw new IllegalStateException(
            "Unable to create environment file: " + file.getAbsolutePath());
      }
    } catch (IOException error) {
      if (!file.isFile()) {
        throw new IllegalStateException(
            "Unable to create environment file: " + file.getAbsolutePath(), error);
      }
    }
  }

  private static void repairExecutable(File file) {
    if (file == null || !file.exists() || file.canExecute()) {
      return;
    }
    if (!file.setExecutable(true, false) && !file.canExecute()) {
      throw new IllegalStateException(
          "Unable to mark environment executable: " + file.getAbsolutePath());
    }
  }

  private static Context resolveContext() {
    final var app = BaseApplication.getBaseInstance();
    if (app == null) {
      throw new IllegalStateException("BaseApplication is not ready yet");
    }
    return app.getApplicationContext();
  }

  private static void ensureInitialized() {
    if (!INITIALIZED || ROOT == null) {
      synchronized (Environment.class) {
        if (!INITIALIZED || ROOT == null) {
          init(resolveContext());
        }
      }
    }
  }

  /**
   * @deprecated Directory preparation is asynchronous and owned by EnvironmentManager.
   * This compatibility method intentionally performs no filesystem I/O.
   */
  @Deprecated
  public static void initSecondaryDirs() {
    ensureInitialized();
    LOG.warn("initSecondaryDirs() no longer creates directories; use EnvironmentManager.");
  }

  /** @deprecated Call from an IO/worker context only; prefer EnvironmentManager preparation APIs. */
  @Deprecated
  @WorkerThread
  public static File mkdirIfNotExits(File in) {
    if (in != null && !in.exists()) {
      FileUtils.createOrExistsDir(in);
    }

    return in;
  }

  public static void setProjectDir(@NonNull File file) {
    ensureInitialized();
    PROJECTS_DIR = new File(file.getAbsolutePath());
    PATHS = new EnvironmentPaths(ROOT, PROJECTS_DIR);
    // 项目的 PROJECTS 环境变量由 putEnvironment() 在调用方显式构建；
    // 这里不再 setenv 到 native 进程（与 injectNativeEnvironment 移除保持一致）。
  }

  /**
   * Joins PATH fragments in first-seen order, removing empty entries and duplicate
   * path elements. Each argument may itself contain a path-list.
   */
  @NonNull
  public static String buildPath(String... paths) {
    final LinkedHashSet<String> entries = new LinkedHashSet<>();
    if (paths != null) {
      for (String path : paths) {
        if (path == null || path.isEmpty()) continue;
        for (String entry : path.split(":")) {
          if (entry != null && !entry.trim().isEmpty()) {
            entries.add(entry);
          }
        }
      }
    }
    final StringBuilder result = new StringBuilder();
    for (String entry : entries) {
      if (result.length() > 0) result.append(':');
      result.append(entry);
    }
    return result.toString();
  }

  /**
   * Merges shell-style KEY=VALUE assignments into an environment map.
   * Invalid variable names and malformed entries are ignored; values may contain '='.
   */
  public static void putAssignments(
      @NonNull Map<String, String> env,
      Iterable<String> assignments) {
    if (assignments == null) return;
    for (String assignment : assignments) {
      if (assignment == null) continue;
      final int separator = assignment.indexOf('=');
      if (separator <= 0) continue;
      final String name = assignment.substring(0, separator);
      if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) continue;
      env.put(name, assignment.substring(separator + 1));
    }
  }

  public static void putEnvironment(Map<String, String> env, boolean forFailsafe) {
    ensureInitialized();

    env.put("HOME", HOME.getAbsolutePath());
    env.put("PREFIX", PREFIX.getAbsolutePath());
    env.put("ANDROID_HOME", ANDROID_HOME.getAbsolutePath());
    env.put("ANDROID_NDK_HOME", ANDROID_NDK_HOME.getAbsolutePath());
    env.put("ANDROID_NDK_ROOT", ANDROID_NDK_HOME.getAbsolutePath());
    env.put("ANDROID_NDK", ANDROID_NDK_HOME.getAbsolutePath());
    env.put("NDK_HOME", NDK_HOME.getAbsolutePath());
    env.put("CMAKE_HOME", CMAKE_HOME.getAbsolutePath());
    env.put("CMAKE_ROOT", CMAKE_HOME.getAbsolutePath());
    env.put("PROTOC_HOME", PROTOC_BIN.getParent()); 
    env.put("KOTLINC_HOME", KOTLINC_HOME.getAbsolutePath());
    env.put("KOTLIN_LSP_HOME", KOTLIN_LSP_HOME.getAbsolutePath());
    env.put("ANDROID_SDK_ROOT", ANDROID_HOME.getAbsolutePath());
    env.put("ANDROID_USER_HOME", HOME.getAbsolutePath() + "/.android");
    env.put("JAVA_HOME", JAVA_HOME.getAbsolutePath());
    // Android-side canonical paths. RootFS sessions override SDKMAN_DIR with its
    // mounted guest path (/opt/zerostudio/sdkman) in MkSession.
    env.put("ANDROIDIDE_DEV_ENV_HOME", DEVELOPMENT_ENVIRONMENT_HOME.getAbsolutePath());
    env.put("ANDROIDIDE_SDKMAN_DIR", SDKMAN_DIR.getAbsolutePath());
    env.put("SDKMAN_DIR", SDKMAN_DIR.getAbsolutePath());
    env.put("SDKMAN_INIT_SCRIPT", SDKMAN_INIT_SCRIPT.getAbsolutePath());
    env.put("GRADLE_USER_HOME", GRADLE_USER_HOME.getAbsolutePath());
    env.put("SYSROOT", PREFIX.getAbsolutePath());
    env.put("PROJECTS", PROJECTS_DIR.getAbsolutePath());
    env.put("TMPDIR", TMP_DIR.getAbsolutePath());

    // Terminal's Android-side PRoot runtime directories are also canonicalized
    // here so terminal:app does not reconstruct PREFIX/bin/lib paths independently.
    final File terminalPrefix = ROOT.getParentFile();
    final File terminalBinDir = new File(terminalPrefix, "local/bin");
    final File terminalLibDir = new File(terminalPrefix, "local/lib");
    env.put("ANDROIDIDE_TERMINAL_PREFIX", terminalPrefix.getAbsolutePath());
    env.put("ANDROIDIDE_TERMINAL_BIN_DIR", terminalBinDir.getAbsolutePath());
    env.put("ANDROIDIDE_TERMINAL_LIB_DIR", terminalLibDir.getAbsolutePath());
    env.put("ANDROIDIDE_TERMINAL_LD_LIBRARY_PATH", terminalLibDir.getAbsolutePath());
    env.put("ANDROIDIDE_TERMINAL_INSTALLER_LD_LIBRARY_PATH",
        ROOT.getAbsolutePath() + ":" + terminalLibDir.getAbsolutePath());

    // Canonical PATH composition for every Android-hosted IDE process.
    // RootFS launchers append this toolchain segment to the guest's own system PATH.
    final String toolchainPath =
        terminalBinDir.getAbsolutePath() + ":" +
        BIN_DIR.getAbsolutePath() + ":" +
        new File(JAVA_HOME, "bin").getAbsolutePath() + ":" +
        new File(ANDROID_HOME, "cmdline-tools/latest/bin").getAbsolutePath() + ":" +
        new File(ANDROID_HOME, "platform-tools").getAbsolutePath() + ":" +
        CMAKE_BIN.getAbsolutePath() + ":" +
        PROTOC_BIN.getAbsolutePath() + ":" +
        new File(KOTLINC_HOME, "bin").getAbsolutePath() + ":" +
        new File(KOTLIN_LSP_HOME, "bin").getAbsolutePath();
    env.put("ANDROIDIDE_TOOLCHAIN_PATH", toolchainPath);
    env.put("ANDROIDIDE_GUEST_SYSTEM_PATH",
        "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
    final String hostPath = System.getenv("PATH");
    env.put("PATH", (hostPath == null || hostPath.isEmpty()
        ? "/system/bin:/system/xbin" : hostPath) + ":/sbin:" + toolchainPath);
    
    // LD_LIBRARY_PATH is crucial for binaries linked against libs in usr/lib
    env.put("LD_LIBRARY_PATH", LIB_DIR.getAbsolutePath() + ":" + 
                new File(JAVA_HOME, "lib").getAbsolutePath());
 
    // Export every initialized IDE path as an explicit process variable. Keep
    // AndroidIDE-prefixed aliases for HOME/PREFIX/TMPDIR so terminal RootFS
    // launchers can preserve host locations while restoring guest-native values.
    putFileEnvironment(env, "ANDROIDIDE_ROOT", ROOT);
    putFileEnvironment(env, "ANDROIDIDE_PREFIX", PREFIX);
    putFileEnvironment(env, "ANDROIDIDE_HOME_DIR", HOME);
    putFileEnvironment(env, "ANDROIDIDE_HOME", ANDROIDIDE_HOME);
    putFileEnvironment(env, "ANDROIDIDE_UI", ANDROIDIDE_UI);
    putFileEnvironment(env, "ANDROIDIDE_NDK_HOME", ANDROID_NDK_HOME);
    putFileEnvironment(env, "ANDROIDIDE_JAVA_HOME", JAVA_HOME);
    putFileEnvironment(env, "ANDROIDIDE_ANDROID_HOME", ANDROID_HOME);
    putFileEnvironment(env, "ANDROIDIDE_KOTLINC_HOME", KOTLINC_HOME);
    putFileEnvironment(env, "ANDROIDIDE_KOTLIN_LSP_HOME", KOTLIN_LSP_HOME);
    putFileEnvironment(env, "COMPOSE_HOME", COMPOSE_HOME);
    putFileEnvironment(env, "PLUGIN_HOME", PLUGIN_HOME);
    putFileEnvironment(env, "ANDROIDIDE_TMPDIR", TMP_DIR);
    putFileEnvironment(env, "ANDROIDIDE_BIN_DIR", BIN_DIR);
    putFileEnvironment(env, "ANDROIDIDE_LIB_DIR", LIB_DIR);
    putFileEnvironment(env, "PROJECTS_DIR", PROJECTS_DIR);
    putFileEnvironment(env, "REALM_DB_DIR", REALM_DB_DIR);
    putFileEnvironment(env, "MAVEN_REPOSITORY", MAVEN_REPOSITORY);
    putFileEnvironment(env, "PROJECTS_JAVA2KOTLIN_BAK", PROJETS_JAVA2KOTLIN_BAK);
    putFileEnvironment(env, "PROTOC_BIN", PROTOC_BIN);
    putFileEnvironment(env, "CMAKE_BIN", CMAKE_BIN);
    putFileEnvironment(env, "ANDROID_JAR", ANDROID_JAR);
    putFileEnvironment(env, "TOOLING_API_JAR", TOOLING_API_JAR);
    putFileEnvironment(env, "INIT_SCRIPT", INIT_SCRIPT);
    putFileEnvironment(env, "AAPT2", AAPT2);
    putFileEnvironment(env, "JAVA", JAVA);
    putFileEnvironment(env, "BASH_SHELL", BASH_SHELL);
    putFileEnvironment(env, "LOGIN_SHELL", LOGIN_SHELL);
    putFileEnvironment(env, "KOTLIN_LSP_LIBS_JAR_DIR", KOTLIN_LSP_LIBS_JAR_DIR);
    putFileEnvironment(env, "KOTLIN_LSP_LAUNCHER", KOTLIN_LSP_LAUNCHER);
    putFileEnvironment(env, "SERVERS_DIR", SERVERS_DIR);
    putFileEnvironment(env, "SERVERS_C_CPP_DIR", SERVERS_C_CPP_DIR);
    putFileEnvironment(env, "SERVERS_KOTLIN_DIR", SERVERS_KOTLIN_DIR);
    putFileEnvironment(env, "SERVER_CONFIG_DIR", SERVER_CONFIG_DIR);
    putFileEnvironment(env, "ANDROIDIDE_PROPERTIES", ANDROIDIDE);
    putFileEnvironment(env, "FORMAT_KOTLIN_KTFMT", FORMAT_KOTLIN_KTFMT);
    putFileEnvironment(env, "PLUGIN_API_JAR", new File(ANDROIDIDE_HOME, PLUGIN_API_JAR_RELATIVE_PATH));

    // Preserve original host-only paths when a guest needs to replace generic
    // HOME/TMPDIR/LD_LIBRARY_PATH with its own filesystem/runtime values.
    env.put("ANDROIDIDE_HOST_HOME", HOME.getAbsolutePath());
    env.put("ANDROIDIDE_HOST_TMPDIR", TMP_DIR.getAbsolutePath());
    env.put("ANDROIDIDE_HOST_LD_LIBRARY_PATH", LIB_DIR.getAbsolutePath() + ":" +
        new File(JAVA_HOME, "lib").getAbsolutePath());

    // add user envs for non-failsafe sessions
    if (!forFailsafe) {
      // No mirror select
      env.put("TERMUX_PKG_NO_MIRROR_SELECT", "true");
    }
  }

  private static void putFileEnvironment(Map<String, String> env, String key, File value) {
    if (value != null) {
      env.put(key, value.getAbsolutePath());
    }
  }

  @NonNull
  public static File getProjectsDir() {
    ensureInitialized();
    return PROJECTS_DIR;
  }

  /** Returns the immutable path snapshot. It performs no filesystem I/O. */
  @NonNull
  public static EnvironmentPaths getPaths() {
    ensureInitialized();
    return PATHS;
  }

  public static File getProjectCacheDir(File projectDir) {
    return new File(projectDir, ".androidide");
  }

  /** Performs a filesystem collision check; call only from an I/O/worker thread. */
  @WorkerThread
  @NonNull
  public static File createTempFile() {
    var file = newTempFile();
    while (file.exists()) {
      file = newTempFile();
    }

    return file;
  }

  @NonNull
  private static File newTempFile() {
    return new File(TMP_DIR, "temp_" + UUID.randomUUID().toString().replace('-', 'X'));
  }
}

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
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.blankj.utilcode.util.FileUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.Map;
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
  // INITIALIZED 必须是 volatile，因为 init() 会在多线程（主线程 + Termux 启动时的
  // Background Thread + Firebase Worker + ContentProvider）中并发触发。
  // synchronized + volatile + 双重检查共同保证 happens-before 与可见性。
  private static volatile boolean INITIALIZED = false;
  private static volatile EnvironmentPaths PATHS;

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
   * Initializes the environment paths and Java system properties used by the IDE and the
   * bundled build tools (gradle, java, cmake, etc.).
   *
   * <p>This method is idempotent and thread-safe: subsequent calls from any thread are O(1)
   * early-returns. {@code BaseApplication.onCreate()} is the canonical entry point and is
   * expected to call this once during process startup. Some early initialization paths
   * (e.g. {@code IDEDocumentsProvider} or test rules) may call it explicitly before
   * {@code Application.onCreate()}.
   *
   * <p><b>Thread-safety:</b> double-checked locking on {@link #INITIALIZED}.
   *
   * @param context Application context
   */
  public static void init(Context context) {
    if (INITIALIZED && ROOT != null) {
      return;
    }
    synchronized (Environment.class) {
      if (INITIALIZED && ROOT != null) {
        return;
      }
      // Resolve an immutable path snapshot only. Directory creation and filesystem
      // validation belong to EnvironmentManager on Dispatchers.IO.
      ROOT = new File(context.getApplicationInfo().dataDir, "files");
      PROJECTS_DIR = new File(FileUtil.getExternalStorageDir(), PROJECTS_FOLDER);
      PATHS = new EnvironmentPaths(ROOT, PROJECTS_DIR);
      PREFIX = PATHS.prefix;
      HOME = PATHS.home;
      ANDROIDIDE_HOME = PATHS.androidIdeHome;
      TMP_DIR = PATHS.tmpDir;
      BIN_DIR = PATHS.binDir;
      LIB_DIR = PATHS.libDir;
      PROJETS_JAVA2KOTLIN_BAK = new File(PROJECTS_FOLDER, ".j2k_bak");
      ANDROID_JAR = PATHS.androidJar;
      TOOLING_API_JAR = PATHS.toolingApiJar;
      AAPT2 = PATHS.aapt2;
      ANDROIDIDE_UI = PATHS.androidIdeUi;
      REALM_DB_DIR = PATHS.realmDbDir;
      COMPOSE_HOME = PATHS.composeHome;

      INIT_SCRIPT = PATHS.initScript;
      GRADLE_USER_HOME = PATHS.gradleUserHome;
      MAVEN_REPOSITORY = PATHS.mavenRepository;


       File java17Home = new File(PREFIX, "lib/jvm/java-17-openjdk");
       File java21Home = new File(PREFIX, "lib/jvm/java-21-openjdk");


      ANDROID_HOME = PATHS.androidHome;

      // 交叉编译变量环境
      ANDROID_NDK_HOME = PATHS.androidNdkHome;
      NDK_HOME = ANDROID_NDK_HOME;
      CMAKE_HOME = PATHS.cmakeHome;
      CMAKE_BIN = PATHS.cmakeBin;
      // Protobuf (protoc) 路径
      PROTOC_BIN = PATHS.protocBin;


      KOTLINC_HOME = PATHS.kotlincHome;

      //plugin
      PLUGIN_HOME = PATHS.pluginHome;

      KOTLIN_LSP_HOME = PATHS.kotlinLspHome;
      KOTLIN_LSP_LAUNCHER = PATHS.kotlinLspLauncher;
      KOTLIN_LSP_LIBS_JAR_DIR = PATHS.kotlinLspLibsJarDir;
      SERVERS_KOTLIN_DIR = KOTLIN_LSP_HOME;
      SERVER_CONFIG_DIR = PATHS.serverConfigDir;
      //格式化插件
      FORMAT_KOTLIN_KTFMT = PATHS.ktfmtHome;

      JAVA_HOME = PATHS.javaHome;
      ANDROIDIDE = PATHS.androidIdeProperties;

           // SHELL_KOTLIN_LSP = new File(KOTLIN_LSP_HOME, "bin/kotlin-language-server");
      JAVA = PATHS.javaBinary;
      BASH_SHELL = PATHS.bashShell;
      LOGIN_SHELL = PATHS.loginShell;

      // Executable-bit repair is intentionally deferred to asynchronous capability
      // preparation. Environment.init() must remain path-only and safe during startup.

      // 设置 Java System Properties (供 JVM 内部使用)
      System.setProperty("user.home", HOME.getAbsolutePath());
      System.setProperty("android.home", ANDROID_HOME.getAbsolutePath());
      System.setProperty("ANDROID_HOME", ANDROID_HOME.getAbsolutePath());
      System.setProperty("ANDROID_NDK", ANDROID_NDK_HOME.getAbsolutePath());
      System.setProperty("ANDROID_NDK_ROOT", ANDROID_NDK_HOME.getAbsolutePath());
      System.setProperty("ANDROID_NDK_HOME", ANDROID_NDK_HOME.getAbsolutePath());
      System.setProperty("NDK_HOME", ANDROID_NDK_HOME.getAbsolutePath());
      System.setProperty("cmake.dir", CMAKE_HOME.getAbsolutePath());
      System.setProperty("CMAKE_HOME", CMAKE_HOME.getAbsolutePath());
      // 如果使用了 Proto 插件，有时需要指定 protoc 路径
      System.setProperty("protoc", new File(PROTOC_BIN, "protoc").getAbsolutePath());
      System.setProperty("gradle.user.home", GRADLE_USER_HOME.getAbsolutePath());
      System.setProperty("kotlin.home", KOTLINC_HOME.getAbsolutePath());
      System.setProperty("kotlin.lsp.home", KOTLIN_LSP_HOME.getAbsolutePath());
      System.setProperty("java.io.tmpdir", TMP_DIR.getAbsolutePath());

      // 关键：在释放 synchronized 锁之前置位 INITIALIZED。
      // 任何并发调用的 ensureInitialized() / putEnvironment() 等都会看到 INITIALIZED == true，
      // 立即短路返回，避免重复执行 init() 体内的 setProperty / mkdir / setExecutable 等
      // 副作用。彻底消除了 1.5-4s 冷启动黑屏的根因（曾经的 inject 递归链）。
      INITIALIZED = true;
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

  public static void putEnvironment(Map<String, String> env, boolean forFailsafe) {
    ensureInitialized();

    env.put("HOME", HOME.getAbsolutePath());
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
    env.put("GRADLE_USER_HOME", GRADLE_USER_HOME.getAbsolutePath());
    env.put("SYSROOT", PREFIX.getAbsolutePath());
    env.put("PROJECTS", PROJECTS_DIR.getAbsolutePath());
    env.put("TMPDIR", TMP_DIR.getAbsolutePath());
    
    // LD_LIBRARY_PATH is crucial for binaries linked against libs in usr/lib
    env.put("LD_LIBRARY_PATH", LIB_DIR.getAbsolutePath() + ":" + 
                new File(JAVA_HOME, "lib").getAbsolutePath());
 
    // add user envs for non-failsafe sessions
    if (!forFailsafe) {
      // No mirror select
      env.put("TERMUX_PKG_NO_MIRROR_SELECT", "true");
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

  @NonNull
  @WorkerThread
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

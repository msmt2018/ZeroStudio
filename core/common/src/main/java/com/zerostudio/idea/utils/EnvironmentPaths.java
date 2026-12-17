/*
 * This file is part of AndroidIDE.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.utils;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.File;

/**
 * Immutable snapshot of the IDE filesystem layout.
 *
 * <p>Construction resolves path values only. It never creates directories, scans storage,
 * checks permissions, reads metadata or changes file attributes.
 */
public final class EnvironmentPaths {
  @NonNull public final File root;
  @NonNull public final File prefix;
  @NonNull public final File home;
  @NonNull public final File androidIdeHome;
  @NonNull public final File tmpDir;
  @NonNull public final File binDir;
  @NonNull public final File libDir;
  @NonNull public final File androidJar;
  @NonNull public final File toolingApiJar;
  @NonNull public final File aapt2;
  @NonNull public final File androidIdeUi;
  @NonNull public final File realmDbDir;
  @NonNull public final File composeHome;
  @NonNull public final File initScript;
  @NonNull public final File gradleUserHome;
  @NonNull public final File mavenRepository;
  @NonNull public final File androidHome;
  @NonNull public final File androidNdkHome;
  @NonNull public final File cmakeHome;
  @NonNull public final File cmakeBin;
  @NonNull public final File protocBin;
  @NonNull public final File kotlincHome;
  @NonNull public final File pluginHome;
  @NonNull public final File kotlinLspHome;
  @NonNull public final File kotlinLspLauncher;
  @NonNull public final File kotlinLspLibsJarDir;
  @NonNull public final File serverConfigDir;
  @NonNull public final File ktfmtHome;
  @NonNull public final File androidIdeProperties;
  @NonNull public final File javaHome;
  @NonNull public final File javaBinary;
  @NonNull public final File bashShell;
  @NonNull public final File loginShell;
  @Nullable public final File projectsDir;

  public EnvironmentPaths(@NonNull File root, @Nullable File projectsDir) {
    this.root = root;
    this.prefix = new File(root, "usr");
    this.home = new File(root, "home");
    this.androidIdeHome = new File(home, ".androidide");
    this.tmpDir = new File(prefix, "tmp");
    this.binDir = new File(prefix, "bin");
    this.libDir = new File(prefix, "lib");
    this.androidJar = new File(androidIdeHome, "android.jar");
    this.toolingApiJar = new File(new File(androidIdeHome, "tooling-api"), "tooling-api-all.jar");
    this.aapt2 = new File(androidIdeHome, "aapt2");
    this.androidIdeUi = new File(androidIdeHome, "ui");
    this.realmDbDir = new File(root, "realm-dbs");
    this.composeHome = new File(androidIdeHome, "compose");
    this.initScript = new File(new File(androidIdeHome, "init"), "init.gradle");
    this.gradleUserHome = new File(home, ".gradle");
    this.mavenRepository = new File(home, ".m2");
    this.androidHome = new File(home, "android-sdk");
    this.androidNdkHome = new File(androidHome, "ndk");
    this.cmakeHome = new File(androidHome, "cmake");
    this.cmakeBin = new File(cmakeHome, "bin");
    this.protocBin = binDir;
    this.kotlincHome = new File(home, ".kotlinc");
    this.pluginHome = new File(androidIdeHome, "plugin");
    File idePluginDir = new File(androidIdeHome, "ideplugin");
    this.kotlinLspHome = new File(idePluginDir, "kotlinLanguageServices");
    this.kotlinLspLauncher = new File(kotlinLspHome, "bin/kotlin-language-server");
    this.kotlinLspLibsJarDir = new File(kotlinLspHome, "lib");
    this.serverConfigDir = new File(home, ".config/kotlin-language-server");
    this.ktfmtHome = new File(idePluginDir, "ktfmt");
    this.androidIdeProperties = new File(prefix, "share/AndroidIDE.properties");
    this.javaHome = new File(prefix, "opt/openjdk");
    this.javaBinary = new File(javaHome, "bin/java");
    this.bashShell = new File(binDir, "bash");
    this.loginShell = new File(binDir, "login");
    this.projectsDir = projectsDir;
  }

  @NonNull
  public static EnvironmentPaths from(@NonNull Context context) {
    Context appContext = context.getApplicationContext();
    return new EnvironmentPaths(new File(appContext.getApplicationInfo().dataDir, "files"), null);
  }

  /** Returns a new snapshot with an explicitly selected projects directory. */
  @NonNull
  public EnvironmentPaths withProjectsDirectory(@NonNull File directory) {
    return new EnvironmentPaths(root, directory);
  }
}

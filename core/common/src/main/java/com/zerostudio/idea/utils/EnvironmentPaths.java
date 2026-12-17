/*
 * This file is part of ZeroStudio.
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
 * <p>Constructing this object only resolves path values. It never creates directories,
 * scans storage, checks permissions, or changes file metadata.
 */
public final class EnvironmentPaths {
  @NonNull public final File root;
  @NonNull public final File prefix;
  @NonNull public final File home;
  @NonNull public final File androidIdeHome;
  @NonNull public final File tmpDir;
  @NonNull public final File binDir;
  @NonNull public final File libDir;
  @NonNull public final File androidHome;
  @NonNull public final File ndkHome;
  @NonNull public final File cmakeHome;
  @NonNull public final File protocBin;
  @NonNull public final File javaHome;
  @Nullable public final File projectsDir;

  public EnvironmentPaths(
      @NonNull File root,
      @Nullable File projectsDir) {
    this.root = root;
    this.prefix = new File(root, "usr");
    this.home = new File(root, "home");
    this.androidIdeHome = new File(home, ".androidide");
    this.tmpDir = new File(prefix, "tmp");
    this.binDir = new File(prefix, "bin");
    this.libDir = new File(prefix, "lib");
    this.androidHome = new File(home, "android-sdk");
    this.ndkHome = new File(androidHome, "ndk");
    this.cmakeHome = new File(androidHome, "cmake");
    this.protocBin = binDir;
    this.javaHome = new File(prefix, "opt/openjdk");
    this.projectsDir = projectsDir;
  }

  @NonNull
  public static EnvironmentPaths from(@NonNull Context context) {
    return new EnvironmentPaths(context.getApplicationContext().getFilesDir(), null);
  }

  /** Returns a new snapshot with an explicitly selected projects directory. */
  @NonNull
  public EnvironmentPaths withProjectsDirectory(@NonNull File directory) {
    return new EnvironmentPaths(root, directory);
  }
}

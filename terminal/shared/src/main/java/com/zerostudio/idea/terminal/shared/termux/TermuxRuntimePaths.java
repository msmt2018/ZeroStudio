/*
 * Runtime-owned Termux-compatible paths.
 *
 * Package identity and filesystem layout are deliberately separate: the embedded
 * Termux runtime lives inside the host application's private files directory.
 */
package com.zerostudio.idea.terminal.shared.termux;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

/** Resolves embedded Termux paths from the installed application Context. */
public final class TermuxRuntimePaths {

    @Nullable
    private static volatile Context applicationContext;

    private TermuxRuntimePaths() {
        throw new AssertionError("No instances");
    }

    public static void initialize(@NonNull Context context) {
        applicationContext = context.getApplicationContext();
    }

    public static boolean isInitialized() {
        return applicationContext != null;
    }

    @NonNull
    public static File getFilesDirectory(@NonNull Context context) {
        return context.getApplicationContext().getFilesDir();
    }

    @NonNull
    public static File getPrefixDirectory(@NonNull Context context) {
        return new File(getFilesDirectory(context), "usr");
    }

    @NonNull
    public static File getHomeDirectory(@NonNull Context context) {
        return new File(getFilesDirectory(context), "home");
    }

    @NonNull
    public static File getStagingPrefixDirectory(@NonNull Context context) {
        return new File(getFilesDirectory(context), "usr-staging");
    }

    public static boolean isHostApplicationContext(@NonNull Context context) {
        return isInitialized()
            && context.getApplicationContext().getPackageName().equals(getHostPackageName());
    }

    @NonNull
    public static String getDataDirPath(@NonNull Context context) {
        return context.getApplicationContext().getApplicationInfo().dataDir;
    }

    @NonNull
    public static String getHostPackageName(@NonNull Context context) {
        return context.getApplicationContext().getPackageName();
    }

    @NonNull
    public static String getHostPackageName() {
        return requireContext().getPackageName();
    }

    @NonNull
    public static String getFilesDirPath(@NonNull Context context) {
        return getFilesDirectory(context).getAbsolutePath();
    }

    @NonNull
    public static String getPrefixDirPath(@NonNull Context context) {
        return getPrefixDirectory(context).getAbsolutePath();
    }

    @NonNull
    public static String getHomeDirPath(@NonNull Context context) {
        return getHomeDirectory(context).getAbsolutePath();
    }

    @NonNull
    public static String getStagingPrefixDirPath(@NonNull Context context) {
        return getStagingPrefixDirectory(context).getAbsolutePath();
    }

    @NonNull
    public static String getFilesDirPath() {
        return requireContext().getFilesDir().getAbsolutePath();
    }

    @NonNull
    public static String getPrefixDirPath() {
        return getPrefixDirPath(requireContext());
    }

    @NonNull
    public static String getHomeDirPath() {
        return getHomeDirPath(requireContext());
    }

    @NonNull
    public static String getStagingPrefixDirPath() {
        return getStagingPrefixDirPath(requireContext());
    }

    @NonNull
    public static String getTmpDirPath(@NonNull Context context) {
        return new File(getPrefixDirPath(context), "tmp").getAbsolutePath();
    }

    @NonNull
    public static String getBinDirPath(@NonNull Context context) {
        return new File(getPrefixDirPath(context), "bin").getAbsolutePath();
    }

    @NonNull
    public static String getLibDirPath(@NonNull Context context) {
        return new File(getPrefixDirPath(context), "lib").getAbsolutePath();
    }

    @NonNull
    public static String getTmpDirPath() {
        return getTmpDirPath(requireContext());
    }

    @NonNull
    public static String getBinDirPath() {
        return getBinDirPath(requireContext());
    }

    @NonNull
    public static String getLibDirPath() {
        return getLibDirPath(requireContext());
    }

    @NonNull
    private static Context requireContext() {
        Context context = applicationContext;
        if (context == null) {
            throw new IllegalStateException(
                "TermuxRuntimePaths.initialize(applicationContext) must run before resolving process paths"
            );
        }
        return context;
    }
}

package com.zerostudio.idea.terminal.shared.termux.shell.command.environment;

import android.content.Context;

import androidx.annotation.NonNull;

import com.zerostudio.idea.terminal.shared.errors.Error;
import com.zerostudio.idea.terminal.shared.file.FileUtils;
import com.zerostudio.idea.terminal.shared.logger.Logger;
import com.zerostudio.idea.terminal.shared.shell.command.ExecutionCommand;
import com.zerostudio.idea.terminal.shared.shell.command.environment.AndroidShellEnvironment;
import com.zerostudio.idea.terminal.shared.shell.command.environment.ShellEnvironmentUtils;
import com.zerostudio.idea.terminal.shared.shell.command.environment.ShellCommandShellEnvironment;
import com.zerostudio.idea.terminal.shared.termux.TermuxBootstrap;
import com.zerostudio.idea.terminal.shared.termux.TermuxConstants;
import com.zerostudio.idea.terminal.shared.termux.TermuxRuntimePaths;
import com.zerostudio.idea.terminal.shared.termux.shell.TermuxShellUtils;

import java.nio.charset.Charset;
import java.util.HashMap;

/**
 * Environment for Termux.
 */
public class TermuxShellEnvironment extends AndroidShellEnvironment {

    private static final String LOG_TAG = "TermuxShellEnvironment";

    /** Environment variable for the termux {@link TermuxConstants#TERMUX_PREFIX_DIR_PATH}. */
    public static final String ENV_PREFIX = "PREFIX";

    public TermuxShellEnvironment() {
        super();
        shellCommandShellEnvironment = new TermuxShellCommandShellEnvironment();
    }


    /** Init {@link TermuxShellEnvironment} constants and caches. */
    public synchronized static void init(@NonNull Context currentPackageContext) {
        TermuxAppShellEnvironment.setTermuxAppEnvironment(currentPackageContext);
    }

    /** Init {@link TermuxShellEnvironment} constants and caches. */
    public synchronized static void writeEnvironmentToFile(@NonNull Context currentPackageContext) {
        HashMap<String, String> environmentMap = new TermuxShellEnvironment().getEnvironment(currentPackageContext, false);
        String environmentString = ShellEnvironmentUtils.convertEnvironmentToDotEnvFile(environmentMap);

        // Write environment string to temp file and then move to final location since otherwise
        // writing may happen while file is being sourced/read
        Error error = FileUtils.writeTextToFile("termux.env.tmp", TermuxConstants.TERMUX_ENV_TEMP_FILE_PATH,
            Charset.defaultCharset(), environmentString, false);
        if (error != null) {
            Logger.logErrorExtended(LOG_TAG, error.toString());
            return;
        }

        error = FileUtils.moveRegularFile("termux.env.tmp", TermuxConstants.TERMUX_ENV_TEMP_FILE_PATH, TermuxConstants.TERMUX_ENV_FILE_PATH, true);
        if (error != null) {
            Logger.logErrorExtended(LOG_TAG, error.toString());
        }
    }

    /** Get shell environment for Termux. */
    @NonNull
    @Override
    public HashMap<String, String> getEnvironment(@NonNull Context currentPackageContext, boolean isFailSafe) {

        // Termux environment builds upon the Android environment
        HashMap<String, String> environment = super.getEnvironment(currentPackageContext, isFailSafe);

        HashMap<String, String> termuxAppEnvironment = TermuxAppShellEnvironment.getEnvironment(currentPackageContext);
        if (termuxAppEnvironment != null)
            environment.putAll(termuxAppEnvironment);

        HashMap<String, String> termuxApiAppEnvironment = TermuxAPIShellEnvironment.getEnvironment(currentPackageContext);
        if (termuxApiAppEnvironment != null)
            environment.putAll(termuxApiAppEnvironment);

        environment.put(ENV_HOME, TermuxRuntimePaths.getHomeDirPath(currentPackageContext));
        environment.put(ENV_PREFIX, TermuxRuntimePaths.getPrefixDirPath(currentPackageContext));

        // If failsafe is not enabled, then we keep default PATH and TMPDIR so that system binaries can be used
        if (!isFailSafe) {
            environment.put(ENV_TMPDIR, TermuxRuntimePaths.getTmpDirPath(currentPackageContext));
            if (TermuxBootstrap.isAppPackageVariantAPTAndroid5()) {
                // Termux in android 5/6 era shipped busybox binaries in applets directory
                environment.put(ENV_PATH, TermuxRuntimePaths.getBinDirPath(currentPackageContext) + ":" + TermuxRuntimePaths.getBinDirPath(currentPackageContext) + "/applets");
                environment.put(ENV_LD_LIBRARY_PATH, TermuxRuntimePaths.getLibDirPath(currentPackageContext));
            } else {
                // Termux binaries on Android 7+ rely on DT_RUNPATH, so LD_LIBRARY_PATH should be unset by default
                environment.put(ENV_PATH, TermuxRuntimePaths.getBinDirPath(currentPackageContext));
                environment.remove(ENV_LD_LIBRARY_PATH);
            }
        }

        return environment;
    }


    @NonNull
    @Override
    public String getDefaultWorkingDirectoryPath() {
        return TermuxRuntimePaths.getHomeDirPath();
    }

    @NonNull
    @Override
    public String getDefaultBinPath() {
        return TermuxRuntimePaths.getBinDirPath();
    }

    @NonNull
    @Override
    public String[] setupShellCommandArguments(@NonNull String executable, String[] arguments) {
        return TermuxShellUtils.setupShellCommandArguments(executable, arguments);
    }

}

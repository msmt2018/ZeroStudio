package com.zerostudio.idea.utils;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Regression tests for the non-blocking Environment preparation pipeline. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class EnvironmentPreparationTest {

  @Test
  public void basePreparationCreatesRequiredDirectoriesOffTheCallerPath() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    // init publishes path metadata only; this feature explicitly requests the worker pipeline
    // instead of doing mkdirs/stat/chmod inline.
    CompletableFuture<Void> preparation = Environment.prepareBaseDirectoriesAsync();
    preparation.get(10, TimeUnit.SECONDS);

    assertThat(Environment.PREFIX.isDirectory()).isTrue();
    assertThat(Environment.HOME.isDirectory()).isTrue();
    assertThat(Environment.ANDROIDIDE_HOME.isDirectory()).isTrue();
    assertThat(Environment.TMP_DIR.isDirectory()).isTrue();
    assertThat(Environment.BIN_DIR.isDirectory()).isTrue();
    assertThat(Environment.LIB_DIR.isDirectory()).isTrue();
  }

  @Test
  public void concurrentRequestsShareTheSamePreparationTask() {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    CompletableFuture<Void> first = Environment.prepareDirectoriesAsync();
    CompletableFuture<Void> second = Environment.prepareDirectoriesAsync();

    assertThat(second).isSameInstanceAs(first);
  }


  @Test
  public void projectsDirectoryIsCreatedOnlyWhenProjectStorageIsRequested() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    File isolatedProjectsDir =
        new File(Environment.ROOT, "projects-lazy-" + java.util.UUID.randomUUID());
    Environment.setProjectDir(isolatedProjectsDir);

    Environment.prepareDirectoriesAsync().get(10, TimeUnit.SECONDS);
    assertThat(isolatedProjectsDir.exists()).isFalse();

    Environment.ensureProjectsDirectoryAsync().get(10, TimeUnit.SECONDS);
    assertThat(isolatedProjectsDir.isDirectory()).isTrue();
  }

  @Test
  public void secondaryPreparationWaitsForBaseAndCreatesFeatureDirectories() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    Environment.prepareSecondaryDirectoriesAsync().get(10, TimeUnit.SECONDS);

    assertThat(Environment.ANDROIDIDE_UI.isDirectory()).isTrue();
    assertThat(Environment.REALM_DB_DIR.isDirectory()).isTrue();
    assertThat(Environment.COMPOSE_HOME.isDirectory()).isTrue();
    assertThat(Environment.KOTLINC_HOME.isDirectory()).isTrue();
    assertThat(Environment.PLUGIN_HOME.isDirectory()).isTrue();
    assertThat(Environment.KOTLIN_LSP_HOME.isDirectory()).isTrue();
    assertThat(Environment.SERVER_CONFIG_DIR.isDirectory()).isTrue();
  }
}

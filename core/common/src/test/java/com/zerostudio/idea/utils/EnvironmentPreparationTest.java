package com.zerostudio.idea.utils;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Regression tests for the non-blocking Environment preparation pipeline. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class EnvironmentPreparationTest {

  @Test
  public void initOnlyPublishesPathsWithoutCreatingDirectories() {
    Context context = RuntimeEnvironment.getApplication();
    java.io.File root = context.getFilesDir();
    deleteRecursively(new java.io.File(root, "usr"));
    deleteRecursively(new java.io.File(root, "home"));

    Environment.init(context);

    assertThat(Environment.PREFIX).isNotNull();
    assertThat(Environment.HOME).isNotNull();
    assertThat(Environment.PREFIX.exists()).isFalse();
    assertThat(Environment.HOME.exists()).isFalse();
  }

  private static void deleteRecursively(java.io.File file) {
    java.io.File[] children = file.listFiles();
    if (children != null) {
      for (java.io.File child : children) deleteRecursively(child);
    }
    file.delete();
  }

  @Test
  public void basePreparationCreatesRequiredDirectoriesOffTheCallerPath() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    // init publishes path metadata and schedules work; callers can obtain the shared future
    // instead of doing mkdirs/stat/chmod inline.
    CompletableFuture<Void> preparation = Environment.prepareBaseDirectoriesAsync();
    preparation.get(10, TimeUnit.SECONDS);

    assertThat(Environment.PREFIX.isDirectory()).isTrue();
    assertThat(Environment.HOME.isDirectory()).isTrue();
    assertThat(Environment.ANDROIDIDE_HOME.isDirectory()).isTrue();
    assertThat(Environment.TMP_DIR.isDirectory()).isTrue();
    assertThat(Environment.BIN_DIR.isDirectory()).isTrue();
    assertThat(Environment.LIB_DIR.isDirectory()).isTrue();
    assertThat(Environment.PROJECTS_DIR.isDirectory()).isTrue();
  }

  @Test
  public void concurrentRequestsShareTheSamePreparationTask() {
    Context context = RuntimeEnvironment.getApplication();
    Environment.init(context);

    CompletableFuture<Void> first = Environment.prepareBaseDirectoriesAsync();
    CompletableFuture<Void> second = Environment.prepareBaseDirectoriesAsync();

    assertThat(second).isSameInstanceAs(first);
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

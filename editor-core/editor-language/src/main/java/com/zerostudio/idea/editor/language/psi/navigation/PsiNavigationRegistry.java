package com.zerostudio.idea.editor.language.psi.navigation;

import com.intellij.openapi.project.Project;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Explicit project navigation wiring; no IDE navigation service lookup. */
public final class PsiNavigationRegistry {
  private static final ConcurrentMap<String, PsiNavigationDispatcher> DISPATCHERS =
      new ConcurrentHashMap<>();

  private PsiNavigationRegistry() {
  }

  public static Registration register(Project project, PsiNavigationDispatcher dispatcher) {
    Objects.requireNonNull(project, "project");
    Objects.requireNonNull(dispatcher, "dispatcher");
    if (project.isDisposed()) throw new IllegalStateException("Project is disposed");
    String id = project.getProjectId();
    if (DISPATCHERS.putIfAbsent(id, dispatcher) != null) {
      throw new IllegalStateException("Navigation dispatcher already registered for project " + id);
    }
    return new Registration(() -> DISPATCHERS.remove(id, dispatcher));
  }

  public static PsiNavigationDispatcher require(Project project) {
    Objects.requireNonNull(project, "project");
    PsiNavigationDispatcher dispatcher = DISPATCHERS.get(project.getProjectId());
    if (dispatcher == null) {
      throw new IllegalStateException(
          "No ZeroStudio navigation dispatcher registered for project " + project.getProjectId());
    }
    return dispatcher;
  }

  public static final class Registration implements AutoCloseable {
    private final Runnable remove;
    private volatile boolean closed;
    private Registration(Runnable remove) {
      this.remove = remove;
    }
    @Override public synchronized void close() {
      if (closed) return;
      closed = true;
      remove.run();
    }
  }
}

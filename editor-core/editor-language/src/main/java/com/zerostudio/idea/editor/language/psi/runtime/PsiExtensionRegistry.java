package com.zerostudio.idea.editor.language.psi.runtime;

import com.intellij.openapi.project.Project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Explicit, typed extension registry for the ZeroStudio PSI runtime.
 *
 * <p>Registrations are immutable snapshots for readers, ordered by descending
 * priority and then registration sequence. Project registrations are isolated
 * by stable project ID. There is no plugin XML loader or IntelliJ extension
 * point/service-container dependency.</p>
 */
public final class PsiExtensionRegistry {
  private static final PsiExtensionRegistry GLOBAL = new PsiExtensionRegistry();

  private final AtomicLong sequence = new AtomicLong();
  private final ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Entry>> global =
      new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Entry>>>
      projects = new ConcurrentHashMap<>();

  public static PsiExtensionRegistry global() {
    return GLOBAL;
  }

  public <T> Registration registerGlobal(Class<T> extensionType, T extension) {
    return registerGlobal(extensionType, extension, 0);
  }

  public <T> Registration registerGlobal(Class<T> extensionType, T extension, int priority) {
    return registerInto(global, extensionType, extension, priority);
  }

  public <T> Registration registerProject(
      Project project, Class<T> extensionType, T extension, int priority) {
    Objects.requireNonNull(project, "project");
    if (project.isDisposed()) throw new IllegalStateException("Project is disposed");
    ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Entry>> scoped =
        projects.computeIfAbsent(project.getProjectId(), ignored -> new ConcurrentHashMap<>());
    return registerInto(scoped, extensionType, extension, priority);
  }

  private <T> Registration registerInto(
      ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Entry>> owner,
      Class<T> extensionType,
      T extension,
      int priority) {
    Objects.requireNonNull(extensionType, "extensionType");
    Objects.requireNonNull(extension, "extension");
    if (!extensionType.isInstance(extension)) {
      throw new IllegalArgumentException("Extension does not implement " + extensionType.getName());
    }
    Entry entry = new Entry(extension, priority, sequence.getAndIncrement());
    CopyOnWriteArrayList<Entry> entries =
        owner.computeIfAbsent(extensionType, ignored -> new CopyOnWriteArrayList<>());
    entries.add(entry);
    return new Registration(() -> {
      entries.remove(entry);
      if (entries.isEmpty()) owner.remove(extensionType, entries);
    });
  }

  public <T> List<T> extensions(Class<T> extensionType) {
    return extensions(extensionType, null);
  }

  public <T> List<T> extensions(Class<T> extensionType, Project project) {
    Objects.requireNonNull(extensionType, "extensionType");
    List<Entry> snapshot = new ArrayList<>();
    CopyOnWriteArrayList<Entry> globalEntries = global.get(extensionType);
    if (globalEntries != null) snapshot.addAll(globalEntries);
    if (project != null && !project.isDisposed()) {
      ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Entry>> scoped =
          projects.get(project.getProjectId());
      if (scoped != null) {
        CopyOnWriteArrayList<Entry> projectEntries = scoped.get(extensionType);
        if (projectEntries != null) snapshot.addAll(projectEntries);
      }
    }
    snapshot.sort(Comparator.comparingInt((Entry entry) -> entry.priority).reversed()
        .thenComparingLong(entry -> entry.sequence));
    List<T> result = new ArrayList<>(snapshot.size());
    for (Entry entry : snapshot) result.add(extensionType.cast(entry.extension));
    return Collections.unmodifiableList(result);
  }

  public <T> Registration registerGlobal(Class<T> type, T extension, String ignoredCompatibilityId) {
    Objects.requireNonNull(ignoredCompatibilityId, "compatibilityId");
    return registerGlobal(type, extension);
  }

  private static final class Entry {
    private final Object extension;
    private final int priority;
    private final long sequence;

    private Entry(Object extension, int priority, long sequence) {
      this.extension = extension;
      this.priority = priority;
      this.sequence = sequence;
    }
  }

  public static final class Registration implements AutoCloseable {
    private final Runnable unregister;
    private final AtomicBoolean closed = new AtomicBoolean();

    private Registration(Runnable unregister) {
      this.unregister = unregister;
    }

    @Override
    public void close() {
      if (closed.compareAndSet(false, true)) unregister.run();
    }

    public boolean isClosed() {
      return closed.get();
    }
  }
}

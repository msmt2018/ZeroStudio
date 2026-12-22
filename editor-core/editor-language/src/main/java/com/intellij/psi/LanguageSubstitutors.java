package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.zerostudio.idea.editor.language.psi.runtime.LanguageSubstitutionStateStore;
import com.zerostudio.idea.editor.language.psi.runtime.ReparseScheduler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ordered language substitution coordinator. It has no application singleton,
 * project service lookup, VFS mutation API, or IDE invokeLater dependency.
 * Persistence and background parsing are injected ZeroStudio capabilities.
 */
public final class LanguageSubstitutors {
  public static final String EP_NAME = "zerostudio.psi.languageSubstitutor";

  private final ConcurrentHashMap<String, CopyOnWriteArrayList<Entry>> entries =
      new ConcurrentHashMap<>();
  private final AtomicLong sequence = new AtomicLong();
  private final LanguageSubstitutionStateStore stateStore;
  private final ReparseScheduler reparseScheduler;

  public LanguageSubstitutors(
      LanguageSubstitutionStateStore stateStore, ReparseScheduler reparseScheduler) {
    this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
    this.reparseScheduler = Objects.requireNonNull(reparseScheduler, "reparseScheduler");
  }

  public Registration register(
      Language originalLanguage, LanguageSubstitutor substitutor, int priority) {
    Objects.requireNonNull(originalLanguage, "originalLanguage");
    Objects.requireNonNull(substitutor, "substitutor");
    Entry entry = new Entry(substitutor, priority, sequence.getAndIncrement());
    CopyOnWriteArrayList<Entry> list =
        entries.computeIfAbsent(originalLanguage.getID(), ignored -> new CopyOnWriteArrayList<>());
    list.add(entry);
    return new Registration(() -> {
      list.remove(entry);
      if (list.isEmpty()) entries.remove(originalLanguage.getID(), list);
    });
  }

  public Language substituteLanguage(
      Language originalLanguage, VirtualFile file, Project project) {
    Objects.requireNonNull(originalLanguage, "originalLanguage");
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(project, "project");
    if (project.isDisposed()) throw new IllegalStateException("Project is disposed");
    if (!file.isValid()) throw new IllegalArgumentException("Cannot substitute language for an invalid file");

    String previousId = stateStore.getLanguageId(project, file);
    Language previousLanguage = previousId == null
        ? originalLanguage
        : Language.findLanguageByID(previousId);
    if (previousLanguage == null) previousLanguage = originalLanguage;

    List<Entry> candidates = new ArrayList<>(
        entries.getOrDefault(originalLanguage.getID(), new CopyOnWriteArrayList<>()));
    candidates.sort(Comparator.comparingInt((Entry entry) -> entry.priority).reversed()
        .thenComparingLong(entry -> entry.sequence));

    for (Entry entry : candidates) {
      Language candidate = entry.substitutor.getLanguage(file, project);
      if (candidate == null) continue;
      if (candidate == Language.ANY || candidate.is(Language.ANY)) {
        throw new IllegalStateException(
            "Language substitutors must not return the wildcard language for file " + file.getStableId());
      }
      if (candidate.is(previousLanguage)) return candidate;

      long requestedModificationStamp = file.getModificationStamp();
      String expectedId = previousId;
      if (!stateStore.compareAndSetLanguageId(project, file, expectedId, candidate.getID())) {
        String observedId = stateStore.getLanguageId(project, file);
        Language observed = observedId == null
            ? originalLanguage
            : Language.findLanguageByID(observedId);
        return observed == null ? originalLanguage : observed;
      }

      if (previousId != null) {
        reparseScheduler.schedule(
            project, file, requestedModificationStamp, previousLanguage, candidate);
      }
      return candidate;
    }

    return originalLanguage;
  }

  public void cancelReparsing(VirtualFile file) {
    reparseScheduler.cancel(Objects.requireNonNull(file, "file"));
  }

  private static final class Entry {
    private final LanguageSubstitutor substitutor;
    private final int priority;
    private final long sequence;
    private Entry(LanguageSubstitutor substitutor, int priority, long sequence) {
      this.substitutor = substitutor;
      this.priority = priority;
      this.sequence = sequence;
    }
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
    public boolean isClosed() {
      return closed;
    }
  }
}

package com.zerostudio.idea.editor.language.psi.runtime;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentListener;
import com.intellij.psi.PsiFile;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Project-scoped ordered PSI/document lifecycle event bus. Listener callbacks
 * are always dispatched outside document mutation locks by the host executor.
 */
public final class PsiDocumentEventBus {
  private final ConcurrentHashMap<String, CopyOnWriteArrayList<ListenerEntry>> listeners =
      new ConcurrentHashMap<>();

  public Registration register(Project project, PsiDocumentListener listener, Executor executor) {
    Objects.requireNonNull(project, "project");
    Objects.requireNonNull(listener, "listener");
    Objects.requireNonNull(executor, "executor");
    if (project.isDisposed()) throw new IllegalStateException("Project is disposed");
    ListenerEntry entry = new ListenerEntry(listener, new SerialExecutor(executor));
    CopyOnWriteArrayList<ListenerEntry> entries =
        listeners.computeIfAbsent(project.getProjectId(), ignored -> new CopyOnWriteArrayList<>());
    entries.add(entry);
    return new Registration(() -> {
      entry.active.set(false);
      entries.remove(entry);
      if (entries.isEmpty()) listeners.remove(project.getProjectId(), entries);
    });
  }

  public void publishDocumentCreated(Project project, Document document, PsiFile psiFile) {
    publish(project, entry -> {
      if (entry.active.get()) {
        entry.serial.execute(() -> {
          if (entry.active.get()) entry.listener.documentCreated(document, psiFile, project);
        });
      }
    });
  }

  public void publishFileCreated(Project project, PsiFile psiFile, Document document) {
    publish(project, entry -> {
      if (entry.active.get()) {
        entry.serial.execute(() -> {
          if (entry.active.get()) entry.listener.fileCreated(psiFile, document);
        });
      }
    });
  }

  private void publish(Project project, java.util.function.Consumer<ListenerEntry> event) {
    Objects.requireNonNull(project, "project");
    if (project.isDisposed()) return;
    CopyOnWriteArrayList<ListenerEntry> entries = listeners.get(project.getProjectId());
    if (entries == null) return;
    for (ListenerEntry entry : entries) event.accept(entry);
  }

  private static final class ListenerEntry {
    private final PsiDocumentListener listener;
    private final SerialExecutor serial;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private ListenerEntry(PsiDocumentListener listener, SerialExecutor serial) {
      this.listener = listener;
      this.serial = serial;
    }
  }

  private static final class SerialExecutor implements Executor {
    private final Executor delegate;
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private Runnable active;

    private SerialExecutor(Executor delegate) {
      this.delegate = delegate;
    }

    @Override
    public synchronized void execute(Runnable command) {
      queue.addLast(() -> {
        try {
          command.run();
        } finally {
          scheduleNext();
        }
      });
      if (active == null) scheduleNext();
    }

    private synchronized void scheduleNext() {
      active = queue.pollFirst();
      if (active != null) delegate.execute(active);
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

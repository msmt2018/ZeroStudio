package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.vfs.VirtualFile;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Explicit language-to-file-view factory registry. Registration order is
 * stable per language; duplicate registration is rejected unless the previous
 * handle has been closed.
 */
public final class LanguageFileViewProviders {
  public static final LanguageFileViewProviders INSTANCE = new LanguageFileViewProviders();

  private final ConcurrentMap<String, FileViewProviderFactory> factories = new ConcurrentHashMap<>();

  private LanguageFileViewProviders() {
  }

  public Registration register(Language language, FileViewProviderFactory factory) {
    Objects.requireNonNull(language, "language");
    Objects.requireNonNull(factory, "factory");
    String id = language.getID();
    if (factories.putIfAbsent(id, factory) != null) {
      throw new IllegalStateException("A file view provider factory is already registered for " + id);
    }
    return new Registration(() -> factories.remove(id, factory));
  }

  public FileViewProviderFactory getFactory(Language language) {
    Objects.requireNonNull(language, "language");
    Language current = language;
    while (current != null) {
      FileViewProviderFactory factory = factories.get(current.getID());
      if (factory != null) return factory;
      current = current.getBaseLanguage();
    }
    return null;
  }

  public FileViewProvider create(
      VirtualFile file, Language language, PsiManager manager, boolean eventSystemEnabled) {
    FileViewProviderFactory factory = getFactory(language);
    if (factory == null) {
      throw new IllegalStateException("No file view provider factory for language " + language.getID());
    }
    FileViewProvider provider =
        factory.createFileViewProvider(file, language, manager, eventSystemEnabled);
    if (provider == null) throw new IllegalStateException("File view provider factory returned null");
    if (!provider.getVirtualFile().equals(file)) {
      throw new IllegalStateException("Factory returned a provider for a different file identity");
    }
    return provider;
  }

  public static final class Registration implements AutoCloseable {
    private final Runnable remove;
    private final AtomicBoolean closed = new AtomicBoolean();
    private Registration(Runnable remove) {
      this.remove = remove;
    }
    @Override public void close() {
      if (closed.compareAndSet(false, true)) remove.run();
    }
    public boolean isClosed() {
      return closed.get();
    }
  }
}

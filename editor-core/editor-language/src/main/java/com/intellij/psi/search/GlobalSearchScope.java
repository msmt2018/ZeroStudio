package com.intellij.psi.search;

import com.intellij.openapi.vfs.VirtualFile;

import java.util.Objects;

/**
 * Search scope over stable project file identities. Enumeration is delegated
 * to the ZeroStudio file/index query layer; a scope is only a predicate.
 */
public abstract class GlobalSearchScope implements SearchScope {
  public abstract String getDisplayName();

  public final GlobalSearchScope intersectWith(GlobalSearchScope other) {
    Objects.requireNonNull(other, "other");
    GlobalSearchScope self = this;
    return new GlobalSearchScope() {
      @Override public boolean contains(VirtualFile file) {
        return self.contains(file) && other.contains(file);
      }
      @Override public String getDisplayName() {
        return self.getDisplayName() + " ∩ " + other.getDisplayName();
      }
    };
  }

  public final GlobalSearchScope union(GlobalSearchScope other) {
    Objects.requireNonNull(other, "other");
    GlobalSearchScope self = this;
    return new GlobalSearchScope() {
      @Override public boolean contains(VirtualFile file) {
        return self.contains(file) || other.contains(file);
      }
      @Override public String getDisplayName() {
        return self.getDisplayName() + " ∪ " + other.getDisplayName();
      }
    };
  }

  public final GlobalSearchScope intersectWith(SearchScope other) {
    Objects.requireNonNull(other, "other");
    GlobalSearchScope self = this;
    return new GlobalSearchScope() {
      @Override public boolean contains(VirtualFile file) {
        return self.contains(file) && other.contains(file);
      }
      @Override public String getDisplayName() {
        return self.getDisplayName() + " ∩ custom";
      }
    };
  }
}

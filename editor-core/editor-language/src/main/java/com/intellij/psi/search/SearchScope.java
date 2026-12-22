package com.intellij.psi.search;

import com.intellij.openapi.vfs.VirtualFile;

/** File-identity predicate used to constrain language and symbol queries. */
public interface SearchScope {
  boolean contains(VirtualFile file);
}

package com.intellij.openapi.vfs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.util.List;

/**
 * Storage-neutral file handle used by the PSI compatibility layer.
 *
 * <p>Implementations may represent local NIO files or SAF/content-provider
 * documents. Callers must use the capability methods below and must never
 * convert this handle to java.io.File. Identity must remain stable across
 * process restarts when the backing provider can guarantee it.</p>
 */
public abstract class VirtualFile {
  public abstract String getStableId();

  public abstract URI getUri();

  public abstract String getName();

  public abstract boolean isDirectory();

  public abstract boolean isValid();

  public abstract boolean isWritable();

  public abstract long getModificationStamp();

  public abstract VirtualFile getParent();

  public abstract List<? extends VirtualFile> getChildren() throws IOException;

  public abstract InputStream openInputStream() throws IOException;

  public abstract OutputStream openOutputStream(boolean truncate) throws IOException;

  public abstract VirtualFile createChildDirectory(String name) throws IOException;

  public abstract VirtualFile createChildFile(String name) throws IOException;

  public abstract boolean delete() throws IOException;

  public abstract VirtualFile rename(String newName) throws IOException;

  public abstract VirtualFile moveTo(VirtualFile newParent) throws IOException;

  public abstract boolean isCaseSensitive();

  public final String getPath() {
    URI uri = getUri();
    return uri == null ? getStableId() : uri.toString();
  }

  public final boolean hasStableIdentity() {
    String id = getStableId();
    return id != null && !id.isBlank();
  }

  @Override
  public final boolean equals(Object other) {
    if (this == other) return true;
    if (!(other instanceof VirtualFile)) return false;
    VirtualFile that = (VirtualFile) other;
    return getStableId().equals(that.getStableId());
  }

  @Override
  public final int hashCode() {
    return getStableId().hashCode();
  }

  @Override
  public String toString() {
    return getPath();
  }
}

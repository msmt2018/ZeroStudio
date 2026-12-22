package com.zerostudio.idea.editor.language.psi.storage;

import java.io.IOException;

/**
 * Durable storage boundary for typed file properties. Implementations are
 * supplied by ZeroStudio storage and must persist atomically across process
 * restarts. The PSI layer stores bytes, never Java serialization objects.
 */
public interface PersistentFilePropertyStore {
  byte[] read(String fileStableId, String propertyId, int schemaVersion) throws IOException;

  /** @return true only when the persisted bytes changed. */
  boolean write(String fileStableId, String propertyId, int schemaVersion, byte[] value)
      throws IOException;

  boolean remove(String fileStableId, String propertyId, int schemaVersion) throws IOException;
}

package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;
import com.zerostudio.idea.editor.language.psi.storage.PersistentFilePropertyStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Typed durable property associated with a stable file identity. The backing
 * store must be a persistent ZeroStudio storage implementation; a process
 * local map is deliberately not accepted as a persistence substitute.
 */
public interface FilePropertyKey<T> {
  T getPersistentValue(VirtualFile virtualFile);

  boolean setPersistentValue(VirtualFile virtualFile, T value);

  static FilePropertyKey<String> stringKey(
      String id, int schemaVersion, PersistentFilePropertyStore store) {
    return new EncodedKey<>(id, schemaVersion, store, new Codec<String>() {
      @Override public byte[] encode(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
      }
      @Override public String decode(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
      }
    });
  }

  interface Codec<T> {
    byte[] encode(T value);

    T decode(byte[] bytes);
  }

  final class EncodedKey<T> implements FilePropertyKey<T> {
    private final String id;
    private final int schemaVersion;
    private final PersistentFilePropertyStore store;
    private final Codec<T> codec;

    public EncodedKey(
        String id, int schemaVersion, PersistentFilePropertyStore store, Codec<T> codec) {
      this.id = requireId(id);
      if (schemaVersion <= 0) throw new IllegalArgumentException("schemaVersion must be positive");
      this.schemaVersion = schemaVersion;
      this.store = Objects.requireNonNull(store, "store");
      this.codec = Objects.requireNonNull(codec, "codec");
    }

    private static String requireId(String value) {
      Objects.requireNonNull(value, "id");
      if (value.isBlank()) throw new IllegalArgumentException("Property ID must not be blank");
      return value;
    }

    @Override
    public T getPersistentValue(VirtualFile virtualFile) {
      if (virtualFile == null) return null;
      requireUsableFile(virtualFile);
      try {
        byte[] bytes = store.read(virtualFile.getStableId(), id, schemaVersion);
        return bytes == null ? null : codec.decode(bytes);
      } catch (IOException error) {
        throw new IllegalStateException("Unable to read persistent file property " + id, error);
      }
    }

    @Override
    public boolean setPersistentValue(VirtualFile virtualFile, T value) {
      if (virtualFile == null) return false;
      requireUsableFile(virtualFile);
      try {
        if (value == null) return store.remove(virtualFile.getStableId(), id, schemaVersion);
        return store.write(virtualFile.getStableId(), id, schemaVersion, codec.encode(value));
      } catch (IOException error) {
        throw new IllegalStateException("Unable to write persistent file property " + id, error);
      }
    }

    private static void requireUsableFile(VirtualFile file) {
      if (!file.isValid() || !file.hasStableIdentity()) {
        throw new IllegalArgumentException("File must be valid and have a stable identity");
      }
    }
  }
}

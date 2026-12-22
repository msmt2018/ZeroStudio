package com.intellij.openapi.fileTypes;

import android.graphics.drawable.Drawable;
import com.intellij.openapi.vfs.VirtualFile;

/** Android-native file type contract. Icon rendering uses Drawable instead of desktop Swing Icon. */
public interface FileType {
    FileType[] EMPTY_ARRAY = new FileType[0];
    String getName();
    default String getDisplayName() { return getName(); }
    String getDescription();
    String getDefaultExtension();
    default Drawable getIcon() { return null; }
    boolean isBinary();
    default boolean isReadOnly() { return false; }
    default String getCharset(VirtualFile file, byte[] content) { return null; }
    default boolean isCharsetHardcoded() { return false; }
}

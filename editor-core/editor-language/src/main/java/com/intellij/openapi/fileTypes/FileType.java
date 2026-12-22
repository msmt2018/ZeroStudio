package com.intellij.openapi.fileTypes;

/** Language-neutral file classification supplied by ZeroStudio file providers. */
public interface FileType {
  String getName();

  boolean isBinary();

  String getDefaultExtension();
}

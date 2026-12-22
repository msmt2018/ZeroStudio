package com.intellij.util;

/**
 * Signals that a requested PSI or document operation is invalid for the current
 * element state, range, language, or backing document.
 *
 * <p>This exception is owned by ZeroStudio and is not supplied by IntelliJ.</p>
 */
public class IncorrectOperationException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public IncorrectOperationException() {
    super();
  }

  public IncorrectOperationException(String message) {
    super(message);
  }

  public IncorrectOperationException(String message, Throwable cause) {
    super(message, cause);
  }

  public IncorrectOperationException(Throwable cause) {
    super(cause);
  }
}

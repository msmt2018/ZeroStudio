package com.zerostudio.idea.flow.event.contracts.common

/** Stable, non-sensitive failure categories; never carries exception or diagnostic text. */
public enum class FailureCode {
  INVALID_INPUT,
  NOT_FOUND,
  PERMISSION_DENIED,
  RESOURCE_UNAVAILABLE,
  NETWORK_UNAVAILABLE,
  TIMEOUT,
  CONFLICT,
  CANCELLED,
  QUOTA_EXCEEDED,
  UNSUPPORTED,
  CORRUPTED_DATA,
  AUTHENTICATION_REQUIRED,
  RATE_LIMITED,
  INTERNAL,
}

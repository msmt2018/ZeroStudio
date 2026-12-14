package com.zerostudio.idea.flow.event.runtime.request

/** Observable state of one in-process correlated request. */
public enum class RequestState {
  PENDING,
  COMPLETING,
  COMPLETED,
  FAILED,
  TIMED_OUT,
  CANCELLED,
}

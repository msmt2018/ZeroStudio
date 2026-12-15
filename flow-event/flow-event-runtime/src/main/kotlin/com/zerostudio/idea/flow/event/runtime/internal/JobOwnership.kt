package com.zerostudio.idea.flow.event.runtime.internal

import kotlinx.coroutines.Job
import java.util.ArrayDeque

internal fun Job?.isOwnedBy(owner: Job): Boolean {
  val candidate = this ?: return false
  if (candidate === owner) return true

  val pending = ArrayDeque<Job>()
  pending.addLast(owner)
  while (pending.isNotEmpty()) {
    for (child in pending.removeLast().children) {
      if (child === candidate) return true
      pending.addLast(child)
    }
  }
  return false
}

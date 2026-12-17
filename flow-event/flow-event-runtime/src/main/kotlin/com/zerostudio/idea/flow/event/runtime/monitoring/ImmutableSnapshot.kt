package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.ArrayList
import java.util.Collections

/** Copies a collection into a Java-enforced unmodifiable snapshot. */
internal fun <T> immutableSnapshotList(values: Collection<T>): List<T> =
  Collections.unmodifiableList(ArrayList(values))

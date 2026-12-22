// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks changes to a state over time through a monotonically changing modification count.
 * Implementations should document the state being tracked and when its count changes.
 */
@FunctionalInterface
public interface ModificationTracker {

    long getModificationCount();

    /**
     * A tracker whose count changes every time it is queried.
     */
    ModificationTracker EVER_CHANGED = new ModificationTracker() {
        private final AtomicLong counter = new AtomicLong();

        @Override
        public long getModificationCount() {
            return counter.getAndIncrement();
        }
    };

    /**
     * A tracker whose count never changes.
     */
    ModificationTracker NEVER_CHANGED = () -> 0L;
}

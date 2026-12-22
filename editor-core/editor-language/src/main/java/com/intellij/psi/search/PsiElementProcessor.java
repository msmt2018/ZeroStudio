// Copyright 2026 ZeroStudio contributors.
// SPDX-License-Identifier: Apache-2.0
package com.intellij.psi.search;

import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiElementFilter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A short-circuiting processor used while traversing PSI elements.
 *
 * <p>Returning {@code false} from {@link #execute(PsiElement)} asks the
 * traversal to stop. Implementations which collect elements are safe to use
 * from concurrent traversals when their supplied collection supports the
 * synchronization performed by this class.</p>
 *
 * @param <T> accepted PSI element type
 */
@FunctionalInterface
public interface PsiElementProcessor<T extends PsiElement> {

  /**
   * Processes one element.
   *
   * @param element element currently visited
   * @return {@code true} to continue traversal, {@code false} to stop it
   */
  boolean execute(@NotNull T element);

  /**
   * Collects every processed element.
   *
   * <p>The exposed collection is a synchronized view. Iterating over it still
   * requires synchronizing on the returned collection, as specified by the
   * JDK synchronized-collection contract.</p>
   */
  class CollectElements<T extends PsiElement> implements PsiElementProcessor<T> {
    private final Collection<T> collection;

    public CollectElements() {
      this(new ArrayList<>());
    }

    public CollectElements(@NotNull Collection<T> collection) {
      this.collection = Collections.synchronizedCollection(
          Objects.requireNonNull(collection, "collection"));
    }

    /**
     * Returns a stable array snapshot of the elements collected so far.
     */
    public PsiElement @NotNull [] toArray() {
      synchronized (collection) {
        return collection.toArray(new PsiElement[0]);
      }
    }

    /**
     * Returns the synchronized collection view used by this processor.
     */
    public @NotNull Collection<T> getCollection() {
      return collection;
    }

    /**
     * Copies the collected elements into the supplied array, following the
     * standard {@link Collection#toArray(Object[])} contract.
     */
    public T @NotNull [] toArray(T @NotNull [] array) {
      Objects.requireNonNull(array, "array");
      synchronized (collection) {
        return collection.toArray(array);
      }
    }

    @Override
    public boolean execute(@NotNull T element) {
      collection.add(Objects.requireNonNull(element, "element"));
      return true;
    }
  }

  /**
   * Collects only elements accepted by a filter.
   *
   * <p>Rejected elements do not stop traversal. The processor stops only when
   * its delegate reports that processing should stop.</p>
   *
   * @deprecated prefer a typed syntax traversal/filter pipeline where one is
   * available
   */
  @Deprecated
  class CollectFilteredElements<T extends PsiElement> extends CollectElements<T> {
    private final PsiElementFilter filter;

    public CollectFilteredElements(
        @NotNull PsiElementFilter filter,
        @NotNull Collection<T> collection) {
      super(collection);
      this.filter = Objects.requireNonNull(filter, "filter");
    }

    public CollectFilteredElements(@NotNull PsiElementFilter filter) {
      this(filter, new ArrayList<>());
    }

    @Override
    public boolean execute(@NotNull T element) {
      Objects.requireNonNull(element, "element");
      return !filter.isAccepted(element) || super.execute(element);
    }
  }

  /**
   * Collects up to {@code limit} elements and stops at the first element that
   * would exceed that limit.
   *
   * <p>The overflowing element is not added. A zero limit therefore accepts
   * no elements and reports overflow when the first element is processed.</p>
   */
  class CollectElementsWithLimit<T extends PsiElement> extends CollectElements<T> {
    private final AtomicInteger count = new AtomicInteger();
    private final int limit;
    private volatile boolean overflow;

    public CollectElementsWithLimit(int limit) {
      this(limit, new ArrayList<>());
    }

    public CollectElementsWithLimit(int limit, @NotNull Collection<T> collection) {
      super(collection);
      if (limit < 0) {
        throw new IllegalArgumentException("limit must be non-negative");
      }
      this.limit = limit;
    }

    @Override
    public boolean execute(@NotNull T element) {
      Objects.requireNonNull(element, "element");
      while (true) {
        int current = count.get();
        if (current >= limit) {
          overflow = true;
          return false;
        }
        if (count.compareAndSet(current, current + 1)) {
          super.execute(element);
          return true;
        }
      }
    }

    public boolean isOverflow() {
      return overflow;
    }

    public int getCount() {
      return count.get();
    }
  }

  /**
   * Finds the first element passed to this processor.
   *
   * <p>Once an element has been found, subsequent calls keep the first result
   * and continue to request traversal termination.</p>
   */
  class FindElement<T extends PsiElement> implements PsiElementProcessor<T> {
    private volatile T foundElement;

    public boolean isFound() {
      return foundElement != null;
    }

    public @Nullable T getFoundElement() {
      return foundElement;
    }

    public boolean setFound(@NotNull T element) {
      Objects.requireNonNull(element, "element");
      synchronized (this) {
        if (foundElement == null) {
          foundElement = element;
        }
      }
      return false;
    }

    @Override
    public boolean execute(@NotNull T element) {
      return setFound(element);
    }
  }
}

package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Type-based manipulator registry implemented by ZeroStudio. The nearest
 * registered assignable class wins; equal-distance matches use registration
 * order. Registrations can be removed deterministically.
 */
public final class ElementManipulators {
  public static final String EP_NAME = "zerostudio.psi.elementManipulator";
  public static final ElementManipulators INSTANCE = new ElementManipulators();

  private final Map<Class<?>, Entry> entries = new ConcurrentHashMap<>();
  private final AtomicLong sequence = new AtomicLong();

  private ElementManipulators() {
  }

  public static <T extends PsiElement> Registration register(
      Class<T> elementType, ElementManipulator<? super T> manipulator) {
    return INSTANCE.registerInternal(elementType, manipulator);
  }

  private <T extends PsiElement> Registration registerInternal(
      Class<T> elementType, ElementManipulator<? super T> manipulator) {
    Objects.requireNonNull(elementType, "elementType");
    Objects.requireNonNull(manipulator, "manipulator");
    Entry entry = new Entry(manipulator, sequence.getAndIncrement());
    Entry previous = entries.putIfAbsent(elementType, entry);
    if (previous != null) {
      throw new IllegalStateException("A manipulator is already registered for " + elementType.getName());
    }
    return new Registration(() -> entries.remove(elementType, entry));
  }

  @SuppressWarnings("unchecked")
  public static <T extends PsiElement> ElementManipulator<T> getManipulator(T element) {
    Objects.requireNonNull(element, "element");
    return (ElementManipulator<T>) INSTANCE.find(element.getClass());
  }

  public static <T extends PsiElement> ElementManipulator<T> getNotNullManipulator(T element) {
    ElementManipulator<T> manipulator = getManipulator(element);
    if (manipulator == null) {
      throw new IncorrectOperationException(
          "No element manipulator registered for " + element.getClass().getName());
    }
    return manipulator;
  }

  public static int getOffsetInElement(PsiElement element) {
    return getValidatedRange(element, getNotNullManipulator(element)).getStartOffset();
  }

  public static TextRange getValueTextRange(PsiElement element) {
    ElementManipulator<PsiElement> manipulator = getManipulator(element);
    return manipulator == null
        ? TextRange.from(0, element.getTextLength())
        : getValidatedRange(element, manipulator);
  }

  public static String getValueText(PsiElement element) {
    TextRange range = getValueTextRange(element);
    return range.substring(element.getText());
  }

  public static <T extends PsiElement> T handleContentChange(T element, String text) {
    return getNotNullManipulator(element).handleContentChange(element, text);
  }

  public static <T extends PsiElement> T handleContentChange(
      T element, TextRange range, String text) {
    return getNotNullManipulator(element).handleContentChange(element, range, text);
  }

  private ElementManipulator<?> find(Class<?> concreteType) {
    List<Candidate> candidates = new ArrayList<>();
    ArrayDeque<ClassDistance> pending = new ArrayDeque<>();
    Map<Class<?>, Integer> visited = new ConcurrentHashMap<>();
    pending.add(new ClassDistance(concreteType, 0));
    while (!pending.isEmpty()) {
      ClassDistance current = pending.removeFirst();
      Integer oldDistance = visited.putIfAbsent(current.type, current.distance);
      if (oldDistance != null && oldDistance <= current.distance) continue;
      Entry entry = entries.get(current.type);
      if (entry != null) candidates.add(new Candidate(entry, current.distance));
      Class<?> parent = current.type.getSuperclass();
      if (parent != null) pending.addLast(new ClassDistance(parent, current.distance + 1));
      for (Class<?> contract : current.type.getInterfaces()) {
        pending.addLast(new ClassDistance(contract, current.distance + 1));
      }
    }
    if (candidates.isEmpty()) return null;
    candidates.sort(Comparator.comparingInt((Candidate item) -> item.distance)
        .thenComparingLong(item -> item.entry.sequence));
    return candidates.get(0).entry.manipulator;
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static TextRange getValidatedRange(
      PsiElement element, ElementManipulator<?> manipulator) {
    TextRange range = Objects.requireNonNull(
        ((ElementManipulator) manipulator).getRangeInElement(element),
        "Manipulator returned a null range");
    TextRange elementRange = TextRange.from(0, element.getTextLength());
    if (!elementRange.contains(range)) {
      throw new IllegalStateException(
          "Manipulator range " + range + " exceeds element range " + elementRange
              + " for " + element.getClass().getName());
    }
    return range;
  }

  private static final class Entry {
    private final ElementManipulator<?> manipulator;
    private final long sequence;
    private Entry(ElementManipulator<?> manipulator, long sequence) {
      this.manipulator = manipulator;
      this.sequence = sequence;
    }
  }

  private static final class Candidate {
    private final Entry entry;
    private final int distance;
    private Candidate(Entry entry, int distance) {
      this.entry = entry;
      this.distance = distance;
    }
  }

  private static final class ClassDistance {
    private final Class<?> type;
    private final int distance;
    private ClassDistance(Class<?> type, int distance) {
      this.type = type;
      this.distance = distance;
    }
  }

  public static final class Registration implements AutoCloseable {
    private final Runnable remove;
    private volatile boolean closed;
    private Registration(Runnable remove) {
      this.remove = remove;
    }
    @Override public synchronized void close() {
      if (closed) return;
      closed = true;
      remove.run();
    }
    public boolean isClosed() {
      return closed;
    }
  }
}

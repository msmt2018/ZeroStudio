package com.zerostudio.idea.flow.event.editor.change
import com.zerostudio.idea.flow.event.editor.model.DocumentSequence
import java.util.concurrent.atomic.AtomicLong
public class DocumentChangeSequencer(initial: DocumentSequence = DocumentSequence.Initial) {
 private val value = AtomicLong(initial.value)
 public fun next(): DocumentSequence {
  while (true) {
   val old = value.get(); check(old < Long.MAX_VALUE)
   if (value.compareAndSet(old, old + 1L)) return DocumentSequence(old + 1L)
  }
 }
 public val current: DocumentSequence get() = DocumentSequence(value.get())
}
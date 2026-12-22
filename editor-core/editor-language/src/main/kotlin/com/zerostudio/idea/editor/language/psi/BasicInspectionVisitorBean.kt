package com.zerostudio.idea.editor.language.psi

import java.util.Collections
import java.util.concurrent.atomic.AtomicReference

/**
 * Declares visitor base classes that an inspection traversal may use to prune irrelevant nodes.
 * The optimizer stops before the registered base class: its visit methods are infrastructure,
 * not inspection logic. Registration order is irrelevant; the nearest matching superclass wins.
 *
 * The no-argument constructor and mutable public field support declarative bean construction.
 */
class BasicInspectionVisitorBean() {
  @JvmField var clazz: String = ""

  constructor(clazz: String) : this() {
    require(clazz.isNotBlank())
    this.clazz = clazz
  }

  companion object {
    private val registered = AtomicReference<Set<String>>(emptySet())

    @JvmStatic fun registerVisitorClass(className: String): AutoCloseable {
      require(className.isNotBlank())
      while (true) {
        val old = registered.get()
        require(className !in old) { "Visitor base class already registered: $className" }
        val next = Collections.unmodifiableSet(LinkedHashSet(old).apply { add(className) })
        if (registered.compareAndSet(old, next)) break
      }
      return AutoCloseable {
        while (true) {
          val old = registered.get()
          if (className !in old) break
          val next = Collections.unmodifiableSet(LinkedHashSet(old).apply { remove(className) })
          if (registered.compareAndSet(old, next)) break
        }
      }
    }

    @JvmStatic fun getVisitorClasses(): Set<String> = registered.get()

    @JvmStatic fun replaceVisitorClasses(classNames: Collection<String>) {
      require(classNames.none { it.isBlank() })
      require(classNames.size == classNames.toSet().size) { "Duplicate visitor base class" }
      registered.set(Collections.unmodifiableSet(LinkedHashSet(classNames)))
    }
  }
}

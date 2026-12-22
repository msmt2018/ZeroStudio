package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime registry for element manipulators. Lookup walks the concrete class hierarchy and then
 * interfaces breadth-first, so the closest registered contract wins deterministically.
 */
object ElementManipulators {
  private val registrations = ConcurrentHashMap<Class<*>, ElementManipulator<out PsiElement>>()

  @JvmStatic fun <T : PsiElement> register(
    elementClass: Class<T>,
    manipulator: ElementManipulator<T>,
  ): AutoCloseable {
    val previous = registrations.putIfAbsent(elementClass, manipulator)
    require(previous == null) { "A manipulator is already registered for ${elementClass.name}" }
    return AutoCloseable { registrations.remove(elementClass, manipulator) }
  }

  @JvmStatic fun <T : PsiElement> getManipulator(element: T): ElementManipulator<T>? {
    @Suppress("UNCHECKED_CAST")
    return findManipulator(element.javaClass) as ElementManipulator<T>?
  }

  @JvmStatic fun <T : PsiElement> getNotNullManipulator(element: T): ElementManipulator<T> =
    getManipulator(element) ?: throw PsiIncorrectOperationException(
      "No element manipulator registered for ${element.javaClass.name}",
    )

  @JvmStatic fun getOffsetInElement(element: PsiElement): Int =
    getManipulatorRange(getNotNullManipulator(element), element).startOffset

  @JvmStatic fun getValueTextRange(element: PsiElement): PsiTextRange {
    val manipulator = getManipulator(element) ?: return PsiTextRange.from(0, element.textLength)
    return getManipulatorRange(manipulator, element)
  }

  @JvmStatic fun getValueText(element: PsiElement): String =
    getValueTextRange(element).substring(element.text)

  @JvmStatic fun <T : PsiElement> handleContentChange(element: T, text: String): T =
    getNotNullManipulator(element).handleContentChange(element, text)
      ?: throw PsiIncorrectOperationException("Manipulator rejected content change for ${element.javaClass.name}")

  @JvmStatic fun <T : PsiElement> handleContentChange(
    element: T,
    range: PsiTextRange,
    text: String,
  ): T = getNotNullManipulator(element).handleContentChange(element, range, text)
    ?: throw PsiIncorrectOperationException("Manipulator rejected content change for ${element.javaClass.name}")

  private fun getManipulatorRange(
    manipulator: ElementManipulator<out PsiElement>,
    element: PsiElement,
  ): PsiTextRange {
    @Suppress("UNCHECKED_CAST")
    val range = (manipulator as ElementManipulator<PsiElement>).getRangeInElement(element)
    val bounds = PsiTextRange.from(0, element.textLength)
    require(bounds.contains(range)) {
      "Invalid manipulator range $range for ${element.javaClass.name}, element range is $bounds"
    }
    return range
  }

  private fun findManipulator(type: Class<*>): ElementManipulator<out PsiElement>? {
    val visited = HashSet<Class<*>>()
    var current: Class<*>? = type
    while (current != null) {
      registrations[current]?.let { return it }
      visited.add(current)
      val interfaces = current.interfaces.sortedBy { it.name }
      interfaces.firstNotNullOfOrNull { findInterfaceManipulator(it, visited) }?.let { return it }
      current = current.superclass
    }
    return null
  }

  private fun findInterfaceManipulator(
    type: Class<*>,
    visited: MutableSet<Class<*>>,
  ): ElementManipulator<out PsiElement>? {
    if (!visited.add(type)) return null
    registrations[type]?.let { return it }
    type.interfaces.sortedBy { it.name }.forEach { findInterfaceManipulator(it, visited)?.let { found -> return found } }
    return null
  }
}

package com.zerostudio.idea.flow.event.contracts.common

import java.util.Collections
import java.util.EnumSet

/** Returns an independent unmodifiable list snapshot. */
internal fun <E> immutableListCopy(source: Collection<E>): List<E> =
  Collections.unmodifiableList(ArrayList(source))

/** Returns an independent unmodifiable insertion-order set snapshot. */
internal fun <E> immutableSetCopy(source: Collection<E>): Set<E> =
  Collections.unmodifiableSet(LinkedHashSet(source))

/** Returns an independent compact unmodifiable enum-set snapshot, including empty inputs. */
internal fun <E : Enum<E>> immutableEnumSetCopy(source: Collection<E>, enumClass: Class<E>): Set<E> {
  val copy = EnumSet.noneOf(enumClass)
  copy.addAll(source)
  return Collections.unmodifiableSet(copy)
}

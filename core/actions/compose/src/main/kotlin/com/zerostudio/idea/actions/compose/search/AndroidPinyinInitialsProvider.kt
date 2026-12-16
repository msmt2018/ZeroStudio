package com.zerostudio.idea.actions.compose.search

import android.icu.text.Transliterator
import android.os.Build
import com.zerostudio.idea.actions.core.search.ActionPinyinInitialsProvider
import java.util.Locale

/**
 * Android ICU-backed Han-to-Latin initial generator.
 *
 * The provider is kept in the Android/Compose adapter so Actions Core remains pure Kotlin/JVM.
 * Transliteration is precomputed once when ActionSearchEngine.index(...) builds its snapshot.
 */
class AndroidPinyinInitialsProvider : ActionPinyinInitialsProvider {
  private val lock = Any()
  private val transliterator: Transliterator? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      Transliterator.getInstance("Han-Latin")
    } else {
      null
    }
  }

  override fun initials(text: String): Collection<String> {
    if (text.isBlank()) return emptyList()
    val converter = transliterator ?: return emptyList()
    val latin = synchronized(lock) { converter.transliterate(text) }
    val syllables = latin.lowercase(Locale.ROOT)
      .split(Regex("[^\\p{L}\\p{N}]+"))
      .filter(String::isNotBlank)
    if (syllables.isEmpty()) return emptyList()
    val initials = syllables.mapNotNull { it.firstOrNull()?.takeIf(Char::isLetterOrDigit) }
      .joinToString("")
    return if (initials.isBlank()) emptyList() else listOf(initials)
  }
}

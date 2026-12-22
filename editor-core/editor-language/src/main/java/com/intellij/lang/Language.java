package com.intellij.lang;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Stable language identity used by ZeroStudio parsers and PSI views.
 *
 * <p>Language instances are canonicalized by ID. Registration is explicit and
 * process-local; there is no plugin descriptor or IDE extension dependency.</p>
 */
public class Language {
  public static final Language ANY = register("ANY", "Any", null);

  private static final ConcurrentMap<String, Language> LANGUAGES = new ConcurrentHashMap<>();

  private final String id;
  private final String displayName;
  private final Language baseLanguage;

  protected Language(String id, String displayName, Language baseLanguage) {
    this.id = requireId(id);
    this.displayName = Objects.requireNonNull(displayName, "displayName");
    this.baseLanguage = baseLanguage;
  }

  public static Language register(String id) {
    return register(id, id, null);
  }

  public static Language register(String id, String displayName, Language baseLanguage) {
    String normalizedId = requireId(id);
    Language candidate = new Language(normalizedId, displayName, baseLanguage);
    Language existing = LANGUAGES.putIfAbsent(normalizedId, candidate);
    if (existing == null) return candidate;
    if (!existing.displayName.equals(displayName) || existing.baseLanguage != baseLanguage) {
      throw new IllegalStateException("Language ID already registered with different metadata: " + normalizedId);
    }
    return existing;
  }

  public static Language findLanguageByID(String id) {
    return id == null ? null : LANGUAGES.get(id);
  }

  private static String requireId(String id) {
    Objects.requireNonNull(id, "id");
    if (id.isBlank()) throw new IllegalArgumentException("Language ID must not be blank");
    return id;
  }

  public final String getID() {
    return id;
  }

  public final String getDisplayName() {
    return displayName;
  }

  public final Language getBaseLanguage() {
    return baseLanguage;
  }

  public final boolean is(Language other) {
    return this == other || (other != null && id.equals(other.id));
  }

  @Override
  public final boolean equals(Object other) {
    return other instanceof Language && id.equals(((Language) other).id);
  }

  @Override
  public final int hashCode() {
    return id.hashCode();
  }

  @Override
  public String toString() {
    return displayName + "[" + id + "]";
  }
}

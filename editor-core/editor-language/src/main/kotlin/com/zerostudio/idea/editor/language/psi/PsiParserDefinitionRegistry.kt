package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.atomic.AtomicLong

/**
 * Thin typed facade over the project's extension registry. Registration IDs are namespaced by
 * language and the shared registry provides deterministic priority then registration-order lookup.
 */
class PsiParserDefinitionRegistry(private val project: PsiProject) {
  private val registrationSequence = AtomicLong()
  fun register(definition: PsiParserDefinition, priority: Int = 0): AutoCloseable {
    require(!project.isDisposed) { "Cannot register a parser in a disposed project" }
    definition.validate()
    val id = "psi.parser.definition:${definition.language.id}:${registrationSequence.getAndIncrement()}"
    return project.extensionRegistry.register(
      id = id,
      value = definition,
      priority = priority,
      projectFilter = { candidate -> candidate.stableId == project.stableId && !candidate.isDisposed },
    )
  }

  fun find(language: PsiLanguage): PsiParserDefinition? {
    if (project.isDisposed) return null
    return project.extensionRegistry.first(PsiParserDefinition::class.java, project) {
      it.language.isSameLanguage(language)
    }
  }

  fun all(): List<PsiParserDefinition> {
    if (project.isDisposed) return emptyList()
    return project.extensionRegistry.extensions(PsiParserDefinition::class.java, project)
  }
}

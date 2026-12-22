package com.zerostudio.idea.editor.language.psi.runtime;

import com.intellij.openapi.project.Project;

import java.util.List;
import java.util.Objects;

/**
 * Named typed registration point backed only by the ZeroStudio PSI registry.
 * It provides source-level extension discovery without plugin XML, classpath
 * scanning, or an IntelliJ application/service container.
 */
public final class PsiExtensionPointName<T> {
  private final String name;
  private final Class<T> extensionType;

  private PsiExtensionPointName(String name, Class<T> extensionType) {
    this.name = Objects.requireNonNull(name, "name");
    this.extensionType = Objects.requireNonNull(extensionType, "extensionType");
    if (name.isBlank()) throw new IllegalArgumentException("Extension point name must not be blank");
  }

  public static <T> PsiExtensionPointName<T> create(String name, Class<T> extensionType) {
    return new PsiExtensionPointName<>(name, extensionType);
  }

  public String getName() {
    return name;
  }

  public List<T> getExtensionList() {
    return PsiExtensionRegistry.global().extensions(extensionType);
  }

  public List<T> getExtensionList(Project project) {
    return PsiExtensionRegistry.global().extensions(extensionType, project);
  }

  public PsiExtensionRegistry.Registration registerExtension(T extension, int priority) {
    return PsiExtensionRegistry.global().registerGlobal(extensionType, extension, priority);
  }

  public PsiExtensionRegistry.Registration registerExtension(
      Project project, T extension, int priority) {
    return PsiExtensionRegistry.global().registerProject(project, extensionType, extension, priority);
  }
}

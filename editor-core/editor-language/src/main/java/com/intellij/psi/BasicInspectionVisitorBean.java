package com.intellij.psi;

import com.zerostudio.idea.editor.language.psi.runtime.PsiExtensionRegistry;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Declares a visitor superclass boundary used by inspection optimizers.
 * Registrations are explicit ZeroStudio extension registrations; XML plugin
 * metadata and IntelliJ extension points are not consulted.
 */
public final class BasicInspectionVisitorBean {
  public String clazz;

  public static final String EP_NAME = "zerostudio.psi.inspection.basicVisitor";

  public BasicInspectionVisitorBean() {
  }

  public BasicInspectionVisitorBean(String visitorClassName) {
    if (visitorClassName == null || visitorClassName.isBlank()) {
      throw new IllegalArgumentException("Visitor class name must not be blank");
    }
    clazz = visitorClassName;
  }

  public static PsiExtensionRegistry.Registration registerVisitorClass(String className) {
    return PsiExtensionRegistry.global().registerGlobal(
        BasicInspectionVisitorBean.class, new BasicInspectionVisitorBean(className), 0);
  }

  public static Collection<String> getVisitorClasses() {
    Set<String> names = new LinkedHashSet<>();
    for (BasicInspectionVisitorBean bean :
        PsiExtensionRegistry.global().extensions(BasicInspectionVisitorBean.class)) {
      if (bean.clazz == null || bean.clazz.isBlank()) {
        throw new IllegalStateException("A registered inspection visitor class name is blank");
      }
      names.add(bean.clazz);
    }
    return Collections.unmodifiableSet(names);
  }
}

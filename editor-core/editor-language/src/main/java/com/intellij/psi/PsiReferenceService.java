package com.intellij.psi;

import java.util.List;
import java.util.Objects;

/**
 * Reference aggregation service. Instances are supplied by the owning PSI
 * runtime; no static IDE service lookup is provided.
 */
public interface PsiReferenceService {
  List<PsiReference> getReferences(PsiElement element, Hints hints);

  default PsiReference[] getContributedReferences(PsiElement element) {
    List<PsiReference> references = getReferences(element, Hints.NO_HINTS);
    return references.toArray(new PsiReference[0]);
  }

  final class Hints {
    public static final Hints NO_HINTS = new Hints(null, null);
    public static final Hints HIGHLIGHTED_REFERENCES = new Hints(null, null);

    private final PsiElement target;
    private final Integer offsetInElement;

    public Hints() {
      this(null, null);
    }

    public Hints(PsiElement target, Integer offsetInElement) {
      if (offsetInElement != null && offsetInElement < 0) {
        throw new IllegalArgumentException("offsetInElement must be non-negative");
      }
      this.target = target;
      this.offsetInElement = offsetInElement;
    }

    public PsiElement getTarget() {
      return target;
    }

    public Integer getOffsetInElement() {
      return offsetInElement;
    }

    public boolean matches(PsiReference reference) {
      Objects.requireNonNull(reference, "reference");
      if (target != null && !reference.isReferenceTo(target)) return false;
      return offsetInElement == null || reference.getRangeInElement().contains(offsetInElement);
    }
  }
}

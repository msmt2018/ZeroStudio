package com.intellij.psi;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

public class PsiReferenceServiceTest {
  @Test
  public void installsAndUninstallsServiceByIdentity() {
    PsiReferenceService service = new PsiReferenceService() {
      @Override
      public java.util.List<PsiReference> getReferences(PsiElement element, Hints hints) {
        return Collections.emptyList();
      }
    };

    PsiReferenceService.installService(service);
    try {
      assertSame(service, PsiReferenceService.getService());
      assertFalse(PsiReferenceService.uninstallService(new PsiReferenceService() {
        @Override
        public java.util.List<PsiReference> getReferences(PsiElement element, Hints hints) {
          return Collections.emptyList();
        }
      }));
      assertTrue(PsiReferenceService.uninstallService(service));
      try {
        PsiReferenceService.getService();
        fail("Expected missing service to fail closed");
      }
      catch (IllegalStateException expected) {
        assertTrue(expected.getMessage().contains("has not been installed"));
      }
    }
    finally {
      PsiReferenceService.uninstallService(service);
    }
  }

  @Test
  public void rejectsDuplicateInstallation() {
    PsiReferenceService service = new PsiReferenceService() {
      @Override
      public java.util.List<PsiReference> getReferences(PsiElement element, Hints hints) {
        return Collections.emptyList();
      }
    };
    PsiReferenceService.installService(service);
    try {
      try {
        PsiReferenceService.installService(service);
        fail("Expected duplicate installation to fail");
      }
      catch (IllegalStateException expected) {
        assertTrue(expected.getMessage().contains("already installed"));
      }
    }
    finally {
      PsiReferenceService.uninstallService(service);
    }
  }
}

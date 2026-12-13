package com.zerostudio.idea.flow.event.core.scope

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventScopeMatcherTest {
  @Test
  fun javaFriendlyFactoryCreatesEquivalentScopeHierarchy() {
    val workspace = EventScope.of("factory-workspace", EventScopeType.WORKSPACE)
    val project = EventScope.of("factory-project", EventScopeType.PROJECT, workspace)
    val document = EventScope.of("factory-document", EventScopeType.DOCUMENT, project)

    assertTrue(
      EventScopeMatcher.matches(
        document,
        workspace,
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ),
    )
    assertTrue(document.parent === project)
  }

  @Test
  fun exactModeMatchesOnlyTheSameScopeIdentity() {
    val application = EventScope(EventScopeId("app"), EventScopeType.APPLICATION)
    val workspace = EventScope(EventScopeId("workspace"), EventScopeType.WORKSPACE, application)
    val otherWorkspace = EventScope(EventScopeId("workspace-other"), EventScopeType.WORKSPACE, application)

    assertTrue(EventScopeMatcher.matches(workspace, workspace))
    assertFalse(EventScopeMatcher.matches(workspace, application))
    assertFalse(EventScopeMatcher.matches(workspace, otherWorkspace))
  }

  @Test
  fun descendantModeMatchesEveryAncestorWithoutCrossingSiblingBranches() {
    val application = EventScope(EventScopeId("app"), EventScopeType.APPLICATION)
    val workspace = EventScope(EventScopeId("workspace"), EventScopeType.WORKSPACE, application)
    val project = EventScope(EventScopeId("project"), EventScopeType.PROJECT, workspace)
    val document = EventScope(EventScopeId("document"), EventScopeType.DOCUMENT, project)
    val editor = EventScope(EventScopeId("editor"), EventScopeType.EDITOR_INSTANCE, document)
    val otherProject = EventScope(EventScopeId("project-other"), EventScopeType.PROJECT, workspace)

    assertTrue(
      EventScopeMatcher.matches(
        editor,
        application,
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ),
    )
    assertTrue(
      EventScopeMatcher.matches(
        editor,
        project,
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ),
    )
    assertFalse(
      EventScopeMatcher.matches(
        editor,
        otherProject,
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ),
    )
  }

  @Test
  fun rejectsDuplicateScopeIdentityInOneAncestryChain() {
    val parent = EventScope(EventScopeId("duplicate"), EventScopeType.PROJECT)
    try {
      EventScope(EventScopeId("duplicate"), EventScopeType.DOCUMENT, parent)
      throw AssertionError("Expected duplicate ancestor identity to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("already present"))
    }
  }
}

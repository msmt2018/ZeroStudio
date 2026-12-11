package com.zerostudio.idea.flow.event.core.scope

import com.zerostudio.idea.flow.event.core.model.ScopeId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventScopeMatcherTest {
  @Test
  fun exactMatcherDoesNotCrossScopeBoundaries() {
    val project = EventScope(ScopeId("project:a"), EventScopeType.PROJECT, ScopeId("workspace:a"))
    assertTrue(EventScopeMatcher.Exact.matches(project, project.copy()))
    assertFalse(EventScopeMatcher.Exact.matches(project, project.copy(id = ScopeId("project:b"))))
  }

  @Test
  fun descendantMatcherWalksParentChainAndStopsAtCycles() {
    val app = ScopeId("app")
    val workspace = ScopeId("workspace")
    val project = ScopeId("project")
    val document = EventScope(ScopeId("document"), EventScopeType.DOCUMENT, project)
    val parents = mapOf(workspace to app, project to workspace)
    val matcher = EventScopeMatcher.sameOrDescendant { parents[it] }
    val workspaceScope = EventScope(workspace, EventScopeType.WORKSPACE, app)

    assertTrue(matcher.matches(document, workspaceScope))
    assertFalse(matcher.matches(document, EventScope(ScopeId("other"), EventScopeType.PROJECT, workspace)))

    val cyclic = EventScope(ScopeId("cycle-event"), EventScopeType.DOCUMENT, ScopeId("cycle-a"))
    val cyclicMatcher = EventScopeMatcher.sameOrDescendant {
      when (it.value) {
        "cycle-a" -> ScopeId("cycle-b")
        "cycle-b" -> ScopeId("cycle-a")
        else -> null
      }
    }
    assertFalse(cyclicMatcher.matches(cyclic, workspaceScope))
  }
}

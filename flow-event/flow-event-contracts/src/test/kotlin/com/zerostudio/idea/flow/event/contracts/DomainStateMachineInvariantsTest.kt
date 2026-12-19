package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.common.*
import com.zerostudio.idea.flow.event.contracts.editor.DocumentSaveCompleted
import com.zerostudio.idea.flow.event.contracts.editor.SaveOutcome
import com.zerostudio.idea.flow.event.contracts.git.GitOperationChanged
import com.zerostudio.idea.flow.event.contracts.git.GitOperationKind
import com.zerostudio.idea.flow.event.contracts.git.GitOperationStatus
import com.zerostudio.idea.flow.event.contracts.debugger.PerformanceThresholdExceeded
import com.zerostudio.idea.flow.event.contracts.preview.PreviewResourceChanged
import com.zerostudio.idea.flow.event.contracts.project.BuildLifecycleChanged
import com.zerostudio.idea.flow.event.contracts.project.BuildStatus
import com.zerostudio.idea.flow.event.contracts.search.SearchResultPageAvailable
import com.zerostudio.idea.flow.event.contracts.storage.StorageOperationChanged
import com.zerostudio.idea.flow.event.contracts.storage.StorageOperationKind
import com.zerostudio.idea.flow.event.contracts.storage.StorageOperationStatus
import com.zerostudio.idea.flow.event.contracts.terminal.SessionTransition
import com.zerostudio.idea.flow.event.contracts.terminal.TerminalSessionChanged
import com.zerostudio.idea.flow.event.contracts.lifecycle.SystemPressureChanged
import com.zerostudio.idea.flow.event.contracts.lifecycle.SystemPressure
import org.junit.Test

class DomainStateMachineInvariantsTest {
  @Test
  fun terminalOutcomesRequireConsistentFailureAndExitMetadata() {
    assertRejected { DocumentSaveCompleted(RequestId("save:1"), DocumentId("doc:1"), SaveOutcome.FAILED) }
    assertRejected { DocumentSaveCompleted(RequestId("save:1"), DocumentId("doc:1"), SaveOutcome.SAVED, FailureCode.INTERNAL) }
    assertRejected { TerminalSessionChanged(SessionId("term:1"), SessionTransition.STARTED, exitCode = 0) }
    TerminalSessionChanged(SessionId("term:1"), SessionTransition.EXITED, exitCode = 0)
  }

  @Test
  fun progressAndConflictStatesRequireTheirMatchingMetadata() {
    assertRejected {
      BuildLifecycleChanged(BuildId("build:1"), ProjectId("project:1"), BuildStatus.PROGRESS)
    }
    assertRejected {
      BuildLifecycleChanged(BuildId("build:1"), ProjectId("project:1"), BuildStatus.FAILED)
    }
    BuildLifecycleChanged(
      BuildId("build:1"), ProjectId("project:1"), BuildStatus.PROGRESS,
      progress = ProgressSnapshot(1, 2),
    )
    assertRejected {
      GitOperationChanged(
        RepositoryId("repo:1"), OperationId("git:1"), GitOperationKind.MERGE,
        GitOperationStatus.CONFLICT,
      )
    }
    assertRejected {
      StorageOperationChanged(
        OperationId("storage:1"), StorageOperationKind.TRANSACTION, StorageOperationStatus.CONFLICT,
      )
    }
  }

  @Test
  fun availabilityAndNumericRangesAreConsistent() {
    assertRejected {
      PreviewResourceChanged(PreviewId("preview:1"), ResourceId("resource:1"), available = false)
    }
    PreviewResourceChanged(
      PreviewId("preview:1"), ResourceId("resource:1"), available = false,
      failureCode = FailureCode.RESOURCE_UNAVAILABLE,
    )
    assertRejected {
      PerformanceThresholdExceeded(SessionId("debug:1"), MetricId("cpu"), 10, 10)
    }
    assertRejected { SystemPressureChanged(SystemPressure.NORMAL, 101) }
    assertRejected { SearchResultPageAvailable(SearchId("search:1"), ResourceId("page:1"), Long.MAX_VALUE, 1, true) }
  }

  private inline fun assertRejected(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}

package com.zerostudio.idea.editor.api.command

import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorCommandHandlerChainTest {

  @Test
  fun notHandledContinuesInRegistrationOrderUntilApplied() = runBlocking {
    val calls = mutableListOf<String>()
    val chain = EditorCommandHandlerChain(
      listOf(
        EditorCommandHandler {
          calls += "first"
          CommandResult.NotHandled
        },
        EditorCommandHandler {
          calls += "second"
          CommandResult.Applied
        },
        EditorCommandHandler {
          calls += "third"
          error("A terminal result must stop dispatch")
        },
      ),
    )

    assertEquals(CommandResult.Applied, chain.execute(EditorCommand.SelectAll))
    assertEquals(listOf("first", "second"), calls)
  }

  @Test
  fun emptyChainReturnsNotHandled() = runBlocking {
    assertEquals(
      CommandResult.NotHandled,
      EditorCommandHandlerChain(emptyList()).execute(EditorCommand.SelectAll),
    )
  }

  @Test
  fun allHandlersMayDeclineWithoutInventingSuccess() = runBlocking {
    val calls = mutableListOf<Int>()
    val chain = EditorCommandHandlerChain(
      listOf(
        EditorCommandHandler {
          calls += 1
          CommandResult.NotHandled
        },
        EditorCommandHandler {
          calls += 2
          CommandResult.NotHandled
        },
      ),
    )

    assertEquals(CommandResult.NotHandled, chain.execute(EditorCommand.Copy))
    assertEquals(listOf(1, 2), calls)
  }

  @Test
  fun rejectedResultIsTerminalAndReturnedUnchanged() = runBlocking {
    val rejection = CommandResult.Rejected("read-only document")
    var laterHandlerCalled = false
    val chain = EditorCommandHandlerChain(
      listOf(
        EditorCommandHandler { rejection },
        EditorCommandHandler {
          laterHandlerCalled = true
          CommandResult.Applied
        },
      ),
    )

    assertSame(rejection, chain.execute(EditorCommand.InsertText("x")))
    assertEquals(false, laterHandlerCalled)
  }

  @Test
  fun failedResultIsTerminalAndPreservesFailureIdentity() = runBlocking {
    val failure = IllegalStateException("storage transaction failed")
    val result = CommandResult.Failed(failure)
    var laterHandlerCalled = false
    val chain = EditorCommandHandlerChain(
      listOf(
        EditorCommandHandler { result },
        EditorCommandHandler {
          laterHandlerCalled = true
          CommandResult.Applied
        },
      ),
    )

    assertSame(result, chain.execute(EditorCommand.DeleteBackward))
    assertSame(failure, (result as CommandResult.Failed).cause)
    assertEquals(false, laterHandlerCalled)
  }

  @Test
  fun handlerMembershipIsSnapshottedAtConstruction() = runBlocking {
    val calls = mutableListOf<String>()
    val source = mutableListOf(
      EditorCommandHandler {
        calls += "original"
        CommandResult.Applied
      },
    )
    val chain = EditorCommandHandlerChain(source)
    source.clear()
    source += EditorCommandHandler {
      calls += "replacement"
      CommandResult.Applied
    }

    assertEquals(CommandResult.Applied, chain.execute(EditorCommand.Paste))
    assertEquals(listOf("original"), calls)
  }

  @Test
  fun thrownFailurePropagatesWithoutBeingConvertedToResult() = runBlocking {
    val failure = IllegalArgumentException("invalid command state")
    val chain = EditorCommandHandlerChain(
      listOf(EditorCommandHandler { throw failure }),
    )

    val thrown = assertThrows(IllegalArgumentException::class.java) {
      runBlocking { chain.execute(EditorCommand.Find) }
    }
    assertSame(failure, thrown)
  }

  @Test
  fun coroutineCancellationPropagatesAndStopsDispatch() {
    val cancellation = CancellationException("caller cancelled")
    var laterHandlerCalled = false
    val chain = EditorCommandHandlerChain(
      listOf(
        EditorCommandHandler { throw cancellation },
        EditorCommandHandler {
          laterHandlerCalled = true
          CommandResult.Applied
        },
      ),
    )

    val thrown = assertThrows(CancellationException::class.java) {
      runBlocking { chain.execute(EditorCommand.FormatDocument) }
    }
    assertSame(cancellation, thrown)
    assertEquals(false, laterHandlerCalled)
  }
}

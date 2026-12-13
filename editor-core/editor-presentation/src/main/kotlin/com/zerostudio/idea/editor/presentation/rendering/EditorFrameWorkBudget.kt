package com.zerostudio.idea.editor.presentation.rendering

/**
 * Time budget for renderer work that may safely continue on a later frame.
 *
 * The first deferred operation is always allowed to make progress, even when the frame
 * budget is zero or already consumed by mandatory work. Once an operation has run, later
 * deferrable work is skipped after the budget expires and [finishFrame] tells the caller
 * whether another frame is required.
 *
 * This class is deliberately frame-thread confined. It does not dispatch work, schedule
 * frames, or own renderer state; the caller remains responsible for requesting another
 * frame when [finishFrame] returns true.
 */
class EditorFrameWorkBudget(
  val budgetNanos: Long = DEFAULT_BUDGET_NANOS,
  private val nanoTime: () -> Long = System::nanoTime,
) {
  private var frameStartedAtNanos: Long = 0L
  private var frameThread: Thread? = null
  private var hasRunWork: Boolean = false
  private var deferredWork: Boolean = false

  init {
    require(budgetNanos >= 0L) { "Frame budget cannot be negative" }
  }

  /** Starts a new frame and resets the accumulated work state. */
  fun beginFrame() {
    check(frameThread == null) { "The previous frame has not been finished" }
    frameThread = Thread.currentThread()
    frameStartedAtNanos = nanoTime()
    hasRunWork = false
    deferredWork = false
  }

  /**
   * Runs work that must complete in this frame, regardless of the remaining budget.
   * Time spent by the operation counts against subsequent deferrable work.
   */
  fun <T> runRequired(work: () -> T): T {
    checkFrameThread()
    return measure(work)
  }

  /**
   * Runs work that may be postponed. The first operation is always admitted to guarantee
   * progress; later operations are admitted only while the frame budget remains.
   *
   * Returns null when the operation was deferred. A successful operation may itself
   * return null, so callers that need to distinguish those cases should use a non-null
   * result type or wrap their result.
   */
  fun <T> runDeferred(work: () -> T): T? {
    checkFrameThread()
    if (hasRunWork && elapsedNanos() >= budgetNanos) {
      deferredWork = true
      return null
    }
    return measure(work)
  }

  /**
   * Ends the frame and returns whether deferred work remains.
   *
   * The return value is a scheduling signal only; this class does not request a frame.
   */
  fun finishFrame(): Boolean {
    checkFrameThread()
    val needsAnotherFrame = deferredWork
    frameThread = null
    return needsAnotherFrame
  }

  /** Elapsed monotonic time since [beginFrame], in nanoseconds. */
  val elapsedFrameNanos: Long
    get() {
      checkFrameThread()
      return elapsedNanos()
    }

  /** Remaining time, clamped to zero. */
  val remainingNanos: Long
    get() = (budgetNanos - elapsedFrameNanos).coerceAtLeast(0L)

  private fun <T> measure(work: () -> T): T {
    try {
      return work()
    } finally {
      hasRunWork = true
    }
  }

  private fun elapsedNanos(): Long = (nanoTime() - frameStartedAtNanos).coerceAtLeast(0L)

  private fun checkFrameThread() {
    check(frameThread === Thread.currentThread()) {
      "Frame budget operations must run on the thread that called beginFrame"
    }
  }

  companion object {
    /** Conservative default; callers should tune from measured device frame budgets. */
    const val DEFAULT_BUDGET_NANOS: Long = 8_000_000L
  }
}

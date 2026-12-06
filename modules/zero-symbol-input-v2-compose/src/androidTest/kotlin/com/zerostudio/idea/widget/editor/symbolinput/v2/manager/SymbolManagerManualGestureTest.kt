package com.zerostudio.idea.widget.editor.symbolinput.v2.manager

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.widget.editor.symbolinput.v2.data.ObservableSymbolGroupRepository
import com.zerostudio.idea.widget.editor.symbolinput.v2.manager.SymbolDrawerManagerScreen
import com.zerostudio.idea.widget.editor.symbolinput.v2.model.SymbolAction
import com.zerostudio.idea.widget.editor.symbolinput.v2.model.SymbolEntry
import com.zerostudio.idea.widget.editor.symbolinput.v2.model.SymbolGroup
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented regression coverage for the symbol manager's real pointer-input path.
 *
 * Run on an emulator/device with:
 * ./gradlew :zero-symbol-input-view-v2-compose:connectedDebugAndroidTest
 *
 * Geometry-sensitive drag behavior and edge auto-scroll also require the manual
 * device matrix documented in docs/MANUAL_TESTING_SYMBOL_MANAGER.md.
 */
@RunWith(AndroidJUnit4::class)
class SymbolManagerManualGestureTest {
    @get:Rule
    val compose = createComposeRule()

    /**
     * Pointer injection and Compose pointer-input processing run on different
     * schedulers. Wait for the semantics value produced by the rendered drag
     * state before measuring it; do not sample the previous frame immediately
     * after dispatching a MotionEvent.
     */
    private fun awaitDragTranslation(
        grid: SemanticsNodeInteraction,
        item: SemanticsNodeInteraction,
        expectedPx: Float
    ): Float {
        // The grid publishes the pointer-derived drag state independently of
        // LazyGrid's item composition/semantics lifecycle. Wait for that source
        // first, then verify the dragged card exposes the same rendered offset.
        compose.waitUntil(timeoutMillis = 1_000) {
            runCatching {
                val samples = grid.fetchSemanticsNode()
                    .config[SymbolManagerDragTranslationSamplesKey]
                samples.isNotEmpty() && abs((samples.lastOrNull() ?: 0f) - expectedPx) <= 0.01f
            }.getOrDefault(false)
        }
        val pointerTranslation = grid.fetchSemanticsNode()
            .config[SymbolManagerDragTranslationSamplesKey].last()
        val itemTranslation = item.fetchSemanticsNode().config[SymbolManagerDragTranslationYKey]
        assertTrue(
            "Dragged card transform diverged from pointer state: card=$itemTranslation px pointer=$pointerTranslation px",
            abs(itemTranslation - pointerTranslation) <= 0.01f
        )
        return itemTranslation
    }

    private fun sampleGroup(symbolCount: Long = 12L): SymbolGroup = SymbolGroup(
        id = "manual-test-group",
        title = "Manual test",
        symbols = (1L..symbolCount).map { id ->
            SymbolEntry(
                id = id,
                label = if (id == 1L) "FIRST_LONG_TITLE_FOR_PREVIEW_VISIBILITY_CHECK" else "Symbol $id",
                shortAction = SymbolAction.InsertText("symbol-$id")
            )
        }
    )

    @Test
    fun managerExposesGridAndVisibleItemTestTargets() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        compose.onNodeWithTag("symbol-manager-grid-manual-test-group").assertExists()
        // LazyVerticalGrid only composes items in or near the viewport. Assert a
        // deterministic visible item instead of requiring all off-screen items to exist.
        compose.onNodeWithTag("symbol-manager-item-1").assertExists()
    }

    @Test
    fun dragDoesNotCreateFloatingPreview() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstItem = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = firstItem.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = firstItem.center.y - gridBounds.top
        )

        // Keep DOWN, long-press, and release in one injection transaction. The
        // test API terminates an unfinished pointer stream when its block exits.
        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            assertEquals(
                0,
                compose.onAllNodesWithTag("symbol-manager-drag-preview").fetchSemanticsNodes().size
            )
            moveBy(Offset(0f, with(compose.density) { 24.dp.toPx() }))
            advanceEventTime(100)
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("symbol-manager-drag-preview").assertDoesNotExist()
    }

    @Test
    fun firstItemDragStaysAtLongPressAnchorWithinPointOneDp() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstNode = compose.onNodeWithTag("symbol-manager-item-1")
        val initialBounds = firstNode.fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = initialBounds.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = initialBounds.center.y - gridBounds.top
        )
        val tolerancePx = with(compose.density) { 0.1.dp.toPx() }

        grid.performTouchInput {
            down(start)
            advanceEventTime(700)

            val anchoredBounds = firstNode.fetchSemanticsNode().boundsInRoot
            assertTrue(
                "The first item must not jump when long-press drag starts; left delta=${anchoredBounds.left - initialBounds.left}px",
                abs(anchoredBounds.left - initialBounds.left) <= tolerancePx
            )
            assertTrue(
                "The first item must preserve the exact long-press anchor; top delta=${anchoredBounds.top - initialBounds.top}px",
                abs(anchoredBounds.top - initialBounds.top) <= tolerancePx
            )

            moveBy(Offset(0f, 1f))
            advanceEventTime(32)
            // End the injected pointer stream explicitly. Leaving the block
            // with a pressed pointer cancels the gesture before the drag
            // coroutine can publish its final pointer-derived semantics.
            up()
        }
        // Read the published samples only after the input transaction has
        // completed so Compose can process the pointer event and recompose.
        val movedTranslation = awaitDragTranslation(grid, firstNode, 1f)
        assertTrue(
            "The dragged item's transform must track a one-physical-pixel pointer movement; actual=${movedTranslation}px expected=1px",
            abs(movedTranslation - 1f) <= 0.01f
        )
        compose.waitForIdle()
    }

    @Test
    fun firstItemAnchorAndTrackingAreStableAcrossPhysicalPixelOffsets() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val item = compose.onNodeWithTag("symbol-manager-item-1")
        val density = compose.density
        val tolerancePx = 0.01f
        // Exercise three independent touch positions in the 48dp drag handle.
        val anchorFractions = listOf(0.1f, 0.5f, 0.9f)
        for (anchorFraction in anchorFractions) {
            for (step in 0..13) {
                val before = item.fetchSemanticsNode().boundsInRoot
                val gridBounds = grid.fetchSemanticsNode().boundsInRoot
                val handleWidthPx = with(density) { 48.dp.toPx() }
                val localStart = Offset(
                    x = before.right - gridBounds.left - handleWidthPx * 0.5f,
                    y = before.top - gridBounds.top + before.height * anchorFraction
                )
                val deltaPx = step.toFloat()

                grid.performTouchInput {
                    down(localStart)
                    advanceEventTime(700)
                    val afterLongPress = item.fetchSemanticsNode().boundsInRoot
                    assertTrue(
                        "Long-press anchor jumped at handle fraction=$anchorFraction, delta=$deltaPx physical px; dx=${afterLongPress.left - before.left}px dy=${afterLongPress.top - before.top}px",
                        abs(afterLongPress.left - before.left) <= tolerancePx &&
                            abs(afterLongPress.top - before.top) <= tolerancePx
                    )

                    if (step > 0) {
                        moveBy(Offset(0f, deltaPx))
                        advanceEventTime(32)
                    }
                    // End this gesture before the next anchor/offset starts.
                    // The test input dispatcher preserves an active pointer
                    // across performTouchInput calls until UP is injected.
                    up()
                }
                if (step > 0) {
                    val actualTranslation = awaitDragTranslation(grid, item, deltaPx)
                    assertTrue(
                        "Dragged item did not track delta=${deltaPx} physical px at handle fraction=${anchorFraction}; actual=${actualTranslation} px expected=${deltaPx} px",
                        abs(actualTranslation - deltaPx) <= 0.01f
                    )
                }
                compose.waitForIdle()
            }
        }
    }

    @Test
    fun verySlowToVeryFastSmallDragsNeverProduceDisproportionateItemOrListMovement() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val lazyGrid = compose.onNodeWithTag("symbol-manager-lazy-grid-manual-test-group")
        val item = compose.onNodeWithTag("symbol-manager-item-5")
        val tolerancePx = with(compose.density) { 0.2.dp.toPx() }
        val speeds = listOf(
            "extremely-slow" to 1_000L,
            "very-slow" to 500L,
            "slow" to 100L,
            "medium" to 50L,
            "fast" to 10L,
            "very-fast" to 2L
        )

        for ((speedName, intervalMs) in speeds) {
            val before = item.fetchSemanticsNode().boundsInRoot
            val gridBefore = grid.fetchSemanticsNode().boundsInRoot
            val localStart = Offset(
                x = before.right - gridBefore.left - with(compose.density) { 24.dp.toPx() },
                y = before.center.y - gridBefore.top
            )
            val scrollBefore = lazyGrid.fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value()

            // Keep one physical pointer stream for the entire drag and release it
            // explicitly before beginning the next speed scenario.
            grid.performTouchInput {
                down(localStart)
                advanceEventTime(700)
                repeat(10) {
                    moveBy(Offset(0f, 1f))
                    advanceEventTime(intervalMs)
                }
                up()
            }

            compose.waitUntil(timeoutMillis = 1_000) {
                runCatching {
                    val samples = grid.fetchSemanticsNode()
                        .config[SymbolManagerDragTranslationSamplesKey]
                    samples.size >= 11 && abs((samples.lastOrNull() ?: 0f) - 10f) <= 0.01f
                }.getOrDefault(false)
            }
            val samples = grid.fetchSemanticsNode()
                .config[SymbolManagerDragTranslationSamplesKey]
            assertEquals(
                "$speedName drag must publish the initial anchor and all ten pointer updates",
                11,
                samples.size
            )
            samples.zipWithNext().forEachIndexed { index, (previous, current) ->
                assertTrue(
                    "$speedName drag produced a discontinuous item step at move ${index + 1}: " +
                        "actual=${current - previous}px expected=1px",
                    abs((current - previous) - 1f) <= 0.01f
                )
            }

            val itemTranslation = item.fetchSemanticsNode()
                .config[SymbolManagerDragTranslationYKey]
            assertTrue(
                "$speedName dragged item transform diverged from pointer state: " +
                    "item=$itemTranslation px pointer=${samples.last()} px",
                abs(itemTranslation - samples.last()) <= 0.01f
            )

            compose.waitForIdle()
            val scrollAfter = lazyGrid.fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue(
                "$speedName drag away from viewport edges unexpectedly scrolled the list by ${scrollAfter - scrollBefore}",
                abs(scrollAfter - scrollBefore) <= tolerancePx
            )
        }
    }

    @Test
    fun tinyDownwardMovementOfFirstItemDoesNotReorderTheList() {
        val original = sampleGroup()
        val repository = ManualTestRepository(listOf(original))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstItem = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = firstItem.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = firstItem.center.y - gridBounds.top
        )

        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            moveBy(Offset(0f, with(compose.density) { 0.1.dp.toPx() }))
            advanceEventTime(900)
            up()
        }
        compose.waitForIdle()

        assertEquals(
            "A tiny downward pointer movement must not cascade into a reorder",
            original.symbols.map { it.id },
            repository.loadGroups().single().symbols.map { it.id }
        )
    }

    @Test
    fun stationaryPointerInViewportCenterDoesNotAutoScrollTheList() {
        val repository = ManualTestRepository(listOf(sampleGroup()))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstBounds = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val fifthBounds = compose.onNodeWithTag("symbol-manager-item-5")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = fifthBounds.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = fifthBounds.center.y - gridBounds.top
        )
        val tolerancePx = with(compose.density) { 0.1.dp.toPx() }

        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            // Keep the pointer stationary well inside the viewport for two seconds.
            advanceEventTime(2_000)
        }

        val afterStationaryHold = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        compose.waitForIdle()

        assertTrue(
            "A stationary center-viewport pointer must not trigger edge auto-scroll; first item moved ${afterStationaryHold.top - firstBounds.top}px",
            abs(afterStationaryHold.top - firstBounds.top) <= tolerancePx
        )
    }

    @Test
    fun edgeAutoScrollNeverExceedsOneHundredTwentyDpPerSecond() {
        // Ensure content exceeds the viewport; otherwise scrollBy correctly consumes zero.
        val repository = ManualTestRepository(listOf(sampleGroup(symbolCount = 60L)))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val lazyGrid = compose.onNodeWithTag("symbol-manager-lazy-grid-manual-test-group")
        val firstBounds = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = firstBounds.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = firstBounds.center.y - gridBounds.top
        )
        val edgePoint = Offset(
            x = start.x,
            y = gridBounds.height - with(compose.density) { 8.dp.toPx() }
        )
        fun autoScrollDistancePx(): Float =
            grid.fetchSemanticsNode().config[SymbolManagerAutoScrollDistanceYKey]

        val beforeScroll = autoScrollDistancePx()
        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            moveTo(edgePoint)
            advanceEventTime(2_000)
            up()
        }
        compose.waitForIdle()
        val afterScroll = autoScrollDistancePx()
        val elapsedSeconds = grid.fetchSemanticsNode().config[SymbolManagerAutoScrollElapsedSecondsKey]

        val distancePx = afterScroll - beforeScroll
        val maxDistancePx = with(compose.density) { 120.dp.toPx() } * elapsedSeconds +
            with(compose.density) { 2.dp.toPx() }
        assertTrue("Entering the bottom edge zone should scroll the list", distancePx > 0f)
        assertTrue(
            "Edge auto-scroll must stay within the 120dp/s cap; distance=${with(compose.density) { distancePx.toDp().value }}dp elapsed=${elapsedSeconds}s",
            distancePx <= maxDistancePx
        )
    }

    @Test
    fun cancelledFirstItemDragDoesNotCommitPartialOrder() {
        val original = sampleGroup()
        val repository = ManualTestRepository(listOf(original))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstItem = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val thirdItem = compose.onNodeWithTag("symbol-manager-item-3")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot
        val start = Offset(
            x = firstItem.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = firstItem.center.y - gridBounds.top
        )
        val target = Offset(
            x = thirdItem.center.x - gridBounds.left,
            y = thirdItem.center.y - gridBounds.top
        )

        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            moveTo(target)
            advanceEventTime(120)
            cancel()
        }
        compose.waitForIdle()

        assertEquals(
            "Pointer cancellation must not persist a partially reordered list",
            original.symbols.map { it.id },
            repository.loadGroups().single().symbols.map { it.id }
        )
        compose.onNodeWithTag("symbol-manager-item-1").assertExists()
        compose.onNodeWithTag("symbol-manager-drag-preview").assertDoesNotExist()
    }

    @Test
    fun longPressDragReordersFromTheActualFirstVisibleItemWithoutChangingItsIdentity() {
        val original = sampleGroup()
        val repository = ManualTestRepository(listOf(original))
        compose.setContent {
            MaterialTheme {
                SymbolDrawerManagerScreen(repository = repository)
            }
        }

        val grid = compose.onNodeWithTag("symbol-manager-grid-manual-test-group")
        val firstItem = compose.onNodeWithTag("symbol-manager-item-1")
            .fetchSemanticsNode().boundsInRoot
        val thirdItem = compose.onNodeWithTag("symbol-manager-item-3")
            .fetchSemanticsNode().boundsInRoot
        val gridBounds = grid.fetchSemanticsNode().boundsInRoot

        // The reorder handle occupies the trailing 48dp of each grid item.
        val start = Offset(
            x = firstItem.right - gridBounds.left - with(compose.density) { 12.dp.toPx() },
            y = firstItem.center.y - gridBounds.top
        )
        val target = Offset(
            x = thirdItem.center.x - gridBounds.left,
            y = thirdItem.center.y - gridBounds.top
        )

        grid.performTouchInput {
            down(start)
            advanceEventTime(700)
            moveTo(target)
            repeat(12) {
                advanceEventTime(80)
                moveTo(target)
            }
            up()
        }
        compose.waitForIdle()

        val finalIds = repository.loadGroups().single().symbols.map { it.id }
        assertEquals(
            "Holding the pointer over the same target must not cascade the dragged item through later rows",
            listOf(2L, 1L) + (3L..12L).toList(),
            finalIds
        )
        assertEquals("No symbol may be lost during reorder", 12, finalIds.distinct().size)
        assertEquals("The original first item must still exist", 1L, finalIds.firstOrNull { it == 1L })
    }

    private class ManualTestRepository(
        initial: List<SymbolGroup>
    ) : ObservableSymbolGroupRepository {
        @Volatile
        private var snapshot = initial
        private val listeners = CopyOnWriteArrayList<() -> Unit>()

        override fun loadGroups(): List<SymbolGroup> = snapshot

        override fun saveGroups(groups: List<SymbolGroup>) {
            snapshot = groups
            listeners.forEach { it() }
        }

        override fun observeGroups(listener: () -> Unit): AutoCloseable {
            listeners += listener
            return AutoCloseable { listeners -= listener }
        }
    }
}

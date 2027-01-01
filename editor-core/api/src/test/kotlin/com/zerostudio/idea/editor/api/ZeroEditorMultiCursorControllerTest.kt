package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ZeroEditorMultiCursorControllerTest {

    @Test
    fun insertionAtOrBeforeSecondaryCursorMovesItAfterInsertedText() {
        val content = Content("abcdef")
        val controller = controller(content)
        try {
            val cursor = controller.addCursorAt(4)!!
            content.insert(0, 0, "XX")
            assertEquals(6, controller.snapshot().single().index)
            assertEquals(6, controller.snapshot().first { it.id == cursor.id }.index)

            content.insert(0, 6, "Y")
            assertEquals(7, controller.snapshot().single().index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun deletionBeforeCursorShiftsAndDeletionAcrossCursorClampsToStart() {
        val content = Content("0123456789")
        val controller = controller(content)
        try {
            val after = controller.addCursorAt(8)!!
            val inside = controller.addCursorAt(4)!!

            content.delete(0, 1, 0, 3)
            assertEquals(6, controller.snapshot().first { it.id == after.id }.index)
            assertEquals(2, controller.snapshot().first { it.id == inside.id }.index)

            content.delete(0, 1, 0, 7)
            assertEquals(1, controller.snapshot().first { it.id == after.id }.index)
            assertEquals(1, controller.snapshot().first { it.id == inside.id }.index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun lineBreakInsertionMapsCursorAcrossLines() {
        val content = Content("abcd\nef")
        val controller = controller(content)
        try {
            val cursor = controller.addCursorAt(0, 3)!!
            content.insert(0, 2, "X\nY")
            val mapped = controller.snapshot().single()
            assertEquals(1, mapped.line)
            assertEquals(2, mapped.column)
            assertEquals(6, mapped.index)
            assertEquals(cursor.id, mapped.id)
        } finally {
            controller.close()
        }
    }

    @Test
    fun cursorManagementDeduplicatesAndEnforcesConfiguredLimit() {
        val content = Content("abcdef")
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = { ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 2) },
        )
        try {
            assertNotNull(controller.addCursorAt(2))
            assertNull(controller.addCursorAt(2))
            assertNull(controller.addCursorAt(3))
            assertEquals(1, controller.snapshot().size)
            val id = controller.snapshot().single().id
            assertTrue(controller.removeCursor(id))
            assertFalse(controller.removeCursor(id))
            assertTrue(controller.snapshot().isEmpty())
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondaryCursorCannotOverlapPrimarySelection() {
        val content = Content("abcdef")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 4)
        val controller = controller(content)
        try {
            assertNull(controller.addCursorAt(2))
            assertNotNull(controller.addCursorAt(5))
        } finally {
            controller.close()
        }
    }

    @Test
    fun disabledSettingRejectsAddingSecondaryCursors() {
        val content = Content("abc")
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = { ZeroEditorMultiCursorSettings() },
        )
        try {
            assertNull(controller.addCursorAt(1))
        } finally {
            controller.close()
        }
    }

    @Test
    fun batchInsertionAppliesToPrimaryAndSecondaryCursorsInOneDescendingPass() {
        val content = Content("abcd")
        val controller = controller(content)
        try {
            assertNotNull(controller.addCursorAt(2))
            assertNotNull(controller.addCursorAt(4))

            assertTrue(ZeroEditorMultiCursorEditing.insertAtAllCursors(content, controller, "X"))

            assertEquals("XabXcdX", content.toString())
            assertEquals(1, content.cursor.right)
            assertEquals(listOf(4, 7), controller.snapshot().map { it.index })
        } finally {
            controller.close()
        }
    }

    @Test
    fun batchInsertionRejectsPrimarySelectionWithoutMutatingContent() {
        val content = Content("abcdef")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            assertFalse(ZeroEditorMultiCursorEditing.insertAtAllCursors(content, controller, "X"))
            assertEquals("abcdef", content.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun resolvedSelectionRangeUsesHalfOpenDocumentOffsets() {
        val range = ZeroEditorResolvedSelectionRange(
            startIndex = 3,
            endIndexExclusive = 8,
        )

        assertEquals(3, range.startIndex)
        assertEquals(8, range.endIndexExclusive)
        assertEquals(5, range.endIndexExclusive - range.startIndex)
    }

    @Test
    fun secondaryCursorCanTransitionBetweenCollapsedAndSelectedStates() {
        val content = Content("abcdefghij")
        val controller = controller(content)
        try {
            val secondary = controller.addCursorAt(2)!!

            assertTrue(controller.setSelection(secondary.id, 4, 7))
            assertEquals(
                listOf(ZeroEditorSelectionRange(secondary.id, 4, 7)),
                controller.selectionRanges(content),
            )

            assertTrue(controller.setCursorPosition(secondary.id, 9))
            assertTrue(controller.selectionRanges(content)!!.isEmpty())
            assertEquals(9, controller.snapshot().single().index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondarySelectionMutationRejectsPrimaryAndOtherSecondaryCollisions() {
        val content = Content("abcdefghijkl")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            val first = controller.addCursorAt(6)!!
            val second = controller.addCursorAt(10)!!

            assertFalse(controller.setSelection(first.id, 2, 5))
            assertFalse(controller.setSelection(first.id, 5, 11))
            assertFalse(controller.setCursorPosition(second.id, 2))
            assertFalse(controller.setCursorPosition(second.id, 6))

            assertEquals(
                listOf(ZeroEditorSelectionRange(null, 1, 3)),
                controller.selectionRanges(content),
            )
            assertEquals(listOf(6, 10), controller.snapshot().map { it.index })
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondarySelectionMutationTracksLaterDocumentEdits() {
        val content = Content("abcdefghijkl")
        val controller = controller(content)
        try {
            val secondary = controller.addCursorAt(2)!!
            assertTrue(controller.setSelection(secondary.id, 5, 8))

            content.insert(0, 1, "XYZ")
            val mapped = controller.selectionRanges(content)!!.single()
            assertEquals(8, mapped.startIndex)
            assertEquals(11, mapped.endIndex)

            content.delete(0, 0, 0, 4)
            val collapsed = controller.selectionRanges(content)!!.single()
            assertEquals(4, collapsed.startIndex)
            assertEquals(7, collapsed.endIndex)
        } finally {
            controller.close()
        }
    }

    @Test
    fun activatingSecondaryCursorSwapsPrimaryPositionAndPreservesLogicalIds() {
        val content = Content("abcdefghijkl")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            assertNull(controller.activeCursorId)
            val secondary = controller.addSelectionAt(6, 9)!!

            assertTrue(controller.activateCursor(secondary.id))
            assertEquals(secondary.id, controller.activeCursorId)
            assertEquals(6, content.cursor.left)
            assertEquals(9, content.cursor.right)

            val previousPrimary = controller.snapshot().single()
            assertEquals(3, previousPrimary.index)
            assertTrue(previousPrimary.id != secondary.id)
            assertEquals(
                listOf(
                    ZeroEditorSelectionRange(previousPrimary.id, 1, 3),
                    ZeroEditorSelectionRange(null, 6, 9),
                ),
                controller.selectionRanges(content),
            )

            assertTrue(controller.activateCursor(previousPrimary.id))
            assertEquals(previousPrimary.id, controller.activeCursorId)
            assertEquals(1, content.cursor.left)
            assertEquals(3, content.cursor.right)
            assertEquals(listOf(9), controller.snapshot().map { it.index })
        } finally {
            controller.close()
        }
    }

    @Test
    fun editRangesIncludesPrimaryAndSecondaryCollapsedOrSelectedRanges() {
        val content = Content("0123456789")
        content.cursor.set(0, 1)
        val controller = controller(content)
        try {
            val secondary = controller.addCursorAt(5)!!
            assertEquals(
                listOf(
                    ZeroEditorSelectionRange(null, 1, 1),
                    ZeroEditorSelectionRange(secondary.id, 5, 5),
                ),
                controller.editRanges(content),
            )

            assertTrue(controller.setSelection(secondary.id, 6, 8))
            assertEquals(
                listOf(
                    ZeroEditorSelectionRange(null, 1, 1),
                    ZeroEditorSelectionRange(secondary.id, 6, 8),
                ),
                controller.editRanges(content),
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun editRangesRejectsCollisionsAfterPrimaryCursorMoves() {
        val content = Content("0123456789")
        val controller = controller(content)
        try {
            val secondary = controller.addCursorAt(5)!!
            content.cursor.set(0, 5)
            assertNull(controller.editRanges(content))

            content.cursor.set(0, 1)
            assertTrue(controller.setSelection(secondary.id, 4, 7))
            content.cursor.set(0, 6)
            assertNull(controller.editRanges(content))
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondaryCursorMutationReturnsFalseForUnknownId() {
        val content = Content("abcdef")
        val controller = controller(content)
        try {
            assertFalse(controller.setSelection(999L, 1, 3))
            assertFalse(controller.setCursorPosition(999L, 2))
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondarySelectionTracksInsertionsBeforeBothEndpoints() {
        val content = Content("abcdefgh")
        val controller = controller(content)
        try {
            val selection = controller.addSelectionAt(4, 6)!!
            content.insert(0, 1, "ZZ")

            val mapped = controller.selectionRanges(content)!!.single()
            assertEquals(selection.id, mapped.cursorId)
            assertEquals(6, mapped.startIndex)
            assertEquals(8, mapped.endIndex)
        } finally {
            controller.close()
        }
    }

    @Test
    fun secondarySelectionCannotCoverAnExistingCollapsedCursor() {
        val content = Content("abcdefgh")
        val controller = controller(content)
        try {
            assertNotNull(controller.addCursorAt(4))
            assertNull(controller.addSelectionAt(3, 5))
        } finally {
            controller.close()
        }
    }

    @Test
    fun selectedPrimaryAndSecondaryRangesAreReplacedAndUndoAsOneBatch() {
        val content = Content("0123456789")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            val secondary = controller.addSelectionAt(6, 8)!!
            assertTrue(ZeroEditorMultiCursorEditing.replaceSelectionsAtAllCursors(content, controller, "X"))

            assertEquals("0X345X89", content.toString())
            assertEquals(6, controller.snapshot().single().index)
            assertEquals(6, controller.snapshot().first { it.id == secondary.id }.index)
            assertTrue(content.canUndo())
            content.undo()
            assertEquals("0123456789", content.toString())
            assertTrue(content.canRedo())
            content.redo()
            assertEquals("0X345X89", content.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun overlappingAdjacentSelectionsAreNormalizedBeforeBatchDeletion() {
        val content = Content("0123456789")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            assertNotNull(controller.addSelectionAt(3, 5))
            assertTrue(ZeroEditorMultiCursorEditing.deleteSelectionsAtAllCursors(content, controller))
            assertEquals("056789", content.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun selectedRangeReplacementRejectsDisabledSettingsWithoutMutation() {
        val content = Content("abcdef")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = { ZeroEditorMultiCursorSettings(enabled = false) },
        )
        try {
            assertFalse(ZeroEditorMultiCursorEditing.replaceSelectionsAtAllCursors(content, controller, "X"))
            assertEquals("abcdef", content.toString())
        } finally {
            controller.close()
        }
    }

    @Test
    fun halfOpenSelectionBoundariesAllowAdjacentCursorsButRejectInteriorCollisions() {
        val content = Content("0123456789")
        content.cursor.setLeft(0, 1)
        content.cursor.setRight(0, 3)
        val controller = controller(content)
        try {
            val atPrimaryEnd = controller.addCursorAt(3)
            assertNotNull(atPrimaryEnd)
            assertNull(controller.addCursorAt(1))
            assertNull(controller.addCursorAt(2))

            val selection = controller.addSelectionAt(5, 7)
            assertNotNull(selection)
            val atSelectionEnd = controller.addCursorAt(7)
            assertNotNull(atSelectionEnd)
            assertNull(controller.addCursorAt(6))

            assertTrue(controller.removeCursor(atSelectionEnd!!.id))
            val movedToSelectionEnd = controller.addCursorAt(9)
            assertNotNull(movedToSelectionEnd)
            assertTrue(controller.setCursorPosition(movedToSelectionEnd!!.id, 7))
            assertEquals(
                listOf(
                    ZeroEditorSelectionRange(null, 1, 3),
                    ZeroEditorSelectionRange(selection!!.id, 5, 7),
                ),
                controller.selectionRanges(content),
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun contentRebindingClearsActiveCursorIdentityAndNotifiesHost() {
        var content = Content("abcdef")
        val callbackCount = AtomicReference(0)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = { callbackCount.updateAndGet { it + 1 } },
        )

        try {
            val secondary = controller.addCursorAt(4)!!
            assertTrue(controller.activateCursor(secondary.id))
            controller.clearSecondaryCursors()
            val beforeRebind = callbackCount.get()
            assertEquals(secondary.id, controller.activeCursorId)

            content = Content("uvwxyz")
            assertNull(controller.activeCursorId)
            assertTrue(callbackCount.get() > beforeRebind)
            assertTrue(controller.snapshot().isEmpty())
        } finally {
            controller.close()
        }
    }

    @Test
    fun closingControllerDoesNotNotifyHostAfterLifecycleEnd() {
        val content = Content("abcdef")
        val callbackCount = AtomicReference(0)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = { callbackCount.updateAndGet { it + 1 } },
        )

        assertNotNull(controller.addCursorAt(2))
        assertEquals(1, callbackCount.get())
        controller.close()
        assertEquals(1, callbackCount.get())
        content.insert(0, 0, "x")
        assertEquals(1, callbackCount.get())
    }

    @Test
    fun contentRebindingClearsSecondaryCursorsAndNotifiesHost() {
        var content = Content("abcdef")
        var changeCount = 0
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = { changeCount++ },
        )
        try {
            assertNotNull(controller.addCursorAt(4))
            assertEquals(1, changeCount)

            val previousContent = content
            content = Content("uvwxyz")

            assertTrue(controller.snapshot().isEmpty())
            assertEquals(2, changeCount)

            previousContent.insert(0, 0, "old")
            assertEquals(2, changeCount)
            assertNotNull(controller.addCursorAt(2))
            assertEquals(3, changeCount)
            assertEquals(2, controller.snapshot().single().index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun hostNotificationRunsAfterDocumentWriteLockIsReleased() {
        val content = Content("abcdef")
        val acquired = AtomicReference(false)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = {
                val worker = Thread {
                    content.runWithWriteLock(java.util.function.Supplier {
                        acquired.set(true)
                        true
                    })
                }.apply { isDaemon = true }
                worker.start()
                worker.join(TimeUnit.SECONDS.toMillis(2))
                assertFalse("Host callback ran while Content write lock was held", worker.isAlive)
            },
        )

        try {
            assertNotNull(controller.addCursorAt(2))
            assertTrue(acquired.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun externalContentMutationNotifiesHostAfterWriteLockRelease() {
        val content = Content("abcdef")
        val callbackCount = AtomicReference(0)
        val lockAcquired = AtomicReference(false)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = {
                callbackCount.updateAndGet { it + 1 }
                val worker = Thread {
                    content.runWithWriteLock(java.util.function.Supplier {
                        lockAcquired.set(true)
                        true
                    })
                }.apply { isDaemon = true }
                worker.start()
                worker.join(TimeUnit.SECONDS.toMillis(2))
                assertFalse("External mutation notification retained Content write lock", worker.isAlive)
            },
        )

        try {
            assertNotNull(controller.addCursorAt(3))
            lockAcquired.set(false)
            content.insert(0, 0, "x")
            assertTrue(lockAcquired.get())
            assertEquals(2, callbackCount.get())
            assertEquals(4, controller.snapshot().single().index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun nestedWriteLockDefersHostNotificationUntilOutermostUnlock() {
        val content = Content("abcdef")
        val callbackCount = AtomicReference(0)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { content },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
            onCursorsChanged = { callbackCount.updateAndGet { it + 1 } },
        )

        try {
            assertNotNull(controller.addCursorAt(3))
            assertEquals(1, callbackCount.get())
            content.runWithWriteLock(java.util.function.Supplier {
                content.insert(0, 0, "x")
                assertEquals("Host callback ran before the outer write lock was released", 1, callbackCount.get())
                true
            })
            assertEquals(2, callbackCount.get())
            assertEquals(4, controller.snapshot().single().index)
        } finally {
            controller.close()
        }
    }

    @Test
    fun invalidContentDeleteReleasesDocumentWriteLock() {
        val content = Content("abc")
        try {
            content.delete(-1, 1)
            throw AssertionError("Invalid deletion range should be rejected")
        } catch (_: IndexOutOfBoundsException) {
            Unit
        }

        val acquired = AtomicReference(false)
        val worker = Thread {
            content.runWithWriteLock(java.util.function.Supplier {
                acquired.set(true)
                true
            })
        }.apply { isDaemon = true }
        worker.start()
        worker.join(TimeUnit.SECONDS.toMillis(2))

        assertFalse("Invalid deletion retained the Content write lock", worker.isAlive)
        assertTrue(acquired.get())
    }

    @Test
    fun concurrentContentMutationAndControllerAccessUseDocumentFirstLockOrder() {
        val content = Content("abcdef")
        val controller = controller(content)
        val start = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val writer = Thread {
            try {
                start.await()
                repeat(250) {
                    content.insert(0, 0, "x")
                    content.delete(0, 1)
                }
            } catch (throwable: Throwable) {
                failure.compareAndSet(null, throwable)
            }
        }.apply { isDaemon = true }
        val reader = Thread {
            try {
                start.await()
                repeat(250) {
                    controller.snapshot()
                    controller.clearSecondaryCursors()
                    controller.addCursorAt(1)
                }
            } catch (throwable: Throwable) {
                failure.compareAndSet(null, throwable)
            }
        }.apply { isDaemon = true }

        try {
            writer.start()
            reader.start()
            start.countDown()
            writer.join(5_000)
            reader.join(5_000)

            assertFalse("Content writer deadlocked", writer.isAlive)
            assertFalse("Controller reader deadlocked", reader.isAlive)
            failure.get()?.let { throw AssertionError("Concurrent access failed", it) }
        } finally {
            controller.close()
        }
    }

    @Test
    fun concurrentOldContentMutationDuringRebindingDoesNotCorruptListenerIteration() {
        val original = Content("abcdef")
        val replacement = Content("uvwxyz")
        val active = AtomicReference(original)
        val controller = ZeroEditorMultiCursorController(
            contentProvider = { active.get() },
            settingsProvider = {
                ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8)
            },
        )
        val start = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val writer = Thread {
            try {
                start.await()
                repeat(500) {
                    original.insert(0, 0, "x")
                    original.delete(0, 1)
                }
            } catch (throwable: Throwable) {
                failure.compareAndSet(null, throwable)
            }
        }.apply { isDaemon = true }
        val rebinder = Thread {
            try {
                start.await()
                active.set(replacement)
                repeat(250) {
                    controller.snapshot()
                    controller.addCursorAt(1)
                    controller.clearSecondaryCursors()
                }
            } catch (throwable: Throwable) {
                failure.compareAndSet(null, throwable)
            }
        }.apply { isDaemon = true }

        try {
            controller.snapshot()
            assertNotNull(controller.addCursorAt(2))
            writer.start()
            rebinder.start()
            start.countDown()
            writer.join(5_000)
            rebinder.join(5_000)

            assertFalse("Old Content writer deadlocked", writer.isAlive)
            assertFalse("Content rebinding deadlocked", rebinder.isAlive)
            failure.get()?.let { throw AssertionError("Concurrent rebinding failed", it) }
            assertTrue(controller.snapshot().all { it.index in 0..replacement.length })
        } finally {
            controller.close()
        }
    }

    private fun controller(content: Content) = ZeroEditorMultiCursorController(
        contentProvider = { content },
        settingsProvider = { ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 8) },
    )
}

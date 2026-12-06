/*
 * This file is part of zero-Symbol-input-view-V2 Compose.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: AGPL-3.0-only AND GPL-3.0-only AND Apache-2.0
 */
package com.zerostudio.idea.widget.drawer.core

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

/**
 * Nested-scroll adapter for the drawer's shared gesture state machine.
 *
 * The descendant scrollable gets first refusal for downward motion. Only the
 * unconsumed downward remainder is offered to the drawer in post-scroll.
 * Upward motion is offered in pre-scroll while the drawer can still expand.
 *
 * This adapter never owns an independent dragging flag. [DrawerGestureOwnership]
 * is the sole arbiter between this nested-scroll pipeline and direct pointer
 * input; [DrawerStateHolder] remains the sole owner of drawer geometry.
 */
class DrawerNestedScrollConnection(
    private val stateHolder: DrawerStateHolder,
    private val ownership: DrawerGestureOwnership,
    private val minimumFlingVelocityPxPerSecond: Float = 400f,
    /**
     * A nested-scroll gesture may begin only when the host's layout/state allows
     * the child scroll chain to hand movement to the drawer. This predicate is
     * checked only before acquiring the shared gesture lease.
     */
    private val canStartNestedScroll: () -> Boolean = { true }
) : NestedScrollConnection {

    init {
        require(minimumFlingVelocityPxPerSecond.isFinite() &&
            minimumFlingVelocityPxPerSecond >= 0f
        ) { "Minimum fling velocity must be finite and non-negative" }
    }

    private fun acquireOrContinueOwnership(): Boolean {
        if (ownership.isOwnedBy(DrawerGestureOwner.NESTED_SCROLL)) return true
        if (!canStartNestedScroll()) return false
        return ownership.tryAcquire(DrawerGestureOwner.NESTED_SCROLL)
    }

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!acquireOrContinueOwnership()) return Offset.Zero

        val result = stateHolder.dispatchNestedScroll(
            availableDeltaY = available.y,
            childCanScrollBackward = false,
            phase = DrawerNestedScrollPhase.PRE_SCROLL
        )
        return Offset(x = 0f, y = result.consumedDeltaY)
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource
    ): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!acquireOrContinueOwnership()) return Offset.Zero

        val result = stateHolder.dispatchNestedScroll(
            availableDeltaY = available.y,
            childCanScrollBackward = false,
            phase = DrawerNestedScrollPhase.POST_SCROLL
        )
        return Offset(x = 0f, y = result.consumedDeltaY)
    }

    /**
     * Releases only this adapter's lease. The caller decides whether the shared
     * holder should cancel its drag, because another adapter may own the holder.
     */
    fun cancelGesture() {
        ownership.release(DrawerGestureOwner.NESTED_SCROLL)
    }

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity
    ): Velocity {
        if (!ownership.release(DrawerGestureOwner.NESTED_SCROLL)) {
            return Velocity.Zero
        }
        if (!stateHolder.isDragging) return Velocity.Zero

        val heightBeforeSettle = stateHolder.currentHeightPx
        val target = stateHolder.endDrag(
            fingerVelocityY = available.y,
            minimumFlingVelocityPxPerSecond = minimumFlingVelocityPxPerSecond
        )

        return if (target.heightPx != heightBeforeSettle) {
            Velocity(x = 0f, y = available.y)
        } else {
            Velocity.Zero
        }
    }
}

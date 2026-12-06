/*
 * This file is part of zero-Symbol-input-view-V2 Compose.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: AGPL-3.0-only AND GPL-3.0-only AND Apache-2.0
 */
package com.zerostudio.idea.widget.drawer.core

/**
 * Identifies the single input pipeline currently allowed to mutate drawer
 * position. A gesture must acquire ownership before it sends deltas to the
 * [DrawerStateHolder], and must release it on completion or cancellation.
 */
enum class DrawerGestureOwner {
    NONE,
    DIRECT_POINTER,
    NESTED_SCROLL
}

/**
 * Main-thread gesture lease shared by direct pointer input and nested scroll.
 *
 * This deliberately contains no Compose state: ownership is an input-routing
 * concern, not UI state. The Compose host creates one instance per drawer and
 * passes it to every gesture adapter. Acquisition is atomic with respect to
 * the serialized UI-thread callbacks used by Compose input dispatch.
 */
class DrawerGestureOwnership {
    private var currentOwner: DrawerGestureOwner = DrawerGestureOwner.NONE

    val owner: DrawerGestureOwner
        get() = currentOwner

    fun tryAcquire(requestedOwner: DrawerGestureOwner): Boolean {
        require(requestedOwner != DrawerGestureOwner.NONE) {
            "NONE cannot acquire gesture ownership"
        }
        if (currentOwner == requestedOwner) return true
        if (currentOwner != DrawerGestureOwner.NONE) return false
        currentOwner = requestedOwner
        return true
    }

    fun isOwnedBy(requestedOwner: DrawerGestureOwner): Boolean =
        currentOwner == requestedOwner

    fun release(requestedOwner: DrawerGestureOwner): Boolean {
        if (currentOwner != requestedOwner) return false
        currentOwner = DrawerGestureOwner.NONE
        return true
    }

    /** Emergency cleanup for a host-level pointer cancellation/disposal. */
    fun releaseAll() {
        currentOwner = DrawerGestureOwner.NONE
    }
}

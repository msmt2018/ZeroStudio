package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroEditorLineSortingTest {

    @Test
    fun sortsLinesAscendingWithoutChangingDuplicateOrder() {
        assertEquals(
            listOf("alpha", "alpha", "beta", "zeta"),
            ZeroEditorLineSorting.sort(listOf("zeta", "alpha", "beta", "alpha")),
        )
    }

    @Test
    fun sortsCaseInsensitively() {
        assertEquals(
            listOf("Alpha", "alpha", "beta"),
            ZeroEditorLineSorting.sort(
                listOf("beta", "Alpha", "alpha"),
                caseSensitive = false,
            ),
        )
    }

    @Test
    fun sortsDescending() {
        assertEquals(
            listOf("zeta", "beta", "alpha"),
            ZeroEditorLineSorting.sort(
                listOf("alpha", "beta", "zeta"),
                ascending = false,
            ),
        )
    }

    @Test
    fun leavesEmptyAndSingleLineInputsStable() {
        assertEquals(emptyList<String>(), ZeroEditorLineSorting.sort(emptyList()))
        assertEquals(listOf("only"), ZeroEditorLineSorting.sort(listOf("only")))
    }
}

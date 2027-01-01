package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroEditorGitLineMarkerMapperTest {

    @Test
    fun normalizationKeepsOnlyValidDocumentLinesInAscendingOrder() {
        val input = linkedMapOf(
            7 to ZeroEditorGitLineChange.DELETED,
            -1 to ZeroEditorGitLineChange.ADDED,
            2 to ZeroEditorGitLineChange.MODIFIED,
            12 to ZeroEditorGitLineChange.CONFLICTED,
            0 to ZeroEditorGitLineChange.ADDED,
        )

        assertEquals(
            linkedMapOf(
                0 to ZeroEditorGitLineChange.ADDED,
                2 to ZeroEditorGitLineChange.MODIFIED,
                7 to ZeroEditorGitLineChange.DELETED,
            ),
            ZeroEditorGitLineMarkerMapper.normalize(input, lineCount = 8),
        )
    }

    @Test
    fun emptyDocumentRejectsAllLineMarkers() {
        assertEquals(
            emptyMap<Int, ZeroEditorGitLineChange>(),
            ZeroEditorGitLineMarkerMapper.normalize(
                mapOf(0 to ZeroEditorGitLineChange.ADDED),
                lineCount = 0,
            ),
        )
    }

    @Test
    fun normalizationDoesNotMutateCallerSnapshot() {
        val input = mutableMapOf(1 to ZeroEditorGitLineChange.MODIFIED)
        val normalized = ZeroEditorGitLineMarkerMapper.normalize(input, lineCount = 3)

        input[2] = ZeroEditorGitLineChange.ADDED

        assertEquals(mapOf(1 to ZeroEditorGitLineChange.MODIFIED), normalized)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeLineCountIsRejected() {
        ZeroEditorGitLineMarkerMapper.normalize(emptyMap(), lineCount = -1)
    }
}

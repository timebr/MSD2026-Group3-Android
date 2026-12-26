package com.example.oweowe.ui.sync

import com.example.oweowe.data.model.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusUiStateTest {

    @Test
    fun countsOnlyPendingAndFailedWrites() {
        val state = SyncStatusUiState.from(
            mapOf(
                "a" to SyncStatus.PENDING,
                "b" to SyncStatus.PENDING,
                "c" to SyncStatus.FAILED,
                "d" to SyncStatus.SYNCED,
            ),
        )

        assertEquals(2, state.pending)
        assertEquals(1, state.failed)
        assertTrue(state.hasIssues)
    }

    @Test
    fun allSyncedHidesTheBanner() {
        val state = SyncStatusUiState.from(mapOf("a" to SyncStatus.SYNCED))

        assertEquals(0, state.pending)
        assertEquals(0, state.failed)
        assertFalse(state.hasIssues)
    }
}

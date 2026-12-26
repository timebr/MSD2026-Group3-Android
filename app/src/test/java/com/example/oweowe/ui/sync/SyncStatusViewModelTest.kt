package com.example.oweowe.ui.sync

import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.sync.SyncEvent
import com.example.oweowe.sync.SyncStatusStore
import com.example.oweowe.ui.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncStatusViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun store() = SyncStatusStore { 0L }

    private fun CoroutineScope.observeUiState(viewModel: SyncStatusViewModel) {
        launch(mainDispatcherRule.dispatcher) { viewModel.uiState.collect { } }
    }

    @Test
    fun dismissFailedRemovesStatusAndDoesNotReappearAfterRotation() = runTest {
        val store = store()
        val beforeRotation = SyncStatusViewModel(store)
        backgroundScope.observeUiState(beforeRotation)

        store.markPending("e1", "Dinner")
        store.markFailed("e1")

        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.FAILED), beforeRotation.failedEvent.value)
        assertEquals(1, beforeRotation.uiState.value.failed)

        beforeRotation.dismissFailed()

        assertNull(beforeRotation.failedEvent.value)
        assertFalse("e1" in store.statuses.value)
        assertEquals(0, beforeRotation.uiState.value.failed)

        // A new ViewModel instance on the same store simulates rotation.
        val afterRotation = SyncStatusViewModel(store)
        backgroundScope.observeUiState(afterRotation)
        assertNull(afterRotation.failedEvent.value)

        store.markPending("e2", "Flat")
        store.markFailed("e2")

        assertEquals(SyncEvent("e2", "Flat", SyncStatus.FAILED), afterRotation.failedEvent.value)
        assertEquals(1, afterRotation.uiState.value.failed)
    }

    @Test
    fun dismissFailedShowsNextEventAndKeepsItsStatus() = runTest {
        val store = store()
        val viewModel = SyncStatusViewModel(store)
        backgroundScope.observeUiState(viewModel)

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        store.markPending("e2", "Flat")
        store.markFailed("e2")

        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.FAILED), viewModel.failedEvent.value)

        viewModel.dismissFailed()

        assertFalse("e1" in store.statuses.value)
        assertEquals(SyncStatus.FAILED, store.statuses.value["e2"])
        assertEquals(SyncEvent("e2", "Flat", SyncStatus.FAILED), viewModel.failedEvent.value)
        assertEquals(1, viewModel.uiState.value.failed)
    }

    @Test
    fun failedEventClearsWhenTheWriteFinallySynced() = runTest {
        val store = store()
        val viewModel = SyncStatusViewModel(store)

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        assertTrue(viewModel.failedEvent.value != null)

        store.markPending("e1", "Dinner")
        store.markSynced("e1")

        assertNull(viewModel.failedEvent.value)
        assertEquals(0, viewModel.uiState.value.failed)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.SYNCED), viewModel.recentSynced.value)
    }

    @Test
    fun duplicateFailedEventsAreNotQueuedTwice() = runTest {
        val store = store()
        val viewModel = SyncStatusViewModel(store)

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        store.markFailed("e1")

        viewModel.dismissFailed()

        assertNull(viewModel.failedEvent.value)
        assertEquals(0, viewModel.uiState.value.failed)
    }
}

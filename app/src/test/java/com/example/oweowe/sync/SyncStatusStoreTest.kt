package com.example.oweowe.sync

import com.example.oweowe.data.model.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncStatusStoreTest {

    private var clock = 0L

    private fun store() = SyncStatusStore { clock }

    @Test
    fun metadataFallsBackToPendingOrSynced() {
        val store = store()
        assertEquals(SyncStatus.PENDING, store.statusFor("e1", metadataHasPendingWrites = true))
        assertEquals(SyncStatus.SYNCED, store.statusFor("e1", metadataHasPendingWrites = false))
    }

    @Test
    fun failedStatusOverridesMetadata() {
        val store = store()
        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        assertEquals(SyncStatus.FAILED, store.statusFor("e1", metadataHasPendingWrites = false))
    }

    @Test
    fun pendingToSyncedAfterThresholdEmitsOneBackgroundSyncEvent() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        clock += SyncStatusStore.BACKGROUND_SYNC_THRESHOLD_MS
        store.markSynced("e1")
        collector.cancel()

        assertEquals(1, events.size)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.SYNCED), events.single())
    }

    @Test
    fun fastOnlineWriteDoesNotEmit() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        clock += SyncStatusStore.BACKGROUND_SYNC_THRESHOLD_MS - 1
        store.markSynced("e1")
        collector.cancel()

        assertTrue(events.isEmpty())
    }

    @Test
    fun failedThenSyncedAlsoEmits() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        clock += 1
        store.markSynced("e1")
        collector.cancel()

        assertEquals(2, events.size)
        assertEquals(SyncStatus.FAILED, events.first().status)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.SYNCED), events.last())
    }

    @Test
    fun failedRetryThatSyncsQuicklyStillEmits() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        store.markPending("e1", "Dinner")
        clock += 10
        store.markSynced("e1")
        collector.cancel()

        assertEquals(2, events.size)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.FAILED), events.first())
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.SYNCED), events.last())
    }

    @Test
    fun repeatedPendingKeepsTheFirstTimestamp() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        clock += 600
        store.markPending("e1", "Dinner")
        clock += 500
        store.markSynced("e1")
        collector.cancel()

        assertEquals(1, events.size)
    }

    @Test
    fun forcedBackgroundPendingEmitsEvenWhenItSyncsImmediately() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner", forceBackground = true)
        store.markPending("e1", "Dinner")
        store.markSynced("e1")
        collector.cancel()

        assertEquals(1, events.size)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.SYNCED), events.single())
    }

    @Test
    fun markFailedEmitsOneFailedEventAndRemoveClearsStatus() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markPending("e1", "Dinner")
        store.markFailed("e1")
        assertEquals(1, events.size)
        assertEquals(SyncEvent("e1", "Dinner", SyncStatus.FAILED), events.single())
        assertEquals(SyncStatus.FAILED, store.statusFor("e1", metadataHasPendingWrites = false))

        store.remove("e1")
        assertEquals(SyncStatus.SYNCED, store.statusFor("e1", metadataHasPendingWrites = false))
        collector.cancel()
    }

    @Test
    fun syncedWithoutPendingDoesNotEmit() = runTest {
        val store = store()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.markSynced("e1")
        collector.cancel()

        assertTrue(events.isEmpty())
    }
}

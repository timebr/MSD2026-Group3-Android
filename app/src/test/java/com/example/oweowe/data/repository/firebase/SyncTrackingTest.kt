package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.sync.SyncEvent
import com.example.oweowe.sync.SyncStatusStore
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncTrackingTest {

    private var clock = 0L
    private val store = SyncStatusStore { clock }

    @Test
    fun successMarksSynced() {
        store.trackWrite("g1", "Flat", Tasks.forResult<Void>(null))

        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun pendingIsVisibleUntilCompletion() {
        val source = TaskCompletionSource<Void>()

        store.trackWrite("g1", "Flat", source.task)
        assertEquals(SyncStatus.PENDING, store.statusFor("g1", metadataHasPendingWrites = true))

        source.setResult(null)
        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun failureMarksFailed() {
        store.trackWrite(
            "g1",
            "Flat",
            Tasks.forException<Void>(IllegalStateException("offline")),
        )

        assertEquals(SyncStatus.FAILED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun failedWriteThatLaterSyncsEmitsNfr5Event() = runTest {
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.events.collect { events += it }
        }

        store.trackWrite(
            "g1",
            "Flat",
            Tasks.forException<Void>(IllegalStateException("offline")),
        )
        store.trackWrite("g1", "Flat", Tasks.forResult<Void>(null))
        collector.cancel()

        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
        assertEquals(2, events.size)
        assertEquals(SyncEvent("g1", "Flat", SyncStatus.FAILED), events.first())
        assertEquals(SyncEvent("g1", "Flat", SyncStatus.SYNCED), events.last())
    }

    @Test
    fun idempotentResultSettlesPendingWithoutMarkingFailed() {
        store.markPending("g1", "Flat")
        store.markIdempotent("g1")

        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun idempotentResultLeavesNonPendingStatusUntouched() {
        store.markFailed("g1")
        store.markIdempotent("g1")

        assertEquals(SyncStatus.FAILED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun awaitedWriteTracksPendingAndSynced() = runTest {
        val source = TaskCompletionSource<Void>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.trackAwait("g1", "Flat", source.task)
        }

        assertEquals(SyncStatus.PENDING, store.statusFor("g1", metadataHasPendingWrites = true))

        source.setResult(null)
        job.join()

        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun cancelledAwaitStillMarksTheWriteSyncedWhenTheTaskCompletes() = runTest {
        val source = TaskCompletionSource<Void>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            store.trackAwait("g1", "Flat", source.task)
        }
        assertEquals(SyncStatus.PENDING, store.statusFor("g1", metadataHasPendingWrites = true))

        job.cancel()
        source.setResult(null)

        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun awaitedFailureMarksFailedAndRethrows() = runTest {
        val error = IllegalStateException("boom")

        val thrown = runCatching {
            store.trackAwait("g1", "Flat", Tasks.forException<Void>(error))
        }.exceptionOrNull()

        assertEquals("boom", thrown?.message)
        assertEquals(SyncStatus.FAILED, store.statusFor("g1", metadataHasPendingWrites = false))
    }
}

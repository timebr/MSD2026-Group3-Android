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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
        assertEquals(1, events.size)
        assertEquals(SyncEvent("g1", "Flat", SyncStatus.SYNCED), events.single())
    }

    @Test
    fun awaitedWriteTracksPendingAndSynced() = runTest {
        var completed = false

        store.trackAwait("g1", "Flat") {
            assertEquals(SyncStatus.PENDING, store.statusFor("g1", metadataHasPendingWrites = true))
            completed = true
        }

        assertTrue(completed)
        assertEquals(SyncStatus.SYNCED, store.statusFor("g1", metadataHasPendingWrites = false))
    }

    @Test
    fun awaitedFailureMarksFailedAndRethrows() = runTest {
        val error = IllegalStateException("boom")

        val thrown = runCatching {
            store.trackAwait("g1", "Flat") { throw error }
        }.exceptionOrNull()

        assertSame(error, thrown)
        assertEquals(SyncStatus.FAILED, store.statusFor("g1", metadataHasPendingWrites = false))
    }
}

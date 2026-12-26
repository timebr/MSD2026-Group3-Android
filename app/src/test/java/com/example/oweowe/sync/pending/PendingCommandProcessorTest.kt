package com.example.oweowe.sync.pending

import com.example.oweowe.data.connectivity.AlwaysOfflineObserver
import com.example.oweowe.data.connectivity.AlwaysOnlineObserver
import com.example.oweowe.data.connectivity.ConnectivityObserver
import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.data.model.User
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.GroupRepository
import com.example.oweowe.data.repository.fake.FakeBackend
import com.example.oweowe.data.repository.fake.FakeGroupRepository
import com.example.oweowe.data.repository.fake.SeedData
import com.example.oweowe.sync.SyncEvent
import com.example.oweowe.sync.SyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PendingCommandProcessorTest {

    private fun backend(scope: CoroutineScope) =
        FakeBackend(startSignedInAs = SeedData.TIM, scope = scope).apply { delayMs = 0 }

    private fun processor(
        queue: PendingCommandQueue,
        groupRepository: GroupRepository,
        syncStatusStore: SyncStatusStore,
        connectivity: ConnectivityObserver,
        scope: CoroutineScope,
    ) = PendingCommandProcessor(
        queue = queue,
        groupRepository = groupRepository,
        syncStatusStore = syncStatusStore,
        connectivity = connectivity,
        scope = scope,
        retryDelaysMs = listOf(0L, 0L, 0L),
    )

    @Test
    fun enqueue_showsPendingUntilTheCommandIsReplayed() = runTest {
        val db = backend(backgroundScope)
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            FakeGroupRepository(db),
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )

        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")

        val command = queue.snapshot().single()
        assertEquals(SyncStatus.PENDING, status.statuses.value["pending:${command.id}"])
    }

    @Test
    fun drain_addsTheMemberAndMarksTheWriteSynced() = runTest {
        val db = backend(backgroundScope)
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            FakeGroupRepository(db),
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")

        processor.drain()

        assertTrue(db.isMember(SeedData.FLAT, SeedData.MAJA))
        assertTrue(queue.snapshot().isEmpty())
        assertEquals(SyncStatus.SYNCED, status.statuses.value.values.single())
    }

    @Test
    fun transientNetworkFailure_isRetriedAndThenSynced() = runTest {
        val db = backend(backgroundScope).apply { failNextWith = ErrorReason.NETWORK }
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            FakeGroupRepository(db),
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")

        processor.drain()

        assertTrue(db.isMember(SeedData.FLAT, SeedData.MAJA))
        assertTrue(queue.snapshot().isEmpty())
        assertEquals(SyncStatus.SYNCED, status.statuses.value.values.single())
    }

    @Test
    fun networkFailureAfterAllRetries_marksFailedAndKeepsTheCommand() = runTest {
        val db = backend(backgroundScope)
        val failingGroups = object : GroupRepository by FakeGroupRepository(db) {
            override suspend fun addMemberByEmail(groupId: String, email: String, statusId: String?): AppResult<User> =
                AppResult.Error(ErrorReason.NETWORK)
        }
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            failingGroups,
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")

        processor.drain()

        assertEquals(SyncStatus.FAILED, status.statuses.value.values.single())
        assertEquals(1, queue.snapshot().size)
        assertTrue(!db.isMember(SeedData.FLAT, SeedData.MAJA))
    }

    @Test
    fun alreadyMember_isIdempotentSuccess() = runTest {
        val db = backend(backgroundScope)
        val groups = FakeGroupRepository(db)
        groups.addMemberByEmail(SeedData.FLAT, "maja@test.dk")
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            groups,
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")

        processor.drain()

        assertTrue(queue.snapshot().isEmpty())
        assertEquals(SyncStatus.SYNCED, status.statuses.value.values.single())
        assertEquals(1, db.groups.value.single { it.id == SeedData.FLAT }.memberIds.count { it == SeedData.MAJA })
    }

    @Test
    fun permanentFailure_isDroppedAndMarkedFailed() = runTest {
        val db = backend(backgroundScope)
        val status = SyncStatusStore()
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(
            queue,
            FakeGroupRepository(db),
            status,
            AlwaysOfflineObserver,
            backgroundScope,
        )
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "nobody@test.dk")

        processor.drain()

        assertTrue(queue.snapshot().isEmpty())
        assertEquals(SyncStatus.FAILED, status.statuses.value.values.single())
    }

    @Test
    fun offlineAddMember_usesOneStatusKeyAndOneBackgroundSyncEvent() = runTest {
        var clock = 0L
        val db = backend(backgroundScope).apply { failNextWith = ErrorReason.NETWORK }
        val status = SyncStatusStore { clock }
        val delegate = FakeGroupRepository(db)
        val trackingGroups = object : GroupRepository by delegate {
            override suspend fun addMemberByEmail(
                groupId: String,
                email: String,
                statusId: String?,
            ): AppResult<User> {
                val key = statusId ?: "group:$groupId:member:${email.trim().lowercase()}"
                status.markPending(key, "Member $email")
                val result = delegate.addMemberByEmail(groupId, email, statusId)
                if (result is AppResult.Success) {
                    status.markSynced(key)
                } else if (statusId == null) {
                    status.markFailed(key)
                }
                return result
            }
        }
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            status.events.collect { events += it }
        }

        assertEquals(
            ErrorReason.NETWORK,
            (trackingGroups.addMemberByEmail(SeedData.FLAT, "maja@test.dk") as AppResult.Error).reason,
        )
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val processor = processor(queue, trackingGroups, status, AlwaysOfflineObserver, backgroundScope)
        processor.enqueueAddMember(SeedData.FLAT, MemberLookup.EMAIL, "maja@test.dk")
        val command = queue.snapshot().single()
        clock += SyncStatusStore.BACKGROUND_SYNC_THRESHOLD_MS
        processor.drain()
        collector.cancel()

        assertEquals(SyncStatus.SYNCED, status.statuses.value["pending:${command.id}"])
        assertEquals(1, status.statuses.value.size)
        assertEquals(1, events.count { it.status == SyncStatus.SYNCED })
        assertTrue(db.isMember(SeedData.FLAT, SeedData.MAJA))
    }

    @Test
    fun start_replaysCommandsPersistedFromAPreviousProcess() = runTest {
        val db = backend(backgroundScope)
        val store = InMemoryPendingCommandStore(
            listOf(
                PendingCommand.AddMember(
                    groupId = SeedData.FLAT,
                    lookup = MemberLookup.EMAIL,
                    query = "maja@test.dk",
                ),
            ),
        )
        val queue = PendingCommandQueue(store)
        val status = SyncStatusStore()
        val events = mutableListOf<SyncEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            status.events.collect { events += it }
        }
        val processor = processor(
            queue,
            FakeGroupRepository(db),
            status,
            AlwaysOnlineObserver,
            this,
        )

        processor.start()
        advanceUntilIdle()
        collector.cancel()

        assertTrue(db.isMember(SeedData.FLAT, SeedData.MAJA))
        assertTrue(queue.snapshot().isEmpty())
        assertEquals(1, events.count { it.status == SyncStatus.SYNCED })
    }
}

package com.example.oweowe.sync.pending

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingCommandQueueTest {

    @Test
    fun enqueue_persistsTheCommandForANewQueueInstance() = runTest {
        val store = InMemoryPendingCommandStore()
        val command = PendingCommand.AddMember(
            groupId = "g1",
            lookup = MemberLookup.EMAIL,
            query = "maja@test.dk",
        )

        PendingCommandQueue(store).enqueue(command)

        assertEquals(listOf(command), PendingCommandQueue(store).snapshot())
    }

    @Test
    fun enqueue_sameTargetTwice_keepsOneCommand() = runTest {
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val first = PendingCommand.AddMember(
            groupId = "g1",
            lookup = MemberLookup.EMAIL,
            query = "Maja@Test.dk",
        )
        val duplicate = PendingCommand.AddMember(
            groupId = "g1",
            lookup = MemberLookup.EMAIL,
            query = "maja@test.dk",
        )

        queue.enqueue(first)
        val queued = queue.enqueue(duplicate)

        assertEquals(first, queued)
        assertEquals(listOf(first), queue.snapshot())
    }

    @Test
    fun enqueue_phoneFormattingDeduplicates() = runTest {
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        queue.enqueue(
            PendingCommand.AddMember(
                groupId = "g1",
                lookup = MemberLookup.PHONE,
                query = "+45 44 44 44 44",
            ),
        )

        queue.enqueue(
            PendingCommand.AddMember(
                groupId = "g1",
                lookup = MemberLookup.PHONE,
                query = "4544444444",
            ),
        )

        assertEquals(1, queue.snapshot().size)
    }

    @Test
    fun remove_deletesOnlyThatCommand() = runTest {
        val queue = PendingCommandQueue(InMemoryPendingCommandStore())
        val first = queue.enqueue(
            PendingCommand.AddMember(groupId = "g1", lookup = MemberLookup.EMAIL, query = "maja@test.dk"),
        )
        val second = queue.enqueue(
            PendingCommand.AddMember(groupId = "g2", lookup = MemberLookup.EMAIL, query = "maja@test.dk"),
        )

        queue.remove(first.id)

        assertEquals(listOf(second), queue.snapshot())
        assertTrue(queue.snapshot().none { it.id == first.id })
    }
}

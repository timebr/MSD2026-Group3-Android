package com.example.oweowe.sync.pending

import com.example.oweowe.domain.normalizePhone
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Stores commands until a replay can finish. Enqueueing the same target twice
 * returns the command already in the queue, so a double tap cannot add the same
 * person twice after two offline attempts.
 */
class PendingCommandQueue(
    private val store: PendingCommandStore,
) {

    private val mutex = Mutex()

    suspend fun enqueue(command: PendingCommand): PendingCommand = mutex.withLock {
        val commands = store.read()
        commands.firstOrNull { it.sameTarget(command) } ?: command.also {
            store.write(commands + it)
        }
    }

    suspend fun snapshot(): List<PendingCommand> = mutex.withLock { store.read() }

    suspend fun remove(commandId: String) = mutex.withLock {
        store.write(store.read().filterNot { it.id == commandId })
    }

    private fun PendingCommand.sameTarget(other: PendingCommand): Boolean = when {
        this !is PendingCommand.AddMember || other !is PendingCommand.AddMember -> false
        groupId != other.groupId || lookup != other.lookup -> false
        else -> normalize(lookup, query) == normalize(other.lookup, other.query)
    }

    private fun normalize(lookup: MemberLookup, query: String): String = when (lookup) {
        MemberLookup.EMAIL -> query.trim().lowercase()
        MemberLookup.PHONE -> normalizePhone(query)
    }
}

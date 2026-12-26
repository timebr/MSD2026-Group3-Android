package com.example.oweowe.sync.pending

import com.example.oweowe.data.connectivity.ConnectivityObserver
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.GroupRepository
import com.example.oweowe.domain.normalizePhone
import com.example.oweowe.sync.SyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Replays commands whose lookup needs a network. The connectivity observer
 * triggers a drain on reconnect and after a restart; a command is retried three
 * times with 1 s / 2 s / 4 s backoff before it is marked FAILED. FAILED commands
 * stay in the queue so the next reconnect or app start can try again (NFR1,
 * NFR4, NFR5).
 */
class PendingCommandProcessor(
    private val queue: PendingCommandQueue,
    private val groupRepository: GroupRepository,
    private val syncStatusStore: SyncStatusStore,
    private val connectivity: ConnectivityObserver,
    private val scope: CoroutineScope,
    private val retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS,
) : PendingMemberAdder {

    private val drainMutex = Mutex()

    fun start() {
        scope.launch {
            queue.snapshot().forEach {
                syncStatusStore.markPending(statusKey(it), label(it), forceBackground = true)
            }
            connectivity.isOnline
                .catch { /* Keep the queue; the next app start retries it. */ }
                .collect { online ->
                    if (online) drain()
                }
        }
    }

    override suspend fun enqueueAddMember(
        groupId: String,
        lookup: MemberLookup,
        query: String,
    ) {
        val queued = queue.enqueue(
            PendingCommand.AddMember(
                groupId = groupId,
                lookup = lookup,
                query = query,
            ),
        )
        syncStatusStore.remove(lookupStatusKey(groupId, lookup, query))
        syncStatusStore.markPending(statusKey(queued), label(queued))
        scope.launch {
            val online = connectivity.isOnline
                .catch { emit(false) }
                .first()
            if (online) drain()
        }
    }

    suspend fun drain() = drainMutex.withLock {
        queue.snapshot().forEach { command ->
            when (command) {
                is PendingCommand.AddMember -> processAddMember(command)
            }
        }
    }

    private suspend fun processAddMember(command: PendingCommand.AddMember) {
        var retry = 0
        while (true) {
            val result = when (command.lookup) {
                MemberLookup.EMAIL -> groupRepository.addMemberByEmail(
                    command.groupId,
                    command.query,
                    statusId = statusKey(command),
                )
                MemberLookup.PHONE -> groupRepository.addMemberByPhone(
                    command.groupId,
                    command.query,
                    statusId = statusKey(command),
                )
            }
            when {
                result is AppResult.Success || result.reasonOrNull() == ErrorReason.ALREADY_MEMBER -> {
                    queue.remove(command.id)
                    syncStatusStore.markSynced(statusKey(command))
                    return
                }

                result.reasonOrNull() == ErrorReason.NETWORK && retry < retryDelaysMs.size -> {
                    delay(retryDelaysMs[retry])
                    retry++
                }

                else -> {
                    if (result.reasonOrNull() != ErrorReason.NETWORK) queue.remove(command.id)
                    syncStatusStore.markFailed(statusKey(command))
                    return
                }
            }
        }
    }

    private fun AppResult<*>.reasonOrNull(): ErrorReason? =
        (this as? AppResult.Error)?.reason

    private fun statusKey(command: PendingCommand): String = "pending:${command.id}"

    private fun lookupStatusKey(groupId: String, lookup: MemberLookup, query: String): String =
        "group:$groupId:member:" + when (lookup) {
            MemberLookup.EMAIL -> query.trim().lowercase()
            MemberLookup.PHONE -> normalizePhone(query)
        }

    private fun label(command: PendingCommand): String = when (command) {
        is PendingCommand.AddMember -> "Member addition"
    }

    private companion object {
        val DEFAULT_RETRY_DELAYS_MS = listOf(1_000L, 2_000L, 4_000L)
    }
}

package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.sync.SyncStatusStore
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.TimeoutCancellationException
import java.util.concurrent.Executor

private val directExecutor = Executor { it.run() }

/**
 * Records a fire-and-forget Firestore write in [SyncStatusStore] before the
 * server answers, so every write has a visible PENDING/SYNCED/FAILED state
 * (NFR4). The direct executor keeps the store update on the completing thread;
 * the store is thread-safe and the callback never needs the main looper.
 */
internal fun SyncStatusStore.trackWrite(documentId: String, label: String, task: Task<Void>) {
    markPending(documentId, label)
    task.addOnSuccessListener(directExecutor) { markSynced(documentId) }
        .addOnFailureListener(directExecutor) { markFailed(documentId) }
}

/**
 * An idempotent result such as ALREADY_MEMBER leaves the status alone unless it
 * was still PENDING, in which case it settles as SYNCED instead of FAILED.
 */
internal fun SyncStatusStore.markIdempotent(documentId: String) {
    if (statuses.value[documentId] == SyncStatus.PENDING) markSynced(documentId)
}

/**
 * Tracks an awaited Firestore write so its status is visible while it is in
 * flight. The status is tied to the task, not to the caller's coroutine: a
 * screen that leaves and cancels the coroutine after starting the write must
 * not leave the banner stuck on PENDING.
 */
internal suspend fun SyncStatusStore.trackAwait(
    documentId: String,
    label: String,
    task: Task<Void>,
) {
    trackWrite(documentId, label, task)
    try {
        task.awaitWithTimeout()
    } catch (e: TimeoutCancellationException) {
        markFailed(documentId)
        throw e
    }
}

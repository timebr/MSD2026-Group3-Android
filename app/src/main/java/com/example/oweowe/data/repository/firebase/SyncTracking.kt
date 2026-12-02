package com.example.oweowe.data.repository.firebase

import com.example.oweowe.sync.SyncStatusStore
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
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

/** Tracks an awaited Firestore write so its status is visible while it is in flight. */
internal suspend fun SyncStatusStore.trackAwait(
    documentId: String,
    label: String,
    block: suspend () -> Unit,
) {
    markPending(documentId, label)
    try {
        block()
        markSynced(documentId)
    } catch (e: TimeoutCancellationException) {
        markFailed(documentId)
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        markFailed(documentId)
        throw e
    }
}

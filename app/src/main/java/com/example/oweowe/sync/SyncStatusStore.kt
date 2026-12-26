package com.example.oweowe.sync

import com.example.oweowe.data.model.SyncStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/** A write reached the server after being queued in the background or failed (NFR4, NFR5). */
data class SyncEvent(
    val documentId: String,
    val label: String,
    val status: SyncStatus,
)

/**
 * Keeps the status of writes made by this process. Firestore's snapshot
 * metadata already says whether a document has pending writes; this store adds
 * the failed state and a one-off event when a write that was queued in the
 * background or failed finally succeeds.
 *
 * A write that succeeds while the device is online is deliberately not an NFR5
 * event: notifying for every fast write would spam the user. A write counts as
 * background work when it stayed PENDING for at least
 * [BACKGROUND_SYNC_THRESHOLD_MS] or passed through FAILED.
 */
class SyncStatusStore(
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val _statuses = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, SyncStatus>> = _statuses.asStateFlow()

    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    private val labels = ConcurrentHashMap<String, String>()
    private val pendingSince = ConcurrentHashMap<String, Long>()
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val backgroundPending = ConcurrentHashMap.newKeySet<String>()

    fun markPending(documentId: String, label: String, forceBackground: Boolean = false) {
        labels[documentId] = label
        if (forceBackground) backgroundPending += documentId
        if (_statuses.value[documentId] != SyncStatus.PENDING) {
            pendingSince[documentId] = now()
        }
        setStatus(documentId, SyncStatus.PENDING)
    }

    fun markSynced(documentId: String) {
        val previous = _statuses.value[documentId]
        val startedAt = pendingSince.remove(documentId)
        val wasFailed = failed.remove(documentId) || previous == SyncStatus.FAILED
        val wasForcedBackground = backgroundPending.remove(documentId)
        setStatus(documentId, SyncStatus.SYNCED)
        val wasQueuedInBackground = previous == SyncStatus.PENDING &&
            startedAt != null &&
            now() - startedAt >= BACKGROUND_SYNC_THRESHOLD_MS
        if (wasFailed || wasQueuedInBackground || wasForcedBackground) {
            _events.tryEmit(
                SyncEvent(documentId, labels[documentId] ?: documentId, SyncStatus.SYNCED),
            )
        }
    }

    fun markFailed(documentId: String) {
        val previous = _statuses.value[documentId]
        pendingSince.remove(documentId)
        backgroundPending.remove(documentId)
        failed += documentId
        setStatus(documentId, SyncStatus.FAILED)
        if (previous != SyncStatus.FAILED) {
            _events.tryEmit(
                SyncEvent(documentId, labels[documentId] ?: documentId, SyncStatus.FAILED),
            )
        }
    }

    fun remove(documentId: String) {
        labels.remove(documentId)
        pendingSince.remove(documentId)
        backgroundPending.remove(documentId)
        failed -= documentId
        _statuses.update { it - documentId }
    }

    fun statusFor(documentId: String, metadataHasPendingWrites: Boolean): SyncStatus =
        _statuses.value[documentId]
            ?: if (metadataHasPendingWrites) SyncStatus.PENDING else SyncStatus.SYNCED

    private fun setStatus(documentId: String, status: SyncStatus) =
        _statuses.update { it + (documentId to status) }

    companion object {
        /** A write pending for this long is treated as background work for NFR5. */
        const val BACKGROUND_SYNC_THRESHOLD_MS = 1_000L
    }
}

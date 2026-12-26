package com.example.oweowe.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.oweowe.AppContainer
import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.sync.SyncEvent
import com.example.oweowe.sync.SyncStatusStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** App-wide count of writes that are still on their way or failed (NFR4). */
data class SyncStatusUiState(
    val pending: Int = 0,
    val failed: Int = 0,
) {
    val hasIssues: Boolean get() = pending > 0 || failed > 0

    companion object {
        fun from(statuses: Map<String, SyncStatus>): SyncStatusUiState = SyncStatusUiState(
            pending = statuses.values.count { it == SyncStatus.PENDING },
            failed = statuses.values.count { it == SyncStatus.FAILED },
        )
    }
}

/**
 * Watches every write tracked in [SyncStatusStore] so one banner can report
 * pending/failed/synced work on any screen (NFR4, NFR5).
 *
 * Failed events are queued here rather than in the banner's `remember` state,
 * so dismissing one removes its failed status from the store and survives
 * configuration changes (rotation). Events are identified by their documentId.
 */
class SyncStatusViewModel(private val syncStatusStore: SyncStatusStore) : ViewModel() {

    val uiState: StateFlow<SyncStatusUiState> = syncStatusStore.statuses
        .map(SyncStatusUiState::from)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SyncStatusUiState(),
        )

    private val failedQueue = ArrayDeque<SyncEvent>()
    private val _failedEvent = MutableStateFlow<SyncEvent?>(null)
    val failedEvent: StateFlow<SyncEvent?> = _failedEvent.asStateFlow()

    private val recentSyncedQueue = ArrayDeque<SyncEvent>()
    private val _recentSynced = MutableStateFlow<SyncEvent?>(null)
    val recentSynced: StateFlow<SyncEvent?> = _recentSynced.asStateFlow()
    private var clearJob: Job? = null

    init {
        // Restore any failures that were already in the store before this
        // ViewModel was created, without replaying dismissed ones.
        syncStatusStore.statuses.value
            .filterValues { it == SyncStatus.FAILED }
            .keys
            .forEach { failedQueue.addLast(SyncEvent(it, it, SyncStatus.FAILED)) }

        viewModelScope.launch {
            syncStatusStore.statuses.collect { refreshFailedBanner() }
        }
        viewModelScope.launch {
            syncStatusStore.events.collect { event ->
                if (event.status == SyncStatus.FAILED) {
                    val alreadyKnown = _failedEvent.value?.documentId == event.documentId ||
                        failedQueue.any { it.documentId == event.documentId }
                    if (!alreadyKnown) failedQueue.addLast(event)
                    refreshFailedBanner()
                } else if (event.status == SyncStatus.SYNCED) {
                    refreshFailedBanner()
                    recentSyncedQueue.addLast(event)
                    if (_recentSynced.value == null) showNextRecentSynced()
                }
            }
        }
    }

    /** Removes the failed status behind the current banner and shows the next failure, if any. */
    fun dismissFailed() {
        val current = _failedEvent.value ?: return
        syncStatusStore.remove(current.documentId)
        refreshFailedBanner()
    }

    fun dismissRecentSynced() {
        clearJob?.cancel()
        showNextRecentSynced()
    }

    /**
     * Keeps the failed event queue in sync with the store by documentId, so a
     * failure that was dismissed or recovered is never shown again.
     */
    private fun refreshFailedBanner() {
        val failedIds = syncStatusStore.statuses.value
            .filterValues { it == SyncStatus.FAILED }
            .keys
        failedQueue.removeAll { it.documentId !in failedIds }
        if (_failedEvent.value?.documentId !in failedIds) {
            _failedEvent.value = null
        }
        if (_failedEvent.value == null) showNextFailed()
    }

    private fun showNextFailed() {
        if (_failedEvent.value != null) return
        _failedEvent.value = failedQueue.removeFirstOrNull()
    }

    private fun showNextRecentSynced() {
        val next = recentSyncedQueue.removeFirstOrNull()
        _recentSynced.value = next
        if (next == null) return
        clearJob = viewModelScope.launch {
            delay(SYNCED_BANNER_AUTO_DISMISS_MS)
            if (_recentSynced.value?.documentId == next.documentId &&
                _recentSynced.value?.label == next.label
            ) {
                showNextRecentSynced()
            }
        }
    }

    companion object {
        private const val SYNCED_BANNER_AUTO_DISMISS_MS = 10_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { SyncStatusViewModel(container.syncStatusStore) }
            }
    }
}

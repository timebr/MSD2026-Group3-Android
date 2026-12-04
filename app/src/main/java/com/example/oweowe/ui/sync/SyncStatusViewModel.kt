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
 */
class SyncStatusViewModel(syncStatusStore: SyncStatusStore) : ViewModel() {

    val uiState: StateFlow<SyncStatusUiState> = syncStatusStore.statuses
        .map(SyncStatusUiState::from)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SyncStatusUiState(),
        )

    private val recentSyncedQueue = ArrayDeque<SyncEvent>()
    private val _recentSynced = MutableStateFlow<SyncEvent?>(null)
    val recentSynced: StateFlow<SyncEvent?> = _recentSynced.asStateFlow()
    private var clearJob: Job? = null

    init {
        viewModelScope.launch {
            syncStatusStore.events.collect { event ->
                if (event.status == SyncStatus.SYNCED) {
                    recentSyncedQueue.addLast(event)
                    if (_recentSynced.value == null) showNextRecentSynced()
                }
            }
        }
    }

    fun dismissRecentSynced() {
        clearJob?.cancel()
        showNextRecentSynced()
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

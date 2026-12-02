package com.example.oweowe.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.oweowe.AppContainer
import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.sync.SyncStatusStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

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
 * pending/failed work on any screen (NFR4). Pure local state: no network read,
 * so it never adds a load-error path of its own.
 */
class SyncStatusViewModel(syncStatusStore: SyncStatusStore) : ViewModel() {

    val uiState: StateFlow<SyncStatusUiState> = syncStatusStore.statuses
        .map(SyncStatusUiState::from)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SyncStatusUiState(),
        )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { SyncStatusViewModel(container.syncStatusStore) }
            }
    }
}

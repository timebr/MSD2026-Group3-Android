package com.example.oweowe.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.oweowe.R
import com.example.oweowe.sync.SyncEvent
import com.example.oweowe.ui.sync.SyncStatusUiState
import kotlinx.coroutines.delay

private const val FAILED_BANNER_AUTO_DISMISS_MS = 10_000L

/**
 * App-wide pending/failed indicator, shown above the bottom bar on every
 * screen. Pending work stays visible until synced; failed work can be dismissed
 * and auto-hides after a short delay so it does not block the UI (NFR4).
 */
private data class FailedBannerMessage(val failedCount: Int)

@Composable
fun SyncStatusBanner(
    state: SyncStatusUiState,
    recentSynced: SyncEvent? = null,
    onDismissRecentSynced: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var seenFailedCount by remember { mutableStateOf(0) }
    val failedQueue = remember { androidx.compose.runtime.mutableStateListOf<FailedBannerMessage>() }
    val currentFailed = failedQueue.firstOrNull()
    val failed = state.failed

    LaunchedEffect(failed) {
        if (failed == 0) {
            seenFailedCount = 0
            failedQueue.clear()
        } else if (failed > seenFailedCount) {
            failedQueue.add(FailedBannerMessage(failed))
            seenFailedCount = failed
        } else if (failed < seenFailedCount) {
            seenFailedCount = failed
        }
    }
    LaunchedEffect(currentFailed) {
        if (currentFailed != null) {
            delay(FAILED_BANNER_AUTO_DISMISS_MS)
            if (failedQueue.firstOrNull() == currentFailed) {
                failedQueue.removeAt(0)
            }
        }
    }

    val showPending = state.pending > 0
    val showFailed = currentFailed != null
    val showSynced = !showPending && !showFailed && recentSynced != null
    if (!showPending && !showFailed && !showSynced) return

    val text = when {
        showPending && showFailed ->
            stringResource(R.string.sync_banner_syncing_and_failed, state.pending, currentFailed.failedCount)
        showFailed -> stringResource(R.string.sync_banner_failed, currentFailed.failedCount)
        showPending -> stringResource(R.string.sync_banner_syncing, state.pending)
        else -> stringResource(R.string.sync_banner_synced, recentSynced?.label.orEmpty())
    }

    val useErrorColors = showFailed && !showPending
    Surface(
        color = if (useErrorColors) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (useErrorColors) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
        ) {
            if (showFailed) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            } else if (showPending) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Spacer(Modifier.size(18.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(start = 8.dp, top = 6.dp, bottom = 6.dp)
                    .weight(1f),
            )
            if (showFailed) {
                IconButton(onClick = { if (failedQueue.isNotEmpty()) failedQueue.removeAt(0) }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.sync_banner_dismiss),
                    )
                }
            } else if (showSynced) {
                IconButton(onClick = onDismissRecentSynced) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.sync_banner_dismiss),
                    )
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Preview(showBackground = true, name = "Sync banner: pending")
@Composable
private fun SyncStatusBannerPendingPreview() {
    MaterialTheme {
        SyncStatusBanner(SyncStatusUiState(pending = 2))
    }
}

@Preview(showBackground = true, name = "Sync banner: failed")
@Composable
private fun SyncStatusBannerFailedPreview() {
    MaterialTheme {
        SyncStatusBanner(SyncStatusUiState(failed = 1))
    }
}

@Preview(showBackground = true, name = "Sync banner: pending and failed")
@Composable
private fun SyncStatusBannerPendingAndFailedPreview() {
    MaterialTheme {
        SyncStatusBanner(SyncStatusUiState(pending = 2, failed = 1))
    }
}

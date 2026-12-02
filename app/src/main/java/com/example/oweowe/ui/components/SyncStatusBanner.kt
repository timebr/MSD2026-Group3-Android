package com.example.oweowe.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.oweowe.R
import com.example.oweowe.ui.sync.SyncStatusUiState

/**
 * App-wide pending/failed indicator, shown above the bottom bar on every
 * screen. It disappears once every write has synced (NFR4).
 */
@Composable
fun SyncStatusBanner(state: SyncStatusUiState, modifier: Modifier = Modifier) {
    if (!state.hasIssues) return

    val hasFailed = state.failed > 0
    val text = when {
        hasFailed && state.pending > 0 ->
            stringResource(R.string.sync_banner_syncing_and_failed, state.pending, state.failed)
        hasFailed -> stringResource(R.string.sync_banner_failed, state.failed)
        else -> stringResource(R.string.sync_banner_syncing, state.pending)
    }

    Surface(
        color = if (hasFailed) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        contentColor = if (hasFailed) {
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
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            if (hasFailed) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 8.dp),
            )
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

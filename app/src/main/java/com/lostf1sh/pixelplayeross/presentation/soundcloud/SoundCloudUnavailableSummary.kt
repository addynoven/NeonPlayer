package com.lostf1sh.pixelplayeross.presentation.soundcloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudUnavailableReason
import com.lostf1sh.pixelplayeross.data.soundcloud.UnavailableTrack

private const val MAX_LISTED = 8

/** The "left out" list of a SoundCloud import: Go+, blocked and deleted tracks, one line each. Draws nothing when empty. */
@Composable
fun SoundCloudUnavailableSummary(unavailable: List<UnavailableTrack>) {
    if (unavailable.isEmpty()) return
    Text(
        text = stringResource(R.string.soundcloud_import_unavailable_title, unavailable.size),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        unavailable.take(MAX_LISTED).forEach { track ->
            Text(
                text = "${track.title} · ${track.artist} (${stringResource(reasonLabel(track.reason))})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (unavailable.size > MAX_LISTED) {
            Text(
                text = stringResource(R.string.playlist_import_not_found_more, unavailable.size - MAX_LISTED),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun reasonLabel(reason: SoundCloudUnavailableReason): Int = when (reason) {
    SoundCloudUnavailableReason.GO_PLUS -> R.string.soundcloud_reason_go_plus
    SoundCloudUnavailableReason.GEO_BLOCKED -> R.string.soundcloud_reason_geo_blocked
    SoundCloudUnavailableReason.NOT_FOUND -> R.string.soundcloud_reason_not_found
    SoundCloudUnavailableReason.NO_STREAM -> R.string.soundcloud_reason_no_stream
}

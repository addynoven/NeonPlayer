package com.lostf1sh.pixelplayeross.presentation.playlistimport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.playlist.MissedTrack
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportError
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportProgress
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistImportSource
import com.lostf1sh.pixelplayeross.presentation.soundcloud.SoundCloudUnavailableSummary // NEON:
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistLinkDetector
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** Rows of misses listed in the result view before "and N more". */
private const val MAX_LISTED_MISSES = 5

/** The single entry card shown in the "new playlist" chooser. */
@Composable
fun NeonPlaylistImportModeCards(onImportSelected: () -> Unit) {
    ImportModeCard(
        title = stringResource(R.string.playlist_import_mode_title),
        subtitle = stringResource(R.string.playlist_import_mode_subtitle),
        icon = Icons.Rounded.LibraryMusic,
        onClick = onImportSelected
    )
}

/**
 * Paste-a-link importer. [open] is false while closed. The dialog shows the form, then live
 * progress while an import runs, then the result. Closing it never cancels a running import.
 */
@Composable
fun NeonPlaylistImportDialog(
    open: Boolean,
    controller: PlaylistImportController,
    onDismiss: () -> Unit
) {
    if (!open) return

    // A finished result from an earlier open must not greet the user; a running import stays.
    LaunchedEffect(Unit) { controller.dismissFinished() }

    val progress by controller.progress.collectAsStateWithLifecycle()
    var link by remember { mutableStateOf("") }

    val closeAndForget = {
        controller.dismissFinished()
        onDismiss()
    }

    Dialog(
        onDismissRequest = closeAndForget,
        properties = DialogProperties(usePlatformDefaultWidth = true)
    ) {
        Surface(
            shape = AbsoluteSmoothCornerShape(
                cornerRadiusTL = 24.dp,
                smoothnessAsPercentTL = 60,
                cornerRadiusTR = 24.dp,
                smoothnessAsPercentTR = 60,
                cornerRadiusBL = 40.dp,
                smoothnessAsPercentBL = 60,
                cornerRadiusBR = 40.dp,
                smoothnessAsPercentBR = 60
            ),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.playlist_import_title),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = stringResource(R.string.playlist_import_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val current = progress
                when {
                    current == null -> ImportForm(
                        link = link,
                        onLinkChange = { link = it },
                        onCancel = closeAndForget,
                        onImport = { source -> controller.start(source, link) }
                    )
                    !current.isDone -> ImportRunning(
                        snapshot = current,
                        onCancelImport = { controller.cancel() },
                        onKeepInBackground = onDismiss
                    )
                    current.error == null -> ImportSucceeded(
                        snapshot = current,
                        onRetryMisses = { controller.retryMisses() },
                        onDone = closeAndForget
                    )
                    else -> ImportFailed(
                        error = current.error,
                        onEditLink = { controller.dismissFinished() },
                        onDone = closeAndForget
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportForm(
    link: String,
    onLinkChange: (String) -> Unit,
    onCancel: () -> Unit,
    onImport: (PlaylistImportSource) -> Unit
) {
    // The source comes from the link itself, so there is nothing to pick. Recomputed on each edit.
    val detected = PlaylistLinkDetector.detect(link)

    OutlinedTextField(
        value = link,
        onValueChange = onLinkChange,
        label = { Text(stringResource(R.string.playlist_import_link_label)) },
        placeholder = {
            Text(
                text = stringResource(R.string.playlist_import_link_placeholder),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingText = {
            if (link.isNotBlank()) {
                Text(text = stringResource(detectedLabelRes(detected)))
            }
        },
        isError = link.isNotBlank() && detected == null,
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onCancel) {
            Text(stringResource(R.string.playlist_import_cancel))
        }
        Button(
            onClick = { detected?.let(onImport) },
            enabled = detected != null
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.playlist_import_action))
        }
    }
}

@Composable
private fun ImportRunning(
    snapshot: PlaylistImportProgress,
    onCancelImport: () -> Unit,
    onKeepInBackground: () -> Unit
) {
    Text(
        text = snapshot.playlistTitle
            ?.let { stringResource(R.string.playlist_import_running, it) }
            ?: stringResource(R.string.playlist_import_preparing),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )

    if (snapshot.isRetrying) {
        LinearProgressIndicator(
            progress = {
                if (snapshot.retryTotal == 0) 0f else snapshot.checkedTracks.toFloat() / snapshot.retryTotal
            },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.playlist_import_retrying, snapshot.retryTotal),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else if (snapshot.totalTracks > 0) {
        LinearProgressIndicator(
            progress = { snapshot.checkedTracks.toFloat() / snapshot.totalTracks },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(
                R.string.playlist_import_counts,
                snapshot.checkedTracks,
                snapshot.totalTracks,
                snapshot.matchedTracks
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    snapshot.currentTrack?.let { track ->
        Text(
            text = track,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(onClick = onCancelImport) {
            Text(stringResource(R.string.playlist_import_cancel_running))
        }
        TextButton(onClick = onKeepInBackground) {
            Text(stringResource(R.string.playlist_import_background))
        }
    }
}

@Composable
private fun ImportSucceeded(
    snapshot: PlaylistImportProgress,
    onRetryMisses: () -> Unit,
    onDone: () -> Unit
) {
    Text(
        text = stringResource(R.string.playlist_import_success),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
    snapshot.playlistTitle?.let { title ->
        Text(
            text = stringResource(R.string.playlist_import_success_detail, title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (snapshot.totalTracks > 0) {
        Text(
            text = stringResource(R.string.playlist_import_success_counts, snapshot.matchedTracks, snapshot.totalTracks),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (snapshot.spotifyCapped) { // NEON:
        Text(
            text = stringResource(R.string.playlist_import_spotify_first_100),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (snapshot.skippedBeyondLimit > 0) {
        Text(
            text = stringResource(
                R.string.playlist_import_skipped,
                snapshot.totalTracks,
                snapshot.skippedBeyondLimit
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (snapshot.misses.isNotEmpty()) {
        Text(
            text = stringResource(R.string.playlist_import_not_found_title, snapshot.misses.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            snapshot.misses.take(MAX_LISTED_MISSES).forEach { miss ->
                Text(
                    text = missLine(miss),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (snapshot.misses.size > MAX_LISTED_MISSES) {
                Text(
                    text = stringResource(
                        R.string.playlist_import_not_found_more,
                        snapshot.misses.size - MAX_LISTED_MISSES
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        OutlinedButton(onClick = onRetryMisses, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.playlist_import_retry_misses))
        }
    }

    SoundCloudUnavailableSummary(snapshot.unavailable) // NEON: Go+ / blocked tracks left out of a SoundCloud import

    if (snapshot.doubtful.isNotEmpty()) { // NEON:
        Text(
            text = stringResource(R.string.playlist_import_double_check_title, snapshot.doubtful.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            snapshot.doubtful.take(MAX_LISTED_MISSES).forEach { track ->
                Text(
                    text = listOf(track.title, track.artists.firstOrNull()).filterNotNull().joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (snapshot.doubtful.size > MAX_LISTED_MISSES) {
                Text(
                    text = stringResource(
                        R.string.playlist_import_not_found_more,
                        snapshot.doubtful.size - MAX_LISTED_MISSES
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(onClick = onDone) {
            Text(stringResource(R.string.playlist_import_done))
        }
    }
}

@Composable
private fun ImportFailed(
    error: PlaylistImportError?,
    onEditLink: () -> Unit,
    onDone: () -> Unit
) {
    Text(
        text = stringResource(R.string.playlist_import_failed),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = stringResource(errorMessageRes(error)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onEditLink) {
            Text(stringResource(R.string.playlist_import_back))
        }
        TextButton(onClick = onDone) {
            Text(stringResource(R.string.playlist_import_done))
        }
    }
}

@Composable
private fun ImportModeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        shape = AbsoluteSmoothCornerShape(
            cornerRadiusTL = 22.dp,
            smoothnessAsPercentTL = 60,
            cornerRadiusTR = 22.dp,
            smoothnessAsPercentTR = 60,
            cornerRadiusBL = 22.dp,
            smoothnessAsPercentBL = 60,
            cornerRadiusBR = 22.dp,
            smoothnessAsPercentBR = 60
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

private fun detectedLabelRes(source: PlaylistImportSource?): Int = when (source) {
    PlaylistImportSource.YOUTUBE -> R.string.playlist_import_detected_youtube
    PlaylistImportSource.SPOTIFY -> R.string.playlist_import_detected_spotify
    PlaylistImportSource.SOUNDCLOUD -> R.string.playlist_import_detected_soundcloud // NEON:
    null -> R.string.playlist_import_detected_none
}

private fun missLine(miss: MissedTrack): String {
    val artist = miss.track.artists.firstOrNull()
    return if (artist == null) miss.track.title else "${miss.track.title} · $artist"
}

private fun errorMessageRes(error: PlaylistImportError?): Int = when (error) {
    PlaylistImportError.INVALID_LINK -> R.string.playlist_import_error_invalid_link
    PlaylistImportError.SPOTIFY_REFUSED -> R.string.playlist_import_error_spotify_refused
    PlaylistImportError.SPOTIFY_FORMAT_CHANGED -> R.string.playlist_import_error_spotify_format_changed
    PlaylistImportError.SPOTIFY_NOT_FOUND -> R.string.playlist_import_error_spotify_not_found
    PlaylistImportError.SPOTIFY_UNAVAILABLE -> R.string.playlist_import_error_spotify_unavailable
    PlaylistImportError.SPOTIFY_EMPTY -> R.string.playlist_import_error_spotify_empty
    PlaylistImportError.YOUTUBE_FAILED -> R.string.playlist_import_error_youtube_failed
    PlaylistImportError.SOUNDCLOUD_FAILED -> R.string.playlist_import_error_soundcloud_failed // NEON:
    PlaylistImportError.NO_MATCHES -> R.string.playlist_import_error_no_matches
    PlaylistImportError.SAVE_FAILED -> R.string.playlist_import_error_save_failed
    PlaylistImportError.CANCELLED -> R.string.playlist_import_error_cancelled
    null -> R.string.playlist_import_error_unknown
}

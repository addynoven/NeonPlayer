package com.lostf1sh.pixelplayeross.presentation.neon

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeRadioController
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeRadioSettings
import com.lostf1sh.pixelplayeross.presentation.screens.SwitchSettingItem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** "Start radio" in the song menu. Shown for YouTube songs only. */
@Composable
fun NeonStartRadioButton(song: Song, onDone: () -> Unit, modifier: Modifier = Modifier) {
    if (YouTubeRadioController.videoIdOf(song.contentUriString) == null) return
    FilledTonalButton(
        modifier = modifier.fillMaxWidth().heightIn(min = 66.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        shape = CircleShape,
        onClick = {
            NeonRadio.start(song)
            onDone()
        }
    ) {
        Icon(Icons.Outlined.Radio, contentDescription = stringResource(R.string.neon_radio_start))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.neon_radio_start))
    }
}

@HiltViewModel
class NeonRadioSettingsViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context
) : ViewModel() {
    init {
        YouTubeRadioSettings.init(context)
    }

    fun setAutoplay(value: Boolean) = YouTubeRadioSettings.setAutoplay(value)
}

/** Playback: refill a YouTube queue with similar songs when it is nearly over. */
@Composable
fun NeonRadioAutoplaySetting() {
    val vm: NeonRadioSettingsViewModel = hiltViewModel()
    val enabled by YouTubeRadioSettings.autoplay.collectAsState()
    SwitchSettingItem(
        title = stringResource(R.string.neon_autoplay_title),
        subtitle = stringResource(R.string.neon_autoplay_subtitle),
        checked = enabled,
        onCheckedChange = vm::setAutoplay,
        leadingIcon = { Icon(Icons.Outlined.Radio, null, tint = MaterialTheme.colorScheme.secondary) }
    )
}

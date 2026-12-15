package com.lostf1sh.pixelplayeross.presentation.neon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.neon.NeonSettings
import com.lostf1sh.pixelplayeross.data.worker.SyncManager
import com.lostf1sh.pixelplayeross.presentation.screens.SwitchSettingItem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class NeonSettingsViewModel @Inject constructor(
    private val syncManager: SyncManager
) : ViewModel() {
    fun setHideJunk(value: Boolean) {
        NeonSettings.setHideJunkSounds(value)
        // Rescan so junk rows leave (or come back) right away instead of at the next sync.
        syncManager.fullSync(deepScan = false)
    }

    fun setRememberPosition(value: Boolean) = NeonSettings.setRememberPosition(value)
    fun setIncognito(value: Boolean) = NeonSettings.setIncognito(value)
}

/** Library > Filtering: hide voice messages and system sounds. */
@Composable
fun NeonJunkFilterSetting(modifier: Modifier = Modifier) {
    val vm: NeonSettingsViewModel = hiltViewModel()
    val hide by NeonSettings.hideJunkSounds.collectAsState()
    SwitchSettingItem(
        title = stringResource(R.string.neon_hide_junk_title),
        subtitle = stringResource(R.string.neon_hide_junk_subtitle),
        checked = hide,
        onCheckedChange = vm::setHideJunk,
        leadingIcon = { Icon(Icons.Outlined.MicOff, null, tint = MaterialTheme.colorScheme.secondary) },
        modifier = modifier
    )
}

/** Playback: remember position per song, and incognito mode. */
@Composable
fun NeonPlaybackSettings() {
    val vm: NeonSettingsViewModel = hiltViewModel()
    val remembered by NeonSettings.rememberPosition.collectAsState()
    val incognito by NeonSettings.incognito.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchSettingItem(
            title = stringResource(R.string.neon_resume_title),
            subtitle = stringResource(R.string.neon_resume_subtitle),
            checked = remembered,
            onCheckedChange = vm::setRememberPosition,
            leadingIcon = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.secondary) }
        )
        SwitchSettingItem(
            title = stringResource(R.string.neon_incognito_title),
            subtitle = stringResource(R.string.neon_incognito_subtitle),
            checked = incognito,
            onCheckedChange = vm::setIncognito,
            leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null, tint = MaterialTheme.colorScheme.secondary) }
        )
        NeonRadioAutoplaySetting() // NEON: YouTube autoplay switch
    }
}

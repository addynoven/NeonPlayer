package com.lostf1sh.pixelplayeross.presentation.neon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.neon.NeonContentSettings
import com.lostf1sh.pixelplayeross.presentation.screens.SwitchSettingItem

/** Playback settings: Canvas, and the YouTube explicit / SFW / AI filters. */
@Composable
fun NeonContentSettingsItems() {
    val context = LocalContext.current
    remember { NeonContentSettings.init(context) }
    val canvas by NeonContentSettings.canvasEnabled.collectAsState()
    val explicitOnly by NeonContentSettings.explicitOnly.collectAsState()
    val sfw by NeonContentSettings.hideExplicit.collectAsState()
    val hideAi by NeonContentSettings.hideAiMusic.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchSettingItem(
            title = stringResource(R.string.neon_canvas_title),
            subtitle = stringResource(R.string.neon_canvas_subtitle),
            checked = canvas,
            onCheckedChange = NeonContentSettings::setCanvasEnabled,
            leadingIcon = { Icon(Icons.Outlined.PlayCircleOutline, null, tint = MaterialTheme.colorScheme.secondary) }
        )
        SwitchSettingItem(
            title = stringResource(R.string.neon_explicit_only_title),
            subtitle = stringResource(R.string.neon_explicit_only_subtitle),
            checked = explicitOnly,
            onCheckedChange = NeonContentSettings::setExplicitOnly,
            leadingIcon = { Icon(Icons.Outlined.Block, null, tint = MaterialTheme.colorScheme.secondary) }
        )
        SwitchSettingItem(
            title = stringResource(R.string.neon_sfw_title),
            subtitle = stringResource(R.string.neon_sfw_subtitle),
            checked = sfw,
            onCheckedChange = NeonContentSettings::setHideExplicit,
            leadingIcon = { Icon(Icons.Outlined.Visibility, null, tint = MaterialTheme.colorScheme.secondary) }
        )
        SwitchSettingItem(
            title = stringResource(R.string.neon_hide_ai_title),
            subtitle = stringResource(R.string.neon_hide_ai_subtitle),
            checked = hideAi,
            onCheckedChange = NeonContentSettings::setHideAiMusic,
            leadingIcon = { Icon(Icons.Outlined.SmartToy, null, tint = MaterialTheme.colorScheme.secondary) }
        )
    }
}

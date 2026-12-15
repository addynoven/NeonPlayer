package com.lostf1sh.pixelplayeross.presentation.neon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.neon.LyricsTranslationService
import com.lostf1sh.pixelplayeross.data.neon.NeonLyricsSettings
import com.lostf1sh.pixelplayeross.data.network.lyrics.NeonExternalLyrics
import com.lostf1sh.pixelplayeross.data.network.lyrics.NeonLyricsTranslator
import com.lostf1sh.pixelplayeross.presentation.screens.SwitchSettingItem
import com.lostf1sh.pixelplayeross.presentation.screens.ThemeSelectorItem
import java.util.Locale

/**
 * Lyrics settings: the extra lyrics sources ported from Metrolist, and lyrics translation.
 * Drawn like the other Lyrics settings groups.
 */
@Composable
fun NeonLyricsSettingsSection() {
    val disabled by NeonLyricsSettings.disabledProviders.collectAsState()
    val translate by NeonLyricsSettings.translate.collectAsState()
    val service by NeonLyricsSettings.translateService.collectAsState()
    val target by NeonLyricsSettings.translateTarget.collectAsState()
    val romanizeOnline by NeonLyricsSettings.romanizeOnline.collectAsState()
    val secondary = MaterialTheme.colorScheme.secondary

    NeonLyricsGroup(title = stringResource(R.string.neon_lyrics_online_title)) {
        NeonExternalLyrics.providerChoices.forEach { (id, name) ->
            SwitchSettingItem(
                title = name,
                subtitle = stringResource(providerSubtitle(id)),
                checked = id !in disabled,
                onCheckedChange = { NeonLyricsSettings.setProviderEnabled(id, it) },
                leadingIcon = { Icon(painterResource(R.drawable.rounded_lyrics_24), null, tint = secondary) }
            )
        }
    }
    Spacer(Modifier.height(10.dp))

    val deviceLanguage = stringResource(R.string.neon_lyrics_translate_target_device)
    val languageOptions = remember(deviceLanguage) {
        linkedMapOf("" to deviceLanguage).apply {
            NeonLyricsTranslator.targetLanguages.forEach { code ->
                put(code, Locale.forLanguageTag(code).getDisplayName(Locale.getDefault()).replaceFirstChar { it.uppercase() })
            }
        }
    }
    val serviceOptions = mapOf(
        LyricsTranslationService.GOOGLE.id to stringResource(R.string.neon_lyrics_translate_service_google),
        LyricsTranslationService.DEEPL.id to stringResource(R.string.neon_lyrics_translate_service_deepl)
    )
    NeonLyricsGroup(title = stringResource(R.string.neon_lyrics_translate_title)) {
        SwitchSettingItem(
            title = stringResource(R.string.neon_lyrics_translate_title),
            subtitle = stringResource(R.string.neon_lyrics_translate_subtitle),
            checked = translate,
            onCheckedChange = NeonLyricsSettings::setTranslate,
            leadingIcon = { Icon(Icons.Outlined.Translate, null, tint = secondary) }
        )
        if (translate) {
            ThemeSelectorItem(
                label = stringResource(R.string.neon_lyrics_translate_service_label),
                description = stringResource(R.string.neon_lyrics_translate_service_desc),
                options = serviceOptions,
                selectedKey = service.id,
                onSelectionChanged = { NeonLyricsSettings.setTranslateService(LyricsTranslationService.fromId(it)) },
                leadingIcon = { Icon(Icons.Outlined.Translate, null, tint = secondary) }
            )
            ThemeSelectorItem(
                label = stringResource(R.string.neon_lyrics_translate_target_label),
                description = stringResource(R.string.neon_lyrics_translate_target_desc),
                options = languageOptions,
                selectedKey = target,
                onSelectionChanged = NeonLyricsSettings::setTranslateTarget,
                leadingIcon = { Icon(Icons.Outlined.Language, null, tint = secondary) }
            )
        }
        SwitchSettingItem(
            title = stringResource(R.string.neon_lyrics_romanize_online_title),
            subtitle = stringResource(R.string.neon_lyrics_romanize_online_subtitle),
            checked = romanizeOnline,
            onCheckedChange = NeonLyricsSettings::setRomanizeOnline,
            leadingIcon = { Icon(Icons.Outlined.Language, null, tint = secondary) }
        )
    }
}

private fun providerSubtitle(id: String): Int = when (id) {
    "betterlyrics" -> R.string.neon_lyrics_provider_betterlyrics_subtitle
    "simpmusic" -> R.string.neon_lyrics_provider_simpmusic_subtitle
    "kugou" -> R.string.neon_lyrics_provider_kugou_subtitle
    else -> R.string.neon_lyrics_provider_limusic_subtitle
}

@Composable
private fun NeonLyricsGroup(title: String, content: @Composable () -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
    )
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
    }
}

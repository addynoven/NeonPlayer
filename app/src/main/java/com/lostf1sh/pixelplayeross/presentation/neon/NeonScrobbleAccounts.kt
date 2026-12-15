package com.lostf1sh.pixelplayeross.presentation.neon

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.discord.DiscordPresenceController
import com.lostf1sh.pixelplayeross.data.discord.DiscordStatus
import com.lostf1sh.pixelplayeross.data.lastfm.LastFmConnectState
import com.lostf1sh.pixelplayeross.data.lastfm.LastFmLoginFailure
import com.lostf1sh.pixelplayeross.data.lastfm.LastFmScrobbler
import com.lostf1sh.pixelplayeross.data.neon.NeonSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import javax.inject.Inject

@HiltViewModel
class NeonScrobbleAccountsViewModel @Inject constructor(
    val lastFm: LastFmScrobbler,
    val discord: DiscordPresenceController,
) : ViewModel() {
    fun connectLastFm(user: String, password: String) = lastFm.connect(user, password)
    fun disconnectLastFm() = lastFm.disconnect()
    fun connectDiscord(context: Context) = discord.beginLogin(context)
    fun disconnectDiscord() = discord.logout()
}

/** Accounts: Last.fm scrobbling and Discord Rich Presence, in the same card style as the other accounts. */
@Composable
fun NeonScrobbleAccountsCard() {
    val vm: NeonScrobbleAccountsViewModel = hiltViewModel()
    val context = LocalContext.current
    val incognito by NeonSettings.incognito.collectAsState()
    val lastFmAccount by vm.lastFm.accountState.collectAsState()
    val lastFmConnect by vm.lastFm.connectState.collectAsState()
    val pending by vm.lastFm.pendingCount.collectAsState()
    val discordLoggedIn by vm.discord.loggedIn.collectAsState()
    val discordUser by vm.discord.user.collectAsState()
    val discordStatus by vm.discord.status.collectAsState()
    val discordError by vm.discord.error.collectAsState()
    var showLastFmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(lastFmConnect) {
        if (lastFmConnect == LastFmConnectState.Success) {
            showLastFmDialog = false
            vm.lastFm.resetConnectState()
        }
    }

    Card(
        shape = AbsoluteSmoothCornerShape(28.dp, 60),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Last.fm
            SectionTitle(stringResource(R.string.neon_lastfm_title))
            Body(stringResource(R.string.neon_lastfm_description))
            when {
                !vm.lastFm.isConfigured -> Body(stringResource(R.string.neon_lastfm_unavailable))
                lastFmAccount.isConnected -> {
                    Body(stringResource(R.string.neon_lastfm_connected_as, lastFmAccount.userName.orEmpty()))
                    if (lastFmAccount.needsReauth) {
                        Body(stringResource(R.string.neon_lastfm_needs_reauth), error = true)
                        FilledTonalButton(onClick = { showLastFmDialog = true }, modifier = ButtonModifier) {
                            Text(stringResource(R.string.neon_lastfm_reconnect))
                        }
                    }
                    if (pending > 0) Body(stringResource(R.string.neon_lastfm_pending, pending))
                    OutlinedButton(onClick = vm::disconnectLastFm, modifier = ButtonModifier) {
                        Text(stringResource(R.string.neon_disconnect))
                    }
                }
                else -> FilledTonalButton(onClick = { showLastFmDialog = true }, modifier = ButtonModifier) {
                    Text(stringResource(R.string.neon_lastfm_connect))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Discord
            SectionTitle(stringResource(R.string.neon_discord_title))
            Body(stringResource(R.string.neon_discord_description))
            when {
                !vm.discord.isConfigured -> Body(stringResource(R.string.neon_discord_unavailable))
                discordLoggedIn -> {
                    val name = discordUser?.name.orEmpty()
                    Body(stringResource(R.string.neon_discord_connected_as, name))
                    if (discordStatus == DiscordStatus.Connected) Body(stringResource(R.string.neon_discord_live))
                    OutlinedButton(onClick = vm::disconnectDiscord, modifier = ButtonModifier) {
                        Text(stringResource(R.string.neon_disconnect))
                    }
                }
                else -> FilledTonalButton(onClick = { vm.connectDiscord(context) }, modifier = ButtonModifier) {
                    Text(stringResource(R.string.neon_discord_connect))
                }
            }
            discordError?.let { Body(it, error = true) }

            if (incognito && (lastFmAccount.isConnected || discordLoggedIn)) {
                Body(stringResource(R.string.neon_scrobble_paused_incognito))
            }
        }
    }

    if (showLastFmDialog) {
        LastFmLoginDialog(
            state = lastFmConnect,
            onConnect = vm::connectLastFm,
            onDismiss = {
                showLastFmDialog = false
                vm.lastFm.resetConnectState()
            }
        )
    }
}

private val ButtonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun Body(text: String, error: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun LastFmLoginDialog(
    state: LastFmConnectState,
    onConnect: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val failed = state as? LastFmConnectState.Failed
    val connecting = state == LastFmConnectState.Connecting
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.neon_lastfm_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.neon_lastfm_dialog_body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.neon_lastfm_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.neon_lastfm_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                failed?.let {
                    Text(
                        text = stringResource(
                            when (it.reason) {
                                LastFmLoginFailure.INVALID_CREDENTIALS -> R.string.neon_lastfm_err_credentials
                                LastFmLoginFailure.CONNECTION -> R.string.neon_lastfm_err_connection
                                LastFmLoginFailure.NOT_CONFIGURED -> R.string.neon_lastfm_unavailable
                                LastFmLoginFailure.SERVICE -> R.string.neon_lastfm_err_service
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConnect(username, password) },
                enabled = !connecting && username.isNotBlank() && password.isNotEmpty()
            ) { Text(stringResource(R.string.neon_lastfm_connect)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

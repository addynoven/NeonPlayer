package com.lostf1sh.pixelplayeross.data.discord

import androidx.activity.ComponentActivity
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Receives the `neonplayer-auth://discord/callback` redirect after the Discord sign-in in the
 * browser, hands it to [DiscordPresenceController] and closes. Keeps the redirect out of
 * MainActivity so that file needs no change.
 */
@AndroidEntryPoint
class DiscordAuthCallbackActivity : ComponentActivity() {
    @Inject lateinit var controller: DiscordPresenceController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.let(controller::handleRedirect)
        finish()
    }
}

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordPresenceSender.kt
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val PRESENCE_SEND_INTERVAL_MS = 5_000L

/**
 * Keeps only the newest presence frame and sends at most one every five seconds, which stays
 * under Discord's limit of five presence updates per twenty seconds even with retries.
 */
internal class DiscordPresenceSender(
    scope: CoroutineScope,
    private val send: suspend (String) -> Boolean,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private class Request(val frame: String, val onSuccess: () -> Unit, val onFailure: () -> Unit)

    private data class State(val ready: Boolean = false, val request: Request? = null)

    private val state = MutableStateFlow(State())
    private val worker = scope.launch {
        var nextSendAt = 0L
        while (isActive) {
            state.first { it.ready && it.request != null }
            delay((nextSendAt - nowMs()).coerceAtLeast(0L))
            val attempt = state.value
            val request = attempt.request
            if (!attempt.ready || request == null) continue
            val sent = withTimeoutOrNull(PRESENCE_SEND_INTERVAL_MS) { send(request.frame) }
            nextSendAt = nowMs() + PRESENCE_SEND_INTERVAL_MS
            if (sent == true) {
                if (state.compareAndSet(attempt, attempt.copy(request = null))) request.onSuccess()
            } else if (state.value == attempt) {
                request.onFailure()
            }
        }
    }

    fun submit(frame: String, onSuccess: () -> Unit, onFailure: () -> Unit) {
        state.update { it.copy(request = Request(frame, onSuccess, onFailure)) }
    }

    fun setReady(ready: Boolean) = state.update { it.copy(ready = ready) }

    fun reset() = state.update { State() }

    fun stop() {
        reset()
        worker.cancel()
    }
}

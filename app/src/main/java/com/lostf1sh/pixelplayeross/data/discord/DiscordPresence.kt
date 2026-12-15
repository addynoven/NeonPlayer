/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordPresence.kt,
 * DiscordPlaybackTimestamps.kt, DiscordReconnectStrategy.kt, DiscordGateway.kt (SharedFlow events)
 */
package com.lostf1sh.pixelplayeross.data.discord

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

enum class ActivityType(val code: Int) { Playing(0), Streaming(1), Listening(2), Watching(3), Custom(4), Competing(5) }

enum class PresenceStatus(val wire: String) { Online("online"), Idle("idle"), Dnd("dnd"), Invisible("invisible") }

data class ActivityPayload(
    val name: String = "",
    val type: Int,
    val applicationId: String? = null,
    val details: String? = null,
    val state: String? = null,
    val url: String? = null,
    val largeImage: String? = null,
    val largeText: String? = null,
    val smallImage: String? = null,
    val smallText: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
)

object DiscordPresence {
    private const val MAX_ACTIVITY_TEXT_CODE_UNITS = 128
    private const val MAX_ACTIVITY_URL_CODE_UNITS = 512
    private const val MAX_ASSET_IMAGE_CODE_UNITS = 313

    fun buildPresenceUpdate(
        status: PresenceStatus,
        afk: Boolean = false,
        since: Long = 0,
        activities: List<ActivityPayload>,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val payload = buildJsonObject {
            put("since", since)
            putJsonArray("activities") { activities.forEach { add(activityToJson(it, nowMs)) } }
            put("status", status.wire)
            put("afk", afk)
        }
        return buildJsonObject {
            put("op", 3)
            put("d", payload)
        }.toString()
    }

    private fun activityToJson(activity: ActivityPayload, nowMs: Long): JsonObject {
        val activityUrl = activity.url.takeIfWithinLimit(MAX_ACTIVITY_URL_CODE_UNITS)
        val largeImage = activity.largeImage.takeIfWithinLimit(MAX_ASSET_IMAGE_CODE_UNITS)
        val smallImage = activity.smallImage.takeIfWithinLimit(MAX_ASSET_IMAGE_CODE_UNITS)
        return buildJsonObject {
            put("name", activity.name.truncateField(MAX_ACTIVITY_TEXT_CODE_UNITS))
            put("type", activity.type)
            activity.applicationId?.let { put("application_id", it) }
            put("created_at", nowMs)
            activity.details?.let { put("details", it.truncateField(MAX_ACTIVITY_TEXT_CODE_UNITS)) }
            activity.state?.let { put("state", it.truncateField(MAX_ACTIVITY_TEXT_CODE_UNITS)) }
            activityUrl?.let { put("url", it) }
            if (activity.startMs != null || activity.endMs != null) {
                put("timestamps", buildJsonObject {
                    activity.startMs?.let { put("start", it) }
                    activity.endMs?.let { put("end", it) }
                })
            }
            if (largeImage != null || smallImage != null) {
                put("assets", buildJsonObject {
                    largeImage?.let { put("large_image", it) }
                    activity.largeText?.let { put("large_text", it.truncateField(MAX_ACTIVITY_TEXT_CODE_UNITS)) }
                    smallImage?.let { put("small_image", it) }
                    activity.smallText?.let { put("small_text", it.truncateField(MAX_ACTIVITY_TEXT_CODE_UNITS)) }
                })
            }
        }
    }

    private fun String?.takeIfWithinLimit(max: Int): String? = this?.takeIf { it.length <= max }

    /** Discord applies its limits to UTF-16 code units; never leave a lone surrogate. */
    internal fun String.truncateField(maxCodeUnits: Int): String {
        if (length <= maxCodeUnits) return this
        val end = if (this[maxCodeUnits - 1] in '\uD800'..'\uDBFF') maxCodeUnits - 1 else maxCodeUnits
        return substring(0, end)
    }
}

data class DiscordPlaybackTimestamps(val start: Long, val end: Long?)

fun discordPlaybackTimestamps(now: Long, positionMs: Long, durationMs: Long, speed: Float, playing: Boolean): DiscordPlaybackTimestamps {
    if (!playing || !speed.isFinite() || speed <= 0f) return DiscordPlaybackTimestamps(0, null)
    val start = now - (positionMs.coerceAtLeast(0) / speed.toDouble()).toLong()
    val end = durationMs.takeIf { it > 0 }?.let { now + ((it - positionMs).coerceAtLeast(0) / speed.toDouble()).toLong() }
    return DiscordPlaybackTimestamps(start, end)
}

sealed interface ReconnectAction {
    data class Resume(val sessionId: String, val seq: Int) : ReconnectAction
    data object ReIdentify : ReconnectAction
    data object RefreshAndReIdentify : ReconnectAction
    data object SurfaceFatal : ReconnectAction
}

class DiscordReconnectBackoff {
    private var attempt = 0

    fun nextDelayMs(rateLimited: Boolean): Long {
        attempt = (attempt + 1).coerceAtMost(MAX_ATTEMPT)
        return if (rateLimited) 60_000L else (1_000L * (1 shl (attempt - 1))).coerceAtMost(64_000L)
    }

    fun reset() {
        attempt = 0
    }

    private companion object {
        const val MAX_ATTEMPT = 7
    }
}

object DiscordReconnectStrategy {
    fun decide(closeCode: Int, hadSession: Boolean, seq: Int, sessionId: String?): ReconnectAction = when (closeCode) {
        4000 -> if (hadSession && sessionId != null && seq > 0) ReconnectAction.Resume(sessionId, seq) else ReconnectAction.ReIdentify
        4001, 4003, 4005, 4007, 4009 -> ReconnectAction.ReIdentify
        4004 -> ReconnectAction.RefreshAndReIdentify
        4010, 4011, 4012, 4013, 4014 -> ReconnectAction.SurfaceFatal
        else -> ReconnectAction.ReIdentify
    }
}

/** Whether a new presence differs enough from the last one to be worth a gateway frame. */
internal fun shouldSendDiscordPresence(
    lastActivity: ActivityPayload?,
    pendingActivity: ActivityPayload?,
    nextActivity: ActivityPayload,
    needsResend: Boolean,
): Boolean = needsResend || !sameDiscordPresence(pendingActivity ?: lastActivity, nextActivity)

private fun sameDiscordPresence(first: ActivityPayload?, second: ActivityPayload): Boolean =
    first != null &&
        first.copy(startMs = null, endMs = null) == second.copy(startMs = null, endMs = null) &&
        timestampsClose(first.startMs, second.startMs) && timestampsClose(first.endMs, second.endMs)

private fun timestampsClose(first: Long?, second: Long?): Boolean =
    first == second || (first != null && second != null && kotlin.math.abs(first - second) < PRESENCE_TIMESTAMP_TOLERANCE_MS)

private const val PRESENCE_TIMESTAMP_TOLERANCE_MS = 250L

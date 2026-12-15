package com.lostf1sh.pixelplayeross.data.discord

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiscordProtocolTest {
    private val activity = ActivityPayload(
        name = "NeonPlayer", type = ActivityType.Listening.code, applicationId = "123",
        details = "Jóga", state = "Björk", largeImage = "mp:external/abc/https/x.png", largeText = "Homogenic",
        startMs = 1_000L, endMs = 306_000L,
    )

    @Test
    fun `presence update has the gateway op 3 shape`() {
        val root = Json.parseToJsonElement(
            DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = listOf(activity), nowMs = 42L)
        ).jsonObject
        assertEquals(3, root["op"]!!.jsonPrimitive.content.toInt())
        val d = root["d"]!!.jsonObject
        assertEquals("online", d["status"]!!.jsonPrimitive.content)
        val a = d["activities"]!!.jsonArray.single().jsonObject
        assertEquals("2", a["type"]!!.jsonPrimitive.content)
        assertEquals("Jóga", a["details"]!!.jsonPrimitive.content)
        assertEquals("42", a["created_at"]!!.jsonPrimitive.content)
        assertEquals("1000", a["timestamps"]!!.jsonObject["start"]!!.jsonPrimitive.content)
        assertEquals("mp:external/abc/https/x.png", a["assets"]!!.jsonObject["large_image"]!!.jsonPrimitive.content)
    }

    @Test
    fun `empty activities clears presence`() {
        val d = Json.parseToJsonElement(DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = emptyList())).jsonObject["d"]!!.jsonObject
        assertEquals(JsonArray(emptyList()), d["activities"])
    }

    @Test
    fun `long text is cut to 128 without splitting a surrogate pair`() {
        val text = "a".repeat(127) + "😀" // emoji straddles the limit
        val a = Json.parseToJsonElement(
            DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = listOf(activity.copy(details = text)))
        ).jsonObject["d"]!!.jsonObject["activities"]!!.jsonArray.single().jsonObject
        assertEquals("a".repeat(127), a["details"]!!.jsonPrimitive.content)
    }

    @Test
    fun `oversized image is dropped`() {
        val a = Json.parseToJsonElement(
            DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = listOf(activity.copy(largeImage = "x".repeat(400))))
        ).jsonObject["d"]!!.jsonObject["activities"]!!.jsonArray.single().jsonObject
        assertFalse(a.containsKey("assets"))
    }

    @Test
    fun `timestamps follow position and speed`() {
        val t = discordPlaybackTimestamps(now = 100_000L, positionMs = 20_000L, durationMs = 200_000L, speed = 1f, playing = true)
        assertEquals(80_000L, t.start)
        assertEquals(280_000L, t.end)
        val fast = discordPlaybackTimestamps(now = 100_000L, positionMs = 20_000L, durationMs = 200_000L, speed = 2f, playing = true)
        assertEquals(90_000L, fast.start)
        assertEquals(190_000L, fast.end)
    }

    @Test
    fun `paused or unknown duration gives no end`() {
        assertEquals(DiscordPlaybackTimestamps(0, null), discordPlaybackTimestamps(1L, 0L, 1L, 1f, playing = false))
        assertNull(discordPlaybackTimestamps(100_000L, 0L, 0L, 1f, playing = true).end)
    }

    @Test
    fun `reconnect decisions`() {
        assertEquals(ReconnectAction.Resume("s", 5), DiscordReconnectStrategy.decide(4000, true, 5, "s"))
        assertEquals(ReconnectAction.ReIdentify, DiscordReconnectStrategy.decide(4000, false, 0, null))
        assertEquals(ReconnectAction.ReIdentify, DiscordReconnectStrategy.decide(1006, true, 5, "s"))
        assertEquals(ReconnectAction.RefreshAndReIdentify, DiscordReconnectStrategy.decide(4004, true, 5, "s"))
        assertEquals(ReconnectAction.SurfaceFatal, DiscordReconnectStrategy.decide(4014, true, 5, "s"))
    }

    @Test
    fun `backoff grows to 64 s and rate limit waits a minute`() {
        val b = DiscordReconnectBackoff()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 64_000L, 64_000L), List(8) { b.nextDelayMs(false) })
        assertEquals(60_000L, b.nextDelayMs(rateLimited = true))
        b.reset()
        assertEquals(1_000L, b.nextDelayMs(false))
    }

    @Test
    fun `identical presence is not resent unless forced`() {
        assertFalse(shouldSendDiscordPresence(activity, null, activity.copy(startMs = 1_100L, endMs = 306_100L), needsResend = false))
        assertTrue(shouldSendDiscordPresence(activity, null, activity.copy(startMs = 9_000L, endMs = 314_000L), needsResend = false))
        assertTrue(shouldSendDiscordPresence(activity, null, activity.copy(details = "Other"), needsResend = false))
        assertTrue(shouldSendDiscordPresence(activity, null, activity, needsResend = true))
    }

    @Test
    fun `external assets reply maps urls to mp paths`() {
        val body = """[{"url":"https://i.ytimg.com/a.jpg","external_asset_path":"external/k/https/i.ytimg.com/a.jpg"},{"url":"https://x/other.jpg"}]"""
        val parsed = DiscordExternalAssets.parseResponse(body, listOf("https://i.ytimg.com/a.jpg", "https://x/other.jpg"))
        assertEquals(mapOf("https://i.ytimg.com/a.jpg" to "mp:external/k/https/i.ytimg.com/a.jpg"), parsed)
    }

    @Test
    fun `resume url keeps version and encoding`() {
        assertEquals("wss://resume.discord.gg/?v=10&encoding=json", DiscordGateway.discordResumeGatewayUrl("wss://resume.discord.gg"))
    }

    @Test
    fun `pkce challenge is the s256 of the verifier`() {
        val pair = DiscordAuth.generatePkcePair()
        val expected = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(pair.verifier.toByteArray()))
        assertEquals(expected, pair.challenge)
        assertTrue(pair.verifier.length >= 43)
    }
}

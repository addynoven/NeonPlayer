package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test

class YouTubeRadioClientTest {

    @Test
    fun `mix playlist id is RDAMVM plus the video id`() {
        assertThat(YouTubeRadioClient.mixPlaylistId("dQw4w9WgXcQ")).isEqualTo("RDAMVMdQw4w9WgXcQ")
    }

    @Test
    fun `radio request body names the seed and the mix playlist`() {
        val body = Json.parseToJsonElement(
            YouTubeRadioClient.nextBody("abc", "RDAMVMabc", params = null, continuation = null)
        ) as JsonObject
        assertThat(body["videoId"]!!.jsonPrimitive.content).isEqualTo("abc")
        assertThat(body["playlistId"]!!.jsonPrimitive.content).isEqualTo("RDAMVMabc")
        assertThat(body["context"]!!.jsonObject["client"]!!.jsonObject["clientName"]!!.jsonPrimitive.content).isEqualTo("WEB_REMIX")
        assertThat(body.containsKey("continuation")).isFalse()
        assertThat(body.containsKey("params")).isFalse()
    }

    @Test
    fun `continuation request carries only the token`() {
        val body = Json.parseToJsonElement(
            YouTubeRadioClient.nextBody(null, null, null, continuation = "TOKEN")
        ) as JsonObject
        assertThat(body["continuation"]!!.jsonPrimitive.content).isEqualTo("TOKEN")
        assertThat(body.containsKey("videoId")).isFalse()
    }
}

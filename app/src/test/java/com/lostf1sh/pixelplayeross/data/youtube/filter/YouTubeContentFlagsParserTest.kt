package com.lostf1sh.pixelplayeross.data.youtube.filter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YouTubeContentFlagsParserTest {
    private fun resource(name: String): String =
        javaClass.getResource("/youtube/$name")!!.readText()

    @Test
    fun `explicit badge from a real ANDROID_MUSIC next response`() {
        // Captured 2026-12-15: music.youtube.com/youtubei/v1/next for 4wOLVrGHiIU with our fields mask.
        val flags = YouTubeContentFlagsParser.parse(resource("next_explicit.json"), "4wOLVrGHiIU")
        assertNotNull(flags)
        assertTrue(flags!!.explicit)
        assertFalse(flags.aiGenerated)
    }

    @Test
    fun `clean song has neither badge`() {
        val flags = YouTubeContentFlagsParser.parse(resource("next_clean.json"), "dQw4w9WgXcQ")
        assertEquals(YouTubeContentFlags(explicit = false, aiGenerated = false), flags)
    }

    @Test
    fun `response for a different video is ignored`() {
        assertNull(YouTubeContentFlagsParser.parse(resource("next_explicit.json"), "someOtherId"))
    }

    @Test
    fun `garbage and error bodies give unknown`() {
        assertNull(YouTubeContentFlagsParser.parse("<html>consent</html>", "x"))
        assertNull(YouTubeContentFlagsParser.parse("{}", "x"))
    }

    @Test
    fun `ai disclosure badge is detected`() {
        // Hand-built from the path Metrolist's aiMusicLabel walks (no AI-labelled track was found live to capture):
        // subtitleBadges[].musicInlineBadgeRenderer.onTap ... urlEndpoint.url = support.google.com/youtube/answer/15447836
        val body = """
            {"currentVideoEndpoint":{"watchEndpoint":{"videoId":"ai1"}},
             "playerOverlays":{"playerOverlayRenderer":{"subtitleBadges":[{"musicInlineBadgeRenderer":{
               "onTap":{"elementsCommand":{"showActionSheetCommand":{"listOption":{"type":{"componentType":{"model":{
                 "musicInfoPanelDetailsModel":{"infoPanelDetailsViewModel":{"bodyText":{"commandRuns":[{"onTap":{
                   "innertubeCommand":{"urlEndpoint":{"url":"https://support.google.com/youtube/answer/15447836?hl=en"}}}}]}}}}}}}}}}}}]}}}
        """.trimIndent()
        val flags = YouTubeContentFlagsParser.parse(body, "ai1")
        assertTrue(flags!!.aiGenerated)
        assertFalse(flags.explicit)
    }

    @Test
    fun `unrelated url badge is not ai`() {
        val body = """
            {"currentVideoEndpoint":{"watchEndpoint":{"videoId":"v"}},
             "playerOverlays":{"playerOverlayRenderer":{"subtitleBadges":[{"musicInlineBadgeRenderer":{
               "onTap":{"urlEndpoint":{"url":"https://example.com/other"}}}}]}}}
        """.trimIndent()
        assertFalse(YouTubeContentFlagsParser.parse(body, "v")!!.aiGenerated)
    }
}

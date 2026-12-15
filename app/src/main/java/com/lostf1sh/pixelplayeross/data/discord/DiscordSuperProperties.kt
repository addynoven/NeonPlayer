/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordSuperProperties.kt,
 * shared/src/androidMain/kotlin/com/metrolist/shared/discord/DiscordSuperProperties.android.kt
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.os.Build
import android.util.Base64
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.UUID

/** Client identification the Discord gateway and REST API expect from a mobile client. */
object DiscordSuperProperties {
    private const val CLIENT_VERSION = "314.13 - Stable"
    private const val CLIENT_BUILD_NUMBER = 314013
    private const val RELEASE_CHANNEL = "googleRelease"

    const val OS = "Android"
    const val BROWSER = "Discord Android"
    const val USER_AGENT = "Discord-Android/314013;RNA"

    fun base64(tokens: DiscordTokenStore): String {
        val json = buildJsonObject {
            put("os", OS)
            put("browser", BROWSER)
            put("device", OS)
            put("system_locale", Locale.getDefault().toString())
            put("client_version", CLIENT_VERSION)
            put("release_channel", RELEASE_CHANNEL)
            put("device_vendor_id", tokens.deviceVendorId())
            put("client_uuid", tokens.clientUuid())
            put("client_launch_id", UUID.randomUUID().toString())
            put("os_version", Build.VERSION.RELEASE)
            put("os_sdk_version", Build.VERSION.SDK_INT.toString())
            put("client_build_number", CLIENT_BUILD_NUMBER)
            put("client_event_source", JsonNull)
            put("design_id", 0)
        }
        return Base64.encodeToString(json.toString().toByteArray(), Base64.NO_WRAP)
    }
}

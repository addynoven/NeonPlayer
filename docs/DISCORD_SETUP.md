# Discord Rich Presence: owner setup

The feature is built into NeonPlayer but stays switched off until the owner supplies a key.
No key is committed. It is read at build time and compiled into `BuildConfig`, with an empty
default. With an empty value the card in **Settings > Accounts** says the feature is not
available in this build, and nothing else changes.

Where the build reads a key, in this order: a Gradle property (`-P` or `~/.gradle/gradle.properties`),
`local.properties` in the project root (git-ignored), then an environment variable of the same name.

```properties
# local.properties  (never commit)
DISCORD_APP_ID=...
```

## Discord Rich Presence

Metrolist signs in with OAuth2 (PKCE) against its own Discord application and sends presence to
the Discord gateway with the resulting token. NeonPlayer does the same, so it needs its own
Discord application:

1. Create an application at <https://discord.com/developers/applications>. Its name is what
   Discord shows ("Listening to NeonPlayer"), so name it NeonPlayer.
2. OAuth2 > Redirects: add exactly `neonplayer-auth://discord/callback`.
3. Enable the `sdk.social_layer_presence` scope for the application (Discord's "Social SDK" settings;
   Metrolist's flow requires it). Without it the sign-in page or the gateway rejects the token.
4. Put the Application ID in `DISCORD_APP_ID`.
5. In the app: Settings > Accounts > Discord Rich Presence > Connect. The browser opens, then
   returns to the app through the redirect.

Presence shows the title, the artist, the album as the image text, and a progress bar. Artwork
shows only when the song's artwork is an http(s) URL (YouTube songs); local files have no public URL.
Paused songs stay for 10 s, then presence clears.

## Incognito

Incognito mode stops it: Discord presence is cleared and the gateway closed.

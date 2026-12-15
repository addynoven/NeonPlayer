# Last.fm scrobbling and Discord Rich Presence: owner setup

Both features are built into NeonPlayer but stay switched off until the owner supplies keys.
No key is committed. Each is read at build time and compiled into `BuildConfig`, with an empty
default. With an empty value the card in **Settings > Accounts** says the feature is not
available in this build, and nothing else changes.

Where the build reads a key, in this order: a Gradle property (`-P` or `~/.gradle/gradle.properties`),
`local.properties` in the project root (git-ignored), then an environment variable of the same name.

```properties
# local.properties  (never commit)
LASTFM_API_KEY=...
LASTFM_SECRET=...
DISCORD_APP_ID=...
```

## Last.fm

1. Create an API account at <https://www.last.fm/api/account/create>. Any application name works.
2. Put the key in `LASTFM_API_KEY` and the shared secret in `LASTFM_SECRET`.
3. In the app: Settings > Accounts > Last.fm > Connect, then the Last.fm username and password.
   The password is used once for `auth.getMobileSession` and is not stored; the session key is
   kept in encrypted preferences.

Metrolist ships its own Last.fm key in its repository (`lastfm.properties`). NeonPlayer does not
reuse it, so it has its own key and its own Last.fm API rate limits.

Rules (Metrolist defaults): a song counts once it is at least 30 s long and has been played for
half its length or 180 s, whichever is less. Failed submissions go to an offline queue
(`files/neon_lastfm_pending.json`, up to 3000) and are retried with a 30 s to 6 h backoff.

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

Incognito mode stops both. Scrobbles are neither queued nor sent (queued ones wait), now-playing
is not sent, and Discord presence is cleared and the gateway closed.

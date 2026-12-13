# Mornye integration

LastWave and Mornye (formerly SpotiFLAC Mobile, `com.zarz.mornye`,
github.com/mornyeapp/Mornye) share one job split:

- **Mornye** resolves and downloads best-quality audio. It has no built-in
  sources; community `.sflx` extensions from its registry
  (mornyeapp/Mornye-Extension `registry.json`) do the work, ordered by the
  user's provider priority in Mornye settings. Current registry providers:
  Tidal, Qobuz, Deezer, Amazon Music, Apple Music, Spotify, YouTube Music,
  SoundCloud, JioSaavn, Beatport (metadata), Jellyfin, and the Korean
  catalogs (Bugs/Melon/Genie, metadata). Download providers deliver up to
  24-bit/192 kHz FLAC depending on the track and source.
- **LastWave** streams, manages the library and plays those files. Mornye's
  JavaScript extensions never run inside LastWave (its provider modules are
  encrypted JSON config only, no JS eval); the two apps interoperate over
  Android intents and a shared downloads folder instead.

## LastWave → Mornye (best-quality downloads)

Track menu → **Best quality via Mornye** (shown when Mornye is installed and
the integration toggle in Settings → Provider Modules is on):

1. LastWave resolves the track's YouTube Music watch URL (it is the canonical
   link Mornye's YouTube Music extension understands).
2. Hand-off, in order (`MornyeBridge.sendTrack`):
   - `com.zarz.mornye.action.DOWNLOAD_TRACK` intent (contract below) when an
     installed Mornye build handles it — unattended queueing at best quality.
   - Mornye's existing `ACTION_SEND` `text/plain` handler, which opens the
     track page in Mornye (`_handleSharedUrl`) with its providers ready; one
     tap on Download there finishes the job.
   - The system share chooser as a fallback.

Downloads land in `Music/Mornye` by default (configurable in LastWave
settings if the user changed Mornye's folder template root).

## Shared library & streaming upgrade

`MusicPlayer.resolveLocalDownloadedAudioStream` already prefers local files
over every network resolver. With the Mornye toggle on it also searches
`Music/<mornyeFolder>`:

- filename matching (`Artist - Title`, same as LastWave downloads), then
- a MediaStore tag match (embedded title/artist, ±5 s duration veto —
  `MornyeTrackMatcher`) for files saved under other Mornye folder templates,
  preferring the largest file when several copies exist.

A matched Mornye file therefore plays for any LastWave queue entry of that
song (streaming tap, playlist, radio, prefetch), with its real bit depth /
sample rate shown by the local-stream inspector. First match is indexed in
the downloads database, like any other found local file.

Mornye users should also add `Music/LastWave` as a library folder in Mornye
to browse LastWave's downloads there; LastWave cannot change Mornye's scan
scope from outside.

## Mornye → LastWave (inbound links)

LastWave registers VIEW/BROWSABLE links for Tidal, Deezer, Qobuz, Apple
Music and Amazon Music (same hosts Mornye handles). `LinkPlaybackResolver`
resolves them through public metadata APIs — Deezer (`api.deezer.com`),
Apple (`itunes.apple.com/lookup`), Tidal (`listen.tidal.com` with the public
web token Mornye's tidal-web extension ships) — or an OpenGraph scrape for
Qobuz/Amazon, then matches the recording in YouTube Music and plays it.
Album links queue the matched album tracks. Spotify links keep their
existing oEmbed path.

## Proposed Mornye-side contract (optional, not yet in Mornye)

So "Best quality via Mornye" can queue unattended, a Mornye build can export:

| Item | Value |
| --- | --- |
| Action | `com.zarz.mornye.action.DOWNLOAD_TRACK` |
| Package | `com.zarz.mornye` (explicit) |
| `Intent.EXTRA_TEXT` | Canonical track/album/playlist URL (required) |
| `Intent.EXTRA_SUBJECT` | `"<title>\n<artist>"` (optional) |
| `com.zarz.mornye.extra.TITLE` / `...ARTIST` | Display metadata (optional) |
| `com.zarz.mornye.extra.QUALITY` | `best` (ask provider priority for the top tier) |

Expected behavior: resolve the URL through the user's enabled download
extensions in provider-priority order, download at the best available
quality to the user's Mornye folder, and return. LastWave detects support
with `resolveActivity` (declared in its `<queries>`); without it, LastWave
falls back to the share hand-off above, so nothing breaks either way.

## Settings

Settings → Provider Modules → **Mornye**: installed/version status, enable
toggle (gates the menu row and the shared-folder playback search), Open
Mornye, Get Mornye (release page), and the shared folder leaf name.

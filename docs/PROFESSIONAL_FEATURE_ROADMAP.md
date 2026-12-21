# LastWave — Professional Feature Roadmap

**Baseline:** v5.4.0.27 (`versionCode 41030`), 744 Kotlin files, `:app` + `:audio:decent-usb-audio-driver`.
Audited against `README.md`, `CHANGELOG.md`, `Screen.kt`, Settings search index, `AndroidManifest.xml`, playback/data/ui packages, and CI (`.github/workflows/build.yml`).

**How to read:** `HAVE` = shipped in this codebase · `PARTIAL` = exists but not professional-grade · `GAP` = not found.
Priority: **P0** table-stakes (users judge the app on it) · **P1** power-user expected / differentiator · **P2** polish/experimental.
Effort: S ≤1 week · M 2–4 weeks · L 1–2 months · XL epic. One person/part-time.

> Rule from `AGENTS.md`: no speculative settings/toggles. Every item below is a behaviour or a
> wizard/default — not a flag that exists only to hide a bug.

---

## 1. Playback core & queue

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 1.1 | Background playback, lockscreen/media-session, Android Auto transport | HAVE | — | — |
| 1.2 | Persistent queue + player-state restore after process death / swipe-from-Recents (configurable) | HAVE | — | — |
| 1.3 | Bounded-range streaming (≤512 KB), mid-song URL refresh, 59-second-stop fix | HAVE | — | — |
| 1.4 | Sleep timer (+ fade-out, end-of-track option) | HAVE | — | — |
| 1.5 | Skip silence | HAVE | — | — |
| 1.6 | **Queue transparency panel:** "why this track next" (radio seed, Automix, shuffle-pool) + Play Next vs Add to Queue vs true shuffle, visibly distinct | PARTIAL | P0 | S |
| 1.7 | **Save queue as playlist** (current queue / played / up-next) in one tap, with smart default name | PARTIAL | P1 | S |
| 1.8 | **Headphone-unplug / Bluetooth-drop policy:** pause-and-hold position, resume prompt on reconnect (never blast speakers) | PARTIAL | P0 | S |
| 1.9 | **Audio-focus policy editor in plain English:** duck vs pause on calls/navigation, transient-loss resume delay | PARTIAL | P1 | S |
| 1.10 | **Repeat/shuffle memory per playlist & per source** (resume last state when reopening same playlist) | GAP | P1 | M |
| 1.11 | **Podcast chapters, per-show playback speed, skip ±30 s bookmarks shared to show page** | PARTIAL | P1 | M |
| 1.12 | **SponsorBlock-style skip for podcasts** (intro/ad/outro segments, user-reportable) | GAP | P2 | L |
| 1.13 | Endless radio with **tuning sliders** (familiar↔discovery, era, energy, tempo) instead of one opaque "Start radio" | PARTIAL | P1 | M |
| 1.14 | **Recently-played queue undo** ("go back" history stack separate from queue order) | GAP | P2 | S |
| 1.15 | Playback-start policy already has Fast/Best/Never-upgrade — surface it where users hit buffering pain (in-player quality sheet), not only in Settings | PARTIAL | P0 | S |
| 1.16 | Gapless verification indicator + per-track transition log in Signal Path (prove no gap, not just claim it) | PARTIAL | P1 | S |

## 2. Audio quality, DSP & audiophile (the differentiator)

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 2.1 | Bit-perfect USB exclusive output, dual-crystal UAC2 clock switching, 16 KB-aligned native libs | HAVE | — | — |
| 2.2 | 15-band parametric EQ + AutoEQ headphone presets, native C++ DSP (`DspProcessor`, `ParametricEq`) | HAVE | — | — |
| 2.3 | Automix (beat/key-aware dual-deck), crossfade curves, loudness normalisation (track/album/off) | HAVE | — | — |
| 2.4 | DSD (DSF/DFF) + AIFF local decode, ALAC/DASH, Atmos/JOC step-down cascade | HAVE | — | — |
| 2.5 | **Convolution EQ / impulse-response loader** (load `.wav` IR, per-device bypass) — Poweramp/UAPP-class pro feature | GAP | P1 | L |
| 2.6 | **Room-measurement wizard:** mic sweep → suggested correction curve (consent-gated, works with any mic) | GAP | P2 | XL |
| 2.7 | **Test-tone suite:** channel ID L/R, balance, mono-downmix, polarity, 20 Hz–20 kHz sweep, bit-depth/sample-rate ladder — plain-English pass/fail per DAC | GAP | P1 | M |
| 2.8 | **DAC capability probe:** reads descriptors → "Your DAC: 32-bit/768 kHz, DSD512, 2.0 V" card + copyable report for support | PARTIAL | P0 | M |
| 2.9 | Resampler & dither quality selector (SoXR grades, TPDF/noise-shaping) with honest "audible only when sample rates differ" note | PARTIAL | P1 | S |
| 2.10 | Crossfeed (BS2B-style headphone binaural) toggle in DSP chain, order shown in Signal Path | GAP | P1 | M |
| 2.11 | Bluetooth codec truth panel: negotiated codec/bitrate, LDAC quality lock attempt, multipoint state, re-negotiate button | PARTIAL | P0 | M |
| 2.12 | Live loudness meter (momentary LUFS + true-peak) in Signal Path / Audio sheet while playing | GAP | P2 | M |
| 2.13 | ReplayGain scanning for local files (background, resumable, shows per-folder progress) | PARTIAL | P1 | M |
| 2.14 | EQ preset sharing: import/export `.eq`/JSON, QR-code share, "apply to this output only" scoping | PARTIAL | P1 | M |
| 2.15 | Per-output profiles already exist — add **auto-switch toast** ("HTC profile applied — HDMI out") so users learn why sound changed | PARTIAL | P0 | S |
| 2.16 | Hearing-safe ceiling: optional max-volume limiter per output (protect ears/DAC amp), separate from system volume | GAP | P2 | S |
| 2.17 | Native DSP unit tests (gtest: EQ math, resampler, bit-depth packing, DSD decimator) run in CI | GAP | P0 | M |

## 3. Downloads & offline

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 3.1 | Downloads with embedded tags + `.lrc`, corrupt/fake-lossless auto-repair, dedupe, resume | HAVE | — | — |
| 3.2 | Playlist/album bulk download, per-tier quality picker, Wi-Fi/cellular quality split | HAVE | — | — |
| 3.3 | **Offline-only mode:** one switch in Downloads + player badge "Offline — saved copy playing" | PARTIAL | P0 | S |
| 3.4 | **Download scheduling:** Wi-Fi-only (exists) + charging-only + overnight window, survives reboot | PARTIAL | P1 | M |
| 3.5 | **Verification centre:** one screen listing every download's integrity (codec, bit depth vs claimed, tags present, lyrics present) with fix-in-one-tap | PARTIAL | P0 | M |
| 3.6 | Storage budget with per-quality breakdown and "downloads are never deleted by cache eviction" guarantee stated in UI | PARTIAL | P1 | S |
| 3.7 | Export downloads as portable folder tree (artist/album/track.flac + .lrc) to user-chosen location incl. SD card / SAF | PARTIAL | P1 | M |
| 3.8 | Smart auto-download rules: liked songs (HAVE), + followed artists' new releases, + podcast episodes — per-rule quality cap | PARTIAL | P1 | M |
| 3.9 | Metered-connection guard: pause bulk downloads on mobile data with resumable queue, never silent 2 GB surprise | PARTIAL | P0 | S |
| 3.10 | Download receipts: actual received format reported honestly (FLAC vs Opus-in-FLAC fraud detection already repaired — surface the audit) | PARTIAL | P0 | S |

## 4. Library & playlists

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 4.1 | Local + YouTube Music cloud playlists, CAS sync, offline cached library, reorder | HAVE | — | — |
| 4.2 | **Smart playlists (rules):** most-played, never-played, liked+offline, genre/era/year, "forgotten favourites" — auto-updating | GAP | P1 | L |
| 4.3 | **Playlist folders / collections** + pinned playlists, sort by recent/title/length with remembered choice | PARTIAL | P1 | M |
| 4.4 | **Bulk edit:** multi-select add/remove/move/retag/redownload across playlist, search, downloads | PARTIAL | P0 | M |
| 4.5 | **Duplicate & near-duplicate finder** (same recording different source) with keep-best-quality resolution | PARTIAL | P1 | M |
| 4.6 | Playlist analytics card: duration, era spread, top artists, energy curve — "your gym mix dips at track 12" | GAP | P2 | M |
| 4.7 | Collaborative persistent playlists (share link, guests add tracks, owner approves) — distinct from live Jam | GAP | P1 | L |
| 4.8 | Playlist version history / undo-last-sync (restore tracks removed by cloudy sync within 30 days) | GAP | P0 | M |
| 4.9 | Album save-to-library already shipped (#79) — extend to EP/compilation detection + "save discography" | PARTIAL | P2 | S |
| 4.10 | Local playlist covers: pick any image / auto-mosaic from tracks, syncs to widget & share cards | PARTIAL | P2 | S |

## 5. Search

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 5.1 | Unified search: songs/albums/artists/videos/playlists/podcasts, Unicode-aware (`TextMatch`) | HAVE | — | — |
| 5.2 | **Recent + trending + "because you played X" suggestion rows** under empty search field | PARTIAL | P1 | S |
| 5.3 | **Filters that persist per type** (duration, explicit, year, source: local/YT/addon) with result counts before applying | PARTIAL | P1 | M |
| 5.4 | Voice search (system recogniser) + "hum-to-search" via recognition package | PARTIAL | P2 | L |
| 5.5 | Search-inside-playlist / inside-library with local fuzzy match (`FuzzyMatcher` exists in settings import) | PARTIAL | P1 | S |
| 5.6 | Typo & transliteration tolerance (Latin↔native script queries, e.g. Hindi in Hinglish) shown as "did you mean" | PARTIAL | P1 | M |
| 5.7 | Search result honesty: source badge per row (YouTube / Spotify match / Addon / Local file) so users see where a track resolves | PARTIAL | P0 | S |
| 5.8 | Offline search over downloads + local library + cached metadata, clearly labelled "Offline results" | PARTIAL | P0 | M |

## 6. Discovery, Home & recommendations

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 6.1 | Feed/Home shelves, Quick Picks, mixes, mood radios, genre discovery, new releases, Spotify-seeded provider switch | HAVE | — | — |
| 6.2 | Local taste engine (`SongPlayStats`, play-time/skip/liked/recency scoring) — wire it as visible "Your taste" controls | PARTIAL | P0 | M |
| 6.3 | **Taste profile you can see and steer:** top artists/genres/eras chips, "less like this" per shelf, excluded-artists already exists — unify into one Taste settings page | PARTIAL | P0 | M |
| 6.4 | Daily/weekly personalised mixes with **why-these-tracks** line per mix | PARTIAL | P1 | S |
| 6.5 | Follow artist → **new-release alerts** (in-app inbox + optional notification), already-liked album detection | PARTIAL | P1 | M |
| 6.6 | Continue-listening rail across devices (desktop companion sync) with per-device progress merge rules explained | PARTIAL | P1 | L |
| 6.7 | Discovery budget slider per user action: "surprise me" intensity remembered per shelf | GAP | P2 | S |
| 6.8 | Charts/browse by country & genre (exists genres) — add era/decade browse + "hidden gems" (low-popularity, high satisfaction) | PARTIAL | P2 | M |
| 6.9 | Home customisation already has HomeSections — add preview-while-editing and reset-to-default | PARTIAL | P1 | S |

## 7. Lyrics, Canvas & music video

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 7.1 | Synced lyrics (LRCLIB + Apple/BetterLyrics etc.), word/karaoke timing, romanisation, translation, offset dialog | HAVE | — | — |
| 7.2 | Spotify Canvas + Apple/Tidal-style animated backgrounds, synced music video with lossless audio | HAVE | — | — |
| 7.3 | **Lyrics source picker per track** with confidence/preview, "report wrong sync" feeding offset cache | PARTIAL | P1 | M |
| 7.4 | **User lyric correction submission** (LRCLIB-style) behind account, with moderation-safe plain-text flow | GAP | P2 | L |
| 7.5 | Offline lyrics cache manager: size, per-language filter, download-all-lyrics-for-downloads job | PARTIAL | P1 | S |
| 7.6 | Duet/karaoke mode: upcoming-line highlighting strength, mic-free "sing along" countdown, landscape teleprompter | GAP | P2 | M |
| 7.7 | **Picture-in-picture music video** + mini-player video continuation when navigating away | GAP | P1 | M |
| 7.8 | Canvas/Video fallback ladder explained in-player ("Canvas unavailable — showing artwork") instead of silent blank | PARTIAL | P0 | S |
| 7.9 | Share lyric cards already exist — add scheduled/stories-format (9:16) + watermark-free export setting | PARTIAL | P2 | S |

## 8. Player & Now Playing UX

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 8.1 | Full/mini player, Liquid Glass, wavy seekbar (experimental), queue panel, quality badge, Signal Path dialog | HAVE | — | — |
| 8.2 | **One-thumb reach audit:** transport + like + queue reachable without stretching on large phones; landscape parity checklist | PARTIAL | P0 | M |
| 8.3 | Swipe gestures everywhere consistent: swipe track = play next screen-edge, swipe queue item = remove+undo (exists) — add swipe on artwork = lyrics/canvas/video cycle | PARTIAL | P1 | S |
| 8.4 | **Up-next preview card** (next track artwork/title + transition type Automix/Crossfade/Gapless) 10 s before transition | GAP | P1 | M |
| 8.5 | Lock-screen & notification parity: same actions, artwork palette, cast state — no degraded lock-screen player | PARTIAL | P0 | S |
| 8.6 | Tablet/foldable two-pane Now Playing (lyrics + queue side by side) and DeX/keyboard shortcuts overlay | PARTIAL | P1 | L |
| 8.7 | Reduced-motion & low-power player modes (still artwork, no shader background) tied to battery saver | PARTIAL | P1 | S |
| 8.8 | Player accessibility pass: TalkBack labels on every icon, seekbar announcements ("1:23 of 3:45"), focus order | PARTIAL | P0 | M |

## 9. Local music

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 9.1 | Local hub: songs/albums/artists/folders, embedded + `.lrc` lyrics, DSD/AIFF, offline playlists, tag/cover edit | HAVE | — | — |
| 9.2 | **Cue-sheet & single-file album support** (split view, per-track seek) for FLAC/APE images | GAP | P1 | L |
| 9.3 | Folder watch with change summary ("128 new files, 4 removed — rescan?") instead of silent churn | PARTIAL | P1 | M |
| 9.4 | ReplayGain + loudness scan, missing-tag fixer suggestions (MusicBrainz lookup with user confirm) | PARTIAL | P1 | L |
| 9.5 | Local file integrity: show actual codec/bitrate vs filename claim (catches renamed MP3s) | PARTIAL | P0 | S |
| 9.6 | Play local folder as continuous album flow honoring disc/track numbers + embedded cover-art priority rules explained | PARTIAL | P1 | S |

## 10. Podcasts & long-form audio

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 10.1 | Podcast browse/show/episodes, chapter navigation, persistent progress, video podcasts | HAVE | — | — |
| 10.2 | **Subscribed-show inbox:** new-episode feed sorted by show, mark-all-played, per-show autoplay-next | PARTIAL | P1 | M |
| 10.3 | Per-show speed + skip-intro presets remembered per show | PARTIAL | P1 | S |
| 10.4 | Episode downloads with auto-delete-after-play option per show | PARTIAL | P1 | M |
| 10.5 | **Audiobooks as first-class source:** chapters files, bookmark sync, sleep timer end-of-chapter (YouTube/podcast feeds reused) | GAP | P2 | L |
| 10.6 | Transcript view where available (captions) synced like lyrics | GAP | P2 | L |

## 11. Social: Jam, sharing, presence & scrobbling

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 11.1 | Jam listen-together + live chat, Last.fm scrobbling, ListenBrainz export/import, Discord Rich Presence | HAVE | — | — |
| 11.2 | Jam **permissions model:** host-only queue control vs everyone-adds, guest display names, kick/mute, private-room codes | PARTIAL | P1 | M |
| 11.3 | Jam resilience: reconnect with position re-sync, "host paused" banner, late-join catch-up explanation | PARTIAL | P0 | M |
| 11.4 | **Share anything as a link/card:** track/album/playlist/lyric (exists) — one consistent share sheet with copy-link + QR | PARTIAL | P1 | S |
| 11.5 | Scrobble transparency page: exactly what was sent, when, to which service, retry queue with pause | PARTIAL | P0 | M |
| 11.6 | Discord presence privacy presets (hide track / hide when local file / artist-only mode) | PARTIAL | P1 | S |
| 11.7 | Friends/activity (opt-in): see what friends listen to in Jam circles only — no public feed by default | GAP | P2 | XL |
| 11.8 | Listening stats sharing cards (monthly wrapped exists) — add privacy-safe aggregate export CSV/JSON | PARTIAL | P1 | S |

## 12. Accounts, providers, addons & import/export

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 12.1 | YouTube (cookie/browser/extension), Spotify login, guest mode, addons/modules, playlist import (Spotify/Apple/YT) | HAVE | — | — |
| 12.2 | **Connection health centre:** per-account status card (valid/expiring/failed), one-tap re-auth, export logs per provider | PARTIAL | P0 | M |
| 12.3 | Token-expiry warnings 7 days ahead + graceful degrade (keep downloads/local, banner not crash) | PARTIAL | P0 | S |
| 12.4 | Import diff preview already exists — add **mismatch review queue:** unmatched tracks with confidence scores and manual fix | PARTIAL | P0 | M |
| 12.5 | Multi-account YouTube/Spotify switching (work/personal) with per-account library separation | GAP | P2 | L |
| 12.6 | Addon transparency: per-module network endpoints shown, per-provider disable without restart, crash isolation + auto-disable bad module | PARTIAL | P0 | M |
| 12.7 | **Open plugin SDK docs + sample module** so third-party providers don't reverse-engineer reflection APIs | GAP | P1 | M |
| 12.8 | Universal import: Deezer/Tidal/Amazon Music public links via metadata matching (same preview flow) | GAP | P1 | L |
| 12.9 | Export library (playlists/likes/history) as portable JSON/CSV + M3U, importable on fresh install | PARTIAL | P0 | M |

## 13. Cast, Auto, Wear, widgets & companion

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 13.1 | Google Cast, Android Auto library+now playing, Glance widgets (multiple), Wear panel, Desktop Companion screen | HAVE | — | — |
| 13.2 | Cast-to-TV music-video mode (video on TV, lossless audio path explained) | PARTIAL | P2 | L |
| 13.3 | Android Auto **voice-action polish:** "play my workout mix", resume where left off, browse downloads offline | PARTIAL | P1 | M |
| 13.4 | Wear OS standalone playback/download to watch + complications (track + controls) | PARTIAL | P2 | L |
| 13.5 | Widget configurator: per-widget theme/transparency/actions, battery-safe refresh budget explained | PARTIAL | P1 | S |
| 13.6 | Desktop Companion: continue-listening sync, queue handoff phone↔desktop code-verified | PARTIAL | P1 | L |
| 13.7 | Bluetooth/headset device cards: last-used profile per device (codec, EQ, volume) shown on connect | PARTIAL | P1 | S |
| 13.8 | Hearing-aid / LE Audio device priority ordering help wizard (when system routing fights the app) | GAP | P2 | M |

## 14. UI, design system, accessibility & localisation

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 14.1 | Material 3 Expressive + Liquid Glass, Monet + 19 palettes, AMOLED/dynamic, haptics, Crowdin 12+ locales | HAVE | — | — |
| 14.2 | **Every-state design audit** per `DESIGN.md` §5: loading/empty/error/long-text/RTL/large-font/tablet screenshots in PR | PARTIAL | P0 | M |
| 14.3 | TalkBack full pass + switch-access traversal order + 200% font-scale layout tests (small phone worst case) | PARTIAL | P0 | L |
| 14.4 | Reduced-motion, high-contrast, and colour-vision-safe theme variants (not colour-only status meaning) | GAP | P1 | M |
| 14.5 | **App-icon & theme gallery preview on launcher mock** before applying; scheduled dark/light by sunrise (system already — add per-app sunset time) | PARTIAL | P2 | S |
| 14.6 | Pseudo-locale + RTL screenshot tests in CI; Crowdin string freeze + glossary for music terms | PARTIAL | P1 | M |
| 14.7 | Empty states that teach: every empty screen has one primary action + why (per DESIGN.md "hidden unless it teaches") | PARTIAL | P0 | S |
| 14.8 | Skeleton/shimmer budget: no spinner >400 ms without skeleton or progress text (performance perception standard) | PARTIAL | P1 | S |

## 15. Performance, battery & storage

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 15.1 | Startup optimisation, background polling pauses, shared cache budget to 4 GB, off-main-thread scans | HAVE | — | — |
| 15.2 | **Baseline Profiles + Macrobenchmark** (cold start, scroll, player open) with regression gates in CI | GAP | P0 | M |
| 15.3 | Battery report page: wakelocks, background CPU by feature, "what costs battery" in plain English + one-tap fixes | PARTIAL | P1 | M |
| 15.4 | Cache manager already in Storage — add per-source breakdown (artwork/audio/lyrics/video thumbs) + safe-clear undo window | PARTIAL | P1 | S |
| 15.5 | Startup budget dashboard for devs: phase timings exported with diagnostics (extends StartupTrail) | PARTIAL | P1 | S |
| 15.6 | Low-RAM / old-device mode: disable glass shaders + canvas video automatically under memory pressure | PARTIAL | P1 | M |
| 15.7 | Thermal-aware quality step-down for video/canvas (reduce frame rate before dropping audio) | GAP | P2 | M |

## 16. Reliability, errors & diagnostics

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 16.1 | Diagnostics export, tombstone decoding, traffic/stream logs, Sentry (sponsor) | HAVE | — | — |
| 16.2 | **Human error system:** every failure maps to cause + one action ("Network dropped — Retry", "Stream expired — Refreshing…") never raw codes alone | PARTIAL | P0 | L |
| 16.3 | Offline-first error copy: distinguish "no internet" / "server 403" / "age-restricted needs sign-in" / "corrupt file repaired" | PARTIAL | P0 | M |
| 16.4 | **Self-repair wizards:** USB DAC won't connect, downloads broken, lyrics wrong, login expired — guided checks reusing existing auto-repair | PARTIAL | P0 | L |
| 16.5 | Crash-recovery restore: after native crash, offer "restore last queue & position" on next launch | PARTIAL | P0 | M |
| 16.6 | Opt-in automatic crash upload (consented, scrubbed) with crash-free-rate target published in releases | PARTIAL | P1 | M |
| 16.7 | Network simulator in debug builds (drop packets, 403 storms, slow drip) to prove retry paths before users do | GAP | P1 | M |

## 17. Backup, sync & data portability

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 17.1 | `BackupRepository`, YouTube bidirectional playlist sync, persisted session | HAVE | — | — |
| 17.2 | **Scheduled encrypted backup** (local file + optional user cloud folder/WebDAV) with restore-verification dry run | PARTIAL | P0 | L |
| 17.3 | Backup contents picker (playlists/likes/history/settings/EQ/downloads list — never re-download surprises) | PARTIAL | P1 | M |
| 17.4 | Cross-device sync of likes/playlists/progress via user's own backend choice (companion/self-host later), conflict UI not silent overwrite | PARTIAL | P1 | XL |
| 17.5 | **New-phone transfer:** QR/barcode or file handoff with checklist verification (counts match before wipe) | GAP | P0 | M |
| 17.6 | Versioned backup format + migration tests (backup from v5.2 restores on v5.4 fixture in CI) | GAP | P0 | M |

## 18. Privacy, security & permissions

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 18.1 | Native bridge cert-pinning secrets, cookie/token handling off-device | HAVE | — | — |
| 18.2 | **Privacy dashboard:** per-service data sent (scrobblers, addons, Canvas, lyrics), toggles with plain-English consequence, export-my-data | PARTIAL | P0 | M |
| 18.3 | Permission rationale centre: why each permission, "use without it" path, re-request only in context | PARTIAL | P0 | S |
| 18.4 | No-trackers-by-default statement + Sentry/analytics opt-in visible, revocable, in onboarding and settings | PARTIAL | P0 | S |
| 18.5 | Token vault hygiene: encrypted storage audit, auto-redact tokens from diagnostics/share logs (verified by test) | PARTIAL | P0 | M |
| 18.6 | Lock sensitive settings behind BiometricPrompt (optional): accounts, backup password, module secrets | GAP | P2 | M |
| 18.7 | `SECURITY.md` already exists — add supported-versions table + disclosure SLA + dependency CVE scanning in CI | PARTIAL | P1 | S |

## 19. Onboarding, settings & help

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 19.1 | Guest login, searchable Settings (`SettingsSearchIndex`), storage/downloads screens | HAVE | — | — |
| 19.2 | **First-run wizard (≤90 s):** pick sources, quality default by connection, theme, optional account — skippable, resumable | GAP | P0 | M |
| 19.3 | Contextual feature discovery (coach marks tied to first successful play/download/EQ apply — never nag twice) | GAP | P1 | M |
| 19.4 | Settings IA audit: every setting reachable from search; "recently changed" + reset-per-section | PARTIAL | P1 | S |
| 19.5 | In-app help centre: searchable FAQs (USB DAC, downloads, lyrics, login) offline-capable, deep-links into the exact setting | GAP | P0 | M |
| 19.6 | "What's new" sheet after update with per-feature try-it buttons (uses existing update checker) | PARTIAL | P1 | S |
| 19.7 | Support bundle one-tap: diagnostics + device/DAC profile + steps-to-reproduce template → GitHub/Telegram | PARTIAL | P1 | S |

## 20. Engineering, release & project professionalism

| # | Feature | Status | Pri | Effort |
|---|---------|--------|-----|--------|
| 20.1 | GitHub CI unit regressions, Crowdin, fork-sync release workflow, signed release + rawRelease variants | HAVE | — | — |
| 20.2 | **Compose UI tests + screenshot tests** (Roborazzi/Paparazzi) for player/settings/lyrics golden paths | GAP | P0 | L |
| 20.3 | Native C++ tests (DSP/EQ/DSD via gtest, host build in CI) + sanitizers on debug native builds | GAP | P0 | M |
| 20.4 | Lint gate: Android Lint + detekt/ktlint + accessibility lint; fail PRs, don't warn | PARTIAL | P1 | S |
| 20.5 | Emulator E2E smoke (install→login-guest→play local→download→widget) on API 24/29/35 matrix | GAP | P1 | L |
| 20.6 | **Release train:** nightly (exists), beta channel with opt-in, staged rollout notes, rollback APK button in updater | PARTIAL | P1 | M |
| 20.7 | Store/distribution readiness: F-Droid metadata, Obtainium/Accrescent listing, ABI-split APKs, aapt2 symbol + 16 KB page-size verification in CI | PARTIAL | P1 | M |
| 20.8 | Dependency hygiene: Dependabot/Renovate, SBOM asset per release, licence compliance page in-app | GAP | P1 | S |
| 20.9 | Docs site: user guide (per feature above), addon SDK, troubleshooting decision trees linked from §19.5 | GAP | P1 | L |
| 20.10 | Public quality dashboard: crash-free %, cold-start p50, test pass rate per release (from existing Sentry/CI data) | GAP | P2 | M |
| 20.11 | Contribution UX: `CONTRIBUTING.md` exists — add "good first issue" labels, PR template checklist (states×RTL×font-scale), CODEOWNERS | PARTIAL | P2 | S |
| 20.12 | Reproducible-build verification + signed-commit policy for release tags | GAP | P2 | M |

---

## Top 20 — do these first (professional table-stakes)

1. **1.6/1.15** Queue transparency + quality policy in-player (trust)
2. **1.8/1.9** Headphone-drop + audio-focus policies (daily-driver feel)
3. **2.8/2.11** DAC probe + Bluetooth codec truth panel (audiophile credibility)
4. **2.17/20.3** Native DSP tests in CI (protect the differentiator)
5. **3.3/3.9/3.5** Offline mode, metered guard, verification centre (downloads trust)
6. **4.8** Playlist undo/history (sync accidents are unforgivable)
7. **5.7/5.8** Search source badges + offline search (honesty)
8. **6.2/6.3** Visible, steerable taste profile (recommendations feel professional)
9. **7.7/7.8** PiP music video + explained fallbacks (media completeness)
10. **8.2/8.8/14.2/14.3** Reach, TalkBack, every-state, font-scale audits (professional UX floor)
11. **11.5** Scrobble transparency (privacy/trust)
12. **12.2/12.3** Connection health + expiry warnings (support burden killer)
13. **12.4** Import mismatch queue (first impressions)
14. **15.2** Baseline Profiles + Macrobenchmark gates (speed is a feature)
15. **16.2/16.3/16.5** Human errors + crash-restore (support burden killer)
16. **17.2/17.5/17.6** Scheduled verified backup + new-phone transfer (data safety)
17. **18.2/18.3/18.4** Privacy dashboard + permission rationale (store-review & trust ready)
18. **19.2/19.5** 90-second onboarding + offline help centre (activation)
19. **20.2** UI/screenshot tests (refactor safely, fewest-lines rule needs a net)
20. **20.7** F-Droid/Obtainium + 16 KB verification (distribution professionalism)

## Suggested 90-day sequencing

- **Days 1–30 (trust pack S/M):** 1.6, 1.8, 1.15, 3.3, 3.9, 5.7, 8.5, 12.3, 18.3, 18.4, 19.6 + error-copy pass 16.3.
- **Days 31–60 (daily-driver pack):** 4.4 bulk edit, 4.8 playlist undo, 6.3 taste page, 11.5 scrobble transparency, 12.2 connection health, 19.2 onboarding, 19.5 help centre.
- **Days 61–90 (pro pack):** 2.7 test tones, 2.8 DAC probe, 15.2 baseline profiles, 17.2 backup v2, 20.2 screenshot tests, 3.5 verification centre.

## Explicitly do NOT build

- More settings toggles that exist to hide bugs (`AGENTS.md` §2).
- A second player/engine path next to the broken one, social feed, or in-app purchases/ads — off-brand for an open-source audiophile client.
- Autoplay/shuffle "smartness" users can't inspect or steer (§6.3 is the fix, not more magic).

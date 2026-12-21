# Streaming, Downloads & Extra UI Expansion RFC

**Repository:** `Clash-Projects/LastWave-Native` (GPL-3.0)
**Target Branch:** `feat/streaming-downloads-extra-ui`
**Baseline:** `v5.4.0.35` (`AppDatabase` v19, Media3 `1.9.0`, Glance `1.1.1`, WorkManager `2.10.1`, Kotlin `2.4.10`, `minSdk 29` / `-PminSdk=24`, `compileSdk 37`)

---

## 1. Prime Directive & Non-Duplication Invariants

1. **Default-Unchanged Baseline:** With factory defaults untouched, `LastWave-Native` behaves, renders, streams, and downloads identically to `v5.4.0.35`. Every new toggle, rule, cache pool, badge, mask, and layout option is opt-in or strictly additive.
2. **Hands-Off Shipped Core:**
   - No rewrites to `AudioEngine.cpp`, DSP graph nodes, `audio/decent-usb-audio-driver`, existing lyrics/scrobbling/social integrations, or existing 21-item UI controls.
   - No duplication of the 7 already-shipped appearance features (Liquid Glass / M3 Expressive, Dynamic Monet + 19 presets, Light/Dark/AMOLED, `Theme.kt` flags, existing Home sections/widgets, lyric quote card export, Spotify Canvas). We extend `ThemePreferences`, `HomeSection`, `WidgetTheme`/`WaveWidget*`, and `MusicPlaybackServiceSession` cleanly.
   - No TagLib C++ dependency: `AudioTagWriter.kt` already implements pure-Kotlin FLAC/M4A/Opus/WebM/ID3 tagging; we extend it directly, avoiding NDK/16 KB alignment/license risks.
3. **Bit-Perfect Purity Invariant:** When USB-exclusive Bit-Perfect mode is active, PCM bytes are never altered and lossy downscaling is never forced unless the user explicitly enables a route ceiling or anti-stall step-down.
4. **Separate Resets & Safe-Mode Guard:**
   - Separate *"Reset Streaming & Downloads Expansion Defaults"* and *"Reset Extra UI Defaults"* actions.
   - `SafeModeGuard`: records cold-start timestamps in `SharedPreferences` (synchronous commit before Compose/overlay initialization). If 3 consecutive cold-start crashes occur within 60 seconds while custom overlays/list backgrounds/lockscreen player are enabled, `SafeModeGuard` automatically disables those visual overlays on the next boot and surfaces a one-tap recovery banner.

---

## 2. Cross-Cutting Engineering Architecture

### 2.1 Android 14–16+ Background Transfer Architecture
Android 15+ enforces a **6-hour cumulative `dataSync` FGS timeout per 24-hour window** and throws `ForegroundServiceStartNotAllowedException` once exhausted. Transfers are routed by intent:
1. **User-Initiated Data Transfer (UIDT) Jobs (`API 34+`):** `TransferJobService` (`JobService` with `android.permission.RUN_USER_INITIATED_JOBS`, `JobInfo.Builder.setUserInitiated(true)`, `setEstimatedNetworkBytes()`, `setNotification()`, `onStopJob()`) for explicit user-started large album/playlist/Trip Pack downloads.
2. **`WorkManager` (`androidx.work:work-runtime-ktx:2.10.1`):** Scheduled/automatic sync, Wi-Fi lossy→FLAC auto-upgrades, and integrity scans mapped onto `Constraints` (`NetworkType.UNMETERED`, `requiresCharging`, `requiresBatteryNotLow`) with exponential backoff.
3. **`dataSync` FGS Compatibility Wrapper (`API 24–33` / active foreground):** Implements `Service.onTimeout(int, int)` (API 34+) to immediately call `stopSelf()`, persist queue state to Room, and hand remaining work to `WorkManager`. Never started from `BOOT_COMPLETED`.

### 2.2 Media3 Shared-Component Rule
`DefaultPreloadManager` and `ExoPlayer` are instantiated from a single `DefaultPreloadManager.Builder` sharing `BandwidthMeter`, `LoadControl`, `TrackSelector`, and a **single playback `Looper`**, preventing `IllegalStateException` and mismatched track selection. Preload window is strictly bounded (1–5 tracks, default 0/off or existing behavior) and respects network-tier rules.

### 2.3 Persistence & Non-Destructive Room Migration (`v19 → v20`)
* **DataStore (`SettingsPreferences` / `lastwave_prefs`):** Versioned JSON blobs (`StreamingExpansionConfig`, `ExtraUiConfig`) with `schemaVersion` and strict clamping on decode (`coerceIn` on all numeric sliders, bounds-checked enums).
* **Room (`AppDatabase` v20):** Explicit `MIGRATION_19_20` adding 4 tables (zero destructive fallback):
  1. `data_usage_records` (`dateKey`, `source`, `wifiBytes`, `mobileBytes`, `savedBytes`)
  2. `download_queue_ledger` (`trackId`, `title`, `artist`, `status`, `priority`, `bytesDownloaded`, `totalBytes`, `eTag`, `tempPath`, `errorReason`, `updatedAtMillis`)
  3. `integrity_scan_results` (`trackId`, `filePath`, `status`, `details`, `scannedAtMillis`)
  4. `entity_ui_overrides` (`entityId`, `entityType`, `accentHex`, `headerStyle`, `bgTintIntensity`, `updatedAtMillis`)

### 2.4 Compose Performance & Safe UI Layering
* Live diagnostics, download speeds, and mini equalizer bars read state inside `Modifier.graphicsLayer {}` / `drawWithContent {}` or isolated `@Composable` leaf nodes to avoid recomposing parent lists.
* List background blurs use `Modifier.blur` / `RenderEffect` on API 31+ and a downscaled-bitmap + scrim fallback on API 24–30, automatically bypassed when `PowerManager.isPowerSaveMode` or `ActivityManager.isLowRamDevice` is true.

---

## 3. Track A — Streaming & Downloads Modules (28 Features)

* **A1. Adaptive Streaming & Quality Intelligence (1–5):**
  - **Network-Tier Quality Profiles:** Distinct rules for `WIFI`, `FIVE_G`, `FOUR_G`, `METERED_HOTSPOT`, `ROAMING` via `ConnectivityManager.getNetworkCapabilities()` (no deprecated `NetworkInfo`).
  - **Per-Route Quality Ceiling:** `AudioDeviceInfo` route mapping (`SPEAKER`, `BLUETOOTH_SBC`, `BLUETOOTH_HD`, `WIRED_HEADSET`, `USB_DAC`).
  - **Lossless Source Waterfall:** Configurable ordered chain (`LOCAL_DOWNLOAD`, `PRIMARY_FLAC_ADDON`, `SECONDARY_FLAC_ADDON`, `YOUTUBE_OPUS`) with non-intrusive fallback pill.
  - **Codec & Quality Priority + Heuristic Transcode Flag:** Per-network codec preference + optional spectral/bitrate heuristic warning (never auto-deletes).
  - **Anti-Stall Dynamic Stepping:** Rolling throughput EMA vs. active bitrate with configurable hysteresis window (e.g., 8s starve → step down; 20s sustained recovery → step up) to prevent flapping.
* **A2. Buffering, Pre-Fetching & Network Resilience (6–11):**
  - **Configurable `LoadControl`:** Min/max buffer ms, buffer-for-playback, rebuffer ms, optional full-track Wi-Fi buffer (memory-capped).
  - **Next-N Pre-Fetching:** `DefaultPreloadManager` sliding window (1–5 tracks) + parallel cover/lyrics/Canvas prefetch.
  - **Stream-to-Cache Capture:** Shared `CacheDataSource` promotes streamed bytes directly to persistent cache/pinned download.
  - **Signed URL Auto-Refresh:** Intercepts `403`/`410`/timeout in `DataSource`, refreshes stream URL, resumes at exact `positionMs` with jittered exponential backoff.
  - **Proxy, Custom DoH & Timeouts:** Dedicated `OkHttpClient` builder with HTTP/SOCKS5 proxy, DoH resolver, connect/read timeouts; proxy credentials stored encrypted via Android Keystore (`EncryptedSharedPreferences` / Keystore AES-GCM).
  - **Per-Track Network Diagnostics Mini-Panel:** Live read-only sheet (EMA throughput, buffer ahead, cache-hit vs. network ratio, host RTT, active source, recent retries).
* **A3. Power-User Download Manager & Queue Engine (12–17):**
  - **Granular Queue Controls:** Pause, resume, drag-reorder, *Download Next*, cancel, single/batch retry, live speed/ETA/source badge/error reason.
  - **Concurrency & Speed-Cap Sliders:** Parallel workers (1–6) + token-bucket bandwidth cap (MB/s or Unlimited).
  - **Byte-Range Resumable Downloads:** `Range` + `If-Range`/`ETag` validation (`206` append vs. `200` full restart), `.part` temp file, `Content-Length`/FLAC MD5 check before atomic rename.
  - **Condition & Schedule Rules:** Wi-Fi-only, unmetered-only, charging-only, min battery % floor, overnight window (`WorkManager`).
  - **Download Bundles:** Per-track checkboxes for `.lrc`/embedded lyrics, romanization/translation, cover resolution (`600`/`1400`/original), Canvas loop, video cap (`Audio-Only`/`480p`/`720p`/`1080p`).
  - **Audio/Video Decoupling:** Auto-switch to audio-only when backgrounded or on cellular; resume synced video in foreground on Wi-Fi at same position.
* **A4. Smart Offline Sync & Predictive Caching (18–22):**
  - **Rule-Based Auto-Sync:** Dynamic rules (*Last N Liked*, *Top N Monthly*, *Favorite Playlists in FLAC / others Opus*, *Followed Artists New Singles*).
  - **Pinned Offline vs. Rolling LRU Cache:** Separate `NoopCacheEvictor` pinned pool from `AdaptiveCacheEvictor` rolling LRU pool with storage breakdown bar.
  - **Wi-Fi Auto-Upgrade (Lossy → Lossless):** On unmetered Wi-Fi + charging, downloads verified FLAC to `.part`, copies/embeds tags & `.lrc`, atomically swaps only after integrity verification.
  - **Travel Transcode / Downscale:** Opt-in batch downscale via existing FFmpeg/remuxer path, side-by-side or explicit-confirm replace.
  - **Orphan & Temp-File Cleaner:** Scans abandoned `.part`, unreferenced covers/lyrics/Canvas, unlinked downloads with preview-before-delete MB count.
* **A5. Travel Packs, Storage Portability & LAN Transfer (23–27):**
  - **Offline Trip Pack Builder:** Duration + GB budget inputs assembling tagged temporary pack + one-tap *"Clear Trip Pack"*.
  - **Multi-Location SAF Picker & Sanitized Folder Templates:** Extends `SafTreeFiles.kt` with `{artist}/{album}/{track:02d} - {title}.{ext}` sanitizer (blocks `../`, scrubs FAT32/exFAT illegal chars, handles SD/USB detach gracefully).
  - **Sidecar `.lrc` & Full Metadata Export:** Extends `AudioTagWriter.kt` (ReplayGain tags, ID3v2.4 / Vorbis / MP4, sidecar `.lrc`).
  - **Integrity Scanner & Auto-Repair:** Truncation, header, duration mismatch, and all-zero silence checks + batch re-download.
  - **Cross-Device LAN Peer Transfer:** Opt-in ephemeral `NanoHTTPD` server active only while transfer screen is open, pairing PIN/HMAC token auth, SHA-256 verification.
* **A6. Data-Usage Ledger & Guardrails (28):**
  - Daily/monthly Wi-Fi vs. mobile bytes by source (`YTM`, `FLAC_ADDON`, `CANVAS_VIDEO`, `LYRICS_ART`), *"Data Saved by Cache & Offline"*, soft-warning & hard-cap thresholds.

---

## 4. Track B — The 10 Extra Opt-In UI & Appearance Options

1. **Home Screen Widget Studio:** Extends existing `widget/` & `widget/wave/` providers with transparency/blur tint, corner radius, font choice/weight, shadow depth, icon style, clipboard JSON style import/export, and 4×1, 4×2, 2×2, Large & Cover-Screen layouts.
2. **List / Library Background Tuning:** Blurred current artwork or gallery photo behind lists with Blur, Details, Intensity, Saturation sliders + WCAG luminance scrim.
3. **Favorite Playlists Pinning (Issue #426):** Adds `HomeSection.FAVORITE_PLAYLISTS` pinnable/reorderable at top of Home sections.
4. **Full-Screen Custom Lockscreen Player:** Opt-in landscape-friendly `LockscreenPlayerActivity` (`setShowWhenLocked` / `setTurnScreenOn` guarded by API level, clean exit).
5. **Unified 6-Button Action Slot Picker:** Single ordered slot list (`Like`, `Rating`, `Lyrics`, `Queue`, `AddToPlaylist`, `Eq`, `SleepTimer`, `Download`) applied across Now Playing, Media Notification, Lockscreen, and Android Auto (safely capped for Auto).
6. **Album Artwork Shape Masks & Fit Mode:** *Sharp Square*, *Rounded Square*, *Circle*, *Squircle*, *Vinyl Cutout*, *Expressive M3 Shapes* + `Crop` vs. `Fit` toggle.
7. **Per-Playlist & Per-Artist Visual Overrides:** Stored in `entity_ui_overrides` Room table (accent hex, header style, background tint intensity).
8. **Active Track-Row & Queue State Visuals:** Animated mini equalizer bars (paused when stopped/off-screen) vs. accent dot/border, dimmed played/unavailable queue items.
9. **Codec & Status Badge Styling:** `Monochrome`, `Color-Coded`, or `Hidden` + `Subtitle Inline` vs. `Trailing Right` placement.
10. **Header Collapse, System Bars, Scrollbars & TV/Keyboard Focus Rings:** Collapsing vs. slim static header, transparent/scrimmed/hidden Now Playing status bar (edge-to-edge safe insets), custom scrollbar thumb, high-contrast D-pad/keyboard focus rings.

---

## 5. Adversarial Failure-Mode Table

| Failure Mode | Impact | Mitigation |
|---|---|---|
| Android 15+ `dataSync` 6-hour timeout (`ForegroundServiceStartNotAllowedException`) | Overnight album downloads killed | Use API 34+ UIDT `JobService` for user-started packs, `WorkManager` for background sync, and `Service.onTimeout()` calling `stopSelf()` + persisting queue state. |
| Half-written `.part` resume corruption (`200` vs. `206`, stale `ETag`) | Corrupt/unplayable audio | Send `If-Range: <eTag>`; on `200`, truncate `.part` and restart from 0; verify `Content-Length`/header before atomic rename. |
| Crash during Lossy → FLAC auto-upgrade | Loss of working offline track | Download FLAC to `.upgrade.part`, verify header/duration, copy tags, atomically swap; rollback keeps original lossy file intact. |
| Removable microSD/USB SAF URI detaches mid-transfer | IOException / stuck queue | Catch `SecurityException`/`FileNotFoundException` in `SafTreeFiles`, pause item with `"Storage disconnected"`, re-verify `hasPersistedAccess()` on resume. |
| `DefaultPreloadManager` + `ExoPlayer` unshared `Looper` or OOM | `IllegalStateException` / OOM crash | Single `DefaultPreloadManager.Builder` sharing `Looper`, `BandwidthMeter`, `LoadControl`, `TrackSelector`; cap preload window ≤ 5 and memory buffer ≤ 64 MB. |
| R8 stripping `@Serializable`, `JobService`, `Worker`, or Widget receivers | Release-only crashes | Explicit `-keep` rules in `proguard-rules.pro` for new configs, workers, `TransferJobService`, and widget providers. |
| LAN Peer Transfer unauthorized access / path traversal | Arbitrary file read / battery drain | Ephemeral listener only when screen is open, 6-digit pairing PIN + HMAC token, canonical path containment check, SHA-256 verification. |
| Unreadable text over List Backgrounds / 6-Button Auto overflow / TV focus loss | WCAG fail / Auto crash / TV stuck | Adaptive luminance scrim over list backgrounds; slice custom actions to `maxCustomActions` on Android Auto; explicit `focusProperties` + high-contrast focus ring on TV/keyboard. |

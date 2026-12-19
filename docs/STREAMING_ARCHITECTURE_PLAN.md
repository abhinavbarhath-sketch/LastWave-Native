# LastWave — Best-in-Class Streaming Update (Phase 0 Audit)

**Branch target (for implementation):** `feat/best-streaming-update` (not created in Phase 0).  
**Current branch during audit:** `feat/streaming-downloads-extra-ui` (`f878e2b3`).  
**Audit date:** 2026-12-19.  
**Scope:** live code audit only. No playback/streaming behavior changed.

## 0) Fork-preservation guard (required)

Inspected before editing (`git log --oneline upstream/main..HEAD`): fork carries custom work that must remain intact during this effort, including `feat(streaming): activate resilient streaming engine behind opt-in flags (M2)` (`f878e2b3`), `feat(streaming,ui): wire expansion settings, fix no-op transfers, safe-mode, DoH, ledger (M1)` (`234f69a5`), native analytical Spatial8D/DSP graph commits (`6f8652e6`, `62fc66d4`), Material 3 Expressive/Liquid Glass restore (`10a40eee`), Sharpest Lossless (`59864031`), and related fixes. Dirty worktree note (not touched): ` M gradle/gradle-daemon-jvm.properties`.

## 1) Audited surface (exact files)

| File | Lines | Role |
|---|---:|---|
| `app/src/main/java/com/lastwave/app/playback/MusicPlayer.kt` | 11235 | Monolithic playback orchestrator (resolve, queue, preload, recovery, ExoPlayer wiring, upgrades, cache, diagnostics). |
| `app/src/main/java/com/lastwave/app/playback/SharedMedia3LoadControl.kt` | 101 | Opt-in LoadControl builder + sliding-window preload status control. |
| `app/src/main/java/com/lastwave/app/playback/NetworkResilienceEngine.kt` | 458 | Anti-stall hysteresis, expansion quality caps, route/DoH/proxy helpers, waterfall executor, diagnostics snapshot. |
| `app/src/main/java/com/lastwave/app/playback/NetworkTierProfile.kt` | 138 | Network capability -> tier -> quality/cached-only decision. |
| `app/src/main/java/com/lastwave/app/playback/ChunkedRangeDataSource.kt` | 260 | 512 KB bounded-range googlevideo DataSource + 403/410 same-file refresh. |
| `app/src/main/java/com/lastwave/app/data/music/InnerTubeMusicApiStreamResolver.kt` | 1524 | InnerTube resolve/match/probe/cache, direct fast path, InnerTubeX fallback, re-released track fallback. |
| `app/src/main/java/com/lastwave/app/playback/resolve/StreamResolveCoordinator.kt` | 69 | Playback-vs-prefetch resolver coordination. |
| `app/src/main/java/com/lastwave/app/playback/resolve/StreamCache.kt` | 112 | Serializable stream-cache entry/model + TTL/expiry rules. |
| `app/src/main/java/com/lastwave/app/data/music/TextMatch.kt` | 312 | Title/artist/take/duration match scoring and safety guards. |
| `app/src/main/java/com/lastwave/app/data/addon/AddonClient.kt` | 331 | Addon manifest/search/prewarm/stream HTTP client. |
| `app/src/main/java/com/lastwave/app/data/download/ResumableRangeDownloader.kt` | 228 | Range resume decision, token-bucket limiter, atomic swap, SHA-256 verify. |
| `app/src/main/java/com/lastwave/app/data/local/CachePoolManager.kt` | 76 | Pinned-cache owner + storage breakdown. |
| `app/src/main/java/com/lastwave/app/data/usage/DataUsageLedger.kt` | 154 | Room-backed transfer/cap ledger. |
| `app/src/main/java/com/lastwave/app/playback/SignalPath.kt` | 882 | Signal-path truth model / stream health tracker. |
| `app/proguard-rules.pro` | 101 | R8 keep/dontwarn rules. |

Supporting resolve package read for behavior (not in requested list but required by call chain): `playback/resolve/PlaybackResolver.kt`, `PrefetchResolver.kt`, `PlaybackStreamCache.kt`, `StreamExtraction.kt`, `TrackIdentity.kt`.

## 2) Cold-start latency path (current)

Evidence path (tap/queue start -> first audio):

1. **Queue/play entry**: `MusicPlayer.playQueue` (`MusicPlayer.kt:3217`) -> `playQueueInternal` (`3236/3283`) -> `startResolvedQueuePlayback` (`3358`).
2. **State/UI publish + player item setup**: `startResolvedQueuePlayback` builds effective queue/shuffle and sets media items/prepares player (`~3415-3555`, `player.setMediaItems`/`player.prepare` at `3474-3482`, `3541-3546`).
3. **Actual media resolve** is lazy through resolving data source / track resolution. `resolveTrackAudioStream` (`7343`) dedupes in-flight requests (`resolutionRequests` keyed by track+quality+flags) and delegates to `resolveRemoteTrackAudioStream` (`7484`).
4. **Remote resolve order** (`resolveRemoteTrackAudioStream`, `7484-7565+`): local downloaded quick check -> offline-mode short-circuit -> prepared-stream cache hit (`findPreparedStreamFor`) -> optional lossless/provider async (bounded) while YouTube path also resolves; "Best quality first" waits up to `BEST_QUALITY_RESOLVING_WAIT_MS` / startup probe timeout before falling back.
5. **YouTube path** (`resolveYoutubeTrackAudioStream`, `8472`): direct videoId or `findBestMatch` (`TextMatch`/search) -> `resolveYoutubeEntry` (`8503`) -> `StreamResolveCoordinator.resolvePlayback` (`StreamResolveCoordinator.kt:33`) unless non-claim path uses `resolveTrackStream` (`45`).
6. **Playback resolver behavior** (`PlaybackResolver.kt`): joins in-flight same identity, checks disk/memory `PlaybackStreamCache` first (`get`), extracts only on miss (`extract` callback), rejects mismatched videoId, stores via `putFromPlayback`, ignores stale token but may keep completed URL for next tap.
7. **Extractor** (`InnerTubeMusicApiStreamResolver.kt`): checks in-memory stream cache (`peek/latestCachedStream` around `121-156`), then shared in-flight request (`activeStreamRequests`) with `STREAM_RESOLVE_TOTAL_TIMEOUT_MS`; internal resolve tries premium/direct fast path/InnerTubeX fallback/re-released catalog (`resolveAudioStreamInternal` ~`642-700`). Direct fast path orders clients by previous success and network-failure state (`resolveDirectUrlFastPath` ~`487-640`), probes candidates (`probeStream` ~`1058+`).
8. **Player readiness/buffering**: ExoPlayer prepares with `DefaultLoadControl` defaults unless expansion custom load control enabled (`MusicPlayer.kt:2015-2040`, `SharedMedia3LoadControl.kt:25-49`). Initial playback buffer is 2500ms default / 250ms custom playback threshold (`SharedMedia3LoadControl.kt:38`, default builder `250` at `MusicPlayer.kt:2034`).

**Cold-start bottlenecks (file:line):**
- `MusicPlayer.kt:3217-3365` queue start is synchronous orchestration hub on main + async work; monolith makes latency ownership hard to measure.
- `MusicPlayer.kt:7343-7415` per-play resolution dedupe key includes many fields; no explicit first-audio deadline metric surfaced.
- `MusicPlayer.kt:7484-7565` provider/YouTube race is heuristic (`BEST_QUALITY_RESOLVING_WAIT_MS`, startup probe timeout) rather than measured-TTFB/adaptive startup policy.
- `MusicPlayer.kt:8472-8565` search/match (`findBestMatch`) happens on missing videoId path before extract; expensive on cold metadata.
- `InnerTubeMusicApiStreamResolver.kt:155-223` resolution waits on shared deferred with total timeout `STREAM_RESOLVE_TOTAL_TIMEOUT_MS`; prefetch cancellation no longer cancels shared extract (good), but no partial-result/progressive warm metric.
- `InnerTubeMusicApiStreamResolver.kt:487-640` client attempts are sequential over ordered clients with probe/timeout budget; no parallel speculative first-byte race for the selected track.
- `SharedMedia3LoadControl.kt:25-49` / `MusicPlayer.kt:2015-2040` static buffer policy (not real-time throughput/startup-aware except coarse Wi-Fi/full-track flag).

## 3) Prefetch timing / next-track pre-buffering (current)

**What exists:**
- Custom next-track preload: `enrichUpcomingQueue` (`MusicPlayer.kt:4953`) updates artwork/metadata light-touch; `preloadNextTrack` (`5159`) resolves/caches next stream and warms bytes.
- Prefetch deferral during startup: if current track is starting, preload is deferred (`5166-5171`).
- URL/stream resolution prefetch: preloads local quick/deep scan, optional provider resolve, and YouTube via resolver/coordinator path (`5203+`, `5330` area not fully read; resolve path present).
- Byte warm: after publish, waits `NEXT_TRACK_PREFETCH_DELAY_MS = 500L` (`MusicPlayer.kt:10967`, delay used at `5203`) then warms `warmStreamPrefix` (`5399`) or DASH segments (`warmDashPrefix` `5437`).
- Prefix warm reads bounded range (`NEXT_TRACK_PREFETCH_BYTES`, constant defined later in file) into `mediaCache` via `cacheDataSourceFactory` (`5409-5437`).
- Optional Media3 preload manager: only when `expansionConfigCache.preloadNextNCount > 0` (`MusicPlayer.kt:2424-2468`), built with `SlidingWindowPreloadControl` (`SharedMedia3LoadControl.kt:82-100`, `PRELOAD_DURATION_MS=12000`, window 0..5).
- Coordinator prefetch (`StreamResolveCoordinator.kt:54-68`) only enqueues when playback not already owning same video; `PrefetchResolver` prevents duplicate active/cached jobs (`PrefetchResolver.kt:41-56`) and stores with `putIfAbsent`.

**Bottlenecks/gaps (file:line):**
- `MusicPlayer.kt:10967` fixed 500ms delay before prefix warm (not network/startup aware).
- `MusicPlayer.kt:5159-5235` prefetch is mostly next-item only (no 1–2 item speculative warm-up policy by default); queue growth/radio/metadata warms are separate.
- `MusicPlayer.kt:2424-2468` DefaultPreloadManager is opt-in and defaults off (`preloadNextNCount <= 0` returns), so default installs do not get Media3 source-preload window.
- `SharedMedia3LoadControl.kt:99` preload status fixed to 12s (`PRELOAD_DURATION_MS`) regardless of tier/metered state.
- `PrefetchResolver.kt` resolves URL/cache entry only (`onReady` gives `StreamCache`); no byte-range prewarm in resolver layer itself. Byte warming depends on MusicPlayer custom path.
- No explicit metered/Data Saver guard visible in `warmStreamPrefix` itself (`5399-5437`) beyond stream-quality checks/canWarmPlayback; guard likely elsewhere but not proven in audited slice.

## 4) Cache hit / miss behavior (current)

**URL/metadata stream cache:**
- `PlaybackStreamCache` (`playback/resolve/PlaybackStreamCache.kt:27-185`): in-memory `ConcurrentHashMap` keyed by `youtubeVideoId`, disk `streams.json`, max 128 entries (`MAX_ENTRIES=182` in file), expiry based on `StreamCache.isExpired` (2 min margin, `StreamCache.kt:20-24,66-69`).
- `get()` returns null on missing/blank/expired; expired entries invalidated. Hit copies trackId but reuses URL.
- `putFromPlayback` replaces; `putIfAbsent` keeps fresh existing entry (prefetch cannot override playback).
- `PrefetchResolver` uses `putIfAbsent` (`PrefetchResolver.kt:99-106`); `PlaybackResolver` uses `putFromPlayback` (`PlaybackResolver.kt:172-190`).

**In-memory extractor cache:**
- `InnerTubeMusicApiStreamResolver.kt:121-154` checks latest cached stream by videoId+authScope+bitrate limit. Rejects expired and may report playback failure on certain stale cases (`140-147`).

**Byte/media cache:**
- ExoPlayer `SimpleCache` at `context.cacheDir/media_stream_cache` (`MusicPlayer.kt:893-905`) with `AdaptiveCacheEvictor(CacheStoragePolicy.streamCacheLimitBytes())`; listener updates limit.
- Prefix warm checks `mediaCache.isCached(stream.cacheKey, 0L, NEXT_TRACK_PREFETCH_BYTES)` (`MusicPlayer.kt:5408`).
- `ChunkedRangeDataSource` is upstream for playback reads (`MusicPlayer.kt:1041-1062`), wrapped by `CacheDataSource` (`1064-1069`, flags `FLAG_IGNORE_CACHE_ON_ERROR`).

**Bottlenecks/gaps (file:line):**
- `PlaybackStreamCache.kt`: fixed 128-entry cap, no size/quality-aware scoring, no "hot track" policy.
- `CachePoolManager.kt:36-75` tracks `player_cache` dir for rolling audio bytes (`55`) but actual playback cache is `media_stream_cache` (`MusicPlayer.kt:893`) — storage breakdown may under-report real rolling audio cache.
- `MusicPlayer.kt:1068` `FLAG_IGNORE_CACHE_ON_ERROR` is safe but can hide cache-read failures as network re-fetches (costly on metered/flaky links).
- No explicit cache-to-download promotion path observed in audited files; downloads use `ResumableRangeDownloader` and separate logic (not audited end-to-end).

## 5) Retry / failover order (current)

**Player error handling (`MusicPlayer.kt:1566-1655+`):**
- Ignores errors while casting.
- Classifies transient IO (`408` / network connection failed/timeout/unspecified) vs fatal HTTP (`401/403/404/410/416`).
- One immediate same-stream retry for transient IO when not fatal and stream not expired (`1627-1635`), preserving position.
- Marks lossless bypass for decode/format failures (not transport failures) (`1648-1658`).
- Invalidates/reports YouTube playback failure on 403/416 or missing candidate (`1659-1666`).

**Playback recovery loop (`MusicPlayer.kt:6514-6665+`):**
- Keeps same track buffering and repeatedly re-resolves in place.
- Backoff: exponential (`RECOVERY_BACKOFF_BASE_MS << attempt`) capped by `RECOVERY_BACKOFF_MAX_MS`; polls every 250ms so manual retry can interrupt.
- Re-resolve uses `resolveTrackAudioStream` with `allowLocalDownloads=false`; first attempt may retry lossless unless bypassed, later attempts disable lossless budget (`6579-6591`).
- On success, replaces media item, seeks to resume position, prepares/plays, clears error, preloads next, schedules quality upgrade if not lossless.

**Stream URL refresh (`MusicPlayer.kt:1081-1137`, `ChunkedRangeDataSource.kt:132-172`):**
- DataSource catches 403/410 for YouTube/googlevideo chunk opens, calls refresher (max 2 refreshes/open, `ChunkedRangeDataSource.kt:246`).
- Refresher runs `runBlocking` on loader thread (`MusicPlayer.kt:1097`) with `SEAMLESS_URL_REFRESH_TIMEOUT_MS`, invalidates cache, re-resolves same video, accepts only same itag+same contentLength and different URL.
- On mismatch/failure, reports playback failure and returns null -> original error bubbles.

**Resolver failover (`InnerTubeMusicApiStreamResolver.kt`):**
- Direct fast path tries ordered clients (`VISIONOS`/previous winner/etc., then WEB_REMIX path for signed-in cases). Maintains `failedClientsUntil` cooldowns (`508-515`, `noteAttempt`/state not fully shown).
- Probe rejects expired, bad content-type, non-200/206, or short/unreadable body (`1058-1125`).
- Falls back to InnerTubeX (`705-764`) and re-released catalog track (`706-739`, `742+`) when unavailable.
- `NetworkResilienceEngine.executeWaterfall` (`312-345`) provides generic source waterfall utility with diagnostics update, but provider health/429-aware circuit breaker is not implemented here.

**Download resume (`ResumableRangeDownloader.kt:95-228`):**
- Uses `Range` + `If-Range` when existing bytes and ETag known (`105-113`).
- `RangeResumePolicy.decideAction` (`37-63`): 416+complete => already complete; 200 => restart; 206+etag mismatch => restart; 206 append only when existing bytes > 0.
- Writes `.part`, syncs fd, validates total size and optional SHA-256, atomically swaps (`172-227`).

**Bottlenecks/gaps (file:line):**
- `MusicPlayer.kt:1081-1137` refresher uses `runBlocking` inside loader callback (blocks loader thread) and only one resolve attempt.
- `ChunkedRangeDataSource.kt:132-157` refresh only on 403/410; transient network IO gets one retry only when no bytes read (`154-156`). No proactive refresh before expiry.
- `NetworkResilienceEngine.kt:312-345` waterfall has no per-source latency/error-rate circuit breaker, no 429/403 classification, no persisted health.
- `AddonClient.kt:138-330` no retry/backoff/circuit breaker; fixed 6s connect / 8s read timeouts; prewarm returns bool only.
- `ResumableRangeDownloader.kt:95-170` no retry loop/backoff for transient mid-download failures; caller must restart. No explicit validation that server honored range beyond status+If-Range policy.

## 6) R8 / ProGuard keep rules (current)

`app/proguard-rules.pro` (101 lines) currently:
- Keeps JNI bridges: `NativeAudioEngine`, `NativeSecrets` (`10-12`).
- Keeps kotlinx.serialization companions/serializers and `@Serializable` classes (`14-29`).
- Keeps Room entities/DAOs (`31-34`).
- Keeps Hilt/Glance/widget classes (`36-47`), Jsoup (`49-52`), InnerTubeX/Ktor engine classes and suppresses related warnings (`54-71`, `73-79`).
- Keeps `com.lastwave.app.data.music.**` and `podcast.**` models (`81-91`).
- Keeps Media3 FFmpeg decoder classes (`94-96`).
- `-dontobfuscate` but shrinking/optimization still active (`98-102` comment states).
- Keeps Wear sync, UIDT/WorkManager/ForegroundTransferService (`104-112`).

**R8/shrinking risk notes for streaming plan:**
- No missing keep found for current audited reflection/JNI surfaces; JNI names are explicitly kept.
- New streaming workers/serializers/entities must remain keep-safe: Room entities/DAOs are covered by annotation keeps; `@Serializable` models are covered generally; WorkManager/foreground service classes already kept.
- `DataUsageRecordEntity` / DAO are Room-annotated (safe under current rules). `StreamingExpansionConfig` is `@Serializable` (safe).
- If future milestones add reflection-created resolvers, OkHttp interceptors, or serialized polymorphic types, add targeted keeps in same file.
- `dontobfuscate` reduces rename-risk but does not remove shrink-risk for unused reflective paths.

## 7) Initial bottleneck map (requested focus)

- **Cold start / startup ownership:** `MusicPlayer.kt:3217`, `3283`, `3358`, `7343`, `7484`, `8472`, `8503`; `playback/resolve/PlaybackResolver.kt:75-170`; `InnerTubeMusicApiStreamResolver.kt:155-223`, `487-640`, `642-700`.
- **Prefetch / pre-buffer:** `MusicPlayer.kt:2424-2468`, `4953-4995`, `5159-5235`, `5399-5465`, `10967`; `SharedMedia3LoadControl.kt:56-100`; `StreamResolveCoordinator.kt:54-68`; `PrefetchResolver.kt:33-132`.
- **Cache behavior:** `MusicPlayer.kt:893-905`, `1041-1069`; `playback/resolve/PlaybackStreamCache.kt:27-185`; `playback/resolve/StreamCache.kt:20-112`; `CachePoolManager.kt:52-75`; `InnerTubeMusicApiStreamResolver.kt:121-154`.
- **Retry/failover/URL refresh:** `MusicPlayer.kt:1081-1137`, `1566-1666`, `6514-6665`; `ChunkedRangeDataSource.kt:97-172`, `244-259`; `NetworkResilienceEngine.kt:312-352`; `InnerTubeMusicApiStreamResolver.kt:1058-1125`.
- **Quality/routing/diagnostics:** `NetworkTierProfile.kt:26-138`; `NetworkResilienceEngine.kt:129-305`, `399-401`; `DataUsageLedger.kt:88-154`; `SignalPath.kt:51-220` (model/report) and tracker sections (`796+`).
- **Download resume:** `ResumableRangeDownloader.kt:27-228`.
- **Addon path:** `AddonClient.kt:95-330`.

## 8) Verification status (Phase 0)

- **Verified:** source inspection + line mapping via `rg`/`sed`/file reads; git history checked (`upstream/main..HEAD`); no code edits outside this doc.
- **Not verified:** no Gradle build, no unit tests, no device/runtime playback test, no byte-level cache inspection on device, no network capture. Latency numbers above are path-based (code evidence), not measured milliseconds from a trace.

## 9) Phase 1 gate

Phase 0 is complete. **Paused for approval before Phase 1 implementation** (per instructions). If approved, next step is Milestone 1 on `feat/best-streaming-update` with an Architecture & Trade-Off Block before coding.

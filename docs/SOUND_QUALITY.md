# Sound Quality — the 18 honest-quality features

Implemented 2026-12-14 on top of the existing StreamingQualityPolicy,
SpectralCutoffAnalyzer, LoudnessNormalizer and addon-race machinery.
Pure policy lives in `app/src/main/java/com/lastwave/app/data/quality/`
(no Android deps, unit-tested in `QualityEngineTest`); persisted switches
in `QualityStore` (Settings → Sound quality), read synchronously via
`QualityRuntime` by hot paths.

| # | Feature | Where |
|---|---|---|
| 1 | Spectral-truth streaming | `MusicPlayer.probeSpectralStreamAsync` decodes the resolved stream via `playback/PcmProbe`, judges with `SpectralTruth`, badges "Upsampled source · ~16 kHz" (`QualityBadge`), steps down mid-track (<60 s) and on later plays via the verdict cache. DASH manifests are skipped (no single file to decode). |
| 2 | Codec-aware rendition + measured badge + anti-fraud | Existing YouTube sorter already ranks Opus first; `RenditionChoice` adds the VBR anti-fraud rule. Enforced at download tier loop and in `LosslessMusicApi` ("high" answers <240 kbps rejected). Badges come from measured codec/bitrate (`QualityBadge`, post-download `AudioHeaderInspector`). |
| 3 | Bluetooth/USB output ceiling | `OutputCeilingPolicy` from `BluetoothCodecHelper` + device scan, cached 5 s in `MusicPlayer.currentOutputCeiling()`, applied in `selectedStreamingQuality`. SBC→320, LDAC-330→320, LDAC-990→CD, USB/wired→unlimited. |
| 4 | Sample-rate-matched renditions | YouTube sorter tie-break: 48 kHz gets a 1.08 score factor within the same codec rank (`sampleRateMatchFactor`). |
| 5 | True-peak-safe loudness | `TruePeak` 4× Catmull-Rom estimate guards gain in `LoudnessStage` (per-buffer instant cut + track guard) and `LoudnessNormalizer.applyTruePeakGuard` (−1 dBTP). Offline scanner now measures real true peak. Headroom surfaces in Signal Path (`SignalPath.truePeakHeadroomDb` + dialog row). |
| 6 | Hedged mirror racing | `LosslessMusicApi`: with hedgedRacing on, multiple addons race (existing `raceAddons`) instead of sequential turns. `HedgedRace` generic helper tested. |
| 7 | Context-depth preload | `PreloadPolicy`: Wi-Fi + charging/fast-link earns depth 2–3. `preloadNextTrack` publishes ahead items sequentially on the same job after the next track. Never metered, never in battery saver. |
| 8 | Adaptive range/connection policy | `RangePolicy`: googlevideo stays 512 KB (token limit); other CDNs use larger ranges (≥1–4 MB by measured link; downloads floor at the policy size). |
| 9 | Per-part integrity manifest | `PartManifest` (SHA-256 per range). `downloadInRanges` writes a sidecar at completion and salvages verified ranges on resume (re-fetch only corrupt ones). Final files get a private manifest record; `TrackDownloadManager.verifyDownloadParts` reports corrupt ranges. |
| 10 | Auto-tuned parallelism | `ParallelPolicy.partCount` by size/link, shed to 2 under battery saver/thermal (thermal via `PowerManager` API 29+ guard). YouTube keeps token-paced 4. Measured link is null in the download path today, so sizing is by file size + device state. |
| 11 | Audio-fingerprint dedupe | `PcmFingerprint` loudness-envelope over decoded PCM (`PcmProbe`, first 30 s), stored in `downloaded_tracks.pcmFingerprint` (DB v18). At persist time a same-recording match with ≥ quality keeps the existing file. |
| 12 | No-lossy-into-FLAC + spectral label | `DownloadTruth.planStorage`: lossy sources named `.flac` are saved with their real extension/badge at download finalize. Every lossless download stores measured `spectralCutoffHz` (DB v18) and upsampled files are badged "FLAC · Upsampled ~16 kHz". Rows now also persist measured `bitrateKbps`. |
| 13 | Source health memory | `SourceHealthMemory.shared`: per-addon success/latency + circuit breaker (3 failures → 60 s open, half-open retry). `LosslessMusicApi` orders addons by score and records race/order outcomes. |
| 14 | Tag/lyrics auto-heal | `DownloadHealWorker` (WorkManager, UNMETERED + battery-not-low, daily): `TrackDownloadManager.healMissingTagsLyrics` fetches lyrics, artwork, re-embeds tags, writes `.lrc`, updates rows. Capped 25/run. |
| 15 | Upgrade radar | `DownloadTruth.radarCandidates` (size deltas in Sound Quality screen, Queue button → `upgradeDownloads`). The daily worker also queues ≤3 upgrades when the radar switch is on. |
| 16 | Gapless metadata | `GaplessTrim` (Opus encoder-delay/padding from granule, MP4 edit-list windows). Wired into `WebmOpusRemuxer` final-granule clamp (sample-exact vs declared duration). MP4/FLAC remux paths are bit-exact copies with no delay concept; Automix transition log remains roadmap work. |
| 17 | Quality audition (A/B) | Player audio sheet → "Quality A/B": same passage at current tier vs one tier up via the existing quality swap (`MusicPlayer.start/stopQualityAudition`), verdict wording from `Audition`. Needs Fast-start mode for lossless upgrades (existing guard). |
| 18 | Per-playlist quality policy | `PlaylistQualityPolicy` (ceiling + hi-res-only floor) stored per playlist id in `QualityStore`. Applied in streaming resolution (track carries `contextPlaylistId` through queue extras) and in `PlaylistViewModel.downloadPlaylist` (qualityOverride). UI: playlist ⋮ → "Quality for this playlist". |

## Otherworldly UI redesign

Hub rewritten presentation-only (same prefs/ViewModel calls): plain intro +
"extras on now" count, DEAF-FIRST live block only when active, four
collapsible groups in everyday language ("Feel it, don't just hear it",
"Music that adapts to you", "Hear it your way", "Fix it & prove it"),
DJ text machinery moved into a "Talk to your DJ" sheet, explore rows at the
bottom. `OtherworldlyCommon` upgraded (whole-row toggles with icons, app
switch colors, action rows). Taste/Senses got plain intros + themed sliders.
Settings subtitle updated to plain language.

## Verification

- `QualityEngineTest` (20 tests): compiled and run locally with kotlinc +
  JUnit (20/20 pass). Covers every engine above.
- Full app compile/release: **not run on this phone** — Gradle cannot start
  on the Termux JDK (known limitation); verify via GitHub CI.

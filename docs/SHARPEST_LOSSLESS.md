# Sharpest Lossless — measured, not claimed

Implemented alongside the removal of the Living Studio suite (ui/living +
data/living deleted outright, 2026-12-16). Pure policy lives in
`app/src/main/java/com/lastwave/app/data/quality/` (`Sharpness.kt`,
`CueSheet.kt`, `FftSpectrum.kt`; no Android deps, unit-tested in
`SharpnessEngineTest`). Wiring status is stated per item: **wired** means a
live call path consumes it today; **engine** means the tested pure logic
exists and a UI/call-site is the remaining step — nothing below claims a UI
that is not there.

| # | Feature | Where | Status |
|---|---|---|---|
| 1 | Verification auction | `VerificationAuction` scores every racing addon's answer (tier, claimed depth, master match); `LosslessMusicApi.raceAddons` collects answers inside a 2.5 s grace window after the first, plays the best score, logs `event=auction …` to diagnostics. Pref `verificationAuction` (Settings → Sound quality → Sharpest lossless). | WIRED |
| 2 | Effective bit depth | `EffectiveBits.fromFloats/fromInts`; `SpectralCutoffAnalyzer` reports it per probe, `SpectralTruth` carries it on the judgement. A "24-bit" file holding 16-bit samples measures 16. Caveat: decoded-probe floor (dither/downmix can only lower it). | WIRED (measurement + judgement); badge text pending |
| 3 | Master guard | `MasterGuard.matches` (ISRC equality + duration ±1.5 s); consumed by the auction's `masterMatch`. | WIRED |
| 4 | Lossless Lock | `LosslessLock.decide`; `MusicPlayer.resolveLosslessTrackAudioStream` holds (returns null, logs `[LOSSLESS-LOCK]`) instead of the lossy JioSaavn fallback when on. Pref `losslessLock`. | WIRED |
| 5 | Dynamic range | `DynamicRange.analyze` (block-RMS DR estimate, crest, LRA); `OfflineLoudnessScanner` now measures DR/crest in the same single decode and stores them in `CachedLoudness.drDb/crestDb` (old cache JSON still decodes). | WIRED (measurement + cache); display pending |
| 6 | Integer-path ledger | `IntegrityLedger.evaluate` builds the penalty list; `SignalPath` computes it every report from existing inputs (SRC, clock fallback, volume scaling, DSP, underruns, failed checks). | WIRED |
| 7 | Hardware/fixed volume warning | Already in Signal Path gain-staging checks; now also penalised in the ledger (#6) instead of only described. | WIRED (via #6) |
| 8 | Clock truth | Exclusive-clock checks already existed; clock-fallback resampling now also penalised in the ledger. | WIRED (via #6) |
| 9 | Integrity score | `SignalPathReport.integrityScore/Grade/Penalties`, rendered under Fidelity in `SignalPathDialog` ("Integrity A · 100", penalties listed). | WIRED |
| 10 | Spec sheet | `SpecSheet.lines(TrackSpecFields)` — codec, container vs effective depth, measured bandwidth, DR, LUFS, true peak, ReplayGain presence; unknowns omitted, padding called out. | ENGINE |
| 11 | FFT lab | `FftSpectrum.magnitudesDb/peakBand` (radix-2 FFT, Hann, 48 log bands 20 Hz–20 kHz). The existing 16-band telemetry UI is unchanged. | ENGINE |
| 12 | Blind ABX level match | `LevelMatch.gainDbToMatch` (clamped ±12 dB) for the existing ABX/audition engines. | ENGINE |
| 13 | Integrity log | `FfpLog.build/sha256Hex` (AccurateRip-style `path=sha256`, sorted). Per-part manifests already guard downloads; a full-file export screen is pending. | ENGINE |
| 14 | Sharpness-ranked radar | `RadarSnapshot.cutoffHz/drDb` → `SharpnessRank.score`; radar now orders dullest measured copies first (was size-delta order). Quality screen passes stored `spectralCutoffHz`. | WIRED |
| 15 | Sharpness filters / smart playlist | `SharpnessRank.isSharp` predicate over measured cutoff + honest depth. Library filter UI pending. | ENGINE |
| 16 | CUE disc images | `CueSheet.parse/ranges` (FILE/TITLE/PERFORMER/TRACK/INDEX 00+01, 75 fps frames → ms, pregap preserved). Local-library split playback UI pending; SACD ISO binary parsing is **not** claimed. | ENGINE |
| 17 | Archival export | `FfpLog` (#13) is the checksum half; portable tree export reusing `DownloadTruth` storage planning is pending. | ENGINE (checksum half) |

## Verification

- `SharpnessEngineTest` (14 tests): effective-bits padding detection, DR
  separation, master guard, auction picking an honest CD over a fake hi-res,
  lock hold→amber, ledger scoring, spec-sheet lines, sharpness ranking, CUE
  parsing/ranges, FFT peak band, FFP log, level match.
- **Not run on this phone** — no kotlinc/Gradle on the Termux JDK (known
  limitation); verify via GitHub CI. Full-app wiring (auction grace window,
  lock hold, Signal Path fields, scanner triple) is review-verified only
  until CI/on-device confirms.

## Explicitly not built

Forced upsampling to 768 kHz/DSD, padded-depth marketing, MQA unfolding, or
any toggle that exists only to hide a bug. Sharp = measured, fakes rejected,
blur itemised, proof attached.

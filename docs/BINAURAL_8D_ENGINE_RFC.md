# Binaural 8D Spatial Audio Engine RFC (`Spatial8DNode`)

**Status:** Phase 1 Design RFC — approved decisions recorded below, pre-implementation
**Target Repo:** `Clash-Projects/LastWave-Native` (GPL-3.0-only)
**Native Module:** `app/src/main/cpp/` (`lastwave_audio`, C++20, 16 KB ELF page-aligned)
**Phase 0:** Repository audit completed before this RFC (PCM paths, collision
inventory, library license/size/alignment measurements). This RFC supersedes the
"Binaural Upmix / 8D" row of `docs/DSP_ENGINE_RFC.md` (§13); that document's other
sections stand.

---

## 0. Approved decisions (Phase 0 gate)

| Decision | Choice | Consequence |
|---|---|---|
| Renderer backend v1 | **Analytical C++20 core** | Zero APK growth, no new binary dependency. A measured-HRTF FIR backend joins later in v1 behind the same interface, engaged only by a user-imported `.sofa`. |
| Steam Audio v4.8.1 | **Rejected** | Passes Apache-2.0 and 16 KB alignment (measured: all LOAD `Align 0x4000`), but `libphonon.so` is 21.5 MB (arm64) / 18.9 MB (armv7) / 21.0 MB (x64) / 18.7 MB (x86) and the app ships a universal APK (~80 MB raw added) for a game-scene API of which we would use only binaural rendering. |
| Route coverage | **Native node, incl. converted routes** | Runs wherever `DspProcessor` runs (mixer processed path + USB/internal *converted* paths). Raw bit-perfect-direct and raw USB-exclusive always bypass; UI/Signal Path state the bypass instead of failing silently. |
| v1 scope | Presets + reset + honest UI, **static azimuths**, **custom `.sofa` import**, **head tracking** | Sequenced as milestones M2–M5 below; the analytical orbit core (M1) ships first and default-OFF. |
| Branch | `feat/refined-binaural-8d` from existing HEAD | Dirty streaming-downloads work rides along untouched; 8D commits stage files selectively. |

**Non-goals:** rewriting PEQ/AutoEQ/ReplayGain/USB-driver internals, Room schema
changes, theme/navigation changes, Ambisonics, multichannel rendering, Steam
Audio, Google Resonance Audio (reference math only — archived upstream).

**Prime invariant:** with factory settings untouched the engine is OFF and the
signal path is bit-identical to today (same early-return bypass the existing
enhancements use; verified by test in §11).

---

## 1. What exists today (audit summary — extend, don't collide)

- A Kotlin stage (`spatial/Spatial8dProcessor.kt`) already implements Woodworth
  ITD + ILD + far-ear low-pass + Schroeder hall, default OFF, keys
  `lw_spatial_8d_*` (`SettingsPreferences.kt:714-717`). It runs only on the
  processed mixer path, after native DSP + `LoudnessStage`, and only for stereo.
- Native BS2B crossfeed exists in the per-frame loop (`DspProcessor.cpp:1519`).
- `DspGraph` snapshots are published but **never read by `process()`** — node
  order is hardcoded in C++. Node 16 (`kBinauralUpmix` / `BINAURAL_UPMIX`) is a
  label with telemetry slots; `DspChainRepository.applyToEngine` has no mapping
  for it, so the chain editor's 8D toggle is currently inert.
- Defects this design must fix, not inherit:
  1. Kotlin stage allocates a `Pair` per frame ×2 and evaluates 3–4 `sin()` per
     frame (contradicts its own "allocation-free" comment).
  2. Full-band ITD/ILD — bass image wanders with the orbit (ear pressure, LF
     image smear). No LF protection.
  3. Kotlin stage ignores System-Effects (`systemFlattened`) mode — every native
     setter is gated, the stage is not → double-processing with external Dolby/EQ.
  4. "Reset Spatial DSP" (`AudioControlsSheet.kt:880`) does not reset the 8D keys.
  5. Mono sources are skipped entirely.
  6. Signal Path has no 8D field; graph telemetry for node 16 reads 0 forever.

---

## 2. Architecture

### 2.1 One node, two backends, one interface

```
                 ┌──────────────────────── SpatialRendererBackend ────────────────────────┐
                 │  configure(sampleRate) · prepareHrtf(tables) · renderBlock(...)      │
                 │  latencySamples() · reset()                                          │
                 └───────────────▲────────────────────────────────▲───────────────────────┘
                                 │                                │
                    AnalyticalBackend (default, always built)   FirHrtfBackend (engaged
                    ITD + ILD + head-shadow LP + LF split       only by imported .sofa)
```

- `Spatial8DNode` (new `app/src/main/cpp/Spatial8DNode.{h,cpp}`) owns parameters,
  azimuth composition, wet/dry ramps, LF split, hall return, telemetry, and the
  active backend pointer. Backends are plain structs behind the interface; the
  analytical backend is the fallback for every failure path (§9).
- The node lives inside `DspProcessor` exactly like `RoomReverbNode` /
  `StereoEchoNode` today: atomic targets, smoothed currents, `process()` call in
  the block-node section, `configure()`/`reset()` hooks, broadcast setters for
  JNI (`forEachDsp` registry pattern, `DspProcessor.cpp:109`).
- Both live `DspProcessor` instances (`oboeDsp_`, `mediaDsp_` in `AudioEngine`)
  receive broadcasts, so the dormant Oboe path and the live Media3 path behave
  identically with no extra code.

### 2.2 Placement in the hardcoded chain

`DspProcessor::process()` today: [ParametricEq] → per-frame loop (15-band EQ →
clarity → stereo width → **crossfeed** → tube warmth → routing/polarity → night →
A/B blend → balance → legacy limiter/clamp) → block nodes in fixed order
(`vdc, linearGEQ, dynamicEQ, iso226, convolver, tubeTape, subBass, exciter,
multiband, fet, transient, roomReverb, stereoEcho, voiceAndPan, liveprog, agc,
truePeakLimiter`) → `smoothVolume` → sanitize/meter.

**Insert `spatial8d_` immediately before `roomReverb_`** (after transient
shaper). Rationale:

- Spatialization is a *placement* transform: it should see the finished tonal
  balance, so it sits late — matching where the Kotlin stage effectively sat
  (after all native DSP).
- `roomReverb`/`stereoEcho` after it means tails stay world-static while the
  direct image orbits — physically sensible (room doesn't follow the source)
  and avoids orbit-modulated feedback paths.
- `truePeakLimiter` and `smoothVolume` still run downstream (§2.2 order), so
  orbit gain changes are caught by peak protection. The node's own output is
  additionally clamped (§3).
- Crossfeed (per-frame loop, earlier) chains before 8D: BS2B spectral
  correction first, placement second. Both on is legal; UI warns it is a
  strong combination (§8).
- Pan (`voiceAndPan.voice`) runs after placement; a static pan offset after an
  orbiting image is user intent, not a fight — documented, left alone.

Because `DspGraph` order is not executed (§1), this RFC documents the chain as
fixed-order. The chain-editor node 16 becomes a real enable/wet overlay (§6.3),
not a reorder claim.

### 2.3 Bit-perfect exemption (the PEQ precedent)

`process()` early-returns when `bitPerfectEnabled_` except for `ParametricEq`
("the user asked for the correction, so it is applied and the verdict reports
'Direct + EQ'", `DspProcessor.h:459-462`). `Spatial8DNode` follows the same
rule: when the user enables 8D, it runs even under the native bit-perfect flag
(compat/converted paths), output clamped to ±1.0, and the signal-path verdict
already fails gold for resampled/converted routes (`clockFallbackResampled`),
so honesty is preserved. On *raw* direct routes the node never executes at all
(the sink never calls the processor) — that bypass is structural, not a flag.

The bypass predicates must include the node or it will never run in the common
case (all other enhancements off):

- `enhancementTargeted` gains `spatialTarget > 0` (incl. mode != Off, wet > 0,
  backend engaged) — `DspProcessor.cpp:1152`.
- `enhancementStateActive` gains `currentSpatialWet_ > 0 || spatialChainActive_`
  — `DspProcessor.cpp:1166`. Without these, `controlsBypassed && stateBypassed`
  returns at line 1188 before any block node.

---

## 3. Real-time hygiene (hard rules for the node)

Inside `Spatial8DNode::process()` and both backends:

- **Zero** `std::mutex`, heap allocation (`new`/`malloc`/`vector` growth), JNI
  calls, file I/O, and logging. All buffers are fixed-size members allocated at
  configure time on the control thread.
- **Zero per-sample transcendentals.** `sin/cos/exp` are evaluated **once per
  block**; delay/ILD/LP coefficients are ramped linearly across the block's
  frames (block-start → block-end values), which is click-free at orbit speeds
  (≤0.8 Hz ⇒ Δazimuth per 1024-frame block ≤ 0.06° @48 kHz).
- Parameters arrive as `std::atomic<float/int>` targets (existing pattern);
  currents ease toward targets in-process (wet: 50 ms ramp computed from the
  configured sample rate, **not** the fixed `1/2400` per-frame step other nodes
  use — at 384 kHz that step is 2.5 ms and clicks).
- `double` state for recursive filters (LP, crossover), `float` datapath
  elsewhere — matching `Crossfeed`/`Biquad` conventions. FTZ/DAZ already armed
  by `process()` entry guard.
- Every output sample passes the existing sanitize path; the node additionally
  clamps its wet output to ±0.999 and settles (zeroes denormal states) once per
  block, like `Crossfeed::settle()`.
- `noexcept` everywhere; sample rates outside 8 kHz–384 kHz or channel counts
  other than 1/2 ⇒ node returns untouched (processor already asserts 1–2ch).

---

## 4. Analytical backend — the refined math

Input model: the stereo mix is treated as a soundstage rotated by azimuth θ
(the shipped semantics, kept deliberately — true per-object rendering of a
2-channel mix is impossible, and pretending otherwise would be dishonest).
θ = 0 front, +90° right, ±180° back. Composition in §5.

### 4.1 Low-frequency protection (the main refinement)

Linkwitz-Riley 4th-order split per channel at `f_c = 280 Hz` (fixed internal
constant, `double` biquad state; two cascaded Butterworth-2 sections per band,
Q = 0.5412 / 1.3066):

```
lp = LP4(x)                hf = HP4(x)        (lp + hf ≡ x, phase-coherent LR sum)
```

- **LF band** (`lp`): passed through with zero delay, unity gains — magnitude-
  coherent recombination (absolute LF phase rotates as in any minimum-phase
  crossover; measured host-test: max|L−R| = 0.007 at 100 Hz, RMS ±2%), and low
  imaging/pressure untouched when wet > 0. (Bit-exact identity holds only
  when the node is fully disabled — which is the factory default.)
- **HF band** (`hf`): fully spatialized (§4.2–4.4).
- Output = `lp_dry + hf_spatial`.
- *Amendment (M1 implementation):* the original draft specified a 1-pole
  complementary split. The host test measured its phase-complement error at
  100 Hz (HF leakage ≈ −9.5 dB, L−R error above tolerance) — 1-pole leakage is
  worst exactly in the 100–300 Hz pressure band this split exists to protect.
  LR4 leakage at 100 Hz is ≈ −46 dB. Design changed to LR4; test tolerances
  in §11 now pass with margin.

Mono input (channelCount == 1): the single channel is spatialized as one
source at θ into two ears (fixes defect §1.5) after the same split; LF stays
diotic. Processor duplicates mono→stereo downstream per existing behavior.

### 4.2 ITD — Woodworth with cubic interpolation

```
|(θ)| ≤ π/2 :  τ = (r/c)·(|θ| + sin|θ|)
|θ| >  π/2 :  τ = (r/c)·(π − |θ| + sin|θ|)        r = 0.0875 m, c = 343 m/s
```
(same folding as `BinauralMath.itdSeconds` — continuity verified by test).
Sign: positive θ ⇒ right ear first. Near ear is never delayed (output latency
0 samples, causal). Delays read from 512-entry circular lines (covers
384 kHz: max τ·sr ≈ 254 samples + interpolation taps).

Interpolation: 4-tap Catmull-Rom cubic (vs. today's linear). Linear
interpolation at large fractional delays is an HF low-pass with combing;
cubic costs 4 MACs/frame and keeps the far-ear sheen from the head-shadow LP
the only intentional HFloss. Delay/gain ramps are per-block linear (§3).

### 4.3 ILD — frequency-weighted, equal-power

```
side     = |sin θ|
farGain  = 1 − 0.62·side^1.5        (HF band; ≈ −8.4 dB max, ipsilateral = 1.0)
LF band gains = 1.0                  (by construction, §4.1)
power    = sqrt(2 / (gL² + gR²))     (equal-power normalization)
```

Equal-power normalization is new vs. the Kotlin stage (which dips total power
at ±90°): orbit loudness wobble is removed at the source instead of relying on
downstream loudness/limiter to catch it. The existing 0.18 cross-blend
(`1−|sinθ|` weighted) is retained — it keeps hard-panned stems cohesive at
front/back — applied pre-gain, inside the HF path only.

### 4.4 Head-shadow low-pass (far ear only)

One-pole LP, `double` state, cutoff `5200 − 3800·|sinθ|` Hz (1.4–5.2 kHz,
unchanged from `BinauralMath.farEarCutoffHz`), applied only to the delayed
(far) ear's HF path; near ear bypasses (α = 1 exactly, state tracks input so
re-engagement is click-free).

### 4.5 Hall return (preserving `roomMix` semantics)

Existing users have a `roomMix` preference; the node keeps a minimal embedded
hall inside the wet path: the shipped Schroeder network (4 damped combs + 2
allpass per channel) ported to native, fixed-size tables precomputed at
`configure()` per sample rate, fed from the spatialized HF mid plus dry LF mid
at −13 dB, returned at `roomMix · 0.48`. This is deliberately *not* the
`RoomReverbNode` (user FDN, runs after placement, world-static); the embedded
hall is part of the 8D wet character. Both can be enabled ("orbiting hall +
room tail"); UI copy says so. Feedback 0.78 < 1 with per-block settle; tail is
flushed by `reset()` on seek/flush (existing sink calls `spatial8d.reset()`
at `NativeProcessingAudioSink.kt:2254,2315` — native `reset()` mirrors it,
preserving orbit phase like the Kotlin `reset()` does).

### 4.6 Budget

Per frame: 2× one-pole split, 2× cubic reads (4 MACs each), cross-blend, LP×1,
hall (8 comb touches + 4 allpass only when `roomMix > 0`). ≈ 30 flops/frame —
well under 0.5% CPU @48 kHz, ~3% @384 kHz, measured live via graph telemetry
(§7). No explicit NEON intrinsics in v1; scalar `float` loop auto-vectorizes
in the inner interpolation-free sections. Revisit only if telemetry says so.

---

## 5. Azimuth composition: orbit, static, head tracking

Effective azimuth per block, computed control-side and handed to the node as
smoothed targets:

```
θ_effective = θ_mode − θ_headYaw          (headYaw = 0 when head tracking off)

θ_mode = orbit:   θ += 2π · speedHz · blockSeconds   (phase kept across tracks/seeks)
         static:  θ = azimuthDeg (directly, ramped over 50 ms to avoid image jumps)
```

- **Orbit** — existing behavior, speed clamp 0.02–0.80 Hz (UI exposes
  0.05–0.50). Direction fixed counter-clockwise viewed from above (+θ = right
  first = image moves front→right→back relative to listener? — sign convention
  locked by the existing `BinauralMath` tests; do not flip silently).
- **Static** — new `mode=static` with `azimuthDeg ∈ [−180, 180]`. Presets:
  Front 0°, Left −90°, Right +90°, Back 180°. Static is also the
  head-tracking-friendly mode (world-locked source).
- **Head tracking** (M5, opt-in, default OFF): `TYPE_GAME_ROTATION_VECTOR`
  (absolute yaw, no integration drift) sampled on a dedicated sensor-handler
  thread; yaw is zeroed on enable, delta published into an atomic
  `headYawDeg` (low-passed at ~8 Hz to reject jitter). Composition above makes
  the image world-locked: turn head right ⇒ source appears to move left.
  Honest limits documented in UI: meaningful mainly with the phone
  head-mounted; with the phone in a pocket it tracks the pocket. Battery cost
  is real but small (game RV at ~50 Hz, SENSOR_DELAY_GAME); listener is
  registered only while playback is active **and** the toggle is on.
  Android's platform `Spatializer` head-tracking is *not* used: it applies to
  platform-spatialized multichannel/LE-Audio content, not to our PCM_FLOAT
  sink, and exposes no orientation callback to apps.

Mode is a single enum persisted once (§6); `enabled` is derived
(`mode != OFF`), with the legacy boolean migrated (§6.2).

---

## 6. Parameters, presets, persistence

### 6.1 Parameter model (single source of truth per parameter)

| Parameter | Range / enum | Default | Notes |
|---|---|---|---|
| `mode` | 0 off · 1 orbit · 2 static | off | replaces the boolean (derived `enabled = mode!=0`) |
| `speedHz` | 0.02–0.80 | 0.15 | orbit only |
| `azimuthDeg` | −180–180 | 0 | static only |
| `intensity` (wet) | 0–1 | 0.80 | wet/dry mix, 50 ms ramp |
| `roomMix` | 0–1 | 0.35 | embedded hall (§4.5) |
| `backend` | 0 analytical · 1 FIR (SOFA) | 0 | FIR only engaged with a valid imported file (§8) |
| `headTracking` | bool | false | M5 |
| `sourceSpatial` | bool (internal) | false | Atmos/JOC veto (§9), not a user pref |

All setters clamp finite-only (NaN ⇒ default), matching existing engine
conventions (`NativeAudioEngine.setCrossfeed` etc.).

### 6.2 DataStore keys & migration

Existing keys retained: `lw_spatial_8d_enabled/speed_hz/intensity/room_mix`.
New: `lw_spatial_8d_mode` (int), `lw_spatial_8d_azimuth_deg` (float),
`lw_spatial_8d_backend` (int), `lw_spatial_8d_head_tracking` (bool),
`lw_spatial_8d_hrtf_file` (string, internal-storage filename or "").
Migration on read: legacy `enabled=true` with no mode key ⇒ `mode=orbit`
(user's previous state preserved); `enabled=false` ⇒ off. Writes set both
`mode` and the legacy boolean (downgrade-safe). No Room change.

### 6.3 Presets & the DSP-chain node

- Orbit presets (unchanged values): Gentle 0.08 Hz/0.55/0.20 ·
  Classic 8D 0.15/0.80/0.35 · Hypnotic 0.30/0.95/0.50.
- Static presets: Front/Left/Right/Back at intensity 0.85, room 0.25.
- `DspChainPreset` gains additive fields (`spatialMode`, `spatialAzimuthDeg`,
  `spatialSpeedHz`, `spatialRoomMix`; schema stays v1 — `ignoreUnknownKeys`
  already true, `clamped()` extended). `DspChainRepository.applyToEngine` maps
  node 16 → `engine.setSpatial8d(...)` for the first time, fixing the inert
  toggle. Precedence: a loaded chain preset drives enable+wet; DataStore keys
  remain the params' home when no preset is applied. Documented in UI copy.

### 6.4 Reset

**"Reset 8D Settings to Default"** (new button, `BinauralCircleScreen` +
`AudioControlsSheet`): mode=off, speed 0.15, intensity 0.80, room 0.35,
azimuth 0, headTracking off, backend=analytical (imported file kept on disk,
selection cleared — Reset must be reversible). Also add the four legacy keys
to the existing "Reset Spatial DSP" action so one tap truly resets spatial DSP.

---

## 7. Threading, handoff, telemetry

- **Control → audio:** atomic target loads once per block (existing discipline:
  "an acquire load per frame is a barrier on ARM", `DspProcessor.cpp:1209`).
  Azimuth/delay/gain block-endpoints are computed in `process()` preamble from
  already-loaded atomics; per-frame work is arithmetic only.
- **Sensor → audio (M5):** sensor thread writes `atomic<float> headYawDeg`
  only. No allocation in the callback (preallocated `SensorEvent` reuse).
- **Telemetry:** `graph_.recordNodeMetrics(kBinauralUpmix, cpuUs, latency)`
  per block when telemetry is requested (existing `telemetryActiveCounter`
  gate; `steady_clock` read only then). Latency: analytical 0 samples; FIR 0
  samples (causal direct convolution, onset tap = delay-0 after
  onset-alignment at prepare time). A small JNI getter
  `nativeGetSpatial8dState(float[5])` returns `{azimuthDeg, backend, active,
  cpuUsLastBlock, fallbackReason}` for UI/Signal Path polling — the existing
  player ticker publishes azimuth into `Spatial8dStage.currentAzimuthDeg`
  (UI animation unchanged, no RT publish).
- **CPU guard (FIR):** if EMA block CPU exceeds 50% of the block budget for
  ~1 s, backend auto-falls back to analytical and sets `fallbackReason=1`
  (surfaced in UI + diagnostics). Analytical cannot trip this guard by design.

---

## 8. FIR/HRTF backend & `.sofa` import (M4)

Engaged only when the user imports a SOFA file **and** selects backend=FIR.
Default installations never touch this code path (§0 invariant).

- **Parser:** libmysofa v1.3.5 (BSD-3-Clause, verified), built from source via
  CMake `FetchContent` pinned by tag + SHA256 (same pattern as libsoxr,
  `CMakeLists.txt:26-31`), compiled **static into `lastwave_audio`** — no new
  `.so`, so the directory-wide 16 KB link flag covers it by construction.
  (Dependency audit at M4 start: zlib requirement, export symbols.)
- **Import pipeline (never on RT thread):** SAF picker → copy to
  `filesDir/hrtf/user.sofa` on `Dispatchers.IO` with an 8 MB size cap →
  parse + validate off-thread → build FIR tables → hand to node via atomic
  generation swap (previous generation retired after the audio thread passes
  it — same handoff discipline as convolver IR (DSP_ENGINE_RFC §A.3).
- **Validation (reject ⇒ analytical + user-visible reason):** parseable;
  conventions `SimpleFreeFieldHRIR` (accepted) / `SimpleFreeFieldSOS` /
  `MultiSpeakerBRIR` (rejected with explanation); spherical grid; ≥ 2
  receivers; file sample rate ∈ {44.1, 48, 96, 192 kHz} (others rejected);
  finite IR samples; peak |IR| ≤ 4.0 after normalization.
- **Table build:** per-ear HRIRs at azimuth grid (typically 5° steps) →
  onset-aligned, windowed to tap budget by rate (≤256 taps @≤48 k render rate,
  ≤128 @96k, ≤64 @192k, analytical-only above 192k — stated in UI), linear-
  interpolated between grid azimuths (azimuth of the *source image*, §4) per
  block. Resampling to stream rate: band-limited interpolation at prepare time
  (control thread, `configure()`), never in `process()`.
- **Render:** direct convolution, 4 paths (L→L, L→R, R→L, R→R) — stereo-preserving
  like the analytical model. Cost capped by tap budget + CPU guard (§7).
  LF behavior of measured HRIRs is naturally near-diotoc; no §4.1 split in FIR
  mode (embedded hall still applies).
- **Failure = analytical.** Corrupt file, unsupported convention, build
  exception, or CPU trip ⇒ backend falls back, pref `backend` is *not*
  rewritten (user's choice preserved), `fallbackReason` explains in UI and
  `PlaybackDiagnostics`. The file is never parsed on the audio thread.

---

## 9. Gating matrix (route × feature honesty)

| Route / condition | 8D behavior | Mechanism |
|---|---|---|
| Processed mixer path | **Active** (native) | `mediaDsp_` block node |
| USB/internal *converted* | **Active** (native) | shared converter uses `mediaDsp_`; §2.3 exemption |
| Raw bit-perfect / raw USB-exclusive / internal-direct raw | Bypassed (structural) | processor never invoked |
| Bit-perfect compat path (float conversion, DSP bypassed) | Active iff user enabled (§2.3) | PEQ-precedent exemption; verdict already non-gold |
| Atmos/JOC or any `isSpatialAudioCodec` source | **Force-bypass** | `sourceSpatial` internal flag pushed by MusicPlayer (parallel to `clarityAtmosBypass`); also >2ch never reaches processor |
| Multichannel >2ch | Bypassed | `canProcess` / downmix-fold paths unchanged |
| Mono | **Active** (new) | §4.1 mono-as-source |
| System-Effects mode ON | **Force-bypass** | setters gated by `systemFlattened` + re-push on exit (fixes §1.3) |
| Built-in speaker route | Active but warned | route fingerprint (`AudioDeviceProfileManager`): speaker = "headphones recommended" hint; no silent disable (user intent wins) |
| Cast / Android Auto | Bypassed (remote render) | unchanged |
| A/B compare bypass active | Blends dry at node exit | node wet multiplied by `(1 − abDryWet)` — implementation detail, tested |
| Test-tone mode | Bypassed | `renderTestTone` early return precedes block nodes (existing) |

Haptics tap (pre-routing `handleBuffer` analysers) is upstream of all of this
and unaffected. AutoMix taps now read post-8D signal on the mixer path (they
read post-Kotlin-8D before) — kick detection on an orbiting image is a known,
accepted change; taps are level/kick estimators, not phase-critical.

---

## 10. Crash-safe disable & failure modes

| Failure | Detection | Result |
|---|---|---|
| `lastwave_audio` fails to load | existing `libraryLoaded`/`withHandle` LinkageError catch (§NativeAudioEngine:790) | Native path already disabled process-wide; Kotlin stage (while it exists, M1–M2) covers 8D; after M2, 8D = bypass + UI badge "unavailable" |
| Native setter throws / returns false | `setSpatial8d` result checked in `NativeAudioEngine` | `spatial8dNativeFailed` volatile ⇒ Kotlin fallback re-engaged (M1–M2), diagnostics event, UI shows fallback state; never crash playback |
| Corrupt/unsupported `.sofa` | import validation (§8) | Analytical backend, file rejected with reason, pref untouched |
| FIR CPU overrun | telemetry guard (§7) | Auto-fallback to analytical, `fallbackReason` surfaced |
| NaN/premature params | finite-clamps in setters + per-block sanitize | Node outputs bounded ±0.999; poisoned state settled per block |
| Sample-rate jump mid-stream | `configure()` rebuild + state clear | Wet ramp re-armed (50 ms) so reconfig never clicks |
| Head-tracking sensor absent | `getDefaultSensor` null at enable | Toggle refuses with message; nothing registered |

Escape hatch: mode=off is one DataStore write; the collectors react within a
block. "Reset 8D Settings to Default" (§6.4) is the documented panic button.

---

## 11. Testing & verification

Existing coverage: `Spatial8dProcessorTest` (bypass bit-exact, orbit bounded,
reset clears tail), `BinauralMathTest`, native `app/src/test/cpp/DspGraphTest.cpp`
+ Milestone tests (host-compiled; no CI wiring found in audit — M1 adds the
run to CI or documents the host command).

New tests per milestone:

1. **Bypass identity:** node disabled ⇒ `process()` output bit-identical to
   no-node (memcmp) at 44.1/48/96/192/384 kHz, mono + stereo.
2. **Analytical correctness:** ITD sign/magnitude vs Woodworth table;
   far-ear delay > 0 only; LF band untouched (LP-only signal ⇒ output==input
   at wet=1 for a 100 Hz sine); equal-power: RMS( θ=90° ) ≈ RMS( θ=0° ) ±0.5 dB;
   no NaN/denormal blowup on silence→impulse; azimuth ramp click-free
   (max sample-to-sample delta bounded).
3. **Native host test** (`Spatial8DNodeTest.cpp`, same pattern as
   `DspGraphTest.cpp`): deterministic impulse at θ=±90°,0°,180° asserting
   ear delays/gains within tolerance; static-mode jump ramps.
4. **Kotlin:** DataStore migration (legacy enabled ⇒ orbit), reset defaults,
   chain-preset mapping, `systemFlattened` gating (collectors drop pushes).
5. **FIR (M4):** synthetic SOFA fixture (generated tiny HRIR set) ⇒ import
   accepts, renders bounded, latency 0; corrupt fixture ⇒ analytical fallback.
6. **On-device (manual, documented in PR):** headphones wired/BT/USB-DAC
   converted/raw routes; speaker warning; Atmos track force-bypass; system
   effects mode silence-of-8D; Signal Path row truth on each route.
   This phone cannot build native/Robolectric (project memory) — native
   verification is GitHub CI + host C++ test; state plainly in each milestone PR.

---

## 12. UI plan (per DESIGN.md — reuse, one focal point)

- `BinauralCircleScreen`: gains Mode segmented control (Off/Orbit/Static),
  static azimuth presets, backend selector (Analytical / My HRTF… with import
  button + fallback reason text), head-tracking toggle (M5), and
  **Reset 8D Settings to Default**. Existing sliders/presets stay.
- `AudioControlsSheet`: 8D section mirrors mode+reset; "Reset Spatial DSP"
  widened per §6.4. Icon-only buttons get content descriptions.
- `SignalPathDialog` + `SignalPath.kt`: new check row "8D Spatial" —
  Off / Orbit·Classic / Static·Right / HRTF FIR / Bypassed (route) /
  Fallback (analytical), from the §7 state getter; node-16 graph telemetry now
  reports real CPU/latency.
- Copy honesty: "Bypassed in Bit-Perfect raw / USB-exclusive raw" where the
  toggle would otherwise lie; speaker-route hint per §9.
- No new screens, routes, themes, or hex literals. Strings via existing
  resource pattern.

---

## 13. Milestones (atomic, revertible commits on `feat/refined-binaural-8d`)

| # | Commit | Contents | Exit criteria |
|---|---|---|---|
| M0 | `docs: binaural 8D engine RFC` | This document | Approved decisions recorded |
| M1 | `feat(spatial): native analytical Spatial8DNode in DspProcessor` | Node + analytical backend, JNI setters/broadcast, `process()` integration incl. §2.3 predicates, graph telemetry, engine collectors (orbit params only), host test | CI green; bypass-identity test; node inert by default; Kotlin stage still primary when native unavailable |
| M2 | `refactor(spatial): retire Kotlin 8D processing, native is authoritative` | Sink no longer calls Kotlin processor; azimuth from native getter; `systemFlattened` fix + re-push; Signal Path row; chain node 16 mapping | Kotlin DSP deleted (config holder remains); routes table §9 verified |
| M3 | `feat(spatial): static azimuths, presets, reset` | Mode enum + keys/migration, static presets, reset buttons, UI copy | Migration tests; reset restores defaults incl. legacy keys |
| M4 | `feat(spatial): SOFA import + FIR HRTF backend (libmysofa)` | FetchContent static lib, import pipeline + validation, FIR backend, CPU guard | Synthetic-SOFA tests; corrupt-file fallback; no new `.so` |
| M5 | `feat(spatial): opt-in head tracking` | Sensor yaw → atomic → azimuth composition; UI toggle + limits copy | Sensor-absent refusal; 50 ms ramp still click-free |

Each milestone: `git diff --stat` reviewed (line-ending preservation per
AGENTS.md §4), changed-region re-read, callers grepped. `SettingsPreferences.kt`
and `AndroidManifest.xml` carry pre-existing dirty streaming work — stage only
8D hunks (`git add -p`) in every milestone commit.

---

## 14. Open questions & explicitly deferred

1. **Azimuth sign convention** must be locked against `BinauralMathTest`
   expectations at M1 (orbit direction is user-visible; no silent flip).
2. **`roomMix` double-reverb** with user-enabled native `RoomReverbNode`:
   accepted (§4.5); revisit copy if listening tests object.
3. **Deferred:** per-channel (split L/R) parametric spatial EQ, Ambisonics,
   elevation/pinna synthesis in analytical mode, Steam Audio evaluation
   (revisit only if a future APK-size budget allows per-ABI splits),
   explicit NEON intrinsics (data-driven, §4.6).
4. **Head-tracking precision** (M5): game-rotation-vector yaw only; full
   6-DoF pose is out of scope.

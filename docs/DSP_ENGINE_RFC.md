# LastWave-Native DSP Engine RFC (`DspGraph` Architecture)

**Status:** Phase 1 Design RFC (pre-implementation)  
**Target Repo:** `Clash-Projects/LastWave-Native` (GPL-3.0-only)  
**Native Module:** `app/src/main/cpp/` (`lastwave_audio`, C++20, 16 KB ELF page-aligned)  
**UI & Storage:** Stock Material 3 Compose, Hilt, Room (`AppDatabase` v18 → v19+), DataStore, Kotlinx Serialization  

---

## A. Real-Time Signal Graph Architecture

### 1. Signal Flow & Bit-Perfect Isolation Invariant
`LastWave-Native` currently separates audio into two mutually exclusive paths in `NativeProcessingAudioSink.kt`:
1. **Bit-Perfect / Direct Path** (`bitPerfectRequested == true`, `ExclusiveUsbOutput` via `com.decent.usbaudio.UsbAudioDevice`, `InternalDirectOutput`, or DSD/DoP): decoded PCM is written directly to the hardware sink without Float32 conversion, `libsoxr` resampling, or `DspProcessor`.
2. **Processed Path** (`processingActive == true`): `NativePcmAudioProcessor` → `DspProcessor::process(float* interleaved, int32_t frameCount, int32_t channelCount)` → `LoudnessStage` → `Spatial8dProcessor` → `DefaultAudioSink` / Oboe `AudioEngine`.

**Invariant:** `DspGraph` lives inside `DspProcessor` on the processed path. When `bitPerfectRequested` is true (or `isBypassed()` is set), `DspProcessor::process()` returns immediately with zero buffer mutation and reports `bitPerfectActuallyActive = true` to `SignalPathDialog.kt`.

### 2. Precision, Denormal Protection & Output Safety
- **I/O Format:** Interleaved 32-bit `float` (`PCM_FLOAT`) for SIMD/NEON throughput.
- **Internal Accumulation:** All recursive IIR topologies (biquads, Linkwitz-Riley crossovers, envelope detectors, DC blockers, FDN reverb feedback) accumulate in 64-bit `double` to prevent limit-cycle oscillation and coefficient quantization noise at 24-bit/192–384 kHz.
- **Hardware FTZ/DAZ:** At the entry of `DspProcessor::process()`, enable Flush-to-Zero / Denormals-Are-Zero via RAII scope guard (restoring previous FP state on exit):
  - `aarch64`: set `FPCR` bit 24 (`FZ`).
  - `x86_64` / SSE: `_MM_SET_FLUSH_ZERO_MODE(_MM_FLUSH_ZERO_ON)` and `_MM_SET_DENORMALS_ZERO_MODE(_MM_DENORMALS_ZERO_ON)`.
- **NaN / Inf Guard:** Before writing back to the output buffer (and inside feedback nodes), run a branch-cheap check: `std::isfinite(x) ? x : 0.0f` with a saturation counter incremented atomically for diagnostics.

### 3. Wait-Free / Lock-Free Concurrency
- **Zero-Lock Audio Thread:** `process()` must **never** acquire `std::mutex`, allocate heap memory (`new`/`malloc`/`std::vector::push_back`), call JNI, touch files, or log.
- **Double-Buffered `DspGraphSnapshot`:**
  - Control thread builds an immutable `DspGraphSnapshot` (fixed-size `std::array<NodeSlot, kMaxNodes>` containing node type, bypass flag, parameter block, and order index) into an inactive staging slot, then publishes via `std::atomic<uint32_t> activeSnapshotIndex_` (with `std::memory_order_release`).
  - Audio thread reads `activeSnapshotIndex_.load(std::memory_order_acquire)` once per block.
  - Heavy assets (Convolver IR partitions, `.vdc` filter banks, Match EQ curves, compiled EEL2 bytecode) are prepared off-thread (`Dispatchers.IO` / `Dispatchers.Default`) and handed to nodes via pre-allocated swap pointers / atomic generation counters, retired safely after the audio thread advances past the previous generation.
- **Sample-Accurate Parameter Smoothing:** Every continuous parameter (gain, cutoff, Q, mix, pan, volume) uses a one-pole or linear ramp (`tau = 15–30 ms`) inside `process()` to eliminate zipper noise and clicks.

### 4. Safe Node Reordering (Click-Free Graph Swap)
When the user drags a node to a new position in the chain:
- If the topology order changes while audio is playing, `DspGraph` executes a **20 ms equal-power crossfade** between the previous node-order execution and the new node-order execution on a pre-allocated scratch buffer (`scratchBuffer_`, sized at `configure()` for max block frames).
- Once the crossfade counter reaches `1.0f`, the previous snapshot is retired and normal single-pass execution resumes.

### 5. Latency & Telemetry Reporting
Each `DspNode` reports:
- `latencySamples()` (e.g., `0` for IIR PEQ, `N_lookahead` for True-Peak Limiter, `N_fft/2` for Linear-Phase GEQ, `blockSize` for Partitioned Convolver if non-zero-latency mode).
- `cpuTimeNs` (measured with `CLOCK_MONOTONIC` / `steady_clock` only when diagnostics UI is open or sampled 1-in-16 blocks, smoothed via EMA).
- `DspTelemetrySnapshot` (lock-free atomic struct): total graph latency (samples + ms), per-node CPU %, input/output peak dBFS, limiter GR dB, and NaN/clipping counters — wired into `SignalPathDialog.kt`.

---

## B. Complete Specifications (All 18 Features)

| # | Feature | DSP Algorithm & Math | Parameters & Clamped Ranges | Latency & Budget | Failure Modes & UI Controls |
|---|---|---|---|---|---|
| 1 | **Convolver (FIR / `.irs`, `.wav`, `.flac`)** | Off-thread decode + resample (via `libsoxr`) to stream rate. Uniform/two-stage partitioned FFT convolution (`HiFi-LoFi/FFTConvolver`, MIT). True-stereo (4-channel) or dual-mono (1/2-channel). | `wet` `[0..1]`, `preGainDb` `[-24..+12]`, `autoGain` `bool`, max IR length `<= 10 s` (capped to prevent OOM). | `0` samples (uniform partitioned with zero-delay head) or `blockSize`; `< 4%` CPU @ 48 kHz. | OOM on huge WAV → cap duration & validate header off-thread. UI: file picker, IR length/rate badge, auto-gain, dry/wet. |
| 2 | **Headphone Crossfeed (BS2B & Anti-Fatigue)** | Complementary 1-pole LP + high-shelf cross-feed with optional 300 µs ITD delay (`BS2B Chu Moy`, `Jan Meier`, `Speaker ITD`, `Anti-Fatigue`). | `cutoffHz` `[400..1200]`, `feedDb` `[1.0..15.0]`, `preset` `[0..3]`. | `0` samples (or `~0.3 ms` ITD); `< 0.3%` CPU. | Phasey on speakers → auto-bypass on speaker output. UI: preset chips, cutoff & feed sliders. |
| 3 | **Per-Channel (L/R) Parametric EQ** | Extends existing 15-band + 20-filter `ParametricEq` (`double` biquad DF-II transposed). Separate `L` and `R` coefficient banks when `linkLR == false`. | `linkLR` `bool`, up to 20 bands/ch: `freq` `[10..24000 Hz]`, `gain` `[-24..+24 dB]`, `Q` `[0.1..20.0]`, types: Peaking, Low/High Shelf, LP/HP, Notch. | `0` samples; `< 1%` CPU. | High-Q instability → clamp `Q <= 20` and `freq < 0.48 * fs`. UI: `Link L/R` toggle, L/R channel selector, AutoEQ import preserved. |
| 4 | **Dynamic EQ, Match EQ & Linear-Phase GEQ** | **DynEQ:** per-band sidechain RMS/peak envelope modulating biquad gain above threshold. **MatchEQ:** off-thread 1/3-octave Welch PSD ratio (reference vs track), clamped `±12 dB`, smoothed to PEQ/FIR. **LinPhase GEQ:** overlap-add FFT FIR (`N=4096` Hann-windowed). | **DynEQ:** `thresh` `[-60..0 dB]`, `ratio` `[1..10]`, `atk` `[1..200 ms]`, `rel` `[10..1000 ms]`, `deltaListen` `bool`. **LinPhase:** `enabled` `bool` (off by default for video). | DynEQ: `0` samples. LinPhase: `N/2` (`~42.6 ms` @ 48 kHz, reported to Media3 A/V sync). | Pre-ringing on transients in LinPhase → explicit latency badge & default off. UI: DynEQ threshold/ratio/delta, Match reference picker, LinPhase toggle. |
| 5 | **ViPER-DDC (`.vdc` Support)** | Strict text parser for `.vdc` `SR_XX:` biquad `b0,b1,b2,a0,a1,a2` sections; selects matching sample rate or interpolates/resamples pole-zeroes off-thread; cascades `double` SOS biquads. | `vdcFileUri`, `wet` `[0..1]`, max `64` SOS sections. | `0` samples; `< 0.8%` CPU. | Malformed `.vdc` or unstable poles → validate `|pole| < 0.9999` off-thread before swap. UI: `.vdc` file importer + searchable user library index. |
| 6 | **Equal-Loudness (ISO 226:2023)** | Exact ISO 226:2023 `α_f`, `L_U`, `T_f` table interpolation across 29 1/3-octave bands, anchored to `0 dB` at `1 kHz`, mapped to 8-band shelf/peaking approximation scaled by `(refSplPhon - currentSplPhon)`. | `refPhon` `[60..90]`, `amount` `[0..1]`, max boost clamped to `+12 dB`. | `0` samples; `< 0.5%` CPU. | Excessive bass boost at near-zero volume → clamp max boost & smooth over 100 ms. UI: Reference SPL slider, amount slider. |
| 7 | **5-Band LR4 Multiband, FET & Compander / Transient Shaper** | **MB:** 4× LR4 crossovers (cascaded 2nd-order Butterworth LP+HP in `double` for flat magnitude sum), per-band RMS/peak compressor. **FET:** fast peak detector with soft-knee `1176`-style ratio curve. **Transient:** dual-envelope (fast vs slow) Attack/Sustain shaper. | **MB:** 4 splits, per-band `thresh`, `ratio`, `knee`, `atk`, `rel`, `makeup`, `solo`, `mute`, `bypass`. **FET:** `drive`, `ratio`, `atk`, `rel`, `mix`. **Transient:** `attack` `[-1..+1]`, `sustain` `[-1..+1]`. | `0` samples; `< 3.5%` CPU (MB). | Crossover phase/sum ripple → verify flat sum `±0.05 dB` in unit test. UI: 5-band tabs + GR meters, FET/Transient toggles. |
| 8 | **True-Peak Lookahead Limiter & Dynamic AGC** | **Limiter:** 4× oversampled (polyphase FIR) inter-sample peak detector with `5 ms` lookahead ring buffer + smooth release. **AGC:** slow `2–5 s` LUFS/RMS rider with noise-gate floor (`-55 dBFS`) so silence never pumps hiss. | **Limiter:** `ceiling` `[-6.0..-0.1 dBFS]`, `releaseMs` `[10..500]`, `softClip` `bool`. **AGC:** `targetLufs` `[-24..-9]`, `maxGainDb` `[0..15]`, `gateDb` `[-70..-35]`. | Limiter: `5 ms` (`240` samples @ 48 kHz). AGC: `0` samples. | Inter-sample overs → 4× oversampling catches ISP. UI: Ceiling/release controls + live GR bar; AGC toggle + target. |
| 9 | **Smooth Volume Transitions** | Sample-accurate raised-cosine gain ramp (`0.5 * (1 - cos(π * t))`) on play/pause, seek, mute, volume changes, preset swaps, and device changes. | `rampMs` `[15..250 ms]` (default `30 ms`). | `0` samples; negligible CPU. | Clicks on rapid seek/pause → always ramp from `currentGain` to `targetGain`. UI: transition duration slider. |
| 10 | **Tube Simulator (6N1J) & Tape Saturation** | **6N1J:** asymmetric waveshaper (`x + k*x^2` + `tanh` saturation) modeling even+odd harmonics. **Tape:** soft hysteresis + high-frequency self-erasure shelf. Wrapped in 2×/4× halfband oversampling + `10 Hz` DC-blocking HPF + auto-gain. | `mode` (`6N1J` / `Tape`), `driveDb` `[0..24 dB]`, `warmth` `[0..1]`, `wet` `[0..1]`, `oversample` (`2x`/`4x`). | `~4–8` samples (halfband); `< 1.8%` CPU. | Aliasing at high drive → 2×/4× oversampling; DC offset from asymmetry → DC blocker. UI: Mode chips, Drive/Warmth/Mix knobs. |
| 11 | **Spectrum Extension & Harmonic Exciter** | `8 kHz` Linkwitz-Riley HPF → odd/even nonlinear harmonic generator (`|x|` + `tanh`) → `12 kHz` band-shaping shelf, blended subtly. `lossyOnlyAutoEngage` inspects stream codec/bitrate (`AAC`/`Opus` `< 256 kbps`). | `intensity` `[0..1]`, `cutoffHz` `[6000..14000]`, `lossyOnlyAutoEngage` `bool`. | `0` samples; `< 0.7%` CPU. | Sibilance on bright lossless FLAC → `lossyOnlyAutoEngage` bypasses on lossless. UI: Intensity, Cutoff, Auto-Engage switch. |
| 12 | **Sub-Harmonic Bass Expander & Dynamic Bass** | `20–120 Hz` BPF → octave-down flip-flop/phase-locked sub-harmonic synthesizer (`f/2`) + level-dependent dynamic bass boost that tapers down above `-12 dBFS` to protect speakers. | `subAmount` `[0..1]`, `dynBassDb` `[0..+12 dB]`, `crossoverHz` `[50..140 Hz]`. | `0` samples; `< 0.8%` CPU. | Muddy low-end / transducer clipping → dynamic taper + subsonic `24 Hz` HPF. UI: Sub-Harmonic & Dynamic Bass sliders. |
| 13 | **Room Reverb, Stereo Echo & Binaural Upmix** | **Reverb:** 8-line Hadamard FDN with damping LPFs + pre-delay. **Echo:** stereo delay line with tone-damped feedback strictly clamped `<= 0.92`. **Binaural Upmix / 8D:** ITD+ILD+head-shadow (integrating `Spatial8dProcessor` / speaker-in-room). | **Reverb:** `size`, `damp`, `width`, `preDelayMs`, `wet`. **Echo:** `delayMs` `[10..1000]`, `feedback` `[0..0.92]`, `damp`, `wet`. **Binaural:** `mode`, `speed`, `depth`. | `0` samples; `< 2.5%` CPU. | Runaway feedback → hard-clamp `feedback <= 0.92f` + NaN guard. UI: Reverb/Echo/Binaural cards. |
| 14 | **Reorderable DSP Chain & Presets** | Visual node list in Compose with drag-and-drop reordering, quick bypass, per-node CPU/latency badges, undo/redo stack (depth 20), and versioned JSON (`schemaVersion = 1`) import/export via Kotlinx Serialization. | Ordered `List<DspNodeConfig>`, `schemaVersion`. | `20 ms` crossfade on reorder. | Invalid JSON import → strict schema validation + fallback defaults. UI: Stock Material 3 drag-and-drop chain editor. |
| 15 | **Liveprog (Custom EEL2 Scripting)** | Sandboxed EEL2 VM (GPL-3.0 / Cockos WDL zlib-compatible) compiled on `Dispatchers.Default`, declaring `@slider` UI bindings, with per-block instruction watchdog (`maxStepsPerBlock`) to prevent infinite loops. | `scriptText`, dynamic `Map<String, Float>` slider values. | `0` samples; watchdog-capped CPU. | Infinite loop / syntax error → compile off-thread, surface line/error in UI, trip watchdog to bypass if budget exceeded. UI: code editor + auto-sliders. |
| 16 | **Per-Output Auto-Bypass & Speaker Opt** | Fingerprint `AudioDeviceInfo` (`type`, `productName`, USB `vendorId:productId`, BT MAC/codec). Maps route → saved chain profile, **Speaker Optimization** (protective `110 Hz` HPF + gentle limiter), or **Hard Bypass**. | `Map<RouteFingerprint, ProfileId>`, `autoSwitch` `bool`. | `0` samples. | Rapid BT/wired switch → debounce `250 ms` + smooth ramp. UI: Per-device profile manager. |
| 17 | **Voice Isolation & Stereo Pan/Balance** | **Pan/Balance:** constant-power `cos`/`sin` law. **Voice Isolation:** Mid/Side decomposition + `300 Hz–3.4 kHz` formant bandpass boost / side attenuation behind `VocalIsolator` interface (ready for future off-thread ONNX stem separator). | `pan` `[-1..+1]`, `voiceIsolation` `[0..1]`, `mode` (`Enhance`/`Isolate`). | `0` samples; `< 0.5%` CPU. | Hard-pan clipping → constant-power law keeps energy bounded. UI: Pan slider + Voice Isolation toggle/amount. |
| 18 | **Tag-Based Auto-DSP Layering** | Deterministic Kotlin rule engine matching track metadata (ID3/Vorbis/user tags: `live`, `1960s`, `mono`, `podcast`, codec, bitrate, sample rate). Non-destructively stacks layer overrides on top of active profile with explicit precedence. | `List<AutoDspRule>` (predicate + node overrides + priority). | `0` samples. | Conflicting rules → deterministic priority sort + UI "Active Layers & Why" inspector. |

---

## C. Adversarial Failure-Mode & Trade-Off Analysis

| Failure Mode | Impact | Mitigation in Design |
|---|---|---|
| **Audio underruns / XRuns on mid-range ARM64** | Crackles/dropouts when heavy nodes (Convolver + 5-band MB + Reverb) stack. | Track per-node CPU EMA vs buffer period (`~21 ms` @ 1024 frames/48 kHz). Surface CPU budget warning at `> 65%` and offer auto-degrade (disable non-essential coloration nodes first). |
| **Denormals / `NaN` / Runaway Feedback** | Silence, loud pop, or 100% CPU spike on silence decay. | Hardware FTZ/DAZ on audio thread; `double` biquad states; echo feedback clamped `<= 0.92`; EEL2 instruction watchdog; final `std::isfinite` clamp + NaN counter. |
| **Mid-song sample-rate transitions (`44.1 → 48 → 96 → 192 → 384 kHz`) & mono/multichannel** | Wrong filter cutoffs, pitch shift, or out-of-bounds buffer access. | `DspProcessor::configure(sampleRate)` recomputes all coefficients, resamples/selects IR & `.vdc` rate, scales delay lines, and clamps `channelCount` (duplicating mono to stereo, bypassing >2ch if unsupported). |
| **Android 15+ 16 KB ELF page alignment & ABIs** | Crash on Android 15+ `dlopen` if any `.so` is 4 KB aligned. | Keep `-Wl,-z,max-page-size=16384` directory-wide in `app/src/main/cpp/CMakeLists.txt` (verified for `lastwave_audio`, `soxr`, and any new static/shared libs) across `arm64-v8a` & `armeabi-v7a`. |
| **Conflict with system Dolby Atmos / `AudioEffect`** | Double-processing / muddy phase. | Reuse existing `SystemEffectsBridge` / `clarityAtmosBypass` awareness; expose system-effect status in `SignalPathDialog.kt` and allow one-tap DSP bypass when external Spatial/Atmos is active. |
| **Room DB & JSON Preset Schema Versioning** | Crash on app upgrade or corrupt preset import. | Explicit Room `Migration(18, 19)` (following `DOWNLOADED_TRACKS_V18_MIGRATION` pattern) + `AppDatabase` migration test; versioned JSON (`schemaVersion`) with `ignoreUnknownKeys = true` and safe bounds clamping. |

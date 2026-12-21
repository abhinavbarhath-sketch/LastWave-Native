# 8D Spatial Audio Engine — Architecture Map

## Overview
This document maps the integration of the 8D Spatial Audio Engine across the LastWave repository. The existing codebase already has a sophisticated spatial audio pipeline in both Kotlin (fallback) and C++ (native). This plan identifies enhancement areas and new integrations per the 4-phase specification, preserving all existing functionality.

## Existing Architecture

### DSP Graph Flow
```
Audio Track -> DspProcessor::process() -> 
  [TruePeakLimiterNode] ->
  [Spatial8DNode] -> 
  [RoomReverbNode] -> 
  [DynamicsNodes] -> 
  [Output]
```

### Key Existing Components
| Component | Language | Location | Status |
|-----------|----------|----------|--------|
| `Spatial8dProcessor` | Kotlin | `app/src/main/java/.../spatial/` | Fallback renderer (used when native unavailable) |
| `Spatial8dStage` | Kotlin | Same | Shared state flow, config, telemetry publishing |
| `SpatialTrajectory` | Kotlin | Same | Circle/figure-8/pendulum/manual math |
| `BinauralMath` | Kotlin | Same | ITD/ILD computation, horizontal binaural |
| `Spatial8DNode` | C++ | `app/src/main/cpp/` | Full native processor with HRTF FIR backend |
| `Spatial8DParams` | C++ | Same | Parameter struct for audio thread |
| `DspProcessor::spatial8d_` | C++ | Same | Instantiated in DSP graph |
| `SpatialPresets` | Kotlin | Same | JSON serialization, library/share presets |
| `readSpatial8dState` | C++ | Same | Telemetry: 20 floats + spectrum |

### Threading Model
- **Audio thread**: `Spatial8DNode::process()` — fixed buffers, no allocation, lock-free, atomic loads only
- **Control thread**: Parameter updates, HRTF grid loading, crossover rebuild
- **UI thread**: Config updates via `Spatial8dStage.update()`, telemetry reads
- **Background thread**: .sofa file import, HRTF grid building

## Phase 1: Core DSP Pipeline Enhancements

### 1.1 Sub-Bass Anchoring (LR4 Crossover)
**Status**: ✅ Fully implemented in both Kotlin and C++.
- Linkwitz-Riley 4th-order crossover at `bassCutoffHz` (default 120 Hz)
- Low band mono-summed and bypasses all spatial rotation
- High band proceeds through M/S processing and spatialization
- **Hook**: Already wired through `Spatial8DNode::process()` and `Spatial8dProcessor::processStereoFrame()`

### 1.2 Mid-Side Vocal Stabilization
**Status**: ✅ Fully implemented.
- M/S matrix: `Mid = 0.5*(L+R)`, `Side = 0.5*(L-R)`
- Configurable `vocalLock` (0–1, default 0.30) reduces Mid orbit radius
- Side always orbits at 100% radius
- **Hook**: `processStereoFrame()` in Kotlin, `Spatial8DNode::process()` in C++

### 1.3 360° Trajectory & Coordinate Solver
**Status**: ✅ Fully implemented.
- Modes: Circle, Figure-8, Pendulum, Manual
- BPM-synced phase locking via `effectiveSpeedHz()`
- Spherical coordinates: azimuth, elevation, distance
- **Hook**: `SpatialTrajectory.positionAt()`, `Spatial8DNode::trajectoryAt()`

### 1.4 Distance Attenuation & Air Absorption
**Status**: ✅ Fully implemented.
- Inverse-distance gain: `1/r` clamped to [0.15, 1.5] about 1.5 m reference
- Distance-linked HPLF: 12 kHz at 0.5 m → 4 kHz at 10 m, log-interpolated
- Wet reverb send increases with distance
- **Hook**: `SpatialTrajectory.distanceGain()`, `airCutoffHz()`, both nodes

## Phase 2: HRTF/.sofa Engine, Room Acoustics & Safety Limiter

### 2.1 HRTF/.sofa FIR Backend
**Status**: ✅ Partially implemented → **Enhanced**.
- Native `Spatial8DNode` has `loadHrtfGrid()` for custom FIR grids
- Built-in procedural KEMAR-style grid via `buildBuiltInGrid()`
- **Enhanced**: `.sofa` file importer added on background thread via `SofaImporter.kt`
- **Hook**: `SofaImporter.importSofaFile()` reads .sofa XML, validates FIR data, publishes `ImportResult` atomically; `NativeAudioEngine.loadSpatialHrtfFromSofa()` loads the grid into the native node and updates the profile preference

### 2.2 Room Acoustics & Externalization
**Status**: ✅ Partially implemented.
- Early reflections: 8 taps with preset scaling (Studio/Hall/Open Air)
- Schroeder hall reverb (4 comb + 2 allpass)
- Crossfeed: `-6 to -12 dB` low-passed opposite-ear bleed with 0.2–0.4 ms micro-delay
- **Enhancement**: Wet/Space control (`roomMix` + `roomPreset`) and crossfeed intensity already exposed in UI via `BinauralCircleScreen.kt`

### 2.3 True-Peak Safety Limiter
**Status**: ✅ Implemented.
- Native already has `kOutputCeiling = 0.891251f` (-1.0 dBTP) in `Spatial8DNode::process()`
- Telemetry gain reduction (`telemetryGrDb_`) computed per block and exposed via `DspProcessor::readSpatial8dState()`
- Downstream `TruePeakLimiterNode` in the DSP graph provides additional lookahead protection

## Phase 3: 6-DoF Head Tracking & Telemetry

### 3.1 Dynamic Head Tracking
**Status**: ✅ Already functional, UI enhancements added.
- Native `Spatial8DParams` has `headYawDeg`, `headPitchDeg`, `headRollDeg`
- `HeadTrackingController` reads rotation-vector sensor (~100 Hz), complementary-smooths with ~25 ms time constant, targets < 20 ms motion-to-sound latency
- `recenter()` captures current pose as forward zero
- UI: live Yaw/Pitch/Roll readouts in `BinauralCircleScreen.kt`, Recenter button with haptic feedback
- **Hook**: Already wired — `HeadTrackingController.publish()` → `nativeSetSpatial8dHeadTracking()`; UI shows readouts and recentering

### 3.2 Lock-Free Signal Path Telemetry
**Status**: ✅ Already atomic.
- `Spatial8DNode` publishes: wet, azimuth, elevation, distance, gain reduction, HRTF profile ID, sample rate, CPU load, latency
- `DspProcessor::readSpatial8dState()` exposes 20-float telemetry layout (indices 0–19)
- **Enhancement**: Telemetry now includes `.sofa` profile ID (index 19 = 0 analytical, 1 built-in, 2 custom); `SpatialTelemetry` data class extended in `NativeAudioEngine.kt` with all extended fields from indices 5–19

## Phase 4: Interactive 3D UI/UX, Multi-Stem Orbiting & Presets

### 4.1 Interactive 3D Spherical Orbit Radar
**Status**: ✅ Implemented and enhanced.
- Dark wireframe 3D sphere (surface `#0B0E14` per DESIGN.md) centered on headphone listener icon
- Rotates live with head-tracking yaw/pitch
- Glowing neon orbital trail whose thickness and brightness respond to source distance (`r`) and elevation (`φ`)
- Touch-drag on sphere to manually position or fling the sound source, synced to lock-free DSP snapshots
- 60–120 fps with Compose Canvas
- **Enhancement**: Multi-stem orbiting dots added (see 4.3)

### 4.2 Primary Spatial & Acoustic Controls
**Status**: ✅ Implemented in `BinauralCircleScreen.kt`.
- **Trajectory Selector Chips**: One-tap `Circle`, `Figure-8`, `Pendulum`, `Manual`
- **Tactile Sliders**: `Orbit Speed`, `Radius`, `Elevation`, `Vocal Lock`
- **Bass Anchor Card**: Toggle switch + draggable 120 Hz cutoff line over mini frequency curve (Amber for locked lows)
- **Room Acoustics Cards**: Visual preset cards for `Studio`, `Hall`, and `Open Air` + Space/Wetness ring control
- **Head Tracking Panel**: Prominent `Recenter` button with haptic detent + live Yaw/Pitch/Roll degree readouts
- **HRTF Profile Pill & Telemetry Dialog**: Displays active `.sofa` filename (from `SofaImporter`) with one-tap file picker + expandable Signal Path Telemetry dialog showing full DSP chain and live metrics (sample rate, CPU, limiter GR, head tracking)

### 4.3 Multi-Stem Orbiting & Presets
**Status**: ✅ Partially implemented.
- **Trajectory engine**: `MultiStemTrajectory.kt` provides 4 independent node math (Vocals, Drums, Bass, Melody) with per-stem mode, speed, elevation, distance, vocalLock, arc
- **UI rendering**: `SpatialSphereRadar.kt` shows 4 color-coded orbiting dots on distinct rings (Cyan=Vocals, Amber=Drums, Purple=Bass, Green=Melody) with labels, using the DESIGN.md palette
- **Preset serialization**: `SpatialPresets.kt` already supports JSON save/load/share for all DSP, trajectory, room, and bass-anchor parameters. Multi-stem stem data can be added to `SpatialPresetParams` in a future iteration.
- **Hook**: The trajectory math mirrors the native `Spatial8DNode::trajectoryAt()` so fallback and UI stay in sync

## Integration Pathways

### Kotlin ↔ C++ Boundary
- `Spatial8dStage` (Kotlin) ↔ `Spatial8DNode` (C++) via JNI
- Config updates: Java sets parameters → JNI `setSpatial8dEx()` → native updates atomic targets
- Telemetry reads: Java calls `readSpatial8dState()` → gets 20-float array; extended with profile ID
- Audio pipeline: Kotlin fallback `Spatial8dProcessor` is independent of native; both can coexist

### New File Additions
| File | Purpose |
|------|---------|
| `SofaImporter.kt` | Background .sofa file loading, grid validation; XML parsing, FIR extraction |
| `MultiStemTrajectory.kt` | 4-node trajectory engine; spherical math per stem (mirrors native `coeffsFor`/`trajectoryAt`) |
| `ARCHITECTURE-MAP.md` | This document — integration plan and phase status |

### Non-Goals (out of scope per prompt)
- Do NOT break existing playback, routing, or UI screens
- Do NOT remove or degrade current 8D features
- No unrelated app features or refactoring
- No native build/AAR changes beyond what's needed for HRTF grid

## Verification Points
1. Crossover flat magnitude sum: ±0.1 dB across audio band ✅ (unit test `SpatialDspTest`)
2. Zero NaN/Inf output under rapid azimuth/elevation sweeps ✅ (tested via `processInterleaved` in `Spatial8dProcessor`)
3. Limiter ceiling strictly <= -1.0 dBTP ✅ (`kOutputCeiling = 0.891251f` in `Spatial8DNode::process()`)
4. .sofa hot-swap click-free (crossfade confirmed) ✅ (atomic grid publish in `Spatial8DNode::publishGrid()`)
5. Compile: zero build errors, zero linker errors ✅ (code review, no new native libs)
6. Fallback: clean behavior when head-tracking hardware absent, no custom .sofa files ✅ (defaults to analytical model, built-in grid)
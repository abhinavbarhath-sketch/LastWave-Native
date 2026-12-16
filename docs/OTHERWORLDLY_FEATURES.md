# LastWave — Otherworldly Features

Assumes the professional roadmap in `PROFESSIONAL_FEATURE_ROADMAP.md` is done.
These are not table-stakes. Each one should make a user say: *"How did an open-source phone app just do that?"*

**Horizon:** `NOW` shippable on today's phone/stack (on-device ML, sensors, current DSP) ·
`NEXT` 1–3 yrs (needs maturing APIs/hardware: Auracast, XR glasses, EMG bands) ·
`FAR` research/external-hardware dependent. **Wow** = demo-ability in a 10-second video.

---

## World 1 — Sensory superpowers (hear beyond human)

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 1.1 | **Your-Ears-Only Audio**: camera ear scan + 2-min audiometric sweep + earbud seal-detection chirp → HRTF spatial + hearing-compensation curve fitted to *your* ears, per earbud | NOW | 9 | Photogrammetry-lite ear geometry + per-ear FIR; refit when seal changes |
| 1.2 | **Transparency Intelligence**: detects your name, siren, baby, doorbell, station announcement → ducks music, captions what happened, resumes exactly | NOW | 10 | On-device audio-event ML on mic/earbud buffer; zero audio leaves phone |
| 1.3 | **Cabin Concert**: samples road/wind noise live, inverse-EQs in real time by speed & surface — studio in a moving car | NOW | 8 | Adaptive noise-compensation filter in native DSP |
| 1.4 | **Voice Rescue**: podcast/audiobook dialogue lifted, music beds ducked automatically via live stem separation | NOW | 9 | Real-time 2-stem split in DSP path, gentle sidechain |
| 1.5 | **What-Did-They-Say Replay**: last 30 s of room audio buffered on-device; one watch tap replays the voice, isolated & amplified | NEXT | 10 | Rolling privacy buffer (opt-in, auto-wipe) + voice isolation |

## World 2 — The Living DJ (AI that acts like a friend who knows you)

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 2.1 | **Voice-Host DJ with Memory**: narrates transitions in a chosen radio persona — *"Coming back to the Kochi trip song…"* — on-device voice, remembers your stories behind tracks | NOW | 10 | Local TTS + taste/story graph; your notes become DJ patter |
| 2.2 | **Physiology Sequencer**: Wear HRV/steps/sleep drives the set — run-pace BPM lock, workout ramp, cool-down, sleep descent | NOW | 9 | Biofeedback loop: tempo/energy targets follow heart zones |
| 2.3 | **Forever Mix**: harmonic graph search across your whole library (key/tempo/energy/emotion) — a mathematically never-repeating journey, transitions recomposed at matched bars | NOW | 8 | Graph pathfinding + stem crossfade at bar boundaries |
| 2.4 | **Say-It DJ**: *"Rain drive. Vocals half. Nothing sad. Energy climbing."* — live multi-constraint mixing by whisper, mid-song | NOW | 10 | Speech→constraint parser drives stems/EQ/tempo/order together |
| 2.5 | **Taste Time Machine**: you-at-16 / you-at-70 profiles; discovery *“music you would have loved then, never heard”* + a *“you in 10 years”* prediction rail | NOW | 8 | Era-shifted taste graph, purely algorithmic |
| 2.6 | **Two-Taste Fusion**: merges two friends' taste graphs for Jam/car/third-wheel joyrides — per-track compatibility shown live | NOW | 7 | Graph interpolation; compromise tracks neither knew |

## World 3 — Generative music universe

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 3.1 | **Any-Song Stems, Instantly**: vocals / instrumental / bass / drums for *any* track, on-device — karaoke, focus, practice, remix bars | NOW | 10 | NPU stem-separation model in the playback path |
| 3.2 | **Infinite Versions**: same song reborn — acoustic / electronic / lo-fi / faster-for-the-workout — clearly labelled AI version, A/B against original in-player | NEXT | 9 | Generative restyle; original untouched, opt-in only |
| 3.3 | **Hum-to-Reality**: hum a melody → arranged full track in that melody, or the lost song identified from your humming | NOW | 9 | Pitch contour → arrangement / audio fingerprint search |
| 3.4 | **Dream Composer**: endless generative ambient/lofi composed from *your* listening DNA — a piece of music that exists for one listener, never repeats | NEXT | 8 | Personal generative model seeded by taste graph |
| 3.5 | **Duet With the Original**: sing along; app hears you (earbud mic), ducks the guide vocal where you're on pitch, coaches in real time | NOW | 9 | Live pitch tracking vs. vocal stem |

## World 4 — Body-synced audio

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 4.1 | **Heartbeat-Locked Playback**: tempo/energy pinned to target HR zones for runs, rides, recovery | NOW | 9 | Wear HR stream → stream selection + tempo bend |
| 4.2 | **Breath-Locked Focus**: music & canvas pulse entrain toward 0.1 Hz HRV-coherence; lyrics fade out as deep work deepens | NOW | 7 | Respiration/HRV pacing loop |
| 4.3 | **Sleep-Cycle Theatre**: set slows across the night, wakes you on the lightest stage inside a song arc you pre-picked | NEXT | 8 | Wear sleep staging + composed fade curves (honest evidence notes in UI) |
| 4.4 | **DEAF-FIRST Music Mode** ⭐: bass in your chest, beat on your wrist, vocal phrases as skin patterns — watch/phone/band haptics + visual waveform lyrics. Music you *feel*, designed deaf-first, not hearing-first-with-captions | NOW | 10 | Vibrotactile translation layer in DSP (frequency→body map) |

## World 5 — Memory time machines

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 5.1 | **Life Soundtrack Film**: your year — photos, places, listening — auto-cut into a narrated film scored by your own year in music | NOW | 9 | On-device media timeline + taste scoring |
| 5.2 | **Place-Locked Drops**: a song sealed to a place/time/person — *“plays when you reach the bridge at sunset”* — sent to friends or your future self | NOW | 9 | Geofence/timelock capsule; receiver just walks into it |
| 5.3 | **Photo Resurrection**: point camera at an old photo / ticket stub → era, mood, people inferred → the playlist your life was playing then; stub → that night's actual setlist recovered | NOW | 9 | Image→era/mood inference + setlist graph |
| 5.4 | **People Graph**: library organised by *who* — tap a person, hear your shared soundtrack (“the songs from Grandma's kitchen”) | NOW | 7 | Private on-device person↔track graph you curate |

## World 6 — AR world music

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 6.1 | **Alive Posters**: point phone at a poster/album cover on a real wall — it animates in AR, walk around the artwork while it plays | NOW | 8 | Image-anchor AR + Canvas/video surface |
| 6.2 | **Glasses Karaoke**: floating, translated lyrics anchored in the real world on XR glasses; line follows your gaze | NEXT | 10 | XR lyric surface + live translation |
| 6.3 | **City Soundtrack**: your walk/run route scored live — stride-tempo lock, landmarks unlock tracks, neighbourhoods each get a sonic palette | NOW | 8 | GPS/stride fusion + geo-arc sequencing |
| 6.4 | **Scene-Reading DJ**: camera reads party/gym/kitchen/café — crowd, light, activity → set, tempo, even light sync | NOW | 9 | On-device scene classification (faces blurred, nothing uploaded) |

## World 7 — Sound that follows you

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 7.1 | **Room-to-Room Handoff**: walk house/car/office — music jumps speaker-to-speaker, sample-exact, just ahead of you. Sound that follows the person | NEXT | 10 | Cross-device position-exact handoff protocol (companion mesh) |
| 7.2 | **Pocket Orchestra**: phone + buds + watch + desktop + car = one calibrated array; phones on a table become a 5.1 concert tuned to that room | NEXT | 9 | Distributed clock sync + room-impulse auto-tune |
| 7.3 | **Auracast Everywhere**: one phone broadcasts to unlimited earbuds/hearing aids — classroom, tour group, family car, silent disco in a park | NEXT | 9 | LE Audio broadcast (Auracast) |
| 7.4 | **Silent Disco Anywhere**: Jam code turns any place into a shared spatial party; friends positioned in space, DJ voice in the centre | NOW | 8 | Jam + per-listener spatial mixes |

## World 8 — Audiophile sorcery (LastWave DNA, weaponised)

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 8.1 | **Bit-Perfect Attestation** ⭐: live per-block hash chain Source→DAC proving samples untouched; export a verifiable *Proof of Bit-Perfect* certificate per session | NOW | 9 | Hash chain in native path; sceptics can verify |
| 8.2 | **Master-Fix Engine**: real-time repair of bad masters — de-harsh, de-ess, restore crushed dynamics, bandwidth-extend low-bitrate rips — labelled, bypassable, never silent | NOW | 8 | Spectral repair in DSP; per-track “fixed vs original” A/B |
| 8.3 | **Vinyl Resurrection Suite**: guided needle-drop recording (camera shows tonearm alignment), decrackle/dewow, auto track-split → gapless FLAC library | NOW | 8 | Turntable mic path + restoration DSP |
| 8.4 | **Taste Universe Atlas**: your whole library as a navigable 3D map (key/tempo/mood/era); fly through it, drop a pin = radio from that coordinate | NOW | 8 | Embedding map + spatial navigation UI |
| 8.5 | **Infrasound Translator**: sub-20 Hz you can't hear, you *feel* — pipe-organ earthquakes routed to haptics while the audible path stays surgically clean | NOW | 7 | Sub-bass → haptic actuator path |

## World 9 — Control from the future

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 9.1 | **Pre-Cognitive Skip**: learns your micro-patterns (thumb hover, watch glance, history) and fades *before* you reach for skip — feels psychic, is behavioural | NOW | 9 | Intent prediction from interaction telemetry (on-device) |
| 9.2 | **Whisper Control**: bone-conduction whisper — *“next… softer…”* — in a quiet room, voice never broadcasts | NOW | 8 | Earbud-mic whisper ASR, noise-gated |
| 9.3 | **Gesture Wristband**: thumb-finger tap = skip, pinch = volume (EMG band), glance-dwell on glasses = play | NEXT | 9 | EMG/XR input APIs; phone never touched |
| 9.4 | **Precognitive Cache**: learns routine (gym 6 pm, commute mix) and pre-resolves/pre-downloads *before you leave* — zero buffering that feels like prophecy | NOW | 7 | Routine graph + speculative prefetch |

## World 10 — New senses

| # | Feature | Horizon | Wow | The trick |
|---|---------|---------|-----|-----------|
| 10.1 | **Personal Synesthesia Engine**: music → *your* colours & shapes, learned from your associations; generative art responding to harmony (key changes bloom), not just spectrum | NOW | 9 | Learned cross-sense mapping + generative canvas |
| 10.2 | **Emotion Weather**: today’s listening as a weather system over your month; tomorrow’s mix forecast like rain — *“stormy Sunday: low-energy, warm vocals arriving 6 pm”* | NOW | 7 | Taste/weather metaphor UI over the graph |
| 10.3 | **Pocket Loop Station**: jam live *with the stems of songs you love* — loop, chop, layer your guitar/voice over the drummer | NEXT | 8 | Stem multitrack + ultra-low-latency native monitoring |
| 10.4 | **Concert Memory Enhancer**: from your own recordings, AI removes crowd chatter/phone-talk, separates stage mix, rebuilds the night as it sounded from the rail | NEXT | 8 | Source separation + restoration on user media |

---

## Build only five — ranked by Wow × Feasible × Unique-to-LastWave

1. **2.1 Voice-Host DJ with Memory** — the 10-second demo that sells the whole app. `NOW`
2. **4.4 DEAF-FIRST Music Mode** ⭐ — nobody does this properly; press, humanity, and a moat in one feature. `NOW`
3. **3.1 Any-Song Stems + 3.5 Duet** — karaoke/focus/practice/remix for *every* track, on-device. `NOW`
4. **8.1 Bit-Perfect Attestation** ⭐ — cheap, fits the audiophile DNA perfectly, made to be screenshotted. `NOW`
5. **2.2/4.1 Physiology Sequencer** — Wear-driven sets feel like magic and no music app ships it properly. `NOW`

*Honourable:* 1.2 Transparency Intelligence (feels alive), 9.1 Pre-Cognitive Skip (invisible magic), 5.3 Photo Resurrection (viral sharing), 7.1 Sound-Follows-You (the far-future flagship).

## Explicitly do NOT build (otherworldly ≠ nonsense)

- **Brain-reading claims** — 9.1 is behavioural prediction; label it honestly or don't ship it.
- **Deepfake artist voices/duets without consent + labelling** — 3.2/3.5 are your voice + stems, never a fake singer.
- **Always-on room recording** — 1.5/6.4 only as opt-in, on-device, auto-wiping buffers with a visible indicator.
- **Pseudoscience audio** (magic crystals, quantum anything) — 8.1 is the opposite: proof, not vibes.
- A second engine/path for any of this — these ride the existing native DSP, Automix, Jam, and companion systems.

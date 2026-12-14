package com.lastwave.app.data.otherworldly

/**
 * The 44 Otherworldly features (`docs/OTHERWORLDLY_FEATURES.md`) with an
 * honest status for THIS build. Statuses are computed capability facts, not
 * marketing: READY means real code ships behind the toggle; MODEL/HARDWARE
 * entries name the exact missing piece instead of demoing a placebo.
 */
enum class FeatureStatus(val label: String) {
    READY("Ready"),
    NEEDS_PHONE_SENSOR("Needs phone sensor"),
    NEEDS_WEAR_SENSOR("Needs Wear sensor"),
    NEEDS_MODEL("Needs on-device model"),
    NEEDS_HARDWARE("Future hardware"),
}

data class OtherworldlyFeature(
    val id: String,
    val world: String,
    val title: String,
    val horizon: String, // NOW / NEXT
    val status: FeatureStatus,
    val note: String,
)

object OtherworldlyCatalog {

    val features: List<OtherworldlyFeature> = listOf(
        // World 1 — Sensory superpowers
        OtherworldlyFeature("1.1", "Sensory", "Your-Ears-Only Audio", "NOW", FeatureStatus.READY, "Hearing sweep + seal check ship now; camera ear geometry waits for a vision model."),
        OtherworldlyFeature("1.2", "Sensory", "Transparency Intelligence", "NOW", FeatureStatus.READY, "Level-event ducking + captions ship now; named sounds (siren/baby) wait for an audio-event model."),
        OtherworldlyFeature("1.3", "Sensory", "Cabin Concert", "NOW", FeatureStatus.NEEDS_PHONE_SENSOR, "Live mic noise inverse-EQ. Needs microphone permission."),
        OtherworldlyFeature("1.4", "Sensory", "Voice Rescue", "NOW", FeatureStatus.READY, "Presence-lift EQ for speech content. True stem ducking waits for a separation model."),
        OtherworldlyFeature("1.5", "Sensory", "What-Did-They-Say Replay", "NEXT", FeatureStatus.NEEDS_PHONE_SENSOR, "30 s memory-only room buffer + voice emphasis. Needs microphone permission; nothing is stored."),
        // World 2 — Living DJ
        OtherworldlyFeature("2.1", "Living DJ", "Voice-Host DJ with Memory", "NOW", FeatureStatus.READY, "On-device TTS host using your per-track stories."),
        OtherworldlyFeature("2.2", "Living DJ", "Physiology Sequencer", "NOW", FeatureStatus.NEEDS_WEAR_SENSOR, "Watch heart-rate steers set energy/selection."),
        OtherworldlyFeature("2.3", "Living DJ", "Forever Mix", "NOW", FeatureStatus.READY, "Never-repeating journey over your whole listening history."),
        OtherworldlyFeature("2.4", "Living DJ", "Say-It DJ", "NOW", FeatureStatus.READY, "Whisper constraints by voice; system speech recognition, on-device where available."),
        OtherworldlyFeature("2.5", "Living DJ", "Taste Time Machine", "NOW", FeatureStatus.READY, "Era profiles from your own history years."),
        OtherworldlyFeature("2.6", "Living DJ", "Two-Taste Fusion", "NOW", FeatureStatus.READY, "Import a friend's taste export; live compatibility queue."),
        // World 3 — Generative music
        OtherworldlyFeature("3.1", "Generative", "Any-Song Stems, Instantly", "NOW", FeatureStatus.NEEDS_MODEL, "Needs a stem-separation model. Not bundled in this build — no fake stems."),
        OtherworldlyFeature("3.2", "Generative", "Infinite Versions", "NEXT", FeatureStatus.NEEDS_MODEL, "Needs a generative restyle model."),
        OtherworldlyFeature("3.3", "Generative", "Hum-to-Reality", "NOW", FeatureStatus.NEEDS_MODEL, "Hum contour capture ships; song identification needs a melody database/model."),
        OtherworldlyFeature("3.4", "Generative", "Dream Composer", "NEXT", FeatureStatus.NEEDS_MODEL, "Needs a personal generative audio model."),
        OtherworldlyFeature("3.5", "Generative", "Duet With the Original", "NOW", FeatureStatus.NEEDS_MODEL, "Pitch coach needs the vocal stem from 3.1 first."),
        // World 4 — Body-synced
        OtherworldlyFeature("4.1", "Body-synced", "Heartbeat-Locked Playback", "NOW", FeatureStatus.NEEDS_WEAR_SENSOR, "Watch HR zones steer selection. Needs Wear + BODY_SENSORS on watch."),
        OtherworldlyFeature("4.2", "Body-synced", "Breath-Locked Focus", "NOW", FeatureStatus.READY, "0.1 Hz pacing canvas/haptics; lyrics fade is manual focus mode."),
        OtherworldlyFeature("4.3", "Body-synced", "Sleep-Cycle Theatre", "NEXT", FeatureStatus.NEEDS_WEAR_SENSOR, "Descent curve ships; true sleep staging needs wearable sleep data."),
        OtherworldlyFeature("4.4", "Body-synced", "DEAF-FIRST Music Mode", "NOW", FeatureStatus.READY, "Bass on skin, phrases as strokes, sub-bass as thumps, word captions."),
        // World 5 — Memory time machines
        OtherworldlyFeature("5.1", "Memory", "Life Soundtrack Film", "NOW", FeatureStatus.READY, "Your listening year + photos cut into narrated chapters."),
        OtherworldlyFeature("5.2", "Memory", "Place-Locked Drops", "NOW", FeatureStatus.NEEDS_PHONE_SENSOR, "Geo/time capsules. Needs location permission."),
        OtherworldlyFeature("5.3", "Memory", "Photo Resurrection", "NOW", FeatureStatus.READY, "Photo date (EXIF) -> that era's playlist from your history."),
        OtherworldlyFeature("5.4", "Memory", "People Graph", "NOW", FeatureStatus.READY, "Your private person-to-soundtrack graph, on-device."),
        // World 6 — AR world music
        OtherworldlyFeature("6.1", "AR world", "Alive Posters", "NEXT", FeatureStatus.READY, "Photo/artwork-anchored animation ships; true AR anchors need ARCore."),
        OtherworldlyFeature("6.2", "AR world", "Glasses Karaoke", "NEXT", FeatureStatus.NEEDS_HARDWARE, "Needs XR glasses lyric surface + gaze API."),
        OtherworldlyFeature("6.3", "AR world", "City Soundtrack", "NOW", FeatureStatus.NEEDS_PHONE_SENSOR, "Stride + location scoring with place capsules."),
        OtherworldlyFeature("6.4", "AR world", "Scene-Reading DJ", "NOW", FeatureStatus.READY, "Light + motion reading steers tempo (no faces, nothing uploaded)."),
        // World 7 — Sound follows you
        OtherworldlyFeature("7.1", "Sound follows", "Room-to-Room Handoff", "NEXT", FeatureStatus.NEEDS_HARDWARE, "Needs a companion-device mesh with sample-exact handoff."),
        OtherworldlyFeature("7.2", "Sound follows", "Pocket Orchestra", "NEXT", FeatureStatus.NEEDS_HARDWARE, "Needs distributed clock sync across devices."),
        OtherworldlyFeature("7.3", "Sound follows", "Auracast Everywhere", "NEXT", FeatureStatus.NEEDS_HARDWARE, "Needs LE Audio broadcast (Auracast) hardware/OS support."),
        OtherworldlyFeature("7.4", "Sound follows", "Silent Disco Anywhere", "NOW", FeatureStatus.READY, "Jam code turns a place into a shared listening party."),
        // World 8 — Audiophile sorcery
        OtherworldlyFeature("8.1", "Audiophile", "Bit-Perfect Attestation", "NOW", FeatureStatus.READY, "SHA-256 chain over routed PCM blocks + exportable certificate."),
        OtherworldlyFeature("8.2", "Audiophile", "Master-Fix Engine", "NOW", FeatureStatus.READY, "Labelled, bypassable EQ/dynamic repair with A/B."),
        OtherworldlyFeature("8.3", "Audiophile", "Vinyl Resurrection Suite", "NOW", FeatureStatus.NEEDS_PHONE_SENSOR, "Guided capture + decrackle + silence split. Needs microphone/USB input."),
        OtherworldlyFeature("8.4", "Audiophile", "Taste Universe Atlas", "NOW", FeatureStatus.READY, "Library map of your history; pin = radio from that coordinate."),
        OtherworldlyFeature("8.5", "Audiophile", "Infrasound Translator", "NOW", FeatureStatus.READY, "Sub-20 Hz routed to haptics; audible path untouched."),
        // World 9 — Future control
        OtherworldlyFeature("9.1", "Future control", "Pre-Cognitive Skip", "NOW", FeatureStatus.READY, "Behavioural skip prediction with gentle pre-fade."),
        OtherworldlyFeature("9.2", "Future control", "Whisper Control", "NOW", FeatureStatus.READY, "Quiet voice commands via system ASR. Bone-conduction mics need that hardware."),
        OtherworldlyFeature("9.3", "Future control", "Gesture Wristband", "NEXT", FeatureStatus.NEEDS_HARDWARE, "EMG band / gaze-dwell input APIs do not exist on phones yet."),
        OtherworldlyFeature("9.4", "Future control", "Precognitive Cache", "NOW", FeatureStatus.READY, "Routine shelf learned from your clock; pre-queues your slot."),
        // World 10 — New senses
        OtherworldlyFeature("10.1", "New senses", "Personal Synesthesia Engine", "NOW", FeatureStatus.READY, "Your colour associations over live band harmony."),
        OtherworldlyFeature("10.2", "New senses", "Emotion Weather", "NOW", FeatureStatus.READY, "Your month as weather; tomorrow's mix forecast."),
        OtherworldlyFeature("10.3", "New senses", "Pocket Loop Station", "NEXT", FeatureStatus.NEEDS_PHONE_SENSOR, "Capture & loop your take over the music. Needs microphone."),
        OtherworldlyFeature("10.4", "New senses", "Concert Memory Enhancer", "NEXT", FeatureStatus.READY, "Your WAV recordings: gate + de-rumble rebuild. Stem rebuild waits for 3.1."),
    )

    fun byWorld(): Map<String, List<OtherworldlyFeature>> = features.groupBy { it.world }
}

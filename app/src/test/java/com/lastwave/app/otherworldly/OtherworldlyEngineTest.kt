package com.lastwave.app.otherworldly

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.otherworldly.engine.AttestationChain
import com.lastwave.app.data.otherworldly.engine.BandMeter
import com.lastwave.app.data.otherworldly.engine.CabinCompensator
import com.lastwave.app.data.otherworldly.engine.DeafMapping
import com.lastwave.app.data.otherworldly.engine.GeoMath
import com.lastwave.app.data.otherworldly.engine.BandLevels
import com.lastwave.app.data.otherworldly.engine.PlaceCapsule
import com.lastwave.app.data.otherworldly.engine.HearingCurve
import com.lastwave.app.data.otherworldly.engine.HumPitch
import com.lastwave.app.data.otherworldly.engine.Physiology
import com.lastwave.app.data.otherworldly.engine.SayItConstraints
import com.lastwave.app.data.otherworldly.engine.SayItParser
import com.lastwave.app.data.otherworldly.engine.WhisperCommand
import com.lastwave.app.data.otherworldly.engine.SceneMath
import com.lastwave.app.data.otherworldly.engine.SkipEvent
import com.lastwave.app.data.otherworldly.engine.SkipPredictor
import com.lastwave.app.data.otherworldly.engine.SkinPatternKind
import com.lastwave.app.data.otherworldly.engine.TasteEngine
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.otherworldly.engine.ListenEvent
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class OtherworldlyEngineTest {

    @Test
    fun `attestation chain verifies and detects tampering`() {
        val chain = AttestationChain()
        chain.begin(1_000L)
        chain.observe(byteArrayOf(1, 2, 3, 4), 0L, 2)
        chain.observe(byteArrayOf(5, 6, 7, 8), 100L, 2)
        chain.observe(byteArrayOf(9, 9, 9), 200L, 3)
        val blocks = chain.snapshotBlocks()
        assertThat(blocks).hasSize(3)
        assertThat(AttestationChain.verify(blocks.map { it.blockHashHex }, blocks.map { it.chainHashHex })).isTrue()
        val tampered = blocks.map { it.blockHashHex }.toMutableList().also { it[1] = "00".repeat(32) }
        assertThat(AttestationChain.verify(tampered, blocks.map { it.chainHashHex })).isFalse()
        val reordered = blocks.map { it.blockHashHex }.reversed()
        assertThat(AttestationChain.verify(reordered, blocks.map { it.chainHashHex })).isFalse()
        val cert = chain.certificate(2_000L, "tap", 44100, 2, "PCM16", "route")
        assertThat(cert.blockCount).isEqualTo(3L)
        assertThat(cert.headHashHex).isEqualTo(blocks.last().chainHashHex)
        assertThat(cert.toJson(blocks)).contains("\"blockCount\": 3")
    }

    @Test
    fun `hearing curve lifts weak frequencies and caps gain`() {
        val bands = HearingCurve.compensationBands(
            mapOf(250.0 to 6.0, 1000.0 to 30.0, 4000.0 to 55.0),
        )
        // best = 6 dB at 250 -> 0 gain there is dropped (<0.25); worse-heard
        // frequencies lift, capped at 12 dB.
        assertThat(bands.map { it.frequencyHz }).containsExactly(1000.0, 4000.0).inOrder()
        assertThat(bands.first { it.frequencyHz == 4000.0 }.gainDb).isWithin(0.01).of(12.0)
        assertThat(bands.first { it.frequencyHz == 1000.0 }.gainDb).isWithin(0.01).of(12.0)
        assertThat(HearingCurve.compensationBands(mapOf(1000.0 to 6.0), enabled = false)).isEmpty()
    }

    @Test
    fun `say-it parser extracts the rain-drive sentence`() {
        val c = SayItParser.parse("Rain drive, vocals half, nothing sad, energy climbing")
        assertThat(c.energyDirection).isEqualTo(SayItConstraints.EnergyDirection.CLIMBING)
        assertThat(c.vocalGainDb).isEqualTo(-4.0)
        assertThat(c.excludedMoods).containsExactly("sad")
    }

    @Test
    fun `whisper commands parse quietly`() {
        assertThat(SayItParser.parseWhisper("next")).isEqualTo(WhisperCommand.NEXT)
        assertThat(SayItParser.parseWhisper("softer please")).isEqualTo(WhisperCommand.VOLUME_DOWN)
        assertThat(SayItParser.parseWhisper("hello there")).isEqualTo(WhisperCommand.NONE)
    }

    @Test
    fun `physiology zones and workout arc behave`() {
        assertThat(Physiology.zoneFor(58, 60)).isEqualTo(Physiology.HeartZone.REST)
        assertThat(Physiology.zoneFor(150, 60)).isEqualTo(Physiology.HeartZone.PEAK)
        assertThat(Physiology.workoutTargetEnergy(0f)).isWithin(0.001f).of(0.35f)
        assertThat(Physiology.workoutTargetEnergy(1f)).isWithin(0.001f).of(0.35f)
        assertThat(Physiology.workoutTargetEnergy(0.5f)).isGreaterThan(0.8f)
        val (energy, volume) = Physiology.sleepDescent(1f)
        assertThat(energy).isLessThan(0.2f)
        assertThat(volume).isWithin(0.001f).of(0.2f)
        // 0.1 Hz pacer: peak at 40% of the cycle, trough at cycle end.
        assertThat(Physiology.breathPhase(4_000L)).isWithin(0.01f).of(1f)
        assertThat(Physiology.breathPhase(9_999L)).isLessThan(0.1f)
    }

    @Test
    fun `deaf mapping prioritises infrasound over kick`() {
        val levels = BandLevels(sub = 0.9f, bass = 0.9f, vocal = 0.1f)
        val p = DeafMapping.patternFor(levels, isKick = true, isVocalAccent = false)
        assertThat(p.kind).isEqualTo(SkinPatternKind.CHEST_THUMP)
        assertThat(DeafMapping.captionFor(BandLevels(bass = 0.95f), true, false)).isEqualTo("beat drops")
    }

    @Test
    fun `hum pitch tracks a sine`() {
        val rate = 16000
        val samples = FloatArray(2048) { i -> (sin(2.0 * PI * 220.0 * i / rate) * 0.6).toFloat() }
        val f0 = HumPitch.estimate(samples, rate)
        assertThat(f0).isWithin(4.0f).of(220f)
        val quiet = FloatArray(2048)
        assertThat(HumPitch.estimate(quiet, rate)).isEqualTo(0f)
    }

    @Test
    fun `cabin compensator mirrors noise within caps`() {
        val comp = CabinCompensator()
        val noise = mapOf(100.0 to -80.0, 1000.0 to -40.0, 4000.0 to -70.0)
        var bands = emptyList<com.lastwave.app.data.otherworldly.engine.EqBand>()
        repeat(60) { bands = comp.update(noise) }
        assertThat(bands.all { kotlin.math.abs(it.gainDb) <= 6.0 }).isTrue()
        // Loudest band (1 kHz) gets cut relative to the quiet bands.
        assertThat(bands.first { it.frequencyHz == 1000.0 }.gainDb)
            .isLessThan(bands.first { it.frequencyHz == 100.0 }.gainDb)
    }

    @Test
    fun `band meter hears a 1 kHz tone loudest at 1 kHz`() {
        val rate = 16000
        val samples = FloatArray(4096) { i -> (sin(2.0 * PI * 1000.0 * i / rate) * 0.8).toFloat() }
        val levels = BandMeter.levelsDb(samples, rate)
        val loudest = levels.maxByOrNull { it.value }!!.key
        assertThat(loudest).isEqualTo(1000.0)
        assertThat(BandMeter.rmsDb(samples)).isGreaterThan(-6f)
    }

    @Test
    fun `geo capsule honours radius and wrapping hour window`() {
        val capsule = PlaceCapsule("1", "bridge", 10.0, 20.0, radiusMeters = 100f, startHour = 22, endHour = 6)
        val evening = java.util.Calendar.getInstance().apply {
            clear(); set(2026, 0, 1, 23, 0, 0)
        }.timeInMillis
        val noon = java.util.Calendar.getInstance().apply {
            clear(); set(2026, 0, 1, 12, 0, 0)
        }.timeInMillis
        assertThat(GeoMath.isInside(capsule, 10.0, 20.0, evening)).isTrue()
        assertThat(GeoMath.isInside(capsule, 10.0, 20.0, noon)).isFalse()
        assertThat(GeoMath.isInside(capsule, 11.0, 20.0, evening)).isFalse()
    }

    @Test
    fun `scene reading steers bright motion faster`() {
        val calm = SceneMath.read(FloatArray(100) { 0.1f }, FloatArray(100) { 0.1f })
        val bright = SceneMath.read(FloatArray(100) { 0.95f }, FloatArray(100) { 0.05f })
        assertThat(bright.suggestedTempoBpm).isGreaterThan(calm.suggestedTempoBpm)
        assertThat(bright.suggestedEnergy).isGreaterThan(calm.suggestedEnergy)
    }

    @Test
    fun `skip predictor needs repeated early abandons`() {
        val events = listOf(
            SkipEvent("k", 1L, 10_000L, 200_000L),
            SkipEvent("k", 2L, 15_000L, 200_000L),
            SkipEvent("k", 3L, 20_000L, 200_000L),
        )
        assertThat(SkipPredictor.shouldPreFade(events, "k")).isTrue()
        assertThat(SkipPredictor.shouldPreFade(events.take(2), "k")).isFalse()
        assertThat(SkipPredictor.shouldPreFade(events + SkipEvent("k", 4L, 120_000L, 200_000L), "k")).isTrue()
    }

    @Test
    fun `forever mix never repeats and respects length`() {
        val now = System.currentTimeMillis()
        val stats = (0 until 40).map { i ->
            TrackStat("k$i", "T$i", "Artist${i % 8}", "", playCount = (i % 10 + 1).toLong(), totalPlayTimeMs = 180_000L * (i % 7 + 1), lastPlayedAtMs = now - i * 86_400_000L)
        }
        val events = stats.flatMap { s -> List(s.playCount.toInt()) { ListenEvent(s.trackKey, s.title, s.artist, s.lastPlayedAtMs, 100_000L) } }
        val feats = TasteEngine.features(stats, events, now)
        val mix = TasteEngine.foreverMix(stats, feats, length = 15, seed = 99L)
        assertThat(mix).hasSize(15)
        assertThat(mix.map { it.trackKey }.distinct()).hasSize(15)
        val again = TasteEngine.foreverMix(stats, feats, length = 15, seed = 99L)
        assertThat(again.map { it.trackKey }).containsExactlyElementsIn(mix.map { it.trackKey }).inOrder()
    }

    @Test
    fun `fusion favours shared tracks`() {
        val mine = listOf(
            TrackStat("shared", "S", "A", "", 20L, 0L, 0L),
            TrackStat("mineonly", "M", "A", "", 20L, 0L, 0L),
        )
        val theirs = listOf(
            TrackStat("shared", "S", "A", "", 18L, 0L, 0L),
            TrackStat("theirsonly", "T", "B", "", 20L, 0L, 0L),
        )
        val fused = TasteEngine.fusionMine(mine, theirs)
        assertThat(fused.first().trackKey).isEqualTo("shared")
        assertThat(TasteEngine.compatibility(20L, 18L, 20L, 20L)).isGreaterThan(0.9f)
        assertThat(TasteEngine.compatibility(20L, 0L, 20L, 20L)).isEqualTo(0f)
    }
}

package com.lastwave.app.data.quality

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class QualityEngineTest {

    private fun sine(freqHz: Double, seconds: Double, sr: Int = 44_100, amp: Float = 0.5f): FloatArray {
        val n = (seconds * sr).toInt()
        return FloatArray(n) { i -> (amp * sin(2 * PI * freqHz * i / sr)).toFloat() }
    }

    // 1 + 12 — spectral truth
    @Test
    fun spectralTruthStepsFakeHiResDownAndReportsSavings() {
        val j = SpectralTruth.judge(QualityTiers.MAX_HI_RES, isLosslessContainer = true, cutoffHz = 16_000, claimedSampleRateHz = 192_000)
        assertThat(j.verdict).isEqualTo(SpectralVerdict.UPSAMPLED_SOURCE)
        assertThat(j.effectiveTier).isEqualTo(QualityTiers.MP3_320)
        assertThat(j.steppedDown).isTrue()
        assertThat(j.badge).contains("Upsampled")
        assertThat(j.savingPercent).isAtLeast(90)
    }

    @Test
    fun spectralTruthKeepsFullBandAndCdClaims() {
        val full = SpectralTruth.judge(QualityTiers.MAX_HI_RES, true, cutoffHz = 96_000)
        assertThat(full.verdict).isEqualTo(SpectralVerdict.TRUE_TO_CLAIM)
        assertThat(full.effectiveTier).isEqualTo(QualityTiers.MAX_HI_RES)
        val cdCap = SpectralTruth.judge(QualityTiers.HI_RES_96, true, cutoffHz = 19_000)
        assertThat(cdCap.effectiveTier).isEqualTo(QualityTiers.CD_LOSSLESS)
        val unmeasured = SpectralTruth.judge(QualityTiers.HI_RES_96, true, cutoffHz = null)
        assertThat(unmeasured.verdict).isEqualTo(SpectralVerdict.UNKNOWN)
        assertThat(unmeasured.badge).isNull()
    }

    @Test
    fun spectralTruthLabelsLossySources() {
        val j = SpectralTruth.judge(QualityTiers.CD_LOSSLESS, isLosslessContainer = false, cutoffHz = null)
        assertThat(j.verdict).isEqualTo(SpectralVerdict.LOSSY_SOURCE)
        assertThat(j.effectiveTier).isEqualTo(QualityTiers.MP3_320)
    }

    // 2 + 4 — rendition choice
    @Test
    fun renditionChoicePrefersOpusAndRejectsFake320() {
        val fake = RenditionCandidate("mp3", 320, measuredVbrKbps = 128)
        val opus = RenditionCandidate("opus", 160, sampleRateHz = 48_000)
        val aac = RenditionCandidate("aac", 160, sampleRateHz = 48_000)
        val d = RenditionChoice.choose(listOf(fake, aac, opus), outputSampleRateHz = 48_000)
        assertThat(d.chosen).isEqualTo(opus)
        assertThat(d.badge).isEqualTo("Opus · 160 kbps · 48 kHz")
        assertThat(d.rejected.map { it.first.codec }).containsExactly("mp3", "aac")
        assertThat(d.rejected.first { it.first.codec == "mp3" }.second).contains("measures 128")
    }

    @Test
    fun renditionChoiceMatchesOutputSampleRate() {
        val r44 = RenditionCandidate("opus", 160, sampleRateHz = 44_100)
        val r48 = RenditionCandidate("opus", 152, sampleRateHz = 48_000)
        val d = RenditionChoice.choose(listOf(r44, r48), outputSampleRateHz = 48_000)
        assertThat(d.chosen).isEqualTo(r48)
    }

    // 3 — output ceiling
    @Test
    fun outputCeilingCapsSbcButNotUsbAndLdacFallbackIsSbcClass() {
        val sbc = OutputCeilingPolicy.forBluetooth("SBC", "328 kbps")
        assertThat(sbc.cappedTier(QualityTiers.MAX_HI_RES)).isEqualTo(QualityTiers.MP3_320)
        val ldacFallback = OutputCeilingPolicy.forBluetooth("LDAC", "330 kbps")
        assertThat(ldacFallback.cappedTier(QualityTiers.MAX_HI_RES)).isEqualTo(QualityTiers.MP3_320)
        val ldac = OutputCeilingPolicy.forBluetooth("LDAC", "990 kbps")
        assertThat(ldac.cappedTier(QualityTiers.MAX_HI_RES)).isEqualTo(QualityTiers.CD_LOSSLESS)
        val usb = OutputCeilingPolicy.resolve(isUsbDac = true, isWired = false, null, null)
        assertThat(usb.cappedTier(QualityTiers.MAX_HI_RES)).isEqualTo(QualityTiers.MAX_HI_RES)
    }

    // 5 — true peak
    @Test
    fun truePeakLimiterGuardsLoudnessGain() {
        // Inter-sample peak: a sine whose peak falls between samples must read
        // above the highest sample (sample peak alone would pass it as safe).
        val sr = 44_100
        val phaseShifted = FloatArray(2_000) { i ->
            sin(2 * PI * 11750.0 * i / sr + 0.8).toFloat()
        }
        val samplePeak = phaseShifted.maxOf { kotlin.math.abs(it) }
        assertThat(samplePeak).isLessThan(1f)
        assertThat(TruePeak.estimateTruePeakLinear(phaseShifted)).isGreaterThan(samplePeak)
        val hot = TruePeak.estimateTruePeakLinear(sine(440.0, 0.5, amp = 1.2f))
        assertThat(TruePeak.dbTp(hot)).isWithin(0.6f).of(1.6f)
        val safe = TruePeak.safeGainDb(requestedGainDb = 6f, truePeakLinear = 0.5f)
        assertThat(safe).isLessThan(6f) // -1 dBTP ceiling over a -6 dB peak allows +5
        assertThat(safe).isWithin(0.1f).of(5f)
        val limited = TruePeak.limitBlock(sine(440.0, 0.25, amp = 1.4f))
        assertThat(TruePeak.dbTp(limited.maxOf { kotlin.math.abs(it) })).isAtMost(0f)
        assertThat(TruePeak.headroomDb(0.5f, appliedGainDb = 3f)).isWithin(0.2f).of(2.0f)
    }

    // 6 + 13 — health + hedged race
    @Test
    fun sourceHealthOrdersReliableFirstAndTripsCircuit() {
        var now = 1_000L
        val health = SourceHealthMemory { now }
        health.recordSuccess("good", 100)
        health.recordSuccess("good", 100)
        health.recordFailure("bad"); health.recordFailure("bad"); health.recordFailure("bad")
        val ordered = health.ordered(listOf("bad", "mystery", "good"))
        assertThat(ordered.first()).isEqualTo("good")
        assertThat(ordered.last()).isEqualTo("bad")
        assertThat(health.isCircuitOpen("bad")).isTrue()
        now += SourceHealthMemory.CIRCUIT_OPEN_MS + 1
        assertThat(health.isCircuitOpen("bad")).isFalse() // half-open retry allowed
        assertThat(health.score("good")).isGreaterThan(health.score("bad"))
    }

    @Test
    fun hedgedRaceKeepsFirstSuccessAndSkipsFailures() = runBlocking {
        val blocks: List<suspend () -> String?> = listOf(
            { delay(300); "slow" },
            { delay(30); "fast" },
            { null },
        )
        assertThat(HedgedRace.race(blocks, hedgeDelayMs = 10)).isEqualTo("fast")
        val failing: List<suspend () -> String?> = listOf({ null }, { throw IllegalStateException("boom") })
        assertThat(HedgedRace.race(failing)).isNull()
    }

    // 7 + 8 + 10 — preload / ranges / parallelism
    @Test
    fun preloadDepthIsEarnedAndNeverMetered() {
        assertThat(PreloadPolicy.plan(5, QualityTiers.MAX_HI_RES, isUnmetered = false, isCharging = true, batterySaver = false, measuredKbps = 50_000).depth).isEqualTo(1)
        assertThat(PreloadPolicy.plan(5, QualityTiers.MAX_HI_RES, isUnmetered = true, isCharging = true, batterySaver = false, measuredKbps = null).depth).isEqualTo(3)
        assertThat(PreloadPolicy.plan(5, QualityTiers.MAX_HI_RES, isUnmetered = true, isCharging = false, batterySaver = true, measuredKbps = 50_000).depth).isEqualTo(1)
        val capped = PreloadPolicy.plan(3, QualityTiers.MAX_HI_RES, outputCeilingTier = QualityTiers.MP3_320, isUnmetered = true, isCharging = true, batterySaver = false, measuredKbps = 50_000)
        assertThat(capped.targetTier).isEqualTo(QualityTiers.MP3_320)
    }

    @Test
    fun rangesStay512kForGoogleVideoAndGrowForCdns() {
        assertThat(RangePolicy.rangeBytes(isGoogleVideo = true, measuredKbps = 100_000, fileSizeBytes = 50_000_000)).isEqualTo(512L * 1024)
        assertThat(RangePolicy.rangeBytes(isGoogleVideo = false, measuredKbps = 30_000, fileSizeBytes = 50_000_000)).isEqualTo(4L * 1024 * 1024)
        assertThat(RangePolicy.rangeBytes(isGoogleVideo = false, measuredKbps = null, fileSizeBytes = 50_000_000)).isEqualTo(512L * 1024)
    }

    @Test
    fun parallelismScalesAndShedsUnderThermalPressure() {
        val big = 80L * 1024 * 1024
        assertThat(ParallelPolicy.partCount(big, false, 40_000, batterySaver = false, thermalThrottled = false)).isEqualTo(8)
        assertThat(ParallelPolicy.partCount(big, false, 40_000, batterySaver = false, thermalThrottled = true)).isEqualTo(2)
        assertThat(ParallelPolicy.partCount(1024L * 1024, false, 40_000, batterySaver = false, thermalThrottled = false)).isEqualTo(2)
        assertThat(ParallelPolicy.partCount(big, isGoogleVideo = true, 40_000, batterySaver = false, thermalThrottled = false)).isEqualTo(4)
    }

    // 9 — part manifest
    @Test
    fun partManifestVerifiesAndFindsCorruptRanges() {
        val data = ByteArray(300_000) { (it % 251).toByte() }
        val manifest = PartManifest.build(data, partSize = 100_000)
        assertThat(manifest.parts).hasSize(3)
        val roundTrip = PartManifest.parse(manifest.serialize())
        assertThat(roundTrip).isEqualTo(manifest)
        val corrupt = data.copyOf()
        corrupt[150_000] = 99
        val badParts = manifest.verify { off, len ->
            corrupt.copyOfRange(off.toInt(), (off + len).toInt().coerceAtMost(corrupt.size))
        }
        assertThat(badParts).containsExactly(1)
        assertThat(PartManifest.parse("garbage")).isNull()

        val tmp = java.io.File.createTempFile("lw-parts", ".bin")
        try {
            tmp.writeBytes(data)
            assertThat(PartManifest.buildFromFile(tmp, partSize = 100_000)).isEqualTo(manifest)
            assertThat(manifest.corruptRangesInFile(tmp)).isEmpty()
            tmp.writeBytes(data.copyOf().also { it[10] = 7 })
            assertThat(manifest.corruptRangesInFile(tmp)).containsExactly(0)
        } finally {
            tmp.delete()
        }
    }

    // 11 — fingerprint dedupe
    @Test
    fun fingerprintMatchesSameRecordingAtDifferentGainAndRejectsDifferentSong() {
        fun mix(x: FloatArray, y: FloatArray) = FloatArray(minOf(x.size, y.size)) { x[it] + y[it] }
        fun scaled(x: FloatArray, f: Float) = FloatArray(x.size) { x[it] * f }
        // Time-varying envelopes: a fingerprint is a loudness contour, so the
        // test signals must actually move (steady tones would all match).
        fun enveloped(freq: Double, envHz: Double, seconds: Double, sr: Int = 44_100): FloatArray {
            val base = sine(freq, seconds, sr)
            return FloatArray(base.size) { i ->
                val t = i.toDouble() / sr
                base[i] * (0.55f + 0.45f * sin(2 * PI * envHz * t).toFloat())
            }
        }
        val a = mix(enveloped(330.0, 0.7, 2.0), scaled(enveloped(554.0, 1.9, 2.0), 0.5f))
        val louder = scaled(a, 1.6f)
        val other = mix(enveloped(196.0, 2.8, 2.0), scaled(enveloped(247.0, 0.4, 2.0), 0.5f))
        val fa = PcmFingerprint.fingerprint(a, 44_100)
        val fl = PcmFingerprint.fingerprint(louder, 44_100)
        val fo = PcmFingerprint.fingerprint(other, 44_100)
        assertThat(PcmFingerprint.isSameRecording(fa, fl)).isTrue()
        assertThat(PcmFingerprint.isSameRecording(fa, fo)).isFalse()
        assertThat(PcmFingerprint.similarity(fa, fa)).isWithin(0.01f).of(1f)
        assertThat(PcmFingerprint.decode(PcmFingerprint.encode(fa))).isEqualTo(fa)
    }

    // 12 + 14 + 15 — download truth / heal / radar
    @Test
    fun storagePlanRefusesLossyIntoFlac() {
        val plan = DownloadTruth.planStorage("MP3", "audio/mpeg", sourceIsLossless = false, requestedExtension = "flac", measuredBitrateKbps = 128, measuredCutoffHz = 16_000)
        assertThat(plan.extension).isEqualTo("mp3")
        assertThat(plan.truthfulLossless).isFalse()
        assertThat(plan.warning).contains("lossy")
        val upsampled = DownloadTruth.planStorage("FLAC", "audio/flac", true, "flac", 900, 16_000)
        assertThat(upsampled.badge).contains("Upsampled")
    }

    @Test
    fun fake320DownloadMeasuredFromSizeAndDuration() {
        // 128 kbps for 3 min = 2.88 MB; claiming 320 would need 7.2 MB.
        assertThat(DownloadTruth.isFake320Download(QualityTiers.MP3_320, fileSizeBytes = 2_880_000, durationMs = 180_000)).isTrue()
        assertThat(DownloadTruth.isFake320Download(QualityTiers.MP3_320, fileSizeBytes = 7_200_000, durationMs = 180_000)).isFalse()
        assertThat(DownloadTruth.measuredKbps(2_880_000, 180_000)).isEqualTo(128)
    }

    @Test
    fun healAndRadarCandidatesSelectCorrectly() {
        val heal = DownloadTruth.healCandidates(
            listOf(
                HealSnapshot("k1", "A", "B", hasTags = true, hasArtwork = true, hasLyrics = true),
                HealSnapshot("k2", "C", "D", hasTags = false, hasArtwork = true, hasLyrics = false),
            )
        )
        assertThat(heal.map { it.trackKey }).containsExactly("k2")
        assertThat(heal[0].needsTags).isTrue()
        assertThat(heal[0].needsLyrics).isTrue()

        val radar = DownloadTruth.radarCandidates(
            listOf(
                RadarSnapshot("k1", "A", "B", durationMs = 200_000, currentFileSizeBytes = 4_000_000, currentTier = QualityTiers.MP3_320),
                RadarSnapshot("k2", "C", "D", durationMs = 200_000, currentFileSizeBytes = 25_000_000, currentTier = QualityTiers.MAX_HI_RES),
            ),
            targetTier = QualityTiers.CD_LOSSLESS,
        )
        assertThat(radar.map { it.trackKey }).containsExactly("k1")
        assertThat(radar[0].estimatedSizeBytes).isEqualTo(25_000_000L)
        assertThat(radar[0].estimatedDeltaBytes).isEqualTo(21_000_000L)
    }

    // 16 — gapless
    @Test
    fun gaplessTrimOpusAndEditListAreSampleExact() {
        val opus = GaplessTrim.opusTrim(totalDecodedSamples = 48_000 * 3, encoderDelaySamples = 312, paddingSamples = 96)
        assertThat(opus.startSample).isEqualTo(312L)
        assertThat(opus.durationSamples).isEqualTo(48_000L * 3 - 408)
        assertThat(opus.durationMs(48_000)).isWithin(0.001).of((48_000L * 3 - 408) * 1000.0 / 48_000)
        val pad = GaplessTrim.opusPaddingFromGranule(totalDecodedSamples = 100_000, encoderDelaySamples = 312, endGranulePosition = 100_000)
        assertThat(pad).isEqualTo(0L)
        val edit = GaplessTrim.mp4EditListTrim(totalMediaSamples = 144_000, editMediaTime = 1_024, editSegmentDurationSamples = 48_000)
        assertThat(edit.startSample).isEqualTo(1_024L)
        assertThat(edit.durationSamples).isEqualTo(48_000L)
        val combined = GaplessTrim.combinedTrim(100_000, encoderDelaySamples = 312, paddingSamples = 100)
        assertThat(combined.durationSamples).isEqualTo(99_588L)
    }

    // 17 — audition
    @Test
    fun auditionComparesOneTierUpAndWordsVerdict() {
        val plan = Audition.plan(QualityTiers.MP3_320)
        assertThat(plan).isNotNull()
        assertThat(plan!!.compareTier).isEqualTo(QualityTiers.CD_LOSSLESS)
        assertThat(plan.dataMultiplier).isWithin(0.2f).of(3.1f)
        assertThat(Audition.verdict(heardDifference = false, plan)).contains("No audible difference")
        assertThat(Audition.verdict(heardDifference = true, plan)).contains("Switch")
        assertThat(Audition.plan(QualityTiers.DOLBY_ATMOS)).isNull()
    }

    // 18 — playlist policy
    @Test
    fun playlistPolicyCapsAndFloorsAndRoundTrips() {
        assertThat(PlaylistQualityPolicy(ceilingTier = QualityTiers.MP3_320).applyTo(QualityTiers.MAX_HI_RES))
            .isEqualTo(QualityTiers.MP3_320)
        assertThat(PlaylistQualityPolicy(hiResOnly = true).applyTo(QualityTiers.MP3_320))
            .isEqualTo(QualityTiers.HI_RES_96)
        val encoded = DownloadTruth.encodePlaylistPolicies(
            mapOf("p1" to PlaylistQualityPolicy(QualityTiers.MP3_320, false), "p2" to PlaylistQualityPolicy(null, true))
        )
        val decoded = DownloadTruth.decodePlaylistPolicies(encoded)
        assertThat(decoded["p1"]?.ceilingTier).isEqualTo(QualityTiers.MP3_320)
        assertThat(decoded["p2"]?.hiResOnly).isTrue()
        assertThat(DownloadTruth.decodePlaylistPolicies("")).isEmpty()
    }
}

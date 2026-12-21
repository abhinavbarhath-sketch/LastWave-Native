package com.lastwave.app.data.quality

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SharpnessEngineTest {

    // #2 — effective bit depth
    @Test
    fun effectiveBitsDetectsPaddedSixteenInTwentyFour() {
        // 16-bit content (multiples of 1/32768) inside a claimed 24-bit file.
        val padded = FloatArray(44_100) { i ->
            (kotlin.math.round(sin(2 * PI * 440.0 * i / 44_100) * 10_000.0) / 32768.0).toFloat()
        }
        assertThat(EffectiveBits.fromFloats(padded)).isEqualTo(16)
        // True 24-bit content uses odd LSBs.
        val deep = FloatArray(44_100) { i ->
            (kotlin.math.round(sin(2 * PI * 440.0 * i / 44_100) * 5_000_000.0) / 8388608.0).toFloat()
        }
        assertThat(EffectiveBits.fromFloats(deep)).isEqualTo(24)
        assertThat(EffectiveBits.fromFloats(FloatArray(1024))).isNull()
    }

    @Test
    fun effectiveBitsFromIntsUsesTrailingZeros() {
        val padded24 = intArrayOf(256, 512, -768, 1024, 0, 256 * 7)
        assertThat(EffectiveBits.fromInts(padded24, 24)).isEqualTo(16)
        val true24 = intArrayOf(255, 512, -1, 1024)
        assertThat(EffectiveBits.fromInts(true24, 24)).isEqualTo(24)
    }

    // #5 — dynamic range
    @Test
    fun dynamicRangeSeparatesCrestAndFloor() {
        // 3 s loud / 3 s quiet, aligned to the 3 s analysis blocks: DR must be large.
        val sr = 44_100
        val samples = FloatArray(sr * 12) { i ->
            val loud = (i / sr) % 6 < 3
            val amp = if (loud) 0.8f else 0.02f
            (amp * sin(2 * PI * 440.0 * i / sr)).toFloat()
        }
        val dr = DynamicRange.analyze(samples, sr)!!
        assertThat(dr.drEstimateDb).isAtLeast(15)
        assertThat(dr.crestDb).isGreaterThan(0.0)
        assertThat(dr.lraDb).isAtLeast(15.0)
    }

    // #3 — master guard
    @Test
    fun masterGuardRejectsDifferentIsrcAndDurationDrift() {
        assertThat(MasterGuard.matches(200_000, 200_500, "USRC10000001", "USRC10000001")).isTrue()
        assertThat(MasterGuard.matches(200_000, 200_500, "USRC10000001", "USRC10000002")).isFalse()
        assertThat(MasterGuard.matches(200_000, 210_000, null, null)).isFalse()
        assertThat(MasterGuard.matches(null, null, null, null)).isTrue()
    }

    // #1 — verification auction
    @Test
    fun auctionPicksMeasuredTrueSourceOverFakeHiRes() {
        val fake = AuctionCandidate(
            sourceName = "FakeHiRes", tier = QualityTiers.MAX_HI_RES,
            claimedBits = 24, claimedRateHz = 192_000, cutoffHz = 16_000, effectiveBits = 16,
        )
        val realCd = AuctionCandidate(
            sourceName = "RealCD", tier = QualityTiers.CD_LOSSLESS,
            claimedBits = 16, claimedRateHz = 44_100, cutoffHz = 20_000, effectiveBits = 16,
        )
        val result = VerificationAuction.run(listOf(fake, realCd))
        assertThat(result.winner?.sourceName).isEqualTo("RealCD")
        assertThat(result.summary).contains("FakeHiRes")
        assertThat(result.ranked.last().reasons.joinToString()).contains("upsampled")
    }

    @Test
    fun auctionPenalisesWrongMaster() {
        val wrong = AuctionCandidate("WrongMaster", QualityTiers.MAX_HI_RES, masterMatch = false)
        val right = AuctionCandidate("Right", QualityTiers.CD_LOSSLESS)
        assertThat(VerificationAuction.run(listOf(wrong, right)).winner?.sourceName).isEqualTo("Right")
    }

    // #4 — lossless lock
    @Test
    fun losslessLockHoldsThenFlagsAmber() {
        assertThat(LosslessLock.decide(false, QualityTiers.MAX_HI_RES, QualityTiers.YOUTUBE)).isEqualTo(LockAction.PLAY)
        assertThat(LosslessLock.decide(true, QualityTiers.MAX_HI_RES, QualityTiers.CD_LOSSLESS)).isEqualTo(LockAction.PLAY)
        assertThat(LosslessLock.decide(true, QualityTiers.MAX_HI_RES, QualityTiers.YOUTUBE)).isEqualTo(LockAction.HOLD_AND_RERESOLVE)
        assertThat(
            LosslessLock.decide(true, QualityTiers.MAX_HI_RES, QualityTiers.YOUTUBE, retriesExhausted = true),
        ).isEqualTo(LockAction.PLAY_AMBER)
        // A request that never asked for lossless is unaffected by the lock.
        assertThat(LosslessLock.decide(true, QualityTiers.YOUTUBE, QualityTiers.YOUTUBE)).isEqualTo(LockAction.PLAY)
    }

    // #6/#9 — integrity ledger
    @Test
    fun integrityLedgerIsPerfectOnlyWhenClean() {
        val clean = IntegrityLedger.evaluate(IntegrityInput())
        assertThat(clean.score).isEqualTo(100)
        assertThat(clean.grade).isEqualTo("A")
        assertThat(clean.penalties).isEmpty()

        val dirty = IntegrityLedger.evaluate(
            IntegrityInput(resampled = true, underruns = 2, lossyFallback = true, checksFailed = 1),
        )
        assertThat(dirty.score).isLessThan(50)
        assertThat(dirty.penalties.joinToString()).contains("sample-rate conversion")
        assertThat(dirty.penalties.joinToString()).contains("underruns x2")
    }

    // #10 — spec sheet
    @Test
    fun specSheetLabelsPaddingAndOmitsUnknowns() {
        val lines = SpecSheet.lines(
            TrackSpecFields(
                codec = "FLAC", claimedBits = 24, claimedRateHz = 192_000,
                effectiveBits = 16, cutoffHz = 16_000, bitrateKbps = 4600,
                drDb = 7, integratedLufs = -8.4f, truePeakDb = 0.3f, replayGainPresent = false,
            ),
        ).toMap()
        assertThat(lines["Effective depth"]).contains("padded")
        assertThat(lines["Container"]).isEqualTo("24-bit / 192 kHz")
        assertThat(lines["Dynamic range"]).isEqualTo("DR7")
        assertThat(lines["True peak"]).isEqualTo("0.3 dBTP")
        assertThat(lines["ReplayGain tags"]).isEqualTo("absent")
        assertThat(SpecSheet.lines(TrackSpecFields())).isEmpty()
    }

    // #14/#15 — sharpness ranking + filters
    @Test
    fun sharpnessRankPrefersHonestCdOverPaddedHiRes() {
        val padded = SharpnessRank.score(QualityTiers.MAX_HI_RES, 16_000, 16, 24, drDb = 6)
        val honest = SharpnessRank.score(QualityTiers.CD_LOSSLESS, 21_000, 16, 16, drDb = 12)
        assertThat(honest).isGreaterThan(padded)
        assertThat(SharpnessRank.isSharp(16_000, 24, 24)).isFalse()
        assertThat(SharpnessRank.isSharp(21_000, 16, 16)).isTrue()
        assertThat(SharpnessRank.isSharp(null, null, 0)).isTrue()
    }

    // #16 — cue sheets
    @Test
    fun cueSheetParsesTracksPregapsAndRanges() {
        val cue = """
            REM GENRE Rock
            PERFORMER "Album Artist"
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                TITLE "First"
                INDEX 01 0:00:00
              TRACK 02 AUDIO
                TITLE "Second"
                INDEX 00 3:20:00
                INDEX 01 3:22:00
        """.trimIndent()
        val tracks = CueSheet.parse(cue)
        assertThat(tracks).hasSize(2)
        assertThat(tracks[0].title).isEqualTo("First")
        assertThat(tracks[0].file).isEqualTo("album.flac")
        assertThat(tracks[1].startMs).isEqualTo(202_000L) // 3*60+22 s
        assertThat(tracks[1].pregapStartMs).isEqualTo(200_000L)
        val ranges = CueSheet.ranges(tracks, totalMs = 300_000)
        assertThat(ranges[0]).isEqualTo(0L to 202_000L)
        assertThat(ranges[1]).isEqualTo(202_000L to 300_000L)
    }

    // #11 — FFT lab
    @Test
    fun fftPeakBandTracksSineFrequency() {
        val sr = 44_100
        val samples = FloatArray(8192) { i -> (0.5 * sin(2 * PI * 1000.0 * i / sr)).toFloat() }
        val bands = FftSpectrum.magnitudesDb(samples, sr)
        assertThat(bands).hasLength(FftSpectrum.BAND_COUNT)
        val peakHz = FftSpectrum.bandCentersHz[FftSpectrum.peakBand(samples, sr)]
        assertThat(peakHz).isWithin(250.0).of(1000.0)
        assertThat(bands.max()).isGreaterThan(-20f)
    }

    // #13 — integrity log + #12 level match
    @Test
    fun ffpLogSortsAndHashes() {
        val log = FfpLog.build(listOf("b.flac" to "AA11", "a.flac" to "BB22"))
        assertThat(log.lines()).containsExactly("LastWave integrity log", "a.flac=bb22", "b.flac=aa11")
        assertThat(FfpLog.sha256Hex("abc".toByteArray())).hasLength(64)
    }

    @Test
    fun levelMatchComputesClampedGain() {
        assertThat(LevelMatch.gainDbToMatch(1.0, 0.5)).isWithin(0.01).of(6.02)
        assertThat(LevelMatch.gainDbToMatch(1.0, 1.0)).isEqualTo(0.0)
        assertThat(LevelMatch.gainDbToMatch(100.0, 0.001)).isEqualTo(12.0)
    }
}

package com.lastwave.app.spatial

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.playback.HeadTrackingMath
import com.lastwave.app.playback.SpatialAudioConfig
import com.lastwave.app.playback.SpatialSafetyPolicy
import com.lastwave.app.sofa.SofaImporter
import org.junit.Test

class Group2SpatialAudioTest {

    @Test
    fun `sofa validator rejects empty and non-hdf5 files with plain-english errors`() {
        assertThat(SofaImporter.validateSofaBytes(ByteArray(0), "test.sofa")).isNotNull()
        assertThat(SofaImporter.validateSofaBytes("not a sofa".encodeToByteArray(), "fake.sofa")).isNotNull()

        val validHeader = byteArrayOf(
            0x89.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(),
            '\r'.code.toByte(), '\n'.code.toByte(), 0x1A.toByte(), '\n'.code.toByte(),
            0x00, 0x01,
        )
        assertThat(SofaImporter.validateSofaBytes(validHeader, "hrtf.sofa")).isNull()
    }

    @Test
    fun `double-spatialization and bit-perfect guards bypass 8D safely`() {
        val enabledCfg = SpatialAudioConfig(enabled = true, bypassOnSystemSpatial = true)
        assertThat(
            SpatialSafetyPolicy.shouldEngageSpatial(enabledCfg, bitPerfectActive = false, systemSpatialActive = false),
        ).isTrue()
        assertThat(
            SpatialSafetyPolicy.shouldEngageSpatial(enabledCfg, bitPerfectActive = true, systemSpatialActive = false),
        ).isFalse()
        assertThat(
            SpatialSafetyPolicy.shouldEngageSpatial(enabledCfg, bitPerfectActive = false, systemSpatialActive = true),
        ).isFalse()
    }

    @Test
    fun `head-tracking yaw smoothing handles 180-degree wraparound without jumps`() {
        val smoothed = HeadTrackingMath.smoothYawDeg(currentYaw = 178f, targetYaw = -178f, damping = 0.5f)
        // Shortest delta across +180/-180 is +4 deg, half is +2 deg -> -180
        assertThat(smoothed).isWithin(0.01f).of(180f)
    }

    @Test
    fun `sub-bass anchor clamps to supported crossover frequencies`() {
        assertThat(SpatialSafetyPolicy.clampBassMonoHz(0)).isEqualTo(0)
        assertThat(SpatialSafetyPolicy.clampBassMonoHz(75)).isEqualTo(80)
        assertThat(SpatialSafetyPolicy.clampBassMonoHz(120)).isEqualTo(120)
        assertThat(SpatialSafetyPolicy.clampBassMonoHz(180)).isEqualTo(150)
    }
}

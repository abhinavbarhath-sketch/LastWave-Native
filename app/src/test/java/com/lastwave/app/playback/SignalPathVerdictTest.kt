package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SignalPathVerdictTest {

    private fun pureUsbInput(): SignalPathInput = SignalPathInput(
        sourceLabel = "FLAC 16/44.1",
        sourceRateHz = 44_100,
        sourceBitDepth = 16,
        isLossless = true,
        appOutputRateHz = 44_100,
        platformMixerRateHz = 48_000,
        dspBypassEnabled = true,
        crossfadeMixing = false,
        speed = 1f,
        appVolume = 1f,
        systemVolume = 15,
        systemVolumeMax = 15,
        systemVolumeFixed = false,
        dac = UsbDacInfo(name = "Test DAC", sampleRatesHz = listOf(44_100, 48_000, 96_000)),
        routedToDac = true,
        routeVerified = true,
        driftPpm = 0.0,
        glitchCount = 0L,
        isPlaying = true,
        usbExclusiveActive = true,
        exclusiveClockMatched = true,
        exclusiveHardwareVolume = false,
        clockFallbackResampled = false,
        parametricEqActive = false,
        spatialStudioActive = false,
    )

    @Test
    fun `pure usb exclusive with zero dsp and unity gain is bit perfect`() {
        val report = evaluateSignalPath(pureUsbInput())
        assertThat(report.bitPerfect).isTrue()
        assertThat(report.activeRoute).isEqualTo(AudioOutputRoute.USB_DIRECT_EXCLUSIVE)
        assertThat(report.activeDspStages).isEmpty()
        assertThat(report.bitPerfectBlocker).isNull()
        assertThat(report.verdictBadge).isEqualTo("BIT-PERFECT")
    }

    @Test
    fun `software volume scaling blocks bit perfect verdict`() {
        val report = evaluateSignalPath(pureUsbInput().copy(appVolume = 0.7f))
        assertThat(report.bitPerfect).isFalse()
        assertThat(report.bitPerfectBlocker).contains("Software volume")
        assertThat(report.verdictBadge).isEqualTo("MODIFIED / DSP ACTIVE")
    }

    @Test
    fun `hardware uac volume keeps bit perfect verdict even if appVolume differs`() {
        val report = evaluateSignalPath(
            pureUsbInput().copy(appVolume = 0.7f, exclusiveHardwareVolume = true),
        )
        assertThat(report.bitPerfect).isTrue()
        assertThat(report.bitPerfectBlocker).isNull()
    }

    @Test
    fun `8d hrtf spatial active blocks bit perfect verdict`() {
        val report = evaluateSignalPath(pureUsbInput().copy(spatialStudioActive = true))
        assertThat(report.bitPerfect).isFalse()
        assertThat(report.bitPerfectBlocker).isEqualTo("8D HRTF active")
        assertThat(report.activeDspStages).contains("8D HRTF Spatial")
    }

    @Test
    fun `parametric eq active blocks bit perfect verdict`() {
        val report = evaluateSignalPath(pureUsbInput().copy(parametricEqActive = true))
        assertThat(report.bitPerfect).isFalse()
        assertThat(report.bitPerfectBlocker).isEqualTo("Parametric EQ active")
    }

    @Test
    fun `dac clock fallback resampling blocks bit perfect verdict`() {
        val report = evaluateSignalPath(
            pureUsbInput().copy(appOutputRateHz = 48_000, clockFallbackResampled = true),
        )
        assertThat(report.bitPerfect).isFalse()
        assertThat(report.bitPerfectBlocker).contains("DAC resampled")
    }
}

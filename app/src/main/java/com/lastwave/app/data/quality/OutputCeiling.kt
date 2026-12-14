package com.lastwave.app.data.quality

enum class OutputKind {
    SBC_BLUETOOTH,
    AAC_BLUETOOTH,
    APTX_BLUETOOTH,
    LDAC_BLUETOOTH,
    USB_DAC,
    WIRED,
    SPEAKER_OR_UNKNOWN,
}

/**
 * What the current output can actually carry (feature 3). The ceiling is a
 * data-saving policy: pulling 24/192 FLAC into a ~320 kbps SBC link wastes
 * roughly 90% of the bytes, because the link re-encodes everything anyway.
 */
data class OutputCeiling(
    val kind: OutputKind,
    /** Highest honest streaming tier for this link (bitrate-based, see [maxBitrateKbps]). */
    val ceilingTier: Int,
    val maxBitrateKbps: Int,
    val sampleRateHz: Int? = null,
    val reason: String,
) {
    /** The tier to actually request: never above what this output can carry. */
    fun cappedTier(requestedTier: Int): Int {
        var tier = QualityTiers.capTo(requestedTier, ceilingTier)
        while (QualityTiers.rank(tier) > QualityTiers.rank(QualityTiers.DATA_SAVER) &&
            QualityTiers.typicalBitrateKbps(tier) > maxBitrateKbps * 3 / 2
        ) {
            tier = QualityTiers.stepDown(tier) ?: break
        }
        return tier
    }
}

object OutputCeilingPolicy {

    fun forKind(kind: OutputKind, sampleRateHz: Int? = null): OutputCeiling = when (kind) {
        OutputKind.SBC_BLUETOOTH -> OutputCeiling(
            kind, QualityTiers.MP3_320, 328, sampleRateHz,
            "Bluetooth SBC carries about 320 kbps — higher quality would only be squeezed down.",
        )
        OutputKind.AAC_BLUETOOTH -> OutputCeiling(
            kind, QualityTiers.MP3_320, 320, sampleRateHz,
            "Bluetooth AAC carries about 320 kbps — higher quality would only be squeezed down.",
        )
        OutputKind.APTX_BLUETOOTH -> OutputCeiling(
            kind, QualityTiers.MP3_320, 576, sampleRateHz,
            "Bluetooth aptX carries a few hundred kbps — CD quality is the honest ceiling.",
        )
        OutputKind.LDAC_BLUETOOTH -> OutputCeiling(
            kind, QualityTiers.CD_LOSSLESS, 990, sampleRateHz,
            "LDAC can carry CD quality — hi-res would still be squeezed, so it is not pulled.",
        )
        OutputKind.USB_DAC, OutputKind.WIRED -> OutputCeiling(
            kind, QualityTiers.MAX_HI_RES, Int.MAX_VALUE, sampleRateHz,
            "Wired/USB output carries everything — full quality, no cap needed.",
        )
        OutputKind.SPEAKER_OR_UNKNOWN -> OutputCeiling(
            kind, QualityTiers.MAX_HI_RES, Int.MAX_VALUE, sampleRateHz,
            "No narrow link detected — your chosen quality is used as-is.",
        )
    }

    /**
     * Bluetooth ceiling from the codec facts `BluetoothCodecHelper` already
     * reports. LDAC at its 330 kbps fallback is an SBC-class link, whatever
     * the codec name says.
     */
    fun forBluetooth(codecName: String?, bitrateLabel: String?, sampleRateHz: Int? = null): OutputCeiling {
        val labelKbps = bitrateLabel?.filter { it.isDigit() }?.toIntOrNull()
        return when (codecName?.uppercase()) {
            "LDAC" -> when {
                labelKbps != null && labelKbps <= 330 -> OutputCeiling(
                    OutputKind.LDAC_BLUETOOTH, QualityTiers.MP3_320, 330, sampleRateHz,
                    "LDAC is in its 330 kbps fallback — hi-res would only be squeezed down.",
                )
                labelKbps != null && labelKbps in 331..700 -> OutputCeiling(
                    OutputKind.LDAC_BLUETOOTH, QualityTiers.MP3_320, labelKbps, sampleRateHz,
                    "LDAC at $labelKbps kbps — high quality is the honest ceiling.",
                )
                else -> forKind(OutputKind.LDAC_BLUETOOTH, sampleRateHz)
            }
            "AAC" -> forKind(OutputKind.AAC_BLUETOOTH, sampleRateHz)
            "APTX", "APTX HD" -> forKind(OutputKind.APTX_BLUETOOTH, sampleRateHz)
            "SBC" -> forKind(OutputKind.SBC_BLUETOOTH, sampleRateHz)
            else -> if (labelKbps != null && labelKbps <= 350) {
                forKind(OutputKind.SBC_BLUETOOTH, sampleRateHz)
            } else {
                forKind(OutputKind.SPEAKER_OR_UNKNOWN, sampleRateHz ?: 48_000)
            }
        }
    }

    /** One-call resolution for the player: USB/wired win over Bluetooth facts. */
    fun resolve(
        isUsbDac: Boolean,
        isWired: Boolean,
        bluetoothCodecName: String?,
        bluetoothBitrateLabel: String?,
        bluetoothSampleRateHz: Int? = null,
        isBluetoothActive: Boolean = false,
    ): OutputCeiling = when {
        isUsbDac -> forKind(OutputKind.USB_DAC)
        isWired -> forKind(OutputKind.WIRED)
        isBluetoothActive -> forBluetooth(bluetoothCodecName, bluetoothBitrateLabel, bluetoothSampleRateHz)
        else -> forKind(OutputKind.SPEAKER_OR_UNKNOWN)
    }
}

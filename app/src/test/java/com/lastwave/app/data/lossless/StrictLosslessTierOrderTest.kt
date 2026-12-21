package com.lastwave.app.data.lossless

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StrictLosslessTierOrderTest {

    @Test
    fun strictLosslessDownloadNeverIncludesLossyTiers() {
        val hiRes = LosslessMusicApi.getLosslessDownloadAttemptOrder(
            preferred = LosslessMusicApi.QUALITY_MAX_HI_RES,
            strictLossless = true,
        )
        assertThat(hiRes).containsExactly(
            LosslessMusicApi.QUALITY_MAX_HI_RES,
            LosslessMusicApi.QUALITY_HI_RES_96,
            LosslessMusicApi.QUALITY_CD_LOSSLESS,
        ).inOrder()

        val cd = LosslessMusicApi.getLosslessDownloadAttemptOrder(
            preferred = LosslessMusicApi.QUALITY_CD_LOSSLESS,
            strictLossless = true,
        )
        assertThat(cd).containsExactly(LosslessMusicApi.QUALITY_CD_LOSSLESS)

        val atmos = LosslessMusicApi.getLosslessDownloadAttemptOrder(
            preferred = LosslessMusicApi.QUALITY_DOLBY_ATMOS,
            strictLossless = true,
        )
        assertThat(atmos).doesNotContain(LosslessMusicApi.QUALITY_MP3_320)
        assertThat(atmos).doesNotContain(LosslessMusicApi.QUALITY_DATA_SAVER)
        assertThat(atmos).doesNotContain(LosslessMusicApi.QUALITY_YOUTUBE)
    }

    @Test
    fun nonStrictDownloadKeepsStandardFallbackOrder() {
        val order = LosslessMusicApi.getLosslessDownloadAttemptOrder(
            preferred = LosslessMusicApi.QUALITY_MAX_HI_RES,
            strictLossless = false,
        )
        assertThat(order).contains(LosslessMusicApi.QUALITY_MP3_320)
    }
}

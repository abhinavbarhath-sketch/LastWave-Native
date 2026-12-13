package com.lastwave.app.data.mornye

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.lossless.LosslessMusicApi
import org.junit.Test

class MornyeEndpointParserTest {

    @Test
    fun tidalQualityMappingMatchesMornyeExtension() {
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_MAX_HI_RES))
            .isEqualTo("HI_RES_LOSSLESS")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_HI_RES_96))
            .isEqualTo("HI_RES_LOSSLESS")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_CD_LOSSLESS))
            .isEqualTo("LOSSLESS")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_MP3_320))
            .isEqualTo("HIGH")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_DATA_SAVER))
            .isEqualTo("LOW")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_DOLBY_ATMOS))
            .isEqualTo("DOLBY_ATMOS")
        assertThat(MornyeEndpointParser.tidalQualityParam(LosslessMusicApi.QUALITY_YOUTUBE)).isNull()
    }

    @Test
    fun qobuzQualityMappingMatchesMornyeExtension() {
        assertThat(MornyeEndpointParser.qobuzQualityParam(LosslessMusicApi.QUALITY_MAX_HI_RES))
            .isEqualTo("hi96")
        assertThat(MornyeEndpointParser.qobuzQualityParam(LosslessMusicApi.QUALITY_HI_RES_96))
            .isEqualTo("hi24")
        assertThat(MornyeEndpointParser.qobuzQualityParam(LosslessMusicApi.QUALITY_CD_LOSSLESS))
            .isEqualTo("flac")
        // Lossy tiers never silently become lossless endpoint downloads.
        assertThat(MornyeEndpointParser.qobuzQualityParam(LosslessMusicApi.QUALITY_MP3_320)).isNull()
        assertThat(MornyeEndpointParser.qobuzQualityParam(LosslessMusicApi.QUALITY_DOLBY_ATMOS)).isNull()
    }

    @Test
    fun parseTidalSearch() {
        val candidates = MornyeEndpointParser.parseTidalSearch(
            """{"items":[{"id":123,"title":"So What","duration":562,"artists":[{"name":"Miles Davis"}],"album":{"title":"Kind of Blue"},"audioQuality":"HI_RES"}]}""",
        )
        assertThat(candidates).hasSize(1)
        val track = candidates[0]
        assertThat(track.provider).isEqualTo(MornyeEndpointProvider.TIDAL)
        assertThat(track.id).isEqualTo("123")
        assertThat(track.title).isEqualTo("So What")
        assertThat(track.artist).isEqualTo("Miles Davis")
        assertThat(track.album).isEqualTo("Kind of Blue")
        assertThat(track.durationMs).isEqualTo(562_000L)
        assertThat(track.bitDepth).isEqualTo(24)
    }

    @Test
    fun parseQobuzSearchWithObjectPerformer() {
        val candidates = MornyeEndpointParser.parseQobuzSearch(
            """{"tracks":{"items":[{"id":456,"title":"Blue in Green","duration":337,"performer":{"name":"Miles Davis"},"album":{"title":"Kind of Blue","artist":{"name":"Miles Davis"}},"maximum_bit_depth":24}]}}""",
        )
        assertThat(candidates).hasSize(1)
        val track = candidates[0]
        assertThat(track.provider).isEqualTo(MornyeEndpointProvider.QOBUZ)
        assertThat(track.id).isEqualTo("456")
        assertThat(track.artist).isEqualTo("Miles Davis")
        assertThat(track.durationMs).isEqualTo(337_000L)
        assertThat(track.bitDepth).isEqualTo(24)
    }

    @Test
    fun parseQobuzSearchWithStringPerformer() {
        val candidates = MornyeEndpointParser.parseQobuzSearch(
            """{"tracks":{"items":[{"id":789,"title":"Freddie Freeloader","duration":588,"performer":"Miles Davis","album":{"title":"Kind of Blue"}}]}}""",
        )
        assertThat(candidates[0].artist).isEqualTo("Miles Davis")
    }

    @Test
    fun parseTidalMirrorDirectArray() {
        val stream = MornyeEndpointParser.parseTidalMirror(
            """[{"OriginalTrackUrl":"https://example.com/track.flac"}]""",
        )
        assertThat(stream?.url).isEqualTo("https://example.com/track.flac")
        assertThat(stream?.isManifest).isFalse()
    }

    @Test
    fun parseTidalMirrorManifestPayload() {
        val stream = MornyeEndpointParser.parseTidalMirror(
            """{"data":{"manifest":"https://example.com/manifest.mpd","bitDepth":24,"sampleRate":192000}}""",
        )
        assertThat(stream?.url).isEqualTo("https://example.com/manifest.mpd")
        assertThat(stream?.isManifest).isTrue()
        assertThat(stream?.bitDepth).isEqualTo(24)
        assertThat(stream?.sampleRateHz).isEqualTo(192000.0)
    }

    @Test
    fun parseTidalMirrorRejectsPreview() {
        val stream = MornyeEndpointParser.parseTidalMirror(
            """{"data":{"assetPresentation":"PREVIEW","manifest":"https://example.com/manifest.mpd"}}""",
        )
        assertThat(stream).isNull()
    }

    @Test
    fun parseQobuzDownloadInfoScalesSampleRate() {
        val stream = MornyeEndpointParser.parseQobuzDownloadInfo(
            """{"download_url":"https://example.com/track.flac","bit_depth":24,"sampling_rate":96}""",
        )
        assertThat(stream?.url).isEqualTo("https://example.com/track.flac")
        assertThat(stream?.bitDepth).isEqualTo(24)
        assertThat(stream?.sampleRateHz).isEqualTo(96000.0)
        assertThat(stream?.isManifest).isFalse()
    }

    @Test
    fun parseQobuzDownloadInfoNestedAndErrors() {
        val nested = MornyeEndpointParser.parseQobuzDownloadInfo(
            """{"data":{"url":"https://example.com/nested.flac"}}""",
        )
        assertThat(nested?.url).isEqualTo("https://example.com/nested.flac")

        assertThat(MornyeEndpointParser.parseQobuzDownloadInfo("""{"error":"not found"}""")).isNull()
        assertThat(MornyeEndpointParser.parseQobuzDownloadInfo("""{"success":false,"message":"nope"}""")).isNull()
        assertThat(MornyeEndpointParser.parseQobuzDownloadInfo("""{}""")).isNull()
    }

    @Test
    fun parseTidalPlaybackInfoWrapsBase64Manifest() {
        val b64 = "QUFBQUFB".repeat(20)
        val stream = MornyeEndpointParser.parseTidalPlaybackInfo(
            """{"assetPresentation":"FULL","audioQuality":"HI_RES","bitDepth":24,"sampleRate":96000,"manifest":{"manifest":"$b64","mimeType":"application/dash+xml"}}""",
        )
        assertThat(stream?.isManifest).isTrue()
        assertThat(stream?.url).startsWith("data:application/dash+xml;base64,QUFB")
        assertThat(stream?.bitDepth).isEqualTo(24)
        assertThat(stream?.sampleRateHz).isEqualTo(96000.0)
    }

    @Test
    fun parseTidalPlaybackInfoRejectsPreviewAndMissingManifest() {
        val b64 = "QUFBQUFB".repeat(20)
        assertThat(
            MornyeEndpointParser.parseTidalPlaybackInfo(
                """{"assetPresentation":"PREVIEW","manifest":{"manifest":"$b64"}}""",
            )
        ).isNull()
        assertThat(MornyeEndpointParser.parseTidalPlaybackInfo("""{"assetPresentation":"FULL"}""")).isNull()
        assertThat(MornyeEndpointParser.parseTidalPlaybackInfo("""{}""")).isNull()
    }
}

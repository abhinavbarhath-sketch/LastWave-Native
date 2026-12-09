package com.lastwave.app.data.download

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.lossless.LosslessMusicApi
import org.junit.Test

class DownloadQualityUpgradeTest {

    private fun track(
        key: String,
        title: String,
        artist: String,
        badge: String,
        isLossless: Boolean,
        bitrateKbps: Int? = null,
        path: String = "/sdcard/Music/LastWave/$artist - $title.flac",
        artworkUrl: String? = null,
    ) = DownloadedTrackEntity(
        trackKey = key,
        title = title,
        artist = artist,
        filePath = path,
        fileSizeBytes = 10_000_000L,
        formatBadge = badge,
        bitrateKbps = bitrateKbps,
        isLossless = isLossless,
        artworkUrl = artworkUrl,
    )

    @Test
    fun qualityRankingOrdersAllTiersMonotonically() {
        val saver = qualityRankForTrack("96 kbps HE-AAC Data Saver", isLossless = false, bitrateKbps = 96, filePath = "a.m4a")
        val yt = qualityRankForTrack("OPUS", isLossless = false, bitrateKbps = 128, filePath = "a.opus")
        val mp3 = qualityRankForTrack("320k MP3", isLossless = false, bitrateKbps = 320, filePath = "a.mp3")
        val cd = qualityRankForTrack("16-BIT / 44.1 kHz FLAC", isLossless = true, filePath = "a.flac")
        val hires96 = qualityRankForTrack("24-BIT / 96 kHz FLAC", isLossless = true, filePath = "a.flac")
        val hires192 = qualityRankForTrack("24-BIT / 192 kHz FLAC", isLossless = true, filePath = "a.flac")
        val atmos = qualityRankForTrack("DOLBY ATMOS", isLossless = false, filePath = "a.m4a")

        assertThat(saver).isLessThan(yt)
        assertThat(yt).isLessThan(mp3)
        assertThat(mp3).isLessThan(cd)
        assertThat(cd).isLessThan(hires96)
        assertThat(hires96).isLessThan(hires192)
        assertThat(hires192).isLessThan(atmos)
    }

    @Test
    fun selectUpgradeCandidatesRespectsScopeAndTargetTier() {
        val lossy = track("k1", "Song 1", "Artist 1", "OPUS", isLossless = false, path = "s1.opus")
        val cd = track("k2", "Song 2", "Artist 2", "16-BIT / 44.1 kHz FLAC", isLossless = true, path = "s2.flac")
        val maxHiRes = track("k3", "Song 3", "Artist 3", "24-BIT / 192 kHz FLAC", isLossless = true, path = "s3.flac")

        assertThat(
            selectUpgradeCandidates(listOf(lossy, cd, maxHiRes), LosslessMusicApi.QUALITY_MAX_HI_RES, nonLosslessOnly = true)
                .map { it.trackKey },
        ).containsExactly("k1")

        assertThat(
            selectUpgradeCandidates(listOf(lossy, cd, maxHiRes), LosslessMusicApi.QUALITY_MAX_HI_RES, nonLosslessOnly = false)
                .map { it.trackKey },
        ).containsExactly("k1", "k2")
    }

    @Test
    fun scanPromotionPrefersLosslessReplacementOverLegacyFile() {
        val legacyM4a = track("k1", "Song", "Artist", "M4A AAC", isLossless = false, path = "/sdcard/Music/LastWave/Artist - Song.m4a")
        assertThat(
            shouldReplaceExistingScanEntry(
                existing = legacyM4a,
                candidateLossless = true,
                candidateSizeBytes = 25_000_000L,
                candidateBitrate = 950,
                candidateFilePath = "/sdcard/Music/LastWave/Artist - Song.flac",
                candidateFormatBadge = "FLAC",
            ),
        ).isTrue()

        assertThat(
            shouldReplaceExistingScanEntry(
                existing = legacyM4a.copy(formatBadge = "FLAC", isLossless = true, filePath = "/sdcard/Music/LastWave/Artist - Song.flac"),
                candidateLossless = false,
                candidateSizeBytes = 5_000_000L,
                candidateBitrate = 128,
                candidateFilePath = "/sdcard/Music/LastWave/Artist - Song.opus",
                candidateFormatBadge = "OPUS",
            ),
        ).isFalse()
    }

    @Test
    fun extractSongIdIgnoresPlainElevenLetterEnglishWords() {
        assertThat(TrackDownloadManager.extractSongId("Sia - Unstoppable")).isNull()
        assertThat(TrackDownloadManager.extractSongId("Foster - Imagination")).isNull()
        assertThat(TrackDownloadManager.extractSongId("Kool - Celebration")).isNull()
        assertThat(TrackDownloadManager.extractSongId("Daft Punk - Harder Better [dQw4w9WgXcQ]")).isEqualTo("dQw4w9WgXcQ")
        assertThat(TrackDownloadManager.extractSongId("Track (dQw4w9WgXcQ)")).isEqualTo("dQw4w9WgXcQ")
    }

    @Test
    fun playlistMatchingResolvesFeaturingAndVideoIdAliases() {
        val flac = track(
            key = "the weeknd_blinding lights",
            title = "Blinding Lights",
            artist = "The Weeknd",
            badge = "FLAC",
            isLossless = true,
            artworkUrl = "https://i.ytimg.com/vi/4NRXx6U8ABQ/hqdefault.jpg",
        )
        val matchedByFeat = findMatchingDownloadedTrack(
            entities = listOf(flac),
            title = "Blinding Lights (Remastered)",
            artist = "The Weeknd feat. Chromatics",
            videoId = null,
        )
        assertThat(matchedByFeat).isEqualTo(flac)

        val matchedById = findMatchingDownloadedTrack(
            entities = listOf(flac),
            title = "Completely Different Localized Title",
            artist = "Another Label",
            videoId = "4NRXx6U8ABQ",
        )
        assertThat(matchedById).isEqualTo(flac)
    }

    @Test
    fun inferArtistAlbumRecoversStructuredFoldersCorrectly() {
        val (artist, album) = inferArtistAlbumFromSubpathSegments(
            listOf("LastWave", "Daft Punk", "Discovery"),
            knownRootDirs = setOf("LastWave"),
        )
        assertThat(artist).isEqualTo("Daft Punk")
        assertThat(album).isEqualTo("Discovery")
    }
}

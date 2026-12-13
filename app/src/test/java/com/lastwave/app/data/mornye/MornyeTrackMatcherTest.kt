package com.lastwave.app.data.mornye

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MornyeTrackMatcherTest {

    private fun matches(
        trackTitle: String = "Blue in Green",
        trackArtist: String = "Miles Davis",
        trackDurationMs: Long? = 337_000L,
        candidateTitle: String = "Blue in Green",
        candidateArtist: String = "Miles Davis",
        candidateDurationMs: Long? = 337_000L,
    ): Boolean = MornyeTrackMatcher.matches(
        trackTitle = trackTitle,
        trackArtist = trackArtist,
        trackDurationMs = trackDurationMs,
        candidateTitle = candidateTitle,
        candidateArtist = candidateArtist,
        candidateDurationMs = candidateDurationMs,
    )

    @Test
    fun exactTitleArtistDurationMatches() {
        assertThat(matches()).isTrue()
    }

    @Test
    fun featuredArtistCandidateMatchesPrimaryArtist() {
        assertThat(matches(candidateArtist = "Miles Davis feat. John Coltrane")).isTrue()
        assertThat(matches(trackArtist = "Miles Davis, John Coltrane")).isTrue()
    }

    @Test
    fun decoratedTitlesAreNormalized() {
        assertThat(matches(trackTitle = "Blue in Green (Official Audio)")).isTrue()
        assertThat(matches(candidateTitle = "Blue in Green (Remastered 2015)")).isTrue()
    }

    @Test
    fun durationVetoBeyondFiveSecondsRejects() {
        // Same title/artist, different recording length: another language
        // version or a radio edit must never cross-match.
        assertThat(matches(candidateDurationMs = 343_000L)).isFalse()
        assertThat(matches(candidateDurationMs = 341_000L)).isTrue()
    }

    @Test
    fun unknownCandidateArtistFallsBackToTitleAndDuration() {
        assertThat(matches(candidateArtist = "")).isTrue()
        assertThat(matches(candidateArtist = "Unknown Artist")).isTrue()
        assertThat(matches(candidateArtist = "", candidateDurationMs = 400_000L)).isFalse()
    }

    @Test
    fun differentArtistOrTitleRejects() {
        assertThat(matches(candidateArtist = "John Coltrane")).isFalse()
        assertThat(matches(candidateTitle = "So What")).isFalse()
    }

    @Test
    fun missingDurationsCompareOnTitleAndArtist() {
        assertThat(matches(trackDurationMs = null, candidateDurationMs = null)).isTrue()
        assertThat(matches(trackDurationMs = null, candidateDurationMs = 999_000L)).isTrue()
    }
}

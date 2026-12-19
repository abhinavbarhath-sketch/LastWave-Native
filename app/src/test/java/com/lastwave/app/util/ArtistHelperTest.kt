package com.lastwave.app.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ArtistHelperTest {
    @Test
    fun `french play counts are not artists`() {
        assertThat(ArtistHelper.isPlayCountOrStat("44 k lectures")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("1,2 M de vues")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("Antenora")).isFalse()
        assertThat(ArtistHelper.isPlayCountOrStat("21 Savage")).isFalse()
    }

    @Test
    fun `localized play counters are not artists`() {
        // pt-BR/Italian rows from the #991 report, plus one per shipped language.
        assertThat(ArtistHelper.isPlayCountOrStat("7,2 Mln riproduzioni • Track 1")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("1,2 millones de reproducciones")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("3,4 Mio. Wiedergaben")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("1,2万回再生")).isTrue()
        assertThat(ArtistHelper.isPlayCountOrStat("조회수 1.2억회")).isTrue()
        // Digit-bearing names stay artists.
        assertThat(ArtistHelper.isPlayCountOrStat("Blink-182")).isFalse()
        assertThat(ArtistHelper.isPlayCountOrStat("6ix9ine")).isFalse()
    }

    @Test
    fun `localized release type labels are not artists`() {
        assertThat(ArtistHelper.isReleaseTypeLabel("Álbum")).isTrue()
        assertThat(ArtistHelper.isReleaseTypeLabel("album")).isTrue()
        assertThat(ArtistHelper.isReleaseTypeLabel("Single")).isTrue()
        assertThat(ArtistHelper.isReleaseTypeLabel("EP")).isTrue()
        // Exact match only: names containing a label word stay names.
        assertThat(ArtistHelper.isReleaseTypeLabel("The Album Leaf")).isFalse()
        assertThat(ArtistHelper.isReleaseTypeLabel("Singles Only")).isFalse()
        assertThat(ArtistHelper.isReleaseTypeLabel("Arijit Singh")).isFalse()
    }

    @Test
    fun `canonical release type maps localized labels to english`() {
        assertThat(ArtistHelper.canonicalReleaseType("Álbum")).isEqualTo("Album")
        assertThat(ArtistHelper.canonicalReleaseType("sencillo")).isEqualTo("Single")
        assertThat(ArtistHelper.canonicalReleaseType("Arijit Singh")).isNull()
        assertThat(ArtistHelper.canonicalReleaseType(null)).isNull()
    }
}

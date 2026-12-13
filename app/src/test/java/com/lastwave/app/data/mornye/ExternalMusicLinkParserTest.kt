package com.lastwave.app.data.mornye

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExternalMusicLinkParserTest {

    @Test
    fun classifyTidalTrackAndAlbum() {
        val track = ExternalMusicLinkParser.classify("https://listen.tidal.com/track/123456789")
        assertThat(track?.source).isEqualTo(ExternalSource.TIDAL)
        assertThat(track?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(track?.id).isEqualTo("123456789")

        val album = ExternalMusicLinkParser.classify("https://tidal.com/browse/album/98765?si=abc")
        assertThat(album?.source).isEqualTo(ExternalSource.TIDAL)
        assertThat(album?.kind).isEqualTo(ExternalKind.ALBUM)
        assertThat(album?.id).isEqualTo("98765")
    }

    @Test
    fun classifyDeezerWithLocalePrefix() {
        val track = ExternalMusicLinkParser.classify("https://www.deezer.com/us/track/3135556")
        assertThat(track?.source).isEqualTo(ExternalSource.DEEZER)
        assertThat(track?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(track?.id).isEqualTo("3135556")

        val album = ExternalMusicLinkParser.classify("https://deezer.com/album/302127")
        assertThat(album?.kind).isEqualTo(ExternalKind.ALBUM)
        assertThat(album?.id).isEqualTo("302127")
    }

    @Test
    fun classifyQobuzHosts() {
        val track = ExternalMusicLinkParser.classify("https://open.qobuz.com/track/123456")
        assertThat(track?.source).isEqualTo(ExternalSource.QOBUZ)
        assertThat(track?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(track?.id).isEqualTo("123456")

        val album = ExternalMusicLinkParser.classify("https://play.qobuz.com/album/654321")
        assertThat(album?.kind).isEqualTo(ExternalKind.ALBUM)
    }

    @Test
    fun classifyAppleAlbumSongAndTrackParam() {
        val album = ExternalMusicLinkParser.classify(
            "https://music.apple.com/us/album/some-album/1441161243",
        )
        assertThat(album?.source).isEqualTo(ExternalSource.APPLE)
        assertThat(album?.kind).isEqualTo(ExternalKind.ALBUM)
        assertThat(album?.id).isEqualTo("1441161243")

        val song = ExternalMusicLinkParser.classify(
            "https://music.apple.com/us/song/some-song/1441161244",
        )
        assertThat(song?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(song?.id).isEqualTo("1441161244")

        val viaParam = ExternalMusicLinkParser.classify(
            "https://music.apple.com/us/album/some-album/1441161243?i=1441161244",
        )
        assertThat(viaParam?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(viaParam?.id).isEqualTo("1441161244")
    }

    @Test
    fun classifyAmazonAlbumTrackAndTrackAsin() {
        val album = ExternalMusicLinkParser.classify("https://music.amazon.com/albums/B001234567")
        assertThat(album?.source).isEqualTo(ExternalSource.AMAZON)
        assertThat(album?.kind).isEqualTo(ExternalKind.ALBUM)
        assertThat(album?.id).isEqualTo("b001234567")

        val track = ExternalMusicLinkParser.classify(
            "https://music.amazon.co.uk/albums/B001234567/tracks/B009876543",
        )
        assertThat(track?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(track?.id).isEqualTo("b009876543")

        val trackParam = ExternalMusicLinkParser.classify(
            "https://music.amazon.com/albums/B001234567?trackAsin=B009876543",
        )
        assertThat(trackParam?.kind).isEqualTo(ExternalKind.TRACK)
        assertThat(trackParam?.id).isEqualTo("B009876543")
    }

    @Test
    fun classifyRejectsNonMornyeHosts() {
        assertThat(ExternalMusicLinkParser.classify("https://music.youtube.com/watch?v=dQw4w9WgXcQ")).isNull()
        assertThat(ExternalMusicLinkParser.classify("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC")).isNull()
        assertThat(ExternalMusicLinkParser.classify("not a url")).isNull()
        assertThat(ExternalMusicLinkParser.classify("https://example.com/track/123")).isNull()
    }

    @Test
    fun parseDeezerTrack() {
        val meta = ExternalMusicLinkParser.parseDeezerTrack(
            """{"title":"Blue in Green","duration":337,"artist":{"name":"Miles Davis"},"album":{"title":"Kind of Blue","cover_xl":"https://img/cover.jpg"}}""",
        )
        assertThat(meta?.title).isEqualTo("Blue in Green")
        assertThat(meta?.artist).isEqualTo("Miles Davis")
        assertThat(meta?.album).isEqualTo("Kind of Blue")
        assertThat(meta?.durationMs).isEqualTo(337_000L)
        assertThat(meta?.artworkUrl).isEqualTo("https://img/cover.jpg")
    }

    @Test
    fun parseDeezerAlbumFillsArtistAndArtwork() {
        val album = ExternalMusicLinkParser.parseDeezerAlbum(
            """{"title":"Kind of Blue","cover_big":"https://img/big.jpg","artist":{"name":"Miles Davis"},"tracks":{"data":[{"title":"So What","duration":562},{"title":"Freddie Freeloader","duration":588,"artist":{"name":"Miles Davis Quintet"}}]}}""",
        )
        assertThat(album?.title).isEqualTo("Kind of Blue")
        assertThat(album?.artist).isEqualTo("Miles Davis")
        assertThat(album?.tracks).hasSize(2)
        assertThat(album?.tracks?.get(0)?.artist).isEqualTo("Miles Davis")
        assertThat(album?.tracks?.get(0)?.album).isEqualTo("Kind of Blue")
        assertThat(album?.tracks?.get(0)?.artworkUrl).isEqualTo("https://img/big.jpg")
        assertThat(album?.tracks?.get(1)?.artist).isEqualTo("Miles Davis Quintet")
    }

    @Test
    fun parseTidalTrackBuildsCoverUrlFromUuidGroups() {
        val meta = ExternalMusicLinkParser.parseTidalTrack(
            """{"title":"So What","duration":562,"artists":[{"name":"Miles Davis"}],"album":{"title":"Kind of Blue","cover":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"}}""",
        )
        assertThat(meta?.title).isEqualTo("So What")
        assertThat(meta?.artist).isEqualTo("Miles Davis")
        assertThat(meta?.durationMs).isEqualTo(562_000L)
        assertThat(meta?.artworkUrl).isEqualTo(
            "https://resources.tidal.com/images/aaaaaaaa/bbbb/cccc/640x640.jpg",
        )
    }

    @Test
    fun parseAppleAlbumSortsByDiscAndTrackAndUpscalesArtwork() {
        val album = ExternalMusicLinkParser.parseAppleAlbum(
            """{"results":[
              {"wrapperType":"collection","collectionName":"Kind of Blue","artistName":"Miles Davis","artworkUrl100":"https://img/100x100bb.jpg"},
              {"wrapperType":"track","trackName":"Freddie Freeloader","artistName":"Miles Davis","collectionName":"Kind of Blue","trackTimeMillis":588000,"discNumber":1,"trackNumber":2,"artworkUrl100":"https://img/100x100bb.jpg"},
              {"wrapperType":"track","trackName":"So What","artistName":"Miles Davis","collectionName":"Kind of Blue","trackTimeMillis":562000,"discNumber":1,"trackNumber":1,"artworkUrl100":"https://img/100x100bb.jpg"}
            ]}""",
        )
        assertThat(album?.title).isEqualTo("Kind of Blue")
        assertThat(album?.artworkUrl).isEqualTo("https://img/600x600bb.jpg")
        assertThat(album?.tracks?.map { it.title }).containsExactly("So What", "Freddie Freeloader").inOrder()
        assertThat(album?.tracks?.first()?.durationMs).isEqualTo(562_000L)
    }

    @Test
    fun parseOpenGraphSplitsTitleAndArtist() {
        val byArtist = ExternalMusicLinkParser.parseOpenGraph(
            """<meta property="og:title" content="Blue in Green by Miles Davis | Qobuz">""" +
                """<meta property="og:image" content="https://img/cover.jpg">""",
        )
        assertThat(byArtist?.title).isEqualTo("Blue in Green")
        assertThat(byArtist?.artist).isEqualTo("Miles Davis")
        assertThat(byArtist?.artworkUrl).isEqualTo("https://img/cover.jpg")

        val dash = ExternalMusicLinkParser.parseOpenGraph(
            """<meta content="So What - Miles Davis" property="og:title">""",
        )
        assertThat(dash?.title).isEqualTo("So What")
        assertThat(dash?.artist).isEqualTo("Miles Davis")
    }

    @Test
    fun parseOpenGraphDecodesEntities() {
        val meta = ExternalMusicLinkParser.parseOpenGraph(
            """<meta property="og:title" content="Tom &amp; Jerry &quot;Theme&quot;">""",
        )
        assertThat(meta?.title).isEqualTo("Tom & Jerry \"Theme\"")
    }
}

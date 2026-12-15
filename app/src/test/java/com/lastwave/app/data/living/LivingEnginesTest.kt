package com.lastwave.app.data.living

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.local.db.RelatedGraphEdgeEntity
import com.lastwave.app.data.otherworldly.engine.ListenEvent
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.playlist.SavedPlaylist
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LivingEnginesTest {

    // ─── World A — Interfaces that are alive ─────────────────────────────────

    @Test
    fun `breathing math rests at zero when paused and follows rhythm + 0_1Hz when playing`() {
        assertThat(BreathingMath.pulse(timeSeconds = 5f, rhythmLevel = 0.8f, isPlaying = false)).isEqualTo(0f)
        val p0 = BreathingMath.pulse(timeSeconds = 0f, rhythmLevel = 0f, isPlaying = true, beatLocked = false)
        val pPeak = BreathingMath.pulse(timeSeconds = 5f, rhythmLevel = 0f, isPlaying = true, beatLocked = false)
        assertThat(p0).isWithin(0.01f).of(0f)
        assertThat(pPeak).isWithin(0.01f).of(1f)

        val locked = BreathingMath.pulse(timeSeconds = 5f, rhythmLevel = 0.9f, isPlaying = true, beatLocked = true)
        assertThat(locked).isGreaterThan(0.8f)
        assertThat(BreathingMath.spacingScale(locked)).isGreaterThan(1f)
        assertThat(BreathingMath.spacingScale(0.1f)).isLessThan(1f)
        assertThat(BreathingMath.blurScale(1f)).isGreaterThan(BreathingMath.blurScale(0f))
    }

    @Test
    fun `acoustic glass shifts from frosted quiet verse to rippling liquid chorus`() {
        val paused = AcousticGlassMath.modulate(bass = 0.9f, mid = 0.8f, high = 0.7f, isPlaying = false)
        assertThat(paused.refractionMultiplier).isEqualTo(1f)
        assertThat(paused.chromaticAberration).isFalse()

        val quiet = AcousticGlassMath.modulate(bass = 0.08f, mid = 0.1f, high = 0.05f, isPlaying = true)
        val chorus = AcousticGlassMath.modulate(bass = 0.88f, mid = 0.75f, high = 0.6f, isPlaying = true, timeSeconds = 1.2f)
        assertThat(quiet.blurScale).isGreaterThan(chorus.blurScale)
        assertThat(chorus.refractionMultiplier).isGreaterThan(quiet.refractionMultiplier)
        assertThat(chorus.chromaticAberration).isTrue()
        assertThat(quiet.chromaticAberration).isFalse()
    }

    @Test
    fun `gravity shelves applies deadband and scales parallax by depth`() {
        val dead = GravityTiltMath.transform(normX = 0.01f, normY = -0.02f, depth = 1.5f)
        assertThat(dead.rotationXDeg).isEqualTo(0f)
        assertThat(dead.rotationYDeg).isEqualTo(0f)

        val near = GravityTiltMath.transform(normX = 0.7f, normY = -0.5f, depth = 1.6f)
        val far = GravityTiltMath.transform(normX = 0.7f, normY = -0.5f, depth = 0.5f)
        assertThat(near.layerOffsetX).isGreaterThan(far.layerOffsetX)
        assertThat(near.rotationXDeg).isGreaterThan(0f)
        assertThat(near.rotationYDeg).isGreaterThan(0f)
    }

    @Test
    fun `singing typography modulates weight width and slant with vocal energy`() {
        val rest = SingingTypeMath.axesFor(vocalEnergy = 0.9f, syllableProgress = 0.5f, isActive = false, baseWeight = 600)
        assertThat(rest.weight).isEqualTo(600)
        assertThat(rest.slant).isEqualTo(0f)
        assertThat(rest.scaleBoost).isEqualTo(1f)

        val peak = SingingTypeMath.axesFor(vocalEnergy = 0.9f, syllableProgress = 0.5f, isActive = true, baseWeight = 700)
        assertThat(peak.weight).isGreaterThan(800)
        assertThat(peak.width).isGreaterThan(105f)
        assertThat(peak.slant).isLessThan(-4f)
        assertThat(peak.scaleBoost).isGreaterThan(1.02f)
    }

    @Test
    fun `glitch cut slices trigger mid-transition and automix wipe completes 360 deg`() {
        assertThat(GlitchCutMath.slices(seed = 42, progress = 0f)).isEmpty()
        assertThat(GlitchCutMath.slices(seed = 42, progress = 1f)).isEmpty()
        val active = GlitchCutMath.slices(seed = 42, progress = 0.35f, sliceCount = 8)
        assertThat(active).hasSize(8)
        assertThat(active.any { it.rgbSplitPx > 0f }).isTrue()
        assertThat(GlitchCutMath.automixWipeDegrees(0.5f)).isWithin(0.01f).of(180f)
        assertThat(GlitchCutMath.automixWipeDegrees(1.5f)).isWithin(0.01f).of(360f)
    }

    // ─── World B — Generative appearance ─────────────────────────────────────

    @Test
    fun `era worlds classify metadata and handle extreme hashes safely`() {
        assertThat(EraWorldEngine.classify("1984 Synthwave Night").kind).isEqualTo(EraWorldKind.EIGHTIES_NEON)
        assertThat(EraWorldEngine.classify("Rain & Heartbreak").kind).isEqualTo(EraWorldKind.RAIN_ON_GLASS)
        assertThat(EraWorldEngine.classify("Beast Gym Cardio").kind).isEqualTo(EraWorldKind.KINETIC_SUN)
        assertThat(EraWorldEngine.classify("Vinyl 70s Jazz Session").kind).isEqualTo(EraWorldKind.GOLDEN_ARCHIVE)
        assertThat(EraWorldEngine.classify("3am Lofi Study").kind).isEqualTo(EraWorldKind.NOCTURNE_AURORA)
        // Hash edge case: string whose hashCode() == Int.MIN_VALUE must never throw negative modulo
        val safe = EraWorldEngine.classify("polygenelubricants")
        assertThat(safe.primaryHue).isAtLeast(0f)
    }

    @Test
    fun `living themes transition through dawn noon dusk night and sleep candle`() {
        assertThat(LivingThemeEngine.phaseFor(hourOfDay = 6, sleepDescentActive = false)).isEqualTo(LivingThemePhase.DAWN_PAPER)
        assertThat(LivingThemeEngine.phaseFor(hourOfDay = 13, sleepDescentActive = false)).isEqualTo(LivingThemePhase.NOON_VIVID)
        assertThat(LivingThemeEngine.phaseFor(hourOfDay = 18, sleepDescentActive = false)).isEqualTo(LivingThemePhase.DUSK_AMBER)
        assertThat(LivingThemeEngine.phaseFor(hourOfDay = 23, sleepDescentActive = false)).isEqualTo(LivingThemePhase.NIGHT_GLASS)
        assertThat(LivingThemeEngine.phaseFor(hourOfDay = 12, sleepDescentActive = true)).isEqualTo(LivingThemePhase.CANDLE_SLEEP)
        assertThat(LivingThemeEngine.blendHex("#000000", "#FFFFFF", 0.5f)).isEqualTo("#808080")
    }

    @Test
    fun `theme alchemy codec roundtrips names hexes and builds 21x21 QR finder squares`() {
        val encoded = ThemeAlchemyCodec.encode(name = "Velvet:Midnight", hex = " #3A7BFF ")
        val decoded = ThemeAlchemyCodec.decode(encoded)
        assertThat(decoded).isNotNull()
        assertThat(decoded!!.hex).isEqualTo("#3A7BFF")
        assertThat(decoded.name).isEqualTo("Velvet Midnight")
        assertThat(ThemeAlchemyCodec.decode("BADCODE:#112233")).isNull()

        val qr = ThemeAlchemyCodec.matrix(encoded)
        assertThat(qr.size).isEqualTo(21)
        assertThat(qr[0].size).isEqualTo(21)
        // Top-left 7x7 finder outer ring and 3x3 center
        assertThat(qr[0][0]).isTrue()
        assertThat(qr[1][1]).isFalse()
        assertThat(qr[3][3]).isTrue()
        // Top-right and bottom-left finders
        assertThat(qr[0][20]).isTrue()
        assertThat(qr[20][0]).isTrue()
    }

    @Test
    fun `seasonal skin resolves calendar seasons December confetti and overrides`() {
        assertThat(SeasonalSkinEngine.resolve("off", 12, 25)).isNull()
        assertThat(SeasonalSkinEngine.resolve("monsoon", 1, 5)).isEqualTo(SeasonKind.MONSOON_STREAKS)
        assertThat(SeasonalSkinEngine.resolve("auto", 12, 20)).isEqualTo(SeasonKind.FESTIVAL_CONFETTI)
        assertThat(SeasonalSkinEngine.resolve("auto", 12, 10)).isEqualTo(SeasonKind.WINTER_FROST)
        assertThat(SeasonalSkinEngine.resolve("auto", 7, 15)).isEqualTo(SeasonKind.MONSOON_STREAKS)
        assertThat(SeasonalSkinEngine.resolve("auto", 4, 2)).isEqualTo(SeasonKind.SPRING_BLOOM)
        assertThat(SeasonalSkinEngine.resolve("auto", 10, 12)).isEqualTo(SeasonKind.AUTUMN_EMBER)
    }

    @Test
    fun `player hardware resolves era decks and VU needle curve`() {
        assertThat(PlayerHardwareEngine.resolve("auto", "70s Soul Favorites", "Track", null))
            .isEqualTo(PlayerHardwareSkin.SEVENTIES_RECEIVER)
        assertThat(PlayerHardwareEngine.resolve("auto", "Mix", "Track", "90s Boombox Anthems"))
            .isEqualTo(PlayerHardwareSkin.NINETIES_BOOMBOX)
        assertThat(PlayerHardwareEngine.resolve("auto", "80s Synth", "Walkman", null))
            .isEqualTo(PlayerHardwareSkin.BRUSHED_WALKMAN)
        assertThat(PlayerHardwareEngine.resolve("off", "70s", "Vinyl", null))
            .isEqualTo(PlayerHardwareSkin.NONE)
        assertThat(PlayerHardwareEngine.vuNeedleFraction(0.25f)).isWithin(0.001f).of(0.5f)
    }

    // ─── World C — Spatial & dimensional ─────────────────────────────────────

    @Test
    fun `cover wall handles columns safely including negative wrap`() {
        assertThat(CoverWallMath.parallaxSpeedForColumn(0)).isGreaterThan(CoverWallMath.parallaxSpeedForColumn(2))
        assertThat(CoverWallMath.parallaxSpeedForColumn(-1)).isEqualTo(CoverWallMath.parallaxSpeedForColumn(2))
        assertThat(CoverWallMath.scaleForColumn(1, pullProgress = 1f)).isGreaterThan(CoverWallMath.scaleForColumn(1, 0f))
    }

    @Test
    fun `constellation engine builds stars ranked by plays and links shared playlists`() {
        val stats = listOf(
            TrackStat("a|1", "A1", "Alpha", playCount = 20, totalPlayTimeMs = 1000, lastPlayedAtMs = 100),
            TrackStat("b|1", "B1", "Beta", playCount = 5, totalPlayTimeMs = 500, lastPlayedAtMs = 90),
        )
        val sky = ConstellationEngine.buildSky(
            stats = stats,
            intensities = mapOf("a|1" to 0.9f, "b|1" to 0.4f),
            playlistArtistGroups = listOf("Favorites" to listOf("Alpha", "Beta")),
        )
        assertThat(sky.stars).hasSize(2)
        assertThat(sky.stars[0].artist).isEqualTo("Alpha")
        assertThat(sky.stars[0].magnitude).isEqualTo(1f)
        assertThat(sky.links).hasSize(1)
        assertThat(sky.links[0].playlistTitle).isEqualTo("Favorites")
    }

    @Test
    fun `pocket universe orb resolves four cardinal commands outside activation radius`() {
        assertThat(PocketUniverseMath.resolveCommand(10f, 10f, activationRadiusPx = 60f)).isNull()
        assertThat(PocketUniverseMath.resolveCommand(0f, -120f, 60f)).isEqualTo(PocketCommand.LIKE)
        assertThat(PocketUniverseMath.resolveCommand(120f, 0f, 60f)).isEqualTo(PocketCommand.QUEUE)
        assertThat(PocketUniverseMath.resolveCommand(0f, 120f, 60f)).isEqualTo(PocketCommand.SLEEP)
        assertThat(PocketUniverseMath.resolveCommand(-120f, 0f, 60f)).isEqualTo(PocketCommand.CAST)
    }

    // ─── World D — Hyper-management ──────────────────────────────────────────

    @Test
    fun `gravity playlist builder steps attraction and selects cluster inside lasso`() {
        val stats = listOf(
            TrackStat("t1|a", "One", "SameArtist", playCount = 10, totalPlayTimeMs = 100, lastPlayedAtMs = 1),
            TrackStat("t2|a", "Two", "SameArtist", playCount = 8, totalPlayTimeMs = 100, lastPlayedAtMs = 1),
            TrackStat("t3|b", "Three", "OtherArtist", playCount = 3, totalPlayTimeMs = 100, lastPlayedAtMs = 1),
        )
        val nodes = GravityClusterEngine.seedNodes(stats, mapOf("t1|a" to TasteFeatures("t1|a", 0.5f, 0.5f, 0.9f, 0f, 100)))
        val initialX = nodes[0].x
        repeat(10) { GravityClusterEngine.step(nodes) }
        assertThat(nodes[0].x).isNotEqualTo(initialX)

        val unitSquare = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        assertThat(GravityClusterEngine.selectInsideLasso(nodes, unitSquare)).hasSize(3)
        val tinyCorner = listOf(0f to 0f, 0.02f to 0f, 0.02f to 0.02f, 0f to 0.02f)
        assertThat(GravityClusterEngine.selectInsideLasso(nodes, tinyCorner)).isEmpty()
    }

    @Test
    fun `playlist graph engine detects shared tracks related edges merge and split`() {
        val tShared = GeneratedTrack(name = "Shared Song", artist = "Artist", url = "vidA")
        val tOnlyA = GeneratedTrack(name = "Only A", artist = "Artist", url = "vidB")
        val tOnlyB = GeneratedTrack(name = "Only B", artist = "Artist", url = "vidC")
        val plA = SavedPlaylist(1L, "Mix A", "", "custom", listOf(tShared, tOnlyA), 100L)
        val plB = SavedPlaylist(2L, "Mix B", "", "custom", listOf(tShared, tOnlyB), 200L)
        val edge = RelatedGraphEdgeEntity("vidB", "vidC", firstSeenAtMillis = 1L, lastSeenAtMillis = 2L)

        val (nodes, edges) = PlaylistGraphEngine.buildGraph(listOf(plA, plB), listOf(edge))
        assertThat(nodes).hasSize(2)
        assertThat(edges).hasSize(1)
        assertThat(edges[0].sharedCount).isEqualTo(1)
        assertThat(edges[0].relatedStrength).isEqualTo(1)
        assertThat(PlaylistGraphEngine.mergeUniqueTracks(plA, plB)).hasSize(3)
        assertThat(PlaylistGraphEngine.splitSharedTracks(plA, plB)).hasSize(1)
    }

    @Test
    fun `energy ribbon detects sharp energy dip and recommends smoothing index`() {
        val tracks = listOf("High1" to "A", "Drop" to "B", "High2" to "C")
        val features = mapOf(
            "high1|a" to TasteFeatures("high1|a", 0.8f, 0.8f, 0.9f, 0f, 100),
            "drop|b" to TasteFeatures("drop|b", 0.3f, 0.5f, 0.2f, 0f, 100),
            "high2|c" to TasteFeatures("high2|c", 0.8f, 0.8f, 0.85f, 0f, 100),
        )
        val points = EnergyRibbonEngine.analyze(tracks, features)
        assertThat(points[1].isDip).isTrue()
        assertThat(EnergyRibbonEngine.bestSmoothingInsertionIndex(points)).isEqualTo(1)
    }

    @Test
    fun `crystal collection derives facets elongation and hue from playlist`() {
        val pl = SavedPlaylist(
            id = 5L,
            title = "Workout Hyper Mix",
            subtitle = "",
            mode = "custom",
            tracks = List(18) { i -> GeneratedTrack("Track $i", "Artist") },
            createdAtMillis = 1L,
        )
        val spec = CrystalCollectionEngine.specFor(pl, emptyMap())
        assertThat(spec.facetCount).isEqualTo(8)
        assertThat(spec.vertices).hasSize(8)
        assertThat(spec.moodLabel).isEqualTo(EraWorldKind.KINETIC_SUN.label)
    }

    @Test
    fun `janitor audit catches duplicates broken tags and orphan downloads`() {
        val dl1 = DownloadedTrackEntity(id = 1, title = "Song", artist = "Band", album = "LP", filePath = "/ok1.flac", fileSizeBytes = 20_000_000)
        val dlDup = DownloadedTrackEntity(id = 2, title = "Song", artist = "Band", album = "LP", filePath = "/ok2.m4a", fileSizeBytes = 5_000_000)
        val dlBroken = DownloadedTrackEntity(id = 3, title = "Track", artist = "Unknown Artist", album = "", filePath = "/ok3.mp3", fileSizeBytes = 4_000_000)
        val dlOrphan = DownloadedTrackEntity(id = 4, title = "Missing", artist = "Artist", album = "LP", filePath = "/gone.opus", fileSizeBytes = 1000)
        val pl = SavedPlaylist(1L, "Dupes", "", "custom", listOf(GeneratedTrack("X", "Y"), GeneratedTrack("X", "Y")), 1L)

        val report = JanitorAuditEngine.audit(
            downloads = listOf(dl1, dlDup, dlBroken, dlOrphan),
            playlists = listOf(pl),
            fileExists = { it.id != 4L },
        )
        assertThat(report.duplicateDownloads).containsExactly(dlDup)
        assertThat(report.duplicatePlaylistTracks[1L]).isEqualTo(1)
        assertThat(report.brokenTagDownloads).containsExactly(dlBroken)
        assertThat(report.orphanDownloads).containsExactly(dlOrphan)
        assertThat(report.totalIssues).isEqualTo(4)
        assertThat(JanitorAuditEngine.deduplicateTracks(pl.tracks)).hasSize(1)
    }

    @Test
    fun `download aquarium assigns species by codec and calculates waterline`() {
        val flac = DownloadedTrackEntity(title = "HiRes", artist = "A", filePath = "/a.flac", formatBadge = "FLAC", fileSizeBytes = 500_000_000L)
        val opus = DownloadedTrackEntity(title = "Web", artist = "B", filePath = "/b.opus", formatBadge = "OPUS", fileSizeBytes = 10_000_000L)
        val tank = AquariumEngine.buildTank(listOf(flac, opus), budgetBytes = 1_000_000_000L, fileHealthy = { it.title == "HiRes" })
        assertThat(tank.fish[0].species).isEqualTo(AquariumSpecies.KOI_FLAC)
        assertThat(tank.fish[0].healthy).isTrue()
        assertThat(tank.fish[1].species).isEqualTo(AquariumSpecies.DART_OPUS)
        assertThat(tank.fish[1].healthy).isFalse()
        assertThat(tank.waterlineFraction).isWithin(0.02f).of(0.51f)
    }

    @Test
    fun `time river groups library by earliest event year and supports re-dating`() {
        val cal2020 = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { set(2020, Calendar.JUNE, 1, 12, 0) }.timeInMillis
        val cal2024 = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { set(2024, Calendar.JUNE, 1, 12, 0) }.timeInMillis
        val stats = listOf(
            TrackStat("a|x", "A", "X", playCount = 3, totalPlayTimeMs = 300, lastPlayedAtMs = cal2024),
            TrackStat("b|y", "B", "Y", playCount = 7, totalPlayTimeMs = 700, lastPlayedAtMs = cal2024),
        )
        val events = listOf(ListenEvent("a|x", "A", "X", atMs = cal2020))
        val buckets = TimeRiverEngine.buildBuckets(stats, events, emptyMap(), reDatedYears = mapOf("b|y" to 2018))
        assertThat(buckets.map { it.year }).containsExactly(2018, 2020).inOrder()
    }

    @Test
    fun `radial archivist resolves all five petals outside deadzone`() {
        assertThat(RadialArchivistEngine.sectorFor(5f, 5f, deadzonePx = 28f)).isNull()
        assertThat(RadialArchivistEngine.sectorFor(0f, -80f)).isEqualTo(ArchivistDestination.PERSON)
        assertThat(RadialArchivistEngine.sectorFor(80f, -25f)).isEqualTo(ArchivistDestination.PLACE)
        assertThat(RadialArchivistEngine.sectorFor(45f, 70f)).isEqualTo(ArchivistDestination.MOOD)
        assertThat(RadialArchivistEngine.sectorFor(-45f, 70f)).isEqualTo(ArchivistDestination.PLAYLIST)
        assertThat(RadialArchivistEngine.sectorFor(-80f, -25f)).isEqualTo(ArchivistDestination.VAULT)
    }

    // ─── World E — Ritual & delight ──────────────────────────────────────────

    @Test
    fun `particle grammar spawns bursts integrates physics and retires expired particles`() {
        val burst = ParticleGrammarEngine.spawnBurst(
            kind = ParticleKind.HEART_BURST,
            originX = 100f,
            originY = 200f,
            primaryArgb = 0xFFFF0000.toInt(),
            secondaryArgb = 0xFFFFFFFF.toInt(),
            seed = 99L,
        ).toMutableList()
        assertThat(burst).hasSize(14)
        ParticleGrammarEngine.step(burst, 0.04f)
        assertThat(burst.all { it.ageSec > 0f }).isTrue()
        repeat(60) { ParticleGrammarEngine.step(burst, 0.05f) }
        assertThat(burst).isEmpty()
    }

    @Test
    fun `vault door requires matching time window including midnight wrap and geofence proximity`() {
        val open = VaultDoorEngine.evaluate(dialHour = 19, targetStartHour = 17, targetEndHour = 21, distanceMeters = 45f, radiusMeters = 120f)
        assertThat(open.canSwingOpen).isTrue()
        assertThat(open.dialAlignment).isEqualTo(1f)

        val wrappedNight = VaultDoorEngine.evaluate(dialHour = 2, targetStartHour = 22, targetEndHour = 4, distanceMeters = 20f, radiusMeters = 100f)
        assertThat(wrappedNight.canSwingOpen).isTrue()

        val tooFar = VaultDoorEngine.evaluate(dialHour = 19, targetStartHour = 17, targetEndHour = 21, distanceMeters = 500f, radiusMeters = 120f)
        assertThat(tooFar.timeReady).isTrue()
        assertThat(tooFar.locationReady).isFalse()
        assertThat(tooFar.canSwingOpen).isFalse()
    }

    @Test
    fun `vinyl ritual formats true audio specs and lowers tonearm during playback`() {
        assertThat(VinylRitualEngine.formatSpecLabel("flac", 24, 96.0, null)).isEqualTo("FLAC · 24-bit · 96 kHz")
        assertThat(VinylRitualEngine.formatSpecLabel("aac", null, null, 256)).isEqualTo("AAC · 256 kbps")
        assertThat(VinylRitualEngine.tonearmAngleDeg(isPlaying = false, progressFraction = 0.5f)).isEqualTo(-26f)
        assertThat(VinylRitualEngine.tonearmAngleDeg(isPlaying = true, progressFraction = 0f)).isEqualTo(4f)
        assertThat(VinylRitualEngine.tonearmAngleDeg(isPlaying = true, progressFraction = 1f)).isEqualTo(19f)
    }

    @Test
    fun `fermentation cellar ages tracks into fresh cellar and vintage tiers`() {
        val dayMs = 86_400_000L
        val now = 200L * dayMs
        val stats = listOf(
            TrackStat("fresh|1", "Fresh", "A", playCount = 2, totalPlayTimeMs = 100, lastPlayedAtMs = now - 2 * dayMs),
            TrackStat("cellar|1", "Cellar", "A", playCount = 6, totalPlayTimeMs = 600, lastPlayedAtMs = now - 20 * dayMs),
            TrackStat("vintage|1", "Vintage", "A", playCount = 25, totalPlayTimeMs = 2500, lastPlayedAtMs = now - 90 * dayMs),
        )
        val features = mapOf(
            "fresh|1" to TasteFeatures("fresh|1", 0.1f, 0.9f, 0.5f, 0f, 100),
            "cellar|1" to TasteFeatures("cellar|1", 0.4f, 0.5f, 0.6f, 0f, 100),
            "vintage|1" to TasteFeatures("vintage|1", 0.85f, 0.1f, 0.7f, 0f, 100),
        )
        val bottles = FermentationEngine.classify(stats, features, now)
        assertThat(bottles.map { it.tier }).containsExactly(CellarTier.FRESH, CellarTier.CELLAR, CellarTier.VINTAGE).inOrder()
    }

    // ─── Artwork & Appearance Suite ──────────────────────────────────────────

    @Test
    fun `cover palette math builds cohesive 4-tone swatches and mood filters`() {
        val seed = CoverPaletteMath.fallbackSeedHex("Midnight City", "M83")
        assertThat(seed).startsWith("#")
        assertThat(seed).hasLength(7)

        val palette = CoverPaletteMath.buildFromSeed("#FF5500")
        assertThat(palette.vibrantHex).hasLength(7)
        assertThat(palette.deepHex).hasLength(7)
        assertThat(palette.mutedHex).hasLength(7)
        assertThat(palette.rimGlowHex).hasLength(7)
        assertThat(CoverPaletteMath.matchesMood(hueDeg = 35f, intensity = 0.5f, filter = CoverMoodFilter.GOLDEN)).isTrue()
        assertThat(CoverPaletteMath.matchesMood(hueDeg = 200f, intensity = 0.4f, filter = CoverMoodFilter.MONSOON)).isTrue()
        assertThat(CoverPaletteMath.matchesMood(hueDeg = 120f, intensity = 0.4f, filter = CoverMoodFilter.ALL)).isTrue()
        assertThat(CoverFrameStyle.fromId("vinyl_peek")).isEqualTo(CoverFrameStyle.VINYL_PEEK)
        assertThat(CoverFrameStyle.fromId("unknown")).isEqualTo(CoverFrameStyle.CLEAN_GLASS)
    }

    @Test
    fun `energy ribbon smoothUpcomingIndices removes sudden transitions after current index`() {
        val tracks = listOf("High0" to "A", "Drop1" to "B", "High2" to "C", "Mid3" to "D")
        val features = mapOf(
            "high0|a" to TasteFeatures("high0|a", 0.9f, 0.9f, 0.92f, 0f, 100),
            "drop1|b" to TasteFeatures("drop1|b", 0.2f, 0.2f, 0.15f, 0f, 100),
            "high2|c" to TasteFeatures("high2|c", 0.8f, 0.8f, 0.88f, 0f, 100),
            "mid3|d" to TasteFeatures("mid3|d", 0.5f, 0.5f, 0.52f, 0f, 100),
        )
        val points = EnergyRibbonEngine.analyze(tracks, features)
        val smoothed = EnergyRibbonEngine.smoothUpcomingIndices(points, currentIndex = 0)
        // Starting from High0 (0.92), nearest next must be High2 (0.88), then Mid3 (0.52), then Drop1 (0.15)
        assertThat(smoothed).containsExactly(0, 2, 3, 1).inOrder()
    }
}

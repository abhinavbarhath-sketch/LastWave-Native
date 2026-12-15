package com.lastwave.app.data.living

import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.generate.sameSongAs
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.data.local.db.RelatedGraphEdgeEntity
import com.lastwave.app.data.otherworldly.engine.ListenEvent
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.playlist.SavedPlaylist
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// World D — Hyper-management (organizing as play)
// ─────────────────────────────────────────────────────────────────────────────

/** #15 Gravity Playlist Builder: force-directed particle cluster + lasso select. */
data class GravityNode(
    val track: TrackStat,
    val intensity: Float,
    var x: Float,
    var y: Float,
    var vx: Float = 0f,
    var vy: Float = 0f,
)

object GravityClusterEngine {
    fun seedNodes(
        stats: List<TrackStat>,
        features: Map<String, TasteFeatures>,
        limit: Int = 36,
    ): List<GravityNode> {
        return stats.sortedByDescending { it.playCount }.take(limit).mapIndexed { i, stat ->
            val angle = i * 2.39996f
            val r = 0.14f + 0.30f * kotlin.math.sqrt((i + 1f) / max(1, limit).toFloat())
            GravityNode(
                track = stat,
                intensity = features[stat.trackKey]?.intensity ?: 0.5f,
                x = (0.5f + cos(angle) * r).coerceIn(0.1f, 0.9f),
                y = (0.5f + sin(angle) * r).coerceIn(0.1f, 0.9f),
            )
        }
    }

    /** Advances one normalized [0..1] x [0..1] physics step. */
    fun step(nodes: List<GravityNode>, dt: Float = 0.016f) {
        val n = nodes.size
        if (n <= 1) return
        val clampedDt = dt.coerceIn(0.001f, 0.05f)
        for (i in 0 until n) {
            val a = nodes[i]
            var fx = (0.5f - a.x) * 0.14f // gentle centering gravity
            var fy = (0.5f - a.y) * 0.14f
            for (j in 0 until n) {
                if (i == j) continue
                val b = nodes[j]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val dist = hypot(dx, dy).coerceAtLeast(0.025f)
                val nx = dx / dist
                val ny = dy / dist
                // Close-range collision repulsion keeps labels readable
                if (dist < 0.095f) {
                    val rep = (0.095f - dist) * 2.2f
                    fx -= nx * rep
                    fy -= ny * rep
                }
                // Similarity attraction: shared artist or close energy
                val sameArtist = a.track.artist.equals(b.track.artist, ignoreCase = true)
                val energyDiff = abs(a.intensity - b.intensity)
                val attraction = when {
                    sameArtist -> 0.42f
                    energyDiff < 0.14f -> 0.16f
                    else -> -0.04f
                }
                fx += nx * attraction * 0.25f
                fy += ny * attraction * 0.25f
            }
            a.vx = (a.vx + fx * clampedDt) * 0.88f
            a.vy = (a.vy + fy * clampedDt) * 0.88f
        }
        for (node in nodes) {
            node.x = (node.x + node.vx * clampedDt).coerceIn(0.07f, 0.93f)
            node.y = (node.y + node.vy * clampedDt).coerceIn(0.08f, 0.92f)
        }
    }

    /** Ray-casting point-in-polygon for lasso cluster selection. */
    fun selectInsideLasso(
        nodes: List<GravityNode>,
        polygon: List<Pair<Float, Float>>,
    ): List<GravityNode> {
        if (polygon.size < 3) return emptyList()
        return nodes.filter { pointInPolygon(it.x, it.y, polygon) }
    }

    fun pointInPolygon(x: Float, y: Float, polygon: List<Pair<Float, Float>>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val (xi, yi) = polygon[i]
            val (xj, yj) = polygon[j]
            val intersects = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }
}

/** #16 Playlist Constellation Graph: shared-track & related-graph bridges. */
data class PlaylistGraphNode(
    val playlist: SavedPlaylist,
    var xNorm: Float,
    var yNorm: Float,
)

data class PlaylistGraphEdge(
    val fromId: Long,
    val toId: Long,
    val sharedCount: Int,
    val relatedStrength: Int,
) {
    val totalWeight: Int get() = sharedCount + relatedStrength
}

object PlaylistGraphEngine {
    fun buildGraph(
        playlists: List<SavedPlaylist>,
        relatedEdges: List<RelatedGraphEdgeEntity>,
    ): Pair<List<PlaylistGraphNode>, List<PlaylistGraphEdge>> {
        if (playlists.isEmpty()) return emptyList<PlaylistGraphNode>() to emptyList()
        val nodes = playlists.mapIndexed { idx, pl ->
            val angle = idx * 2.39996f
            val r = 0.16f + 0.28f * kotlin.math.sqrt((idx + 1f) / max(1, playlists.size).toFloat())
            PlaylistGraphNode(
                playlist = pl,
                xNorm = (0.5f + cos(angle) * r).coerceIn(0.12f, 0.88f),
                yNorm = (0.5f + sin(angle) * r).coerceIn(0.14f, 0.86f),
            )
        }
        val relatedPairs = relatedEdges.associateBy { it.sourceVideoId to it.relatedVideoId }
        val edges = mutableListOf<PlaylistGraphEdge>()
        for (i in playlists.indices) {
            val a = playlists[i]
            for (j in i + 1 until playlists.size) {
                val b = playlists[j]
                val shared = a.tracks.count { ta -> b.tracks.any { tb -> ta.sameSongAs(tb) } }
                val aIds = a.tracks.mapNotNull { it.url.takeIf(String::isNotBlank) }
                val bIds = b.tracks.mapNotNull { it.url.takeIf(String::isNotBlank) }
                var rel = 0
                for (aid in aIds) {
                    for (bid in bIds) {
                        if (relatedPairs.containsKey(aid to bid) || relatedPairs.containsKey(bid to aid)) rel++
                    }
                }
                if (shared > 0 || rel > 0) {
                    edges += PlaylistGraphEdge(a.id, b.id, shared, rel)
                }
            }
        }
        return nodes to edges
    }

    fun mergeUniqueTracks(a: SavedPlaylist, b: SavedPlaylist): List<GeneratedTrack> {
        val out = a.tracks.toMutableList()
        for (t in b.tracks) {
            if (out.none { it.sameSongAs(t) }) out += t
        }
        return out
    }

    fun splitSharedTracks(a: SavedPlaylist, b: SavedPlaylist): List<GeneratedTrack> =
        a.tracks.filter { ta -> b.tracks.any { tb -> ta.sameSongAs(tb) } }
}

/** #17 Energy Ribbon Queue: waveform intensity ribbon & dip detection. */
data class EnergyRibbonPoint(
    val index: Int,
    val title: String,
    val artist: String,
    val intensity: Float,
    val isDip: Boolean,
)

object EnergyRibbonEngine {
    fun analyze(
        tracks: List<Pair<String, String>>, // (title, artist)
        features: Map<String, TasteFeatures>,
    ): List<EnergyRibbonPoint> {
        if (tracks.isEmpty()) return emptyList()
        val raw = tracks.map { (title, artist) ->
            val key = "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"
            features[key]?.intensity ?: deterministicFallbackEnergy(title, artist)
        }
        return tracks.mapIndexed { idx, (title, artist) ->
            val left = raw.getOrNull(idx - 1) ?: raw[idx]
            val right = raw.getOrNull(idx + 1) ?: raw[idx]
            val neighborAvg = (left + right) / 2f
            val isDip = raw.size >= 3 && idx in 1 until raw.lastIndex && (neighborAvg - raw[idx]) >= 0.16f
            EnergyRibbonPoint(idx, title, artist, raw[idx], isDip)
        }
    }

    fun bestSmoothingInsertionIndex(points: List<EnergyRibbonPoint>): Int =
        points.firstOrNull { it.isDip }?.index ?: (points.size / 2).coerceAtLeast(0)

    /**
     * Produces a smoothed ordering for upcoming tracks after [currentIndex] using
     * nearest-energy chaining (eliminating sudden dips/spikes in listening flow).
     */
    fun smoothUpcomingIndices(points: List<EnergyRibbonPoint>, currentIndex: Int): List<Int> {
        if (points.size <= 2) return points.map { it.index }
        val start = (currentIndex + 1).coerceIn(0, points.size)
        val head = points.subList(0, start).map { it.index }
        val pool = points.subList(start, points.size).toMutableList()
        if (pool.size <= 1) return points.map { it.index }
        var curEnergy = points.getOrNull(currentIndex.coerceAtLeast(0))?.intensity ?: pool.first().intensity
        val smoothed = ArrayList<Int>(pool.size)
        while (pool.isNotEmpty()) {
            val nextIdx = pool.indices.minByOrNull { abs(pool[it].intensity - curEnergy) } ?: 0
            val chosen = pool.removeAt(nextIdx)
            smoothed += chosen.index
            curEnergy = chosen.intensity
        }
        return head + smoothed
    }

    private fun deterministicFallbackEnergy(title: String, artist: String): Float {
        val h = ((title.hashCode() * 31) xor artist.hashCode()) and 0x7fffffff
        return 0.28f + (h % 60) / 100f
    }
}

/** #18 Crystal Collections: faceted gem geometry encoded from playlist traits. */
data class CrystalSpec(
    val facetCount: Int,
    val elongation: Float, // height/width ratio
    val sharpness: Float, // 0..1
    val hueDeg: Float,
    val moodLabel: String,
    val vertices: List<Pair<Float, Float>>, // normalized -1..1
)

object CrystalCollectionEngine {
    fun specFor(playlist: SavedPlaylist, features: Map<String, TasteFeatures>): CrystalSpec {
        val era = EraWorldEngine.classify(
            title = playlist.title,
            subtitle = playlist.subtitle,
            mode = playlist.mode,
            createdAtMillis = playlist.createdAtMillis,
        )
        val count = playlist.tracks.size
        val facets = (5 + (count / 6)).coerceIn(5, 10)
        val intensities = playlist.tracks.mapNotNull { t ->
            val k = "${t.name.trim().lowercase(Locale.ROOT)}|${t.artist.trim().lowercase(Locale.ROOT)}"
            features[k]?.intensity
        }
        val avgEnergy = intensities.average().takeIf { !it.isNaN() }?.toFloat() ?: era.intensity
        val elongation = (1.15f + (count.coerceAtMost(60) / 120f)).coerceIn(1.1f, 1.65f)
        val vertices = List(facets) { i ->
            val angle = (2.0 * PI * i / facets) - PI / 2.0
            val radialJitter = if (i % 2 == 0) 1f else (0.76f + 0.18f * (1f - avgEnergy))
            val x = (cos(angle).toFloat() * radialJitter)
            val y = (sin(angle).toFloat() * radialJitter * elongation)
            x to y
        }
        return CrystalSpec(
            facetCount = facets,
            elongation = elongation,
            sharpness = avgEnergy,
            hueDeg = era.primaryHue,
            moodLabel = era.kind.label,
            vertices = vertices,
        )
    }
}

/** #19 The Janitor's Sweep: pure audit engine for duplicates, broken tags & orphans. */
data class JanitorAuditReport(
    val duplicateDownloads: List<DownloadedTrackEntity>,
    val duplicatePlaylistTracks: Map<Long, Int>, // playlistId -> duplicate count
    val brokenTagDownloads: List<DownloadedTrackEntity>,
    val orphanDownloads: List<DownloadedTrackEntity>,
) {
    val totalIssues: Int
        get() = duplicateDownloads.size + duplicatePlaylistTracks.values.sum() +
            brokenTagDownloads.size + orphanDownloads.size
}

object JanitorAuditEngine {
    fun audit(
        downloads: List<DownloadedTrackEntity>,
        playlists: List<SavedPlaylist>,
        fileExists: (DownloadedTrackEntity) -> Boolean,
    ): JanitorAuditReport {
        val dupDownloads = mutableListOf<DownloadedTrackEntity>()
        val seenKeys = HashSet<String>()
        for (d in downloads.sortedByDescending { it.fileSizeBytes }) {
            val key = "${d.title.trim().lowercase(Locale.ROOT)}|${d.artist.trim().lowercase(Locale.ROOT)}"
            if (!seenKeys.add(key)) dupDownloads += d
        }
        val dupPlaylistCounts = LinkedHashMap<Long, Int>()
        for (pl in playlists) {
            var count = 0
            val seen = mutableListOf<GeneratedTrack>()
            for (t in pl.tracks) {
                if (seen.any { it.sameSongAs(t) }) count++ else seen += t
            }
            if (count > 0) dupPlaylistCounts[pl.id] = count
        }
        val brokenTags = downloads.filter { d ->
            d.artist.isBlank() ||
                d.artist.equals("Unknown Artist", ignoreCase = true) ||
                d.album.isBlank() ||
                d.title.isBlank() ||
                Regex("^\\d+\\s*(plays|listens|ml)", RegexOption.IGNORE_CASE).containsMatchIn(d.artist.trim())
        }
        val orphans = downloads.filter { !fileExists(it) || it.fileSizeBytes <= 0L }
        return JanitorAuditReport(
            duplicateDownloads = dupDownloads,
            duplicatePlaylistTracks = dupPlaylistCounts,
            brokenTagDownloads = brokenTags,
            orphanDownloads = orphans,
        )
    }

    fun deduplicateTracks(tracks: List<GeneratedTrack>): List<GeneratedTrack> {
        val out = mutableListOf<GeneratedTrack>()
        for (t in tracks) {
            if (out.none { it.sameSongAs(t) }) out += t
        }
        return out
    }
}

/** #20 Download Aquarium: living tank physics model for downloaded tracks. */
enum class AquariumSpecies(val label: String) {
    KOI_FLAC("Iridescent Koi (Lossless)"),
    TETRA_M4A("Silver Tetra (AAC/M4A)"),
    DART_OPUS("Neon Dart (Opus)"),
    GOLDFISH_MP3("Classic Goldfish (MP3)"),
}

data class AquariumFish(
    val track: DownloadedTrackEntity,
    val species: AquariumSpecies,
    val sizeScale: Float, // 0.65..1.55
    val speed: Float,
    val depthFraction: Float, // 0.15..0.90 inside water
    val healthy: Boolean,
)

data class AquariumState(
    val fish: List<AquariumFish>,
    val usedBytes: Long,
    val budgetBytes: Long,
    val waterlineFraction: Float, // 0.12..0.96
)

object AquariumEngine {
    fun buildTank(
        downloads: List<DownloadedTrackEntity>,
        budgetBytes: Long,
        fileHealthy: (DownloadedTrackEntity) -> Boolean,
    ): AquariumState {
        val safeBudget = budgetBytes.coerceAtLeast(256L * 1024L * 1024L)
        val used = downloads.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
        val maxFile = downloads.maxOfOrNull { it.fileSizeBytes }?.coerceAtLeast(1L) ?: 1L
        val fish = downloads.mapIndexed { idx, d ->
            val badge = d.formatBadge.uppercase(Locale.ROOT)
            val path = d.filePath.lowercase(Locale.ROOT)
            val species = when {
                badge.contains("FLAC") || path.endsWith(".flac") -> AquariumSpecies.KOI_FLAC
                badge.contains("OPUS") || path.endsWith(".opus") -> AquariumSpecies.DART_OPUS
                badge.contains("M4A") || badge.contains("AAC") || path.endsWith(".m4a") -> AquariumSpecies.TETRA_M4A
                else -> AquariumSpecies.GOLDFISH_MP3
            }
            val sizeRatio = (d.fileSizeBytes.toFloat() / maxFile.toFloat()).coerceIn(0f, 1f)
            val healthy = fileHealthy(d) && d.fileSizeBytes > 0L
            AquariumFish(
                track = d,
                species = species,
                sizeScale = 0.68f + sizeRatio * 0.85f,
                speed = if (healthy) 0.55f + (idx % 5) * 0.12f else 0.22f,
                depthFraction = 0.16f + ((idx * 37) % 70) / 100f,
                healthy = healthy,
            )
        }
        val fill = (used.toFloat() / safeBudget.toFloat()).coerceIn(0.08f, 0.96f)
        return AquariumState(fish = fish, usedBytes = used, budgetBytes = safeBudget, waterlineFraction = fill)
    }
}

/** #21 Time-River Library: horizontal chronological river with re-dating support. */
data class TimeRiverBucket(
    val year: Int,
    val tracks: List<TrackStat>,
    val totalPlays: Long,
    val intensityAvg: Float,
)

object TimeRiverEngine {
    fun buildBuckets(
        stats: List<TrackStat>,
        events: List<ListenEvent>,
        features: Map<String, TasteFeatures>,
        reDatedYears: Map<String, Int> = emptyMap(),
    ): List<TimeRiverBucket> {
        if (stats.isEmpty()) return emptyList()
        val earliestByKey = HashMap<String, Int>()
        val cal = Calendar.getInstance()
        for (e in events) {
            cal.timeInMillis = e.atMs
            val y = cal.get(Calendar.YEAR)
            val prev = earliestByKey[e.trackKey]
            if (prev == null || y < prev) earliestByKey[e.trackKey] = y
        }
        val grouped = HashMap<Int, MutableList<TrackStat>>()
        for (s in stats) {
            val year = reDatedYears[s.trackKey] ?: earliestByKey[s.trackKey] ?: run {
                cal.timeInMillis = s.lastPlayedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                cal.get(Calendar.YEAR)
            }
            grouped.getOrPut(year) { mutableListOf() }.add(s)
        }
        return grouped.entries.sortedBy { it.key }.map { (year, list) ->
            val avg = list.mapNotNull { features[it.trackKey]?.intensity }.average().takeIf { !it.isNaN() }?.toFloat() ?: 0.5f
            TimeRiverBucket(
                year = year,
                tracks = list.sortedByDescending { it.playCount },
                totalPlays = list.sumOf { it.playCount },
                intensityAvg = avg,
            )
        }
    }
}

/** #22 Radial Archivist: 5-petal wheel filing destination resolver. */
enum class ArchivistDestination(val label: String, val angleDeg: Float) {
    PERSON("Person", -90f),
    PLACE("Place", -18f),
    MOOD("Mood", 54f),
    PLAYLIST("Playlist", 126f),
    VAULT("Vault", 198f),
}

object RadialArchivistEngine {
    fun sectorFor(dx: Float, dy: Float, deadzonePx: Float = 28f): ArchivistDestination? {
        if (hypot(dx, dy) < deadzonePx) return null
        val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        return ArchivistDestination.entries.minByOrNull { dest ->
            val diff = abs(((angle - dest.angleDeg + 540f) % 360f) - 180f)
            diff
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// World E — Ritual & delight
// ─────────────────────────────────────────────────────────────────────────────

/** #23 Particle Grammar: unified physics particle system. */
enum class ParticleKind { HEART_BURST, DOWNLOAD_BUBBLE, SLEEVE_RACK }

data class GrammarParticle(
    val kind: ParticleKind,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var rotation: Float,
    var vRot: Float,
    var sizePx: Float,
    var ageSec: Float,
    val maxAgeSec: Float,
    val colorArgb: Int,
) {
    val lifeFraction: Float get() = (ageSec / maxAgeSec).coerceIn(0f, 1f)
    val isAlive: Boolean get() = ageSec < maxAgeSec
}

object ParticleGrammarEngine {
    fun spawnBurst(
        kind: ParticleKind,
        originX: Float,
        originY: Float,
        primaryArgb: Int,
        secondaryArgb: Int,
        seed: Long = System.nanoTime(),
    ): List<GrammarParticle> {
        val rnd = kotlin.random.Random(seed)
        val count = when (kind) {
            ParticleKind.HEART_BURST -> 14
            ParticleKind.DOWNLOAD_BUBBLE -> 16
            ParticleKind.SLEEVE_RACK -> 9
        }
        return List(count) { i ->
            when (kind) {
                ParticleKind.HEART_BURST -> {
                    val ang = -PI.toFloat() * (0.15f + 0.7f * (i.toFloat() / max(1, count - 1))) + (rnd.nextFloat() - 0.5f) * 0.3f
                    val spd = 160f + rnd.nextFloat() * 240f
                    GrammarParticle(
                        kind = kind,
                        x = originX,
                        y = originY,
                        vx = cos(ang) * spd,
                        vy = sin(ang) * spd - 60f,
                        rotation = (rnd.nextFloat() - 0.5f) * 35f,
                        vRot = (rnd.nextFloat() - 0.5f) * 120f,
                        sizePx = 14f + rnd.nextFloat() * 12f,
                        ageSec = 0f,
                        maxAgeSec = 0.85f + rnd.nextFloat() * 0.45f,
                        colorArgb = if (i % 2 == 0) primaryArgb else secondaryArgb,
                    )
                }
                ParticleKind.DOWNLOAD_BUBBLE -> {
                    GrammarParticle(
                        kind = kind,
                        x = originX + (rnd.nextFloat() - 0.5f) * 180f,
                        y = originY,
                        vx = (rnd.nextFloat() - 0.5f) * 55f,
                        vy = -(180f + rnd.nextFloat() * 220f),
                        rotation = 0f,
                        vRot = 0f,
                        sizePx = 10f + rnd.nextFloat() * 18f,
                        ageSec = 0f,
                        maxAgeSec = 1.15f + rnd.nextFloat() * 0.5f,
                        colorArgb = if (i % 3 == 0) secondaryArgb else primaryArgb,
                    )
                }
                ParticleKind.SLEEVE_RACK -> {
                    GrammarParticle(
                        kind = kind,
                        x = originX + (i - count / 2) * 16f,
                        y = originY,
                        vx = (i - count / 2) * 36f,
                        vy = -(120f + rnd.nextFloat() * 90f),
                        rotation = (i - count / 2) * 6f,
                        vRot = (rnd.nextFloat() - 0.5f) * 90f,
                        sizePx = 22f + rnd.nextFloat() * 10f,
                        ageSec = 0f,
                        maxAgeSec = 0.95f + rnd.nextFloat() * 0.35f,
                        colorArgb = if (i % 2 == 0) primaryArgb else secondaryArgb,
                    )
                }
            }
        }
    }

    fun step(particles: MutableList<GrammarParticle>, dtSec: Float) {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.ageSec += dt
            if (!p.isAlive) {
                iter.remove()
                continue
            }
            when (p.kind) {
                ParticleKind.HEART_BURST -> {
                    p.vy += 420f * dt
                    p.vx *= 0.985f
                }
                ParticleKind.DOWNLOAD_BUBBLE -> {
                    p.vx += sin(p.ageSec * 8f) * 28f * dt
                }
                ParticleKind.SLEEVE_RACK -> {
                    p.vy += 320f * dt
                }
            }
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.rotation += p.vRot * dt
        }
    }
}

/** #24 Vault Door Capsules: combination dial + geofence unlock evaluation. */
data class VaultStatus(
    val dialAlignment: Float, // 0..1
    val timeReady: Boolean,
    val locationReady: Boolean,
    val canSwingOpen: Boolean,
    val distanceMeters: Float?,
)

object VaultDoorEngine {
    fun evaluate(
        dialHour: Int,
        targetStartHour: Int,
        targetEndHour: Int,
        distanceMeters: Float?,
        radiusMeters: Float,
    ): VaultStatus {
        val h = ((dialHour % 24) + 24) % 24
        val timeReady = if (targetStartHour < 0 || targetEndHour < 0) {
            true
        } else if (targetStartHour <= targetEndHour) {
            h in targetStartHour..targetEndHour
        } else {
            h >= targetStartHour || h <= targetEndHour
        }
        val dialTarget = if (targetStartHour >= 0) targetStartHour else 18 // sunset default
        val hourDelta = min(abs(h - dialTarget), 24 - abs(h - dialTarget))
        val alignment = (1f - hourDelta / 6f).coerceIn(0f, 1f)
        val locReady = distanceMeters == null || distanceMeters <= radiusMeters
        return VaultStatus(
            dialAlignment = if (timeReady) 1f else alignment,
            timeReady = timeReady,
            locationReady = locReady,
            canSwingOpen = timeReady && locReady,
            distanceMeters = distanceMeters,
        )
    }
}

/** #25 Vinyl Ritual Skin: format label & tonearm kinematics. */
object VinylRitualEngine {
    fun formatSpecLabel(
        codec: String?,
        bitDepth: Int?,
        sampleRateKHz: Double?,
        bitrateKbps: Int?,
    ): String {
        val parts = mutableListOf<String>()
        val cleanCodec = codec?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() } ?: "PCM"
        parts += cleanCodec
        if (bitDepth != null && bitDepth > 0) parts += "${bitDepth}-bit"
        if (sampleRateKHz != null && sampleRateKHz > 0.0) {
            val sr = if (sampleRateKHz % 1.0 == 0.0) "${sampleRateKHz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", sampleRateKHz)
            parts += sr
        } else if (bitrateKbps != null && bitrateKbps > 0) {
            parts += "$bitrateKbps kbps"
        }
        return parts.joinToString(" · ")
    }

    /** Returns tonearm pivot angle in degrees: parked (-26°) vs tracking (4°..19°). */
    fun tonearmAngleDeg(isPlaying: Boolean, progressFraction: Float): Float {
        if (!isPlaying) return -26f
        val p = progressFraction.coerceIn(0f, 1f)
        return 4f + p * 15f
    }
}

/** #26 Fermentation Cellar: wine-aging library tiering from real recency/familiarity. */
enum class CellarTier(val label: String, val subtitle: String) {
    FRESH("Fresh Press", "New discoveries & recent rotations"),
    CELLAR("Cellar Aged", "Maturing favourites gaining depth"),
    VINTAGE("Vintage Reserve", "Long-loved classics"),
}

data class CellarBottle(
    val track: TrackStat,
    val tier: CellarTier,
    val ageDays: Int,
    val agingProgress: Float, // 0..1 within cellar journey
    val vintageYear: Int,
)

object FermentationEngine {
    fun classify(
        stats: List<TrackStat>,
        features: Map<String, TasteFeatures>,
        nowMs: Long,
    ): List<CellarBottle> {
        if (stats.isEmpty()) return emptyList()
        val cal = Calendar.getInstance()
        return stats.map { s ->
            val f = features[s.trackKey]
            val fam = f?.familiarity ?: 0f
            val rec = f?.recency ?: 0.5f
            val ageDays = (((nowMs - s.lastPlayedAtMs).coerceAtLeast(0L)) / 86_400_000L).toInt()
            val tier = when {
                s.playCount >= 12 && (fam >= 0.55f || ageDays >= 60) -> CellarTier.VINTAGE
                s.playCount >= 4 || fam >= 0.25f -> CellarTier.CELLAR
                else -> CellarTier.FRESH
            }
            val progress = ((fam * 0.65f) + (1f - rec) * 0.35f).coerceIn(0.05f, 1f)
            cal.timeInMillis = s.lastPlayedAtMs.takeIf { it > 0L } ?: nowMs
            CellarBottle(
                track = s,
                tier = tier,
                ageDays = ageDays,
                agingProgress = progress,
                vintageYear = cal.get(Calendar.YEAR),
            )
        }.sortedWith(compareBy<CellarBottle> { it.tier.ordinal }.thenByDescending { it.track.playCount })
    }
}

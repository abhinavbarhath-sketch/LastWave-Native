package com.lastwave.app.data.otherworldly.engine

import java.util.Calendar
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One track's aggregated history, as the listening-history DAO reports it. */
data class TrackStat(
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val playCount: Long,
    val totalPlayTimeMs: Long,
    val lastPlayedAtMs: Long,
)

data class ListenEvent(
    val trackKey: String,
    val title: String,
    val artist: String,
    val atMs: Long,
    val durationMs: Long = 0L,
)

/**
 * Taste features derived ONLY from signals LastWave actually records: play
 * counts, timing, listen-through. No key/BPM claims are made from data that
 * was never measured — "energy" here is a listening-derived intensity proxy
 * (how fully and often a track gets played, and when), and it says so.
 */
data class TasteFeatures(
    val trackKey: String,
    val familiarity: Float, // 0..1, log-scaled plays
    val recency: Float, // 0..1, decayed last-played
    val intensity: Float, // 0..1, listen-through + frequency blend
    val nightShare: Float, // 0..1 share of plays between 22:00 and 05:00
    val avgListenMs: Long,
)

object TasteEngine {

    fun features(stats: List<TrackStat>, events: List<ListenEvent>, nowMs: Long): Map<String, TasteFeatures> {
        if (stats.isEmpty()) return emptyMap()
        val maxPlays = stats.maxOf { it.playCount }.coerceAtLeast(1L)
        val maxAvg = stats.maxOf { if (it.playCount > 0) it.totalPlayTimeMs / it.playCount else 0L }.coerceAtLeast(1L)
        val eventsByKey = events.groupBy { it.trackKey }
        return stats.associate { s ->
            val evs = eventsByKey[s.trackKey].orEmpty()
            val nightShare = if (evs.isEmpty()) 0f else evs.count { hourOfDay(it.atMs) !in 5..21 }.toFloat() / evs.size
            val avg = if (s.playCount > 0) s.totalPlayTimeMs / s.playCount else 0L
            val ageDays = ((nowMs - s.lastPlayedAtMs) / 86_400_000L).coerceAtLeast(0L).toFloat()
            s.trackKey to TasteFeatures(
                trackKey = s.trackKey,
                familiarity = (ln(1.0 + s.playCount.toDouble()) / ln(1.0 + maxPlays.toDouble())).toFloat().coerceIn(0f, 1f),
                recency = (1.0 / (1.0 + ageDays / 30.0)).toFloat(),
                intensity = ((avg.toFloat() / maxAvg.toFloat()) * 0.6f + (ln(1.0 + s.playCount.toDouble()) / ln(1.0 + maxPlays.toDouble())).toFloat() * 0.4f).coerceIn(0f, 1f),
                nightShare = nightShare,
                avgListenMs = avg,
            )
        }
    }

    /**
     * Forever Mix (2.3): a never-repeating journey. Each next track is the best
     * match for the arc position (energy climbing across the journey), with
     * artist-spacing and a no-repeat window. Deterministic for a given seed:
     * the same library + seed yields the same journey, a new seed a new one.
     */
    fun foreverMix(
        stats: List<TrackStat>,
        feats: Map<String, TasteFeatures>,
        length: Int = 25,
        seed: Long = 0L,
        startEnergy: Float = 0.35f,
        endEnergy: Float = 0.85f,
        excludeKeys: Set<String> = emptySet(),
    ): List<TrackStat> {
        val pool = stats.filter { it.trackKey !in excludeKeys && it.playCount >= 2 }
        if (pool.isEmpty() || length <= 0) return emptyList()
        val rnd = kotlin.random.Random(seed)
        val chosen = ArrayList<TrackStat>(length)
        val used = HashSet<String>()
        while (chosen.size < length) {
            val step = chosen.size.toFloat() / max(1, length - 1)
            val target = startEnergy + (endEnergy - startEnergy) * step
            val recentArtists = chosen.takeLast(3).map { artistKey(it.artist) }.toSet()
            val next = pool.asSequence()
                .filter { it.trackKey !in used }
                .maxByOrNull { s ->
                    val f = feats[s.trackKey] ?: return@maxByOrNull -1.0
                    val energyFit = 1.0 - kotlin.math.abs(f.intensity - target)
                    val artistPenalty = if (artistKey(s.artist) in recentArtists) 0.45 else 0.0
                    val jitter = rnd.nextDouble() * 0.06
                    energyFit + f.recency * 0.15 + jitter - artistPenalty
                } ?: break
            chosen += next
            used += next.trackKey
        }
        return chosen
    }

    /**
     * Taste Time Machine (2.5): reweights the library toward an era. Anchor is
     * a year offset from the listener's peak year in their own history — the
     * honest on-device version of "you at 16": what you actually played then,
     * by the artists you played then, including era-affinity discoveries.
     */
    fun eraProfile(
        stats: List<TrackStat>,
        events: List<ListenEvent>,
        yearsBack: Int,
        limit: Int = 30,
    ): List<TrackStat> {
        if (stats.isEmpty() || events.isEmpty()) return emptyList()
        val peakYear = modalYear(events)
        val targetStart = startOfYear(peakYear - yearsBack.coerceAtLeast(0))
        val targetEnd = startOfYear(peakYear - yearsBack.coerceAtLeast(0) + 2)
        val eraKeys = events.filter { it.atMs in targetStart until targetEnd }.map { it.trackKey }.toSet()
        val eraArtists = events.filter { it.atMs in targetStart until targetEnd }
            .groupingBy { artistKey(it.artist) }.eachCount()
        if (eraArtists.isEmpty()) return emptyList()
        val maxEra = eraArtists.values.max().toFloat()
        return stats.sortedByDescending { s ->
            val inEra = if (s.trackKey in eraKeys) 2.0 else 0.0
            val affinity = (eraArtists[artistKey(s.artist)] ?: 0).toFloat() / maxEra
            inEra + affinity * 1.5 + ln(1.0 + s.playCount.toDouble()) * 0.05
        }.take(limit)
    }

    /** Era label for UI, e.g. "Your 2021 self". */
    fun eraLabel(events: List<ListenEvent>, yearsBack: Int): String {
        if (events.isEmpty()) return "Your earlier self"
        val year = modalYear(events) - yearsBack.coerceAtLeast(0)
        return "Your $year self"
    }

    private fun modalYear(events: List<ListenEvent>): Int {
        val counts = HashMap<Int, Int>()
        for (e in events) counts[yearOf(e.atMs)] = (counts[yearOf(e.atMs)] ?: 0) + 1
        return counts.maxByOrNull { it.value }?.key ?: yearOf(events.first().atMs)
    }

    /**
     * Two-Taste Fusion (2.6): tracks both people know, scored by the weaker
     * affinity (compromise tracks neither brought win), then one-sided
     * favourites neither person hates.
     */
    fun fusionMine(mine: List<TrackStat>, theirs: List<TrackStat>, limit: Int = 30): List<TrackStat> {
        val a = mine.associateBy { it.trackKey }
        val b = theirs.associateBy { it.trackKey }
        fun norm(s: TrackStat, max: Long) = ln(1.0 + s.playCount.toDouble()) / ln(1.0 + max.toDouble())
        val maxA = mine.maxOfOrNull { it.playCount } ?: 1L
        val maxB = theirs.maxOfOrNull { it.playCount } ?: 1L
        val scored = (a.keys + b.keys).mapNotNull { key ->
            val sa = a[key]; val sb = b[key]
            val score = when {
                sa != null && sb != null -> min(norm(sa, maxA), norm(sb, maxB)) * 2.0
                sa != null -> norm(sa, maxA) * 0.45
                sb != null -> norm(sb, maxB) * 0.45
                else -> return@mapNotNull null
            }
            key to score
        }.sortedByDescending { it.second }
        val byKey = (mine + theirs).associateBy { it.trackKey }
        return scored.take(limit).mapNotNull { byKey[it.first] }
    }

    /** Per-track compatibility 0..1 for the live fusion readout. */
    fun compatibility(minePlays: Long, theirPlays: Long, maxMine: Long, maxTheir: Long): Float {
        if (minePlays <= 0L || theirPlays <= 0L) return 0f
        val a = ln(1.0 + minePlays.toDouble()) / ln(1.0 + maxMine.coerceAtLeast(1L).toDouble())
        val b = ln(1.0 + theirPlays.toDouble()) / ln(1.0 + maxTheir.coerceAtLeast(1L).toDouble())
        return (2.0 * a * b / (a + b).coerceAtLeast(0.0001)).toFloat().coerceIn(0f, 1f)
    }

    /** Emotion Weather (10.2): one score per day, forecast from weekday history. */
    fun dailyEnergy(events: List<ListenEvent>, feats: Map<String, TasteFeatures>): Map<Long, Float> {
        val byDay = events.groupBy { dayStart(it.atMs) }
        return byDay.mapValues { (_, evs) ->
            val vals = evs.mapNotNull { feats[it.trackKey]?.intensity }
            if (vals.isEmpty()) 0.5f else vals.average().toFloat()
        }
    }

    fun weatherForecast(events: List<ListenEvent>, feats: Map<String, TasteFeatures>, nowMs: Long): Float? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val daily = dailyEnergy(events, feats)
        val sameDow = daily.keys.filter { dayOfWeek(it) == dow && it < dayStart(nowMs) }
            .sortedDescending().take(4)
        if (sameDow.isEmpty()) return null
        return sameDow.mapNotNull { daily[it] }.average().toFloat().coerceIn(0f, 1f)
    }

    fun weatherLabel(score: Float): String = when {
        score < 0.22f -> "Still air — slow, low days"
        score < 0.42f -> "Overcast — mellow drift"
        score < 0.62f -> "Bright spell — steady warmth"
        score < 0.82f -> "Warm front — energy rising"
        else -> "Storm front — full power"
    }

    /** Routine shelf (9.4): what you play at this weekday/hour, from history. */
    fun routineShelf(
        events: List<ListenEvent>,
        nowMs: Long,
        limit: Int = 20,
    ): List<String> {
        if (events.isEmpty()) return emptyList()
        val dow = dayOfWeek(nowMs); val hour = hourOfDay(nowMs)
        val inSlot = events.filter { dayOfWeek(it.atMs) == dow && kotlin.math.abs(hourOfDay(it.atMs) - hour) <= 1 }
        val pool = if (inSlot.size >= 8) inSlot else events.filter { dayOfWeek(it.atMs) == dow }
        if (pool.isEmpty()) return emptyList()
        return pool.groupingBy { it.trackKey }.eachCount()
            .entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    fun hourOfDay(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)
    fun dayOfWeek(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK)
    fun dayStart(ms: Long): Long {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
    private fun yearOf(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    private fun startOfYear(year: Int): Long {
        val c = Calendar.getInstance(); c.clear(); c.set(year, Calendar.JANUARY, 1)
        return c.timeInMillis
    }
    private fun artistKey(artist: String): String = artist.trim().lowercase(Locale.ROOT).substringBefore(',')
}

/** One observed early skip, recorded by the player observer. */
@kotlinx.serialization.Serializable
data class SkipEvent(val trackKey: String, val atMs: Long, val positionMs: Long, val durationMs: Long)

/**
 * Pre-Cognitive Skip (9.1): behavioural prediction only. A track counts as
 * "will be skipped" when it was abandoned within 30 s at least three times
 * and rarely survived to a minute. The UI labels it exactly that way.
 */
object SkipPredictor {
    const val EARLY_SKIP_MS = 30_000L
    const val SURVIVED_MS = 60_000L

    fun earlySkipRate(events: List<SkipEvent>, trackKey: String): Float {
        val mine = events.filter { it.trackKey == trackKey }
        if (mine.isEmpty()) return 0f
        val early = mine.count { it.positionMs < EARLY_SKIP_MS }
        return early.toFloat() / mine.size
    }

    fun shouldPreFade(events: List<SkipEvent>, trackKey: String): Boolean {
        val mine = events.filter { it.trackKey == trackKey }
        if (mine.size < 3) return false
        val early = mine.count { it.positionMs < EARLY_SKIP_MS }
        val survived = mine.count { it.positionMs >= SURVIVED_MS }
        return early >= 3 && early > survived
    }
}

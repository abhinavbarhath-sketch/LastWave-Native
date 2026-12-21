package com.lastwave.app.data.repository

import java.util.Locale
import kotlin.math.log10
import kotlin.math.roundToInt

/** How the world at large receives a song, derived from public ListenBrainz /
 *  Last.fm global play and listener counts. [UNKNOWN] means no global data
 *  has been found (or it has not loaded yet), never "unpopular". */
enum class FameTier(val minScore: Int) {
    UNKNOWN(0),
    EMERGING(15),
    RISING(35),
    HIT(50),
    BLOCKBUSTER(68),
    LEGEND(85),
}

enum class SongQualityTier { STANDARD, LOSSLESS, HIRES, ATMOS }

/** Everything the popularity/badges UI needs about one song. Fields stay at
 *  their zero defaults when a source has nothing: rows only know the user's
 *  own play count, the details sheet knows the rest. [libraryRank] is the
 *  song's competition rank among the user's own plays (1 = most played),
 *  [distinctDays] how many different days it was played on. */
data class SongStatsSnapshot(
    val userPlays: Long = 0L,
    val globalPlays: Long = 0L,
    val listeners: Long = 0L,
    val isLoved: Boolean = false,
    val isDownloaded: Boolean = false,
    val quality: SongQualityTier = SongQualityTier.STANDARD,
    val lastPlayedMs: Long? = null,
    val libraryRank: Int? = null,
    val distinctDays: Long = 0L,
    val totalPlayTimeMs: Long = 0L,
)

/** A special badge a song can carry. Fame badges come from [FameTier], the
 *  personal ones from the listener's own history, quality/offline from the
 *  stream and library state. */
enum class SongAchievement {
    HALL_OF_FAME,
    YOUR_NUMBER_ONE,
    TOP_TEN,
    TOP_HUNDRED,
    LEGEND,
    BLOCKBUSTER,
    HIT,
    RISING,
    MILLION_LISTENERS,
    CULT_CLASSIC,
    LOVED,
    SUPERFAN,
    CENTURION,
    FAVORITE,
    ON_REPEAT,
    HOT_RIGHT_NOW,
    EVER_PRESENT,
    MARATHON,
    ATMOS,
    HIRES,
    LOSSLESS,
    DOWNLOADED,
    FIRST_SPIN,
}

/** The next personal milestone and where the user stands on the way to it. */
data class SongMilestone(
    val achievement: SongAchievement,
    val targetPlays: Long,
    val previousPlays: Long,
)

/**
 * Pure popularity + achievements engine. No Android types, so the thresholds
 * and scoring are unit-testable and shared by the inline row chip and the
 * details sheet, which must never disagree about what a song has "earned".
 */
object SongPopularity {

    const val ON_REPEAT_PLAYS = 10L
    const val FAVORITE_PLAYS = 50L
    const val CENTURION_PLAYS = 100L
    const val SUPERFAN_PLAYS = 500L

    /** Above this global score a song is not just a Legend-tier hit, it is
     *  one of the most-heard songs ever measured. */
    const val HALL_OF_FAME_SCORE = 95

    /** "Hot right now" needs both depth (many plays) and recency (this week). */
    const val HOT_MIN_PLAYS = 50L
    const val HOT_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L

    const val EVER_PRESENT_DAYS = 30L
    const val MARATHON_MS = 10L * 60L * 60L * 1000L

    /** A cult classic is played intensely by a comparatively small audience:
     *  lots of plays, very few plays per listener the other way round. */
    const val CULT_MIN_GLOBAL_PLAYS = 100_000L
    const val CULT_MIN_PLAYS_PER_LISTENER = 50.0

    const val MILLION_LISTENERS = 1_000_000L

    private val personalMilestones: List<Pair<Long, SongAchievement>> = listOf(
        ON_REPEAT_PLAYS to SongAchievement.ON_REPEAT,
        FAVORITE_PLAYS to SongAchievement.FAVORITE,
        CENTURION_PLAYS to SongAchievement.CENTURION,
        SUPERFAN_PLAYS to SongAchievement.SUPERFAN,
    )

    /**
     * 0–100 global reach score. Log-scaled because plays span orders of
     * magnitude: going from 1K to 100K plays matters far more than 10.0M to
     * 10.1M. Listeners weigh in because a song many people play once reads
     * differently from one person looping a niche track.
     * e.g. 1K plays / 100 listeners ≈ 30 (emerging), 100K / 10K ≈ 54 (hit),
     * 10M / 1M ≈ 77 (blockbuster), 100M / 5M ≈ 87 (legend).
     */
    fun popularityScore(globalPlays: Long, listeners: Long): Int {
        if (globalPlays <= 0L && listeners <= 0L) return 0
        val playsPart = log10(1.0 + globalPlays.coerceAtLeast(0L).toDouble()) / 9.0 // 1e9 plays = 1.0
        val listenersPart = log10(1.0 + listeners.coerceAtLeast(0L).toDouble()) / 8.0 // 1e8 listeners = 1.0
        return (playsPart * 65.0 + listenersPart * 35.0).roundToInt().coerceIn(0, 100)
    }

    fun fameTierForScore(score: Int): FameTier =
        FameTier.entries.lastOrNull { score >= it.minScore } ?: FameTier.UNKNOWN

    fun fameTier(globalPlays: Long, listeners: Long): FameTier =
        fameTierForScore(popularityScore(globalPlays, listeners))

    /** The fame badge this snapshot has earned, or null below [FameTier.RISING]. */
    fun fameBadge(tier: FameTier): SongAchievement? = when (tier) {
        FameTier.LEGEND -> SongAchievement.LEGEND
        FameTier.BLOCKBUSTER -> SongAchievement.BLOCKBUSTER
        FameTier.HIT -> SongAchievement.HIT
        FameTier.RISING -> SongAchievement.RISING
        FameTier.EMERGING, FameTier.UNKNOWN -> null
    }

    /** Highest personal milestone earned, or null under [ON_REPEAT_PLAYS]. */
    fun personalMilestone(userPlays: Long): SongAchievement? =
        personalMilestones.lastOrNull { userPlays >= it.first }?.second

    fun nextMilestone(userPlays: Long): SongMilestone? {
        val next = personalMilestones.firstOrNull { userPlays < it.first } ?: return null
        val previous = personalMilestones.lastOrNull { it.first < next.first }?.first ?: 0L
        return SongMilestone(next.second, next.first, previous)
    }

    /** True when a song with 50+ of the user's plays was also played within
     *  the last week at [nowMs] — depth plus recency, not just old volume. */
    fun isHotRightNow(snapshot: SongStatsSnapshot, nowMs: Long): Boolean {
        if (snapshot.userPlays < HOT_MIN_PLAYS) return false
        val last = snapshot.lastPlayedMs ?: return false
        val ageMs = nowMs - last
        return ageMs in 0..HOT_WINDOW_MS
    }

    /** Every badge earned, most impressive first. At most one fame badge, one
     *  library-rank badge and one personal milestone — stacking "On Repeat"
     *  under "Centurion" adds noise, not information. Award-style badges
     *  (Hall of Fame, Million Listeners, Cult Classic) are derived from the
     *  same global counts, never asserted without data.
     *  [SongAchievement.FIRST_SPIN] only stands alone when nothing else was
     *  earned, so a first play still registers. */
    fun achievements(
        snapshot: SongStatsSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): List<SongAchievement> {
        val earned = ArrayList<SongAchievement>(10)
        val score = popularityScore(snapshot.globalPlays, snapshot.listeners)
        if (score >= HALL_OF_FAME_SCORE) earned += SongAchievement.HALL_OF_FAME
        when (snapshot.libraryRank) {
            1 -> earned += SongAchievement.YOUR_NUMBER_ONE
            in 2..10 -> earned += SongAchievement.TOP_TEN
            in 11..100 -> earned += SongAchievement.TOP_HUNDRED
            else -> Unit
        }
        fameBadge(fameTierForScore(score))?.let { earned += it }
        if (snapshot.listeners >= MILLION_LISTENERS) earned += SongAchievement.MILLION_LISTENERS
        if (snapshot.globalPlays >= CULT_MIN_GLOBAL_PLAYS && snapshot.listeners > 0L &&
            snapshot.globalPlays.toDouble() / snapshot.listeners.toDouble() >= CULT_MIN_PLAYS_PER_LISTENER
        ) {
            earned += SongAchievement.CULT_CLASSIC
        }
        if (snapshot.isLoved) earned += SongAchievement.LOVED
        personalMilestone(snapshot.userPlays)?.let { earned += it }
        if (isHotRightNow(snapshot, nowMs)) earned += SongAchievement.HOT_RIGHT_NOW
        if (snapshot.distinctDays >= EVER_PRESENT_DAYS) earned += SongAchievement.EVER_PRESENT
        if (snapshot.totalPlayTimeMs >= MARATHON_MS) earned += SongAchievement.MARATHON
        when (snapshot.quality) {
            SongQualityTier.ATMOS -> earned += SongAchievement.ATMOS
            SongQualityTier.HIRES -> earned += SongAchievement.HIRES
            SongQualityTier.LOSSLESS -> earned += SongAchievement.LOSSLESS
            SongQualityTier.STANDARD -> Unit
        }
        if (snapshot.isDownloaded) earned += SongAchievement.DOWNLOADED
        if (earned.isEmpty() && snapshot.userPlays > 0L) earned += SongAchievement.FIRST_SPIN
        return earned
    }

    /** The single badge a song row may show (rows stay scannable: one chip,
     *  never a badge wall). Fame and being loved outrank raw counts because
     *  they say something a play count alone does not. */
    fun inlineBadge(
        snapshot: SongStatsSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): SongAchievement? {
        val earned = achievements(snapshot, nowMs)
        if (earned.isEmpty()) return null
        val priority = listOf(
            SongAchievement.HALL_OF_FAME,
            SongAchievement.YOUR_NUMBER_ONE,
            SongAchievement.LEGEND,
            SongAchievement.BLOCKBUSTER,
            SongAchievement.HIT,
            SongAchievement.LOVED,
            SongAchievement.SUPERFAN,
            SongAchievement.MILLION_LISTENERS,
            SongAchievement.CENTURION,
            SongAchievement.CULT_CLASSIC,
            SongAchievement.HOT_RIGHT_NOW,
            SongAchievement.TOP_TEN,
            SongAchievement.RISING,
            SongAchievement.FAVORITE,
            SongAchievement.ATMOS,
            SongAchievement.HIRES,
            SongAchievement.ON_REPEAT,
            SongAchievement.EVER_PRESENT,
            SongAchievement.MARATHON,
            SongAchievement.LOSSLESS,
            SongAchievement.DOWNLOADED,
            SongAchievement.TOP_HUNDRED,
            SongAchievement.FIRST_SPIN,
        )
        return priority.firstOrNull { it in earned }
    }

    /** "1.2K" / "3.4M" / "2.1B" — one decimal, dropped when whole. */
    fun formatCompact(count: Long): String {
        val value = count.coerceAtLeast(0L)
        if (value < 1_000L) return value.toString()
        val (scaled, suffix) = when {
            value >= 1_000_000_000L -> value / 1_000_000_000.0 to "B"
            value >= 1_000_000L -> value / 1_000_000.0 to "M"
            else -> value / 1_000.0 to "K"
        }
        val formatted = String.format(Locale.US, "%.1f", scaled)
        return (if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted) + suffix
    }
}

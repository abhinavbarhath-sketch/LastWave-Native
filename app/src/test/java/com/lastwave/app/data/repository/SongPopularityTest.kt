package com.lastwave.app.data.repository

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SongPopularityTest {

    @Test
    fun scoreIsZeroWithoutAnyGlobalData() {
        assertThat(SongPopularity.popularityScore(0, 0)).isEqualTo(0)
        assertThat(SongPopularity.fameTier(0, 0)).isEqualTo(FameTier.UNKNOWN)
    }

    @Test
    fun scoreScalesLogarithmicallyAcrossOrdersOfMagnitude() {
        // Niche, hit, blockbuster, legend reference points from the engine doc.
        assertThat(SongPopularity.fameTier(1_000, 100)).isEqualTo(FameTier.EMERGING)
        assertThat(SongPopularity.popularityScore(100_000, 10_000)).isAtLeast(50)
        assertThat(SongPopularity.fameTier(100_000, 10_000)).isEqualTo(FameTier.HIT)
        assertThat(SongPopularity.fameTier(10_000_000, 1_000_000)).isEqualTo(FameTier.BLOCKBUSTER)
        assertThat(SongPopularity.fameTier(100_000_000, 5_000_000)).isEqualTo(FameTier.LEGEND)
        assertThat(SongPopularity.popularityScore(100_000_000, 5_000_000)).isAtMost(100)
    }

    @Test
    fun scoreMonotonicInPlaysAndListeners() {
        val byPlays = (0L..6L).map { SongPopularity.popularityScore(pow10(it), 1_000) }
        assertThat(byPlays).isInOrder()
        val byListeners = (0L..6L).map { SongPopularity.popularityScore(10_000, pow10(it)) }
        assertThat(byListeners).isInOrder()
    }

    @Test
    fun personalMilestonesUnlockAtThresholds() {
        assertThat(SongPopularity.personalMilestone(0)).isNull()
        assertThat(SongPopularity.personalMilestone(9)).isNull()
        assertThat(SongPopularity.personalMilestone(10)).isEqualTo(SongAchievement.ON_REPEAT)
        assertThat(SongPopularity.personalMilestone(50)).isEqualTo(SongAchievement.FAVORITE)
        assertThat(SongPopularity.personalMilestone(100)).isEqualTo(SongAchievement.CENTURION)
        assertThat(SongPopularity.personalMilestone(500)).isEqualTo(SongAchievement.SUPERFAN)
        assertThat(SongPopularity.personalMilestone(5_000)).isEqualTo(SongAchievement.SUPERFAN)
    }

    @Test
    fun nextMilestoneReportsSpanAndTarget() {
        val atZero = SongPopularity.nextMilestone(0)!!
        assertThat(atZero.achievement).isEqualTo(SongAchievement.ON_REPEAT)
        assertThat(atZero.targetPlays).isEqualTo(10L)
        assertThat(atZero.previousPlays).isEqualTo(0L)

        val atTwelve = SongPopularity.nextMilestone(12)!!
        assertThat(atTwelve.achievement).isEqualTo(SongAchievement.FAVORITE)
        assertThat(atTwelve.previousPlays).isEqualTo(10L)
        assertThat(atTwelve.targetPlays).isEqualTo(50L)

        assertThat(SongPopularity.nextMilestone(500)).isNull()
    }

    @Test
    fun achievementsCarryAtMostOneFameAndOnePersonalBadge() {
        val earned = SongPopularity.achievements(
            SongStatsSnapshot(
                userPlays = 600,
                globalPlays = 100_000_000,
                listeners = 5_000_000,
                isLoved = true,
                isDownloaded = true,
                quality = SongQualityTier.HIRES,
            ),
        )
        assertThat(earned).containsExactly(
            SongAchievement.LEGEND,
            SongAchievement.MILLION_LISTENERS,
            SongAchievement.LOVED,
            SongAchievement.SUPERFAN,
            SongAchievement.HIRES,
            SongAchievement.DOWNLOADED,
        ).inOrder()
    }

    @Test
    fun firstSpinStandsAloneWhenNothingElseEarned() {
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 3)))
            .containsExactly(SongAchievement.FIRST_SPIN)
        assertThat(SongPopularity.achievements(SongStatsSnapshot())).isEmpty()
    }

    @Test
    fun inlineBadgeIsSingleHighestPriority() {
        // Loved outranks a mid personal milestone; fame outranks both.
        assertThat(
            SongPopularity.inlineBadge(SongStatsSnapshot(userPlays = 60, isLoved = true)),
        ).isEqualTo(SongAchievement.LOVED)
        assertThat(
            SongPopularity.inlineBadge(
                SongStatsSnapshot(userPlays = 60, isLoved = true, globalPlays = 100_000, listeners = 10_000),
            ),
        ).isEqualTo(SongAchievement.HIT)
        // Never played and globally unknown: no chip at all.
        assertThat(SongPopularity.inlineBadge(SongStatsSnapshot())).isNull()
        assertThat(
            SongPopularity.inlineBadge(SongStatsSnapshot(userPlays = 1)),
        ).isEqualTo(SongAchievement.FIRST_SPIN)
    }

    @Test
    fun compactFormattingDropsWholeDecimals() {
        assertThat(SongPopularity.formatCompact(0)).isEqualTo("0")
        assertThat(SongPopularity.formatCompact(999)).isEqualTo("999")
        assertThat(SongPopularity.formatCompact(1_000)).isEqualTo("1K")
        assertThat(SongPopularity.formatCompact(1_234)).isEqualTo("1.2K")
        assertThat(SongPopularity.formatCompact(1_000_000)).isEqualTo("1M")
        assertThat(SongPopularity.formatCompact(3_400_000)).isEqualTo("3.4M")
        assertThat(SongPopularity.formatCompact(2_100_000_000L)).isEqualTo("2.1B")
        assertThat(SongPopularity.formatCompact(-5)).isEqualTo("0")
    }

    @Test
    fun hallOfFameNeedsNearMaximalGlobalReach() {
        assertThat(SongPopularity.popularityScore(500_000_000, 50_000_000))
            .isAtLeast(SongPopularity.HALL_OF_FAME_SCORE)
        val earned = SongPopularity.achievements(
            SongStatsSnapshot(globalPlays = 500_000_000, listeners = 50_000_000),
        )
        assertThat(earned).contains(SongAchievement.HALL_OF_FAME)
        // A merely-legendary song is not hall of fame.
        val legendOnly = SongPopularity.achievements(
            SongStatsSnapshot(globalPlays = 100_000_000, listeners = 5_000_000),
        )
        assertThat(legendOnly).doesNotContain(SongAchievement.HALL_OF_FAME)
    }

    @Test
    fun libraryRankBadgesAreExclusiveByRank() {
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 900, libraryRank = 1)))
            .contains(SongAchievement.YOUR_NUMBER_ONE)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 900, libraryRank = 1)))
            .doesNotContain(SongAchievement.TOP_TEN)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 100, libraryRank = 7)))
            .contains(SongAchievement.TOP_TEN)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 20, libraryRank = 42)))
            .contains(SongAchievement.TOP_HUNDRED)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 20, libraryRank = 42)))
            .doesNotContain(SongAchievement.TOP_TEN)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 20, libraryRank = 500)))
            .doesNotContain(SongAchievement.TOP_HUNDRED)
    }

    @Test
    fun cultClassicNeedsIntensePlaysPerListener() {
        // 1M plays / 10K listeners = 100 plays per listener.
        assertThat(
            SongPopularity.achievements(SongStatsSnapshot(globalPlays = 1_000_000, listeners = 10_000)),
        ).contains(SongAchievement.CULT_CLASSIC)
        // Same plays spread over 10x the audience is a hit, not a cult classic.
        assertThat(
            SongPopularity.achievements(SongStatsSnapshot(globalPlays = 1_000_000, listeners = 100_000)),
        ).doesNotContain(SongAchievement.CULT_CLASSIC)
        // Ratio alone is not enough without real volume.
        assertThat(
            SongPopularity.achievements(SongStatsSnapshot(globalPlays = 1_000, listeners = 10)),
        ).doesNotContain(SongAchievement.CULT_CLASSIC)
    }

    @Test
    fun hotRightNowNeedsDepthAndRecency() {
        val now = 1_800_000_000_000L
        val hot = SongStatsSnapshot(userPlays = 60, lastPlayedMs = now - 3L * 24 * 60 * 60 * 1000)
        assertThat(SongPopularity.achievements(hot, nowMs = now)).contains(SongAchievement.HOT_RIGHT_NOW)
        val stale = SongStatsSnapshot(userPlays = 60, lastPlayedMs = now - 30L * 24 * 60 * 60 * 1000)
        assertThat(SongPopularity.achievements(stale, nowMs = now)).doesNotContain(SongAchievement.HOT_RIGHT_NOW)
        val shallow = SongStatsSnapshot(userPlays = 10, lastPlayedMs = now)
        assertThat(SongPopularity.achievements(shallow, nowMs = now)).doesNotContain(SongAchievement.HOT_RIGHT_NOW)
    }

    @Test
    fun everPresentAndMarathonThresholds() {
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 90, distinctDays = 30)))
            .contains(SongAchievement.EVER_PRESENT)
        assertThat(SongPopularity.achievements(SongStatsSnapshot(userPlays = 90, distinctDays = 29)))
            .doesNotContain(SongAchievement.EVER_PRESENT)
        assertThat(
            SongPopularity.achievements(
                SongStatsSnapshot(userPlays = 400, totalPlayTimeMs = SongPopularity.MARATHON_MS),
            ),
        ).contains(SongAchievement.MARATHON)
        assertThat(
            SongPopularity.achievements(
                SongStatsSnapshot(userPlays = 400, totalPlayTimeMs = SongPopularity.MARATHON_MS - 1),
            ),
        ).doesNotContain(SongAchievement.MARATHON)
    }

    @Test
    fun inlineBadgePrefersHallOfFameAndYourNumberOne() {
        assertThat(
            SongPopularity.inlineBadge(
                SongStatsSnapshot(userPlays = 900, isLoved = true, libraryRank = 1),
            ),
        ).isEqualTo(SongAchievement.YOUR_NUMBER_ONE)
        assertThat(
            SongPopularity.inlineBadge(
                SongStatsSnapshot(globalPlays = 500_000_000, listeners = 50_000_000, libraryRank = 1),
            ),
        ).isEqualTo(SongAchievement.HALL_OF_FAME)
    }

    private fun pow10(exp: Long): Long {
        var result = 1L
        repeat(exp.toInt()) { result *= 10L }
        return result
    }
}

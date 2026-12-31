package com.lastwave.app.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.R
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.repository.SongAchievement
import com.lastwave.app.data.repository.SongPersonalStatsCache
import com.lastwave.app.data.repository.SongPopularity
import com.lastwave.app.data.repository.SongStatsSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Exposes the process-wide [SongPersonalStatsCache] so any song row can
 *  read personal play counts synchronously (no per-row database work). All
 *  rows in a navigation destination share this one instance. */
@HiltViewModel
class SongBadgeViewModel @Inject constructor(
    val cache: SongPersonalStatsCache,
) : ViewModel()

@Composable
fun songAchievementLabel(achievement: SongAchievement): String = stringResource(
    when (achievement) {
        SongAchievement.HALL_OF_FAME -> R.string.song_badge_hall_of_fame
        SongAchievement.YOUR_NUMBER_ONE -> R.string.song_badge_your_number_one
        SongAchievement.TOP_TEN -> R.string.song_badge_top_ten
        SongAchievement.TOP_HUNDRED -> R.string.song_badge_top_hundred
        SongAchievement.LEGEND -> R.string.song_badge_legend
        SongAchievement.BLOCKBUSTER -> R.string.song_badge_blockbuster
        SongAchievement.HIT -> R.string.song_badge_hit
        SongAchievement.RISING -> R.string.song_badge_rising
        SongAchievement.MILLION_LISTENERS -> R.string.song_badge_million_listeners
        SongAchievement.CULT_CLASSIC -> R.string.song_badge_cult_classic
        SongAchievement.LOVED -> R.string.song_badge_loved
        SongAchievement.SUPERFAN -> R.string.song_badge_superfan
        SongAchievement.CENTURION -> R.string.song_badge_centurion
        SongAchievement.FAVORITE -> R.string.song_badge_favorite
        SongAchievement.ON_REPEAT -> R.string.song_badge_on_repeat
        SongAchievement.HOT_RIGHT_NOW -> R.string.song_badge_hot_right_now
        SongAchievement.EVER_PRESENT -> R.string.song_badge_ever_present
        SongAchievement.MARATHON -> R.string.song_badge_marathon
        SongAchievement.ATMOS -> R.string.song_badge_atmos
        SongAchievement.HIRES -> R.string.song_badge_hires
        SongAchievement.LOSSLESS -> R.string.song_badge_lossless
        SongAchievement.DOWNLOADED -> R.string.song_badge_offline
        SongAchievement.FIRST_SPIN -> R.string.song_badge_first_spin
    },
)

@Composable
fun songAchievementDescription(achievement: SongAchievement): String = stringResource(
    when (achievement) {
        SongAchievement.HALL_OF_FAME -> R.string.song_badge_hall_of_fame_desc
        SongAchievement.YOUR_NUMBER_ONE -> R.string.song_badge_your_number_one_desc
        SongAchievement.TOP_TEN -> R.string.song_badge_top_ten_desc
        SongAchievement.TOP_HUNDRED -> R.string.song_badge_top_hundred_desc
        SongAchievement.LEGEND -> R.string.song_badge_legend_desc
        SongAchievement.BLOCKBUSTER -> R.string.song_badge_blockbuster_desc
        SongAchievement.HIT -> R.string.song_badge_hit_desc
        SongAchievement.RISING -> R.string.song_badge_rising_desc
        SongAchievement.MILLION_LISTENERS -> R.string.song_badge_million_listeners_desc
        SongAchievement.CULT_CLASSIC -> R.string.song_badge_cult_classic_desc
        SongAchievement.LOVED -> R.string.song_badge_loved_desc
        SongAchievement.SUPERFAN -> R.string.song_badge_superfan_desc
        SongAchievement.CENTURION -> R.string.song_badge_centurion_desc
        SongAchievement.FAVORITE -> R.string.song_badge_favorite_desc
        SongAchievement.ON_REPEAT -> R.string.song_badge_on_repeat_desc
        SongAchievement.HOT_RIGHT_NOW -> R.string.song_badge_hot_right_now_desc
        SongAchievement.EVER_PRESENT -> R.string.song_badge_ever_present_desc
        SongAchievement.MARATHON -> R.string.song_badge_marathon_desc
        SongAchievement.ATMOS -> R.string.song_badge_atmos_desc
        SongAchievement.HIRES -> R.string.song_badge_hires_desc
        SongAchievement.LOSSLESS -> R.string.song_badge_lossless_desc
        SongAchievement.DOWNLOADED -> R.string.song_badge_offline_desc
        SongAchievement.FIRST_SPIN -> R.string.song_badge_first_spin_desc
    },
)

fun songAchievementIcon(achievement: SongAchievement): ImageVector = when (achievement) {
    SongAchievement.HALL_OF_FAME -> Icons.Rounded.WorkspacePremium
    SongAchievement.YOUR_NUMBER_ONE -> Icons.Rounded.EmojiEvents
    SongAchievement.TOP_TEN -> Icons.Rounded.Leaderboard
    SongAchievement.TOP_HUNDRED -> Icons.Rounded.Insights
    SongAchievement.LEGEND -> Icons.Rounded.EmojiEvents
    SongAchievement.BLOCKBUSTER -> Icons.Rounded.Whatshot
    SongAchievement.HIT -> Icons.Rounded.TrendingUp
    SongAchievement.RISING -> Icons.Rounded.ArrowUpward
    SongAchievement.MILLION_LISTENERS -> Icons.Rounded.Public
    SongAchievement.CULT_CLASSIC -> Icons.Rounded.AutoAwesome
    SongAchievement.LOVED -> Icons.Rounded.Favorite
    SongAchievement.SUPERFAN -> Icons.Rounded.Star
    SongAchievement.CENTURION -> Icons.Rounded.MilitaryTech
    SongAchievement.FAVORITE -> Icons.Rounded.FavoriteBorder
    SongAchievement.ON_REPEAT -> Icons.Rounded.Repeat
    SongAchievement.HOT_RIGHT_NOW -> Icons.Rounded.Bolt
    SongAchievement.EVER_PRESENT -> Icons.Rounded.DateRange
    SongAchievement.MARATHON -> Icons.Rounded.Timer
    SongAchievement.ATMOS -> Icons.Rounded.GraphicEq
    SongAchievement.HIRES -> Icons.Rounded.HighQuality
    SongAchievement.LOSSLESS -> Icons.Rounded.Diamond
    SongAchievement.DOWNLOADED -> Icons.Rounded.Download
    SongAchievement.FIRST_SPIN -> Icons.Rounded.PlayArrow
}

/** Container/content pair per badge, from the theme roles only (DESIGN.md:
 *  no new hex). Fame escalates primary -> secondary -> tertiary containers,
 *  loved gets the error container so the heart reads as a heart, and plain
 *  personal counts stay quiet on the highest surface. */
@Composable
fun songAchievementColors(achievement: SongAchievement): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (achievement) {
        SongAchievement.HALL_OF_FAME -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SongAchievement.YOUR_NUMBER_ONE -> scheme.primaryContainer to scheme.onPrimaryContainer
        SongAchievement.TOP_TEN -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.TOP_HUNDRED -> scheme.surfaceContainerHighest to scheme.onSurface
        SongAchievement.LEGEND -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SongAchievement.BLOCKBUSTER -> scheme.primaryContainer to scheme.onPrimaryContainer
        SongAchievement.HIT -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.RISING -> scheme.secondaryContainer.copy(alpha = 0.65f) to
            scheme.onSecondaryContainer.copy(alpha = 0.85f)
        SongAchievement.MILLION_LISTENERS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.CULT_CLASSIC -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SongAchievement.LOVED -> scheme.errorContainer to scheme.onErrorContainer
        SongAchievement.SUPERFAN -> scheme.primaryContainer to scheme.onPrimaryContainer
        SongAchievement.CENTURION -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.FAVORITE -> scheme.surfaceContainerHighest to scheme.onSurface
        SongAchievement.ON_REPEAT -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        SongAchievement.HOT_RIGHT_NOW -> scheme.errorContainer to scheme.onErrorContainer
        SongAchievement.EVER_PRESENT -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.MARATHON -> scheme.primaryContainer to scheme.onPrimaryContainer
        SongAchievement.ATMOS -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SongAchievement.HIRES -> scheme.primaryContainer to scheme.onPrimaryContainer
        SongAchievement.LOSSLESS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SongAchievement.DOWNLOADED -> scheme.surfaceContainerHighest to scheme.onSurface
        SongAchievement.FIRST_SPIN -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
}

private fun SongAchievement.isPersonalCountBadge(): Boolean = when (this) {
    SongAchievement.SUPERFAN, SongAchievement.CENTURION, SongAchievement.FAVORITE,
    SongAchievement.ON_REPEAT, SongAchievement.FIRST_SPIN -> true
    else -> false
}

/** The one compact chip a song row may carry: the single highest
 *  [SongPopularity.inlineBadge] for this song, or nothing at all when the
 *  song was never played. Personal badges read as a play count ("132
 *  plays") because the count is the useful glanceable fact; fame and loved
 *  badges carry their name. Scales in once when the cached count arrives
 *  so chips don't pop during scroll. */
@Composable
fun SongBadgeChip(
    title: String,
    artist: String?,
    modifier: Modifier = Modifier,
    knownPlays: Long? = null,
) {
    // Known-count callers (Home rows) only ever get play-count badges; the
    // cached path also knows rank, recency, days and total time, so library
    // awards (Your #1, Hot Right Now, Marathon…) can surface inline there.
    val snapshot: SongStatsSnapshot = if (knownPlays != null) {
        SongStatsSnapshot(userPlays = knownPlays)
    } else {
        if (artist.isNullOrBlank() || title.isBlank()) return
        val context = androidx.compose.ui.platform.LocalContext.current
        val isHiltHost = remember(context) {
            var cur: android.content.Context? = context
            var found = false
            while (cur is android.content.ContextWrapper) {
                if (cur is dagger.hilt.internal.GeneratedComponentManager<*>) {
                    found = true
                    break
                }
                cur = cur.baseContext
            }
            found || cur is dagger.hilt.internal.GeneratedComponentManager<*>
        }
        if (!isHiltHost) return
        val viewModel: SongBadgeViewModel = hiltViewModel()
        val statsByKey by viewModel.cache.statsByKey.collectAsStateWithLifecycle()
        val stat = statsByKey[listeningTrackKey(title, artist)]
        SongStatsSnapshot(
            userPlays = stat?.plays ?: 0L,
            lastPlayedMs = stat?.lastPlayedMs,
            libraryRank = stat?.libraryRank,
            distinctDays = stat?.distinctDays ?: 0L,
            totalPlayTimeMs = stat?.totalPlayTimeMs ?: 0L,
        )
    }
    val badge = remember(snapshot) { SongPopularity.inlineBadge(snapshot) } ?: return
    SongAchievementChip(achievement = badge, userPlays = snapshot.userPlays, modifier = modifier)
}

@Composable
fun SongAchievementChip(
    achievement: SongAchievement,
    userPlays: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val (container, content) = songAchievementColors(achievement)
    val label = if (achievement.isPersonalCountBadge() && userPlays > 0L) {
        stringResource(R.string.song_badge_plays, SongPopularity.formatCompact(userPlays))
    } else {
        songAchievementLabel(achievement)
    }
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val scale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.7f,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "SongBadgeScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "SongBadgeAlpha",
    )
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
            .semantics { contentDescription = label },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = songAchievementIcon(achievement),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(11.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
            )
        }
    }
}

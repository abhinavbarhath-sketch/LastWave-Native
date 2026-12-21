package com.lastwave.app.data.repository

import com.lastwave.app.data.local.db.listeningTrackKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One song's personal stats for the popularity badges, plus its competition
 * rank in the user's own library by play count (1 = most played; tied songs
 * share the better rank, so two songs at 100 plays can both be "Top 10").
 */
data class SongPersonalStat(
    val plays: Long,
    val lastPlayedMs: Long? = null,
    val totalPlayTimeMs: Long = 0L,
    val distinctDays: Long = 0L,
    val libraryRank: Int? = null,
)

/**
 * In-memory personal stats for the song-row popularity chips and the
 * details sheet's library-rank badges.
 *
 * Rows must never hit the database or the network while scrolling, so this
 * loads [LocalStatsRepository.loadAllTrackStats] once into a [StateFlow]
 * map and refreshes it whenever the listening tables change. A row reads
 * its stat synchronously; until the first load lands the map is empty and
 * rows simply show no chip.
 */
@Singleton
class SongPersonalStatsCache @Inject constructor(
    private val localStats: LocalStatsRepository,
    private val applicationScope: CoroutineScope,
) {
    private val _statsByKey = MutableStateFlow<Map<String, SongPersonalStat>>(emptyMap())

    /** listeningTrackKey -> personal stat. Only tracks played at least once
     *  are present. */
    val statsByKey: StateFlow<Map<String, SongPersonalStat>> = _statsByKey.asStateFlow()

    init {
        applicationScope.launch {
            refresh()
            // observeChanges drops the first emission (by design — it signals
            // writes after the first read), so every later play/skip/import
            // refreshes the chips and ranks everywhere at once.
            localStats.observeChanges().collect { refresh() }
        }
    }

    suspend fun refresh() {
        val raw = runCatching { localStats.loadAllTrackStats() }.getOrDefault(emptyMap())
        currentCoroutineContext().ensureActive()
        _statsByKey.value = withContext(Dispatchers.Default) { withLibraryRanks(raw) }
    }

    fun statFor(title: String, artist: String): SongPersonalStat? =
        _statsByKey.value[listeningTrackKey(title, artist)]

    fun playsFor(title: String, artist: String): Long = statFor(title, artist)?.plays ?: 0L

    private fun withLibraryRanks(
        raw: Map<String, LocalStatsRepository.TrackPlayStat>,
    ): Map<String, SongPersonalStat> {
        if (raw.isEmpty()) return emptyMap()
        // Competition ranking over distinct play counts: rank(v) is 1 plus
        // how many tracks were played strictly more than v.
        val playsDesc = raw.values.map { it.plays }.distinct().sortedDescending()
        val rankByPlays = HashMap<Long, Int>(playsDesc.size)
        var tracksAbove = 0
        val countByPlays = raw.values.groupingBy { it.plays }.eachCount()
        for (plays in playsDesc) {
            rankByPlays[plays] = tracksAbove + 1
            tracksAbove += countByPlays.getValue(plays)
        }
        return raw.mapValues { (_, stat) ->
            SongPersonalStat(
                plays = stat.plays,
                lastPlayedMs = stat.lastPlayedMs,
                totalPlayTimeMs = stat.totalPlayTimeMs,
                distinctDays = stat.distinctDays,
                libraryRank = rankByPlays[stat.plays],
            )
        }
    }
}

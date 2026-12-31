package com.lastwave.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.lastwave.app.data.podcast.PodcastProgressDao
import com.lastwave.app.data.podcast.PodcastProgressEntity

@Database(
    entities = [
        ArtworkCacheEntity::class,
        RecommendationExclusionEntity::class,
        SavedPlaylistEntity::class,
        DownloadedTrackEntity::class,
        SongPlayStatsEntity::class,
        ListeningHistoryEntity::class,
        ListeningHistoryImportMatch::class,
        PendingScrobbleEntity::class,
        RelatedGraphEdgeEntity::class,
        PodcastProgressEntity::class,
        DspChainPresetEntity::class,
        DataUsageRecordEntity::class,
        DownloadQueueLedgerEntity::class,
        IntegrityScanResultEntity::class,
        EntityUiOverrideEntity::class,
    ],
    version = 21,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun artworkCacheDao(): ArtworkCacheDao
    abstract fun recommendationExclusionDao(): RecommendationExclusionDao
    abstract fun savedPlaylistDao(): SavedPlaylistDao
    abstract fun downloadedTrackDao(): DownloadedTrackDao
    abstract fun songPlayStatsDao(): SongPlayStatsDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun relatedGraphDao(): RelatedGraphDao
    abstract fun podcastProgressDao(): PodcastProgressDao
    abstract fun dspChainPresetDao(): DspChainPresetDao
    abstract fun dataUsageDao(): DataUsageDao
    abstract fun downloadQueueLedgerDao(): DownloadQueueLedgerDao
    abstract fun integrityScanResultDao(): IntegrityScanResultDao
    abstract fun entityUiOverrideDao(): EntityUiOverrideDao
}

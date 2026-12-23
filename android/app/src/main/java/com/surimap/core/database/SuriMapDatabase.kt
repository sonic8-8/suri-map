package com.surimap.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        OutboxEntity::class,
        SyncStatusEntity::class,
        LocalWriteDraftEntity::class,
        LocalMarkerEntity::class,
        OfflinePackageInstallationEntity::class,
        OfflinePackageItemStatusEntity::class,
        SearchMapResponseCacheEntity::class,
        SearchMapPathCacheEntity::class,
        SearchMapPathCacheRevisionEntity::class,
        IncidentSummaryEntity::class,
        SearchRecordingStateEntity::class,
        MarkerPhotoUploadEntity::class
    ],
    version = 12,
    exportSchema = true
)
abstract class SuriMapDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao

    abstract fun syncStatusDao(): SyncStatusDao

    abstract fun localWriteDraftDao(): LocalWriteDraftDao

    abstract fun localMarkerDao(): LocalMarkerDao

    abstract fun offlinePackageInstallationDao(): OfflinePackageInstallationDao

    abstract fun offlinePackageItemStatusDao(): OfflinePackageItemStatusDao

    abstract fun searchMapResponseCacheDao(): SearchMapResponseCacheDao

    abstract fun searchMapPathCacheDao(): SearchMapPathCacheDao

    abstract fun incidentSummaryDao(): IncidentSummaryDao

    abstract fun searchRecordingStateDao(): SearchRecordingStateDao

    abstract fun markerPhotoUploadDao(): MarkerPhotoUploadDao
}

package com.surimap.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SearchMapPathCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchMapPathCacheEntity)

    @Query(
        """
        SELECT path_id, position, body_hash FROM search_map_path_cache
        WHERE incident_id = :incidentId AND op_id = :opId
        ORDER BY position
        """
    )
    suspend fun findVersions(incidentId: String, opId: String): List<SearchMapPathCacheVersion>

    @Query(
        """
        SELECT body_json FROM search_map_path_cache
        WHERE incident_id = :incidentId AND op_id = :opId AND path_id = :pathId
        """
    )
    suspend fun findBody(incidentId: String, opId: String, pathId: String): String?

    @Query(
        """
        DELETE FROM search_map_path_cache
        WHERE incident_id = :incidentId AND op_id = :opId AND path_id = :pathId
        """
    )
    suspend fun delete(incidentId: String, opId: String, pathId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRevision(entity: SearchMapPathCacheRevisionEntity)

    @Query(
        """
        SELECT source_revision FROM search_map_path_cache_revision
        WHERE incident_id = :incidentId AND op_id = :opId
        """
    )
    suspend fun findRevision(incidentId: String, opId: String): String?

    @Query(
        """
        DELETE FROM search_map_path_cache_revision
        WHERE incident_id = :incidentId AND op_id = :opId
        """
    )
    suspend fun deleteRevision(incidentId: String, opId: String)
}

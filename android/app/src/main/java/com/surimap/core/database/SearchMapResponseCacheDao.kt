package com.surimap.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SearchMapResponseCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchMapResponseCacheEntity)

    @Query(
        """
        SELECT * FROM search_map_response_cache
        WHERE incident_id = :incidentId
          AND op_id = :opId
          AND account_id = :accountId
          AND source = :source
        LIMIT 1
        """
    )
    suspend fun find(incidentId: String, opId: String, accountId: String, source: String): SearchMapResponseCacheEntity?

    @Query(
        """
        SELECT source, body_hash, source_revision FROM search_map_response_cache
        WHERE incident_id = :incidentId
          AND op_id = :opId
          AND account_id = :accountId
        """
    )
    suspend fun findVersions(incidentId: String, opId: String, accountId: String): List<SearchMapResponseCacheVersion>

    @Query(
        """
        SELECT op_id FROM search_map_response_cache
        WHERE incident_id = :incidentId
          AND account_id = :accountId
          AND source = :source
        ORDER BY op_id = :opId DESC, updated_at DESC
        LIMIT 1
        """
    )
    suspend fun findOpIdPreferring(opId: String, incidentId: String, accountId: String, source: String): String?

    @Query(
        """
        DELETE FROM search_map_response_cache
        WHERE incident_id = :incidentId
          AND op_id = :opId
          AND account_id = :accountId
          AND source = :source
        """
    )
    suspend fun delete(incidentId: String, opId: String, accountId: String, source: String)
}

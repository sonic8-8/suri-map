package com.surimap.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "search_map_response_cache",
    primaryKeys = ["incident_id", "op_id", "account_id", "source"],
    indices = [
        Index(
            value = ["incident_id", "op_id", "account_id"],
            name = "idx_search_map_response_cache_context"
        )
    ]
)
data class SearchMapResponseCacheEntity(
    @ColumnInfo(name = "incident_id")
    val incidentId: String,
    @ColumnInfo(name = "op_id")
    val opId: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "body_hash")
    val bodyHash: String,
    @ColumnInfo(name = "source_revision")
    val sourceRevision: String,
    @ColumnInfo(name = "body_json")
    val bodyJson: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

// 캐시 행에서 본문을 뺀 값이다. 본문이 커도 크기 오류 없이 조회된다.
data class SearchMapResponseCacheVersion(
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "body_hash")
    val bodyHash: String,
    @ColumnInfo(name = "source_revision")
    val sourceRevision: String
)

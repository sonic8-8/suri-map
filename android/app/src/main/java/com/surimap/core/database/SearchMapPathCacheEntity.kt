package com.surimap.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity

@Entity(
    tableName = "search_map_path_cache",
    primaryKeys = ["incident_id", "op_id", "path_id"]
)
data class SearchMapPathCacheEntity(
    @ColumnInfo(name = "incident_id")
    val incidentId: String,
    @ColumnInfo(name = "op_id")
    val opId: String,
    @ColumnInfo(name = "path_id")
    val pathId: String,
    // 서버 응답에 들어 있던 순서다.
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "body_hash")
    val bodyHash: String,
    @ColumnInfo(name = "body_json")
    val bodyJson: String
)

// 이 행이 있으면 그 수색 차수의 경로가 빠짐없이 저장되어 있다. 경로가 하나도 없는 응답도 이 행으로 구분된다.
@Entity(
    tableName = "search_map_path_cache_revision",
    primaryKeys = ["incident_id", "op_id"]
)
data class SearchMapPathCacheRevisionEntity(
    @ColumnInfo(name = "incident_id")
    val incidentId: String,
    @ColumnInfo(name = "op_id")
    val opId: String,
    @ColumnInfo(name = "source_revision")
    val sourceRevision: String
)

// 경로 행에서 본문을 뺀 값이다. 본문이 커도 크기 오류 없이 조회된다.
data class SearchMapPathCacheVersion(
    @ColumnInfo(name = "path_id")
    val pathId: String,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "body_hash")
    val bodyHash: String
)

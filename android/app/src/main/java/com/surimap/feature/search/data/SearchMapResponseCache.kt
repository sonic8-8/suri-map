package com.surimap.feature.search.data

import android.database.sqlite.SQLiteBlobTooBigException
import androidx.room.withTransaction
import com.surimap.core.database.SearchMapPathCacheEntity
import com.surimap.core.database.SearchMapPathCacheRevisionEntity
import com.surimap.core.database.SearchMapResponseCacheEntity
import com.surimap.core.database.SuriMapDatabase
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

interface SearchMapResponseCache {
    suspend fun read(
        context: SearchMapSessionContext,
        source: String
    ): String?

    suspend fun revisions(context: SearchMapSessionContext): Map<String, String>

    suspend fun upsertIfChanged(
        context: SearchMapSessionContext,
        source: String,
        body: String,
        sourceRevision: String? = null
    )
}

class RoomSearchMapResponseCache(
    private val database: SuriMapDatabase,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) : SearchMapResponseCache {
    private val responseDao = database.searchMapResponseCacheDao()
    private val pathDao = database.searchMapPathCacheDao()

    override suspend fun read(
        context: SearchMapSessionContext,
        source: String
    ): String? {
        val key = context.cacheKeyOrNull() ?: return null
        return if (source == CACHE_SOURCE_SEARCH_PATHS) readPaths(key) else readResponse(key, source)
    }

    override suspend fun revisions(context: SearchMapSessionContext): Map<String, String> {
        val key = context.cacheKeyOrNull() ?: return emptyMap()
        val responseRevisions =
            responseDao.findVersions(key.incidentId, key.opId, key.accountId)
                .associate { version -> version.source to version.sourceRevision }
        val pathRevision = pathDao.findRevision(key.incidentId, key.opId).orEmpty()
        return (responseRevisions + (CACHE_SOURCE_SEARCH_PATHS to pathRevision))
            .filterValues(String::isNotBlank)
    }

    override suspend fun upsertIfChanged(
        context: SearchMapSessionContext,
        source: String,
        body: String,
        sourceRevision: String?
    ) {
        val key = context.cacheKeyOrNull() ?: return
        val normalizedBody = body.takeIf(String::isNotBlank) ?: return
        if (source == CACHE_SOURCE_SEARCH_PATHS) {
            upsertPaths(key, normalizedBody, sourceRevision.orEmpty())
        } else {
            upsertResponse(key, source, normalizedBody, sourceRevision.orEmpty())
        }
    }

    private suspend fun readResponse(key: SearchMapCacheKey, source: String): String? =
        try {
            responseDao.find(key.incidentId, key.opId, key.accountId, source)?.bodyJson
        } catch (_: SQLiteBlobTooBigException) {
            responseDao.delete(key.incidentId, key.opId, key.accountId, source)
            null
        }

    private suspend fun upsertResponse(
        key: SearchMapCacheKey,
        source: String,
        body: String,
        sourceRevision: String
    ) {
        val bodyHash = body.sha256()
        database.withTransaction {
            val current =
                responseDao.findVersions(key.incidentId, key.opId, key.accountId)
                    .firstOrNull { version -> version.source == source }
            if (current?.bodyHash != bodyHash || current.sourceRevision != sourceRevision) {
                responseDao.upsert(
                    SearchMapResponseCacheEntity(
                        incidentId = key.incidentId,
                        opId = key.opId,
                        accountId = key.accountId,
                        source = source,
                        bodyHash = bodyHash,
                        sourceRevision = sourceRevision,
                        bodyJson = body,
                        updatedAt = nowMillis()
                    )
                )
            }
            // CursorWindow 크기는 기기마다 다를 수 있다. 그래서 저장한 행을 다시 읽어 보게 했다. 크기 오류가 난 행은 지워진다.
            readResponse(key, source)
        }
    }

    private suspend fun readPaths(key: SearchMapCacheKey): String? =
        database.withTransaction {
            if (pathDao.findRevision(key.incidentId, key.opId) == null) {
                return@withTransaction null
            }
            val bodies =
                pathDao.findVersions(key.incidentId, key.opId).map { version ->
                    try {
                        pathDao.findBody(key.incidentId, key.opId, version.pathId)
                    } catch (_: SQLiteBlobTooBigException) {
                        pathDao.delete(key.incidentId, key.opId, version.pathId)
                        null
                    }
                }
            if (bodies.any { body -> body == null }) {
                // 경로가 빠진 채로 그려지지 않도록 그 수색 차수의 수색 경로 캐시 전체가 없는 것으로 처리되게 했다.
                pathDao.deleteRevision(key.incidentId, key.opId)
                return@withTransaction null
            }
            bodies.joinToString(separator = ",", prefix = """{"paths":[""", postfix = "]}")
        }

    private suspend fun upsertPaths(
        key: SearchMapCacheKey,
        body: String,
        sourceRevision: String
    ) {
        val paths = withContext(Dispatchers.Default) { pathRowsOrNull(key, body) } ?: return
        database.withTransaction {
            val current = pathDao.findVersions(key.incidentId, key.opId).associateBy { version -> version.pathId }
            paths
                .filterNot { path ->
                    current[path.pathId]?.let { it.position == path.position && it.bodyHash == path.bodyHash } ?: false
                }
                .forEach { path -> pathDao.upsert(path) }
            (current.keys - paths.map { path -> path.pathId }.toSet())
                .forEach { pathId -> pathDao.delete(key.incidentId, key.opId, pathId) }
            pathDao.upsertRevision(
                SearchMapPathCacheRevisionEntity(
                    incidentId = key.incidentId,
                    opId = key.opId,
                    sourceRevision = sourceRevision
                )
            )
        }
    }

    // 경로마다 한 행으로 나눌 수 없는 응답이면 결과는 null이다.
    private fun pathRowsOrNull(key: SearchMapCacheKey, body: String): List<SearchMapPathCacheEntity>? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val paths = root.optJSONArray("paths") ?: root.optJSONArray("items") ?: return null
        val rows =
            List(paths.length()) { index ->
                val path = paths.optJSONObject(index) ?: return null
                val pathId = path.optString("id").takeIf(String::isNotBlank) ?: return null
                val pathBody = path.toString()
                SearchMapPathCacheEntity(
                    incidentId = key.incidentId,
                    opId = key.opId,
                    pathId = pathId,
                    position = index,
                    bodyHash = pathBody.sha256(),
                    bodyJson = pathBody
                )
            }
        return rows.takeIf { rows.distinctBy { row -> row.pathId }.size == rows.size }
    }
}

internal const val CACHE_SOURCE_SEARCH_PATHS = "search_paths"

private data class SearchMapCacheKey(
    val incidentId: String,
    val opId: String,
    val accountId: String
)

private fun SearchMapSessionContext.cacheKeyOrNull(): SearchMapCacheKey? {
    val incidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
    val accountId = accountId?.takeIf(String::isNotBlank) ?: return null
    return SearchMapCacheKey(
        incidentId = incidentId,
        opId = currentOpId.orEmpty(),
        accountId = accountId
    )
}

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
    return "sha256:" + digest.joinToString("") { byte -> "%02x".format(byte) }
}

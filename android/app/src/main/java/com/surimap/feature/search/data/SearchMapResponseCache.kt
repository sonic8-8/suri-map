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
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

interface SearchMapResponseCache {
    // 수색 경로는 이 함수 대신 readPaths로 읽는다.
    suspend fun read(context: SearchMapSessionContext, source: String): String?

    // 수색 경로 본문은 서버 응답 순서대로 하나씩 onPath로 넘어간다.
    // 결과가 false면 읽지 못한 수색 경로가 있거나 캐시가 없는 것이다. 이때는 이미 넘어온 본문도 쓰지 않는다.
    suspend fun readPaths(context: SearchMapSessionContext, onPath: (String) -> Unit): Boolean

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

    override suspend fun read(context: SearchMapSessionContext, source: String): String? {
        val key = context.cacheKeyOrNull() ?: return null
        return readResponse(if (source == CACHE_SOURCE_OVERALL_SEARCH_AREA) overallSearchAreaKey(key) else key, source)
    }

    // 지도 상태로 바꾸는 동안 현장 기록 저장이 기다리지 않도록 전체를 한 트랜잭션으로 묶지 않았다.
    override suspend fun readPaths(context: SearchMapSessionContext, onPath: (String) -> Unit): Boolean {
        val key = context.cacheKeyOrNull() ?: return false
        if (pathDao.findRevision(key.incidentId, key.opId) == null) {
            return false
        }
        val versions = pathDao.findVersions(key.incidentId, key.opId)
        var complete = true
        versions.forEach { version ->
            val body = readPathBody(key, version.pathId)
            if (body == null) {
                complete = false
            } else if (complete) {
                onPath(body)
            }
        }
        // 읽는 동안 새 응답이 저장됐으면 두 응답의 수색 경로가 섞였을 수 있다.
        return complete && pathDao.findVersions(key.incidentId, key.opId) == versions
    }

    override suspend fun revisions(context: SearchMapSessionContext): Map<String, String> {
        val key = context.cacheKeyOrNull() ?: return emptyMap()
        val overallKey = overallSearchAreaKey(key)
        val versions =
            responseDao.findVersions(key.incidentId, key.opId, key.accountId) +
                if (overallKey == key) {
                    emptyList()
                } else {
                    responseDao.findVersions(overallKey.incidentId, overallKey.opId, overallKey.accountId)
                        .filter { version -> version.source == CACHE_SOURCE_OVERALL_SEARCH_AREA }
                }
        val responseRevisions = versions.associate { version -> version.source to version.sourceRevision }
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

    // 사건 전체 구역은 수색 차수가 바뀌어도 이어진다. 새 수색 차수로 저장한 값이 없으면 같은 사건에서 마지막에 저장한 값을 쓴다.
    private suspend fun overallSearchAreaKey(key: SearchMapCacheKey): SearchMapCacheKey = key.copy(
        opId =
        responseDao.findOpIdPreferring(
            opId = key.opId,
            incidentId = key.incidentId,
            accountId = key.accountId,
            source = CACHE_SOURCE_OVERALL_SEARCH_AREA
        ) ?: key.opId
    )

    private suspend fun readResponse(key: SearchMapCacheKey, source: String): String? = try {
        responseDao.find(key.incidentId, key.opId, key.accountId, source)?.bodyJson
    } catch (_: SQLiteBlobTooBigException) {
        responseDao.delete(key.incidentId, key.opId, key.accountId, source)
        null
    }

    private suspend fun upsertResponse(key: SearchMapCacheKey, source: String, body: String, sourceRevision: String) {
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

    private suspend fun readPathBody(key: SearchMapCacheKey, pathId: String): String? = try {
        pathDao.findBody(key.incidentId, key.opId, pathId)
    } catch (_: SQLiteBlobTooBigException) {
        // 수색 경로가 빠진 채로 그려지지 않도록 그 수색 차수의 수색 경로 캐시 전체가 없는 것으로 처리되게 했다.
        database.withTransaction {
            pathDao.delete(key.incidentId, key.opId, pathId)
            pathDao.deleteRevision(key.incidentId, key.opId)
        }
        null
    }

    private suspend fun upsertPaths(key: SearchMapCacheKey, body: String, sourceRevision: String) {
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
        val rows = mutableListOf<SearchMapPathCacheEntity>()
        var valid = true
        val parsed =
            forEachSearchPath(body) { path ->
                val pathId = path?.optString("id")?.takeIf(String::isNotBlank)
                if (path == null || pathId == null) {
                    valid = false
                    return@forEachSearchPath
                }
                val pathBody = path.toString()
                rows +=
                    SearchMapPathCacheEntity(
                        incidentId = key.incidentId,
                        opId = key.opId,
                        pathId = pathId,
                        position = rows.size,
                        bodyHash = pathBody.sha256(),
                        bodyJson = pathBody
                    )
            }
        return rows.takeIf { parsed && valid && rows.distinctBy { row -> row.pathId }.size == rows.size }
    }
}

internal const val CACHE_SOURCE_SEARCH_PATHS = "search_paths"
internal const val CACHE_SOURCE_OVERALL_SEARCH_AREA = "overall_search_area"
internal const val CACHE_SOURCE_LIVE_MARKERS = "live_markers"
internal const val CACHE_SOURCE_INITIAL_MARKERS = "initial_markers"

// 응답 전체를 한 번에 JSONObject로 만들면 OOM이 날 수 있다. 그래서 수색 경로를 하나씩 해석하게 했다.
// 결과가 false면 JSON이 잘못됐거나 수색 경로 목록이 없는 응답이다. 이때는 이미 넘어온 수색 경로도 쓰지 않는다.
internal fun forEachSearchPath(body: String, onPath: (JSONObject?) -> Unit): Boolean = try {
    val tokener = JSONTokener(body)
    var found = false
    tokener.forEachElement(open = '{', close = '}') {
        val name = tokener.nextValue()
        tokener.expect(':')
        val isArray = tokener.nextClean() == '['
        tokener.back()
        if (!found && isArray && (name == "paths" || name == "items")) {
            found = true
            tokener.forEachElement(open = '[', close = ']') { onPath(tokener.nextValue() as? JSONObject) }
        } else {
            tokener.nextValue()
        }
    }
    found
} catch (_: JSONException) {
    false
}

private fun JSONTokener.forEachElement(open: Char, close: Char, readElement: () -> Unit) {
    expect(open)
    if (nextClean() == close) return
    back()
    while (true) {
        readElement()
        when (nextClean()) {
            ',' -> Unit
            close -> return
            else -> throw syntaxError("Expected ',' or '$close'")
        }
    }
}

private fun JSONTokener.expect(expected: Char) {
    if (nextClean() != expected) throw syntaxError("Expected '$expected'")
}

private data class SearchMapCacheKey(val incidentId: String, val opId: String, val accountId: String)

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

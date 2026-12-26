package com.surimap.feature.marker.data

import com.surimap.core.database.LocalMarkerDao
import com.surimap.core.database.LocalMarkerEntity
import com.surimap.core.marker.MarkerReadQuery
import com.surimap.core.marker.MarkerRepository
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.feature.marker.ui.MarkerDetailPhotoStatus
import com.surimap.feature.marker.ui.MarkerDetailPhotoUiState
import com.surimap.feature.marker.ui.MarkerDetailUiState
import com.surimap.feature.marker.ui.MarkerSaveStatus
import com.surimap.feature.marker.ui.MarkerType
import com.surimap.feature.search.data.CACHE_SOURCE_INITIAL_MARKERS
import com.surimap.feature.search.data.CACHE_SOURCE_LIVE_MARKERS
import com.surimap.feature.search.data.SearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class MarkerDetailSessionContext(
    val incidentId: String?,
    val opId: String?,
    val policePhoneId: String?,
    val accountId: String?,
    val markerId: String?,
    val onDuty: Boolean
)

class MarkerDetailStateLoader(
    private val responseCache: SearchMapResponseCache? = null,
    private val localMarkerDao: LocalMarkerDao? = null,
    private val markerRead: suspend (MarkerReadQuery) -> SuriMapApiResponse = { query ->
        MarkerRepository().listMarkers(query)
    }
) {
    // 서버 응답을 수색 지도 캐시에 저장한 뒤 로컬 자료로 화면 상태를 만든다. 서버 조회가 실패하면 저장해 둔 자료가 쓰인다.
    suspend fun load(context: MarkerDetailSessionContext): MarkerDetailUiState {
        val markerId =
            context.markerId?.takeIf(String::isNotBlank) ?: return MarkerDetailUiState.unavailable("marker-id-missing")
        val incidentId =
            context.incidentId?.takeIf(String::isNotBlank) ?: return MarkerDetailUiState.unavailable(markerId)
        val serverBody = readServerMarkers(context, incidentId)
        if (serverBody != null) {
            saveServerMarkers(context, serverBody)
        }
        return localState(context, incidentId, markerId, serverBody) ?: MarkerDetailUiState.unavailable(markerId)
    }

    suspend fun cached(context: MarkerDetailSessionContext): MarkerDetailUiState? {
        val markerId = context.markerId?.takeIf(String::isNotBlank) ?: return null
        val incidentId = context.incidentId?.takeIf(String::isNotBlank) ?: return null
        return localState(context, incidentId, markerId, serverBody = null)
    }

    private suspend fun readServerMarkers(context: MarkerDetailSessionContext, incidentId: String): String? {
        val response =
            try {
                markerRead(MarkerReadQuery(incidentId = incidentId, opId = context.opId?.takeIf(String::isNotBlank)))
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                return null
            }
        return response.body?.takeIf { body -> response.isSuccessful && body.markers(LIVE_MARKER_FIELDS) != null }
    }

    // revision을 그대로 두면 수색 지도에서는 서버의 revision이 바뀌었을 때만 마커를 다시 받는다.
    private suspend fun saveServerMarkers(context: MarkerDetailSessionContext, body: String) {
        val cache = responseCache ?: return
        val mapContext = context.toSearchMapContext()
        cache.upsertIfChanged(
            context = mapContext,
            source = CACHE_SOURCE_LIVE_MARKERS,
            body = body,
            sourceRevision = cache.revisions(mapContext)[CACHE_SOURCE_LIVE_MARKERS]
        )
    }

    // 응답이 너무 커서 캐시에 남지 않으면 방금 받은 응답이 쓰인다.
    private suspend fun localState(
        context: MarkerDetailSessionContext,
        incidentId: String,
        markerId: String,
        serverBody: String?
    ): MarkerDetailUiState? {
        val mapContext = context.toSearchMapContext()
        val liveBody = responseCache?.read(mapContext, CACHE_SOURCE_LIVE_MARKERS) ?: serverBody
        val markers =
            if (liveBody != null) {
                liveBody.markers(LIVE_MARKER_FIELDS)
            } else {
                responseCache?.read(mapContext, CACHE_SOURCE_INITIAL_MARKERS)?.markers(INITIAL_MARKER_FIELDS)
            }
        return markers?.findMarker(markerId)?.toDetailState(context)
            ?: localMarkerState(context, incidentId, markerId, includeAcked = serverBody == null)
    }

    // 전송을 마친 마커는 서버 응답이 없을 때만 찾는다. 서버 응답에 없으면 서버에서 지워진 마커다.
    private suspend fun localMarkerState(
        context: MarkerDetailSessionContext,
        incidentId: String,
        markerId: String,
        includeAcked: Boolean
    ): MarkerDetailUiState? {
        val policePhoneId = context.policePhoneId?.takeIf(String::isNotBlank) ?: return null
        val marker =
            localMarkerDao?.findVisibleToAccount(markerId, incidentId, policePhoneId, context.accountId, includeAcked)
                ?: return null
        // 업무폰에만 있는 자료에는 서버 버전이 없어 수정하거나 삭제할 수 없다.
        return marker.toMarkerJson(context.accountId).toDetailState(context).copy(canEditByContext = false)
    }

    private fun MarkerDetailSessionContext.toSearchMapContext(): SearchMapSessionContext = SearchMapSessionContext(
        incidentId = incidentId,
        currentOpId = opId,
        currentDutyShiftId = null,
        policePhoneId = policePhoneId,
        accountId = accountId
    )

    private fun String.markers(fields: List<String>): JSONArray? {
        val root = runCatching { JSONObject(this) }.getOrNull() ?: return null
        return fields.firstNotNullOfOrNull(root::optJSONArray)
    }

    private fun JSONArray.findMarker(markerId: String): JSONObject? = (0 until length())
        .mapNotNull(::optJSONObject)
        .firstOrNull { marker ->
            marker.optString("id") == markerId && !marker.optString("status").equals("DELETED", ignoreCase = true)
        }

    private fun LocalMarkerEntity.toMarkerJson(accountId: String?): JSONObject = JSONObject()
        .put("id", localMarkerId)
        .put("accountId", accountId.orEmpty())
        .put("type", type)
        .put("status", syncStatus)
        .put("location", JSONObject().put("type", "Point").put("coordinates", JSONArray(listOf(lon, lat))))
        .put("memo", memo.orEmpty())
        .put("occurredAt", Instant.ofEpochMilli(createdAtMillis).toString())

    private fun JSONObject.toDetailState(context: MarkerDetailSessionContext): MarkerDetailUiState {
        val markerId = optString("id")
        val markerType = markerType()
        val coordinates = pointCoordinates()
        val markerAccountId = optString("accountId")
        val accountId = markerAccountId.ifBlank { "account-unknown" }
        // 마커를 작성한 계정으로 로그인했을 때만 수정할 수 있다. 같은 업무폰이라도 다른 계정이 작성한 마커는 읽기 전용이다.
        val canEdit = context.onDuty && markerAccountId.isNotBlank() && markerAccountId == context.accountId
        val version = optLong("version", 0L)
        return MarkerDetailUiState(
            markerId = markerId,
            markerType = markerType,
            title = markerType.label,
            memo = optString("memo"),
            version = version,
            lon = coordinates?.first,
            lat = coordinates?.second,
            createdByAccountId = accountId,
            securityContextAccountId = context.accountId.orEmpty(),
            canManageAllMarkers = false,
            canEditByContext = canEdit,
            accountLabel = accountId.toSafeAccountLabel(),
            locationLabel = coordinates?.let { (lon, lat) ->
                "${String.format(Locale.US, "%.6f", lat)}, ${String.format(Locale.US, "%.6f", lon)}"
            } ?: "위치 미확인",
            occurredAtLabel = optString("occurredAt").ifBlank { "시각 미확인" },
            versionLabel = version.toVersionLabel(),
            syncLabel = optString("status").toMarkerSyncLabel(),
            mutationStatus = MarkerSaveStatus.Editing,
            photos = photoStates(),
            showDeleteConfirm = false
        )
    }

    private fun JSONObject.markerType(): MarkerType {
        val value = optString("type")
        return MarkerType.entries.firstOrNull { it.apiValue == value } ?: MarkerType.NOTE
    }

    private fun JSONObject.pointCoordinates(): Pair<Double, Double>? {
        val location = optJSONObject("location") ?: optJSONObject("geometry") ?: return null
        if (!location.optString("type").equals("Point", ignoreCase = true)) {
            return null
        }
        val coordinates = location.optJSONArray("coordinates") ?: return null
        if (coordinates.length() < 2) {
            return null
        }
        val lon = coordinates.optDouble(0)
        val lat = coordinates.optDouble(1)
        if (!lon.isFinite() || !lat.isFinite()) {
            return null
        }
        return lon to lat
    }

    private fun JSONObject.photoStates(): List<MarkerDetailPhotoUiState> {
        val photos = optJSONArray("photoSummary") ?: return emptyList()
        return buildList {
            repeat(photos.length()) { index ->
                val photo = photos.optJSONObject(index) ?: return@repeat
                add(
                    MarkerDetailPhotoUiState(
                        photoId = photo.optString("photoId").ifBlank { "photo-$index" },
                        label = "사진 ${index + 1}",
                        status = photo.optString("status").toPhotoStatus(),
                        progress = 1f,
                        contentType = photo.optString("contentType").ifBlank { null },
                        sizeBytes = photo.optLongOrNull("sizeBytes"),
                        attachedAtLabel = photo.optString("attachedAt").ifBlank { null },
                        photoUrl = photo.optString("photoUrl").ifBlank { null },
                        thumbnailUrl = photo.optString("thumbnailUrl").ifBlank { null }
                    )
                )
            }
        }
    }

    private fun String.toPhotoStatus(): MarkerDetailPhotoStatus = when (uppercase()) {
        "ATTACHING", "PENDING" -> MarkerDetailPhotoStatus.Attaching
        "DELETING" -> MarkerDetailPhotoStatus.Deleting
        "FAILED", "FAILED_FINAL", "FAILED_RETRYABLE" -> MarkerDetailPhotoStatus.Failed
        else -> MarkerDetailPhotoStatus.Attached
    }

    private companion object {
        val LIVE_MARKER_FIELDS = listOf("markers", "items")
        val INITIAL_MARKER_FIELDS = listOf("initialMarkers", "markers")
    }
}

private fun String.toSafeAccountLabel(): String = if (isBlank()) {
    "기록자 미확인"
} else if (startsWith("acct-", ignoreCase = true) || isUuidLike()) {
    "현장 요원"
} else {
    this
}

private fun String.isUuidLike(): Boolean =
    matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"))

private fun Long.toVersionLabel(): String = if (this > 0L) {
    "수정 이력 ${this}회"
} else {
    "수정 이력 없음"
}

private fun String.toMarkerSyncLabel(): String = when (uppercase()) {
    "ACTIVE", "ACKED", "SYNCED" -> "동기화"
    "PENDING", "PENDING_SYNC", "PENDING_LOCAL", "PENDING_SEND", "SENDING" -> "전송 대기"
    "FAILED", "FAILED_RETRYABLE", "FAILED_FINAL" -> "전송 확인 필요"
    else -> ifBlank { "조회됨" }
}

private fun JSONObject.optLongOrNull(name: String): Long? = if (has(name) && !isNull(name)) {
    optLong(name)
} else {
    null
}

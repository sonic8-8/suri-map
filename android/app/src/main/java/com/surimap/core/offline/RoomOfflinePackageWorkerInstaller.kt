package com.surimap.core.offline

import android.content.Context
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.database.SuriMapDatabaseProvider
import com.surimap.core.map.OfflineTileCache
import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.network.NoAccessTokenProvider
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

class RoomOfflinePackageWorkerInstaller(
    private val database: SuriMapDatabase,
    private val repository: OfflinePackageRepository,
    private val fetchBytes: suspend (OfflinePackageDownloadItem) -> ByteArray,
    private val offlineTileCache: OfflineTileCache? = null,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) : OfflinePackageWorkerInstaller {

    override suspend fun install(request: OfflinePackageWorkerInstallRequest): OfflinePackageInstallResult {
        val manifest =
            try {
                repository.manifest(
                    OfflinePackageManifestQuery(
                        incidentId = request.incidentId,
                        policePhoneId = request.policePhoneId
                    )
                )
            } catch (_: IOException) {
                return OfflinePackageInstallResult.Retry
            }
        if (!manifest.isSuccessful) {
            // 토큰 서버에 연결되지 않아 갱신하지 못하면 토큰 없이 요청하므로 401이 온다.
            return if (manifest.couldNotCheckManifest() || manifest.statusCode == 401) {
                OfflinePackageInstallResult.Retry
            } else {
                OfflinePackageInstallResult.Stopped
            }
        }
        val plan = OfflinePackageDownloadPlan.fromManifestJson(manifest.body)
            ?: return OfflinePackageInstallResult.Stopped

        val installer =
            OfflinePackageItemInstaller(
                fetchBytes = fetchBytes,
                persistDownloadedBytes = { item, bytes ->
                    if (item.itemType in MAP_FILE_ITEM_TYPES) {
                        offlineTileCache?.writeTile(
                            itemKey = item.itemKey,
                            downloadUrl = item.downloadUrl,
                            bytes = bytes
                        )
                    }
                },
                persistItemStatuses = {}
            )
        val statuses =
            installer.install(plan.installCommand(request.incidentId, request.policePhoneId))
        val updatedAt = nowMillis()
        persistProgress(progressCommand(request, plan, updatedAt), statuses, updatedAt)
        return if (statuses.allMapFilesDownloaded()) {
            OfflinePackageInstallResult.Installed
        } else {
            OfflinePackageInstallResult.Retry
        }
    }

    private fun List<OfflinePackageItemStatus>.allMapFilesDownloaded(): Boolean =
        any { it.itemType == "TILE" && it.status == "DOWNLOADED" } &&
            any { it.itemType == "STYLE" && it.status == "DOWNLOADED" } &&
            OfflinePackageInstallationAggregate.of(this).readyForOfflineUse

    private suspend fun persistProgress(
        command: OfflinePackageInstallationProgressCommand,
        statuses: List<OfflinePackageItemStatus>,
        updatedAt: Long
    ) {
        database.offlinePackageItemStatusDao().upsertAll(
            statuses.map { status -> status.toOfflinePackageItemStatusEntity(updatedAt) }
        )
        val installationDao = database.offlinePackageInstallationDao()
        installationDao.upsert(
            command.toOfflinePackageInstallationEntity(
                aggregate = OfflinePackageInstallationAggregate.of(statuses),
                updatedAt = updatedAt,
                readyManifestVersion =
                if (statuses.allMapFilesDownloaded()) {
                    command.manifestVersion
                } else {
                    installationDao.find(command.incidentId, command.policePhoneId)?.readyManifestVersion
                }
            )
        )
    }

    private fun progressCommand(
        request: OfflinePackageWorkerInstallRequest,
        plan: OfflinePackageDownloadPlan,
        updatedAt: Long
    ): OfflinePackageInstallationProgressCommand = OfflinePackageInstallationProgressCommand(
        incidentId = request.incidentId,
        policePhoneId = request.policePhoneId,
        manifestId = plan.manifestId,
        manifestVersion = plan.manifestVersion,
        version = updatedAt
    )

    companion object {
        private val MAP_FILE_ITEM_TYPES = setOf("TILE", "STYLE", "GLYPH")

        fun fromContext(
            context: Context,
            apiBaseUrl: String,
            accessTokenProvider: AccessTokenProvider = NoAccessTokenProvider
        ): RoomOfflinePackageWorkerInstaller {
            val database = SuriMapDatabaseProvider.database(context)
            val fetcher =
                OfflinePackageHttpByteFetcher(
                    apiBaseUrl = apiBaseUrl,
                    accessTokenProvider = accessTokenProvider
                )
            return RoomOfflinePackageWorkerInstaller(
                database = database,
                repository =
                OfflinePackageRepository(
                    apiClient = slowManifestApiClient(apiBaseUrl),
                    accessTokenProvider = accessTokenProvider
                ),
                fetchBytes = fetcher::fetch,
                offlineTileCache = OfflineTileCache.fromContext(context)
            )
        }
    }
}

class OfflinePackageHttpByteFetcher(
    private val apiBaseUrl: String,
    private val accessTokenProvider: AccessTokenProvider = NoAccessTokenProvider,
    private val callFactory: Call.Factory = OkHttpClient()
) {
    suspend fun fetch(item: OfflinePackageDownloadItem): ByteArray = withContext(Dispatchers.IO) {
        val downloadUrl = item.downloadUrl?.takeIf(String::isNotBlank)
            ?: throw IOException("download_url_required")
        val request =
            Request.Builder()
                .url(resolveDownloadUrl(item, downloadUrl))
                .header("X-Client-Channel", "APP")
        accessTokenProvider.accessToken()
            ?.takeIf(String::isNotBlank)
            ?.let { token ->
                request.header(
                    "Authorization",
                    if (token.startsWith("Bearer ")) token else "Bearer $token"
                )
            }
        val response = callFactory.newCall(request.build()).execute()
        response.use {
            if (!it.isSuccessful) {
                throw IOException("tile_unavailable")
            }
            it.body.bytes()
        }
    }

    private fun resolveDownloadUrl(item: OfflinePackageDownloadItem, downloadUrl: String): String {
        if (downloadUrl.startsWith("http://") || downloadUrl.startsWith("https://")) {
            return downloadUrl
        }
        val tileBaseUrl = apiBaseUrl.trimEnd('/').removeSuffix("/api")
        if (downloadUrl.startsWith("local://tiles/")) {
            return tileBaseUrl + item.canonicalTilePathFromItemKey()
        }
        val path = if (downloadUrl.startsWith("/")) downloadUrl else "/$downloadUrl"
        return tileBaseUrl + path
    }

    private fun OfflinePackageDownloadItem.canonicalTilePathFromItemKey(): String {
        val parts = itemKey.split(":")
        if (parts.size == 5 && parts[0] == "tile") {
            val (_, style, z, x, y) = parts
            return "/tiles/$style/$z/$x/$y.pbf"
        }
        throw IOException("tile_url_unresolvable")
    }
}

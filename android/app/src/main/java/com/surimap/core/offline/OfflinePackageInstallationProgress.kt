package com.surimap.core.offline

data class OfflinePackageInstallationProgressCommand(
    val incidentId: String,
    val policePhoneId: String,
    val manifestId: String,
    val manifestVersion: Int,
    val version: Long
)

data class OfflinePackageInstallationAggregate(
    val status: String,
    val totalItems: Int,
    val completedItems: Int,
    val failedItems: Int,
    val failedItemKeys: List<String>,
    val readyForOfflineUse: Boolean
) {
    companion object {
        fun of(items: List<OfflinePackageItemStatus>): OfflinePackageInstallationAggregate {
            val totalItems = items.size
            val completedItems = items.count { item -> item.status.isCompletePackageItemStatus() }
            val failedItemKeys = items
                .filter { item -> item.status == "FAILED" }
                .map(OfflinePackageItemStatus::itemKey)
            val failedItems = failedItemKeys.size
            val status =
                when {
                    totalItems == 0 -> "NOT_STARTED"
                    completedItems == totalItems -> "READY"
                    failedItems == totalItems -> "FAILED"
                    failedItems > 0 || completedItems > 0 -> "PARTIAL"
                    items.any(OfflinePackageItemStatus::hasByteProgress) -> "DOWNLOADING"
                    else -> "NOT_STARTED"
                }

            return OfflinePackageInstallationAggregate(
                status = status,
                totalItems = totalItems,
                completedItems = completedItems,
                failedItems = failedItems,
                failedItemKeys = failedItemKeys,
                readyForOfflineUse = status == "READY"
            )
        }
    }
}

private fun String.isCompletePackageItemStatus(): Boolean = this == "DOWNLOADED" || this == "SKIPPED"

private fun OfflinePackageItemStatus.hasByteProgress(): Boolean =
    bytesTotal != null && bytesTotal > 0L && (bytesDownloaded ?: 0L) > 0L

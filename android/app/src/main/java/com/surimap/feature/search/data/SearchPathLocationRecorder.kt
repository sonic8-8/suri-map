package com.surimap.feature.search.data

import com.surimap.core.location.GpsLocationFix
import com.surimap.core.location.LocationUpdates
import com.surimap.core.location.LocationUpdatesHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SearchPathLocationRecorder(
    private val locationUpdates: LocationUpdates,
    private val batchRecorder: SearchPathGpsBatchRecorder,
    private val coroutineScope: CoroutineScope,
    private val onFix: (GpsLocationFix) -> Unit = {}
) {
    private var activeRecording: ActiveRecording? = null
    private var locationUpdatesHandle: LocationUpdatesHandle? = null
    private var lastRecordJob: Job? = null
    private val recordingMutex = Mutex()

    suspend fun start(context: SearchPathWriteContext, searchPathId: String?) = recordingMutex.withLock {
        val pathId = searchPathId?.takeIf(String::isNotBlank) ?: return@withLock
        val nextRecording = ActiveRecording(context = context, searchPathId = pathId)
        if (activeRecording == nextRecording) {
            return@withLock
        }

        stopRecording()
        activeRecording = nextRecording
        locationUpdatesHandle =
            locationUpdates.start { fix ->
                if (activeRecording != nextRecording) {
                    return@start
                }
                onFix(fix)
                val previousRecordJob = lastRecordJob
                lastRecordJob = coroutineScope.launch {
                    previousRecordJob?.join()
                    batchRecorder.recordFix(context, pathId, fix)
                }
            }
    }

    suspend fun stop() = recordingMutex.withLock { stopRecording() }

    // 수색 차수가 바뀐 사건에서 이전 수색 차수(opId)의 기록만 멈춘다. 다른 사건이나 새 수색 차수의 기록은 그대로 이어진다.
    // opId가 null이면 수색 차수가 없던 사건의 기록만 멈춘다.
    suspend fun stopRecordingOf(incidentId: String, opId: String?): Boolean = recordingMutex.withLock {
        val context = activeRecording?.context
        if (context?.incidentId != incidentId || context.opId != opId) {
            return@withLock false
        }
        stopRecording()
        true
    }

    private suspend fun stopRecording() {
        val previousRecording = detach() ?: return
        val pendingRecordJob = lastRecordJob
        lastRecordJob = null
        withContext(NonCancellable) {
            finish(previousRecording, pendingRecordJob)
        }
    }

    private fun detach(): ActiveRecording? {
        val previousRecording = activeRecording ?: return null
        locationUpdatesHandle?.stop()
        locationUpdatesHandle = null
        activeRecording = null
        return previousRecording
    }

    private suspend fun finish(recording: ActiveRecording, pendingRecordJob: Job?) {
        pendingRecordJob?.join()
        batchRecorder.flushAll(recording.context, recording.searchPathId)
    }

    private data class ActiveRecording(val context: SearchPathWriteContext, val searchPathId: String)
}

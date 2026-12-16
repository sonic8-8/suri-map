package com.surimap.core.offline

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// 사건 화면을 쓰는 동안 새 버전을 알아내어 백그라운드에서 받는지 확인한다.
@RunWith(RobolectricTestRunner::class)
class OfflinePackageVersionWatcherTest {
    private var readyVersion: Int? = 1
    private var serverVersion = 1
    private var connected = true
    private var manifestRequests = 0
    private var scheduledDownloads = 0
    private val watcher =
        OfflinePackageVersionWatcher(
            readyManifestVersion = { readyVersion },
            mapRevisions = {
                if (!connected) throw SuriMapNetworkException(IOException("network lost"))
                SuriMapApiResponse(
                    200,
                    """{"sources":[{"source":"live_markers","revision":"m"},
                        {"source":"initial_markers","revision":"manifest-$serverVersion"}]}""",
                    null
                )
            },
            manifest = {
                manifestRequests += 1
                SuriMapApiResponse(200, """{"manifestVersion":$serverVersion}""", null)
            },
            scheduleDownload = { scheduledDownloads += 1 }
        )

    @Test
    fun unchangedVersionSchedulesNothingAndReadsManifestOnce() = runBlocking {
        watcher.check()
        watcher.check()

        assertEquals(0, scheduledDownloads)
        assertEquals(1, manifestRequests)
    }

    @Test
    fun newVersionIsScheduledUntilItIsReady() = runBlocking {
        watcher.check()
        serverVersion = 2
        watcher.check()
        watcher.check()
        assertEquals(2, scheduledDownloads)

        readyVersion = 2
        watcher.check()
        watcher.check()

        assertEquals(2, scheduledDownloads)
    }

    @Test
    fun versionChangedWhileDisconnectedIsScheduledAfterReconnect() = runBlocking {
        watcher.check()
        connected = false
        serverVersion = 2
        watcher.check()
        assertEquals(0, scheduledDownloads)

        connected = true
        watcher.check()

        assertEquals(1, scheduledDownloads)
    }
}

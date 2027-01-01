package com.surimap.core.sync

import androidx.room.Room
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.surimap.core.database.OutboxDao
import com.surimap.core.database.OutboxEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.operationIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConcurrentOutboxReplayTest {
    private lateinit var database: SuriMapDatabase
    private var nowMillis = System.currentTimeMillis()

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SuriMapDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor(Runnable::run)
                .setTransactionExecutor(Runnable::run)
                .build()
    }

    @After
    fun tearDown() {
        LocalSyncRuntime.outboxReplay = null
        database.close()
    }

    @Test
    fun overlappingReplayDoesNotSendGpsBeforeSearchPathStart() = runBlocking {
        // given
        enqueue("start", 1L)
        enqueue("gps", 2L)
        val saved = mutableListOf<String>()
        val startIsBeingSent = CompletableDeferred<Unit>()
        lateinit var overlapping: Job
        val overlappingReplay = replay(beforeFirstSend = { startIsBeingSent.await() }) { row ->
            saved += row.idempotencyKey
            SendResult.ACKED
        }
        val replay = replay(
            beforeFirstSend = { overlapping = launch(Dispatchers.Unconfined) { flush(overlappingReplay) } }
        ) { row ->
            startIsBeingSent.complete(Unit)
            saved += row.idempotencyKey
            SendResult.ACKED
        }

        // when
        flush(replay)
        overlapping.join()

        // then
        assertEquals(listOf("start", "gps"), saved)
    }

    @Test
    fun overlappingReplayDoesNotSendSearchPathEndBeforeGps() = runBlocking {
        // given
        enqueue("gps-1", 1L)
        enqueue("gps-2", 2L)
        enqueue("end", 3L)
        val saved = mutableListOf<String>()
        val firstGpsIsBeingSent = CompletableDeferred<Unit>()
        val endIsSaved = CompletableDeferred<Unit>()
        lateinit var overlapping: Job
        val overlappingReplay = replay(beforeFirstSend = { firstGpsIsBeingSent.await() }) { row ->
            endIsSaved.await()
            saved += row.idempotencyKey
            SendResult.ACKED
        }
        val replay = replay(
            beforeFirstSend = { overlapping = launch(Dispatchers.Unconfined) { flush(overlappingReplay) } }
        ) { row ->
            firstGpsIsBeingSent.complete(Unit)
            saved += row.idempotencyKey
            if (row.idempotencyKey == "end") {
                endIsSaved.complete(Unit)
            }
            SendResult.ACKED
        }

        // when
        flush(replay)
        overlapping.join()

        // then
        assertEquals(listOf("gps-1", "gps-2", "end"), saved)
    }

    @Test
    fun workerSendsRecordAgainAfterOverlappingImmediateReplayFails() = runBlocking {
        // given
        enqueue("marker", 1L)
        val markerIsBeingSent = CompletableDeferred<Unit>()
        lateinit var worker: Deferred<ListenableWorker.Result>
        val workerReplay = replay(beforeFirstSend = { markerIsBeingSent.await() }) { SendResult.ACKED }
        val immediateReplay = replay(
            beforeFirstSend = { worker = async(Dispatchers.Unconfined) { runWorker(workerReplay) } }
        ) {
            markerIsBeingSent.complete(Unit)
            SendResult.RETRYABLE_FAILURE
        }

        // when
        flush(immediateReplay)
        val overlappingResult = worker.await()
        nowMillis += 60_000L
        val nextResult = runWorker(workerReplay)

        // then
        assertEquals(ListenableWorker.Result.retry(), overlappingResult)
        assertEquals(ListenableWorker.Result.success(), nextResult)
        assertEquals(OutboxStatus.ACKED.name, row("marker").idempotencyStatus)
    }

    @Test
    fun workerSendsRecordAgainAfterImmediateReplayIsCancelled() = runBlocking {
        // given
        enqueue("marker", 1L)
        val workerReplay = replay { SendResult.ACKED }
        val immediate = launch(Dispatchers.Unconfined) { flush(replay { awaitCancellation() }) }
        val worker = async(Dispatchers.Unconfined) { runWorker(workerReplay) }

        // when
        immediate.cancelAndJoin()
        val overlappingResult = worker.await()
        nowMillis += 60_000L
        val nextResult = runWorker(workerReplay)

        // then
        assertEquals(ListenableWorker.Result.retry(), overlappingResult)
        assertEquals(ListenableWorker.Result.success(), nextResult)
        assertEquals(OutboxStatus.ACKED.name, row("marker").idempotencyStatus)
    }

    @Test
    fun workerSendsRecordAgainAfterCancelledResend() = runBlocking {
        // given
        enqueue("marker", 1L)
        saveFailed("marker") { it.copy(firstAttemptAt = nowMillis - 120_000L, nextAttemptAt = nowMillis) }
        val immediate = launch(Dispatchers.Unconfined) { flush(replay { awaitCancellation() }) }

        // when
        immediate.cancelAndJoin()
        val result = runWorker(replay { SendResult.ACKED })

        // then
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(OutboxStatus.ACKED.name, row("marker").idempotencyStatus)
    }

    @Test
    fun replayDoesNotAskForRetryWhenWaitingCannotSendRecord() = runBlocking {
        // given
        enqueue("clock", 1L)
        enqueue("login", 2L)
        enqueue("closed", 3L)
        saveFailed("clock") { it.copy(clockSyncedAt = 0L, nextAttemptAt = nowMillis + 10_000L) }
        saveFailed("login") { it.copy(lastError = "http_401") }
        saveFailed("closed") { it.copy(incidentClosedAt = it.clientRequestedAt + 1_000L) }

        // when
        val result = flush(replay { SendResult.ACKED })

        // then
        assertEquals(0, result.attemptedCount)
        assertFalse(result.shouldRetry)
    }

    @Test
    fun manualRetryKeepsRecordAckedAfterItWasRead() = runBlocking {
        val changes: List<(OutboxEntity) -> OutboxEntity> =
            listOf(
                { it },
                { it.copy(clockSyncedAt = 0L) },
                { it.copy(incidentClosedAt = it.clientRequestedAt - 1_000L) }
            )
        changes.forEachIndexed { index, change ->
            // given
            val key = "acked-$index"
            enqueue(key, index + 1L)
            saveFailed(key, change)

            // when
            val result = requeueAfterRead(key) { read ->
                database.outboxDao().upsert(read.copy(idempotencyStatus = OutboxStatus.ACKED.name))
            }

            // then
            assertEquals(OutboxRequeueResult.NOT_RETRYABLE, result)
            assertEquals(OutboxStatus.ACKED.name, row(key).idempotencyStatus)
        }
    }

    @Test
    fun manualRetryDoesNotRecreateRecordDeletedAfterItWasRead() = runBlocking {
        // given
        enqueue("deleted", 1L)
        saveFailed("deleted") { it }

        // when
        val result = requeueAfterRead("deleted") { read ->
            database.outboxDao().deleteUnsentRecord(read.outboxId, listOf(OutboxStatus.FAILED_RETRYABLE.name))
        }

        // then
        assertEquals(OutboxRequeueResult.NOT_RETRYABLE, result)
        assertNull(database.outboxDao().findByIdempotencyKey("deleted"))
    }

    private fun replay(
        beforeFirstSend: suspend () -> Unit = {},
        send: suspend (OutboxEntity) -> SendResult
    ): RoomOutboxReplay = RoomOutboxReplay(
        outboxDao = database.outboxDao(),
        senderForAuthor = {
            beforeFirstSend()
            AuthorOutboxSender.Ready(OutboxSender { row -> send(row) })
        },
        photoUploads = null,
        nowMillis = { nowMillis }
    )

    private suspend fun flush(replay: OutboxReplay): OutboxReplayResult =
        replay.flushPending(policePhoneId = POLICE_PHONE_ID, incidentId = INCIDENT_ID)

    private suspend fun runWorker(replay: OutboxReplay): ListenableWorker.Result {
        LocalSyncRuntime.outboxReplay = replay
        return TestListenableWorkerBuilder<OutboxWorker>(RuntimeEnvironment.getApplication())
            .setInputData(
                workDataOf(
                    OutboxWorker.KEY_INCIDENT_ID to INCIDENT_ID,
                    OutboxWorker.KEY_POLICE_PHONE_ID to POLICE_PHONE_ID
                )
            )
            .build()
            .doWork()
    }

    private suspend fun requeueAfterRead(key: String, change: suspend (OutboxEntity) -> Unit): OutboxRequeueResult {
        val dao = object : OutboxDao by database.outboxDao() {
            override suspend fun findByOperationId(operationId: String): OutboxEntity? =
                database.outboxDao().findByOperationId(operationId)?.also { change(it) }
        }
        return RoomOutboxRequeue(dao).requeue(operationIdFixture(key), "user_retry")
    }

    private suspend fun saveFailed(key: String, change: (OutboxEntity) -> OutboxEntity) {
        database.outboxDao().upsert(
            change(
                row(key).copy(
                    idempotencyStatus = OutboxStatus.FAILED_RETRYABLE.name,
                    localMirrorStatus = HarnessSyncStatus.FAILED.name,
                    attemptCount = 1,
                    nextAttemptAt = null,
                    lastError = "network_unavailable"
                )
            )
        )
    }

    private suspend fun row(key: String): OutboxEntity = database.outboxDao().findByIdempotencyKey(key)!!

    private suspend fun enqueue(key: String, sequence: Long) {
        val requestedAt = Instant.ofEpochMilli(nowMillis)
        RoomSyncClient(database).enqueue(
            LocalWriteOperation(
                operationId = operationIdFixture(key),
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                dependencyGroup = DependencyGroup.PATH,
                sequence = sequence,
                method = "POST",
                endpoint = "/api/search-paths/batch",
                payload = "{}",
                bodyHash = "sha256:$key",
                idempotencyKey = key,
                clientTs = requestedAt,
                clockOffsetMs = 0L,
                clockSyncedAt = requestedAt,
                entityType = "search_path"
            )
        )
        nowMillis = System.currentTimeMillis()
    }

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-car-01")
    }
}

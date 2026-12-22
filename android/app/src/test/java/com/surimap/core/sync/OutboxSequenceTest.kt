package com.surimap.core.sync

import com.surimap.feature.handover.data.DutyShiftLocalRecorder
import com.surimap.feature.handover.data.DutyShiftWriteContext
import com.surimap.feature.search.data.SearchPathLocalRecorder
import com.surimap.feature.search.data.SearchPathWriteContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxSequenceTest {
    @Test
    fun requestsSavedInTheSameMillisecondKeepTheirOrder() = runBlocking {
        val sequences = mutableListOf<Long>()
        val syncClient =
            object : SyncClient {
                override suspend fun enqueue(writeOperation: LocalWriteOperation): EnqueueResult {
                    sequences += writeOperation.sequence
                    return EnqueueResult(
                        outboxId = "outbox-${sequences.size}",
                        operationId = writeOperation.operationId,
                        status = OutboxStatus.PENDING,
                        harnessStatus = HarnessSyncStatus.PENDING_SEND
                    )
                }
            }
        val dutyShiftRecorder = DutyShiftLocalRecorder(syncClient)
        val searchPathRecorder = SearchPathLocalRecorder(syncClient)

        repeat(200) {
            dutyShiftRecorder.start(DutyShiftWriteContext("incident-1", "op-1", null, "phone-1", "account-1"))
            searchPathRecorder.start(SearchPathWriteContext("incident-1", "op-1", "account-1", "phone-1"))
        }

        assertEquals(sequences.distinct().sorted(), sequences)
    }
}

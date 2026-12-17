package com.surimap.global.sse;

import com.surimap.incident.repository.IncidentMapper;
import com.surimap.retention.purge.IncidentDataPurgeStatus;
import com.surimap.retention.purge.PurgeRunMapper;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.REQUIRES_NEW)
public class ServerSentEventJobService {

    private final ServerSentEventJobMapper mapper;
    private final IncidentMapper incidentMapper;
    private final PurgeRunMapper purgeRunMapper;

    public int requeueInterruptedJobs() {
        return mapper.requeueInterruptedJobs();
    }

    public int requeueFailedJobs() {
        return mapper.requeueFailedJobs();
    }

    public List<ServerSentEventJob> claimPendingJobs(int limit) {
        return mapper.claimPending(Math.max(1, limit), "DISPATCHING");
    }

    /** 일반 이벤트 쓰기 직전 상태를 확인한다. 조회 트랜잭션은 네트워크 쓰기 전에 끝낸다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void validateServerSentEventTransmission(UUID incidentId) {
        if (!mapper.isIncidentOpenAndNotPurged(incidentId)) {
            throw new ServerSentEventRefetchRequiredException();
        }
    }

    /** 이번 재전송의 마지막 확정 순번을 읽는다. 호출부는 연결 등록과 실시간 이벤트 대기를 조율하고 이 값을 모든 페이지의 throughSequence로 유지한다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public long getHistoryEndSequence(UUID incidentId) {
        Long lastSequence = incidentMapper.findLastSseSequence(incidentId);
        if (lastSequence == null
                || incidentMapper
                        .findByIncidentId(incidentId)
                        .filter(incident -> "OPEN".equals(incident.getStatus()))
                        .isEmpty()
                || purgeRunMapper
                        .findByIncidentId(incidentId)
                        .filter(run -> run.getStatus() == IncidentDataPurgeStatus.COMPLETED)
                        .isPresent()) {
            throw new ServerSentEventRefetchRequiredException();
        }
        return lastSequence;
    }

    /**
     * afterSequence 다음부터 throughSequence까지 연속된 이력을 최대 limit개 읽는다. 최초 접속의 시작 위치, 계정 권한, 종료 정보 응답과 실제
     * SSE 전송은 호출 경로에서 별도로 처리한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<ServerSentEventJob> getContiguousHistoryPage(
            UUID incidentId, long afterSequence, long throughSequence, int limit) {
        validateHistoryRange(afterSequence, throughSequence, limit);
        if (throughSequence > getHistoryEndSequence(incidentId)) {
            throw new ServerSentEventRefetchRequiredException();
        }
        List<ServerSentEventJob> jobs =
                mapper.findBySseSequenceRange(incidentId, afterSequence, throughSequence, limit);
        validateHistoryContinuity(jobs, afterSequence, throughSequence, limit);
        return jobs;
    }

    /** 응답 시작 전에 뒤 페이지의 누락도 확인한다. 순번의 양수와 사건별 유일성은 DB 제약이 보장한다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void validateHistoryContinuity(
            UUID incidentId, long afterSequence, long throughSequence) {
        validateHistoryRange(afterSequence, throughSequence, 1);
        if (throughSequence > getHistoryEndSequence(incidentId)
                || mapper.countBySseSequenceRange(incidentId, afterSequence, throughSequence)
                        != throughSequence - afterSequence) {
            throw new ServerSentEventRefetchRequiredException();
        }
    }

    /** 종료된 사건은 과거 내용 없이 확정된 종료 알림만 허용한다. 파기 완료 및 누락 사건은 재조회한다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public ServerSentEventJob getIncidentClosedEvent(UUID incidentId) {
        if (incidentMapper
                        .findByIncidentId(incidentId)
                        .filter(incident -> "CLOSED".equals(incident.getStatus()))
                        .isEmpty()
                || purgeRunMapper
                        .findByIncidentId(incidentId)
                        .filter(run -> run.getStatus() == IncidentDataPurgeStatus.COMPLETED)
                        .isPresent()) {
            throw new ServerSentEventRefetchRequiredException();
        }
        ServerSentEventJob event = mapper.findLatestSequencedIncidentClosedEvent(incidentId);
        if (event == null) {
            throw new ServerSentEventRefetchRequiredException();
        }
        return event;
    }

    public long getOrAssignServerSentEventSequence(UUID jobId) {
        ServerSentEventJob job = mapper.findByIdForUpdate(jobId);
        if (job == null) {
            throw new IllegalArgumentException("event dispatch job not found: " + jobId);
        }
        if (job.getServerSentEventSequence() != null) {
            return job.getServerSentEventSequence();
        }
        if ("COMPLETED".equals(job.getDispatchStatus())) {
            throw new IllegalStateException(
                    "completed legacy job must remain unsequenced: " + jobId);
        }
        Long sequence = incidentMapper.incrementAndGetSseSequence(job.getIncidentId());
        if (sequence == null || mapper.assignSseSequenceIfAbsent(jobId, sequence) != 1) {
            throw new IllegalStateException("failed to assign SSE sequence: " + jobId);
        }
        return sequence;
    }

    public void completeJob(UUID jobId) {
        if (mapper.markCompleted(jobId, "COMPLETED") != 1) {
            throw new IllegalStateException("dispatching job not found: " + jobId);
        }
    }

    public void failJob(UUID jobId) {
        if (mapper.markFailed(jobId, "FAILED") != 1) {
            throw new IllegalStateException("dispatching job not found: " + jobId);
        }
    }

    private void validateHistoryRange(long afterSequence, long throughSequence, int limit) {
        if (afterSequence < 0 || throughSequence < afterSequence || limit <= 0) {
            throw new IllegalArgumentException("invalid SSE history range or limit");
        }
    }

    private void validateHistoryContinuity(
            List<ServerSentEventJob> jobs, long afterSequence, long throughSequence, int limit) {
        long expectedCount = Math.min((long) limit, throughSequence - afterSequence);
        if (jobs.size() != expectedCount) {
            throw new ServerSentEventRefetchRequiredException();
        }
        long expectedSequence = afterSequence;
        for (ServerSentEventJob job : jobs) {
            expectedSequence++;
            if (job.getServerSentEventSequence() != expectedSequence) {
                throw new ServerSentEventRefetchRequiredException();
            }
        }
    }
}

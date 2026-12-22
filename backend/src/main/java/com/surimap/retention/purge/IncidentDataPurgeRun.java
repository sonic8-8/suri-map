package com.surimap.retention.purge;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 사건 하나의 데이터 파기 실행. incident_data_purge 테이블에 저장한다. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentDataPurgeRun {

    private UUID purgeRunId;
    private UUID incidentId;
    private IncidentDataPurgeStatus status;
    private Instant closedAt;
    private Instant purgeDeadlineTs;
    private Instant completedAt;
    private String lastErrorCode;
    private long version;
    private PurgeEnvironmentPolicy environmentPolicy;

    @Builder
    private IncidentDataPurgeRun(
            UUID purgeRunId,
            UUID incidentId,
            IncidentDataPurgeStatus status,
            Instant closedAt,
            Instant purgeDeadlineTs,
            Instant completedAt,
            String lastErrorCode,
            long version,
            PurgeEnvironmentPolicy environmentPolicy) {
        this.purgeRunId = Objects.requireNonNull(purgeRunId, "purgeRunId는 null일 수 없습니다");
        this.incidentId = Objects.requireNonNull(incidentId, "incidentId는 null일 수 없습니다");
        this.status = Objects.requireNonNull(status, "status는 null일 수 없습니다");
        this.closedAt = Objects.requireNonNull(closedAt, "closedAt은 null일 수 없습니다");
        this.purgeDeadlineTs =
                Objects.requireNonNull(purgeDeadlineTs, "purgeDeadlineTs는 null일 수 없습니다");
        this.environmentPolicy =
                Objects.requireNonNull(environmentPolicy, "environmentPolicy는 null일 수 없습니다");
        if (version <= 0) {
            throw new IllegalArgumentException("version은 양수여야 합니다");
        }
        this.completedAt = completedAt;
        this.lastErrorCode = lastErrorCode;
        this.version = version;
    }

    public static IncidentDataPurgeRun pending(
            UUID purgeRunId,
            UUID incidentId,
            Instant closedAt,
            PurgeEnvironmentPolicy environmentPolicy) {
        return new IncidentDataPurgeRun(
                purgeRunId,
                incidentId,
                IncidentDataPurgeStatus.PENDING,
                closedAt,
                environmentPolicy.purgeDueAt(closedAt),
                null,
                null,
                1L,
                environmentPolicy);
    }

    public IncidentDataPurgeRun transition(
            IncidentDataPurgeStatus nextStatus, Instant completedAt, String lastErrorCode) {
        return new IncidentDataPurgeRun(
                purgeRunId,
                incidentId,
                nextStatus,
                closedAt,
                purgeDeadlineTs,
                completedAt,
                lastErrorCode,
                version + 1,
                environmentPolicy);
    }

    public LocalPurgeState getLocalPurgeState() {
        return switch (status) {
            case PENDING, RUNNING -> LocalPurgeState.PURGE_PENDING;
            case WAITING_FOR_SYNC -> LocalPurgeState.WAITING_FOR_SYNC;
            case FAILED_RETRYABLE -> LocalPurgeState.FAILED_RETRYABLE;
            case COMPLETED -> LocalPurgeState.LOCAL_PURGED;
        };
    }
}

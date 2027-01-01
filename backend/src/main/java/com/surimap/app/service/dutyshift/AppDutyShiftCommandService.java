package com.surimap.app.service.dutyshift;

import com.surimap.api.controller.dutyshift.response.DutyShiftEndResponse;
import com.surimap.api.controller.dutyshift.response.DutyShiftResponse;
import com.surimap.api.service.handover.HandoverApiException;
import com.surimap.app.controller.dutyshift.request.EndDutyShiftRequest;
import com.surimap.app.controller.dutyshift.request.StartDutyShiftRequest;
import com.surimap.domain.path.SearchPathMapper;
import com.surimap.dutyshift.DutyShift;
import com.surimap.dutyshift.DutyShiftMapper;
import com.surimap.incident.lifecycle.IncidentLifecycleGuard;
import com.surimap.incident.lifecycle.IncidentLifecycleSnapshot;
import com.surimap.operationalperiod.OperationalPeriod;
import com.surimap.operationalperiod.OperationalPeriodMapper;
import com.surimap.summary.SearchHistorySummaryGenerationJob;
import com.surimap.sync.idempotency.IdempotentResponseCache;
import com.surimap.sync.idempotency.IdempotentResponseCache.ResponseMetadata;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AppDutyShiftCommandService {

    private static final String ACTIVE = "ACTIVE";
    private static final String ENDED = "ENDED";
    private static final String END = "END";

    private final DutyShiftMapper dutyShiftMapper;
    private final SearchPathMapper searchPathMapper;
    private final OperationalPeriodMapper operationalPeriodMapper;
    private final IncidentLifecycleGuard incidentLifecycleGuard;
    private final SearchHistorySummaryGenerationJob searchHistorySummaryGenerationJob;
    private final IdempotentResponseCache idempotentResponseCache;
    private final Map<String, IdempotencyEntry> idempotencyEntries = new LinkedHashMap<>();

    public AppDutyShiftCommandService(
            DutyShiftMapper dutyShiftMapper,
            SearchPathMapper searchPathMapper,
            OperationalPeriodMapper operationalPeriodMapper,
            IncidentLifecycleGuard incidentLifecycleGuard,
            SearchHistorySummaryGenerationJob searchHistorySummaryGenerationJob,
            ObjectProvider<IdempotentResponseCache> idempotentResponseCacheProvider) {
        this.dutyShiftMapper = dutyShiftMapper;
        this.searchPathMapper = searchPathMapper;
        this.operationalPeriodMapper = operationalPeriodMapper;
        this.incidentLifecycleGuard = incidentLifecycleGuard;
        this.searchHistorySummaryGenerationJob = searchHistorySummaryGenerationJob;
        this.idempotentResponseCache = idempotentResponseCacheProvider.getIfAvailable();
    }

    @Transactional
    public synchronized DutyShiftResponse start(
            StartDutyShiftRequest request, String idempotencyKey, UUID actorAccountId) {
        requireIdempotencyKey(idempotencyKey);
        String fingerprint = fingerprint("duty-start", request);
        return replayOrRun(
                idempotencyKey,
                actorAccountId,
                fingerprint,
                DutyShiftResponse.class,
                () -> {
                    requireActor(actorAccountId);
                    dutyShiftMapper.lockIncidentForRecord(request.opId());
                    OperationalPeriod op =
                            requireOpOfIncident(request.incidentId(), request.opId());
                    Instant startedClientTs = toInstant(request.clientTs());
                    IncidentLifecycleSnapshot incident =
                            incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                                    request.incidentId(), startedClientTs);
                    requireClientTs(startedClientTs);
                    boolean currentOp = ACTIVE.equals(op.getStatus());
                    boolean startsActive = currentOp && incident.isOpen();
                    UUID assignmentId =
                            dutyShiftMapper
                                    .findActiveAssignmentId(request.incidentId(), actorAccountId)
                                    .orElseThrow(HandoverApiException::writeConflict);
                    if (startsActive
                            && dutyShiftMapper.hasActiveInOtherOpenIncident(
                                    request.incidentId(), actorAccountId)) {
                        throw HandoverApiException.writeConflict();
                    }
                    // 앱에서 진행 중인 근무를 확인하지 못한 채 수색을 시작해도 근무 시작 요청이 온다.
                    // 그래서 진행 중인 근무가 있으면 새 근무는 만들어지지 않고 그 근무가 응답에 담긴다.
                    // 이전 수색 차수의 근무는 새 수색 차수를 열 때 끝났으므로, 끝난 근무도 같은 방식으로 응답에 담긴다.
                    Optional<DutyShift> existing =
                            dutyShiftMapper
                                    .findByFilters(
                                            request.incidentId(),
                                            request.opId(),
                                            actorAccountId,
                                            startsActive ? ACTIVE : null)
                                    .stream()
                                    .filter(
                                            dutyShift ->
                                                    incident.isOpen()
                                                            || !dutyShift.hasEndRecordBefore(
                                                                    startedClientTs))
                                    .findFirst();
                    if (existing.isPresent()) {
                        return DutyShiftResponse.from(existing.get());
                    }
                    Instant now = Instant.now();
                    Instant endedAt = currentOp ? incident.closedAt() : op.getEndedAt();
                    DutyShift dutyShift =
                            new DutyShift(
                                    UUID.randomUUID(),
                                    request.incidentId(),
                                    request.opId(),
                                    assignmentId,
                                    startsActive ? ACTIVE : ENDED,
                                    actorAccountId,
                                    startsActive ? null : actorAccountId,
                                    startsActive ? now : endedAt,
                                    startsActive ? null : endedAt,
                                    startedClientTs,
                                    null,
                                    1L,
                                    now,
                                    now);
                    dutyShiftMapper.insert(dutyShift);
                    // 응답에 근무한 계정 이름을 담으려고 계정과 함께 다시 읽는다.
                    return DutyShiftResponse.from(
                            dutyShiftMapper.findById(dutyShift.getId()).orElseThrow());
                });
    }

    @Transactional
    public synchronized DutyShiftEndResponse end(
            UUID dutyShiftId,
            EndDutyShiftRequest request,
            String idempotencyKey,
            UUID actorAccountId) {
        requireIdempotencyKey(idempotencyKey);
        String fingerprint = fingerprint("duty-end:" + dutyShiftId, request);
        return replayOrRun(
                idempotencyKey,
                actorAccountId,
                fingerprint,
                DutyShiftEndResponse.class,
                () -> {
                    requireActor(actorAccountId);
                    if (!END.equals(request.action())) {
                        throw HandoverApiException.writeConflict();
                    }
                    DutyShift existing =
                            dutyShiftMapper
                                    .findById(dutyShiftId)
                                    .orElseThrow(HandoverApiException::writeConflict);
                    if (!Objects.equals(existing.getIncidentId(), request.incidentId())
                            || !Objects.equals(existing.getOpId(), request.opId())) {
                        throw HandoverApiException.writeConflict();
                    }
                    requireDutyShiftActor(existing, actorAccountId);
                    requireOpOfIncident(request.incidentId(), request.opId());
                    Instant endedClientTs = toInstant(request.clientTs());
                    incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                            request.incidentId(), endedClientTs);
                    requireClientTs(endedClientTs);
                    if (existing.isEnded()) {
                        dutyShiftMapper.recordEndedClientTs(dutyShiftId, endedClientTs);
                        return DutyShiftEndResponse.from(existing);
                    }
                    Instant endedAt = Instant.now();
                    long nextVersion = existing.getVersion() + 1;
                    // 근무가 읽힌 뒤에 새 수색 차수가 열려 근무가 먼저 끝났으면 바뀐 행이 없다. 그때 응답에는 처음 끝난 근무가 담긴다.
                    if (dutyShiftMapper.end(
                                    dutyShiftId,
                                    actorAccountId,
                                    endedAt,
                                    endedClientTs,
                                    nextVersion)
                            == 0) {
                        dutyShiftMapper.recordEndedClientTs(dutyShiftId, endedClientTs);
                        return DutyShiftEndResponse.from(
                                dutyShiftMapper
                                        .findById(dutyShiftId)
                                        .orElseThrow(HandoverApiException::writeConflict));
                    }
                    searchPathMapper.endUnfinishedByIncident(
                            existing.getIncidentId(), actorAccountId, endedAt);
                    DutyShift ended =
                            new DutyShift(
                                    existing.getId(),
                                    existing.getIncidentId(),
                                    existing.getOpId(),
                                    existing.getIncidentAssignmentId(),
                                    ENDED,
                                    existing.getStartedByAccountId(),
                                    actorAccountId,
                                    existing.getStartedAt(),
                                    endedAt,
                                    existing.getStartedClientTs(),
                                    endedClientTs,
                                    nextVersion,
                                    existing.getCreatedAt(),
                                    endedAt);
                    searchHistorySummaryGenerationJob.enqueueForDutyShiftEnd(ended, actorAccountId);
                    return DutyShiftEndResponse.from(ended);
                });
    }

    // 수색 차수가 바뀐 줄 모르고 남긴 근무 기록도 받도록, 사건의 이전 수색 차수도 허용한다.
    private OperationalPeriod requireOpOfIncident(UUID incidentId, UUID opId) {
        OperationalPeriod current =
                operationalPeriodMapper
                        .findActiveByIncident(incidentId)
                        .orElseThrow(HandoverApiException::opRequired);
        if (current.getId().equals(opId)) {
            return current;
        }
        return operationalPeriodMapper.findAllByIncidentOrderBySequence(incidentId).stream()
                .filter(op -> op.getId().equals(opId))
                .findFirst()
                .orElseThrow(HandoverApiException::opMismatch);
    }

    private static Instant toInstant(OffsetDateTime clientTs) {
        return clientTs == null ? null : clientTs.toInstant();
    }

    private void requireClientTs(Instant clientTs) {
        if (clientTs == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private void requireActor(UUID actorAccountId) {
        if (actorAccountId == null) {
            throw HandoverApiException.writeConflict();
        }
    }

    private void requireDutyShiftActor(DutyShift dutyShift, UUID actorAccountId) {
        UUID assignmentId =
                dutyShiftMapper
                        .findActiveAssignmentId(dutyShift.getIncidentId(), actorAccountId)
                        .orElseThrow(HandoverApiException::writeConflict);
        if (!Objects.equals(dutyShift.getIncidentAssignmentId(), assignmentId)) {
            throw HandoverApiException.writeConflict();
        }
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw HandoverApiException.writeConflict();
        }
    }

    private <T> T replayOrRun(
            String idempotencyKey,
            UUID actorAccountId,
            String fingerprint,
            Class<T> responseType,
            Operation<T> operation) {
        if (idempotentResponseCache != null) {
            return idempotentResponseCache.replayOrRun(
                    endpointFor(responseType),
                    idempotencyKey,
                    actorAccountId,
                    fingerprint,
                    responseType.equals(DutyShiftResponse.class) ? 201 : 200,
                    responseType,
                    operation::run,
                    this::metadataFor);
        }
        IdempotencyEntry existing = idempotencyEntries.get(idempotencyKey);
        if (existing != null) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw HandoverApiException.idempotencyMismatch();
            }
            if (!responseType.isInstance(existing.response())) {
                throw HandoverApiException.writeConflict();
            }
            return responseType.cast(existing.response());
        }
        T response = operation.run();
        idempotencyEntries.put(idempotencyKey, new IdempotencyEntry(fingerprint, response));
        return response;
    }

    private String fingerprint(String operation, Object request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed =
                    digest.digest(
                            (operation + ":" + String.valueOf(request))
                                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private record IdempotencyEntry(String fingerprint, Object response) {}

    private static String endpointFor(Class<?> responseType) {
        if (responseType.equals(DutyShiftResponse.class)) {
            return "POST /api/duty-shifts";
        }
        return "PATCH /api/duty-shifts/{dutyShiftId}";
    }

    private <T> ResponseMetadata metadataFor(T response) {
        if (response instanceof DutyShiftResponse dutyShift) {
            return new ResponseMetadata(
                    dutyShift.id().toString(),
                    dutyShift.status(),
                    dutyShift.version(),
                    dutyShift.version());
        }
        if (response instanceof DutyShiftEndResponse ended) {
            return new ResponseMetadata(
                    ended.id().toString(), ended.status(), ended.version(), ended.version());
        }
        throw HandoverApiException.writeConflict();
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

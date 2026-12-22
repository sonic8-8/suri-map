package com.surimap.app.service.path;

import com.surimap.app.service.path.request.SearchPathLifecycleAction;
import com.surimap.app.service.path.request.SearchPathStartServiceRequest;
import com.surimap.app.service.path.request.SearchPathStatusUpdateServiceRequest;
import com.surimap.app.service.path.response.SearchPathStartServiceResponse;
import com.surimap.app.service.path.response.SearchPathStatusUpdateServiceResponse;
import com.surimap.domain.path.SearchPath;
import com.surimap.domain.path.SearchPathEventType;
import com.surimap.domain.path.SearchPathLifecycleEvent;
import com.surimap.domain.path.SearchPathMapper;
import com.surimap.domain.path.SearchPathStatus;
import com.surimap.domain.path.exception.SearchPathGuardException;
import com.surimap.dutyshift.DutyShift;
import com.surimap.dutyshift.DutyShiftMapper;
import com.surimap.global.event.SearchPathEventPublisher;
import com.surimap.incident.lifecycle.IncidentLifecycleGuard;
import com.surimap.operationalperiod.query.CurrentOpResult;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.sync.idempotency.IdempotentResponseCache;
import com.surimap.sync.idempotency.IdempotentResponseCache.ResponseMetadata;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppSearchPathService {

    private final OperationalPeriodQuery opQuery;
    private final SearchPathEventPublisher eventPublisher;
    private final SearchPathMapper searchPathMapper;
    private final DutyShiftMapper dutyShiftMapper;
    private final IdempotentResponseCache idempotentResponseCache;
    private final IncidentLifecycleGuard incidentLifecycleGuard;

    public AppSearchPathService(
            OperationalPeriodQuery opQuery,
            SearchPathEventPublisher eventPublisher,
            SearchPathMapper searchPathMapper,
            DutyShiftMapper dutyShiftMapper,
            IdempotentResponseCache idempotentResponseCache,
            IncidentLifecycleGuard incidentLifecycleGuard) {
        this.opQuery = opQuery;
        this.eventPublisher = eventPublisher;
        this.searchPathMapper = searchPathMapper;
        this.dutyShiftMapper = dutyShiftMapper;
        this.idempotentResponseCache = idempotentResponseCache;
        this.incidentLifecycleGuard = incidentLifecycleGuard;
    }

    @Transactional
    public SearchPathStartServiceResponse start(SearchPathStartServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "POST /api/search-paths",
                request.getIdempotencyKey(),
                request.getAccountId(),
                request,
                201,
                SearchPathStartServiceResponse.class,
                () -> SearchPathStartServiceResponse.from(startNewPath(request)),
                this::metadataForStart);
    }

    @Transactional
    public SearchPathStatusUpdateServiceResponse updateStatus(
            SearchPathStatusUpdateServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "PATCH /api/search-paths/" + request.getSearchPathId(),
                request.getIdempotencyKey(),
                request.getAccountId(),
                request,
                200,
                SearchPathStatusUpdateServiceResponse.class,
                () -> SearchPathStatusUpdateServiceResponse.from(patchLoadedPath(request)),
                this::metadataForStatusUpdate);
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new SearchPathGuardException("write_conflict");
        }
    }

    private SearchPath startNewPath(SearchPathStartServiceRequest request) {
        dutyShiftMapper.lockIncidentForRecord(request.getOpId());
        CurrentOpResult currentOp =
                opQuery.current(request.getIncidentId())
                        .orElseThrow(() -> new SearchPathGuardException("op_required"));
        // 수색 차수가 바뀐 줄 모르고 시작한 수색 경로도 받도록, 사건의 이전 수색 차수도 허용한다.
        if (!currentOp.opId().equals(request.getOpId())
                && opQuery.list(request.getIncidentId()).stream()
                        .noneMatch(op -> op.opId().equals(request.getOpId()))) {
            throw new SearchPathGuardException("op_mismatch");
        }
        incidentLifecycleGuard.requireOpen(request.getIncidentId());
        UUID accountId = request.getAccountId();
        if (accountId == null) {
            throw new SearchPathGuardException("channel_not_allowed");
        }

        SearchPath path =
                persistStartedPath(
                        SearchPath.builder()
                                .id(
                                        request.getSearchPathId() == null
                                                ? UUID.randomUUID()
                                                : request.getSearchPathId())
                                .incidentId(request.getIncidentId())
                                .opId(request.getOpId())
                                .accountId(accountId)
                                .startedAt(request.getStartedAt())
                                .build());
        publish(path, SearchPathEventType.SEARCH_PATH_STARTED);

        return path;
    }

    private ResponseMetadata metadataForStart(SearchPathStartServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus().name(),
                response.getVersion(),
                response.getVersion());
    }

    private SearchPath patchLoadedPath(SearchPathStatusUpdateServiceRequest request) {
        if (request.getAccountId() == null) {
            throw new SearchPathGuardException("channel_not_allowed");
        }
        SearchPath current =
                searchPathMapper
                        .findPathMetadataForUpdate(request.getSearchPathId())
                        .orElseThrow(() -> new SearchPathGuardException("write_conflict"));
        if (current.getAccountId() != null
                && !current.getAccountId().equals(request.getAccountId())) {
            throw new SearchPathGuardException("write_conflict");
        }
        // 이전 수색 차수의 수색 경로는 새 수색 차수를 열 때 이미 끝났다. 늦게 도착한 상태 변경은 수색 경로 이력에만 남긴다.
        if (current.getStatus() == SearchPathStatus.ENDED && isPreviousOp(current)) {
            return recordLatePreviousOpAction(current, request);
        }
        return transition(current, request);
    }

    // 수색 경로의 상태와 처음 끝난 시각은 그대로 둔다. 버전을 올려 같은 행동이 여러 번 와도 이력 ID가 겹치지 않게 했다.
    private SearchPath recordLatePreviousOpAction(
            SearchPath current, SearchPathStatusUpdateServiceRequest request) {
        dutyShiftMapper.lockIncidentForRecord(current.getOpId());
        incidentLifecycleGuard.requireOpen(current.getIncidentId());
        dutyShiftMapper
                .findForRecord(current.getOpId(), request.getAccountId())
                .orElseThrow(() -> new SearchPathGuardException("police_phone_not_assigned"));
        long nextVersion = current.getVersion() + 1;
        Instant receivedAt = Instant.now();
        if (searchPathMapper.updatePathVersion(
                        current.getId(), current.getVersion(), nextVersion, receivedAt)
                == 0) {
            throw new SearchPathGuardException("write_conflict");
        }
        SearchPath recorded =
                current.toBuilder().version(nextVersion).updatedAt(receivedAt).build();
        persistLifecycleEvent(
                recorded, eventName(request.getAction()), request.getClientTs(), receivedAt);
        return recorded;
    }

    private ResponseMetadata metadataForStatusUpdate(
            SearchPathStatusUpdateServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus().name(),
                response.getVersion(),
                response.getVersion());
    }

    private SearchPath persistStartedPath(SearchPath path) {
        UUID accountId = path.getAccountId();
        if (accountId == null) {
            throw new SearchPathGuardException("channel_not_allowed");
        }
        DutyShift dutyShift =
                dutyShiftMapper
                        .findForRecord(path.getOpId(), accountId)
                        .orElseThrow(
                                () -> new SearchPathGuardException("police_phone_not_assigned"));
        if (!dutyShift.isEnded()
                && dutyShiftMapper.hasActiveInOtherOpenIncident(path.getIncidentId(), accountId)) {
            throw new SearchPathGuardException("write_conflict");
        }
        SearchPath persistedPath =
                path.toBuilder()
                        .dutyShiftId(dutyShift.getId())
                        .accountId(accountId)
                        .createdAt(path.getStartedAt())
                        .updatedAt(path.getStartedAt())
                        .build();
        if (dutyShift.isEnded()) {
            persistedPath = persistedPath.endWithEndedDutyShift(dutyShift.getEndedAt());
        }
        if (searchPathMapper.insertPath(persistedPath) == 0) {
            throw new SearchPathGuardException("write_conflict");
        }
        persistLifecycleEvent(path, "STARTED", path.getStartedAt(), Instant.now());
        return persistedPath;
    }

    private void publish(SearchPath path, SearchPathEventType eventType) {
        eventPublisher.publishLifecycle(path, eventType);
    }

    private boolean isPreviousOp(SearchPath path) {
        return opQuery.current(path.getIncidentId())
                .map(currentOp -> !currentOp.opId().equals(path.getOpId()))
                .orElse(false);
    }

    private SearchPath transition(
            SearchPath current, SearchPathStatusUpdateServiceRequest request) {
        SearchPathStatus nextStatus = nextStatus(current.getStatus(), request.getAction());
        Instant clientTs = request.getClientTs() == null ? Instant.now() : request.getClientTs();
        SearchPath patched =
                SearchPath.builder()
                        .id(current.getId())
                        .incidentId(current.getIncidentId())
                        .opId(current.getOpId())
                        .accountId(current.getAccountId())
                        .status(nextStatus)
                        .version(current.getVersion() + 1)
                        .startedAt(current.getStartedAt())
                        .endedAt(nextStatus == SearchPathStatus.ENDED ? clientTs : null)
                        .build();

        persistLifecycleTransition(patched, eventName(request.getAction()), clientTs);
        publish(patched, publishEventType(request.getAction()));

        return patched;
    }

    private void persistLifecycleEvent(
            SearchPath path, String eventType, Instant clientTs, Instant serverReceivedAt) {
        Instant safeClientTs = clientTs == null ? serverReceivedAt : clientTs;
        searchPathMapper.insertLifecycleEvent(
                SearchPathLifecycleEvent.builder()
                        .id(lifecycleEventId(path.getId(), eventType, path.getVersion()))
                        .searchPathId(path.getId())
                        .eventType(eventType)
                        .clientTs(safeClientTs)
                        .serverReceivedAt(serverReceivedAt)
                        .version(path.getVersion())
                        .createdAt(serverReceivedAt)
                        .build());
    }

    private SearchPathStatus nextStatus(
            SearchPathStatus currentStatus, SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> {
                if (currentStatus != SearchPathStatus.RECORDING) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.PAUSED;
            }
            case RESUME -> {
                if (currentStatus != SearchPathStatus.PAUSED) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.RECORDING;
            }
            case END -> {
                if (currentStatus == SearchPathStatus.ENDED) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.ENDED;
            }
        };
    }

    private void persistLifecycleTransition(SearchPath path, String eventType, Instant clientTs) {
        Instant updatedAt = Instant.now();
        searchPathMapper.updateLifecycleStatus(
                path.getId(),
                path.getStatus().name(),
                path.getEndedAt(),
                path.getVersion(),
                updatedAt);
        persistLifecycleEvent(path, eventType, clientTs, updatedAt);
    }

    private String eventName(SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> "PAUSED";
            case RESUME -> "RESUMED";
            case END -> "ENDED";
        };
    }

    private SearchPathEventType publishEventType(SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> SearchPathEventType.SEARCH_PATH_PAUSED;
            case RESUME -> SearchPathEventType.SEARCH_PATH_RESUMED;
            case END -> SearchPathEventType.SEARCH_PATH_ENDED;
        };
    }

    private UUID lifecycleEventId(UUID pathId, String eventType, long version) {
        String seed = "search-path-lifecycle:%s:%s:%d".formatted(pathId, eventType, version);
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}

package com.surimap.retention.purge;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class PurgeRunRepository implements IncidentDataPurgeStore {

    private final PurgeRunMapper mapper;

    public PurgeRunRepository(PurgeRunMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public IncidentDataPurgeRun createIfAbsent(
            UUID incidentId, Instant closedAt, PurgeEnvironmentPolicy environmentPolicy) {
        UUID purgeRunId =
                UUID.nameUUIDFromBytes(
                        ("incident_data_purge:" + incidentId).getBytes(StandardCharsets.UTF_8));
        mapper.insertIfAbsent(
                IncidentDataPurgeRun.pending(purgeRunId, incidentId, closedAt, environmentPolicy),
                Instant.now());
        return mapper.findByIncidentId(incidentId)
                .orElseThrow(() -> new IllegalStateException("incident_data_purge를 찾을 수 없습니다"));
    }

    @Override
    public Optional<IncidentDataPurgeRun> findByIncidentId(UUID incidentId) {
        return mapper.findByIncidentId(incidentId);
    }

    @Override
    public IncidentDataPurgeRun save(IncidentDataPurgeRun run) {
        mapper.transition(run, Instant.now());
        return mapper.findByIncidentId(run.getIncidentId())
                .orElseThrow(() -> new IllegalStateException("incident_data_purge를 찾을 수 없습니다"));
    }

    @Override
    public List<PurgeHookStepRecord> findHookSteps(UUID purgeRunId) {
        return mapper.findHookSteps(purgeRunId);
    }

    @Override
    public void saveHookStep(
            UUID purgeRunId, PurgeHookName hookName, PurgeHookResult result, Instant now) {
        mapper.upsertHookStep(
                purgeRunId,
                hookName,
                result.status(),
                result.purgedCount(),
                result.retainedCount(),
                result.errorCode(),
                result.status() == PurgeHookStatus.SUCCEEDED ? now : null,
                now);
    }
}

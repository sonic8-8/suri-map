package com.surimap.incident.repository;

import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.domain.MissingPersonRecord;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IncidentMapper {

    Optional<IncidentRecord> findBySourceIncidentId(
            @Param("sourceIncidentId") UUID sourceIncidentId);

    Optional<IncidentRecord> findByIncidentId(@Param("incidentId") UUID incidentId);

    Long findLastSseSequence(@Param("incidentId") UUID incidentId);

    /** 증가한 순번을 반환한다. 사건이 없으면 null이며, 작업 순번 저장과 같은 트랜잭션에서 호출한다. */
    Long incrementAndGetSseSequence(@Param("incidentId") UUID incidentId);

    void insertIncident(@Param("incident") IncidentRecord incident, @Param("now") Instant now);

    void insertMissingPerson(@Param("missingPerson") MissingPersonRecord missingPerson);

    void insertIncidentAssignment(
            @Param("id") UUID id,
            @Param("incidentId") UUID incidentId,
            @Param("accountId") UUID accountId,
            @Param("incidentRole") String incidentRole,
            @Param("assignedAt") Instant assignedAt,
            @Param("now") Instant now);

    int insertIncidentAssignmentIfAbsent(
            @Param("id") UUID id,
            @Param("incidentId") UUID incidentId,
            @Param("accountId") UUID accountId,
            @Param("incidentRole") String incidentRole,
            @Param("assignedAt") Instant assignedAt,
            @Param("now") Instant now);

    void incrementIncidentVersion(@Param("incidentId") UUID incidentId, @Param("now") Instant now);

    int closeIncident(
            @Param("incidentId") UUID incidentId,
            @Param("closedByAccountId") UUID closedByAccountId,
            @Param("closedAt") Instant closedAt);

    int deleteMissingPersonByIncidentId(@Param("incidentId") UUID incidentId);

    List<String> findActiveAssignmentAccountIds(@Param("incidentId") UUID incidentId);

    Optional<MissingPersonRecord> findMissingPersonByIncidentId(
            @Param("incidentId") UUID incidentId);
}

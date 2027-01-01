package com.surimap.dutyshift;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DutyShiftMapper {

    void insert(DutyShift dutyShift);

    Optional<DutyShift> findById(@Param("id") UUID id);

    List<DutyShift> findByFilters(
            @Param("incidentId") UUID incidentId,
            @Param("opId") UUID opId,
            @Param("accountId") UUID accountId,
            @Param("status") String status);

    Optional<UUID> findActiveAssignmentId(
            @Param("incidentId") UUID incidentId, @Param("accountId") UUID accountId);

    Integer lockIncidentForRecord(@Param("opId") UUID opId);

    Optional<DutyShift> findForRecord(@Param("opId") UUID opId, @Param("accountId") UUID accountId);

    boolean hasActiveInOtherOpenIncident(
            @Param("incidentId") UUID incidentId, @Param("accountId") UUID accountId);

    int end(
            @Param("id") UUID id,
            @Param("endedByAccountId") UUID endedByAccountId,
            @Param("endedAt") Instant endedAt,
            @Param("endedClientTs") Instant endedClientTs,
            @Param("version") long version);

    int recordEndedClientTs(@Param("id") UUID id, @Param("endedClientTs") Instant endedClientTs);

    void endActiveByIncident(
            @Param("incidentId") UUID incidentId,
            @Param("endedByAccountId") UUID endedByAccountId,
            @Param("endedAt") Instant endedAt);

    void endActiveByOperationalPeriod(
            @Param("opId") UUID opId,
            @Param("endedByAccountId") UUID endedByAccountId,
            @Param("endedAt") Instant endedAt);
}

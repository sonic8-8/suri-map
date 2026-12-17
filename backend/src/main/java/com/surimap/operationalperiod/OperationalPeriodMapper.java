package com.surimap.operationalperiod;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** operational_period MyBatis mapper (S8.json §domain_model). */
@Mapper
public interface OperationalPeriodMapper {

    void insert(OperationalPeriod op);

    Optional<OperationalPeriod> findByIncidentAndSequence(
            @Param("incidentId") UUID incidentId, @Param("sequenceNumber") int sequenceNumber);

    Integer lockIncidentForTransition(@Param("incidentId") UUID incidentId);

    Optional<OperationalPeriod> findActiveByIncident(@Param("incidentId") UUID incidentId);

    List<OperationalPeriod> findAllByIncidentOrderBySequence(@Param("incidentId") UUID incidentId);

    void endActive(
            @Param("id") UUID id,
            @Param("endedByAccountId") UUID endedByAccountId,
            @Param("endedAt") java.time.Instant endedAt,
            @Param("version") long version);
}

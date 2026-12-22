package com.surimap.incident.repository;

import com.surimap.incident.domain.Mock112WebhookEventRecord;
import java.time.Instant;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface Mock112WebhookEventMapper {

    Optional<Mock112WebhookEventRecord> findByEventId(@Param("eventId") String eventId);

    void insertReserved(@Param("event") Mock112WebhookEventRecord event, @Param("now") Instant now);

    void complete(@Param("event") Mock112WebhookEventRecord event, @Param("now") Instant now);
}

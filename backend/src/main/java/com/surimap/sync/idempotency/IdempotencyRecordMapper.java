package com.surimap.sync.idempotency;

import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface IdempotencyRecordMapper {

    Optional<IdempotencyRecord> findByIdempotencyKeyAndEndpoint(
            @Param("idempotencyKey") String idempotencyKey,
            @Param("requestPath") String requestPath,
            @Param("requestMethod") String requestMethod);

    int insert(IdempotencyRecord record);

    int updateByIdempotencyKeyAndEndpoint(IdempotencyRecord record);

    void deleteByIdempotencyKeyAndEndpoint(
            @Param("idempotencyKey") String idempotencyKey,
            @Param("requestPath") String requestPath,
            @Param("requestMethod") String requestMethod);
}

package com.surimap.sync.idempotency;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryIdempotencyRecordMapper implements IdempotencyRecordMapper {

    private final Map<String, IdempotencyRecord> records = new ConcurrentHashMap<>();

    @Override
    public Optional<IdempotencyRecord> findByIdempotencyKeyAndEndpoint(
            String idempotencyKey, String requestPath, String requestMethod) {
        return Optional.ofNullable(
                records.get(identity(idempotencyKey, requestPath, requestMethod)));
    }

    @Override
    public int insert(IdempotencyRecord record) {
        return records.putIfAbsent(identity(record), record) == null ? 1 : 0;
    }

    @Override
    public int updateByIdempotencyKeyAndEndpoint(IdempotencyRecord record) {
        return records.replace(identity(record), record) == null ? 0 : 1;
    }

    @Override
    public void deleteByIdempotencyKeyAndEndpoint(
            String idempotencyKey, String requestPath, String requestMethod) {
        records.remove(identity(idempotencyKey, requestPath, requestMethod));
    }

    private static String identity(IdempotencyRecord record) {
        return identity(
                record.getIdempotencyKey(), record.getRequestPath(), record.getRequestMethod());
    }

    private static String identity(
            String idempotencyKey, String requestPath, String requestMethod) {
        return requestMethod + '\0' + requestPath + '\0' + idempotencyKey;
    }
}

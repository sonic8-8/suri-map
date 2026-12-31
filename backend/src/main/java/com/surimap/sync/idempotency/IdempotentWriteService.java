package com.surimap.sync.idempotency;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdempotentWriteService {

    private static final String APPLICATION_JSON = "application/json";
    private static final int DEFAULT_SCHEMA_VERSION = 1;

    private final OwnerReplayRecoveryPort recoveryPort;
    private final IdempotencyRecordMapper mapper;

    public IdempotentWriteService(
            OwnerReplayRecoveryPort recoveryPort, IdempotencyRecordMapper mapper) {
        this.recoveryPort = Objects.requireNonNull(recoveryPort, "recoveryPort must not be null");
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    @Transactional
    public IdempotentWriteResponse reserveAndReplay(
            IdempotentWriteRequest request, Supplier<IdempotentWriteResponse> ownerOperation) {
        return reserveAndReplay(request, ownerOperation, () -> null);
    }

    @Transactional
    public IdempotentWriteResponse reserveAndReplay(
            IdempotentWriteRequest request,
            Supplier<IdempotentWriteResponse> ownerOperation,
            Supplier<String> legacyBodyHash) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(ownerOperation, "ownerOperation must not be null");

        var existing = find(request);
        if (existing.isEmpty()) {
            IdempotencyRecord reserved = IdempotencyRecord.reserve(request);
            if (mapper.insert(reserved) == 1) {
                try {
                    IdempotentWriteResponse response = ownerOperation.get();
                    reserved.complete(response);
                    save(reserved);
                    return response;
                } catch (RuntimeException | Error exception) {
                    mapper.deleteByIdempotencyKeyAndEndpoint(
                            request.idempotencyKey(),
                            request.requestPath(),
                            request.requestMethod());
                    throw exception;
                }
            }
            existing = find(request);
        }
        if (existing.isEmpty()) {
            return conflict("write_conflict");
        }

        IdempotencyRecord record = existing.get();
        if (!record.isRequestedBy(request.requesterAccountId())) {
            return conflict("idempotency_mismatch");
        }

        if (!record.hasBodyHash(request.bodyHash()) && !record.hasBodyHash(legacyBodyHash.get())) {
            return conflict("idempotency_mismatch");
        }

        if (!record.isCompleted()) {
            return conflict("write_conflict");
        }

        if (record.hasResponse()) {
            return record.replayResponse();
        }

        return recoverCompletedResponse(record);
    }

    public synchronized void recordCommittedWithoutResponse(
            IdempotentWriteRequest request,
            int statusCode,
            long entityVersion,
            long entitySequence) {
        Objects.requireNonNull(request, "request must not be null");
        IdempotencyRecord record = IdempotencyRecord.reserve(request);
        record.completeWithoutResponse(statusCode, entityVersion, entitySequence);
        save(record);
    }

    private Optional<IdempotencyRecord> find(IdempotentWriteRequest request) {
        return mapper.findByIdempotencyKeyAndEndpoint(
                request.idempotencyKey(), request.requestPath(), request.requestMethod());
    }

    private void save(IdempotencyRecord record) {
        if (mapper.updateByIdempotencyKeyAndEndpoint(record) == 0 && mapper.insert(record) == 0) {
            throw new IllegalStateException(
                    "idempotency record already exists: " + record.getIdempotencyKey());
        }
    }

    private IdempotentWriteResponse recoverCompletedResponse(IdempotencyRecord record) {
        var recovered =
                recoveryPort.recover(
                        record.endpoint(),
                        record.getClientOperationId(),
                        record.resultEntityIdText());

        if (recovered.isEmpty() || !record.hasResultOf(recovered.get())) {
            return conflict("write_conflict");
        }

        IdempotentWriteResponse replay = recovered.get().asReplay(true);
        record.complete(replay);
        save(record);
        return replay;
    }

    private static IdempotentWriteResponse conflict(String error) {
        return new IdempotentWriteResponse(
                409,
                "{\"error\":\"" + error + "\"}",
                APPLICATION_JSON,
                DEFAULT_SCHEMA_VERSION,
                null,
                null,
                0L,
                0L,
                false,
                false,
                error);
    }
}

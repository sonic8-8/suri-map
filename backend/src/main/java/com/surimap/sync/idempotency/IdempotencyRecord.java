package com.surimap.sync.idempotency;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyRecord {

    private static final String APPLICATION_JSON = "application/json";
    private static final int DEFAULT_SCHEMA_VERSION = 1;
    private static final String INCIDENT = "incident";

    private UUID id;
    private String clientOperationId;
    private UUID incidentId;
    private String idempotencyKey;
    private String requestBodyHash;
    private UUID requesterAccountId;
    private String requestPath;
    private String requestMethod;
    private IdempotencyRecordStatus idempotencyStatus;
    private Integer responseStatusCode;
    private String responseBodyJson;
    private String responseContentType;
    private Integer responseBodyFormatVersion;
    private String resultEntityType;
    private UUID resultEntityId;
    private String resultEntityStatus;
    private Long resultEntityVersion;
    private Long resultEntitySequence;
    private boolean replayRecovered;
    private Instant createdAt;
    private Instant updatedAt;

    public static IdempotencyRecord reserve(IdempotentWriteRequest request) {
        IdempotencyRecord record =
                reserveWithoutRequesterAccount(
                        UUID.nameUUIDFromBytes(
                                ("idempotency_record:"
                                                + request.endpoint()
                                                + ":"
                                                + request.idempotencyKey())
                                        .getBytes(StandardCharsets.UTF_8)),
                        request.idempotencyKey(),
                        request.bodyHash(),
                        request.requestPath(),
                        request.requestMethod(),
                        Instant.now());
        record.clientOperationId = request.operationId();
        record.requesterAccountId = request.requesterAccountId();
        record.resultEntityId = parseUuidOrNull(request.entityId());
        return record;
    }

    public static IdempotencyRecord reserveWithoutRequesterAccount(
            UUID id,
            String idempotencyKey,
            String requestBodyHash,
            String requestPath,
            String requestMethod,
            Instant reservedAt) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.id = id;
        record.idempotencyKey =
                Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        record.requestBodyHash =
                Objects.requireNonNull(requestBodyHash, "bodyHash must not be null");
        record.requestPath = requestPath;
        record.requestMethod = requestMethod;
        record.idempotencyStatus = IdempotencyRecordStatus.RESERVED;
        record.createdAt = reservedAt;
        record.updatedAt = reservedAt;
        return record;
    }

    public void complete(IdempotentWriteResponse response) {
        completeWithoutResponse(
                response.statusCode(), response.entityVersion(), response.entitySequence());
        responseBodyJson = response.bodyJson();
        responseContentType = contentTypeOrDefault(response.contentType());
        responseBodyFormatVersion = response.responseSchemaVersion();
        if (response.entityId() != null) {
            resultEntityId = parseUuidOrNull(response.entityId());
        }
        resultEntityStatus = response.entityStatus();
        replayRecovered = response.replayRecovered();
    }

    public void completeWithoutResponse(int statusCode, long entityVersion, long entitySequence) {
        idempotencyStatus = IdempotencyRecordStatus.COMPLETED;
        responseStatusCode = statusCode;
        resultEntityVersion = zeroToNull(entityVersion);
        resultEntitySequence = zeroToNull(entitySequence);
        updatedAt = Instant.now();
    }

    public void completeWithIncident(
            UUID incidentId,
            String incidentStatus,
            long incidentVersion,
            int statusCode,
            String bodyJson,
            Instant completedAt) {
        idempotencyStatus = IdempotencyRecordStatus.COMPLETED;
        this.incidentId = incidentId;
        responseStatusCode = statusCode;
        responseBodyJson = bodyJson;
        responseBodyFormatVersion = DEFAULT_SCHEMA_VERSION;
        resultEntityType = INCIDENT;
        resultEntityId = incidentId;
        resultEntityStatus = incidentStatus;
        resultEntityVersion = incidentVersion;
        updatedAt = completedAt;
    }

    public boolean isCompleted() {
        return idempotencyStatus == IdempotencyRecordStatus.COMPLETED;
    }

    public boolean isRequestedBy(UUID accountId) {
        return requesterAccountId != null && requesterAccountId.equals(accountId);
    }

    public boolean hasBodyHash(String bodyHash) {
        return requestBodyHash.trim().equals(bodyHash);
    }

    public boolean hasResultOf(IdempotentWriteResponse response) {
        return nullToZero(resultEntityVersion) == response.entityVersion()
                && nullToZero(resultEntitySequence) == response.entitySequence();
    }

    public boolean hasResponse() {
        return responseBodyJson != null;
    }

    public IdempotentWriteResponse replayResponse() {
        return new IdempotentWriteResponse(
                responseStatusCode == null ? 0 : responseStatusCode,
                responseBodyJson,
                contentTypeOrDefault(responseContentType),
                responseBodyFormatVersion == null
                        ? DEFAULT_SCHEMA_VERSION
                        : responseBodyFormatVersion,
                resultEntityIdText(),
                resultEntityStatus,
                nullToZero(resultEntityVersion),
                nullToZero(resultEntitySequence),
                true,
                replayRecovered,
                null);
    }

    public String endpoint() {
        return requestMethod + " " + requestPath;
    }

    public String resultEntityIdText() {
        return resultEntityId == null ? null : resultEntityId.toString();
    }

    private static UUID parseUuidOrNull(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String contentTypeOrDefault(String contentType) {
        return contentType == null || contentType.isBlank() ? APPLICATION_JSON : contentType;
    }

    private static Long zeroToNull(long value) {
        return value == 0L ? null : value;
    }

    private static long nullToZero(Long value) {
        return value == null ? 0L : value;
    }
}

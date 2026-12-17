package com.surimap.sync.idempotency;

import java.util.UUID;

public record IdempotentWriteRequest(
        String endpoint,
        String operationId,
        String entityId,
        String idempotencyKey,
        String bodyHash,
        UUID requesterAccountId) {}

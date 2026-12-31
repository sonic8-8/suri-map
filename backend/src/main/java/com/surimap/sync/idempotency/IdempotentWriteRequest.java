package com.surimap.sync.idempotency;

import java.util.UUID;

public record IdempotentWriteRequest(
        String endpoint,
        String operationId,
        String entityId,
        String idempotencyKey,
        String bodyHash,
        UUID requesterAccountId) {

    String requestMethod() {
        return endpoint.substring(0, separator());
    }

    String requestPath() {
        return endpoint.substring(separator() + 1);
    }

    private int separator() {
        int separator = endpoint.indexOf(' ');
        if (separator <= 0 || separator == endpoint.length() - 1) {
            throw new IllegalArgumentException(
                    "idempotency endpoint must be '<METHOD> <PATH>': " + endpoint);
        }
        return separator;
    }
}

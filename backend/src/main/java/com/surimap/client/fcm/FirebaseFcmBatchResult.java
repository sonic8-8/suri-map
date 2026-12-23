package com.surimap.client.fcm;

import java.time.Duration;
import java.util.List;

public record FirebaseFcmBatchResult(int successCount, List<Failure> failures) {

    public FirebaseFcmBatchResult {
        failures = List.copyOf(failures);
    }

    /** retryAfter는 응답에 Retry-After가 없으면 null이다. */
    public record Failure(
            String token, FailureReason reason, String errorCode, Duration retryAfter) {}

    public enum FailureReason {
        UNAVAILABLE,
        QUOTA_EXCEEDED,
        UNREGISTERED,
        REJECTED
    }
}

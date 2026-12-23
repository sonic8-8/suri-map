package com.surimap.client.fcm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.surimap.client.fcm.FirebaseFcmBatchResult.Failure;
import com.surimap.client.fcm.FirebaseFcmBatchResult.FailureReason;
import com.surimap.config.fcm.FirebaseFcmProperties;
import com.surimap.policephone.PolicePhonePersistenceService;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "fcm.provider", havingValue = "firebase")
public class FirebaseFcmDispatcher implements FcmDispatcherPort {

    private static final Logger log = LoggerFactory.getLogger(FirebaseFcmDispatcher.class);
    private static final int DISPATCH_THREADS = 4;
    private static final int MAX_RETRIES = 3;
    private static final Duration UNAVAILABLE_DELAY = Duration.ofSeconds(10);
    private static final Duration QUOTA_EXCEEDED_DELAY = Duration.ofMinutes(1);
    private static final Duration MAX_RETRY_AFTER = Duration.ofMinutes(10);
    private static final double JITTER_RATIO = 0.5;
    private static final long SHUTDOWN_WAIT_SECONDS = 10;

    private final FirebaseFcmSender sender;
    private final FirebaseFcmProperties properties;
    private final ObjectMapper objectMapper;
    private final PolicePhonePersistenceService policePhonePersistenceService;
    // Firebase 응답과 재시도를 기다리는 동안 웹 요청 thread와 업무 트랜잭션을 붙잡지 않는다.
    private final ScheduledThreadPoolExecutor executor;
    private final DoubleSupplier jitter;

    @Autowired
    public FirebaseFcmDispatcher(
            FirebaseFcmSender sender,
            FirebaseFcmProperties properties,
            ObjectMapper objectMapper,
            PolicePhonePersistenceService policePhonePersistenceService) {
        this(
                sender,
                properties,
                objectMapper,
                policePhonePersistenceService,
                new ScheduledThreadPoolExecutor(
                        DISPATCH_THREADS, runnable -> new Thread(runnable, "fcm-dispatch")),
                () -> ThreadLocalRandom.current().nextDouble());
    }

    FirebaseFcmDispatcher(
            FirebaseFcmSender sender,
            FirebaseFcmProperties properties,
            ObjectMapper objectMapper,
            PolicePhonePersistenceService policePhonePersistenceService,
            ScheduledThreadPoolExecutor executor,
            DoubleSupplier jitter) {
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.policePhonePersistenceService =
                Objects.requireNonNull(
                        policePhonePersistenceService,
                        "policePhonePersistenceService must not be null");
        this.executor = Objects.requireNonNull(executor, "executor must not be null");
        this.jitter = Objects.requireNonNull(jitter, "jitter must not be null");
        // 종료할 때 이미 접수한 첫 발송은 끝내고, 기다리던 재시도는 버린다.
        this.executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    @Override
    public DispatchResult send(
            List<String> recipients, Map<String, Object> payload, String eventId) {
        Objects.requireNonNull(recipients, "recipients must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");

        List<String> tokens =
                recipients.stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(token -> !token.isBlank())
                        .distinct()
                        .toList();
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("recipients must not be empty");
        }

        Map<String, String> data = dataPayload(payload, eventId);
        try {
            schedule(tokens, data, eventId, 0, Duration.ZERO);
        } catch (RejectedExecutionException exception) {
            return DispatchResult.allFailed(eventId, tokens);
        }
        return DispatchResult.allSuccess(eventId, tokens.size());
    }

    @PreDestroy
    void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private Map<String, String> dataPayload(Map<String, Object> payload, String eventId) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("eventId", eventId);
        payload.forEach(
                (key, value) -> {
                    if (key != null && value != null) {
                        data.put(key, stringify(value));
                    }
                });
        return data;
    }

    private String stringify(Object value) {
        if (value instanceof String string) {
            return string;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "FCM data payload value is not serializable", exception);
        }
    }

    private void schedule(
            List<String> tokens,
            Map<String, String> data,
            String eventId,
            int retryCount,
            Duration delay) {
        executor.schedule(
                () -> dispatch(tokens, data, eventId, retryCount),
                delay.toMillis(),
                TimeUnit.MILLISECONDS);
    }

    private void dispatch(
            List<String> tokens, Map<String, String> data, String eventId, int retryCount) {
        // executor의 종료 설정으로는 실행 시간이 지나 worker를 기다리는 재시도가 버려지지 않는다.
        if (retryCount > 0 && executor.isShutdown()) {
            log.warn("FCM retry dropped because the server is stopping eventId={}", eventId);
            return;
        }
        try {
            FirebaseFcmBatchResult result =
                    sender.sendMulticast(tokens, data, properties.isDryRun());
            // 429와 나머지 일시 오류는 기다릴 시간이 달라 따로 예약한다.
            result.failures().stream()
                    .collect(Collectors.groupingBy(Failure::reason))
                    .forEach(
                            (reason, failures) ->
                                    handleFailures(reason, failures, data, eventId, retryCount));
        } catch (RejectedExecutionException exception) {
            log.warn("FCM retry dropped because the server is stopping eventId={}", eventId);
        } catch (RuntimeException exception) {
            log.warn("Firebase FCM dispatch failed eventId={}", eventId, exception);
        }
    }

    private void handleFailures(
            FailureReason reason,
            List<Failure> failures,
            Map<String, String> data,
            String eventId,
            int retryCount) {
        List<String> tokens = failures.stream().map(Failure::token).toList();
        if (reason == FailureReason.UNREGISTERED) {
            revokeUnregisteredTokens(tokens, eventId);
            return;
        }
        Duration retryAfter =
                failures.stream()
                        .map(Failure::retryAfter)
                        .filter(Objects::nonNull)
                        .max(Duration::compareTo)
                        .orElse(null);
        boolean retryable =
                reason != FailureReason.REJECTED
                        && retryCount < MAX_RETRIES
                        && (retryAfter == null || retryAfter.compareTo(MAX_RETRY_AFTER) <= 0);
        if (!retryable) {
            log.warn(
                    "failed to dispatch FCM eventId={} failureCount={} errorCodes={} retryCount={}",
                    eventId,
                    failures.size(),
                    failures.stream().map(Failure::errorCode).distinct().toList(),
                    retryCount);
            return;
        }
        schedule(tokens, data, eventId, retryCount + 1, retryDelay(reason, retryAfter, retryCount));
    }

    private void revokeUnregisteredTokens(List<String> tokens, String eventId) {
        for (String token : tokens) {
            try {
                policePhonePersistenceService.revokeUnregisteredToken(token);
            } catch (RuntimeException exception) {
                log.warn("failed to revoke unregistered FCM token eventId={}", eventId, exception);
            }
        }
        log.info("unregistered FCM tokens eventId={} count={}", eventId, tokens.size());
    }

    private Duration retryDelay(FailureReason reason, Duration retryAfter, int retryCount) {
        Duration minimum =
                reason == FailureReason.QUOTA_EXCEEDED ? QUOTA_EXCEEDED_DELAY : UNAVAILABLE_DELAY;
        Duration delay = retryAfter == null ? minimum.multipliedBy(1L << retryCount) : retryAfter;
        if (delay.compareTo(minimum) < 0) {
            delay = minimum;
        }
        // 여러 메시지가 함께 실패했을 때 재시도가 한꺼번에 몰리지 않게 한다.
        return delay.plusMillis((long) (delay.toMillis() * JITTER_RATIO * jitter.getAsDouble()));
    }
}

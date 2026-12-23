package com.surimap.client.fcm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import com.surimap.client.fcm.FirebaseFcmBatchResult.Failure;
import com.surimap.client.fcm.FirebaseFcmBatchResult.FailureReason;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Firebase Admin SDK로 보내면 503 재시도가 dispatcher의 재시도와 겹치므로 FCM HTTP v1 API를 직접 호출한다.
public class FirebaseHttpV1FcmSender implements FirebaseFcmSender {

    private static final Logger log = LoggerFactory.getLogger(FirebaseHttpV1FcmSender.class);
    private static final int MAX_CONCURRENT_REQUESTS = 20;

    private final GoogleCredentials credentials;
    private final URI sendUri;
    private final Duration requestTimeout;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public FirebaseHttpV1FcmSender(
            GoogleCredentials credentials,
            URI sendUri,
            Duration requestTimeout,
            ObjectMapper objectMapper) {
        this.credentials = credentials;
        this.sendUri = sendUri;
        this.requestTimeout = requestTimeout;
        this.objectMapper = objectMapper;
        // HTTP/2에서는 시간 초과 뒤에도 끊긴 연결이 재사용될 수 있어 HTTP/1.1로 보낸다.
        this.httpClient =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(requestTimeout)
                        .build();
    }

    @Override
    public FirebaseFcmBatchResult sendMulticast(
            List<String> tokens, Map<String, String> data, boolean dryRun) {
        String accessToken;
        try {
            credentials.refreshIfExpired();
            accessToken = credentials.getAccessToken().getTokenValue();
        } catch (IOException exception) {
            log.warn("failed to get Firebase access token", exception);
            return new FirebaseFcmBatchResult(
                    0, tokens.stream().map(token -> noResponse(token, exception)).toList());
        }

        List<Failure> failures = new ArrayList<>();
        for (int start = 0; start < tokens.size(); start += MAX_CONCURRENT_REQUESTS) {
            List<CompletableFuture<Optional<Failure>>> requests =
                    tokens
                            .subList(
                                    start, Math.min(tokens.size(), start + MAX_CONCURRENT_REQUESTS))
                            .stream()
                            .map(token -> send(token, data, dryRun, accessToken))
                            .toList();
            requests.forEach(request -> request.join().ifPresent(failures::add));
        }
        return new FirebaseFcmBatchResult(tokens.size() - failures.size(), failures);
    }

    private static Failure noResponse(String token, Throwable exception) {
        return new Failure(
                token, FailureReason.UNAVAILABLE, exception.getClass().getSimpleName(), null);
    }

    private CompletableFuture<Optional<Failure>> send(
            String token, Map<String, String> data, boolean dryRun, String accessToken) {
        Map<String, Object> body =
                Map.of(
                        "validate_only",
                        dryRun,
                        "message",
                        Map.of(
                                "token",
                                token,
                                "data",
                                data,
                                "android",
                                Map.of("priority", "HIGH")));
        HttpRequest request =
                HttpRequest.newBuilder(sendUri)
                        .timeout(requestTimeout)
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Content-Type", "application/json; charset=UTF-8")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        objectMapper.valueToTree(body).toString()))
                        .build();
        // 요청의 timeout은 응답 헤더까지만 적용되므로 본문을 기다리는 시간도 따로 제한한다.
        return httpClient
                .sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(requestTimeout.multipliedBy(2).toMillis(), TimeUnit.MILLISECONDS)
                .handle(
                        (response, exception) ->
                                exception == null
                                        ? failure(token, response)
                                        : Optional.of(noResponse(token, unwrap(exception))));
    }

    private Optional<Failure> failure(String token, HttpResponse<String> response) {
        int status = response.statusCode();
        if (status == 200) {
            return Optional.empty();
        }
        String errorCode = errorCode(response);
        return Optional.of(
                new Failure(token, reason(status, errorCode), errorCode, retryAfter(response)));
    }

    private String errorCode(HttpResponse<String> response) {
        try {
            JsonNode error = objectMapper.readTree(response.body()).path("error");
            for (JsonNode detail : error.path("details")) {
                if (detail.hasNonNull("errorCode")) {
                    return detail.get("errorCode").asText();
                }
            }
            if (error.hasNonNull("status")) {
                return error.get("status").asText();
            }
        } catch (JsonProcessingException exception) {
            log.debug("FCM error body is not JSON status={}", response.statusCode());
        }
        return "HTTP_" + response.statusCode();
    }

    private static FailureReason reason(int status, String errorCode) {
        // 다른 이유의 404로 쓸 수 있는 토큰을 정리하지 않도록 상태 코드 대신 FCM 오류 코드로 구분한다.
        if ("UNREGISTERED".equals(errorCode)) {
            return FailureReason.UNREGISTERED;
        }
        return switch (status) {
            case 500, 503 -> FailureReason.UNAVAILABLE;
            case 429 -> FailureReason.QUOTA_EXCEEDED;
            default -> FailureReason.REJECTED;
        };
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        return response.headers()
                .firstValue("Retry-After")
                .map(value -> parseRetryAfter(value.trim()))
                .orElse(null);
    }

    // Retry-After에는 초 또는 HTTP 날짜가 온다.
    private static Duration parseRetryAfter(String value) {
        try {
            return Duration.ofSeconds(Math.max(0L, Long.parseLong(value)));
        } catch (NumberFormatException notSeconds) {
            try {
                Instant retryAt = Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value));
                Duration delay = Duration.between(Instant.now(), retryAt);
                return delay.isNegative() ? Duration.ZERO : delay;
            } catch (DateTimeException invalid) {
                return null;
            }
        }
    }

    private static Throwable unwrap(Throwable exception) {
        return exception instanceof CompletionException && exception.getCause() != null
                ? exception.getCause()
                : exception;
    }
}

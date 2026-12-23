package com.surimap.client.fcm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.surimap.client.fcm.FirebaseFcmBatchResult.Failure;
import com.surimap.client.fcm.FirebaseFcmBatchResult.FailureReason;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FirebaseHttpV1FcmSenderTest {

    private static final String SEND_PATH = "/v1/projects/test-project/messages:send";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final CountDownLatch testFinished = new CountDownLatch(1);
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverThreads);
        server.start();
    }

    @AfterEach
    void stopServer() {
        testFinished.countDown();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    @DisplayName("token마다 data와 HIGH priority를 담은 요청을 한 번씩 보낸다")
    void sendMulticast_whenTokensAccepted_sendsOneRequestPerToken() {
        handle(exchange -> respond(exchange, 200, "{\"name\":\"message-1\"}"));

        FirebaseFcmBatchResult result = send(false, "token-a", "token-b");

        assertThat(result.successCount()).isEqualTo(2);
        assertThat(result.failures()).isEmpty();
        assertThat(authorizations).containsExactly("Bearer test", "Bearer test");
        assertThat(requests)
                .extracting(request -> request.at("/message/token").asText())
                .containsExactlyInAnyOrder("token-a", "token-b");
        assertThat(requests)
                .allSatisfy(
                        request -> {
                            assertThat(request.at("/message/data/type").asText()).isEqualTo("TEST");
                            assertThat(request.at("/message/android/priority").asText())
                                    .isEqualTo("HIGH");
                            assertThat(request.path("validate_only").asBoolean(true)).isFalse();
                        });
    }

    @Test
    @DisplayName("dry-run이면 validate_only로 요청한다")
    void sendMulticast_whenDryRun_setsValidateOnly() {
        handle(exchange -> respond(exchange, 200, "{\"name\":\"message-1\"}"));

        send(true, "token-a");

        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).path("validate_only").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("동시 요청 수를 넘는 token 중 일부가 실패하면 실패한 token만 돌려준다")
    void sendMulticast_whenSomeTokensFail_returnsOnlyFailedTokens() {
        handleToken(
                (exchange, token) -> {
                    if (token.endsWith("5")) {
                        respond(exchange, 503, errorBody(503, "UNAVAILABLE", "UNAVAILABLE"));
                    } else {
                        respond(exchange, 200, "{\"name\":\"message-1\"}");
                    }
                });
        String[] tokens = new String[25];
        for (int index = 0; index < tokens.length; index++) {
            tokens[index] = "token-" + index;
        }

        FirebaseFcmBatchResult result = send(false, tokens);

        assertThat(requests).hasSize(25);
        assertThat(result.successCount()).isEqualTo(23);
        assertThat(result.failures())
                .extracting(Failure::token)
                .containsExactly("token-5", "token-15");
    }

    @ParameterizedTest
    @CsvSource({
        "503, UNAVAILABLE, UNAVAILABLE, UNAVAILABLE",
        "500, INTERNAL, INTERNAL, UNAVAILABLE",
        "429, RESOURCE_EXHAUSTED, QUOTA_EXCEEDED, QUOTA_EXCEEDED",
        "404, NOT_FOUND, UNREGISTERED, UNREGISTERED",
        "400, INVALID_ARGUMENT, INVALID_ARGUMENT, REJECTED",
        "403, PERMISSION_DENIED, SENDER_ID_MISMATCH, REJECTED",
        "401, UNAUTHENTICATED, THIRD_PARTY_AUTH_ERROR, REJECTED"
    })
    @DisplayName("FCM 오류 코드를 재시도, 정리, 거절로 나눈다")
    void sendMulticast_whenFcmReturnsError_classifiesReason(
            int status, String apiStatus, String fcmCode, FailureReason reason) {
        handle(
                exchange -> {
                    exchange.getResponseHeaders().set("Retry-After", "1");
                    respond(exchange, status, errorBody(status, apiStatus, fcmCode));
                });

        Failure failure = sendAndFail();

        assertThat(failure)
                .isEqualTo(new Failure("token-a", reason, fcmCode, Duration.ofSeconds(1)));
    }

    @Test
    @DisplayName("503을 받아도 요청은 한 번만 보낸다")
    void sendMulticast_whenServiceUnavailable_sendsRequestOnce() {
        handle(exchange -> respond(exchange, 503, errorBody(503, "UNAVAILABLE", "UNAVAILABLE")));

        sendAndFail();

        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("Retry-After의 HTTP 날짜를 남은 시간으로 바꾼다")
    void sendMulticast_whenRetryAfterIsHttpDate_returnsRemainingTime() {
        String retryAt =
                DateTimeFormatter.RFC_1123_DATE_TIME.format(
                        Instant.now().plusSeconds(120).atOffset(ZoneOffset.UTC));
        handle(
                exchange -> {
                    exchange.getResponseHeaders().set("Retry-After", retryAt);
                    respond(exchange, 503, errorBody(503, "UNAVAILABLE", "UNAVAILABLE"));
                });

        assertThat(sendAndFail().retryAfter())
                .isBetween(Duration.ofSeconds(90), Duration.ofSeconds(120));
    }

    @Test
    @DisplayName("FCM 오류 코드가 없는 404로는 token을 정리하지 않는다")
    void sendMulticast_whenNotFoundWithoutFcmCode_rejects() {
        handle(exchange -> respond(exchange, 404, "<html>not found</html>"));

        assertThat(sendAndFail())
                .isEqualTo(new Failure("token-a", FailureReason.REJECTED, "HTTP_404", null));
    }

    @Test
    @DisplayName("시간 안에 응답이 없으면 요청을 한 번만 보내고 재시도 대상으로 돌려준다")
    void sendMulticast_whenRequestTimesOut_classifiesAsUnavailable() {
        handle(exchange -> awaitTestFinished());

        Failure failure = sendAndFail(Duration.ofMillis(500));

        assertThat(failure)
                .isEqualTo(
                        new Failure(
                                "token-a",
                                FailureReason.UNAVAILABLE,
                                "HttpTimeoutException",
                                null));
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("응답 본문이 오지 않아도 계속 기다리지 않는다")
    void sendMulticast_whenResponseBodyStalls_classifiesAsUnavailable() {
        handle(
                exchange -> {
                    exchange.sendResponseHeaders(200, 100);
                    exchange.getResponseBody().flush();
                    awaitTestFinished();
                });

        assertThat(sendAndFail(Duration.ofMillis(500)).reason())
                .isEqualTo(FailureReason.UNAVAILABLE);
    }

    @Test
    @DisplayName("응답 없이 연결이 끊기면 요청을 한 번만 보내고 재시도 대상으로 돌려준다")
    void sendMulticast_whenConnectionCloses_classifiesAsUnavailable() {
        handle(HttpExchange::close);

        assertThat(sendAndFail().reason()).isEqualTo(FailureReason.UNAVAILABLE);
        assertThat(requests).hasSize(1);
    }

    @Test
    @DisplayName("access token을 받지 못하면 FCM에 요청하지 않고 재시도 대상으로 돌려준다")
    void sendMulticast_whenAccessTokenFails_classifiesAsUnavailable() {
        handle(exchange -> respond(exchange, 200, "{}"));
        GoogleCredentials failing =
                new GoogleCredentials() {
                    @Override
                    public AccessToken refreshAccessToken() throws IOException {
                        throw new IOException("token server unavailable");
                    }
                };

        FirebaseFcmBatchResult result =
                sender(failing, Duration.ofSeconds(5))
                        .sendMulticast(List.of("token-a"), Map.of("type", "TEST"), false);

        assertThat(result.failures())
                .extracting(Failure::reason)
                .containsExactly(FailureReason.UNAVAILABLE);
        assertThat(requests).isEmpty();
    }

    private void handle(HttpHandler handler) {
        handleToken((exchange, token) -> handler.handle(exchange));
    }

    private void handleToken(TokenHandler handler) {
        server.createContext(
                SEND_PATH,
                exchange -> {
                    JsonNode request = objectMapper.readTree(exchange.getRequestBody());
                    requests.add(request);
                    authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                    handler.handle(exchange, request.at("/message/token").asText());
                });
    }

    private void awaitTestFinished() {
        try {
            testFinished.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private Failure sendAndFail() {
        return sendAndFail(Duration.ofSeconds(5));
    }

    private Failure sendAndFail(Duration timeout) {
        FirebaseFcmBatchResult result =
                sender(credentials(), timeout)
                        .sendMulticast(List.of("token-a"), Map.of("type", "TEST"), false);
        assertThat(result.successCount()).isZero();
        assertThat(result.failures()).hasSize(1);
        return result.failures().get(0);
    }

    private FirebaseFcmBatchResult send(boolean dryRun, String... tokens) {
        return sender(credentials(), Duration.ofSeconds(5))
                .sendMulticast(List.of(tokens), Map.of("type", "TEST"), dryRun);
    }

    private FirebaseHttpV1FcmSender sender(GoogleCredentials credentials, Duration timeout) {
        URI sendUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + SEND_PATH);
        return new FirebaseHttpV1FcmSender(credentials, sendUri, timeout, objectMapper);
    }

    private static GoogleCredentials credentials() {
        return GoogleCredentials.create(
                new AccessToken("test", Date.from(Instant.now().plusSeconds(3_600))));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String errorBody(int status, String apiStatus, String fcmCode) {
        return """
                {"error":{"code":%d,"message":"test","status":"%s","details":[
                {"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"%s"}]}}
                """
                .formatted(status, apiStatus, fcmCode);
    }

    private interface TokenHandler {
        void handle(HttpExchange exchange, String token) throws IOException;
    }
}

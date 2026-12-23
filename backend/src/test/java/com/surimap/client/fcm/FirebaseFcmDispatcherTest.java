package com.surimap.client.fcm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.surimap.client.fcm.FcmDispatcherPort.DispatchResult;
import com.surimap.client.fcm.FirebaseFcmBatchResult.Failure;
import com.surimap.client.fcm.FirebaseFcmBatchResult.FailureReason;
import com.surimap.config.fcm.FirebaseFcmProperties;
import com.surimap.policephone.PolicePhonePersistenceService;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@DisplayName("FirebaseFcmDispatcher")
@ExtendWith(OutputCaptureExtension.class)
class FirebaseFcmDispatcherTest {

    private final QueuedExecutor executor = new QueuedExecutor();
    private final PolicePhonePersistenceService tokens = mock(PolicePhonePersistenceService.class);

    @Test
    @DisplayName("FCM data message는 문자열 payload와 deduplicated token으로 전송된다")
    void sendsStringDataPayloadToFirebaseTokens() {
        ScriptedSender sender = new ScriptedSender(success(2));
        FirebaseFcmDispatcher dispatcher = dispatcher(sender, true);

        dispatcher.send(
                List.of(" token-a ", "token-b", "token-a", " "),
                Map.of(
                        "type",
                        "INCIDENT_ASSIGNMENT_CHANGED",
                        "incidentId",
                        "incident-1",
                        "version",
                        2,
                        "recipientAccountIds",
                        List.of("account-a", "account-b"),
                        "pii",
                        false),
                "event-1");
        executor.runNext();

        assertThat(sender.calls).containsExactly(List.of("token-a", "token-b"));
        assertThat(sender.dryRun).isTrue();
        assertThat(sender.data)
                .containsEntry("eventId", "event-1")
                .containsEntry("type", "INCIDENT_ASSIGNMENT_CHANGED")
                .containsEntry("incidentId", "incident-1")
                .containsEntry("version", "2")
                .containsEntry("recipientAccountIds", "[\"account-a\",\"account-b\"]")
                .containsEntry("pii", "false");
    }

    @Test
    @DisplayName("Firebase 요청은 호출한 thread에서 실행되지 않는다")
    void send_returnsBeforeFirebaseRequestStarts() {
        ScriptedSender sender = new ScriptedSender(success(1));

        DispatchResult result = send(dispatcher(sender, false), "token-a");

        assertThat(result.isFullySuccessful()).isTrue();
        assertThat(sender.calls).isEmpty();
        assertThat(executor.delays).containsExactly(Duration.ZERO);
    }

    @Test
    @DisplayName("일시 오류가 난 token에만 간격을 늘려 다시 보낸다")
    void send_whenSomeTokensUnavailable_retriesOnlyThoseWithBackoff() {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(1, failure("token-b", FailureReason.UNAVAILABLE, null)),
                        failed(0, failure("token-b", FailureReason.UNAVAILABLE, null)),
                        success(1));

        send(dispatcher(sender, false), "token-a", "token-b");
        executor.runAll();

        assertThat(sender.calls)
                .containsExactly(
                        List.of("token-a", "token-b"), List.of("token-b"), List.of("token-b"));
        assertThat(executor.delays)
                .containsExactly(Duration.ZERO, Duration.ofSeconds(10), Duration.ofSeconds(20));
    }

    @Test
    @DisplayName("전송 한도를 넘으면 1분 뒤부터 다시 보낸다")
    void send_whenQuotaExceeded_retriesAfterAtLeastOneMinute() {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(
                                0,
                                failure(
                                        "token-a",
                                        FailureReason.QUOTA_EXCEEDED,
                                        Duration.ofSeconds(5))),
                        failed(0, failure("token-a", FailureReason.QUOTA_EXCEEDED, null)),
                        success(1));

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(executor.delays)
                .containsExactly(Duration.ZERO, Duration.ofMinutes(1), Duration.ofMinutes(2));
    }

    @Test
    @DisplayName("Retry-After가 있으면 그 시간보다 일찍 보내지 않는다")
    void send_whenRetryAfterPresent_waitsThatLong() {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(
                                0,
                                failure(
                                        "token-a",
                                        FailureReason.UNAVAILABLE,
                                        Duration.ofSeconds(90))),
                        success(1));

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(executor.delays).containsExactly(Duration.ZERO, Duration.ofSeconds(90));
    }

    @Test
    @DisplayName("Retry-After가 짧아도 일시 오류 뒤에는 10초 이상 기다린다")
    void send_whenRetryAfterIsShort_waitsMinimumDelay() {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(0, failure("token-a", FailureReason.UNAVAILABLE, Duration.ZERO)),
                        success(1));

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(executor.delays).containsExactly(Duration.ZERO, Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("jitter는 기다리는 시간을 늘리기만 한다")
    void send_whenJitterApplied_onlyLengthensDelay() {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(0, failure("token-a", FailureReason.UNAVAILABLE, null)), success(1));
        FirebaseFcmDispatcher dispatcher =
                new FirebaseFcmDispatcher(
                        sender,
                        new FirebaseFcmProperties(),
                        new ObjectMapper(),
                        tokens,
                        executor,
                        () -> 1.0);

        send(dispatcher, "token-a");
        executor.runAll();

        assertThat(executor.delays).containsExactly(Duration.ZERO, Duration.ofSeconds(15));
    }

    @Test
    @DisplayName("세 번 다시 보내도 실패하면 멈추고 token 없이 기록한다")
    void send_whenMaxRetriesFail_stopsAndLogsWithoutToken(CapturedOutput output) {
        FirebaseFcmBatchResult unavailable =
                failed(0, failure("token-a", FailureReason.UNAVAILABLE, null));
        ScriptedSender sender =
                new ScriptedSender(unavailable, unavailable, unavailable, unavailable);

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(sender.calls).hasSize(4);
        assertThat(output)
                .contains("eventId=event-1")
                .contains("failureCount=1")
                .contains("UNAVAILABLE")
                .doesNotContain("token-a");
    }

    @Test
    @DisplayName("Retry-After가 10분을 넘으면 다시 보내지 않는다")
    void send_whenRetryAfterIsTooLong_doesNotRetry(CapturedOutput output) {
        ScriptedSender sender =
                new ScriptedSender(
                        failed(
                                0,
                                failure(
                                        "token-a",
                                        FailureReason.UNAVAILABLE,
                                        Duration.ofMinutes(11))));

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(sender.calls).hasSize(1);
        assertThat(output).contains("failureCount=1");
    }

    @Test
    @DisplayName("등록이 사라진 token은 정리하고 다시 보내지 않는다")
    void send_whenTokenUnregistered_revokesTokenWithoutRetry() {
        ScriptedSender sender =
                new ScriptedSender(failed(1, failure("token-b", FailureReason.UNREGISTERED, null)));

        send(dispatcher(sender, false), "token-a", "token-b");
        executor.runAll();

        assertThat(sender.calls).hasSize(1);
        verify(tokens).revokeUnregisteredToken("token-b");
        verify(tokens, never()).revokeUnregisteredToken("token-a");
    }

    @Test
    @DisplayName("token 정리에 실패해도 다른 token은 다시 보낸다")
    void send_whenRevokeFails_retriesOtherTokens() {
        doThrow(new IllegalStateException("db")).when(tokens).revokeUnregisteredToken("token-a");
        ScriptedSender sender =
                new ScriptedSender(
                        failed(
                                0,
                                failure("token-a", FailureReason.UNREGISTERED, null),
                                failure("token-b", FailureReason.UNAVAILABLE, null)),
                        success(1));

        send(dispatcher(sender, false), "token-a", "token-b");
        executor.runAll();

        assertThat(sender.calls).containsExactly(List.of("token-a", "token-b"), List.of("token-b"));
    }

    @Test
    @DisplayName("거절된 요청은 다시 보내지도 token을 정리하지도 않는다")
    void send_whenRequestRejected_doesNotRetryOrRevoke(CapturedOutput output) {
        ScriptedSender sender =
                new ScriptedSender(failed(0, failure("token-a", FailureReason.REJECTED, null)));

        send(dispatcher(sender, false), "token-a");
        executor.runAll();

        assertThat(sender.calls).hasSize(1);
        verify(tokens, never()).revokeUnregisteredToken(any());
        assertThat(output).contains("failureCount=1").doesNotContain("token-a");
    }

    @Test
    @DisplayName("종료된 뒤에는 접수 실패를 돌려준다")
    void send_afterClose_returnsFailure() {
        FirebaseFcmDispatcher dispatcher = dispatcher(new ScriptedSender(), false);
        dispatcher.close();

        DispatchResult result = send(dispatcher, "token-a");

        assertThat(result.failedRecipients()).containsExactly("token-a");
    }

    @Test
    @DisplayName("종료할 때 실행 시간이 지난 재시도는 버리고 접수한 첫 발송은 실행한다")
    void close_whenRetryIsDueButWaitingForWorker_dropsRetryAndRunsFirstSend() throws Exception {
        ScheduledThreadPoolExecutor singleWorker = executorWithoutDelay();
        List<String> calls = new CopyOnWriteArrayList<>();
        CountDownLatch blockerAccepted = new CountDownLatch(1);
        CountDownLatch workerOccupied = new CountDownLatch(1);
        FirebaseFcmSender sender =
                (recipients, data, dryRun) -> {
                    String token = recipients.get(0);
                    calls.add(token);
                    if (token.equals("retry") && calls.size() == 1) {
                        awaitLatch(blockerAccepted);
                        return failed(0, failure(token, FailureReason.UNAVAILABLE, null));
                    }
                    if (token.equals("blocker")) {
                        workerOccupied.countDown();
                        while (!singleWorker.isShutdown()) {
                            Thread.onSpinWait();
                        }
                    }
                    return success(1);
                };
        FirebaseFcmDispatcher dispatcher =
                new FirebaseFcmDispatcher(
                        sender,
                        new FirebaseFcmProperties(),
                        new ObjectMapper(),
                        tokens,
                        singleWorker,
                        () -> 0.0);

        try {
            send(dispatcher, "retry");
            send(dispatcher, "blocker");
            blockerAccepted.countDown();
            awaitLatch(workerOccupied);
            send(dispatcher, "first-send");
            assertThat(singleWorker.getQueue()).hasSize(2);
        } finally {
            dispatcher.close();
        }

        assertThat(calls).containsExactly("retry", "blocker", "first-send");
    }

    @Test
    @DisplayName("공백 token만 있으면 발송하지 않는다")
    void rejectsBlankTokens() {
        FirebaseFcmDispatcher dispatcher = dispatcher(new ScriptedSender(), false);

        assertThatThrownBy(() -> send(dispatcher, " ", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("recipients");
    }

    private FirebaseFcmDispatcher dispatcher(FirebaseFcmSender sender, boolean dryRun) {
        FirebaseFcmProperties properties = new FirebaseFcmProperties();
        properties.setDryRun(dryRun);
        return new FirebaseFcmDispatcher(
                sender, properties, new ObjectMapper(), tokens, executor, () -> 0.0);
    }

    private static DispatchResult send(FirebaseFcmDispatcher dispatcher, String... recipients) {
        return dispatcher.send(List.of(recipients), Map.of("type", "OP_TRANSITIONED"), "event-1");
    }

    private static FirebaseFcmBatchResult success(int count) {
        return new FirebaseFcmBatchResult(count, List.of());
    }

    private static FirebaseFcmBatchResult failed(int successCount, Failure... failures) {
        return new FirebaseFcmBatchResult(successCount, List.of(failures));
    }

    private static Failure failure(String token, FailureReason reason, Duration retryAfter) {
        return new Failure(token, reason, reason.name(), retryAfter);
    }

    // 재시도의 실행 시간이 바로 지나도록 대기 시간만 없앤 실제 executor다.
    private static ScheduledThreadPoolExecutor executorWithoutDelay() {
        return new ScheduledThreadPoolExecutor(1) {
            @Override
            public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
                return super.schedule(command, 0, unit);
            }
        };
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private static final class ScriptedSender implements FirebaseFcmSender {

        private final Deque<FirebaseFcmBatchResult> results;
        private final List<List<String>> calls = new ArrayList<>();
        private Map<String, String> data = Map.of();
        private boolean dryRun;

        private ScriptedSender(FirebaseFcmBatchResult... results) {
            this.results = new ArrayDeque<>(List.of(results));
        }

        @Override
        public FirebaseFcmBatchResult sendMulticast(
                List<String> tokens, Map<String, String> data, boolean dryRun) {
            this.calls.add(List.copyOf(tokens));
            this.data = Map.copyOf(data);
            this.dryRun = dryRun;
            return results.remove();
        }
    }

    // 기다리지 않고 예약된 시간만 기록한다. 작업은 테스트에서 직접 실행한다.
    private static final class QueuedExecutor extends ScheduledThreadPoolExecutor {

        private final Deque<Runnable> tasks = new ArrayDeque<>();
        private final List<Duration> delays = new ArrayList<>();

        private QueuedExecutor() {
            super(1);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            if (isShutdown()) {
                return super.schedule(command, delay, unit);
            }
            tasks.add(command);
            delays.add(Duration.of(delay, unit.toChronoUnit()));
            return null;
        }

        private void runNext() {
            tasks.remove().run();
        }

        private void runAll() {
            while (!tasks.isEmpty()) {
                runNext();
            }
        }
    }
}

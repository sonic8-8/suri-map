package com.surimap.operationalperiod.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.surimap.client.fcm.MockFcmDispatcher;
import com.surimap.global.event.EventPublishRequest;
import com.surimap.incident.repository.IncidentMapper;
import com.surimap.policephone.FcmTokenStatus;
import com.surimap.policephone.query.FcmTokenQuery;
import com.surimap.policephone.query.FcmTokenRow;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class OperationalPeriodTransitionedFcmDispatchConsumerTest {

    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-0000-4000-8000-000000007101");
    private static final UUID INCIDENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa7101");
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111117101");
    private static final UUID PREVIOUS_OP_ID =
            UUID.fromString("88888888-8888-8888-8888-888888887101");
    private static final UUID NEXT_OP_ID = UUID.fromString("88888888-8888-8888-8888-888888887102");

    private final MockFcmDispatcher dispatcher = new MockFcmDispatcher();

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("새 수색 차수가 열리면 사건에 배정된 계정의 업무폰으로 수색 차수가 바뀌었다는 메시지를 보낸다")
    void op_transitioned_dispatches_fcm_to_assigned_account_tokens() {
        // given: 사건에 배정된 계정의 업무폰에 FCM 토큰이 있다.
        OperationalPeriodTransitionedFcmDispatchConsumer consumer = consumerWithAssignedToken();

        // when: 수색 차수 전환 이벤트를 받는다.
        assertThat(consumer.supports(opTransitionedEvent())).isTrue();
        consumer.consume(opTransitionedEvent());

        // then: 새 수색 차수를 담은 메시지가 업무폰으로 간다.
        MockFcmDispatcher.CapturedDispatch captured =
                dispatcher.findByEventId(EVENT_ID.toString()).orElseThrow();
        assertThat(captured.recipients()).containsExactly("fcm-token-7101");
        assertThat(captured.getPayloadField("type")).isEqualTo("OP_TRANSITIONED");
        assertThat(captured.getPayloadField("incidentId")).isEqualTo(INCIDENT_ID.toString());
        assertThat(captured.getPayloadField("opId")).isEqualTo(NEXT_OP_ID.toString());
        assertThat(captured.getPayloadField("fromOpId")).isEqualTo(PREVIOUS_OP_ID.toString());
    }

    @Test
    @DisplayName("수색 차수가 바뀌었다는 메시지는 수색 차수 전환의 트랜잭션이 커밋된 뒤에야 발송된다")
    void op_transitioned_fcm_is_dispatched_after_commit() {
        // given: 수색 차수 전환의 트랜잭션이 진행 중이다.
        OperationalPeriodTransitionedFcmDispatchConsumer consumer = consumerWithAssignedToken();
        TransactionSynchronizationManager.initSynchronization();

        // when: 트랜잭션 안에서 수색 차수 전환 이벤트가 처리된다.
        consumer.consume(opTransitionedEvent());

        // then: 커밋 전에는 메시지가 가지 않는다. 커밋된 뒤에 메시지가 간다.
        assertThat(dispatcher.hasNoDispatchFor(EVENT_ID.toString())).isTrue();
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        assertThat(dispatcher.findByEventId(EVENT_ID.toString())).isPresent();
    }

    @Test
    @DisplayName("수색 차수 전환의 트랜잭션이 롤백되면 수색 차수가 바뀌었다는 메시지가 발송되지 않는다")
    void op_transitioned_fcm_is_not_dispatched_after_rollback() {
        // given: 수색 차수 전환의 트랜잭션이 진행 중이다.
        OperationalPeriodTransitionedFcmDispatchConsumer consumer = consumerWithAssignedToken();
        TransactionSynchronizationManager.initSynchronization();

        // when: 트랜잭션 안에서 수색 차수 전환 이벤트가 처리된 뒤 트랜잭션이 롤백된다.
        consumer.consume(opTransitionedEvent());
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(
                        synchronization ->
                                synchronization.afterCompletion(
                                        TransactionSynchronization.STATUS_ROLLED_BACK));

        // then: 메시지가 가지 않는다.
        assertThat(dispatcher.hasNoDispatchFor(EVENT_ID.toString())).isTrue();
    }

    @Test
    @DisplayName("이전 수색 차수가 없는 전환의 메시지에는 fromOpId가 담기지 않는다")
    void op_transitioned_without_previous_op_omits_from_op_id() {
        // given: 수색 차수가 없던 사건에 첫 수색 차수가 열렸다.
        OperationalPeriodTransitionedFcmDispatchConsumer consumer = consumerWithAssignedToken();
        EventPublishRequest event = opTransitionedEvent();
        event.getPayload().put("fromOpId", null);

        // when: 수색 차수 전환 이벤트가 처리된다.
        consumer.consume(event);

        // then: 메시지에 fromOpId 키가 없다.
        assertThat(dispatcher.findByEventId(EVENT_ID.toString()).orElseThrow().payload())
                .doesNotContainKey("fromOpId");
    }

    private OperationalPeriodTransitionedFcmDispatchConsumer consumerWithAssignedToken() {
        IncidentMapper incidentMapper = mock(IncidentMapper.class);
        FcmTokenQuery fcmTokenQuery = mock(FcmTokenQuery.class);
        when(incidentMapper.findActiveAssignmentAccountIds(INCIDENT_ID))
                .thenReturn(List.of(ACCOUNT_ID.toString()));
        when(fcmTokenQuery.activeByAccounts(List.of(ACCOUNT_ID)))
                .thenReturn(
                        List.of(
                                new FcmTokenRow(
                                        UUID.fromString("33333333-3333-3333-3333-333333337101"),
                                        UUID.fromString("22222222-2222-2222-2222-222222227101"),
                                        "app-instance-7101",
                                        "cipher:fcm-token-7101",
                                        "hash-7101",
                                        FcmTokenStatus.ACTIVE,
                                        1L)));
        return new OperationalPeriodTransitionedFcmDispatchConsumer(
                incidentMapper, fcmTokenQuery, dispatcher);
    }

    private EventPublishRequest opTransitionedEvent() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("opId", NEXT_OP_ID.toString());
        payload.put("fromOpId", PREVIOUS_OP_ID.toString());
        payload.put("toOpId", NEXT_OP_ID.toString());
        return EventPublishRequest.builder()
                .eventId(EVENT_ID)
                .incidentId(INCIDENT_ID)
                .type("OP_TRANSITIONED")
                .payloadFormatVersion(1)
                .sourceEntityType("operational_period")
                .sourceEntityId(NEXT_OP_ID)
                .occurredAt(Instant.parse("2026-12-02T01:00:00Z"))
                .payload(payload)
                .build();
    }
}

package com.surimap.operationalperiod.event;

import com.surimap.client.fcm.FcmDispatcherPort;
import com.surimap.global.event.DomainEventConsumer;
import com.surimap.global.event.EventPublishRequest;
import com.surimap.incident.repository.IncidentMapper;
import com.surimap.policephone.query.FcmTokenQuery;
import com.surimap.policephone.query.FcmTokenRow;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// 화면을 꺼 둔 업무폰도 수색 차수가 바뀐 것을 알 수 있도록 사건에 배정된 계정의 업무폰으로 보낸다.
@Component
public class OperationalPeriodTransitionedFcmDispatchConsumer implements DomainEventConsumer {

    private static final String OP_TRANSITIONED = "OP_TRANSITIONED";
    private static final Logger log =
            LoggerFactory.getLogger(OperationalPeriodTransitionedFcmDispatchConsumer.class);

    private final IncidentMapper incidentMapper;
    private final FcmTokenQuery fcmTokenQuery;
    private final FcmDispatcherPort fcmDispatcher;

    public OperationalPeriodTransitionedFcmDispatchConsumer(
            IncidentMapper incidentMapper,
            FcmTokenQuery fcmTokenQuery,
            FcmDispatcherPort fcmDispatcher) {
        this.incidentMapper = incidentMapper;
        this.fcmTokenQuery = fcmTokenQuery;
        this.fcmDispatcher = fcmDispatcher;
    }

    @Override
    public boolean supports(EventPublishRequest event) {
        return event != null && OP_TRANSITIONED.equals(event.getType());
    }

    @Override
    public void consume(EventPublishRequest event) {
        List<UUID> accountIds =
                parseAccountIds(
                        incidentMapper.findActiveAssignmentAccountIds(event.getIncidentId()));
        if (accountIds.isEmpty()) {
            return;
        }
        List<String> recipients =
                fcmTokenQuery.activeByAccounts(accountIds).stream()
                        .map(FcmTokenRow::tokenCiphertext)
                        .filter(Objects::nonNull)
                        .map(this::decryptToken)
                        .distinct()
                        .toList();
        if (recipients.isEmpty()) {
            return;
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", OP_TRANSITIONED);
        payload.put("incidentId", event.getIncidentId().toString());
        payload.put("opId", String.valueOf(event.getPayload().get("opId")));
        // 이전 수색 차수가 없으면 키를 넣지 않는다. 키가 없으면 업무폰의 fromOpId는 null이 된다.
        Object fromOpId = event.getPayload().get("fromOpId");
        if (fromOpId != null) {
            payload.put("fromOpId", fromOpId.toString());
        }

        String eventId = event.getEventId().toString();
        sendAfterCommit(recipients, payload, eventId);
    }

    // 메시지를 받은 뒤 조회되는 현재 수색 차수가 새 수색 차수가 되도록, 메시지는 커밋된 뒤에 보낸다.
    // 수색 차수 전환이 롤백되면 열리지 않은 수색 차수의 메시지는 보내지 않는다.
    private void sendAfterCommit(
            List<String> recipients, Map<String, Object> payload, String eventId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send(recipients, payload, eventId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        send(recipients, payload, eventId);
                    }
                });
    }

    private void send(List<String> recipients, Map<String, Object> payload, String eventId) {
        try {
            fcmDispatcher.send(recipients, payload, eventId);
        } catch (RuntimeException exception) {
            log.warn(
                    "failed to dispatch operational period transitioned FCM eventId={}",
                    eventId,
                    exception);
        }
    }

    private List<UUID> parseAccountIds(List<String> accountIds) {
        if (accountIds == null) {
            return List.of();
        }
        return accountIds.stream().map(this::parseUuidOrNull).filter(Objects::nonNull).toList();
    }

    private UUID parseUuidOrNull(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private String decryptToken(String tokenCiphertext) {
        return tokenCiphertext.startsWith("cipher:")
                ? tokenCiphertext.substring("cipher:".length())
                : tokenCiphertext;
    }
}

package com.surimap.client.fcm;

import java.util.List;
import java.util.Map;

/**
 * FCM 발송 포트.
 *
 * <p>FCM data message 발송 경계를 추상화한다. 기본 프로파일은 {@code MockFcmDispatcher}로 payload와 recipient를 기록하고,
 * 운영 설정에서는 FCM HTTP v1 API로 실제 FCM 발송을 수행한다.
 *
 * <p>반환값은 발송을 접수한 결과다. Firebase 구현에서는 발송과 재시도가 별도 thread에서 실행된다. 끝내 보내지 못한 수는 그 구현의 로그에 남는다.
 */
public interface FcmDispatcherPort {

    /**
     * FCM 메시지 발송을 접수한다.
     *
     * @param recipients FCM token 목록 또는 mock recipient 목록
     * @param payload FCM data payload (type, incidentId, status, version, policePhoneId 등)
     * @param eventId 이벤트 추적용 ID
     * @return 접수 결과. 업무폰 수신을 뜻하지 않는다.
     */
    DispatchResult send(List<String> recipients, Map<String, Object> payload, String eventId);

    /** FCM 전송 결과. */
    record DispatchResult(
            String eventId, int successCount, int failureCount, List<String> failedRecipients) {
        public static DispatchResult allSuccess(String eventId, int count) {
            return new DispatchResult(eventId, count, 0, List.of());
        }

        public static DispatchResult allFailed(String eventId, List<String> recipients) {
            return new DispatchResult(eventId, 0, recipients.size(), recipients);
        }

        public boolean isFullySuccessful() {
            return failureCount == 0;
        }
    }
}

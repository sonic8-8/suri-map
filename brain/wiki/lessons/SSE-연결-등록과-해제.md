---
title: SSE 연결 등록과 해제
description: 연결 목록의 등록과 해제는 구독 대상 키 안에서 원자적으로 하고, 연결이 끝나는 모든 경로에 해제를 단다.
type: lesson
created: 2026-12-16
updated: 2026-12-16
checked: 8f1afdb8a5a357fbdf41588fe8f32d48708ee1a1
---
SSE 연결의 생명주기 코드를 바꿀 때 지킬 교훈이다.

## 교훈

등록과 해제는 같은 구독 대상 키 안에서 원자적으로 갱신한다. 조회와 추가를 따로 하면 재접속과 이전 연결 정리가 겹칠 때 지워진 목록에 새 연결이 들어간다. 목록 전체를 잠그면 다른 구독 대상까지 묶이므로 키별 갱신을 쓴다. [[docs/problem-solving-records/22-sse-registration-lost-during-reconnect]] 초기 전송 중에 끊기는 경우처럼 연결이 끝나는 모든 경로에서 등록을 해제한다(에이전트 가설). [[docs/problem-solving-records/21-sse-initial-send-disconnect-cleanup]] 등록 뒤 닫으면 목록이 비는지 반복 테스트로 지킨다. [[docs/problem-solving-records/3-sse-session-remains-after-disconnect]]

## 관측

- [[docs/problem-solving-records/3-sse-session-remains-after-disconnect]] 끊긴 연결이 목록에 남는지 검증한 적이 없어 반복 등록, 해제 테스트를 더했다.
- [[docs/problem-solving-records/21-sse-initial-send-disconnect-cleanup]] 초기 전송 중 끊긴 연결이 종료 콜백을 등록하기 전에 예외가 나서 다음 이벤트까지 남았다. 기록은 SseEmitter를 유지한다고 적었지만, 지금 코드는 SseEmitter 대신 Servlet에 직접 쓴다.
- [[docs/problem-solving-records/22-sse-registration-lost-during-reconnect]] 재접속과 이전 연결 정리가 겹치면 새 연결이 이벤트를 하나도 받지 못했다.

## 코드

- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventConnectionRegistry.java#ServerSentEventConnectionRegistry.register(ConcurrentMap,UUID,LiveServerSentEventSender)`] 키별 원자적 등록
- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventConnectionRegistry.java#ServerSentEventConnectionRegistry.unregister(ConcurrentMap,UUID,LiveServerSentEventSender)`] 키별 원자적 해제
- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventStream.java#ServerSentEventStream.attachRegistration(AutoCloseable)`] 연결이 끝날 때 등록을 해제한다

## 관계

- [속함:: [[brain/wiki/domains/채널]]] 웹 채널은 SSE로 받는다

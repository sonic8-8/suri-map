---
title: SSE 연결 격리
description: 상황판 SSE 연결 하나가 실패하거나 느려도 다른 연결과 공용 스레드를 막지 않게 한다. 연결 오류는 그 연결만 닫고 서버 내부 오류는 올린다.
type: lesson
created: 2026-12-16
updated: 2026-12-16
checked: 63bb21b5474e63268a6f8bac8e4b9cbff19dabd6
---
상황판 SSE 전송 코드를 바꿀 때 지킬 교훈이다.

## 교훈

연결 하나의 실패나 지연은 그 연결 안에 가둔다. 닫힌 연결의 예외는 그 연결만 목록에서 빼고 나머지 전송을 계속한다. 메시지 변환처럼 서버 내부 처리의 실패는 삼키지 않고 호출부에 올린다. 모두 무시하면 작업을 성공으로 잘못 기록하기 때문이다. [[docs/problem-solving-records/18-marker-notification-interrupted-by-sse-connection-failure]] 느린 소켓 때문에 공용 스레드가 기다리지 않게, 연결마다 대기열을 두고 Servlet 비차단 쓰기로 보낸다. 전용 스레드 풀만 나누면 그 풀이 고갈될 때 정상 연결이 기다리는 문제가 남는다. [[docs/problem-solving-records/29-slow-sse-connection-blocks-live-delivery]]

연결별 대기 한도 1,000개와 1MiB는 로컬 검증 초기값이고 운영 한도가 아니다. [[docs/features/event-delivery]]

## 관측

- [[docs/problem-solving-records/18-marker-notification-interrupted-by-sse-connection-failure]] 닫힌 연결 하나의 예외로 순회가 멈춰, 뒤쪽 상황판이 발견 알림을 받지 못했다.
- [[docs/problem-solving-records/29-slow-sse-connection-blocks-live-delivery]] 한 스레드가 연결마다 쓰기를 기다려, 느린 연결 하나가 다른 상황판 갱신과 일반 HTTP 요청까지 늦췄다.
- [[docs/problem-solving-records/31-sse-transport-comparison]] 비차단 구현을 SseEmitter, 가상 스레드와 비교하는 측정은 아직 하지 않았다.

## 코드

- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventConnectionRegistry.java#ServerSentEventConnectionRegistry.sendToRegisteredSenders(ConcurrentMap,UUID,ServerSentEventMessage,Consumer)`] 실패한 연결만 빼고 전송을 계속한다
- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventStream.java#ServerSentEventStream.sendAvailableEvents()`] 연결마다 비차단 쓰기로 보낸다
- [코드:: `backend/src/main/java/com/surimap/global/sse/ServerSentEventConnection.java#ServerSentEventConnection.send(ServerSentEventMessage,Runnable)`] 연결별 대기열과 대기 한도

## 관계

- [속함:: [[brain/wiki/domains/채널]]] 웹 채널은 SSE로 받는다

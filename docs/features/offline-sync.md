# 오프라인 저장과 재전송

앱의 미전송 기록, 재시도, 중복 요청, 사건 종료 후 정리를 바꿀 때 확인할 기록이다. 옛 S6의 필요한 요구와 구현 차이를 남겼다. **기존 요구**는 후속 작업에서 유효성과 범위를 다시 확인할 대상이며, 이번 정리로 새 구현 기준을 확정한 것은 아니다.

현재 구현 설명은 2026-09-18 정적 코드 대조 결과다. 앱이 서버로 쓰기를 다시 보내는 Outbox와 서버가 상황판에 이벤트를 다시 보내는 [SSE 재전송](./event-delivery.md)은 구분한다.

## 먼저 저장하고, 서버 반영을 확인한 뒤 정리

- 로컬 저장 우선·유실 및 중복 방지·서버 반영 전 원본 보존은 [PRD의 동기화 요구](../prd.md#오프라인-사용동기화)를 따른다. [RoomSyncClient](../../android/app/src/main/java/com/surimap/core/sync/RoomLocalSyncServices.kt)는 Outbox와 로컬 쓰기 데이터를 트랜잭션으로 저장하고, 별도 전송 처리가 성공 응답을 확인한 뒤 ACK를 기록한다.
- 복구 중 일부만 성공하면 항목별 결과를 남긴다. 프로세스 종료, 서버 저장 후 응답 유실, 응답 수신 후 로컬 ACK 저장 전 종료를 각각 검증해야 한다. 로컬 저장 테스트의 통과만으로 실제 서버·상황판까지 전달됐다고 판단하지 않는다.
- 재전송 시 작성자가 바뀌는 문제는 [문제 해결 기록 6](../problem-solving-records/6-outbox-account-ownership.md)이 분석했고, 결론은 [ADR-0039](../adr/0039-logged-out-records-sent-with-offline-token.md)를 따른다. 옛 S6의 업무폰 단위 큐 설명을 작성자 보존 정책으로 채택하지 않는다.

## 작성 계정별 토큰으로 전송

- **작성 계정 저장 (2026-11-27 #63, Android JVM 테스트와 Room migration 테스트로 확인)**: 마커, 수색 경로와 GPS 묶음, 근무, 인수인계 메모를 만들면 그때 로그인해 있던 계정이 outbox 기록의 작성 계정(`author_account_id`)으로 저장된다. 이 열은 Room 버전 8 migration에서 더해진다. migration 전에 만든 기록은 남는다. 이 기록의 작성 계정은 비어 있다.
- 수색 구역 경계 알림의 outbox 기록에도 작성 계정이 저장된다(2026-11-27 #63, Android JVM 테스트로 확인). 경계 알림은 Backend에서 토큰의 계정으로 배정 구역을 확인한 뒤 저장된다. 그래서 다른 계정의 토큰으로 전송되면 다른 사람의 알림으로 저장되거나 거절된다.
- 오프라인 패키지 설치 상태의 outbox 기록에는 작성 계정이 저장되지 않는다. Backend에서 설치 상태를 저장할 때 토큰의 계정은 사건 접근 확인에만 쓰인다([OfflinePackageService](../../backend/src/main/java/com/surimap/offlinepackage/service/OfflinePackageService.java)). 설치 상태에는 계정이 기록되지 않는다. 작성 계정이 비어 있는 기록은 전송할 때 로그인해 있는 계정의 토큰으로 전송된다.
- **작성 계정의 토큰으로 전송 (2026-11-27 #63, 가짜 Keycloak 응답을 쓰는 Android JVM 테스트로 확인)**: 전송 대상 기록은 기록마다 작성 계정의 토큰으로 전송된다([RoomOutboxReplay](../../android/app/src/main/java/com/surimap/core/sync/RoomLocalSyncServices.kt)). 전송 대상 기록은 미전송 기록 가운데 `FAILED_FINAL`이 아닌 기록이다. 토큰은 [OutboxAccessTokens](../../android/app/src/main/java/com/surimap/core/auth/OutboxAccessTokens.kt)에서 작성 계정의 상태로 정해진다.

| 작성 계정의 상태 | 전송에 쓰는 토큰 |
|---|---|
| 로그인해 있다 | 화면 세션의 토큰 |
| 로그아웃했고 offline token이 있다 | 그 계정의 offline token |
| 로그아웃했고 offline token이 없다 | 전송하지 않는다. 기록은 outbox에 남는다. |

- 다른 계정의 토큰으로는 전송하지 않는다. 아무도 로그인하지 않았을 때와 앱을 다시 켠 뒤에도 저장된 offline token으로 전송된다.
- 로그아웃한 계정의 offline token이 갱신에서 거절되면 그 토큰은 지워진다. 그 계정의 기록은 남는다. 그 계정이 다시 로그인하면 남은 전송 대상 기록은 새 offline token으로 전송된다. 로그인할 때와 "다른 계정으로 로그인"을 누를 때 그 계정의 기록이 있는 사건마다 전송이 예약된다.
- 통신 문제로 토큰을 갱신하지 못한 기록이 있으면 WorkManager 재시도가 예약된다. offline token이 없는 계정의 기록만 남은 경우에는 재시도가 예약되지 않는다. 그 계정이 다시 로그인하면 전송이 예약된다.
- **현재 차이**: 근무 종료 요청은 같은 작성 계정의 앞선 경로, 마커, 사진, 인수인계 메모 기록이 끝난 뒤에 전송된다. 이전에는 그 업무폰의 앞선 기록이 모두 끝나야 전송됐다. 근무 종료 요청을 보내지 못하는 동안에도 다른 계정의 기록은 계속 전송된다.
- offline token의 발급, 철회, 30일 뒤 삭제는 [인증과 접근 권한 기능 정의 문서](./authentication.md#로그아웃한-사람의-offline-token)에 적었다.
- **MDM 전제로 생략한 조건**: 업무폰을 MDM으로 관리한다는 전제에서 업무폰의 offline token에 토큰 교체, 암호화 저장, 최대 기간 제한을 두지 않았다. 미전송 기록이 있는 동안에는 로그아웃한 사람의 offline token이 업무폰에 남을 수 있다. 이유와 위험은 [ADR-0039의 MDM 전제](../adr/0039-logged-out-records-sent-with-offline-token.md#mdm-전제로-생략한-보안-조건)에 있다.
- **로컬 Backend 확인 (2026-11-27 #63 검수, 로컬 Backend와 로컬 Keycloak 26.6.1에서 curl로 확인)**: 작업자는 B가 로그인해 있는 동안 A의 offline token으로 access token을 받았다. 그 토큰으로 근무 시작과 종료, 마커, 수색 경로와 GPS 묶음, 인수인계 메모를 전송했다. 서버에서 다시 읽은 작성 계정은 모두 A였다. 요청은 앱에서 보내는 요청과 같은 형태로 curl에서 보냈다. 앱에서 기록마다 작성 계정의 토큰을 고르는 동작은 이 확인에 들어 있지 않다. 그 동작은 JVM 테스트로만 확인했다. 이 확인에서는 사건이 열려 있었다. 현재 수색 차수와 A의 배정도 유효했다. 토큰이 유효해도 사건 종료나 배정 해제로 서버에서 거절될 수 있다.
- **확인하지 않은 것**: 실기기에서 B가 로그인해 있는 동안 A의 기록이 전송되는지는 확인하지 않았다. `FAILED_FINAL` 기록을 다시 보내는 방법과 재시도 한도는 이번 범위가 아니다.

## 로그인한 사람에게 보이는 미전송 기록

- **표시 규칙 (2026-12-02 #69)**: 업무폰 한 대를 여러 사람이 각자 계정으로 번갈아 쓴다. 그래서 작업자는 화면의 미전송 기록을 outbox 행의 작성 계정(`author_account_id`)으로 거르도록 고쳤다. 조건은 [OutboxDao](../../android/app/src/main/java/com/surimap/core/database/OutboxDao.kt)의 `OUTBOX_ROW_VISIBLE_TO_ACCOUNT`에 있다.

| outbox 행 | 화면 표시 |
|---|---|
| 로그인한 사람이 작성 계정인 행 | 보인다. |
| 다른 사람이 작성 계정인 행 | 보이지 않는다. |
| 작성 계정이 없는 옛 행 | 누구의 기록인지 알 수 없으므로 로그인한 사람에게 보인다. |
| 오프라인 패키지 설치 상태의 행 | 사람이 남긴 기록이 아니므로 누구에게도 보이지 않는다. |

- 이 규칙은 다음 표시에 적용된다.
  - 수색 지도의 미전송 마커
  - 수색 지도와 사건 홈의 전송 대기와 재전송을 합친 건수, 처리 불가 건수와 처리 불가 알림
  - 사건 홈의 "미전송 진단 보기" 버튼
  - 수색 지도의 "미전송 기록 적체" 경고와 "오프라인 기록 중" 경고
  - 수색 지도와 미전송 기록 화면에 나오는 가장 오래된 미전송 기록의 시각
  - 미전송 기록 화면의 목록과 건수
- 앱이 켜져 있는 동안 사건별로 남겨 둔 수색 지도 상태는 로그인한 계정이 바뀌면 비워진다. 앞사람의 미전송 마커가 그 상태에 남아 있을 수 있기 때문이다.
- 앞사람이 "확인"을 누르지 않은 인수인계 메모 저장 알림과 수색 경로 종료 요청 저장 알림도 로그인한 계정이 바뀌면 사라진다. 이 알림에는 앞사람의 기록이 미전송인지가 함께 나오기 때문이다.
- 재전송은 작성 계정과 관계없이 사건과 업무폰의 전송 대기와 재전송을 합친 건수로 예약된다. 화면에 보이지 않는 다른 사람의 전송 대상 기록도 업무폰에 그 사람의 토큰이 있으면 그 토큰으로 전송된다. 시각 보정, 다음 시도 시각, 앞선 기록의 재전송 조건은 그대로 적용된다. 오프라인 패키지 설치 상태의 행도 전과 같은 조건으로 전송된다.
- 처리 불가 기록은 작성한 사람이 그 업무폰에 다시 로그인하면 그 사람에게 보인다. 다시 로그인하지 않으면 누구에게도 보이지 않는다. 최종 실패한 기록은 다시 로그인해도 전송되지 않는다([ADR-0039](../adr/0039-logged-out-records-sent-with-offline-token.md)).
- **테스트로 확인한 것 (2026-12-02 #69)**: A가 기록을 남기고 로그아웃한 뒤 B가 로그인하는 상황은 [Android JVM 테스트](../../android/app/src/test/java/com/surimap/feature/outbox/OtherAccountUnsentRecordsTest.kt)로 확인했다. 조회 조건에서 이 규칙을 빼면 그 테스트는 실패한다.
- **에뮬레이터로 확인한 것 (2026-12-02 #69, 개발 서버)**: A가 비행기 모드에서 수색을 시작해 마커를 하나 만들었다. A가 로그아웃한 뒤 비행기 모드를 껐다. B가 같은 에뮬레이터에 로그인해 같은 사건의 수색 지도를 열었다.
  - B의 미전송 기록 화면에는 "처리 불가 없음"이 보였다. 업무폰에 남은 A의 처리 불가 경로 기록은 보이지 않았다.
  - B의 수색 지도에는 "수색 대기", "기록 대기", "00:00"이 보였다. A가 시작한 수색의 기록 상태는 보이지 않았다.
  - A의 마커는 B가 로그인하기 전에 서버에 저장됐다. 서버에 저장된 작성 계정은 A였다.
- **확인하지 않은 것**:
  - A의 마커는 B가 로그인하기 전에 전송됐다. 그래서 전송되지 않은 A의 마커가 B의 수색 지도에 보이지 않는지는 확인하지 못했다.
  - B가 수색 지도를 열 때 A의 마커는 이미 전송됐다. A의 경로 기록은 처리 불가였다. 그래서 "오프라인 기록 중" 경고와 "미전송 기록 적체" 경고가 B에게 보이지 않는지는 확인하지 못했다.
  - B가 로그인해 있는 동안 A의 기록이 전송되는지는 확인하지 않았다.
  - 인수인계 메모 저장 알림과 수색 경로 종료 요청 저장 알림이 계정을 바꾸면 사라지는지는 화면에서 확인하지 않았다.
  - 사건 홈은 B로 로그인한 뒤 화면에서 확인하지 않았다.
  - 실기기에서는 계정을 바꿔 로그인해 보지 않았다.
  - 수색 지도, 사건 홈, 미전송 기록 화면에서 로그인한 계정을 넘겨 조회하는 코드는 테스트로 확인하지 않았다. 작업자가 코드를 읽어 확인했다. 테스트에서 소스 문자열로 확인한 코드는 두 가지뿐이다. 하나는 재전송 예약에 쓰는 건수를 조회하는 코드다. 다른 하나는 계정이 바뀌면 사건별 수색 지도 상태와 두 알림을 비우는 코드다.

## 재전송 순서와 부분 실패

- **기존 요구**: 마커 생성이 실패하면 그 마커에 의존하는 사진만 대기하고, 관련 없는 경로·패키지 요청은 계속 처리한다. 선행 요청 확인과 요청 순번을 함께 사용한다.
- **현재 차이**: [OutboxDao](../../android/app/src/main/java/com/surimap/core/database/OutboxDao.kt)는 사건과 업무폰별로 후보를 `sequence` 순서로 정렬한다. `parentOperationId`는 저장하지만 일반적인 선행 요청 ACK 검사에는 사용하지 않는다. [RoomOutboxReplay](../../android/app/src/main/java/com/surimap/core/sync/RoomLocalSyncServices.kt)의 별도 대기 검사는 근무 종료 요청에 한정된다. 순번 정렬만으로 모든 의존 관계가 보장되지는 않는다.

## 중복 요청과 응답 복구

- **기존 요구**: 같은 요청은 저장된 응답을 돌려주고, 같은 멱등키에 다른 본문이 오면 거부한다. 서버 저장은 끝났지만 응답 캐시가 없으면 원래 결과를 복원해 업무 데이터를 다시 만들지 않는다.
- **현재 차이**: [IdempotentWriteService](../../backend/src/main/java/com/surimap/sync/idempotency/IdempotentWriteService.java)에 응답 재사용·복구 호출이 있다. 다만 [복구 등록부](../../backend/src/main/java/com/surimap/sync/idempotency/IdempotencyReplayRecoveryRegistry.java)에 기능별 복구 구현을 등록하는 운영 호출은 찾지 못했다. 복구용 대역을 쓰는 테스트와 실제 복구 연결을 구분한다.
- **다시 정할 조건**: S6는 응답 복구 실패의 `write_conflict`를 재시도 대상으로 설명하면서, 다른 절에서는 최종 실패로 분류했다. 현재 [HTTP 전송기](../../android/app/src/main/java/com/surimap/core/network/NetworkOutboxSender.kt)는 이 응답을 최종 실패로 처리한다. 재시도 여부를 문서 한쪽에 맞춰 변경하지 않고 오류 원인과 실제 소비자를 확인한다.

## 사건 종료 후 남은 기록

- **기존 요구**: 종료 전에 기록한 요청은 마지막으로 한 번 전송하고, 이후의 새 기록·수동 재시도는 막는다. 서버 반영이 확인된 기록만 정리하고 미전송·최종 실패 기록은 삭제 대기로 남긴다. 보존 중인 기록의 최종 삭제 조건은 미정이었다.
- **현재 차이**: [앱 종료 처리](../../android/app/src/main/java/com/surimap/core/sync/RoomLocalSyncServices.kt)는 종료 상태를 기록하고 마지막 전송을 호출한다. 그러나 [Android 지침](../../android/AGENTS.md#offline-first)은 종료 후 새 전송을 막도록 설명하고, [마커 API](../api/api-spec.md#46-marker--photo)도 종료 사건의 쓰기를 거부한다. 종료 전 기록의 반영 허용 조건과 개인정보 파기 시점은 서버·앱을 함께 확인해 합의한다.
- **진단 API의 한계**: [OutboxRequeueController](../../backend/src/main/java/com/surimap/sync/outbox/OutboxRequeueController.java)는 실제 사건 상태를 조회하지 않고 고정된 사건 ID 두 개로 종료를 판정한다. 응답을 반환하는 것과 앱의 큐를 다시 예약하거나 서버에 진단 기록을 저장하는 것도 별개다. 배정 권한·종료 판정·호출 연결을 후속 작업에서 확인한다.

## 수색 지도 캐시

수색 지도에 쓰는 서버 응답은 업무폰의 Room DB에 캐시로 저장된다. 캐시는 서버에서 다시 받을 수 있는 데이터다. 아래 내용은 2026-12-02 #66에서 Android JVM 테스트(Robolectric)로 확인했다. 개발 서버에 연결한 에뮬레이터에서는 이전 버전의 데이터를 둔 채 앱을 업데이트한 뒤 수색을 시작하고 마커 유형을 눌러도 앱이 종료되지 않는 것을 확인했다. 실기기에서는 확인하지 않았다.

- 수색 경로는 경로마다 한 행으로 저장된다. 키는 (사건, 수색 차수, 경로 ID)다. 나머지 응답의 키는 (사건, 수색 차수, 계정, 응답 종류)다. 업무폰 ID는 키에 없다([SearchMapResponseCache](../../android/app/src/main/java/com/surimap/feature/search/data/SearchMapResponseCache.kt)).
- 초기 마커 캐시에는 오프라인 패키지 manifest 가운데 배정된 수색 구역과 초기 마커만 저장된다.
- 캐시 행을 읽다가 크기 오류(`SQLiteBlobTooBigException`)가 나면 그 행은 본문을 읽지 않고 키로 지워진다. 그 뒤에는 캐시가 없는 것으로 처리되어 서버에서 다시 받는다. 수색 경로는 한 행이라도 읽지 못하면 그 수색 차수의 수색 경로 캐시 전체가 없는 것으로 처리된다.
- 수색 경로가 아닌 응답이 CursorWindow보다 크면 본문과 revision이 모두 저장되지 않는다. CursorWindow 크기는 기기마다 다를 수 있다. 그래서 저장한 행을 다시 읽어 보는 방법으로 확인하도록 구현했다.
- 서버와 revision이 같아도 캐시 본문을 읽지 못하면 서버에서 다시 받는다.
- Room 버전 9 migration에서 이전 캐시는 읽지 않고 지워진다. 앱을 업데이트한 직후 오프라인이면 서버에서 다시 받기 전까지 캐시에 저장된 지도 데이터가 나오지 않는다.
- **큰 경로 하나**: 경로 하나가 CursorWindow보다 클 때의 처리는 따로 만들지 않았다. 개발 서버에서 가장 큰 경로 하나는 69,865바이트였다(2026-12-02 사용자 결정). 그런 경로에는 위의 크기 오류 처리만 적용된다. 그런 경로가 있으면 수색 지도를 불러올 때마다 그 수색 차수의 수색 경로를 서버에서 다시 받는다. 오프라인에서는 그 수색 차수의 수색 경로가 그려지지 않는다.

## 시간 보정·재시도·상태 표시

- [기록 시각과 서버 수신 시각을 나눈 이유](../adr/0012-recorded-and-received-time.md)를 참고하되, 오래전에 기록한 좌표와 틀어진 단말 시계를 구분한다. 현재 전송 후보 쿼리는 **기록 시각과 보정 시각의 차이**를 사용한다. S6의 전송 시점 기준 설명을 그대로 적용해 오래된 오프라인 기록을 거부하지 않는다.
- 재시도 간격, 상한, 횟수, 시간 제한은 [RoomOutboxReplay](../../android/app/src/main/java/com/surimap/core/sync/RoomLocalSyncServices.kt), 오류 분류는 HTTP 전송기와 대조한다. 현재 코드나 옛 fixture의 수치를 새 서비스 기준으로 승인한 것은 아니다. 복구 목표 시간은 [Issue #8](../problem-solving-records/8-gps-collection-transmission-basis.md)에서 별도로 측정하고 정한다.
- **기존 표시·관측 요구**: 미전송 수, 항목별 실패와 재시도 가능 여부를 구분하고 내부 오류 문자열 대신 사용자가 이해할 안내를 제공한다. GPS·배터리·지도·오프라인 경고는 서버 없이 동작해야 한다. 기준값은 [LocalWarningMonitor](../../android/app/src/main/java/com/surimap/core/sync/LocalWarningMonitor.kt)와 대조하고, 실패·재시도 로그와 메트릭의 실제 연결도 별도로 확인한다.
- 사진 업로드 복구와 수색 차수 불일치의 미연결 부분은 [마커·사진의 복구와 삭제](./marker-photo.md), 공개 요청·응답은 [Sync API 참고](../api/api-spec.md#47-sync--offline)를 따른다.

## 테스트 입력과 원문

- [공용 fixture](../../test-fixtures/common-fixtures.json)의 `confirmed.outboxReplay`, `terminalStateRules`, `outboxSharedRules`는 그대로 사용한다. S6 전체 복사본은 아니며, 종료 재시도 사례와 실패 분류 5개는 원문과 같다.
- 원문에는 공용 데이터와 다른 `PACKAGE_STATUS` 및 사진·알림의 옛 기대 상태 `FINALIZED`, `READY_FOR_FANOUT`도 있다. 이를 현재 실행 입력에 덮어쓰지 않는다. 원문에만 있는 기대값은 아래 Git 기록에 보존한다.
- 문서의 schema 이름·문장 순서만 검사하던 테스트 2개는 제거했다. 남은 데이터 검사 2개는 기존 [Outbox fixture 테스트](../../backend/src/test/java/com/surimap/sync/outbox/OutboxRetryDiagnosticsFixtureTest.java)에 합쳤다. 실제 Room 저장·재전송 처리는 [Android 테스트](../../android/app/src/test/java/com/surimap/core/sync/RoomLocalSyncServicesTest.kt)에서 확인하며, 이 테스트의 HTTP 전송은 대역이다.
- 과거 요구·미정 사항·구현 계획과 전체 fixture: [S6 원문 (`ef5153f9`)](https://github.com/sonic8-8/suri-map/blob/ef5153f951c89866700c91ac3277947418f8926c/docs/spec/specs/S6.json). 기존 주석·시험 기록의 S6 표기는 이 원문을 가리킨다.

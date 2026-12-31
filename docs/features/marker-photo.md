# 마커·사진의 복구와 삭제

마커 생성 시 사진 포함, 생성 후 사진 추가, 재시도·삭제·수색 차수 충돌 처리를 바꿀 때 확인할 기록이다. 사용자와 합의해 반영한 동작과 옛 S5의 미확인 요구를 구분한다. **기존 요구**는 후속 작업에서 유효성과 범위를 다시 확인할 대상이다.

사진 포함 생성은 2026-09-22 구현·서비스 테스트로 확인했다. 나머지 구현 설명은 2026-09-18 정적 코드 대조 결과이며, 실제 앱의 통신 복구·재시작·사진 삭제를 검증한 결과와 구분한다.

## 사진을 포함한 마커 생성과 생성 후 사진 추가

처음부터 포함한 사진은 마커의 초기 상태다. 사진 수만큼 마커를 수정한 것으로 기록하지 않는다.

1. 앱이 사진 파일을 object storage에 먼저 업로드한다. 서버는 사진 ID·object key·대기 상태를 보관한다.
2. 앱이 마커 생성 요청에 사진 ID와 파일 정보를 포함한다. [AppMarkerService](../../backend/src/main/java/com/surimap/app/service/marker/AppMarkerService.java)는 같은 DB 트랜잭션에서 마커와 사진 첨부를 저장한 뒤 `MARKER_CREATED` 하나를 기록한다. 마커는 `ACTIVE`, 버전 1이며 지원 요청·발견 알림은 별도로 유지한다.
3. 생성 후 새 사진을 추가하면 [PhotoService](../../backend/src/main/java/com/surimap/app/service/photo/PhotoService.java)가 마커를 `UPDATED`로 변경하고 버전 증가·`MARKER_UPDATED` 기록을 함께 처리한다.

파일 자체는 DB 트랜잭션에 포함되지 않는다. 첨부 실패 시 마커·이벤트·요청 처리 기록과 앞서 성공한 첨부를 롤백하되, 만료·업로드 정보 불일치로 실패 처리한 사진의 `FAILED` 상태는 독립 저장한다. 마커에 임시 업로드 URL을 저장하지 않고, 조회할 때 사진의 object key로 조회용 URL을 만든다.

[AppMarkerServiceTest](../../backend/src/test/java/com/surimap/app/service/marker/AppMarkerServiceTest.java)에서 실제 PostgreSQL/PostGIS로 여러 사진의 초기 첨부, 생성 후 추가, 재요청, 뒤쪽 사진 만료 시 전체 롤백을 검증한다. 파일 저장소·FCM은 대역을 사용하므로 실제 업로드·업무폰 수신·상황판 사진 표시까지 검증한 것은 아니다.

## 마커 수정 권한과 알림 수신 업무폰

업무폰은 여러 계정이 돌려쓰므로 마커와 마커 알림은 업무폰이 아니라 계정으로 다룬다(2026-11-25 #57, Backend HTTP API 테스트와 Android JVM 테스트로 확인).

- 마커와 마커 알림에는 업무폰 ID를 저장하지 않는다. 마커 조회와 생성 응답, 상황판의 `marker`와 `marker_notification` 행, 마커 SSE와 FCM payload에도 `policePhoneId`가 없다. 사진 첨부로 나가는 `MARKER_UPDATED`에도 없다.
- 마커 목록의 `accountId`가 로그인한 계정과 같고 그 사건에서 근무 중일 때만 앱에 수정 버튼이 나온다. 같은 업무폰이라도 다른 계정이 남긴 마커는 읽기 전용이다. 근무 중이 아니면 본인이 남긴 마커도 읽기 전용이다. 새 마커도 만들 수 없다(2026-12-22 #110, Android JVM 테스트로 확인, [조회 모드](handover.md#근무와-수색-경로를-함께-시작하고-끝낸다)).
- 마커 알림의 수신 업무폰은 FCM을 보낼 때 수신 계정의 ACTIVE FCM 토큰으로 정한다. 계정 A가 쓰던 업무폰에서 계정 B가 토큰을 다시 등록하면, 그 업무폰으로는 B의 알림만 간다. 알림 스냅샷에는 수신 계정만 남고 수신 업무폰 목록은 없다.
- 상황판의 마커 알림에는 작성 계정의 표시 이름(`createdByAccountDisplayName`)이 나온다. 이 이름은 알림을 만들 때 사건 배정에서 읽는다. FCM payload에는 넣지 않는다.
- 실제 업무폰에서 알림을 받는지는 FCM 대역으로만 확인했다.

## 마커를 삭제한 뒤의 사진

- **기존 요구**: 마커 삭제 또는 사건 파기 시 첨부 사진을 `ATTACHED`에서 `DELETED`로 전환한다.
- **현재 차이**: [앱 마커 서비스](../../backend/src/main/java/com/surimap/app/service/marker/AppMarkerService.java)와 [웹 마커 서비스](../../backend/src/main/java/com/surimap/api/service/marker/MarkerService.java)의 삭제는 마커 상태·버전을 갱신하고 `MARKER_DELETED`를 발행한다. 이 흐름에는 사진 상태 변경·파일 삭제 호출이 없다.
- **확인할 범위**: 마커 숨김, 사진 메타데이터의 삭제 상태, 저장소 파일의 실제 파기를 구분해 정한다. 사건 파기도 [사진 파기 요청 전달 코드](../../backend/src/main/java/com/surimap/api/service/photo/MarkerPhotoPurgeHookAdapter.java)만으로 실제 삭제가 연결됐다고 판단하지 않는다. 단서 사진 보관과 실종자 정보 파기는 [데이터별 보존 요구](./data-retention.md#삭제-기한과-남겨야-할-기록)와 대조해 별도로 합의한다.

## 수색 차수가 바뀐 미전송 마커

- 수색 차수가 바뀐 뒤에 도착한 이전 수색 차수의 마커와 사진은 이전 수색 차수의 기록으로 저장된다. 마커 생성, 마커의 사진 업로드 URL, 마커 생성 전 사진 업로드 URL, 사진 첨부가 여기에 해당한다. 그 수색 차수에서 끝난 근무가 있으면 그 근무로 기록된다. 과거 차수의 기록을 새 차수로 옮기지 않는다(2026-12-02 #71, Backend 수색 차수 전환 API 테스트와 마커 쓰기 권한 검사 테스트로 확인).
- 그 사건에 없는 수색 차수로 보낸 요청은 지금처럼 `op_mismatch`로 거절된다. 사건 종료나 배정 해제로 거절되던 요청도 지금처럼 거절된다. 늦게 도착한 기록의 공통 규칙은 [인수인계와 수색 이력](handover.md#늦게-도착한-이전-수색-차수의-기록)에 있다.
- 앱에서 `op_mismatch` 응답은 일반 최종 실패로 분류된다([HTTP 전송기](../../android/app/src/main/java/com/surimap/core/network/NetworkOutboxSender.kt)). 이제 이 응답은 사건에 없는 수색 차수로 보낸 요청에만 나온다.

## 만료되거나 잘못 업로드된 사진의 재시도

- **기존 요구**: 업로드 주소가 만료되거나 파일 정보가 맞지 않으면 해당 사진을 실패 처리한다. 앱은 기존 object key를 재사용하지 않고 새 업로드 주소로 다시 시도한다.
- **현재 서버 처리**: [PhotoService](../../backend/src/main/java/com/surimap/app/service/photo/PhotoService.java)는 대기 상태·버전이 일치하는 사진의 `FAILED` 상태를 별도 트랜잭션으로 저장한 뒤 첨부를 거부한다. 사진 첨부 거부와 실패 상태 저장은 구분한다.
- **현재 앱 처리 (2026-12-23 #92, Android JVM 테스트로 확인)**: 사진과 업로드 작업은 앱 저장소와 Room(`marker_photo_upload`)에 보관된다([업로드 처리](../../android/app/src/main/java/com/surimap/feature/marker/data/MarkerPhotoUploader.kt), [생성 화면](../../android/app/src/main/java/com/surimap/ui/SuriMapApp.kt)). 이미 있는 마커에 더한 사진은 첨부 요청을 만들기 전에 앱이 꺼져도 수색 지도를 다시 열면 이어서 올라간다. 저장하지 못한 새 마커의 사진은 업무폰에 남는다. 이 사진은 사용자가 마커 생성 화면에서 "가져오기"를 눌러야 작성 중인 마커에 첨부된다. 업로드나 첨부 요청이 최종 실패하면 사용자가 다시 시도할 때 새 업로드 주소로 올라간다. 수색 지도를 열 때 업로드를 다시 예약하는 연결은 코드로만 확인했다. "가져오기" 버튼의 연결은 소스 문자열을 확인하는 테스트로만 확인했다. 실기기 확인은 하지 않았다.
- **마커 상세 로컬 표시 (2026-12-23 #92, Android JVM 테스트로 확인)**: 마커 상세에는 아직 서버에 없는 로그인 계정의 로컬 마커와 업로드 중인 사진이 표시된다. 서버 조회가 실패하면 수색 지도 캐시에 있는 마커가 표시된다. 수색 지도 캐시가 없으면 오프라인 패키지의 초기 마커가 표시된다. 두 곳에서 읽은 자료에 그 마커가 없으면 로그인 계정의 로컬 마커가 표시된다.
- **마커 상세 요청별 결과 구분 (2026-12-23 #92, Android JVM 테스트로 확인)**: 마커 상세에서 수정과 삭제 요청의 결과는 그 요청의 `outboxId`로만 구분된다. 사진 첨부 결과도 각 업로드 작업의 첨부 요청 `outboxId`로만 표시된다.

## 관련 요구와 확인 위치

- 마커 생성 권한·좌표 검증·사진 선업로드·응답 필드는 [API 참고 문서의 마커 항목](../api/api-spec.md#46-marker--photo)에 있다. DB 관계·컬럼 의미는 [DB 참고 문서](../db-design/db-design-readable.md)를 실제 Mapper·migration과 대조한다.
- **기존 사진 복구 요구**: 전송에 실패한 사진은 단말에 임시 보관하고 통신 복구 후 다시 전송한다. 업로드 성공을 확인한 뒤 임시 파일을 삭제한다. 임시 보관과 재전송은 현재 앱에 구현되었다. 실기기 확인은 남아 있다. 다만 종료된 사건이라 409 `incident_closed`로 거절된 미전송 기록에 이어진 사진 파일과 업로드 작업은 업무폰에서 함께 지워진다.
- 오프라인에서 만든 알림은 생성 단말의 전송 대기로 표시하며 수신 알림처럼 보이지 않아야 한다. 서버 저장 성공도 수신자의 알림 확인을 뜻하지 않는다. 지원 요청·발견의 수신 대상·출처·강조와 중복 노출은 [연결 검증 흐름](../guides/feature-verification.md#흐름별-확인-항목)에서 이어서 확인한다.
- 알림 표시 시각은 [마커 기록 시각](../../GLOSSARY.md#language)을 따른다. 전달 실패, 중복, 놓친 알림 복구는 [이벤트 전달과 재전송](./event-delivery.md)에서 다룬다.
- 사진 제한은 [PhotoService](../../backend/src/main/java/com/surimap/app/service/photo/PhotoService.java)의 현재 값과 [PRD의 미정 기준](../prd.md#현장-기록알림)을 구분한다. S5의 전파 3초·조회 p95 1초도 과거 목표이며, 채택하거나 달성했다고 보지 않는다.
- 장변 2048px와 JPEG 85%, EXIF 원본 보존과 축소본 제거는 [옛 설계](https://github.com/sonic8-8/suri-map/blob/7f2ea69ad46fa47ce07a6db6c66861fd95731978/docs/architecture.md)의 제안이다. 실제 앱 변환, 원본 보관, 개인정보 처리와 대조할 항목이며 이번 정리로 새 기준을 확정하지 않는다.

## 테스트 입력과 원문

- [공용 fixture](../../test-fixtures/common-fixtures.json)의 `confirmed.markerAndNotification`을 유지한다. 지원 배정, 지원 요청, 실종자 발견 알림 3개는 S5의 값을 따른다. 지원 요청과 실종자 발견 알림에서는 수신 업무폰 목록을 뺐다(#57). `markerPhotoAttach`는 사진 첨부 사례의 핵심 7개 필드만 가진다. 전체 복사본은 아니다.
- S5에만 있던 사진 첨부의 추가 기대값, 권한 실패 사례, 전달 단계별 실패 설명은 직접 읽는 실행 코드가 없어 아래 원문에 보존한다. 새 fixture나 로더를 만들지 않으며 기존 공용·Java 테스트 입력과 식별자는 바꾸지 않는다.
- 과거 요구·미정 사항·구현 계획과 전체 fixture: [S5 원문 (`ef5153f9`)](https://github.com/sonic8-8/suri-map/blob/ef5153f951c89866700c91ac3277947418f8926c/docs/spec/specs/S5.json). 기존 주석·시험 기록의 S5 표기는 이 원문을 가리키며, 현재 구조나 구현 완료를 뜻하지 않는다.

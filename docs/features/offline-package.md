# 오프라인 패키지의 준비와 갱신

사건 자료의 사전 다운로드, 준비 완료 표시, 재다운로드·파기를 바꿀 때 확인할 기록이다. 옛 S7의 필요한 요구와 구현 차이를 남겼다. **기존 요구**는 후속 작업에서 유효성과 범위를 다시 확인할 대상이며, 이번 정리로 새 구현 기준을 확정한 것은 아니다.

날짜를 따로 적지 않은 현재 구현 설명은 2026-09-18 정적 코드 대조 결과다. 패키지를 업무폰으로 내려받는 처리와 업무폰의 기록, 설치 상태를 서버로 보내는 [Outbox 재전송](./offline-sync.md)은 구분한다.

## 타일뿐 아니라 사건 자료도 준비

- 필요한 자료의 범위는 [PRD의 오프라인 사용 요구](../prd.md#오프라인-사용동기화)에 남겼고, 타일만 받던 범위를 사건 자료로 넓힌 이유는 [ADR-0019·0028 이력](../adr/README.md#요약으로-남긴-이력)에 보존했다. 전체 수색 구역은 필요하지만, 담당 구역이 아직 없는 초동 수색도 준비할 수 있어야 한다는 요구가 있었다.
- [Backend Repository](../../backend/src/main/java/com/surimap/offlinepackage/service/OfflinePackageRepository.java)에서 사건, 실종자, 수색 차수, 수색 구역, 초기 마커를 조회해 응답을 조립한다. 2026-12-02 Issue #70부터 사건, 수색 차수, `ACTIVE`인 사건 전체 구역 가운데 하나라도 찾지 못하면 409 `package_manifest_not_ready`로 거절된다. 이전에는 이때 고정 fixture와 고정 타일을 응답했다. 고정 타일이 다 받은 버전으로 저장되지 않게 하려고 작업자는 그 분기를 없앴다.
- [Android 설치 처리](../../android/app/src/main/java/com/surimap/core/offline/RoomOfflinePackageWorkerInstaller.kt)는 타일 바이트를 캐시에 저장하고 항목별 진행 상태를 Room에 기록한다. URL 없는 항목은 [항목 설치기](../../android/app/src/main/java/com/surimap/core/offline/OfflinePackageItemInstaller.kt)에서 `SKIPPED`가 된다. 진행 상태만으로 실종자 정보·사진·지도 스타일·글꼴까지 통신 없이 다시 열 수 있다고 판단하지 않는다.

## 사건에 들어가기 전에 타일을 모두 받는다

2026-12-02 Issue #70에서 정한 규칙이다. 수색 중에 통신이 끊겨도 받아 둔 지도 타일로 수색 지도를 보게 하려는 것이다. 그런데 2026-12-02 에뮬레이터에서 타일을 다 받은 뒤 통신을 끊고 수색 지도를 열었을 때 지도 타일과 글자가 나오지 않았다. develop 빌드에서도 같았다. 이 문제는 #75에서 고친다.

- **들어가는 조건**: 현장 경찰관은 사건의 지도 타일을 업무폰에 다 받은 버전이 있을 때만 사건에 들어간다. 다 받은 버전이 없으면 준비 화면을 뺀 그 사건의 화면에 들어갈 수 없다. 사건 카드, 버튼, 하단 탭, 뒤로 가기, 마커 알림, 앱을 다시 켤 때의 수색 복구에서 모두 같다. 통신이 약한 곳에서도, 앱을 업데이트하기 전에 타일 없이 수색을 시작한 사람에게도 같다.
  - 사건 전체 구역이 정해지지 않은 사건에는 받을 타일이 없으므로 들어갈 수 없다.
  - 일부 타일을 받지 못했고 다 받은 버전도 없으면 들어갈 수 없다. 사용자는 준비 화면의 "실패 항목 다시 받기"로 다시 받는다.
  - 작업자는 사건 화면을 모두 [`SuriMapApp.kt`](../../android/app/src/main/java/com/surimap/ui/SuriMapApp.kt)의 `incidentScreen`으로 감쌌다. 들어갈 수 있는지는 [`IncidentEntryCoordinator`](../../android/app/src/main/java/com/surimap/feature/incidents/data/IncidentEntryCoordinator.kt)에서 정해진다.
- **다 받았다는 기준**: 업무폰의 Room에 저장한 `readyManifestVersion`으로 확인한다. 서버에 설치 상태를 보고하고 응답을 받을 때까지 기다리지 않는다. 타일을 모두 받았을 때만 이 값을 새 버전으로 바꾼다. 새 버전을 받다가 실패하면 이전에 다 받은 버전이 그대로 남는다. 앱을 업데이트할 때는 `READY`이면서 타일을 모두 받은 설치 기록만 다 받은 버전으로 옮긴다.
- **새 버전이 있을 때**: 사건에 들어갈 때 서버 manifest 버전이 다 받은 버전보다 높으면, 새 버전의 타일을 다 받은 뒤에 들어간다. 앱을 다시 켜서 수색을 이어 갈 때도 같다. 수색 경로 기록도 사건에 들어간 뒤에 다시 시작한다. 들어가기 전에는 이미 켜져 있던 수색 경로 기록도 멈춘다.
  - 통신이 끊기거나 서버 오류가 나서 새 버전을 확인할 수 없으면 다 받아 둔 버전으로 들어간다. 5xx, 408, 429 응답과 버전을 읽을 수 없는 성공 응답이 여기에 들어간다.
  - 사건 목록을 받다가 통신이 끊기거나 5xx 응답이 오면 업무폰에 마지막으로 저장한 목록이 보인다. 그래서 이때도 사건 카드를 눌러 들어갈 수 있다.
  - 사건 목록, 준비 화면, 들어갈 때의 확인에는 갱신한 access token을 쓴다. 토큰 서버에 연결되지 않아 갱신하지 못하면 통신이 끊겼을 때와 같이 처리한다. 사건 목록에는 저장한 목록이 보인다. 준비 화면에서는 다 받아 둔 버전으로 수색 지도를 열 수 있다. 로그인이 만료되어 401을 받으면 들어갈 수 없다.
  - 409 `package_manifest_not_ready`와 `overall_search_area_required`는 서버에 받을 버전이 없다는 응답이다. 다 받아 둔 버전이 있으면 그 버전으로 들어간다.
  - 403, 404, 410 같은 응답은 서버에서 확인한 결과로 본다. 이때는 들어갈 수 없다.
  - 확인하는 도중에 사용자가 뒤로 나가면 확인 결과를 버린다. 이때는 사건에 들어가지 않는다. 근무도 시작되지 않는다.
- **들어가기 전의 기록과 근무**: 타일을 다 받아 사건에 들어가기 전에는 수색 경로와 마커를 새로 기록할 수 없다. 이미 저장한 미전송 기록은 같은 조건으로 계속 전송된다. 사건에 들어갈 때 진행 중인 근무가 없으면 근무 시작을 기록한다. 준비 화면만 열면 근무가 시작되지 않는다.
  - 진행 중인 근무가 있는지 서버에 확인하지 못했을 때도 근무 시작을 기록한다. 앱을 다시 켜서 이어 가는 수색에서도 같다(2026-12-02 사용자 결정). 같은 수색 차수에 그 계정의 진행 중인 근무가 서버에 이미 있으면 새 근무는 만들어지지 않는다. 이때 근무 시작 요청의 응답에는 진행 중인 근무가 담긴다([근무 API 테스트](../../backend/src/test/java/com/surimap/api/controller/dutyshift/DutyShiftApiTest.java)로 확인).
- **사건 화면을 쓰는 도중에 버전이 바뀔 때**: 수색을 막지 않는다. 앱에서 60초마다 `map-revisions`를 조회한다. manifest가 바뀌면 함께 바뀌는 `initial_markers` revision이 달라졌을 때만 manifest를 받아 버전을 비교한다. 새 버전의 타일은 통신이 되는 동안 [WorkManager 작업](../../android/app/src/main/java/com/surimap/core/offline/OfflinePackageDownloadScheduler.kt)으로 받는다. 다 받지 못했으면 통신이 돌아온 뒤 다시 받는다. 그동안 지도는 이미 받아 둔 타일로 그려진다. 새 버전을 받다가 실패해도 쓰던 사건의 화면은 막히지 않는다.
  - 사건 목록으로 나갔다가 다시 들어올 때는 들어가는 조건을 다시 확인한다. 나가기 전에 시작한 수색 경로 기록은, 새 버전을 받느라 다시 들어가지 못하는 동안에도 계속된다.
- **다시 받을 때**: 타일 전체를 다시 받는다. 바뀐 타일만 받는 처리는 없다.
- **오래 걸리는 다운로드**: 작업자는 다운로드를 foreground 작업으로 실행하게 했다. 일반 작업은 WorkManager에서 10분이 지나면 중단되기 때문이다. 받는 동안 "지도 데이터 받는 중" 알림이 보인다. 앱이 백그라운드에 있어 foreground로 시작할 수 없으면 일반 작업으로 받는다. 이때는 10분 제한이 남는다.
  - 남은 한계: 업무폰을 주머니에 넣어 앱이 백그라운드에 있을 때 통신이 돌아와 다운로드가 다시 시작되면 일반 작업으로 받는다. 이때 다 받는 데 10분이 넘으면 다운로드가 중단된다. 다음 실행에서는 타일 전체를 처음부터 다시 받는다.
  - 2026-12-02 개발 서버에서 무등산 사건에 사건 전체 구역을 만든 뒤 manifest의 타일을 재었다. 사건 전체 구역을 덮는 타일은 줌 15에서 4개, 줌 16에서 16개로 모두 20개였다. 압축을 푼 본문은 3,177,885바이트였다. gzip 전송량은 956,506바이트였다. 한 개씩 차례로 받는 데 8.3초가 걸렸다(Windows 브라우저, 집 네트워크). 10분과 차이가 커서 2026-12-02 사용자 결정으로 이 한계를 받아들였다.
  - 서버에서는 타일을 하나씩 조회해 manifest를 만든다. 그래서 다운로드 작업, 준비 화면, 버전 확인, 사건에 들어갈 때의 확인에서는 manifest 응답을 2분까지 기다린다. 사건에 들어가려고 기다리는 동안 사용자는 뒤로 나갈 수 있다.

Issue #70에서는 다음을 정하지 않았다.

- 수색 차수가 바뀔 때 수색 지도, 수색 경로 기록, 근무를 새 수색 차수로 넘기는 처리
- manifest 버전이 바뀔 때의 큰 업데이트와 작은 업데이트를 나누는 기준
- 설치 상태 보고를 없앨지. 2026-12-17 사용자 결정으로 없애기로 했다. 사용자가 든 이유는 지휘관이 신경 쓸 내용을 덜어 주는 것이다. 사건에 들어갈 수 있는지는 업무폰에 저장한 설치 상태로 판단한다. 지휘관 화면의 설치 상태 표시는 #55에서 없앴다. 서버에서 이 보고로 판정하는 manifest 항목 상태와 사건 종료 뒤 파기 응답을 함께 바꿔야 해서 아직 구현하지 않았다.

## 다운로드 완료와 서버 반영 완료를 구분

- **기존 요구**: 일부 실패 시 성공 항목은 보존하고 실패 항목만 재시도한다. 다운로드 중 중복 실행을 막고, 실패 항목·진행률·서버 반영 대기를 구분해 표시한다.
- **현재 차이**: Android 설치기는 받은 타일의 SHA-256을 비교한 뒤 저장한다. 그러나 작업자는 새로 읽은 manifest의 항목을 설치기에 전달하고, 설치기는 기존 완료 상태만으로 다운로드를 건너뛰지 않는다. 실패 항목만 재시도한다는 요구와 실제 작업 예약·캐시 사용을 함께 확인한다.
- [앱 준비 상태 판정](../../android/app/src/main/java/com/surimap/feature/offline/data/OfflinePackageStateLoader.kt)에서는 `readyManifestVersion`이 서버 manifest 버전 이상일 때 `READY`가 표시된다. 설치 상태 보고는 Outbox에 넣으므로 로컬 사용 가능과 서버 ACK를 하나의 완료로 취급하지 않는다. 타일을 다 받았으면 ACK 전에도 사건에 들어간다(Issue #70). 옛 S7의 ACK 전 `READY` 금지가 어느 표시를 뜻하는지는 확인하지 않았다.

## 자료가 바뀌거나 유효 기간이 지난 경우

- **기존 요구**: 전체 수색 구역·수색 차수·담당 구역이 바뀌면 패키지 갱신 필요 여부를 판단한다. 옛 버전이나 만료된 manifest로 `READY`를 보고하면 거부하고 새 자료를 받도록 한다.
- **현재 구현 (2026-12-02 Issue #70)**: [이벤트 소비자](../../backend/src/main/java/com/surimap/offlinepackage/consumer/OfflinePackageSearchAreaChangedConsumer.java)에서 `SEARCH_AREA_CHANGED`를 소비한다. [Service](../../backend/src/main/java/com/surimap/offlinepackage/service/OfflinePackageService.java)에서는 사건 전체 구역의 도형이 바뀐 이벤트일 때만 manifest 버전을 올린다. 이벤트에 `areaLevel`이 `OVERALL`이고 `overallAreaHash`가 있으면 도형이 바뀐 것으로 본다. 열린 사건에서만 올린다. 관서 구역이나 팀 구역을 나누거나 고치면 오르지 않는다([API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageManifestVersionTest.java)로 확인). [SQL](../../backend/src/main/resources/mapper/offlinepackage/OfflinePackageMapper.xml)에서는 이때 기존 `READY`, `PARTIAL`, `DOWNLOADING`이 `STALE`로 바뀐다. 작업자는 첫 manifest 행을 타일을 조회하기 전에 커밋하게 했다. 커밋한 뒤에는 사건 전체 구역을 다시 읽어 응답을 만들게 했다. 그래서 처음 manifest를 만들며 타일을 조회하는 동안 지휘관이 사건 전체 구역의 도형을 고쳐도 버전이 오른다. 남은 한계가 있다. 지휘관이 고친 사건 전체 구역의 도형이 커밋되기 직전에 첫 manifest 행이 커밋되고 도형까지 다시 읽히면 버전이 오르지 않는다. 그러면 도형을 다시 고치기 전까지 옛 도형의 타일이 최신 버전으로 남는다. 사건마다 첫 manifest 행을 만들 때만 생길 수 있어서 2026-12-02 사용자 결정으로 이 한계를 받아들였다. 수색 차수 전환과 담당 구역 변경의 갱신 연결은 이 경로와 별도로 확인해야 한다.
- **현재 차이**: Repository의 설치 상태 저장은 현재 manifest ID·버전과 파기 표시를 검사하지만, `expiresAt`과 현재 시각을 비교하는 검사는 없다. 만료 거부 요구와 요청 상태·완료 개수의 검증을 후속 작업에서 대조한다.

## 접근 권한과 사건 종료 후 정리

- **기존 요구**: 배정된 계정과 등록·배정된 업무폰만 사건 패키지에 접근하고, 종료 사건의 개인정보·재다운로드 주소는 노출하지 않는다. [Controller](../../backend/src/main/java/com/surimap/offlinepackage/controller/OfflinePackageController.java)의 일부 헤더 검사만으로 이 요구가 충족됐다고 판단하지 않고 공용 인증·권한 처리와 함께 확인한다.
- **manifest의 사건 권한 확인과 업무폰 확인 (2026-11-16)**: 요청한 사건에 사건 권한이 있는 계정만 `GET /api/incidents/{incidentId}/offline-package/manifest`로 manifest를 받는다. 사건 권한의 기준은 수색 경로 조회와 같다([수색 경로 기능 정의 문서](./search-path.md) 참고). 사건 권한이 없으면 403 `incident_access_denied`로 거절된다. 요청에 `policePhoneId`를 보내면 그 값이 UUID 형식인지만 확인된다. 형식이 틀리면 400 `police_phone_required`로 거절된다. 등록 기록이 없는 업무폰 ID도 받아들여진다.
  - 업무폰 하나를 여러 사람이 각자 계정으로 로그인해 번갈아 가며 쓴다. 한 계정도 여러 업무폰에 번갈아 로그인할 수 있다. 그래서 작업자는 `police_phone.account_id`와 토큰 계정을 비교하지 않게 했다. 2026-11-19 Issue #51에서 작업자는 업무폰 등록 확인을 없앴다. 다른 APP 쓰기 API와 같이 UUID 형식만 확인하게 했다. 업무폰을 넘겨받은 계정도 그 사건에 사건 권한이 있으면 manifest를 받는다.
  - **요청한 계정의 배정 구역 (2026-11-26 #61, [Service 테스트](../../backend/src/test/java/com/surimap/offlinepackage/service/OfflinePackageServiceTest.java)와 manifest API 테스트로 확인)**: manifest의 배정 구역에는 요청한 계정에 배정된 구역만 담긴다. 경찰관 B가 A가 쓰던 업무폰으로 로그인해 요청해도 B의 배정 구역을 받는다. 업무폰 ID 없이 요청해도 같다. 작업자는 manifest 응답에서 `policePhoneContext`를 없앴다. 서버에는 업무폰마다 두는 기록이 없으므로 작업자는 `police_phone` 테이블도 지웠다.
  - 업무폰 ID의 형식 확인으로는 요청이 실제로 그 업무폰에서 왔는지 증명되지 않는다. 그래서 업무폰 ID 확인을 보안 경계로 보지 않는다. 업무폰 인증은 MDM 같은 인프라 계층이 맡는다([업무폰 인증 결정](../adr/0037-police-phone-authentication-at-infrastructure.md)). 이 내용은 아래 설치 보고에도 같다.
  - `policePhoneId`를 보내지 않으면 패키지 항목의 설치 상태는 지금처럼 고정 업무폰 ID로 조회된다. 지휘관은 그 사건에 개인 배정이 없어도 조직 범위 안의 사건이면 웹으로 manifest를 받는다.
  - 거절 조건은 사건 권한, 업무폰 ID 형식, 준비 전(409 `package_manifest_not_ready`), 파기(410 `package_purged`), 원천 없음(409 `package_manifest_not_ready`) 순서로 확인된다. 작업자는 사건 권한이 없는 계정이 응답 차이로 패키지의 준비나 파기 상태를 알 수 없게 하려고 이 순서로 정했다.
  - 작업자는 [manifest API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageManifestApiTest.java)에서 MockMvc와 테스트용 PostGIS로 HTTP 요청을 보내 확인했다. 실서버에서는 확인하지 않았다. 설치 보고의 사건 권한 확인과 업무폰 확인은 아래 항목에 적었다.
- **설치 보고의 사건 권한 확인과 업무폰 확인 (2026-11-16)**: 요청한 사건에 사건 권한이 있는 계정만 `POST /api/incidents/{incidentId}/offline-package/installations`로 설치 상태를 바꿀 수 있다. 사건 권한의 기준은 manifest와 같다. 사건 권한이 없으면 403 `incident_access_denied`로 거절된다. 본문의 `policePhoneId`는 UUID 형식이어야 한다. 형식이 틀리면 400 `police_phone_required`로 거절된다. 업무폰 ID 확인의 기준은 manifest와 같다.
  - 작업자는 지금의 헤더 확인(`Authorization`, APP 채널, `Idempotency-Key`, 헤더와 본문의 업무폰 일치)을 그대로 두었다. 사건 권한 확인과 업무폰 확인은 헤더 확인 다음에 이뤄진다.
  - 같은 `Idempotency-Key`의 저장된 응답이 있어도 사건 권한과 업무폰 ID 형식이 먼저 확인된다. 사건 종료(409 `incident_closed`), manifest 불일치(409 `write_conflict`), 파기(409 `incident_closed`)는 저장된 응답을 확인한 뒤에 확인된다. 작업자는 사건 권한이 없는 계정이 저장된 응답이나 응답 차이로 다른 업무폰의 설치 상태와 패키지 상태를 알 수 없게 하려고 이 순서로 정했다.
  - **종료 사건의 설치 보고 거절 (2026-11-22, Issue #55)**: 사건이 종료되면 패키지가 파기되기 전이어도 새 설치 보고는 409 `incident_closed`로 거절된다. 종료 전에 같은 `Idempotency-Key`로 저장된 응답은 종료 뒤에도 처음 요청한 사람에게 그대로 돌아온다. 작업자는 인수인계 메모와 같게 하려고 종료 확인을 저장된 응답 확인 뒤에 두었다. 종료된 사건에도 사건 권한은 같은 기준으로 확인된다.
  - 남는 한계: 사건 권한이 있는 계정은 같은 사건 안의 다른 업무폰의 설치 상태도 보고할 수 있다. 서버에는 지금 어느 계정이 어느 업무폰에 로그인했는지 기록이 없어서, 요청한 계정이 그 업무폰을 쓰고 있는지는 확인되지 않는다.
  - **처음 요청한 사람만 저장된 응답을 받음 (2026-12-02, Issue #68)**: 같은 사건에 사건 권한이 있는 다른 사람이 자기 계정으로 같은 `Idempotency-Key`와 본문을 보내면 409 `idempotency_mismatch`로 거절된다. 처음 요청한 사람의 계정이 저장되지 않은 기록의 `Idempotency-Key`로 다시 요청해도 같은 응답으로 거절된다. 이 확인은 공통 멱등 처리에서 저장된 응답을 찾은 뒤에 이뤄진다. 작업자는 두 거절을 [공통 멱등 처리 테스트](../../backend/src/test/java/com/surimap/sync/idempotency/IdempotentWriteServiceTest.java)에서 테스트용 PostGIS로 확인했다. 설치 보고 API로는 두 거절을 확인하지 않았다.
  - 작업자는 [설치 보고 API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageInstallationApiTest.java)에서 MockMvc와 테스트용 PostGIS로 HTTP 요청을 보내 응답 상태, 오류 이름, 설치 상태 행을 확인했다. 실서버에서는 확인하지 않았다.
- **지휘관의 오프라인 패키지 상태 확인 제거 (2026-11-22, Issue #55)**: 지휘관은 오프라인 패키지 상태를 확인하지 않는다. 그래서 작업자는 웹의 오프라인 패키지 상태 화면과 상황판 헤더의 오프라인 패키지 배지를 없앴다. 상황판 API 응답의 `package_badge` 슬롯도 호환 기간 없이 없앴다. 옛 화면 주소로 들어오면 다른 알 수 없는 주소와 같이 사건 목록으로 이동된다.
  - 설치 보고를 저장한 뒤와 전체 구역 변경으로 `STALE`로 바꾼 뒤에 `OFFLINE_PACKAGE_INSTALLATION_CHANGED`는 더 이상 발행되지 않는다. 이 이벤트를 받던 화면이 없어졌기 때문이다. 공통 SSE 구독은 바꾸지 않았다.
  - 설치 상태는 지금처럼 업무폰 ID별로 저장된다. 작업자는 업무폰 코드와 이름을 붙이려고 `police_phone`과 JOIN하던 설치 상태 조회 3개를 지웠다.
  - 앱의 로컬 준비 상태 표시, manifest의 410 `package_purged`, 설치 보고로 바뀌는 항목 상태, 서버 파기 처리, 전체 구역 변경 때의 manifest 버전 증가와 `STALE` 전환은 그대로다.
- [서버 파기 처리](../../backend/src/main/java/com/surimap/offlinepackage/purge/OfflinePackagePurgeService.java)는 사건의 manifest 내용과 설치 상태를 지운 상태로 표시한다. 이것은 Android의 Room 자료·다운로드 파일·진행 중인 작업 정리와 별개다. [단말 타일 캐시](../../android/app/src/main/java/com/surimap/core/map/MapLibreTileHttp.kt)는 사건별이 아니라 스타일·좌표별 파일을 사용하므로 공용 지도 캐시와 사건 개인정보의 파기 범위를 구분한다.
- ACK 전 자료 보존과 사건 종료 시 개인정보 파기가 충돌하는 조건은 [오프라인 저장·재전송의 종료 처리](./offline-sync.md#사건-종료-후-남은-기록)와 함께 정한다. 서버 파기 시험만으로 단말의 오프라인 재진입 차단까지 검증됐다고 판단하지 않는다.

## 실제 지도와 시험용 타일을 구분

- 자체 타일·출처 표시의 선택 이유는 [지도 SDK 결정](../adr/0004-maplibre-and-self-hosted-tiles.md), 공개 요청 형식은 [Tiles API 참고](../api/api-spec.md#49-tiles)를 참조한다. 출처 표시의 실제 Android·Web 노출 위치는 옛 S7에서도 미확정이었으므로 화면에서 확인한다.
- [설정](../../backend/src/main/resources/application.yml)의 `tileserver.mode`와 소비 구현을 확인한다. 아래 시험은 합성 타일을 반환하는 `LocalTileService`를 직접 사용하며, 실제 tileserver-gl·OSM 데이터·MapLibre 렌더링을 검증하지 않는다.
- 줌 15~16·최대 8장은 옛 하네스 조건이다. 실제 [범위 계산](../../backend/src/main/java/com/surimap/offlinepackage/service/OverallSearchAreaTileCoverage.java)의 타일 수 제한이나 제품 성능 목표로 옮기지 않는다. 다운로드 용량·manifest 생성 지연·실패 계측은 실제 범위와 타일 서버로 별도 확인한다.

## 테스트 입력과 원문

- [공용 fixture](../../test-fixtures/common-fixtures.json)의 `tileManifest`, `offlinePackageUi.manifestDownloadPending`, `outboxReplay.sc09PackageReplay`는 그대로 사용한다. 다운로드 대기 사례는 S7 원문과 같고, 재전송 사례는 공용 필드 구조로 정리돼 있다.
- 타일 3개의 좌표·주소·체크섬·크기는 기존 [Java fixture](../../backend/src/test/java/com/surimap/offlinepackage/fixture/OfflinePackageManifestFixtureBuilder.java)와 [정확값 검사](../../backend/src/test/java/com/surimap/offlinepackage/TileManifestFixtureExactnessTest.java)에 보존돼 있다. 공용 JSON에는 타일 본문 목록과 실패 주입의 세부 값이 없으며, 원문에만 있는 값은 아래 Git 기록에서 확인한다.
- [패키지·타일 검사](../../backend/src/test/java/com/surimap/offlinepackage/Sc03PackageTileHarnessRedTest.java)의 S7·하네스 문장 대조를 제거하고 공용 데이터 비교·손상 바이트·외부 URL 거부 검증을 유지했다. 남아 있는 `RedTest`·`ContractTest`·`FixtureTest` 등 이름과 테스트 구조는 [이름 정리 후보](../refactoring/codebase-naming-candidates.md)에서 따로 다룬다.
- 과거 요구·미정 사항·구현 계획과 전체 fixture: [S7 원문 (`6d17368c`)](https://github.com/sonic8-8/suri-map/blob/6d17368cb1d396d1b4177e147030657e1f8f7ef3/docs/spec/specs/S7.json). 기존 주석·시험 기록의 S7 표기는 이 원문을 가리킨다.

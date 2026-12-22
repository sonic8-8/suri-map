# 오프라인 패키지의 준비와 갱신

사건 자료의 사전 다운로드, 준비 완료 표시, 재다운로드·파기를 바꿀 때 확인할 기록이다. 옛 S7의 필요한 요구와 구현 차이를 남겼다. **기존 요구**는 후속 작업에서 유효성과 범위를 다시 확인할 대상이며, 이번 정리로 새 구현 기준을 확정한 것은 아니다.

날짜를 따로 적지 않은 현재 구현 설명은 2026-09-18 정적 코드 대조 결과다. 오프라인 패키지를 업무폰으로 내려받는 처리와 업무폰의 기록을 서버로 보내는 [Outbox 재전송](./offline-sync.md)은 구분한다.

## 타일뿐 아니라 사건 자료도 준비

- 필요한 자료의 범위는 [PRD의 오프라인 사용 요구](../prd.md#오프라인-사용동기화)에 남겼고, 타일만 받던 범위를 사건 자료로 넓힌 이유는 [ADR-0019·0028 이력](../adr/README.md#요약으로-남긴-이력)에 보존했다. 전체 수색 구역은 필요하지만, 담당 구역이 아직 없는 초동 수색도 준비할 수 있어야 한다는 요구가 있었다.
- [Backend Repository](../../backend/src/main/java/com/surimap/offlinepackage/service/OfflinePackageRepository.java)에서 사건, 실종자, 수색 차수, 수색 구역, 초기 마커를 조회해 응답을 조립한다. 2026-12-02 Issue #70부터 사건, 수색 차수, `ACTIVE`인 사건 전체 구역 가운데 하나라도 찾지 못하면 409 `package_manifest_not_ready`로 거절된다. 이전에는 이때 고정 fixture와 고정 타일을 응답했다. 고정 타일이 다 받은 버전으로 저장되지 않게 하려고 작업자는 그 분기를 없앴다.
- [Android 설치 처리](../../android/app/src/main/java/com/surimap/core/offline/RoomOfflinePackageWorkerInstaller.kt)에서는 받은 타일, 스타일 JSON, 글꼴을 앱 파일 캐시에 저장한다(2026-12-20 #75부터 스타일 JSON과 글꼴도 저장한다). 2026-12-22 #75부터 설치할 때 manifest의 사건 전체 구역 좌표도 수색 지도 응답 캐시에 저장된다. 키는 사건, manifest의 활성 수색 차수, manifest를 요청한 계정이다. 항목별 진행 상태는 Room에 기록한다. URL 없는 항목은 [항목 설치기](../../android/app/src/main/java/com/surimap/core/offline/OfflinePackageItemInstaller.kt)에서 `SKIPPED`가 된다. 진행 상태만으로 실종자 정보와 사진까지 통신 없이 다시 열 수 있다고 판단하지 않는다.

## 사건에 들어가기 전에 타일을 모두 받는다

2026-12-02 Issue #70에서 정한 규칙이다. 수색 중에 통신이 끊겨도 받아 둔 지도 타일로 수색 지도를 보게 하려는 것이다. 그런데 2026-12-02 에뮬레이터에서 타일을 다 받은 뒤 통신을 끊고 수색 지도를 열었을 때 지도 타일과 글자가 나오지 않았다. develop 빌드에서도 같았다. 이 문제는 2026-12-20 #75에서 고쳤다([통신이 끊겨도 수색 지도를 그린다](#통신이-끊겨도-수색-지도를-그린다) 참고).

- **들어가는 조건**: 현장 경찰관은 사건의 지도 타일을 업무폰에 다 받은 버전이 있을 때만 사건에 들어간다. 다 받은 버전이 없으면 준비 화면을 뺀 그 사건의 화면에 들어갈 수 없다. 사건 카드, 버튼, 하단 탭, 뒤로 가기, 마커 알림, 앱을 다시 켤 때의 수색 복구에서 모두 같다. 통신이 약한 곳에서도, 앱을 업데이트하기 전에 타일 없이 수색을 시작한 사람에게도 같다.
  - 사건 전체 구역이 정해지지 않은 사건에는 받을 타일이 없으므로 들어갈 수 없다.
  - 일부 타일을 받지 못했고 다 받은 버전도 없으면 들어갈 수 없다. 사용자는 준비 화면의 "실패 항목 다시 받기"로 다시 받는다.
  - 작업자는 사건 화면을 모두 [`SuriMapApp.kt`](../../android/app/src/main/java/com/surimap/ui/SuriMapApp.kt)의 `incidentScreen`으로 감쌌다. 들어갈 수 있는지는 [`IncidentEntryCoordinator`](../../android/app/src/main/java/com/surimap/feature/incidents/data/IncidentEntryCoordinator.kt)에서 정해진다.
- **다 받았다는 기준**: 업무폰의 Room에 저장한 `readyManifestVersion`으로 확인한다. 설치 상태는 서버로 보고하지 않는다(2026-12-18 #82). 지도 타일, 스타일 JSON, 글꼴을 모두 받은 뒤 사건 전체 구역까지 수색 지도 응답 캐시에 저장해야 다 받은 버전이 새 버전으로 바뀐다. 2026-12-20 #75부터 스타일 JSON과 글꼴이 조건에 들어갔다. 2026-12-22 #75부터 사건 전체 구역 저장도 조건에 들어간다. 새 버전을 받다가 실패하면 이전에 다 받은 버전이 그대로 남는다. 사건 전체 구역 저장에 실패해도 이전 다 받은 버전이 남는다. 앱을 업데이트할 때는 `READY`이면서 타일을 모두 받은 설치 기록만 다 받은 버전으로 옮긴다.
- **새 버전이 있을 때**: 사건에 들어갈 때 서버 manifest 버전이 다 받은 버전보다 높으면, 새 버전의 타일을 다 받은 뒤에 들어간다. 앱을 다시 켜서 수색을 이어 갈 때도 같다. 수색 경로 기록도 사건에 들어간 뒤에 다시 시작한다. 들어가기 전에는 이미 켜져 있던 수색 경로 기록도 멈춘다.
  - 통신이 끊기거나 서버 오류가 나서 새 버전을 확인할 수 없으면 다 받아 둔 버전으로 들어간다. 5xx, 408, 429 응답과 버전을 읽을 수 없는 성공 응답이 여기에 들어간다.
  - 사건 목록을 받다가 통신이 끊기거나 5xx 응답이 오면 업무폰에 마지막으로 저장한 목록이 보인다. 그래서 이때도 사건 카드를 눌러 들어갈 수 있다.
  - 사건 목록, 준비 화면, 들어갈 때의 확인에는 갱신한 access token을 쓴다. 토큰 서버에 연결되지 않아 갱신하지 못하면 통신이 끊겼을 때와 같이 처리한다. 사건 목록에는 저장한 목록이 보인다. 준비 화면에서는 다 받아 둔 버전으로 수색 지도를 열 수 있다. 로그인이 만료되어 401을 받으면 들어갈 수 없다.
  - 409 `package_manifest_not_ready`와 `overall_search_area_required`는 서버에 받을 버전이 없다는 응답이다. 다 받아 둔 버전이 있으면 그 버전으로 들어간다.
  - 403, 404, 410 같은 응답은 서버에서 확인한 결과로 본다. 이때는 들어갈 수 없다.
  - 확인하는 도중에 사용자가 뒤로 나가면 확인 결과를 버린다. 이때는 사건에 들어가지 않는다.
- **들어가기 전의 기록과 근무**: 타일을 다 받아 사건에 들어가기 전에는 수색 경로와 마커를 새로 기록할 수 없다. 이미 저장한 미전송 기록은 같은 조건으로 계속 전송된다. 사건에 들어가기만 해서는 근무가 시작되지 않는다. 진행 중인 근무가 없으면 사건은 조회 모드로 열린다(2026-12-22 #110, [근무와 수색 경로를 함께 시작하고 끝낸다](handover.md#근무와-수색-경로를-함께-시작하고-끝낸다)).
  - 진행 중인 근무가 있는지 서버에서 확인하지 못하면 업무폰에 저장된 근무와 수색 기록 상태에 따라 조회 모드 여부가 정해진다(2026-12-22 사용자 결정, #110). 그래서 수색 경로를 기록하던 사용자가 통신이 끊긴 곳에서 앱을 다시 켜도 마커와 인수인계 메모를 계속 작성할 수 있다. 2026-12-02에는 확인하지 못했을 때도 근무 시작을 기록하기로 했다. 이 결정은 2026-12-22 결정으로 바뀌었다(Android JVM 테스트로 확인).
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
- 설치 상태 보고를 없앨지. 2026-12-17에 사용자는 지휘관이 신경 쓸 내용을 덜어 주려고 없애기로 정했다. 2026-12-18 #82에서 구현했다. 사건에 들어갈 수 있는지는 업무폰에 저장한 다 받은 버전으로 판단한다. 지휘관 화면의 설치 상태 표시는 #55에서 없앴다. 앱에서는 설치 상태 보고를 Outbox에 넣는 코드와 다운로드 작업 뒤의 Outbox 재전송 예약을 지웠다. 업무폰의 로컬 설치 상태와 항목 상태 저장, `readyManifestVersion` 갱신은 유지했다. `DependencyGroup.PACKAGE_INSTALLATION`을 지웠다. Room 버전을 10에서 11로 올렸다. `MIGRATION_10_11`에서는 `PACKAGE_INSTALLATION` 그룹의 Outbox 행과 그 `outbox_id`에 연결된 로컬 쓰기 초안만 지우도록 했다. 다른 Outbox 행과 초안, 로컬 설치 상태와 항목 상태는 유지된다. 서버에서는 `POST /api/incidents/{incidentId}/offline-package/installations` API를 구버전 앱 호환 경로 없이 지웠다. `V20261218_002__drop_offline_package_installation.sql`로 `offline_package_installation` 테이블을 지웠다. manifest의 `packageItems`에는 `itemKey`, `itemType`, `sourceVersion`, `sourceHash`만 남겼다. 항목별 설치 상태(`status`)는 지웠다. 410 `package_purged`는 현재 manifest의 해시가 파기용 해시(0 64개)일 때만 나가도록 바꿨다(`OfflinePackagePurgeHookRedTest`로 상태 410과 오류 이름 확인). 사건 전체 구역 도형이 바뀌면 새 manifest 버전만 만들어진다. 기존 `STALE` 전환은 지웠다. 서버 파기 처리에서는 정리한 manifest 행 수만 공통 파기 조율자로 넘기도록 바꿨다. 이미 파기용 해시인 행은 제외되므로 다시 호출하면 0이 반환된다. 공용 fixture에서 `outboxReplay.sc09PackageReplay`와 `forbiddenS8Writes`의 `offline_package_installation`을 지웠다.

## 통신이 끊겨도 수색 지도를 그린다

2026-12-20 #75에서 사용자가 정한 규칙이다. 통신이 끊긴 상태에서도 수색하는 데 문제가 없게 지도가 보여야 한다. 그래서 지도를 그리는 데 필요한 스타일 JSON, 글꼴, 스타일의 모든 소스 타일을 오프라인 패키지에 넣는다. 지도 요청 주소는 지금처럼 HTTP 주소다. 받은 자료는 앱 파일 캐시에서 응답된다.

- **받는 자료**: manifest의 `tileItems`에는 `osm-local` 타일이 줌 8부터 16까지 담긴다. 줌마다 사건 전체 구역과 겹치는 타일이다. 건물 이름을 그리는 `gwangju-building-labels` 타일은 줌 16만 담긴다. 이 줌 범위는 [osm-local 스타일](../../infra/docker/tileserver/styles/osm-local/style.json)의 소스 정의와 같다. 새 배열 `mapAssetItems`에는 스타일 JSON 1개와 `Pretendard GOV` 글꼴 48개가 담긴다.
  - 글꼴은 영문과 기본 문장 부호(`0-255`), 일반 문장 부호(`8192-8447`), CJK 기호(`12288-12543`), 한글 호환 자모(`12544-12799`), 한글 음절 전체(`44032-44287`부터 `55040-55295`까지 44개)를 받는다. 구역 이름은 지휘관이 입력하는 값이라 미리 글자를 알 수 없다. 그래서 글자 단위가 아니라 유니코드 블록 단위로 정했다.
  - 스타일 JSON 항목에는 체크섬이 없다. 서버에서 스타일의 타일 주소를 요청 origin으로 바꿔 내보내므로, manifest를 만들 때는 같은 바이트를 계산할 수 없기 때문이다. 앱에서는 받은 본문이 `sources`와 `layers`를 가진 JSON 객체인지 확인한다. 글꼴과 타일은 지금처럼 SHA-256을 비교한다.
  - `tileserver.mode=fixture`에서는 스타일 JSON만 담기고 글꼴은 담기지 않는다. fixture 모드에서는 글꼴 요청이 거절된다. fixture 스타일에는 글자 레이어도 없다.
- **저장과 응답**: 앱에서는 받은 타일, 스타일 JSON, 글꼴을 같은 앱 파일 캐시에 저장한다. 파일 경로는 요청 주소의 `/tiles/` 뒤 경로와 같다(예: `styles/osm-local.json`, `fonts/Pretendard GOV/0-255.pbf`). MapLibre 요청은 통신 상태와 상관없이 이 파일에서 먼저 응답된다. 파일이 없을 때만 네트워크로 요청이 나간다.
  - 그래서 다 받은 사건은 통신이 될 때도 첫 화면의 타일, 글꼴, 스타일 JSON을 네트워크로 받지 않는다.
- **연결 상태**: 작업자는 수색 지도를 열 때 빌드 종류와 서버 주소에 상관없이 `MapLibre.setConnected(true)`를 부르게 했다. 통신이 끊겼다고 표시되면 MapLibre 요청이 앱 파일 캐시까지 오지 않기 때문이다.
- **최소 줌**: 수색 지도와 인수인계 화면의 지도는 줌 8보다 작게 축소되지 않는다. 통신 상태와 상관없이 같다. `osm-local` 소스는 줌 8부터 있어서, 그보다 작게 축소하면 통신이 될 때도 기본 지도가 그려지지 않는다.
- **다 받았다는 기준**: 지도 타일 하나 이상과 스타일 JSON을 받은 뒤 사건 전체 구역까지 수색 지도 응답 캐시에 저장해야 다 받은 버전(`readyManifestVersion`)이 새 버전으로 바뀐다(2026-12-22 #75부터 사건 전체 구역 저장도 조건에 들어간다). 글꼴이나 타일이 하나라도 실패하면 바뀌지 않는다. 사건 전체 구역 저장에 실패해도 이전 다 받은 버전이 남는다. 준비 화면에서는 스타일 JSON과 글꼴의 진행 상태가 "타일" 항목에 함께 보인다.
- **통신이 끊긴 사건 목록**: 사건 목록을 받지 못해 저장한 목록이 보일 때, 카드의 설치 상태는 업무폰 Room의 `readyManifestVersion`으로 다시 계산된다. 다 받은 버전이 있으면 "준비 완료"가 보인다. 다 받은 버전이 없고 실패 항목이 있으면 "설치 실패"가 보인다. 그 밖에는 "미설치"가 보인다. 이때는 서버 버전을 확인할 수 없으므로 "확인 필요"는 보이지 않는다.
- **검증 범위**: Backend 단위 테스트(`OfflinePackageRepositoryReadOnlyQueryTest`), [manifest API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageManifestApiTest.java), Android 단위 테스트로 확인했다. 2026-12-22에 개발 서버에 연결한 Play Store 없는 Android 에뮬레이터에서 #75의 AC 2~5를 확인했다(#75 닫기 댓글). 오프라인 패키지를 다 받은 뒤 비행기 모드로 수색 지도를 열면 지도 타일과 글자가 보였다. 비행기 모드인 채로 앱을 다시 켜도 같았다. 이때 다 받은 사건의 카드에는 "준비 완료"가 보였고, 받은 버전이 없는 사건의 카드에는 "미설치"가 보였다. 줌은 따로 확인했다. 많이 쌓인 수색 경로 캐시 때문에 앱에서 터치가 처리되지 않아, 에뮬레이터의 로컬 수색 경로 캐시 행을 지운 뒤 확인했다. 줌 15보다 넓은 범위에서도 지도가 계속 보였고, 줌 8 근처에서 축소가 멈췄다. 축소가 멈춘 줌 값은 로그로 직접 읽지 못해 탭한 단계 수로 판단했다. 실기기에서는 확인하지 않았다.
- **남은 한계**
  - 지도 자료 범위를 바꾼 이번 배포에서는 manifest 버전을 올리지 않는다(2026-12-20 사용자 결정). 그래서 이미 그 버전을 다 받은 업무폰은 다시 받지 않는다. 그 업무폰의 앱 파일 캐시에는 z15~16 타일만 들어 있다. 스타일 JSON과 글꼴은 없다. manifest 버전이 같으면 다시 받지 않으므로 이미 다 받은 업무폰에는 사건 전체 구역도 수색 지도 응답 캐시에 저장되지 않는다(2026-12-22 #75). 통신이 끊긴 채 수색 지도를 열면 앱 파일 캐시에서 스타일 JSON 응답을 받지 못해 수색 지도 전체가 비어 보일 수 있다(Issue #75 원래 증상과 같다). 이때 manifest 버전이 같으므로 사건 카드에는 "준비 완료"가 보인다. MapLibre 자체 캐시에 남은 스타일 JSON이 쓰이는지는 확인하지 않았다. 앱을 다시 설치하면 오프라인 패키지를 새로 받는다.
  - 받은 글꼴 범위 밖의 글자(한자, 일본어, 이모지)가 구역 이름에 있으면, 통신이 끊긴 동안 그 글자가 보이지 않을 수 있다.
  - 첫 화면이 사건 전체 구역보다 넓게 잡히면, 구역과 겹치지 않는 가장자리 타일은 패키지에 없다. 통신이 끊긴 동안 그 부분은 비어 보인다.
  - 새 버전을 받는 동안 파일은 하나씩 바뀐다. 받다가 실패하면 Room에는 이전 버전이 남는다. 이때 파일 일부는 새 버전일 수 있다. 같은 tileserver의 자료라 서로 호환된다고 보고 그대로 둔다.
  - `mapAssetItems`가 없는 옛 Backend의 manifest로 받으면 스타일 JSON이 없어 다 받은 버전이 기록되지 않는다. develop에 병합하면 Backend가 먼저 배포되므로 새 앱을 설치할 때는 이 조합이 생기지 않는다.
  - 통신 없이 수색 지도를 처음 열면 오프라인 패키지를 설치한 계정과 그때의 수색 차수로 들어갔을 때만 사건 전체 구역이 보인다(2026-12-22 #75). 담당 구역 도형과 초기 마커는 통신 없이 처음 열면 보장되지 않는다.
  - 통신이 돌아와 서버 응답을 다시 받기 전까지 사건 전체 구역은 기본 색으로 그려진다(2026-12-22 #75).

## 다운로드 완료와 서버 반영 완료를 구분

- **기존 요구**: 일부 실패 시 성공 항목은 보존하고 실패 항목만 재시도한다. 다운로드 중 중복 실행을 막고, 실패 항목·진행률·서버 반영 대기를 구분해 표시한다.
- **현재 차이**: Android 설치기는 받은 타일의 SHA-256을 비교한 뒤 저장한다. 그러나 작업자는 새로 읽은 manifest의 항목을 설치기에 전달하고, 설치기는 기존 완료 상태만으로 다운로드를 건너뛰지 않는다. 실패 항목만 재시도한다는 요구와 실제 작업 예약·캐시 사용을 함께 확인한다.
- [앱 준비 상태 판정](../../android/app/src/main/java/com/surimap/feature/offline/data/OfflinePackageStateLoader.kt)에서는 `readyManifestVersion`이 서버 manifest 버전 이상일 때 `READY`가 표시된다. 2026-12-18 #82에서 설치 상태 보고를 없앴으므로 서버 ACK는 없다. 타일을 다 받으면 업무폰에 저장한 다 받은 버전을 기준으로 사건에 들어간다(Issue #70). 옛 S7의 ACK 전 `READY` 금지가 어느 표시를 뜻하는지는 확인하지 않았다.

## 자료가 바뀌거나 유효 기간이 지난 경우

- **기존 요구**: 전체 수색 구역·수색 차수·담당 구역이 바뀌면 패키지 갱신 필요 여부를 판단한다. 옛 버전이나 만료된 manifest로 `READY`를 보고하면 거부하고 새 자료를 받도록 한다.
- **현재 구현 (2026-12-02 Issue #70)**: [이벤트 소비자](../../backend/src/main/java/com/surimap/offlinepackage/consumer/OfflinePackageSearchAreaChangedConsumer.java)에서 `SEARCH_AREA_CHANGED`를 소비한다. [Service](../../backend/src/main/java/com/surimap/offlinepackage/service/OfflinePackageService.java)에서는 사건 전체 구역의 도형이 바뀐 이벤트일 때만 manifest 버전을 올린다. 이벤트에 `areaLevel`이 `OVERALL`이고 `overallAreaHash`가 있으면 도형이 바뀐 것으로 본다. 열린 사건에서만 올린다. 관서 구역이나 팀 구역을 나누거나 고치면 오르지 않는다([API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageManifestVersionTest.java)로 확인). 2026-12-18 #82에서 설치 상태 보고를 없애면서 `STALE` 전환을 지웠으므로 사건 전체 구역 도형이 바뀌면 새 manifest 버전만 만들어진다. 작업자는 첫 manifest 행을 타일을 조회하기 전에 커밋하게 했다. 커밋한 뒤에는 사건 전체 구역을 다시 읽어 응답을 만들게 했다. 그래서 처음 manifest를 만들며 타일을 조회하는 동안 지휘관이 사건 전체 구역의 도형을 고쳐도 버전이 오른다. 남은 한계가 있다. 지휘관이 고친 사건 전체 구역의 도형이 커밋되기 직전에 첫 manifest 행이 커밋되고 도형까지 다시 읽히면 버전이 오르지 않는다. 그러면 도형을 다시 고치기 전까지 옛 도형의 타일이 최신 버전으로 남는다. 사건마다 첫 manifest 행을 만들 때만 생길 수 있어서 2026-12-02 사용자 결정으로 이 한계를 받아들였다. 수색 차수 전환과 담당 구역 변경의 갱신 연결은 이 경로와 별도로 확인해야 한다.

## 접근 권한과 사건 종료 후 정리

- **기존 요구**: 배정된 계정과 등록·배정된 업무폰만 사건 패키지에 접근하고, 종료 사건의 개인정보·재다운로드 주소는 노출하지 않는다. [Controller](../../backend/src/main/java/com/surimap/offlinepackage/controller/OfflinePackageController.java)의 일부 헤더 검사만으로 이 요구가 충족됐다고 판단하지 않고 공용 인증·권한 처리와 함께 확인한다.
- **manifest의 사건 권한 확인과 업무폰 확인 (2026-11-16)**: 요청한 사건에 사건 권한이 있는 계정만 `GET /api/incidents/{incidentId}/offline-package/manifest`로 manifest를 받는다. 사건 권한의 기준은 수색 경로 조회와 같다([수색 경로 기능 정의 문서](./search-path.md) 참고). 사건 권한이 없으면 403 `incident_access_denied`로 거절된다. 요청에 `policePhoneId`를 보내면 그 값이 UUID 형식인지만 확인된다. 형식이 틀리면 400 `police_phone_required`로 거절된다. 등록 기록이 없는 업무폰 ID도 받아들여진다.
  - 업무폰 하나를 여러 사람이 각자 계정으로 로그인해 번갈아 가며 쓴다. 한 계정도 여러 업무폰에 번갈아 로그인할 수 있다. 그래서 작업자는 `police_phone.account_id`와 토큰 계정을 비교하지 않게 했다. 2026-11-19 Issue #51에서 작업자는 업무폰 등록 확인을 없앴다. 다른 APP 쓰기 API와 같이 UUID 형식만 확인하게 했다. 업무폰을 넘겨받은 계정도 그 사건에 사건 권한이 있으면 manifest를 받는다.
  - **요청한 계정의 배정 구역 (2026-11-26 #61, [Service 테스트](../../backend/src/test/java/com/surimap/offlinepackage/service/OfflinePackageServiceTest.java)와 manifest API 테스트로 확인)**: manifest의 배정 구역에는 요청한 계정에 배정된 구역만 담긴다. 경찰관 B가 A가 쓰던 업무폰으로 로그인해 요청해도 B의 배정 구역을 받는다. 업무폰 ID 없이 요청해도 같다. 작업자는 manifest 응답에서 `policePhoneContext`를 없앴다. 서버에는 업무폰마다 두는 기록이 없으므로 작업자는 `police_phone` 테이블도 지웠다.
  - 업무폰 ID의 형식 확인으로는 요청이 실제로 그 업무폰에서 왔는지 증명되지 않는다. 그래서 업무폰 ID 확인을 보안 경계로 보지 않는다. 업무폰 인증은 MDM 같은 인프라 계층이 맡는다([업무폰 인증 결정](../adr/0037-police-phone-authentication-at-infrastructure.md)).
  - 지휘관은 그 사건에 개인 배정이 없어도 조직 범위 안의 사건이면 웹으로 manifest를 받는다.
  - 거절 조건은 사건 권한, 업무폰 ID 형식, 준비 전(409 `package_manifest_not_ready`), 파기(410 `package_purged`), 원천 없음(409 `package_manifest_not_ready`) 순서로 확인된다. 2026-12-18 #82부터 파기(410 `package_purged`)는 현재 manifest의 해시가 파기용 해시(0 64개)일 때만 나간다. 작업자는 사건 권한이 없는 계정이 응답 차이로 패키지의 준비나 파기 상태를 알 수 없게 하려고 이 순서로 정했다.
  - 작업자는 [manifest API 테스트](../../backend/src/test/java/com/surimap/offlinepackage/OfflinePackageManifestApiTest.java)에서 MockMvc와 테스트용 PostGIS로 HTTP 요청을 보내 확인했다. 실서버에서는 확인하지 않았다.
- **설치 보고 제거 (2026-12-18, Issue #82)**: `POST /api/incidents/{incidentId}/offline-package/installations` API와 `offline_package_installation` 테이블을 구버전 앱 호환 경로 없이 지웠다. 오프라인 패키지 준비 상태는 업무폰 로컬에만 남긴다.
- **지휘관의 오프라인 패키지 상태 확인 제거 (2026-11-22, Issue #55)**: 지휘관은 오프라인 패키지 상태를 확인하지 않는다. 그래서 작업자는 웹의 오프라인 패키지 상태 화면과 상황판 헤더의 오프라인 패키지 배지를 없앴다. 상황판 API 응답의 `package_badge` 슬롯도 호환 기간 없이 없앴다. 옛 화면 주소로 들어오면 다른 알 수 없는 주소와 같이 사건 목록으로 이동된다.
  - `OFFLINE_PACKAGE_INSTALLATION_CHANGED`는 더 이상 발행되지 않는다. 이 이벤트를 받던 화면이 없어졌기 때문이다. 공통 SSE 구독은 바꾸지 않았다. 2026-12-18 #82에서는 설치 보고 저장과 사건 전체 구역 변경 때의 `STALE` 전환도 함께 지웠다.
  - #55에서 작업자는 업무폰 코드와 이름을 붙이려고 `police_phone`과 JOIN하던 설치 상태 조회 3개를 지웠다. 2026-12-18 #82에서는 서버의 설치 상태 저장 자체를 없앴다.
  - 앱의 로컬 준비 상태 표시, manifest의 410 `package_purged`, 서버 파기 처리, 사건 전체 구역 변경 때의 manifest 버전 증가는 유지된다. 설치 보고로 바뀌던 항목 상태와 `STALE` 전환은 2026-12-18 #82에서 없앴다.
- [서버 파기 처리](../../backend/src/main/java/com/surimap/offlinepackage/purge/OfflinePackagePurgeService.java)에서는 사건의 manifest payload를 정리해 파기 표식(파기용 해시)을 남긴다(2026-12-18 #82). 설치 상태 정리는 없다. 공통 파기 조율자에는 이번 호출에서 정리한 manifest 행 수가 넘어간다. 이미 파기 표식이 남은 행은 제외되므로 다시 호출하면 0이 넘어간다. 이것은 Android의 Room 자료, 다운로드 파일, 진행 중인 작업 정리와 별개다. [단말 타일 캐시](../../android/app/src/main/java/com/surimap/core/map/MapLibreTileHttp.kt)에는 사건별이 아니라 스타일과 좌표별 파일이 저장되므로 공용 지도 캐시와 사건 개인정보의 파기 범위를 구분한다.
- ACK 전 자료 보존과 사건 종료 시 개인정보 파기가 충돌하는 조건은 [오프라인 저장·재전송의 종료 처리](./offline-sync.md#사건-종료-후-남은-기록)와 함께 정한다. 서버 파기 시험만으로 단말의 오프라인 재진입 차단까지 검증됐다고 판단하지 않는다.

## 실제 지도와 시험용 타일을 구분

- 자체 타일·출처 표시의 선택 이유는 [지도 SDK 결정](../adr/0004-maplibre-and-self-hosted-tiles.md), 공개 요청 형식은 [Tiles API 참고](../api/api-spec.md#49-tiles)를 참조한다. 출처 표시의 실제 Android·Web 노출 위치는 옛 S7에서도 미확정이었으므로 화면에서 확인한다.
- [설정](../../backend/src/main/resources/application.yml)의 `tileserver.mode`와 소비 구현을 확인한다. 아래 시험은 합성 타일을 반환하는 `LocalTileService`를 직접 사용하며, 실제 tileserver-gl·OSM 데이터·MapLibre 렌더링을 검증하지 않는다.
- 줌 15~16·최대 8장은 옛 하네스 조건이다. 실제 [범위 계산](../../backend/src/main/java/com/surimap/offlinepackage/service/OverallSearchAreaTileCoverage.java)의 타일 수 제한이나 제품 성능 목표로 옮기지 않는다. 다운로드 용량·manifest 생성 지연·실패 계측은 실제 범위와 타일 서버로 별도 확인한다.

## 테스트 입력과 원문

- [공용 fixture](../../test-fixtures/common-fixtures.json)의 `tileManifest`와 `offlinePackageUi.manifestDownloadPending`은 그대로 사용한다. 다운로드 대기 사례는 S7 원문과 같다. `outboxReplay.sc09PackageReplay`는 2026-12-18 #82에서 설치 상태 보고를 없애면서 지웠다.
- 타일 3개의 좌표·주소·체크섬·크기는 기존 [Java fixture](../../backend/src/test/java/com/surimap/offlinepackage/fixture/OfflinePackageManifestFixtureBuilder.java)와 [정확값 검사](../../backend/src/test/java/com/surimap/offlinepackage/TileManifestFixtureExactnessTest.java)에 보존돼 있다. 공용 JSON에는 타일 본문 목록과 실패 주입의 세부 값이 없으며, 원문에만 있는 값은 아래 Git 기록에서 확인한다.
- [패키지·타일 검사](../../backend/src/test/java/com/surimap/offlinepackage/Sc03PackageTileHarnessRedTest.java)의 S7·하네스 문장 대조를 제거하고 공용 데이터 비교·손상 바이트·외부 URL 거부 검증을 유지했다. 남아 있는 `RedTest`·`ContractTest`·`FixtureTest` 등 이름과 테스트 구조는 [이름 정리 후보](../refactoring/codebase-naming-candidates.md)에서 따로 다룬다.
- 과거 요구·미정 사항·구현 계획과 전체 fixture: [S7 원문 (`6d17368c`)](https://github.com/sonic8-8/suri-map/blob/6d17368cb1d396d1b4177e147030657e1f8f7ef3/docs/spec/specs/S7.json). 기존 주석·시험 기록의 S7 표기는 이 원문을 가리킨다.

# [Android] 수색 경로 캐시를 불러올 때 192MiB 힙에서 OOM이 발생하는 문제

## 문제 배경

suri-map의 Android 앱은 현장 경찰관이 업무폰에서 수색 기록을 입력하고 현장 상황을 확인하는 앱이다. 사건의 수색은 수색 차수라는 기간 단위로 나뉜다. 현장 경찰관이 이동하며 기록한 GPS 좌표는 수색 경로로 서버에 저장된다.

현장에서는 통신이 불안정할 수 있으므로, Android 앱에서는 서버에서 받은 수색 지도 응답을 기기의 로컬 DB(Room)에 캐시로 저장해 둔다. 수색 경로 데이터는 크기가 커질 수 있다. Android SQLite 읽기 버퍼(`CursorWindow`)의 한도를 넘지 않도록 과거 수정(이슈 `#66`, 커밋 `ff518276`)에서 수색 경로를 한 건씩 행으로 나눠 `SearchMapPathCacheDao`에 저장하는 구조가 적용돼 있었다.

수색 지도 화면(`SuriMapApp`)을 열면 먼저 로컬 캐시의 수색 경로를 읽어 지도에 그릴 지도 상태로 변환한다. 지도 상태에는 각 수색 경로의 좌표 목록과 지도에 표시할 GeoJSON 문자열이 담긴다. 이후 화면이 열려 있는 동안에는 미전송 요청 대기열(Outbox)의 상태 구독과 10초 간격 타이머에서 `SearchMapStateLoader.load`가 호출된다. 이때 서버의 최신 판번호(revision)와 로컬 캐시의 revision을 비교해 화면을 갱신한다.

기대 상태는 수색 경로가 많이 쌓인 수색 차수에서도 192MiB 힙 한도 안에서 캐시 읽기와 새 서버 응답 반영이 `OutOfMemoryError`(OOM) 없이 끝나는 것이다. revision이 같으면 같은 수색 경로 캐시를 중복으로 읽어 변환하지 않아야 한다. 갱신 요청이 겹쳐도 한 번에 하나씩 실행되어야 한다. 무거운 지도 상태 변환은 메인 스레드 밖에서 실행되어야 한다. 화면에 보이는 수색 경로 범위와 표시 동작도 기존과 같아야 한다.

그러나 실제로는 수색 경로가 많이 쌓인 사건의 수색 경로 캐시를 불러와 지도 상태로 변환할 때 Android 앱의 192MiB 힙에서 OOM이 발생해 앱이 종료됐다(이슈 `#111`). 앱이 종료된 에뮬레이터에는 사건 하나의 한 수색 차수에 수색 경로 캐시 482행, 본문 합계 15,875,000바이트가 들어 있었다. 참고로 2026-10-02 부하 테스트를 한 서버 데이터에는 수색 경로 481개와 GPS 좌표 339,119개가 있었다(`docs/features/search-path.md`). 에뮬레이터 캐시의 수색 경로가 이 부하 테스트 데이터에서 왔는지는 확인하지 않았다. 과거 측정 기록(`#79`)이 남은 것일 수 있다는 추정도 검증하지 않은 가설이다.

확인된 크래시 로그에서 192MiB 힙 한도에 걸린 OOM 가운데 스택으로 위치를 확인한 곳은 두 군데였다. 먼저 서버 응답을 캐시에 쓰는 `SearchMapResponseCache.upsertPaths`의 `pathRowsOrNull`에서 OOM이 발생했다. 이어서 캐시를 읽는 `SearchMapResponseCache.readPaths`의 문자열 합치기에서 약 18.9MB 할당에 실패하며 앱이 종료됐다. 앱이 종료된 뒤 이어서 한 에뮬레이터 확인에서는 마커를 입력하던 중 ANR(Application Not Responding)도 발생했다. ANR 로그에는 입력 대기 5,006ms와 GC, 렌더링 CPU 사용 기록이 남았다. 다만 ANR 당시 메인 스레드 스택 덤프가 없어, 메인 스레드에서의 대량 할당은 마커 입력 ANR을 설명하는 유력한 가설로만 남겼다.

제품 요구사항 문서(`docs/prd.md`)에는 이전 수색 차수와 근무의 수색 경로를 확인하는 요구가 있다. ADR-0029(`docs/adr/0029-operational-period-history.md`)에서는 수색 차수를 바꿔도 과거 기록을 옮기거나 덮어쓰지 않기로 했다. 수색 경로 조회 응답에는 같은 사건과 수색 차수의 수색 경로 전체가 들어간다(`docs/features/search-path.md`). 그래서 개발 서버의 테스트 데이터를 지워 넘길 문제로 보지 않았다. 캐시 읽기와 변환 구조를 고치기로 했다. 실제 현장에서 482행, 약 15.9MB 규모가 얼마나 자주 생기는지는 확인하지 못했다.

### 문제 해결: 체크리스트

- [x] 수색 경로 482행(본문 합계 15,875,000바이트)을 192MiB 힙으로 검증하는 회귀 테스트(`SearchMapPathCacheMemoryTest`)와 Gradle 작업이 저장소에 추가됐고, 수정 전 코드에서는 OOM으로 실패하며 수정 뒤에는 통과하는가?
- [x] 기존 지도 상태를 유지한 채 새 revision의 수색 경로 482개(본문 합계 15,875,000바이트) 서버 응답을 받아 캐시에 쓰고 지도 상태로 변환해도 192MiB 힙에서 OOM이 발생하지 않는가?
- [x] 같은 revision의 `SearchMapStateLoader.load`를 호출할 때 수색 경로 캐시를 중복으로 읽어 변환하지 않는가?
- [x] Outbox 상태 구독과 타이머에서 갱신이 동시에 요청돼도 `SearchMapStateLoader.load`가 한 번에 하나씩만 실행되는가?
- [x] `SearchMapStateLoader`의 지도 상태 변환이 메인 스레드 밖에서 실행되고, 전체 수색 구역 콜백(`onOverallLoaded`)은 호출한 메인 스레드에서 실행되는가?
- [x] 수색 경로 순서, 오프라인 표시, 수색 구역 색 변경, 수색 경로 상태 변경, 읽을 수 없는 행이 있을 때 일부만 그리지 않고 서버에서 전체를 다시 받는 동작과 화면에 보이는 수색 경로 범위가 기존과 같은가?
- [x] `cd android && ./gradlew ktlintCheck :app:assembleDebug test`가 통과하는가?

## 원인 분석과 선택지

2026-12-22 기준 커밋 `679d6203`에서 제품 코드를 바꾸지 않은 채 재현 테스트를 만들어 원인을 진단했다. 진단과 대조 실험을 통해 확인한 핵심 사항과 선택지는 다음과 같다.

- 확인된 원인: 수색 경로 캐시 행을 전체 JSON 문자열로 다시 합친 뒤 전체 `JSONObject` 트리로 변환하면서 기존 지도 상태와 함께 192MiB 힙을 초과했다. 여기에 같은 revision의 중복 읽기와 메인 스레드 변환, 동시 갱신 직렬화 부재가 겹쳐 있었다.
- 기각된 가설: 행 하나의 `CursorWindow` 크기 제한은 이 입력의 OOM 원인이 아니었다.
- 미확정 가설: 메인 스레드 대량 할당과 마커 입력 ANR의 직접 인과 관계는 스택 덤프가 없어 확정하지 않았다.
- 선택한 방향: 화면 표시 범위와 API, DB 스키마를 유지한 채 한 행씩 읽기, 수색 경로 하나씩 해석, 같은 revision 수색 경로 층 재사용, `Mutex` 직렬화, `Dispatchers.Default` 이동을 함께 적용했다.

### 재현 테스트 구성과 입력 경계 확인

에뮬레이터와 실서버 없이 빠르게 원인을 확인하기 위해 Android 단위 테스트 환경인 Robolectric과 실제 Room DAO를 써서 진단 테스트(`SearchMapPathCacheMemoryTest`)를 작성했다. 준비 단계에서 캐시 쓰기 변환을 거치면 읽기 재현 전에 실패할 수 있으므로, DAO로 직접 행과 revision을 저장했다.

- 입력 규모: 합성 `LineString` 수색 경로 482행, UTF-8 본문 합계 15,875,000바이트, 최대 행 69,865바이트, 나머지 행은 32,859바이트 또는 32,858바이트(모두 `ENDED` 상태)
- 힙 제한: 테스트 JVM의 최대 힙만 192MiB로 제한했다. 캐시를 준비한 뒤 GC를 요청했을 때 사용 중인 기저 JVM 힙은 약 70.3~70.7MB였다.

처음에 캐시를 한 번만 지도 상태로 변환(`SearchMapStateLoader.cached`)했을 때는 192MiB 힙에서 약 2.6초 만에 통과했다. 그러나 첫 번째 지도 상태를 메모리에 유지한 채 `SearchMapStateLoader.cached`를 한 번 더 호출하자 두 번째 변환에서 `OutOfMemoryError: Java heap space`로 실패했다. 서버 재조회, Compose 화면 렌더링, GPS 서비스, 마커, 타일을 모두 제외한 최소 구조에서도 3회 실행해 3회 모두 OOM이 재현됐다(약 14초 소요). 이때 실패한 위치는 원본 크래시의 문자열 합치기 지점이 아니라 `SearchMapStateLoader.searchPathLayers`의 좌표 목록 생성 또는 GeoJSON 직렬화 지점이었다.

입력 행 수를 바꿔 경계를 확인한 결과는 아래와 같다.

| 행 수 | UTF-8 본문 합계 | 192MiB 힙 두 번 변환 결과 |
|---|---|---|
| 241행 | 7,956,025바이트 | 통과 |
| 362행 | 11,931,964바이트 | 통과 |
| 422행 | 13,903,504바이트 | 통과 |
| 452행 | 14,889,260바이트 | 통과(약 7.6초) |
| 467행 | 15,382,130바이트 | OOM 실패 |
| 482행 | 15,875,000바이트 | OOM 실패(3회 중 3회) |

### 가설 검증과 변수별 대조 결과

원인을 좁히기 위해 네 가지 가설을 세우고, 한 번에 한 변수씩 바꿔 가며 대조 실험을 실행했다. 메인 스레드 누적 할당량과 CPU 시간은 테스트 JVM의 `ThreadMXBean`으로 측정했다. 여기서 누적 할당량은 순간 메모리 점유량이 아니라 실행하는 동안 생성된 객체 바이트의 합계다.

| 대조 조건 | 바꾼 변수와 결과 | 메인 스레드 누적 할당량 | 메인 스레드 CPU 시간 |
|---|---|---|---|
| 기본(482행, 192MiB, 두 번 변환) | 기준 재현 조건. 두 번째 변환에서 OOM 실패 | 측정 불가(실패) | 측정 불가(실패) |
| 한 번만 변환(`PATH_CACHE_MODE=once`, 192MiB) | 변환 횟수를 1회로 줄임. 통과 | 829,096,408바이트 | 1,020ms |
| 읽기만 실행(`PATH_CACHE_MODE=read`, 192MiB) | 읽기와 전체 문자열 조립만 실행. 15,875,493자 복원 통과 | 202,912바이트 | 3ms |
| 단독 캐시 쓰기(`PATH_CACHE_MODE=write`, 192MiB) | 읽은 본문을 기존 캐시 쓰기 경로로 저장. 통과 | 592,704바이트 | 11ms |
| 힙만 512MiB로 확대(`PATH_CACHE_HEAP=512m`) | 힙 상한만 늘림. 두 번 변환 통과 | 1,656,667,432바이트 | 1,637ms |
| 512MiB + 백그라운드(`Dispatchers.Default`) | 호출 스레드만 백그라운드로 이동. 통과 | 262,152바이트 | 4ms |
| 192MiB + 백그라운드(`Dispatchers.Default`) | 192MiB에서 호출 스레드만 이동. 두 번째 변환에서 OOM 실패 | 측정 불가(실패) | 측정 불가(실패) |
| 좌표 수 축소(`PATH_CACHE_METADATA=1`, 192MiB) | 행 수, 바이트 합계, 최대 행은 유지하고 수색 경로마다 좌표 2개만 남김. 통과 | 40,141,432바이트 | 167ms |
| 같은 revision `load` 1회(512MiB) | 실제 `SearchMapStateLoader.load` 1회 호출. 수색 경로 HTTP 요청 0회, 수색 경로 캐시 읽기 2회 | 1,291,028,448바이트 | 1,615ms |

이 대조 실험으로 네 가지 가설을 아래와 같이 판정했다.

1. **가설 1(확인됨): 전체 JSON 객체, 좌표 목록과 새 GeoJSON을 만들 때 기존 지도 상태까지 메모리에 남아 192MiB 힙을 초과한다.** 힙을 512MiB로 늘리거나 본문 바이트를 유지한 채 좌표 객체 수만 줄인 대조에서 모두 OOM이 사라졌다. 다만 원본 에뮬레이터의 정확한 객체 생존 관계는 heap dump가 없어 확정하지 않았다.
2. **가설 2(부분 확인, 단독 원인 아님): 지도 상태 변환이 메인 스레드에서 실행되어 입력 응답에 부담을 준다.** 512MiB 대조에서 백그라운드로 옮기자 메인 스레드 누적 할당량이 약 1.66GB에서 262,152바이트로 줄었다. 그러나 192MiB에서는 백그라운드로 옮겨도 OOM이 났으므로 스레드 이동만으로는 메모리 문제를 해결할 수 없다. 마커 입력 ANR의 직접 원인 역시 스택 덤프가 없어 가설로 남겼다.
3. **가설 3(확인됨): revision이 같아도 `SearchMapStateLoader.load` 한 번 안에서 같은 수색 경로 캐시를 두 번 읽고 변환한다.** 512MiB 대조에서 수색 경로 HTTP 요청은 0회였지만 수색 경로 캐시 읽기는 2회였다. 이때 메인 스레드 누적 할당량은 약 1.29GB였다.
4. **가설 4(기각됨): 행 하나의 `CursorWindow` 크기 제한이 원인이다.** 읽기 전용 대조에서 192MiB 힙으로 482행 전체를 오류 없이 읽어 복원했다.

### 코드에서 확인한 다섯 가지 원인

대조 결과와 실제 제품 코드, 원본 크래시 로그를 대조해 다섯 가지 구조적 원인을 확인했다.

1. **캐시 읽기 시 전체 JSON 문자열 재조립**: `SearchMapResponseCache.kt`의 `readPaths`에서 수색 경로마다 나눠 저장한 캐시 행을 모두 목록에 담은 뒤 전체 JSON 문자열로 다시 합쳤다. 원본 크래시 로그에서는 192MiB 한도에 이른 상태로 이 단계의 약 18.9MB 할당에 실패했다.
2. **전체 `JSONObject` 트리 일괄 생성**: `SearchMapStateLoader.kt`의 `searchPathLayers`에서 전체 응답 문자열을 하나의 `JSONObject` 트리로 해석한 뒤 좌표 목록과 수색 경로별 GeoJSON 문자열을 새로 만들었다. 서버 응답을 캐시에 쓰는 `SearchMapResponseCache.upsertPaths`의 `pathRowsOrNull`에서도 전체 JSON을 한 번에 해석했다. 원본 크래시의 첫 OOM이 이 백그라운드 파싱에서 났지만, 단독 쓰기 대조는 192MiB에서 통과했으므로 쓰기 한 번만으로 항상 재현된다고 단정하지는 않았다.
3. **같은 revision 캐시의 중복 읽기와 재변환**: `SearchMapStateLoader.kt`의 `load` 앞부분에서 초기 캐시를 변환해 표시한 뒤, 서버 revision과 같으면 수색 경로 HTTP 재조회만 생략하고 같은 캐시를 다시 읽어 JSON 변환을 반복했다.
4. **동시 갱신 요청 직렬화 부재**: `SuriMapApp.kt`의 Outbox 상태 구독과 10초 간격 타이머에서 같은 `SearchMapStateLoader.load`가 호출되지만 한 번에 하나씩 실행하도록 묶는 처리가 없었다. 원본 실행에서 실제로 몇 개가 겹쳤는지는 측정하지 않았다.
5. **메인 스레드에서의 지도 상태 변환**: `SearchMapStateLoader`의 지도 상태 변환이 호출한 코루틴 컨텍스트(메인 스레드)에서 실행됐다. 참고로 원본 크래시의 `FATAL EXCEPTION: main` 아래에는 Room의 `TransactionExecutor` 스택이 있었다. 그래서 `readPaths`의 문자열 조립 자체를 메인 스레드 작업으로 단정하지는 않았다. 메인 스레드 부하는 `SearchMapStateLoader` 대조 실험으로 따로 확인했다.

### 해결 방법 선택과 버린 대안

이슈 `#111`에서 정한 제약은 분명했다. 화면에 보이는 수색 경로는 기존과 같아야 했다. 수색 경로 순서, 완전한 revision, 누락 행 처리, 오프라인 표시, 수색 구역 색 변경과 수색 경로 상태 변경을 보존해야 했다. HTTP API, 공개 필드명과 Room DB 스키마도 바꾸지 않기로 했다.

검토한 대안 가운데 아래 다섯 가지는 제약과 진단 결과에 따라 버렸다.

- **표시 범위 축소(자기 수색 경로만 보기, 최근 시간만 보기, 현재 화면 범위만 보기)**: 다른 현장 경찰관의 수색 경로와 이전 기록을 함께 확인하는 제품 동작을 바꾸게 되므로 제외했다.
- **캐시 일괄 삭제 또는 오래된 수색 경로 임의 삭제**: 이슈 `#111`에서 하지 않기로 정했다. 제품 문서에는 다음 근무자가 이전 수색 기록을 이어 보는 요구가 있다.
- **백그라운드 스레드 이동만 단독 적용**: 192MiB 백그라운드 대조에서 여전히 OOM이 발생했으므로 단독 해결책으로 채택할 수 없었다.
- **API, 공개 필드명, Room DB 스키마 변경**: 이슈 `#111`에서 바꾸지 않기로 정했다.
- **서버 테스트 데이터 정리로만 대응**: 실제 현장에서도 수색 경로가 누적될 수 있으므로 근본 해결책으로 보지 않았다.

최종적으로 아래 다섯 가지 변경을 함께 적용하는 방법을 선택했다.

1. **캐시 한 행씩 읽기**: 수색 경로별 캐시 행 경계를 읽기 단계까지 유지해 모든 행 본문과 전체 JSON 문자열을 한꺼번에 메모리에 올리지 않는다.
2. **수색 경로 하나씩 해석**: 캐시 저장과 지도 상태 변환 모두 전체 응답을 하나의 `JSONObject` 트리로 만들지 않고 수색 경로를 하나씩 해석한다.
3. **같은 revision의 수색 경로 층 재사용**: 이미 변환한 수색 경로 층을 보관해 두고 조건이 같으면 캐시를 다시 읽거나 변환하지 않는다.
4. **Mutex로 동시 갱신 직렬화**: `SearchMapStateLoader.load` 내부에 `Mutex`를 두어 Outbox 상태 구독과 타이머의 갱신 요청이 겹쳐도 한 번에 하나씩 차례로 실행되게 한다.
5. **지도 상태 변환을 `Dispatchers.Default`로 이동**: `SearchMapStateLoader`의 CPU 작업을 메인 스레드 밖에서 실행해 메인 스레드 부담을 줄인다. `SearchMapResponseCache`의 캐시 쓰기 JSON 변환은 이미 `Dispatchers.Default`에서 실행되고 있으므로 스레드를 바꾸지 않는다.

## 변경 내용과 트레이드오프

위 다섯 가지 해결 방법은 PR `#112`(병합 커밋 `8248fd65`)로 반영했다. Android 제품 코드, 테스트, Gradle 설정은 커밋 `2a05c3d8`에서 바꿨다. 문서는 커밋 `23b2d879`에서 고쳤다. 수정 전 기준점은 커밋 `b84a7f29`이고, 원인 커밋은 `ff518276`이다.

- 반영한 변경: 수색 경로 개별 읽기(`readPaths`)와 개별 해석(`forEachSearchPath`), 수색 경로 층 재사용(`convertedSearchPaths`), 동시 `load` 직렬화(`loadMutex`), `Dispatchers.Default` 이동, 192MiB 회귀 테스트 작업 추가.
- 유지한 범위: HTTP API, 공개 필드명, Room DB 스키마, `SuriMapApp.kt`, 화면 표시 범위, Backend, Frontend.
- 주요 트레이드오프: 모든 수색 경로의 GeoJSON을 지도 상태에 유지하므로 입력이 지금보다 훨씬 커지면 다시 OOM이 날 수 있다. 또한 동시 `load`를 직렬화해 마커 저장 뒤 갱신이 앞선 `load` 종료를 기다릴 수 있다.

### 캐시 읽기, 지도 상태 변환과 테스트 변경

- `android/app/src/main/java/com/surimap/feature/search/data/SearchMapResponseCache.kt`: 앱 내부에서 쓰는 `SearchMapResponseCache` 인터페이스에 `readPaths`를 추가했다. 이제 `read`로는 수색 경로를 읽지 않는다. `readPaths`에서는 저장된 순서대로 수색 경로를 한 행씩 읽는다. 한 행이라도 읽지 못하거나 읽는 동안 새 응답이 저장되면 이미 읽은 수색 경로도 쓰지 않고 실패로 처리한다. 또한 `forEachSearchPath`를 추가해 응답 전체를 `JSONObject`로 만들지 않고 수색 경로를 하나씩 해석하도록 `pathRowsOrNull`을 바꿨다.
- `android/app/src/main/java/com/surimap/feature/search/data/SearchMapStateLoader.kt`:
  - `withSearchPaths`에서도 `forEachSearchPath`를 써서 캐시와 새 서버 응답의 수색 경로를 하나씩 해석하게 바꿨다.
  - 수색 경로의 색, 라벨, 도형을 정하는 기존 로직은 그대로 `SearchPathLayerBuilder`로 옮겼다. `withViewportFromLayers`에서는 층마다 양 끝 좌표만 남겨 기존과 같은 화면 범위를 계산하게 바꿨다.
  - 마지막으로 변환한 수색 경로 층을 `convertedSearchPaths`에 보관하게 했다. 사건, 수색 차수, 계정, revision, 수색 구역 색이 모두 같으면 같은 `load` 안에서는 물론 다음 `load`에서도 이 수색 경로 층을 다시 쓴다.
  - `loadMutex`를 더해 `SearchMapStateLoader.load`가 한 번에 하나씩만 실행되게 했다. 기다린 요청은 버리지 않고 차례로 실행된다.
  - `load`와 `cached`의 지도 상태 변환 작업을 `Dispatchers.Default`에서 실행하게 옮겼다. 전체 수색 구역 콜백(`onOverallLoaded`)은 전처럼 호출한 스레드에서 실행된다.
- `android/app/build.gradle.kts`: `SearchMapPathCacheMemoryTest`만 `maxHeapSize = "192m"`으로 실행하는 Gradle 작업 `searchMapPathCacheMemoryTest`를 추가했다. 기본 단위 테스트 작업에서는 이 테스트를 제외했다. `./gradlew test`를 실행하면 새 작업도 함께 실행되도록 연결했다.
- 테스트 파일: `android/app/src/test/java/com/surimap/feature/search/SearchMapPathCacheMemoryTest.kt`를 진단 테스트에서 192MiB 회귀 테스트 3개로 다시 작성했다. 테스트 안에서 JVM 최대 힙이 192MiB 이하인지도 확인한다. `SearchMapStateLoaderRoomTest.kt`에는 중복 읽기 방지, 동시 `load` 직렬화, 누락 행 재조회, 수색 구역 색과 수색 경로 상태 변경 테스트를 추가했다. `SearchMapResponseCacheTest.kt`에는 응답 필드 탐색 테스트를 추가했다. 같은 파일의 기존 테스트에는 잘린 JSON 입력을 더했다. `SearchMapStateLoaderTest.kt`에서는 테스트용 캐시에 `readPaths`를 구현했다.
- `docs/features/offline-sync.md`: "수색 지도 캐시" 절에서 큰 수색 경로 하나의 재조회 조건을 수색 지도 화면을 새로 열 때와 화면이 열린 동안 revision 또는 수색 구역의 모양, 색이 바뀔 때로 고쳤다. 같은 절에 수색 경로 개별 읽기와 재사용, 동시 갱신 순차 실행, Android JVM 테스트 검증 범위를 추가했다.

### 의도적으로 유지한 범위

- HTTP API, 공개 필드명, Room DB 스키마는 바꾸지 않았다. 문제가 생기면 PR `#112`를 되돌려 이전 동작으로 복구할 수 있다.
- `SuriMapApp.kt`는 고치지 않았다. Outbox 상태 구독과 타이머가 같은 `SearchMapStateLoader`의 `load`를 호출하므로 `loadMutex`로 한 곳에서 보호했다.
- 화면에 보이는 수색 경로 범위, 조회 인자, 좌표 간소화, 지도 렌더러는 바꾸지 않았다.
- 오프라인 패키지 설치(`RoomOfflinePackageWorkerInstaller.kt`, `OfflinePackageDownloadWorker.kt`)에서는 사건 전체 수색 구역만 `read`로 읽으므로 이번 변경의 영향을 받지 않는다.
- Backend와 Frontend 코드는 바꾸지 않았다.

### 트레이드오프와 남은 제한

- **표시 범위 유지에 따른 메모리 상한**: 화면에 보이는 수색 경로를 줄이지 않았으므로 지도 상태에는 모든 수색 경로의 GeoJSON이 그대로 남는다. 수색 경로가 482개(15,875,000바이트)보다 훨씬 많아지면 다시 OOM이 발생할 수 있다.
- **서버 응답 본문 문자열 일괄 보관**: 서버 응답 본문은 기존처럼 문자열 하나로 받는다. 캐시에 저장할 때는 수색 경로 행 목록도 메모리에 함께 올라간다. 현재 192MiB 회귀 테스트는 이 상태로 통과했다.
- **동시 갱신 직렬화에 따른 대기**: `SearchMapStateLoader.load`가 실행되는 동안 마커를 저장하면, 저장 뒤의 지도 갱신은 앞선 `load`가 끝난 뒤에 시작된다. 요청을 버리지 않고 누락 없이 반영하는 쪽을 택했다.
- **수색 구역 색 변경과 캐시 미저장 시 추가 읽기**: 새 수색 구역 색을 받은 `SearchMapStateLoader.load`에서는 색을 다시 정하려고 캐시를 한 번 더 읽는다. 또한 수색 구역 응답이 `CursorWindow`보다 커서 캐시에 저장되지 않는 드문 경우에는 캐시 표시 시점과 서버 응답 수신 뒤의 수색 구역 색이 달라져 `load`마다 수색 경로가 다시 변환된다.

## 검증 결과

작업자와 별도 검수자가 모든 체크리스트 기준을 확인했다. 검수자는 작업자와 다른 모델이며, 기준점 커밋 `b84a7f29`와 대상 커밋 `2a05c3d8`을 대조해 1회차에 전체 `pass`로 판정했다.

### 수정 전후 테스트 비교와 실행 환경

실행은 `android/` 디렉터리에서 JDK 21과 Android SDK 환경의 Robolectric 및 실제 Room DAO 단위 테스트로 진행했다. `searchMapPathCacheMemoryTest`의 메모리 테스트 3개는 `maxHeapSize = "192m"`으로 설정된 하나의 테스트 JVM에서 이어서 실행됐다.

| 구분 | 실행 명령 | 결과 |
|---|---|---|
| 수정 전 메모리 대조(기준점 `b84a7f29`에 새 메모리 테스트와 192MiB 설정만 적용) | `./gradlew :app:searchMapPathCacheMemoryTest` | 종료 코드 1, 3개 중 3개 `OutOfMemoryError: Java heap space`로 실패. 첫 테스트 스택에서 `SearchMapStateLoader.coordinatePairs:1173`, `searchPathLayers:872`, `cached:124` 확인 |
| 수정 전 표시 동작 대조(기준점 `b84a7f29`) | `./gradlew :app:testDebugUnitTest --tests 'com.surimap.feature.search.SearchMapStateLoaderTest' --tests 'com.surimap.feature.search.SearchMapStateLoaderRoomTest.cachedSearchPathsAreDrawnTheSameAsServerResponse'` | 기존 표시 테스트 29개 통과 |
| 수정 후 전체 검증(대상 `2a05c3d8`) | `./gradlew ktlintCheck :app:assembleDebug test` | 종료 코드 0(`BUILD SUCCESSFUL`), Debug APK 생성. 메모리 테스트 3개, Debug 732개, Release 732개로 총 1,467개 통과(실패, 오류, 건너뜀 0). 기존 표시 테스트 29개도 모두 통과 |

### 체크리스트 기준별 검증 증거

1. **192MiB 회귀 테스트와 Gradle 설정**: `android/app/build.gradle.kts`에 `maxHeapSize = "192m"` 설정의 `searchMapPathCacheMemoryTest` 작업이 추가됐다. 테스트 준비에서 힙 상한과 482행(ASCII 본문 합계 15,875,000바이트)을 확인한다. 수정 전에는 3개 모두 OOM으로 실패했고, 수정 뒤 `./gradlew test`에서 3개 모두 통과했다.
2. **새 revision 서버 응답의 192MiB 저장과 변환**: `SearchMapPathCacheMemoryTest.newRevisionFromServerIsCachedAndConvertedWhilePreviousMapStateIsDisplayed`가 수정 전 OOM에서 수정 후 통과로 바뀌었다. 기존 지도 상태를 유지한 채 수색 경로 482개 응답(수색 경로 본문 합계 15,875,000바이트, 배열 구분자와 envelope 493바이트 추가)을 저장하고 변환해, 이전 상태와 새 상태의 전체 수색 경로 순서 및 저장된 `revision-2`를 확인했다.
3. **같은 revision의 중복 캐시 읽기 제거**: `SearchMapStateLoaderRoomTest.sameRevisionSearchPathsAreReadFromCacheOnlyOnce`가 수정 전 `AssertionError` 실패에서 수정 후 통과로 바뀌었다. 첫 `load`와 같은 revision의 두 번째 `load` 뒤에도 수색 경로 캐시 읽기가 총 1회임을 확인했다. `unchangedMapRevisionsReuseCachedResponsesWithoutHeavyFetches`도 통과했다.
4. **동시 `load` 순차 실행**: `SearchMapStateLoaderRoomTest.simultaneousLoadsRunOneAtATime`가 수정 전 `AssertionError` 실패에서 수정 후 통과로 바뀌었다. 동시 요청 2개가 모두 실행되는 것을 확인했다. 최대 동시 실행 수는 1이었다. `SuriMapApp`의 Outbox 상태 구독과 타이머가 같은 loader의 `load`를 호출하고 `loadMutex`로 보호되는 것도 코드로 대조했다.
5. **메인 스레드 밖 변환과 콜백 스레드 유지**: `SearchMapPathCacheMemoryTest.mapStateIsConvertedOffMainThreadAndOverallAreaIsHandedOverOnMainThread`가 수정 전 OOM에서 수정 후 통과로 바뀌었다. 메인 Looper에서 `cached`와 `load`를 호출했을 때 메인 스레드 누적 할당량이 1,587,500바이트 미만인 것을 확인했다. 전체 수색 구역 콜백(`onOverallLoaded`)이 메인 Looper로 돌아오는 것도 확인했다.
6. **표시 동작, 순서, 변경 반영과 누락 행 전체 재조회 유지**: `unreadablePathRowMakesAllSearchPathsFetchedFromServer`, `reusedSearchPathsFollowAreaColorAndPathStatusChanges`, `searchPathResponseWithoutDistinctPathIdsIsNotCached`(잘린 JSON 사례 포함), `searchPathListIsFoundAmongOtherResponseFields`와 기존 표시 테스트 29개가 모두 통과했다. 메모리 테스트에서도 이전 상태와 새 상태에 482개 수색 경로가 모두 남는 것을 확인했다.
7. **정적 검사, 빌드, 전체 테스트 통과**: `cd android && ./gradlew ktlintCheck :app:assembleDebug test`가 종료 코드 0으로 통과했다. `git diff --check`에서도 문제가 없었다.

### 미확인 범위와 남은 위험

- 에뮬레이터, 실기기, 실서버에서는 실행하지 않았다.
- 테스트 JVM과 Android ART의 객체 표현과 GC 동작은 같지 않다. Robolectric JVM의 합성 데이터 통과가 Android ART의 실제 힙 사용량이나 정확한 실패 임계값과 같다고 보장하지 않는다.
- 실제 터치 입력과 마커 입력 ANR이 해소됐는지는 확인하지 않았다.
- 지도 라이브러리(MapLibre)에서 수색 경로 층을 그릴 때 쓰는 메모리와 메인 스레드 시간은 측정하지 않았다.
- 화면에 모든 수색 경로의 GeoJSON을 유지하므로, 수색 경로가 482개(15,875,000바이트)보다 훨씬 많이 쌓이는 경우에는 다시 OOM이 발생할 수 있다.

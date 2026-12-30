# Suri-Map Agent Rules

## 범위

저장소 전체 공통 규칙이다. 플랫폼별 세부 규칙은 가까운 `AGENTS.md`를 따른다: `backend/AGENTS.md`, `frontend/AGENTS.md`, `android/AGENTS.md`. 같은 주제에서 충돌하면 더 가까운 디렉터리의 `AGENTS.md`를 우선한다.

## 작업 판단 기준

- 현재 동작은 코드·SQL·설정과 실행 결과로 확인한다. 테스트도 어떤 동작을 실제로 검증하는지 읽는다.
- 구현할 동작은 사용자와 합의한 요구사항을 기준으로 정한다. 기존 코드가 곧 올바른 요구사항은 아니다.
- 코드·문서·요구사항이 다르면 현재 동작과 원하는 동작을 구분해 보고한다. 어느 한쪽에 자동으로 맞추지 않는다.
- 작업은 합의한 동작을 구현·검증하고 사용자 피드백으로 다음 범위를 정하는 순서로 진행한다. 문서에 적혔다는 이유로 구현 완료를 판단하지 않는다.

## 문서 사용

- 문서를 찾거나 새 문서의 위치를 정할 때는 `docs/index.md`에서 읽는 목적에 맞는 자료를 선택한다. 프로젝트 소개용 루트 README와 문서 목차는 분리한다.
- 제품 목적·핵심 기능·규칙은 `docs/prd.md`에서 확인한다. 과거 절·FR 번호를 대조할 때는 해당 문서의 원문 링크를 따른다.
- 구성 요소·데이터 흐름·배포 설정의 위치를 찾을 때 `docs/architecture.md`를 확인하고 연결된 코드·설정과 대조한다. 이 요약은 실제 서버의 배포·검증 완료 기록이 아니다.
- 구조의 선택 이유나 과거 ADR 번호를 찾을 때 `docs/adr/README.md`를 확인한다. 과거 계획은 각 문서의 상태와 원문 출처를 확인하고 현재 구현·작업 절차와 구분한다.
- 화면의 설계 이유·옛 수치·권한 가정·시안·실기기 QA를 찾을 때 `docs/screen-design/README.md`에서 해당 자료를 선택한다. 시안의 가짜 상태와 디버그 화면 표시를 실제 API·동기화·현장 사용성 검증으로 대신하지 않는다.
- 기능을 연결해 검증하거나 과거 시연 기록·도구·SC·경계 문서의 출처를 찾을 때 `docs/guides/feature-verification.md`를 확인한다. 확인 항목은 통과 기록이 아니며 옛 도구는 실행 환경·부작용부터 확인한다.
- 공용 테스트 입력·로더를 바꿀 때 `test-fixtures/README.md`를 확인하고 Backend·Android 소비 테스트를 함께 검증한다. JSON의 옛 Spec/Lane 표기는 현재 작업 소유권이 아니다.
- SSE·FCM의 재연결·실패 복구·사건 종료 처리를 바꿀 때는 `docs/features/event-delivery.md`에서 기존 요구와 현재 구현의 차이를 확인한다.
- 마커·사진의 재시도·삭제·수색 차수 충돌 처리를 바꿀 때는 `docs/features/marker-photo.md`에서 기존 요구와 현재 구현의 차이를 확인한다.
- 앱의 미전송 기록·중복 요청·사건 종료 후 정리를 바꿀 때는 `docs/features/offline-sync.md`에서 기존 요구와 현재 구현의 차이를 확인한다.
- 오프라인 패키지의 다운로드·준비 완료·갱신·파기를 바꿀 때는 `docs/features/offline-package.md`에서 기존 요구와 현재 구현의 차이를 확인한다.
- 수색 차수, 근무, 인수인계 메모, 수색 이력 요약을 바꿀 때는 `docs/features/handover.md`에서 기존 요구와 현재 구현, 테스트 입력의 차이를 확인한다.
- 사건 가져오기·배정·종료를 바꿀 때는 `docs/features/incident-lifecycle.md`에서 원천 시스템과의 역할 분담, 접근 범위, 종료 후 개인정보 제거의 기존 요구와 구현 차이를 확인한다.
- 로그인, 채널, 사건 접근, 업무폰 ID 확인, 통신 상태, FCM 토큰을 바꿀 때는 `docs/features/authentication.md`에서 인증 결합, 권한 검사, 암호화의 기존 요구와 구현 차이를 확인한다.
- 사건 데이터 파기·위치 조회 감사·운영 로그를 바꿀 때는 `docs/features/data-retention.md`에서 미전송 원본 보존, 실제 삭제 연결과 기록 실패 처리의 차이를 확인한다.
- 수색 구역의 도형·분할·담당 배정·완료 처리를 바꿀 때는 `docs/features/search-area.md`에서 실제 API에 연결된 검증과 기존 요구의 차이를 확인한다.
- GPS 수집·묶음 저장·경로 조회를 바꿀 때는 `docs/features/search-path.md`에서 측정 시각·수집 순서, 좌표 저장·도형 조립, 품질 검사의 요구와 구현 차이를 확인한다.
- 상황판 조회·갱신·종료 표시를 바꿀 때는 `docs/features/situation-board.md`에서 실제 재조회 흐름, 원본 추적 값, 빈 응답·개인정보 제거의 요구와 구현 차이를 확인한다.
- HTTP 요청·응답·오류는 임시 보존 중인 `docs/api/api-spec.md`를 Controller·소비자 코드와 대조한다. 이 문서를 바꾸거나 REST Docs로 전환할 때는 `docs/api/api-implementation-status.md`에서 소비 테스트·검증 한계·제거 조건을 확인한다.
- DB 변경 배경은 `docs/db-design/db-design-readable.md`를 Mapper·migration과 대조한다. 문서에만 있는 필요한 동작은 미구현 요구로 구분해 합의한다.
- 지속해서 필요한 기능 요구, 사용 이유, 미구현 요구는 `docs/features/` 같은 공유 문서에 남긴다. spec Issue는 구현이 끝나면 닫히는 작업 지시서이므로, 남길 요구는 구현 PR에서 공유 문서에 반영한다.
- 다음 세 조건을 모두 충족할 때만 `docs/problem-solving-records/`에 문제 해결 기록을 쓴다. 첫째, 증상만으로 원인이 보이지 않아 가설을 세운 뒤 재현하거나 대조해 원인을 좁혔다. 둘째, 대안 둘 이상 가운데 해결법을 골랐다. 다른 대안을 버린 이유와 감수한 것이 있다. 셋째, 같은 지표를 같은 조건에서 고치기 전후에 재서 수치로 확인했다. 파일 이름은 마지막 번호에 1을 더한 `<번호>-<slug>.md`다.
- 새 문제 해결 기록과 새 문서는 `docs/inbox/`에 먼저 쓴다. `wiki-ingest`가 위키에 이은 뒤 제자리로 옮긴다.
- 기능의 동작을 바꾸거나 새로 만들기 전에 `brain/wiki/`에서 그 기능의 설계 결정을 확인한다. 코드에 없는 이유(설계 결정, 버린 대안)나 여러 문서와 언어에 흩어진 연결을 찾을 때는 `brain/wiki/`를 먼저 본다. 위키 규칙은 `brain/wiki/AGENTS.md`에 있고, 변경 전 확인과 질문은 `brain-query`가 맡는다.
- 합의한 용어는 `GLOSSARY.md`에 남긴다. ADR은 되돌리기 어렵고, 배경 없이 이해하기 어려우며, 실제 대안을 비교해 선택한 결정에만 제안한다.
- 문서는 이름이 아니라 내용과 사용처를 보고 유지·축약·삭제를 정한다. 이동·삭제 전에는 테스트·빌드·스크립트의 실제 파일 참조를 확인하고, 필요한 요구·결정·검증 근거와 실행 입력을 보존한다. `docs` 아래의 JSON·fixture도 실행에 필요한 데이터일 수 있다.

## TODO 작성

`TODO.md`는 Git으로 공유하지 않는 로컬 작업 목록이다. 공유 문서에서 참조하지 않는다. TODO를 쓰거나 체크하기 전에 `docs/agents/todo.md`를 읽는다.

## 공통 원칙

- 기존 패턴과 명명 규칙을 우선한다. 과한 추상화보다 명확한 구현을 택한다.
- 동작은 메서드, 변수, 클래스, 테스트 이름으로 드러낸다. 코드에 없는 이유는 커밋 메시지와 PR에 쓴다.
  - `backend/src`의 Java, `android/app/src`의 Kotlin, `frontend/src`의 TypeScript(TS, TSX) 제품 코드에는 주석을 쓰지 않는다. 도구 지시 주석(`// eslint-disable...` 지시 한 줄, `/* @vite-ignore */`, `/// <reference ... />`)만 예외다.
  - 테스트 안에는 단계 표시 `// given`, `// when`, `// then`, `// when & then`만 쓴다. 표시 뒤에 설명을 붙이지 않는다.
  - 테스트에서 확인하는 내용은 Backend는 `@DisplayName`에 한글로, Frontend는 `test('...')` 문자열에, Android는 영어 메서드 이름에 쓴다. 여기에는 실제로 검증하는 내용만 쓴다.
- 커밋 메시지, PR, Issue와 Issue 댓글, 문서, 코드 주석, 작업 보고를 새로 쓰거나 고칠 때 가운뎃점(U+00B7)을 쓰지 않는다. 나열은 쉼표, `와/과`, `및`으로 쓴다. 고친 줄에 원래 있던 가운뎃점도 함께 바꾼다. 고치지 않는 줄은 그대로 둔다.
- 같은 글을 쓸 때 한국 개발자가 말로 하는 문장으로 쓴다. 번역투와 압축한 문장은 읽는 사람이 다시 풀어 읽어야 하기 때문이다. 고치지 않는 기존 문장은 그대로 둔다.
  - 행동하는 주어는 사람이나 역할(사용자, 작업자, 리뷰어)로 쓴다. 코드, 도구, 업무폰, 계정, 통신 상태처럼 사람이 아닌 것의 동작은 무생물 주어 대신 작업자가 한 일("좌표를 검증하도록 고쳤다")이나 상태, 사건("범위를 벗어난 좌표는 거절된다", "테스트가 통과했다")으로 쓴다.
  - 영어 표현을 옮기지 않는다. 예: "직접 조합하던"("손으로 조합하던"이 아니라), "테스트를 작성한다"("시험을 짠다"가 아니라).
  - 조사와 동사를 살려 풀어 쓴다. 예: "배정을 보내고 끝날 때까지 기다린다"("배정 전송 후 대기"가 아니라). 제목과 목록 항목은 "규칙 추가"처럼 명사로 끝내도 된다.
  - 한 문장에는 한 가지 내용만 쓴다. 조건과 그 결과, 원인과 결과는 한 문장에 써도 된다. 서로 다른 사실을 `-고`나 `-며`로 이어야 하면 문장을 나눈다.
  - 기능, 문서, 용어는 `GLOSSARY.md`에 합의한 이름을 줄이지 않고 그대로 쓴다. 같은 글에서 다시 나와도 줄이지 않는다. 기술 문서에서는 짧게 쓰는 것보다 같은 말을 일관되게 쓰는 것이 중요하기 때문이다. 예: "수색 이력 요약"("요약"이 아니라), "수색 경로 기능 정의 문서"("경로 기능 문서"가 아니라).
  - 작업 보고를 뺀 나머지 글은 한다체로 쓴다. 예: "검수를 통과해 닫는다"("닫습니다"가 아니라).
- 같은 글의 가독성은 추상화 레벨로 조절한다. 추상화 레벨은 피라미드에 비유한다. 위쪽이 추상이고 아래쪽이 구체다. 글의 핵심은 Essence라고 부른다.
  - 먼저 Essence만 남긴 높은 추상화 레벨로 써 본다. 다시 읽어 의미가 모호하면 한 단계씩 구체화한다.
  - 글에서는 구체적인 내용에서 Essence를 정제해 위로 올리는 일을 추상화라고 부른다.
- 문서·코드를 검토할 때 해당 영역의 이름도 확인한다. 정리 후보를 발견하면 `docs/refactoring/codebase-naming-candidates.md`의 등록 기준에 따라 별도 요청 없이 추가한다. 후보 등록과 실제 이름 변경은 구분한다.
- 자동 판단 금지 원칙을 지킨다. 확인 누락 확정, 다음 구역 추천, 위험도 판단 API/배치/UI 문구를 추가하지 않는다.
- Android는 현장 입력, Web은 지휘 상황판이다. 앱 전용 write와 웹 전용 command를 섞지 않는다.
- 사건은 사용자가 직접 생성하지 않는다. MVP 사건은 mock/seed import 결과를 소비한다.
- 사건 종료는 terminal이다. 사용자 재오픈 UI/API를 전제하지 않는다.
- 부하 테스트와 상황판 측정에 쓰는 코드(k6 스크립트, 브라우저 관찰기, 실행기, DB 대조)는 `infra/k6/` 아래에 둔다. `.scratch/`에서 시험한 코드도 계속 쓸 것이면 이곳으로 옮긴다.

## 에이전트 도구

- Herdr로 pane, 탭, 에이전트를 확인하거나 조작하기 전에 `herdr` 스킬을 불러 그 절차를 따른다.
- Aside로 브라우저를 쓰거나 Aside 메모리를 조회하기 전에 `aside-browser` 스킬을 불러 그 절차를 따른다.
- 작업 오케스트레이션을 운영할 때 `agents/orchestrator.md`를 따른다. 역할을 띄울 때는 `agents/`의 역할 파일을 넘긴다.
- `AGENTS.md`, `agents/`, 스킬처럼 에이전트가 읽는 문서를 고칠 때는 `/mattpocock-skills:writing-for-agents`를 불러 그 기준으로 쓴다.

## API 규칙

| 항목 | 규칙 |
|---|---|
| JSON API prefix | `/api` |
| Tileserver prefix | `/tiles` |
| URL 형식 | kebab-case, 기존 URL 변경은 소비자와 호환성 확인 |
| Channel header | `X-Client-Channel: APP`, `WEB`, 또는 서버 내부 호출용 `INTERNAL` |
| Idempotency | domain write, outbox replay, lifecycle write는 `Idempotency-Key` 필요 |
| Error body | 기본형 `{ "error": "incident_closed" }` |

## 자주 틀리는 용어

합의한 용어의 뜻은 `GLOSSARY.md`에서 확인한다. 공개 필드명은 아래 용어 정리를 이유로 임의 변경하지 않는다.

| 쓰지 않음 | 사용 |
|---|---|
| `Device` | `PolicePhone` |
| `TeamDevice`, `PatrolCarDevice` | `PolicePhone` + account/team/patrol car context |
| `MapBoundary`, `map_boundary` | `search_area.area_level = OVERALL` |
| `MapBoundaryQuery` | `SearchAreaQuery.overallOf` |
| `MissingPersonCache` | `missing_person` |
| `SearchSession` 남용 | 의미에 맞게 `SearchPath`, `OperationalPeriod`, `DutyShift` |
| `presigned upload URL` | `presigned URL for upload` 또는 `uploadUrl` |

## 변경 범위와 호환성

- 변경 범위는 합의한 작업과 실제 호출·데이터·소비자 관계로 판단한다. 범위를 넓혀야 하면 이유와 영향을 먼저 설명한다.
- 코드를 바꾸거나 지우기 전에 `brain-query`의 변경 전 확인으로 영향받는 파일을 찾고, 그 파일을 열어 실제 호출과 소비자를 확인한다. 지도의 영향 범위는 먼저 볼 파일 목록이고, 변경 범위의 근거는 확인한 코드다.
- API·이벤트·DB schema·fixture 변경은 Backend·Frontend·Android의 실제 사용처와 호환성을 확인하고 승인된 범위에서 구현·검증한다. 승인 없이 기존 식별자나 공개 필드명을 바꾸지 않는다.
- `CODEOWNERS`와 적용 중인 승인 절차를 준수한다. 소유권이 불명확하면 사용자에게 확인하며, 옛 Lane 문서로 현재 승인자를 추정하지 않는다.

## Persistence

- Backend persistence는 MyBatis 단일 기준이다. JPA, Hibernate, Spring Data JPA를 새로 도입하지 않는다.
- PostGIS geometry, idempotency, event dispatch, board query는 명시적 SQL과 mapper 경계로 다룬다.
- 이 방침을 바꾸려면 영향과 대안을 사용자와 먼저 합의한다.

## 검증과 보고

제품 코드 변경 시 아래 명령으로 해당 플랫폼을 직접 검증한다.

- Backend: `cd backend && ./gradlew spotlessCheck test`
- Frontend: `cd frontend && npm run format:check && npm run typecheck && npm run build`
- Android: `cd android && ./gradlew ktlintCheck :app:assembleDebug` (테스트를 추가하면 `./gradlew test`도 실행한다)

- 포맷이나 린트 검사에 걸리면 Backend에서는 `./gradlew spotlessApply`, Frontend에서는 `npm run format`, Android에서는 `./gradlew ktlintFormat`으로 고친다.
- Android Gradle 실행 JVM은 JDK 21(`android/gradle/gradle-daemon-jvm.properties`)이므로 JDK 21이 설치되어 있어야 한다. 기본 JDK가 25여도 된다. 앱의 Java compile target은 이와 별개로 17(`android/app/build.gradle.kts`)이다.

- 성능 비교와 목표 판정은 실서버 기준으로 한다. 로컬 비교는 실행 계획(EXPLAIN ANALYZE의 실제 병렬 실행 여부와 조인 방식)이 실서버와 같을 때만 근거로 쓴다. 실행 계획이 다르면 로컬에서 실서버와 같은 계획을 강제하거나 실서버에서 읽기 전용으로 잰다([문제 해결 기록 44](docs/problem-solving-records/44-board-point-runs-not-parallel-unused-times.md#fetch-size-10000-때문에-parallel-worker가-쓰이지-않던-원인)).
- 문서만 바꿨다면 diff·링크·실행 참조를 확인한다. 이를 제품 동작 검증으로 보고하지 않는다.
- 실행한 명령·결과와 미실행·건너뛴 항목을 구분한다. 완료 상태는 실제로 확인한 검증 결과에 맞춰 기록한다.
- 턴을 마칠 때 변경한 파일명, 핵심 변경, 검증 결과와 다음 작업을 보고한다.

## Git / Issue / PR

- Jira 발급·브랜치 생성·커밋·푸시·PR/MR 생성은 사용자 요청 범위에서만 수행한다. 일반 작업에 Jira나 Lane task를 필수로 요구하지 않는다.
- 브랜치는 git flow로 관리한다. `main`에는 배포한 버전을 둔다. `develop`에는 다음 배포에 들어갈 변경을 모은다. 기능 작업은 develop에서 `feature/<Issue 번호>-<영문 kebab-case 설명>`을 만든다. 티켓으로 나눈 작업은 spec Issue 번호를 쓴다. Issue 없이 리뷰만 받는 작은 일([오케스트레이터 절차](agents/orchestrator.md#리뷰만-받는-작은-일))은 `feature/<영문 kebab-case 설명>`을 쓴다. 문서나 에이전트 지침처럼 작은 변경은 develop에 직접 커밋해도 된다. 배포를 준비할 때는 develop에서 `release/<버전>`을 만들어 main과 develop에 병합한다. 운영 결함은 main에서 `hotfix/<버전>`을 만들어 고치고 main과 develop에 병합한다.
- feature 브랜치는 develop으로 PR을 열어 합친다. 병합은 사용자 승인을 받은 뒤 `gh pr merge <번호> --merge`(merge commit)로 한다. squash와 rebase는 Issue 댓글과 기록에 적은 커밋 번호를 develop에서 지우므로 쓰지 않는다.
- develop에 푸시하거나 PR을 병합하면 Jenkins 빌드로 바로 실서버에 배포된다. 데이터를 바꾸는 migration이 든 변경은 병합하기 전에 쓰기 중단, 백업, 검증, 복구 범위를 사용자와 합의한다([Jenkins CI 실행 안내](infra/ci/README.md#자동-배포와-기동-확인)).
- 커밋 형식은 `[Area] type[(scope)]: 한글 요약`이다. 직접 영향받는 runtime/infra area가 없으면 area를 생략한다. 관련 Issue를 연결할 때만 실제 Issue 번호(예: `#23`)를 덧붙인다.
- 커밋 메시지, PR과 Issue의 제목과 본문, Issue 댓글을 쓰거나 리뷰할 때 [커밋, PR, Issue 글쓰기 기준](docs/agents/commit-issue-pr-writing.md)을 읽고 따른다.
- area는 `BE`, `FE`, `Android`, `Infra` 중 실제 영향받는 것만 이 순서로 `/`로 연결한다. 공통 문서·에이전트 지침에 `Infra`를 대신 붙이거나 별도 `Docs`·`Spec`·`Contract` tag를 만들지 않는다.
- type은 `feat`, `fix`, `refactor`, `style`, `test`, `docs`, `chore`, `ci`, `build`를 사용한다. scope는 제품 도메인·모듈이 분명할 때만 쓰고 area를 반복하지 않는다.
- 커밋 형식, 바뀐 경로에 필요한 area, fix 커밋의 `Fixes:` 줄, 커밋 메시지, `.md` 파일에 추가한 줄과 코드에 추가한 주석의 가운뎃점, 기능 정의 문서에 추가한 미배포 표시, Java, Kotlin, TypeScript 제품 코드에 추가한 주석, 스테이징한 Java, Kotlin, Frontend 파일의 포맷은 커밋할 때 `.githooks/`의 훅으로 검사된다. Claude Code에서 제품 코드를 커밋하면 `show-me-the-diff` 스킬로 만든 artifact가 있는지, 만든 뒤에 코드가 바뀌지 않았는지도 검사된다. 병합, 충돌 없는 revert와 cherry-pick, rebase로 생긴 커밋은 이 검사를 거치지 않으므로, revert와 cherry-pick은 `--no-commit`으로 스테이징한 뒤 `git commit`으로 커밋한다. 클론마다 `git config core.hooksPath .githooks`로 켜고, 훅을 고치면 `sh .githooks/test.sh`로 확인한다. 같은 설정으로 커밋, pull, 브랜치 전환, rebase 뒤 코드 지도(`brain/code-map/`)가 백그라운드에서 다시 만들어진다.
- PR 제목도 같은 형식을 사용한다. 본문에는 변경 이유·내용, 호환성 영향, 검증 결과와 미확인 사항을 적고, 관련 Issue가 있으면 연결한다.

## Agent skills

### Issue tracker

spec과 티켓은 모두 GitHub Issue(`sonic8-8/suri-map`)로 둔다. 공개 저장소이므로 Issue 만들기, 본문과 댓글 쓰기, 닫기, 라벨 변경은 내용을 사용자에게 보여 주고 승인받은 뒤 한다. Issue를 읽거나 쓰기 전에 `docs/agents/issue-tracker.md`를 읽는다.

### Triage labels

Matt 스킬의 상태 라벨 5개와 기존 `Bug`, `enhancement` 라벨을 쓴다. `docs/agents/triage-labels.md` 참고.

### Domain docs

단일 컨텍스트(루트 `GLOSSARY.md`, `docs/adr/`)다. `docs/agents/domain.md` 참고.

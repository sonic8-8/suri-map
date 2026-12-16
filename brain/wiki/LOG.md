## [2026-12-10] ingest | docs/prd.md
- 고친 페이지: wiki/domains/사건, wiki/domains/수색-경로, wiki/domains/수색-구역, wiki/domains/인수인계, wiki/patterns/오프라인-동기화
- 남긴 일: GLOSSARY.md에 "사건", "수색 경로", "오프라인 동기화" 표제어 추가(정의는 사용자 확인, 2026-12-10. suri-map으로 옮길 때 반영). PRD 1, 2절(대상 사용자, 문제)은 아직 가리키는 페이지가 없다
- 다음에 볼 것: 기능 문서(docs/features/)를 ingest하며 도메인 페이지에 코드 입구와 설계 결정을 더한다
## [2026-12-11] lint | 전체
- 고친 페이지: 모든 페이지의 `sources`를 `checked: f46b3fb8…`로 바꿈(옛 해시가 모두 이 커밋의 원본과 같음). wiki/domains/사건(클래스 ID를 closeIncident 메서드로, requireOpen 더함), wiki/domains/수색-경로(startNewPath, SearchPathLocationRecorder.start 더함), wiki/domains/수색-구역(patchPersistent 더함), wiki/patterns/오프라인-동기화(flushPending 더함, 기록 시각 결정에 지키는 메서드가 없다고 적음). 규칙이 "입구만"에서 "결정을 지키는 메서드와 입구, 메서드 ID까지"로 바뀌었다
- 남긴 일: 기록 시각과 수신 시각을 나누는 결정은 한곳에서 지키는 메서드가 없다. 확인하고 닫은 것: 코드 지도가 Kotlin `access$` 중계 메서드의 클래스 줄을 원래 메서드 범위에 합치던 것을 고쳤다(276개 범위가 좁아짐, persistAck 246-498 → 483-498). purgeIncidentLocalSync는 ACKED, PURGED 요청의 로컬 초안만 지우고 나머지는 WAITING_FOR_SYNC로 남겨, "서버 반영 확인 전에 지우지 않는다"와 맞는다(OutboxDao.findPurgeAccountingRowsByIncidentId)
- 다음에 볼 것: 없음
## [2026-12-16] ingest | docs/architecture.md
- 고친 페이지: brain/wiki/patterns/오프라인-동기화(규칙을 적은 원본에 architecture의 "경로 기록부터 상황판 표시까지"를 더함)
- 남긴 일: 구성 요소와 호출 순서는 코드 지도로 찾으므로 페이지를 만들지 않았다. 앱은 현장 입력, 웹은 지휘 상황판을 맡는 이유는 docs/features/authentication.md ingest 때 쓴다. FCM을 공통 SSE 작업과 따로 보내는 이유는 docs/features/event-delivery.md ingest 때 쓴다. 배포, 운영 계획, 과거 설계는 결정이나 이유가 아니어서 옮기지 않았다
- 남긴 일(docs): architecture.md의 "확인이 남은 운영 계획"과 "과거 설계와 출처" 절은 시스템 구조가 아니므로 나중에 다른 문서로 옮긴다(사용자 결정, 2026-12-16)
- 다음에 볼 것: docs/features/ 문서
## [2026-12-16] ingest | docs/features/authentication.md
- 고친 페이지: brain/wiki/domains/업무폰(새 페이지, ADR-0037과 ADR-0039를 함께 이음), brain/wiki/domains/채널(새 페이지, 앱과 웹의 역할 분담 이유는 사용자 확인). GLOSSARY.md에 "채널" 항목을 더함
- 남긴 일: HTTPS 프록시 대목과 인증 서버 장애의 401, 503 구분은 문제 해결 기록 25, 32를 ingest할 때 교훈으로 쓴다. 로그아웃 순서, heartbeat 주기, ID token 검증, Keycloak 설정, 확인하지 않은 것은 구현과 검증 기록이라 원본에 둔다. ADR-0039의 "MDM 전제로 생략한 보안 조건"과 "결과" 절은 이번에 페이지로 옮기지 않았다
- 다음에 볼 것: docs/features/incident-lifecycle.md
## [2026-12-16] ingest | docs/features/event-delivery.md
- 고친 페이지: brain/wiki/domains/채널(웹은 SSE, 앱은 FCM으로 받는 이유와 FCM 재시도의 열린 질문), brain/wiki/domains/사건(처리 중인 저장을 끝낸 뒤 종료를 확정하는 이유)
- 남긴 일: FCM을 다시 보내지 않는 이유는 사용자도 모르고, 수리맵 개발 pane의 에이전트도 대화, 커밋, Issue, 문서에서 찾지 못해 열린 질문으로 남겼다. 알림 목록과 확인 상태 합의는 이유가 원본의 같은 줄에 있어 페이지를 만들지 않았다. SSE 재연결과 비차단 쓰기 이력은 구현과 검증 기록이라 원본에 둔다
- 남긴 일(ingest 스킬): incident-lifecycle, handover, search-area, search-path, data-retention은 PRD ingest 때 규칙 하나씩만 링크됐다. 스킬은 링크가 있으면 들인 원본으로 보지만, LOG에 ingest 절이 없으므로 차례대로 다룬다
- 다음에 볼 것: docs/features/incident-lifecycle.md
## [2026-12-16] ingest | docs/features/incident-lifecycle.md
- 고친 페이지: brain/wiki/domains/사건(112에서 가져오는 이유, 가져올 수 있는 지휘관과 그 이유는 사용자 채택)
- 남긴 일: 웹훅 자동 가져오기, 배정 추가 전용 처리, 조회 범위, 알림 수신자의 차이는 기존 요구와 현재 구현의 차이 기록이라 원본에 둔다
- 다음에 볼 것: docs/features/handover.md
## [2026-12-16] ingest | docs/features/handover.md
- 고친 페이지: brain/wiki/domains/인수인계를 brain/wiki/domains/수색-이력-요약으로 이름을 바꿈(내용이 GLOSSARY의 "수색 이력 요약"이고, GLOSSARY의 "인수인계"는 팀 사이에 수색을 넘기는 기록이다). 같은 페이지에 차수를 바꿔도 기록을 옮기지 않는 이유와 미전송 기록을 다 보낸 뒤 근무를 끝내는 이유(사용자 채택과 사용자 확인)를 더함. brain/wiki/domains/업무폰에 근무도 계정으로 기록한다는 것을 더함
- 남긴 일: 메모 대상 확인, 타임라인 행위자, 늦은 기록의 요약 재생성 연결, 요약 상태 구분은 기존 요구와 현재 구현의 차이 기록이라 원본에 둔다
- 다음에 볼 것: docs/features/search-area.md
## [2026-12-16] ingest | docs/features/search-area.md
- 고친 페이지: brain/wiki/domains/수색-구역(관서와 팀에 배정하는 이유, ADR-0038을 함께 이음. 결정이 아직 코드에 없다는 것도 적음)
- 남긴 일: 도형 검증, 분할, 경계 알림의 사건 권한 누락, 멱등성은 기존 요구와 현재 구현의 차이 기록이라 원본에 둔다. ADR-0038의 팀 인수인계(대기, 받음, 삭제됨)는 GLOSSARY "인수인계"의 정의와 같고 아직 코드에 없다. 페이지는 구현할 때 만든다
- 다음에 볼 것: docs/features/search-path.md
## [2026-12-16] ingest | docs/features/search-path.md
- 고친 페이지: brain/wiki/domains/수색-경로(같은 이동 유형의 구간을 이어 붙이는 이유. 이유는 GitHub Issue #33 제목에서 확인)
- 남긴 일: 좌표 저장 방식 변경(문제 해결 기록 16), 측정 시각과 순서 검사(문제 해결 기록 12), 수집과 전송 주기(문제 해결 기록 5, 8), 조회 시간 초과와 객체 생성 비용은 문제 해결 기록을 ingest할 때 교훈으로 쓴다
- 다음에 볼 것: docs/features/marker-photo.md
## [2026-12-16] ingest | docs/features/marker-photo.md
- 고친 페이지: brain/wiki/domains/업무폰(마커와 마커 알림도 업무폰이 아니라 계정으로 다룬다는 것과 수정 버튼 조건)
- 남긴 일: 사진을 저장소에 먼저 올리고 마커 요청에는 사진 ID만 넣는 이유는 모른다. 사용자와 상의 없이 에이전트가 구현한 것 같다(사용자 확인, 2026-12-16). GLOSSARY에 "마커" 표제어가 없어 마커 페이지는 만들지 않았다. 마커 관련 원본이 더 모이면 이 질문을 그 페이지의 열린 질문으로 옮긴다. 마커 삭제 뒤의 사진과 op_mismatch 처리는 원본이 확인할 범위로 남긴 항목이라 원본에 둔다
- 다음에 볼 것: docs/features/situation-board.md
## [2026-12-16] ingest | docs/features/situation-board.md
- 고친 페이지: brain/wiki/domains/수색-경로(상황판이 경로를 변경분으로 받는 이유, 에이전트 가설을 사용자가 채택)
- 남긴 일: 재조회 합치기, 재시도 간격과 대상, 숨긴 탭, 오프라인 판정, 요청 시간 제한, 장애 안내 같은 합의는 이유가 원본의 같은 문장에 있어 페이지를 만들지 않았다. 경로 조회 측정과 배포 이력은 문제 해결 기록을 ingest할 때 교훈으로 쓴다
- 다음에 볼 것: docs/features/offline-sync.md
## [2026-12-16] ingest | docs/features/offline-sync.md
- 고친 페이지: 없음. 이 문서의 결정은 이미 brain/wiki/patterns/오프라인-동기화(서버 반영 확인 뒤 정리, 기록 시각과 수신 시각)와 brain/wiki/domains/업무폰(작성 계정의 토큰으로 전송)이 가리킨다
- 남긴 일: 재전송 순서와 의존 관계, 응답 복구 등록, 종료 후 마지막 전송, 진단 API는 기존 요구와 현재 구현의 차이 기록이라 원본에 둔다
- 다음에 볼 것: docs/features/offline-package.md
## [2026-12-16] ingest | docs/features/offline-package.md
- 고친 페이지: brain/wiki/domains/오프라인-패키지(새 페이지). GLOSSARY.md에 "오프라인 패키지" 항목을 더함. 지휘관이 상태를 보지 않는 이유와 설치 상태를 업무폰마다 남기는 이유는 GitHub Issue #55 본문에서 확인
- 남긴 일: 실패 항목 재시도, 준비 표시와 서버 ACK의 구분, 만료 검사, 거절 순서, 단말 파기 범위는 기존 요구와 현재 구현의 차이 기록이라 원본에 둔다. 사건 진입 전 준비 보장은 별도 spec으로 남아 있다
- 다음에 볼 것: docs/features/data-retention.md
## [2026-12-16] ingest | docs/features/data-retention.md
- 고친 페이지: brain/wiki/domains/수색-경로(누가 봤는지 기록하지 못하면 위치를 보여 주지 않는 이유, 에이전트 가설을 사용자가 채택)
- 남긴 일: 파기 Handler와 조율자의 운영 연결 누락, 보관 기한, 데이터별 수명, 운영 로그 미연결은 원본이 확인하거나 정할 항목으로 남긴 것이라 원본에 둔다
- 다음에 볼 것: docs/adr/ (기능 문서 11개를 마쳤다)
## [2026-12-16] ingest | docs/adr/ (아직 연결되지 않은 6개)
- 고친 페이지: brain/wiki/patterns/오프라인-동기화(ADR-0036, 앱이 UUID를 먼저 발급하는 이유), brain/wiki/domains/수색-구역(ADR-0027, 미확인 구역 자동 표시를 버린 이유), brain/wiki/domains/오프라인-패키지(ADR-0004, 타일을 자체 서버에서 받는 이유)
- 남긴 일: ADR-0002(PostGIS), ADR-0014(React SPA), ADR-0033(MyBatis)은 기술 선택 하나와 그 이유가 ADR 안에 다 있어 페이지를 만들지 않았다. 나머지 ADR 9개는 기능 문서를 ingest할 때 페이지에 이었다
- 다음에 볼 것: docs/problem-solving-records/ (44개)

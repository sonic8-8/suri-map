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

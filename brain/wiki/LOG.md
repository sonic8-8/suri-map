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
- 다음에 볼 것: docs/features/ 문서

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
## [2026-12-16] ingest | docs/problem-solving-records/ (44개)
- 새 페이지: brain/wiki/lessons/ 11개(SSE-연결-격리, SSE-연결-등록과-해제, 확정-순번, 인증-검증-장애-구분, 상황판-경로-조회의-DB-왕복, 자원을-쥔-채-기다리지-않기, 진행-중인-수색-유지, 인증이-끝나도-현장-상태는-남긴다, 시각-역행, 프록시-단계마다-대조, Jenkins가-실제로-돌린-검사). lessons/ 파일 이름은 GLOSSARY 규칙에서 뺐다(사용자 결정, 2026-12-16). AGENTS.md와 wiki-ingest 스킬에 반영
- 고친 페이지: domains/수색-경로(좌표를 행으로 저장하는 이유, 상태 변경도 행 잠금을 거치는 이유, 처음 열 때의 이력 조회를 2026-10-16 변경에 맞춤, 기록 36, 38, 40 연결), domains/업무폰(기록 2, 6), patterns/오프라인-동기화(기록 7), domains/사건(열린 질문: 기록 30의 남은 간격), domains/채널(열린 질문: 경계 알림과 종료 알림의 FCM 실패 기록)
- 방법: 기록을 다섯 묶음으로 나눠 서브에이전트가 읽고, 이유가 없는 선택 22개를 개발을 이어 온 에이전트(수리맵 pane)에게 물었다. 그 에이전트는 2026-06 이전 코드(Jira 번호 커밋)를 사용자가 임시 구현으로 본다고 답했다. 그래서 기록 7의 5분 기준과 기록 27의 REQUIRES_NEW는 설계 의도의 근거로 쓰지 않았다
- 남긴 일: 기록 1, 17, 34, 41은 원본이 하나이고 들은 이유가 없어 페이지를 만들지 않았다. 기록 4의 규칙은 backend/AGENTS.md의 테스트 기준과 패키지 설계 원칙에 있다. 기록 37, 39는 배포 단계의 일회성 복구다
- docs에 고칠 것(제안): 기록 37 체크리스트가 미완료로 남았지만 743827cd와 db32c603에서 고쳐졌다. docs/features/offline-sync.md는 작성자 보존을 기록 6에 맡기지만 결론은 ADR-0039에 있다. 기록 18의 FAILED 재시도 서술이 event-delivery.md와 다르다. 기록 21은 SseEmitter 유지를 적었지만 지금 코드는 Servlet에 직접 쓴다. 기록 5에 변경과 검증 절이 없다
- 코드에 남은 것(제안): 인수인계 타임라인과 수색 차수 비교가 아직 경로 전체를 읽은 뒤 Java에서 거른다(기록 1의 규칙 밖). 쓰지 않는 recordCommittedWithoutResponse에 synchronized가 남았다. application.yml에 옛 허용 출처 k14c106이 남았다. before-build 이미지 태그를 정리하는 정책이 없다
- 다음에 볼 것: wiki-ingest 스킬은 이제 LOG에 그 원본 경로의 ingest 절이 있을 때만 들인 것으로 본다. 링크만 걸린 것은 들인 것이 아니다(사용자 결정, 2026-12-16). 이 기준으로는 기능 문서 ingest 때 링크만 걸린 ADR 9개(0003, 0005, 0012, 0022, 0029, 0030, 0037, 0038, 0039)는 아직 하나씩 살펴보지 않은 원본이라 다음에 하나씩 ingest한다. 위의 ADR 6개와 문제 해결 기록 44개는 하나씩 읽었지만 폴더 절 하나로 적었다. 이 50개는 들인 것으로 보고 다시 ingest하지 않는다
## [2026-12-16] ingest | docs/adr/0003-offline-recording-and-sync.md
- 고친 페이지 없음. Room 저장, 재전송, 멱등 키의 선택은 patterns/오프라인-동기화의 버린 대안에 이미 있다
## [2026-12-16] ingest | docs/adr/0005-sse-web-fcm-android.md
- 고친 페이지 없음. 웹 SSE, 앱 FCM의 선택은 domains/채널에 이미 있다. ADR-0035의 SseEmitter 선택은 문제 해결 기록 29 뒤로 Servlet 비차단 쓰기로 바뀌었고 lessons/SSE-연결-격리에 있다
## [2026-12-16] ingest | docs/adr/0012-recorded-and-received-time.md
- 고친 페이지: lessons/시각-역행(단말 시각 오차가 설계 전제였다는 연결). 기록 시각과 수신 시각을 나누는 결정은 patterns/오프라인-동기화에 이미 있다
## [2026-12-16] ingest | docs/adr/0022-terminal-incident-lifecycle.md
- 고친 페이지 없음. 종료를 되돌리지 않는 결정과 이유는 domains/사건에 이미 있다
## [2026-12-16] ingest | docs/adr/0029-operational-period-history.md
- 고친 페이지 없음. 차수로 기록을 묶고 옮기지 않는 결정은 domains/수색-이력-요약에 이미 있다
## [2026-12-16] ingest | docs/adr/0030-external-incident-source.md
- 고친 페이지 없음. 사건과 배정을 외부에서 가져오는 결정은 domains/사건에 이미 있다
## [2026-12-16] ingest | docs/adr/0037-police-phone-authentication-at-infrastructure.md
- 고친 페이지: domains/업무폰(사건 권한은 계정으로 확인하고, MDM이 없는 동안의 한계를 받아들였다. 공통 사건 권한 확인이 계정에 배정이 있는지만 보는 결함을 코드에서 확인해 적었다)
## [2026-12-16] ingest | docs/adr/0038-search-area-assigned-to-team.md
- 새 페이지: domains/인수인계(팀 단위로 남기고 받는 이유, 받을 때 담당이 바뀌는 이유, 받기 요청의 전송 순서). 아직 코드에 없고 Issue #62가 열려 있다. 앱의 사건 접근을 참여 팀과 지휘관 지정으로 판단하는 것, 기록에 작성 시점의 관서와 팀을 저장하는 것은 원본에 둔다
## [2026-12-16] ingest | docs/adr/0039-logged-out-records-sent-with-offline-token.md
- 고친 페이지: domains/업무폰(offline token을 교체, 암호화, 기간 제한 없이 두는 이유, 최종 실패한 기록이 남으면 철회하지 않는 이유)
- 다음에 볼 것: 링크만 걸렸던 ADR 9개를 하나씩 살펴봐 백로그를 마쳤다. 앞으로 ingest는 새로 만든 원본을 하나씩 다룬다

## [2026-12-16] lint | 고친 docs에 맞춘 대조
- 고친 페이지: 없음. 문제 해결 기록 ingest에서 남긴 docs 수정 다섯 곳(63bb21b5)과 architecture.md의 운영 계획, 과거 설계 절 옮기기(6d31aec1)를 마쳤다. 이 원본을 링크한 페이지 일곱 개와 대조해 어긋나는 문장이 없어 checked만 올렸다(1c69b69a와 이 절의 커밋)
- 남긴 일: 문제 해결 기록 ingest 절의 "코드에 남은 것"은 위키나 docs가 아니라 코드 변경이라 이 위키 작업에서 다루지 않는다. suri-map 개발 세션에서 다룬다(사용자 결정, 2026-12-16)
- 다음에 볼 것: 없음

## [2026-12-17] lint | 2026-12-16 lint 이후, develop 병합(#66~#71)
- 고친 페이지: brain/wiki/domains/업무폰(#67 업무폰 ID를 보는 곳을 다섯 곳으로 좁힘, #69 남의 미전송 기록을 감추는 결정 더함, 겹친 코드 줄 지움), brain/wiki/domains/오프라인-패키지(#70 사건에 들어가기 전에 타일을 모두 받는 결정, 관계, 설치 상태 보고 열린 질문), brain/wiki/domains/채널(#71 수색 차수 전환 FCM), brain/wiki/domains/수색-이력-요약(#71 서버가 근무와 수색 경로를 끝내는 결정과 이유, 요약이 빠지는 열린 질문), brain/wiki/domains/수색-경로(#71 이전 수색 경로를 끝내는 결정, 관계), brain/wiki/domains/인수인계(대기 인수인계 열린 질문), brain/wiki/patterns/오프라인-동기화(늦게 도착한 기록, 옛 멱등 기록 거절, 코드 줄), brain/wiki/domains/수색-구역(assignPersistent 코드 줄)
- 방법: 페이지 12개를 원인별 세 묶음으로 나눠 서브에이전트가 대조했고, 원본에 이유가 없는 다섯 가지를 개발을 이어 온 에이전트(수리맵 pane)에게 물었다. 그 에이전트는 Issue #68, #70, #71 본문과 인터뷰 실행 로그(.scratch/police-phone-adr/runs/20261119-1/log.md, runs/20261202-1/log.md)에서 사용자 결정을 찾았다. 대기 인수인계는 정한 기록이 없었다
- 남긴 일: 수색-경로는 원본끼리 어긋난 곳이 남아 checked를 올리지 않았다. api-spec.md의 수색 경로 쓰기 세 API가 쓰이지 않는 `@RequireCurrentOp`를 Guard로 적고 종료 전이를 #71 전 규칙으로 적는다. search-path.md 8행은 시작 때 현재 수색 차수만 받는다고 적는다. prd.md 44행은 아직 업무폰별 수색 경로라 적고 adr/README.md의 ADR-0025 요약은 아직 재검토라 적는다. event-delivery.md와 architecture.md의 FCM 목록에 수색 구역 경계와 수색 차수 전환이 빠졌다
- 코드에 남은 것(제안, 개발 세션에서 다룸): 수색 차수 전환으로 서버가 끝낸 근무의 수색 이력 요약과 늦게 도착한 기록으로 다시 만드는 요약이 없다(#71이 범위에서 뺌, 후속 없음). 새 수색 차수가 열릴 때 대기 인수인계를 어떻게 할지 정하지 않았다
- 다음에 볼 것: 위 docs 수정은 81b0bcac에서 고쳤고, 그 원본을 링크한 페이지 여덟 개를 대조해 checked를 올렸다

## [2026-12-17] ingest | docs/research/sar-operational-period-carryover-research.md
- 고친 페이지: brain/wiki/domains/인수인계(목적, 같은 팀 안 교대의 받기, 새 수색 차수의 구역과 배정 이어받기, 배정 후보의 참여 팀을 설계 결정으로 더하고 열린 질문을 지움), brain/wiki/domains/수색-이력-요약(전환으로 끝난 근무의 수색 이력 요약과 앱에서 이전 수색 차수의 수색 이력 요약 보이기를 설계 결정으로 옮김. 늦게 도착한 기록 부분은 답을 받지 않아 열린 질문으로 남김), brain/wiki/domains/오프라인-패키지(설치 상태 보고를 없애는 결정으로 옮김)
- 방법: 세컨드 브레인 세션을 쓰지 않고 개발 세션이 직접 고쳤다(사용자 결정, 2026-12-17). 열린 질문 세 개를 사용자에게 묻고, 답을 GLOSSARY, ADR-0038, docs/features/handover.md, docs/features/offline-package.md에 먼저 적은 뒤 페이지에서 링크했다. 조사 문서는 docs/inbox/를 거쳐 docs/research/로 옮겼다
- 남긴 일: 세 결정의 구현은 Issue로 나눈다(전환으로 끝난 근무의 수색 이력 요약과 앱의 이전 수색 차수 수색 이력 요약, 설치 상태 보고 없애기, 새 수색 차수의 구역과 배정 이어받기). 팀 인수인계 자체는 #62에서 다룬다
- 다음에 볼 것: 없음

## [2026-12-19] lint | 2026-12-17 lint 이후, develop 병합(#80~#82, #100)
- 고친 페이지: 수색 구역(#81 이후 남은 완료 처리와 상태 변경 PATCH 설명과 코드 줄 수정, SAR 조사 문서를 근거로 완료 상태를 없앤 이유 추가, SAR 사례와 수리맵 결정 구분), 오프라인 패키지(#82에서 지운 코드 줄 3개 정리, 설치 상태를 업무폰 로컬에만 남긴다는 결정으로 수정, 실제 메서드 코드 연결, 채널과의 관계 추가), 업무폰(업무폰 ID가 필요한 요청 목록에서 지운 설치 보고 제외, 실제 메서드 코드 연결), 수색 경로(좌표 묶음 저장 조건을 "10초 초과"에서 "10초 이상"으로 수정, 실제 메서드 코드 연결), 수색 이력 요약(근무 종료를 요청할 때 앞선 기록을 기다리는 조건을 ACKED, FAILED_FINAL, PURGED 중 하나로 수정, 최종 수색 이력 요약 생성 요구 미구현 표시, 실제 메서드 코드 연결), 인수인계(근무 종료를 요청할 때 앞선 기록을 기다리는 조건과 최종 수색 이력 요약 미구현 반영, 팀 단위 인수인계에 지키는 코드 없음 표시, 실제 메서드 코드 연결, 업무폰과의 관계 추가), 확정 순번(원본에서 확인된 문장의 에이전트 가설 표시를 원본 링크로 변경), 채널(웹의 이동 유형 보정 요구 제거 결정 추가, 실제 메서드 코드 연결), 사건(사건 종료 전에 처리 중인 저장을 기다리는 결정에 지키는 코드 없음 표시, 실제 메서드 코드 연결), 오프라인 동기화(실제 메서드 코드 연결), 진행 중인 수색 유지(실제 메서드 코드 연결)
- 방법: 2026-12-17 lint(기준 커밋 65bb059f) 이후 위키 페이지 18개를 점검했다. 기계 점검(brain/wiki/check.py)에서는 #82에서 지운 코드가 오프라인 패키지 페이지에 남아 있어 처음에 Error 3개가 나왔다. 지운 코드 줄을 정리한 뒤 Error 0을 확인했다. 의미 점검은 Codex로 진행해 고칠 후보 26개를 추렸다. 이 가운데 사용자가 고른 항목을 위키에 반영했다. 채널 페이지와 제품 요구사항 문서가 이동 유형 보정 요구로 어긋난 점은 사용자와 확인해 공유 문서 5개와 에이전트 지침을 2f29dba0에서 먼저 고쳤다. 리뷰어가 세 번 검토했다.
- 남긴 일:
  - 다음 lint로 넘긴 열린 질문 Q1~Q4: 사건 종료와 이벤트 전송 사이의 틈(Q1), 늦게 도착한 기록의 수색 이력 요약 재생성(Q2), FCM을 다시 보내지 않는 이유(Q3), FCM 실패 결과를 기록하지 않는 이유(Q4)를 다시 확인한다.
  - 다음 lint로 넘긴 에이전트 가설 정리 Q5: 옛 멱등 기록의 재전송 결과를 코드 근거로 바꿀지 확인한다.
  - 다음 lint로 넘긴 에이전트 가설 정리 Q6: SSE 연결 종료의 모든 경로에서 등록을 해제한다는 표현을 확인한다.
  - 다음 lint로 넘긴 에이전트 가설 정리 Q8: 탭 이동, 앱 재실행, 화면 꺼짐을 수색 상태의 수명 문제로 묶는 해석을 확인한다.
  - 다음 lint로 넘긴 위키 리뷰 선택 제안 7건(1회차 R1-2~R1-7 6건, 2회차 R2-2 1건): 근거 표시를 원본 링크로 바꾸기, 오프라인 패키지 description 보강, 채널 페이지의 이동 유형 문장 자리와 링크 조정 등이다.
  - 개발 세션에서 다룰 문서 문장 다듬기 3건(2회차 R2-3~R2-5): 수색 경로 기능 정의 문서 66행의 겹침, 제품 요구사항 문서 46행, 권한 매트릭스 27행의 문장을 다듬는다. 1회차와 2회차에서 넘긴 선택 제안은 위키 7건과 문서 3건을 합쳐 모두 10건이다.
  - 3회차 리뷰의 커밋 메시지 선택 제안은 반영하지 않았다.
- 코드에 남은 것(제안, 개발 세션에서 다룸): 웹의 이동 유형 보정 요구는 없앴지만 `PATCH /api/search-path-segments/{searchPathSegmentId}` API와 Frontend 호출 함수가 코드에 남아 있다. 제품 화면에서 부르는 곳은 없다. 쓰이지 않는 이동 유형 보정 API와 Frontend 호출 함수의 제거는 별도 작업으로 남겼다. 모든 기록이 서버에 반영된 뒤 최종 수색 이력 요약을 만드는 동작, 사건 종료 전에 처리 중인 저장을 기다리는 동작, 팀 단위 인수인계는 아직 코드에 구현되지 않았다.
- 다음에 볼 것: 공유 문서 5개와 에이전트 지침의 이동 유형 보정 요구는 2f29dba0에서 먼저 고쳤다. 이번 위키 페이지 11개의 checked 기준 커밋은 2f29dba0로 올렸다. 다음 lint에서는 위에서 남긴 열린 질문 Q1~Q4, 에이전트 가설 Q5, Q6, Q8, 위키 리뷰 선택 제안 7건을 다시 살핀다. 2회차의 문서 문장 다듬기 3건(R2-3~R2-5)은 개발 세션에서 다룬다.

## [2026-12-22] lint | 2026-12-19 lint 이후, develop 병합(#75, #79, #104, #110, #111)
- 고친 페이지: 사건(#110 사건 종료 시 근무와 수색 경로 함께 종료, 수색 경로와 연결), 수색 경로(#110 근무와 수색 경로 결합, #104 이동 유형 보정 API 제거, 첫 표시 31초와 전체 이력 12분 구분), 수색 이력 요약(사건 종료로 끝난 근무 제외 결정 반영), 업무폰(#110 다른 사건에서 근무 중이면 근무 시작을 거절하는 조건과 근무 중일 때만 마커를 수정하는 조건 반영), 오프라인 패키지(persistProgress 코드 ID 갱신, #75 다운로드 완료 기준 보강, 사건 진입 시 근무 시작 오류 수정, 오프라인 동기화와 연결), 인수인계(#110 근무 결합과 근무 중 인수인계 메모 작성 조건 반영), 채널(수색 경로와 연결), 오프라인 동기화(#110 근무 시작과 종료의 선행 처리 및 재전송 결함 수정, 옛 멱등 기록 가설 코드 근거로 확정), 진행 중인 수색 유지(다른 사건 화면 진입 시 위치 수집 중단 한계, 세 문제 해결 기록 묶음 가설 사용자 채택)
- 방법:
  - 기계 점검(brain/wiki/check.py)에서 확인된 Error 1건(persistProgress 코드 ID 불일치, Warning 18건)을 수정해 Error 0을 확인했다.
  - 의미 점검은 Claude 작업자가 진행해 사용자 결정을 반영했다.
  - 리뷰어가 세 번 검토했다.
- 남긴 일:
  - 열린 질문 4건(Q2~Q5): 사건 종료와 이벤트 전송 사이의 간격, 늦게 도착한 기록의 수색 이력 요약 재생성, 실패한 FCM을 다시 보내지 않는 이유, FCM 실패를 기록하지 않는 이유를 다음 lint로 넘겼다.
  - 범위 밖 에이전트 가설 1건: SSE 연결 종료 시 등록 해제 가설(2026-12-19 Q6)은 이번 점검 범위 밖이라 보지 않았다.
  - 반영하지 않은 리뷰 선택 제안 6건: 1회차 O1~O6(문장 다듬기와 근거 보강)을 남겼다.
- 코드에 남은 것:
  - 이전 lint에서 남긴 이동 유형 보정 API는 #104에서 제거되었다.
  - 사건 종료와 이벤트 전송 사이의 간격, 늦게 도착한 기록의 수색 이력 요약 재생성 미구현, 전환 알림 FCM 실패 미기록은 그대로 남아 있다.
  - A 사건 근무 중 B 사건 화면을 열면 A 사건의 위치 수집이 멈추는 동작은 사용자가 2026-12-22에 한계로 받아들였다.
- 다음에 볼 것:
  - 이번 위키 페이지 9쪽의 checked 기준 커밋은 f90bfdae로 올렸다.
  - 다음에는 docs/inbox/에 추가한 문제 해결 기록 3건(45~47)을 위키에 반영한다.
  - 다음 lint에서는 남긴 열린 질문 Q2~Q5, SSE 등록 해제 가설(2026-12-19 Q6), 리뷰 선택 제안 6건을 다시 살핀다.

## [2026-12-23] ingest | docs/problem-solving-records/46-offline-search-map-blank.md
- 고친 페이지: brain/wiki/domains/오프라인-패키지(지도 자료 앱 파일 캐시 응답, 줌 8~16과 최소 줌 8, 스타일 JSON과 글꼴 보강, 사건 전체 구역 저장과 담당 구역 도형 및 초기 마커 미구현, 통신이 끊긴 사건 목록의 설치 상태 재계산, 자동 갱신 규칙 열린 질문, 코드 노드 8개 추가)
- 새 페이지: brain/wiki/lessons/통신을-끊고-처음부터-확인(오프라인 기능의 초기 무통신 확인과 준비 완료 범위 교훈)
- 남긴 일: 열린 질문(실사용자가 생긴 뒤 오프라인 패키지 내용을 바꿀 때 manifest 버전을 올려 자동으로 다시 받게 할지), 원본에 더하자고 제안할 것(GLOSSARY.md 오프라인 패키지 정의에 스타일 JSON과 글꼴 추가, docs/features/offline-sync.md 수색 지도 캐시 절에 오프라인 패키지 설치 때의 저장 경로 추가), 담당 구역 도형과 초기 마커를 위한 새 Issue 제안
- 다음에 볼 것: 없음

## [2026-12-23] ingest | docs/problem-solving-records/47-search-path-cache-oom.md
- 고친 페이지: brain/wiki/domains/수색-경로(앱에서 수색 경로를 하나씩 읽고 해석하는 이유와 한계, 이미 바꾼 수색 경로 재사용, 수색 지도 갱신 순차 실행, 192MiB 메모리 테스트 로컬 실행 수용, 표시 범위 열린 질문, 코드 노드 7개 추가)
- 새 페이지: brain/wiki/lessons/큰-응답을-통째로-만들지-않기(저장할 때 나눈 큰 응답을 읽기, 해석, 비교까지 유지하고 동시 메모리 점유를 확인하는 교훈)
- 남긴 일:
  - 열린 질문: 현장 경찰관이 많아져 앱이 느려지면 본인과 이전 근무자의 수색 경로만 보이게 할지
  - 원본에 더할 것 제안(docs/features/offline-sync.md 수색 지도 캐시): 수색 경로가 482개보다 훨씬 많아지면 다시 OOM이 발생할 수 있다는 한계 추가
  - 원본에 더할 것 제안(docs/features/offline-sync.md 수색 지도 캐시): 캐시 읽기를 한 트랜잭션으로 묶지 않는 이유 추가
  - 원본에 더할 것 제안(docs/problem-solving-records/47-search-path-cache-oom.md 문제 배경): 482행 캐시가 2026-12-02 개발 서버 무등산 사건 1차 수색 데이터와 같을 가능성이 크다는 단서 추가
  - 원본에 더할 것 제안(docs/problem-solving-records/47-search-path-cache-oom.md 미확인 범위와 남은 위험, docs/features/offline-sync.md): 에뮬레이터 미실행 범위를 수색 경로 482개 조건으로 좁히기
- 다음에 볼 것: 없음

## [2026-12-23] ingest | docs/problem-solving-records/45-search-map-first-draw-delay.md
- 고친 페이지: brain/wiki/domains/오프라인-패키지(타일 확인에 드는 시간과 수색 차수 전환에서 생략하지 않은 이유, 통신이 될 때의 첫 표시 단축과 #75 단독 효과 미확인 한계, 새 목표 기능 정의 문서 링크, 코드 노드 1개 추가)
- 새 페이지:
  - brain/wiki/lessons/수색-지도-첫-표시의-요청-대기(순차 HTTP 대기, 사건 전체 구역 조기 반영과 #111 순차 실행, API와 지도 연결 풀 분리, 2026-12-23 LCP 기준 목표 전환과 #114 통합, #110 뒤 근무 목록 조회 미확인)
  - brain/wiki/lessons/측정-환경-지연-가려내기(측정값이 튈 때 이름 조회 같은 측정 환경부터 확인하고 제외한 값도 이유와 함께 남기는 교훈)
- 원본에 더한 것:
  - docs/features/offline-package.md(사건에 들어가기 전에 타일을 모두 받는다): 사건 진입 첫 표시 목표(사건 카드를 누른 순간부터 LCP 기준) 추가
  - docs/features/handover.md(새 수색 차수를 열 때): 수색 차수 전환 첫 표시 목표(전환이 앱에 반영된 때부터 LCP 기준)와 #114 현재 차이 추가
  - docs/features/offline-package.md(통신이 끊겨도 수색 지도를 그린다): 첫 화면이 사건 전체 구역보다 넓으면 가장자리 지도 타일은 네트워크로 받는다는 예외 추가
  - docs/problem-solving-records/45-search-map-first-draw-delay.md(변경 대상에서 제외한 범위와 유지한 동작): `load`가 겹치는 문제를 #111에서 한 번에 하나만 실행되도록 고쳤다는 내용 추가
  - docs/problem-solving-records/45-search-map-first-draw-delay.md(남은 위험과 후속 Issue): 56.4초가 2026-12-20 중간 측정값이라는 출처 추가
- 남긴 일:
  - #114 제목과 본문 수정(사건 진입 합침, 새 목표 반영, 게시는 사용자 승인 뒤)
  - 조사 문서 docs/inbox/search-map-first-display-target-research.md의 ingest
- 다음에 볼 것: docs/inbox/search-map-first-display-target-research.md

## [2026-12-23] lint | 2026-12-22 lint 이후, 기록 45, 46, 47 ingest와 handover.md 목표 추가
- 고친 페이지:
  - 수색 지도 첫 표시의 요청 대기 페이지에 수색 경로로 가는 사례 관계 줄 1건을 추가했다.
  - docs/features/handover.md에는 수색 차수 전환의 수색 지도 첫 표시 목표와 현재 차이 두 줄만 더해졌다. 어긋나는 페이지가 없어 원본 변경 경고가 난 8쪽의 checked 기준 커밋을 올렸다.
- 고친 도구: brain/wiki/check.py의 nocode 정규식을 수정해 인라인 코드 뒤의 위키 링크와 `[코드::]` 표시가 지워지던 결함을 고쳤다.
- 방법:
  - 2026-12-22 lint 이후 영향 범위인 13쪽을 점검했다.
  - 기계 점검(brain/wiki/check.py)에서 Error 0을 확인했다.
  - 의미 점검에서 어긋남은 0건이었다. 규칙과 원본의 대조 항목도 모두 같았다.
- 남긴 일:
  - 열린 질문 6건(사건, 수색 경로, 수색 이력 요약, 오프라인 패키지 각 1건, 채널 2건)은 그대로 두었다.
  - 수색 지도 첫 표시의 요청 대기 페이지에 적힌 5초 목표 출처의 에이전트 가설은 그대로 유지했다. 목표를 이미 바꿨으므로 현재 판정에 영향이 없다.
- 다음에 볼 것:
  - brain/wiki/check.py의 검사 규칙이 바뀌었으므로 다음 lint는 전체 범위로 진행한다.
  - 다음에는 대기 중인 docs/inbox/search-map-first-display-target-research.md를 위키에 반영(ingest)한다.

## [2026-12-23] ingest | docs/research/search-map-first-display-target-research.md
- 고친 페이지: brain/wiki/domains/오프라인-패키지(수색 지도 첫 표시 목표를 Google LCP 기준으로 둔 이유, 사건 진입 측정 시작 시각, 각 10회 측정의 75번째 백분위수 판정 방법 추가)
- 원본을 고친 것:
  - docs/features/offline-package.md(사건에 들어가기 전에 타일을 모두 받는다): 사건 진입 첫 표시 목표의 판정 방법을 각 10회 측정의 75번째 백분위수(빠른 순서로 8번째 값)로 변경
  - docs/features/handover.md(새 수색 차수를 열 때): 수색 차수 전환 첫 표시 목표의 판정 방법을 각 10회 측정의 75번째 백분위수(빠른 순서로 8번째 값)로 변경
  - docs/research/search-map-first-display-target-research.md(사용자 결정): 판정 방법을 각 10회 측정의 75번째 백분위수(빠른 순서로 8번째 값)로 변경(2026-12-23 위키 반영 중 결정)
- 남긴 일: #114 본문의 판정 방법 수정(게시는 사용자 승인 뒤)
- 다음에 볼 것: 없음

## [2026-12-29] ingest | docs/problem-solving-records/48-slow-search-map-render-on-case-entry.md
- 고친 페이지:
  - brain/wiki/domains/오프라인-패키지(진입 검사 중 지도 응답 캐시를 미리 읽고 가린 수색 지도의 카메라를 옮기는 설계 결정, 빨리 띄우려는 목적, 보류한 세 방법과 다시 볼 조건, 두 목록 요청을 동시에 시작하는 지금 동작, 코드 노드 3개 추가)
  - brain/wiki/lessons/수색-지도-첫-표시의-요청-대기(MapView 생성으로 늦어진 요청 출발 관측, #110 뒤 미측정 문장을 2026-12-28 재측정과 PR #125 동시 요청으로 교체, 코드 설명 2개 갱신)
  - brain/wiki/lessons/측정-환경-지연-가려내기(debug APK와 연속 화면 캡처로 시간이 길게 나온 관측)
- checked: 세 페이지 모두 링크한 다른 원본이 바뀌어 있어 옛 값을 두었다. 그 차이는 wiki-lint가 다룬다.
- 사용자 답(2026-12-29): 측정 관측은 기존 교훈에 넣는다. 보류 이유는 목표 달성뿐이다. 표시 시간이 목표를 다시 넘으면 보류한 방법을 다시 본다. 용어집의 오프라인 패키지 정의는 그대로 둔다.
- 남긴 일: 없음

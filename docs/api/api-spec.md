# API 요청·응답 참고

공개 HTTP API의 URL·요청·응답·오류를 정리한 참고 문서다. 기존 Spec에서 옮긴 계획과 구현 후 갱신한 내용이 섞여 있으므로, 실제 동작은 Controller·DTO·보안 설정과 Frontend·Android 소비자 코드로 대조한다. 문서에만 있는 동작은 구현 완료로 보지 않고 사용자와 확인한다.

Spring REST Docs 전환 전까지 요청·응답 설명을 임시 보존한다. [경로 등록 검사와 전환 조건](api-implementation-status.md)은 별도로 구분했다. 현재 검사는 아래 46개 HTTP 제목을 읽을 뿐, 필드·권한·오류·저장 동작을 검증하지 않는다. 공개 계약 변경은 [AGENTS.md](../../AGENTS.md)의 호환성 기준을 따른다.

## 필요한 항목 찾기

| 요청·응답 형식 | 필요한 요구·현재 코드와의 차이 |
|---|---|
| [인증·업무폰](#41-auth--account--policephone) | [인증·권한](../features/authentication.md) |
| [사건](#42-incident) | [가져오기·배정·종료](../features/incident-lifecycle.md) |
| [수색 구역](#43-search-area) | [도형 검증·담당 배정](../features/search-area.md) |
| [수색 경로](#44-search-path) | [좌표 기록·품질 검사](../features/search-path.md) |
| [상황판·이벤트](#45-situation-board--event) | [상황판 조회](../features/situation-board.md), [전달·재전송](../features/event-delivery.md) |
| [마커·사진](#46-marker--photo) | [복구·삭제](../features/marker-photo.md) |
| [동기화·오프라인](#47-sync--offline) | [미전송 기록](../features/offline-sync.md), [패키지 준비](../features/offline-package.md) |
| [차수, 근무, 인수인계](#48-operational-period--duty-shift--handover) | [수색 이력 요약과 원본 기록](../features/handover.md) |
| [타일](#49-tiles) | [자체 지도 제공의 선택 이유](../adr/0004-maplibre-and-self-hosted-tiles.md) |

본문에 남은 S1~S8·guard 묶음은 옛 설계의 참조명이며 현재 작업 소유권이나 검증 완료 표시가 아니다. 권한·재시도·요약 생성 등 계획과 실제 구현의 차이는 오른쪽 문서에서 확인한다.

## 1. 표기 기준과 기존 계약

- 공개 JSON API의 기본 prefix는 `/api`다.
- 기존 API에는 별도 URL version prefix를 두지 않았다. 호환성이 깨지는 변경이 필요하면 소비자 영향과 전환 방식을 먼저 합의한다.
- 옛 Spec의 prefix 없는 path는 app-relative path였다. 삭제한 경계·Spec의 원문은 [검증 흐름의 출처](../guides/feature-verification.md#과거-문서의-차이와-복원)와 기능별 문서에서 확인한다. 이 문서의 공개 URL도 실제 Controller·소비자와 대조한다.
- URL segment는 kebab-case를 사용한다. 기존 URL을 바꾸거나 새 resource를 추가할 때는 실제 소비자와 합의한 요구를 확인한다.
- Path variable은 가능한 한 entity가 드러나게 쓴다. 예: `{areaId}`보다 `{searchAreaId}`, `{opId}`보다 `{operationalPeriodId}`.
- `opId`, `pathId`처럼 기존 소비자와 테스트 입력이 사용하는 공개 필드명은 문서 정리를 이유로 바꾸지 않는다.
- tileserver 경로는 Spring Boot JSON API가 아니므로 `/api` prefix를 붙이지 않는다.

## 2. 공통 HTTP 계약

### 2.1 Channel과 인증

- `X-Client-Channel`은 `APP` 또는 `WEB`이다. spec에서 header가 빠진 endpoint도 channel guard가 있으면 같은 기준으로 검증한다.
- 공개 API 인증은 Keycloak `suri-map` realm의 OIDC access token을 `Authorization: Bearer {jwt}`로 전달하는 것을 기준으로 한다.
- WEB은 Keycloak Authorization Code + PKCE redirect 흐름으로 로그인하고, APP은 MDM/managed config와 내부망 확인 후 Custom Tabs/AppAuth Authorization Code + PKCE 흐름으로 로그인한다.
- access token에는 개인 계정 식별자인 `accountId`와 권한 projection 보조값인 `accountType`, `organizationType`이 있어야 한다. APP channel의 폴리폰 식별자는 token claim이 아니라 MDM/managed config에서 읽은 `X-PolicePhone-Id` header로 전달한다.
- 표시용 claim은 `accountCode`, `personName`, `displayName`, `organizationCode`, `organizationName`, `rankCode`, `rankName`을 사용한다. `organizationName`은 `광주경찰청 여성청소년과 실종팀`처럼 시연 계정이 실제로 속한 운용 leaf 조직 경로를 담고, `displayName`은 `소속 + 계급 + 이름` 조합의 UI label이다. `displayName`은 권한 판정에는 쓰지 않는다. 권한 판정은 `accountId`, `accountType`, `organizationType`, 사건 배정, backend-derived Suri-Map role 기준으로 수행한다. `accountType`은 개인 계정의 파생 분류일 뿐 팀/순찰차 공유 계정 식별자가 아니다. `MISSING_TEAM_COMMANDER`, `FIELD_COMMANDER`, `MEMBER` 같은 role은 Keycloak/기관 SSO role claim이 아니라 Suri-Map backend가 개인 계정, 소속, 사건 배정으로 파생하는 API 접근 제어용 authority다.
- 계급, 직책, 소속의 source of truth는 Keycloak/기관 SSO claim이다. Suri-Map 운영 DB의 `account` 값은 사건 배정 FK와 조회 성능을 위한 local projection이며, 기관 계급/직책/전역 권한을 결정하지 않는다. 업무폰은 MDM 같은 인프라 계층에서 관리한다. 2026-11-26 #61에서 운영 DB의 `police_phone` 테이블을 지웠으므로, 서버에는 업무폰마다 두는 기록이 없다.
- APP 전용 write에서는 채널(`@RequireChannel(APP)`)과 사건 배정을 확인해야 한다. 2026-12-02 #67부터 마커, 사진, 수색 경로, 근무, 인수인계 메모 쓰기에서는 `X-PolicePhone-Id`를 확인하지 않는다. 앱에서는 이 쓰기를 `X-PolicePhone-Id` 없이 보낸다. 이전 앱에서 `X-PolicePhone-Id`를 붙여 보낸 쓰기는 값의 형식이 틀려도 거절되지 않는다. FCM 토큰 등록과 해제, 통신 상태, 오프라인 패키지 설치 보고, 수색 구역 경계 알림, 시각 동기화, Outbox 재요청에서는 `X-PolicePhone-Id`가 계속 필요하다.
- WEB 지휘 write는 `@RequireChannel(WEB)`, role guard, 사건 접근 guard를 통과해야 한다.
- 서버 내부 호출자와 S1-3 purge/audit/query port는 public API가 아니다.

### 2.2 Idempotency

- Domain write, outbox replay 대상 write, 사건 lifecycle write는 `Idempotency-Key` header를 사용한다.
- 같은 key와 같은 body는 cached response를 재사용한다.
- 같은 key와 다른 body는 `idempotency_mismatch`를 반환하고 새 row나 event를 만들지 않는다.
- `GET`, OIDC login/logout redirect, heartbeat, token 등록, clock sync는 `Idempotency-Key`를 요구하지 않는다.

### 2.3 Error response

공개 error response는 최소 형태를 기본으로 한다.

```json
{
  "error": "incident_closed"
}
```

Field validation 상세 노출 여부는 아직 확정하지 않는다. 아래 오류 목록도 실제 Controller·공통 예외 처리·소비자와 대조하며, 차이를 발견하면 필요한 동작을 합의한다.

### 2.4 Query와 pagination

- 필터, 정렬, pagination, optional scope는 query string으로 둔다.
- 필수 상위 resource scope는 path에 둔다. 기존 `GET /events?incidentId={incidentId}`처럼 필수 사건 scope를 query string에 둔 표현은 canonical 정리 대상으로 본다.

## 3. URL 용어 결정

| URL 용어 | 결정 |
|---|---|
| `auth/login`, `auth/logout` | 자체 session API는 Keycloak/OIDC 전환 이후 canonical public API가 아니다. 로그인/로그아웃은 Keycloak realm endpoint와 client redirect 흐름으로 처리한다. |
| `incidents/import` | mock 112 사건 가져오기 command로 유지한다. `incident-imports` resource를 만들지 않는다. |
| `incidents/{incidentId}/close` | 사건 종료 command로 유지한다. `closure` resource를 만들지 않는다. |
| `search-areas` + `areaLevel=OVERALL` | DB 설계상 `overall_search_area`는 별도 table/resource가 아니라 `search_area.area_level = OVERALL`이다. 전체 수색 구역도 `/api/search-areas`에서 생성·조회·수정한다. |
| `search-areas/{searchAreaId}/split` | 기존 S2 split command를 유지한다. `search-area-splits` resource를 만들지 않는다. |
| `search-areas/{searchAreaId}` status 변경 | 별도 `/state` 또는 `/status` endpoint를 만들지 않고 `PATCH /api/search-areas/{searchAreaId}` body로 처리한다. |
| `search-paths/batch` | REST만 보면 `/api/search-paths/{searchPathId}/points`도 후보지만, S3-1/S6/harness가 `APPEND_PATH_BATCH`와 request path를 기준으로 outbox replay를 맞추고 있어 유지한다. |
| `incidents/{incidentId}/events` | S4 SSE endpoint는 incident 하위 events resource로 둔다. `events/stream`은 만들지 않는다. |
| `photos/upload-url`, `photos/{photoId}/attach` | API 용어는 upload URL/attach로 유지한다. 여기서 `uploadUrl`은 S3-compatible object storage presigned URL for upload다. harness의 `presign`/`finalize` 표현은 endpoint 이름으로 쓰지 않는다. |
| `sync/outbox/requeue` | Android local Outbox 진단·재큐잉 동기화 endpoint로 유지한다. `sync-requeue-requests` resource를 만들지 않는다. |
| `offline-package/manifest`, `offline-package/installations` | S7 offline package 하위 resource로 유지한다. flat `offline-package-manifest` 형태로 바꾸지 않는다. |

이번 검토에서 제거한 새 표현: `sessions`, `incident-imports`, `closure`, `overall-search-area`, `search-area-splits`, `point-batches`, `events/stream`, `photo-upload-urls`, `attachment`, `clock-syncs`, `sync-requeue-requests`, `offline-package-manifest`, `offline-package-installations`.

## 4. API Index

### 4.1 Auth / Account / PolicePhone

#### Keycloak/OIDC login/logout

- Consumer: APP, WEB
- Login entrypoint: `/keycloak/realms/suri-map/protocol/openid-connect/auth`
- Token endpoint: `/keycloak/realms/suri-map/protocol/openid-connect/token`
- Logout endpoint: `/keycloak/realms/suri-map/protocol/openid-connect/logout`
- Client: `suri-map-web`, `suri-map-android`
- Flow: Authorization Code + PKCE
- API credential: `Authorization: Bearer {Keycloak access token}`
- Required claims: `accountId`, `accountType`, `organizationType`
- Display claims: `accountCode`, `personName`, `displayName`, `organizationCode`, `organizationName`, `rankCode`, `rankName`
- APP PolicePhone binding: MDM/managed config -> `X-PolicePhone-Id`; Keycloak access token does not carry `policePhoneId`/`policePhoneCode`.
- Note: legacy `/api/auth/login` and `/api/auth/logout` are removed from the public API after OIDC cutover.

#### POST `/api/fcm/tokens`

- Consumer: APP
- Headers: `Authorization`, `X-Client-Channel`, `X-PolicePhone-Id`
- Guard: `app-police-phone`
- Idempotency-Key: no
- Request: `appInstanceId`, `token`
- Response: `200 {id, status, version}`
- Errors: `police_phone_required`, `channel_not_allowed`

#### DELETE `/api/fcm/tokens`

- Consumer: APP
- Headers: `Authorization`, `X-Client-Channel`, `X-PolicePhone-Id`
- Guard: `app-police-phone`
- Idempotency-Key: no
- Request: 본문 없음
- Response: `204`
- Errors: `police_phone_required`, `channel_not_allowed`
- Note: 앱에서는 "다른 계정으로 로그인"을 누를 때와 세션이 만료됐을 때 요청한다. 계정은 access token에서, 업무폰 ID는 `X-PolicePhone-Id`에서 읽는다. 요청한 계정이 그 업무폰에 등록한 ACTIVE 토큰만 `REVOKED`로 바뀐다. 같은 업무폰에 다른 계정이 등록한 토큰은 그대로 남는다. 해제할 토큰이 없어도 응답은 `204`다. 같은 계정이 해제를 다시 보내도 응답은 `204`다. 이때 토큰의 상태와 해제 시각은 바뀌지 않는다. 그래서 등록 API처럼 `Idempotency-Key`는 필요하지 않다. 요청한 계정의 토큰만 해제되는 것, 다른 계정의 토큰이 남는 것, 해제할 토큰이 없거나 다시 보냈을 때의 `204`와 위의 두 오류는 Backend API 테스트로 확인했다(2026-11-26 #59). 앱에서 요청하는 시점은 코드와 빌드로만 확인했다.

#### POST `/api/sync/heartbeat`

- Consumer: APP
- Headers: `Authorization`, `X-Client-Channel`, `X-PolicePhone-Id`
- Guard: `@RequireChannel(APP)`, `@RequirePolicePhone`(UUID 형식만 검사한다)
- Idempotency-Key: no
- Request: `clientTs`, optional `lastSyncAt`
- Response: `200 {status, version, accountId, lastHeartbeatAt, lastSyncAt}`
- Errors: `police_phone_required`, `channel_not_allowed`
- Note: 계정은 access token에서, 업무폰 ID는 `X-PolicePhone-Id`에서 읽는다. 기록은 계정마다 하나다. `lastHeartbeatAt`은 서버가 받은 시각이다. `lastSyncAt`은 더 늦은 값만 남는다. DB에 없는 업무폰 ID로 보낸 heartbeat와 사건에 배정되지 않은 계정의 heartbeat도 성공한다. heartbeat를 받을 때마다 그 계정이 배정된 진행 중 사건마다 `ACCOUNT_HEARTBEAT_UPDATED`를 하나씩, 지금 그 사건에 연결된 상황판으로 바로 보낸다. 이 이벤트는 `event_dispatch_job`에 저장하지 않는다. SSE에서는 `id:` 줄 없이 보낸다(2026-11-20 #54, Backend API 테스트로 확인). 이 이벤트의 payload에는 `id`(계정 ID), `status`(`ONLINE`), `version`, `accountId`, `lastHeartbeatAt`, `lastSyncAt`이 있다. 옛 경로 `POST /api/police-phones/{policePhoneId}/heartbeat`는 없앴다.

### 4.2 Incident

#### POST `/api/incidents/import`

- Consumer: WEB command, INTERNAL webhook fallback
- Headers: `Authorization`, `Idempotency-Key`, `X-Client-Channel`
- Guard: `@RequireChannel(WEB)`, missing-team commander 또는 경찰 지구대/파출소 field commander
- Idempotency-Key: yes
- Request: `sourceIncidentId`
- Response: `201 {id, incidentId, status, version, assignmentAccountIds}`
- Errors: `channel_not_allowed`, `role_denied`, `idempotency_mismatch`, `write_conflict`
- Note: mock 112 배정 사건을 내부 `incident`, `missing_person`, `incident_assignment`, OP1로 가져온다. 내부 배정 생성 API는 별도로 만들지 않는다. 운영 기본 흐름은 `POST /api/internal/mock-112/events` webhook 자동 import이며, 이 WEB command는 재처리/운영 보조 경로다.

#### POST `/api/internal/mock-112/events`

- Consumer: mock-112 internal webhook
- Headers: `X-Client-Channel: INTERNAL`, `X-Mock112-Signature`, `Idempotency-Key`
- Guard: internal secret or HMAC signature, webhook idempotency
- Idempotency-Key: yes
- Request: `{eventId, eventType, sourceIncidentId, occurredAt, incident?, closeReason?}` where `eventType` is `INCIDENT_READY`, `INCIDENT_ASSIGNMENT_CHANGED`, or `INCIDENT_CLOSED`
- Response: `202 {eventId, eventType, sourceIncidentId, incidentId, status, version}`
- Errors: `channel_not_allowed`, `invalid_signature`, `idempotency_mismatch`, `write_conflict`, `mock112_event_invalid`
- Note: mock-112는 Suri-Map DB에 직접 쓰지 않고 이 internal webhook만 호출한다. `INCIDENT_READY`는 자동 import를 수행하고, `INCIDENT_ASSIGNMENT_CHANGED`는 기존 사건의 `incident_assignment`를 반영하며, `INCIDENT_CLOSED`는 기존 OPEN 사건을 terminal `CLOSED`로 전이한다. 같은 `eventId` 또는 같은 112 assignment key 재전송은 중복 row 없이 같은 결과로 수렴해야 한다.

#### GET `/api/incidents`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`, `X-Client-Channel`
- Guard: `@RequireChannel(APP,WEB)`. APP와 WEB 일반 계정은 현재 계정의 active `incident_assignment` 범위만 조회한다. WEB `COMMAND` 계정은 지휘 상황판 기본 목록에서 같은 `organizationType`의 active 배정이 있는 OPEN 사건을 조회한다.
- Idempotency-Key: no
- Query: optional `status`
- Response: `200 {items...}` from S1-1 incident list schema
  - 각 item은 `id`, `incidentId`, `title`, `status`, `version`, `closedAt`, `activeOpId`를 준다. `activeOpId`는 진행 중(`ACTIVE`) 수색 차수 ID이며 없으면 `null`이다(2026-10-20 추가). WEB은 상황판 진입 때 이 값으로 경로 조회를 상황판 응답과 동시에 시작한다.
- Errors: `channel_not_allowed`

#### GET `/api/incidents/{incidentId}`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`, `X-Client-Channel`
- Guard: `@RequireChannel(APP,WEB)`, `@RequireIncidentAccess`
- Scope: APP와 WEB 일반 계정은 현재 계정의 active `incident_assignment`를 요구한다. WEB `COMMAND` 계정은 같은 `organizationType`의 active 배정이 있는 사건까지 상세 조회할 수 있다.
- Idempotency-Key: no
- Response: `200 {id, incidentId, title, status, openedAt, version, missingPerson, assignments}`
- `missingPerson`: OPEN 사건에서 실종자 기본 정보를 반환한다. CLOSED 사건은 실종자 PII를 제거해 `missingPerson`을 반환하지 않거나 `null`로 둔다.
- `missingPerson.incidentId`: 사건 ID
- `missingPerson.displayName`: 실종자 이름/표시명
- `missingPerson.photoObjectKey`: 실종자 사진 object key. 사진 pointer가 없으면 `null`
- `missingPerson.photoUrl`: 화면 표시용 사진 URL. 사진 pointer가 없으면 `null`
- `missingPerson.appearanceText`: 인상착의/외형 설명
- `missingPerson.lastSeenLocationText`: 마지막 목격 위치
- `missingPerson.lastSeenAt`: 마지막 목격 시각
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### GET `/api/incidents/{incidentId}/map-revisions`

- Consumer: APP
- Headers: `Authorization`, `X-Client-Channel`
- Guard: `@RequireChannel(APP)`, `@RequireIncidentAccess`, `@RecordLocationAccess`
- Idempotency-Key: no
- Query: optional `opId`, optional `policePhoneId`
- Response: `200 {incidentId, opId, currentOpId, sources:[{source, revision}]}`
- `currentOpId`: 사건의 현재 수색 차수 ID다. 현재 수색 차수가 없으면 `null`이다. `opId`에는 요청에 담긴 값이 그대로 담긴다. 두 값이 다르면 업무폰에서 새 수색 차수로 전환된다(2026-12-02 #71).
- `source`: one of `incident_detail`, `overall_search_area`, `op_search_areas`, `search_paths`, `live_markers`, `initial_markers`
- `revision`: opaque source revision string. APP must compare for equality only; it must not infer risk, completion, or next search recommendations from the value.
- `initial_markers`의 revision은 요청한 계정에 배정된 구역으로 계산된다. 2026-11-26 #61부터 `policePhoneId`는 받기만 하고 계산에 쓰지 않는다.
- Note: 이 endpoint는 Android 지도 화면이 변경 여부를 먼저 확인해 동일 revision이면 로컬 Room/offline cache를 재사용하기 위한 경량 read다. 각 source의 상세 payload는 기존 owner API(`GET /api/incidents/{incidentId}`, `GET /api/search-areas`, `GET /api/search-paths`, `GET /api/markers`, `GET /api/incidents/{incidentId}/offline-package/manifest`)를 계속 canonical source로 사용한다.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### POST `/api/incidents/{incidentId}/close`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`, `X-Client-Channel`
- Guard: `web-command`, `incident-read`, `write-common`, `@RequireOpenIncident`, `@RequireRole(MISSING_TEAM_COMMANDER)`
- Idempotency-Key: yes
- Request: `closeReason`, `confirmPersonalDataRemoval`
- Response: `200 {id, incidentId, status, version, closedAt, terminalSnapshot, writeDisabledReason}`
- Errors: `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

### 4.3 Search Area

#### POST `/api/search-areas`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request for overall area: `incidentId`, `areaLevel=OVERALL`, `geometry`, `clientTs`
- Request for normal area: `incidentId`, `opId`, `areaLevel=UNIT|TEAM`, `geometry`, optional `memo`, `clientTs`
- Response: `201 {id, incidentId, opId?, areaLevel, colorToken, status, historyCount?, version, geometry}`
- Errors: `invalid_geometry`, `overall_search_area_required`, `area_state_conflict`, `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`
- Note: DB 기준으로 전체 수색 구역은 `search_area.area_level = OVERALL`이다. 별도 `/overall` resource를 만들지 않는다.

#### GET `/api/search-areas`

- Consumer: APP, WEB, S3-2, S7
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Query: `incidentId`, optional `opId`, `areaLevel`, `status`
- Response for active overall query: `200 {id, incidentId, geometry, areaLevel, colorToken, status, version}`
- Response for collection query: `200 {incidentId, sourceVersion, areas:[{id, incidentId, opId?, parentAreaId?, areaLevel, colorToken, status, historyCount, version, geometry, bbox, updatedAt}]}`
- Response for not found overall query: `409 {error: "overall_search_area_required"}`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`, `overall_search_area_required`
- Canonical active overall query: `GET /api/search-areas?incidentId={incidentId}&areaLevel=OVERALL&status=ACTIVE`
- Note (2026-12-18 #81): `GET /api/search-areas`의 `status` 필터 값은 `ACTIVE`와 `CANCELLED`뿐이다. `status=COMPLETED`를 따로 거절하는 규칙은 두지 않았다. `status=COMPLETED`로 조회할 때의 응답은 실행해 확인하지 않았다.

#### PATCH `/api/search-areas/{searchAreaId}`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request for geometry/memo update: `opId?`, `geometry`, optional `memo`, `expectedVersion`, `clientTs`
- Response: `200 {id, incidentId?, opId?, areaLevel?, colorToken, status, historyCount?, version, geometry?}`
- Errors: `invalid_geometry`, `overall_search_area_required`, `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`
- Note (2026-12-18 #81): 수색 구역 수정 요청에서는 도형과 변경 메모만 바꾼다. 요청 본문에 옛 `nextStatus` 필드를 함께 보내도 거절되지 않고 무시되어 `200` 응답이 돌아온다. 수색 구역 상태는 분할 요청에서만 바뀐다. `/state`와 `/status` endpoint는 canonical에서 제외한다.

#### POST `/api/search-areas/{searchAreaId}/split`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `opId`, `children`, `expectedVersion`, `clientTs`, optional `memo`
- Response: `200 {parentAreaId, parent, createdAreaIds, children}`
- Errors: `invalid_geometry`, `overall_search_area_required`, `area_state_conflict`, `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

#### POST `/api/search-areas/{searchAreaId}/assignments`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `opId`, assignee account list, `clientTs`
- Response: `201 {assignmentIds, searchAreaId, opId, version}`
- Errors: use S2 write-common errors: `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

### 4.4 Search Path

#### POST `/api/search-paths`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`. 사건의 현재 수색 차수와 이전 수색 차수의 요청을 모두 받는다. 이전 수색 차수의 기록은 끝난 수색 경로로 저장한다(2026-12-02 #71)
- Idempotency-Key: yes
- Request: `incidentId`, `opId`, `clientTs`, optional `searchPathId`, `clockOffsetMs`
- Response: `201 {id, incidentId, opId, accountId, version, status}`
- Errors: `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- Note: 전체 수색구역과 담당 구역은 초동 경로 시작의 선행조건이 아니다. 수색 중 GPS 좌표가 전체 수색구역 또는 담당 TEAM 구역 밖으로 표시되어도 좌표 자체가 유효한 EPSG:4326 Point이면 경로 기록을 막지 않는다. GPS 경로 품질 검증은 좌표 누락, 수집 순서 확인 실패, 정확도 저하, 비정상 속도/점프처럼 샘플 자체의 신뢰도만 다루며, 구역 안팎 여부를 품질 실패로 보지 않는다. 담당 구역 밖 표시는 별도 `search-area-boundary-alerts` 운영 참고 이벤트로 다룬다.

#### PATCH `/api/search-paths/{searchPathId}`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`. 사건의 현재 수색 차수와 이전 수색 차수의 요청을 모두 받는다. 이전 수색 차수의 기록은 끝난 수색 경로로 저장한다(2026-12-02 #71)
- Idempotency-Key: yes
- Request: `action` (`PAUSE`, `RESUME`, `END`), `clientTs`, optional `clockOffsetMs`
- Response: `200 {id, version, status}`
- Errors: `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- Note: `PAUSE`는 `RECORDING -> PAUSED`, `RESUME`은 `PAUSED -> RECORDING`, `END`는 `RECORDING|PAUSED -> ENDED` 전이만 허용한다. 다만 이전 수색 차수의 끝난 수색 경로에 온 `PAUSE`, `RESUME`, `END`는 상태를 바꾸지 않고 성공으로 응답하며 이력만 남긴다(2026-12-02 #71). 모든 전이는 `search_path_lifecycle_event`에 `STARTED`/`PAUSED`/`RESUMED`/`ENDED` 감사 이력으로 남긴다.

#### POST `/api/search-paths/batch`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`. 사건의 현재 수색 차수와 이전 수색 차수의 요청을 모두 받는다. 이전 수색 차수의 기록은 끝난 수색 경로로 저장한다(2026-12-02 #71)
- Idempotency-Key: yes
- Request: `incidentId`, `opId`, `pathId`, `points[]`, optional `clockOffsetMs`
- `points[]`: `pointId`, `lon`, `lat`, `clientTs`, optional `speedMps`, `horizontalAccuracyM`, `locationProvider`, `elapsedRealtimeNanos`
- Request limit: `points` min 2, max 120
- Response: `200 {id, dutyShiftId, opId, accountId, acceptedPointCount, excludedPointCount, excludedPoints[{pointId, reason, clientTs}], segments, version, status}`
- Response scope: `excludedPoints`와 `segments`는 이번 요청에서 제외되거나 생성된 항목만 포함한다. 누적된 전체 경로 도형, 구간과 제외 좌표는 `GET /api/search-paths`로 조회한다.
- `excludedPoints.reason`: `low_accuracy`, `clock_skew`, `invalid_speed`, `distance_jump`, `out_of_order`
- Errors: `invalid_geometry`, `clock_skew_exceeded`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- Note: S6 Outbox `request_path`와 harness가 이 path를 기준으로 replay한다. 전체 수색구역과 담당 구역은 GPS batch 저장의 선행조건이 아니며, 구역 밖 좌표도 유효한 EPSG:4326 좌표이면 저장한다. `clientTs`는 원본 시각으로 보존하며 이 값이 뒤로 갔다는 이유만으로 batch 전체를 거부하지 않는다. `elapsedRealtimeNanos`가 있으면 이 값으로 수집 순서를 확인하고, 앞선 좌표보다 작거나 같은 좌표만 `out_of_order`로 제외한다. `invalid_geometry`는 좌표 누락/null, lon/lat 범위 오류, precision 초과, point 수나 pointId 중복처럼 좌표·batch 구조 자체가 잘못된 경우에 한정한다. `excludedPoints.reason`은 GPS 샘플의 신뢰도 문제만 표현하며, 구역 밖 좌표라는 이유로 `excludedPoints`에 넣지 않는다.

#### POST `/api/search-area-boundary-alerts`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`, `X-PolicePhone-Id`
- Guard: `app-police-phone`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `incidentId`, `opId`, `searchAreaId`, `alertType` (`OUTSIDE_ASSIGNED_AREA`, `REENTERED_ASSIGNED_AREA`), `location {type:"Point", coordinates:[lon,lat]}`, `clientTs`, optional `pathId`, `clockOffsetMs`
- Response: `201 {id, incidentId, opId, searchAreaId, policePhoneId, alertType, version, status}`
- Errors: `invalid_geometry`, `channel_not_allowed`, `police_phone_required`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- FCM: successful `OUTSIDE_ASSIGNED_AREA` write emits advisory data payload `type=SEARCH_AREA_BOUNDARY_EXITED`, `incidentId`, `opId`, `searchAreaId`, `policePhoneId`, `status`, `version`, `eventId`. Payload must not include missing-person PII.
- Note: 이 API는 Android 로컬 경계 확인 안내를 서버 운영 참고/FCM 흐름에 반영하는 경로다. 앱의 즉시 진동/안내는 서버 응답을 기다리지 않는다. 좌표 자체의 유효성 검증과 assigned TEAM search_area 경계 확인 안내는 별도 정책이며, 이를 자동 위반 판단이나 다음 수색 구역 추천으로 사용하지 않는다.

#### GET `/api/search-paths`

- Consumer: APP, WEB, S3-2, S8
- Headers: `Authorization`
- Guard: `public-session`, 요청한 `incidentId`의 사건 권한 확인, `@RecordLocationAccess(accessPurpose = "SEARCH_PATH_READ")`
- Idempotency-Key: no
- Query: `incidentId`, `opId`, `accountId`, `includeGeometry`, `geometryMode`, `sinceVersion`, `limit`, `sort`, `movementType`
- Response: `200 {paths[{id, incidentId, opId, dutyShiftId, accountId, status, startedAt, endedAt, version, geometry, segments, excludedPoints}]}`
- Note: `search_path.accountId`가 경로 기록 주체다. `X-PolicePhone-Id`는 수색 경로와 생명주기 이력에 저장하지 않는다. 2026-12-02 #67부터 수색 경로 쓰기에서는 이 헤더를 확인하지 않는다. 이 조회에서는 위치 조회 기록의 `police_phone_id`로 남긴다. 앱은 같은 사건/OP의 전체 경로를 조회하고 현재 로그인 계정의 active path만 현재 경로로 강조한다.
- Incident access: 토큰의 계정이 요청한 사건에 사건 권한을 가질 때만 수색 경로를 받는다. WEB 채널의 지휘 계정은 같은 조직 유형의 계정이 배정된 사건에, 그 밖의 계정은 자기가 배정된 사건에 사건 권한이 있다. 회수된 배정은 사건 권한에 들어가지 않는다. 사건 권한이 없으면 403 `incident_access_denied`다.
- Location access record: 조회가 성공할 때마다 `location_data_access_audit`에 `SEARCH_PATH_READ` 목적의 행이 하나 남는다. 기록 저장이 실패하면 수색 경로 응답은 나가지 않는다. APP 요청의 `X-PolicePhone-Id`가 UUID 형식이 아니어도 위치 조회 기록은 `police_phone_id`가 빈 채로 저장된다.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### PATCH `/api/search-path-segments/{searchPathSegmentId}`

- Consumer: WEB. 운영 화면에는 아직 연결되지 않았다. Frontend에는 호출 함수만 있다.
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(WEB)`, `@RequireRole`, 대상 경로 구간이 속한 사건의 사건 권한 확인, 사건 종료 확인
- Idempotency-Key: yes
- Request: `movementType`, optional `reason`
- Response: `200 {id, movementType, movementTypeSource, opId, correctedByAccountId, correctedAt, version}`
- Incident access: 대상 경로 구간이 속한 사건에 사건 권한이 있는 웹 지휘 계정만 보정할 수 있다. 사건 권한의 기준은 `GET /api/search-paths`와 같다. 사건 권한이 없으면 403 `incident_access_denied`다. 종료된 사건의 경로 구간 보정은 409 `incident_closed`다.
- Check order: 거절 조건은 채널(403 `channel_not_allowed`), 역할(403 `role_denied`), 사건 권한(403 `incident_access_denied`), 사건 종료(409 `incident_closed`) 순서로 확인된다. 사건 권한이 없으면서 사건도 종료된 경우에는 `incident_access_denied`로 거절된다. 이 확인은 같은 `Idempotency-Key`의 저장된 응답이 재사용되기 전에 실행된다. 그래서 저장된 응답이 있어도 사건 권한이 없는 요청은 거절된다.
- Corrected by: `correctedByAccountId`에는 로그인 토큰의 계정이 저장된다. 요청 헤더 `X-Account-Id`는 더 쓰이지 않는다.
- Errors: `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

### 4.5 Situation Board / Event

#### GET `/api/incidents/{incidentId}/board`

- Consumer: WEB
- Headers: `Authorization`
- Guard: `@RequireChannel(WEB)`, `@RequireIncidentAccess`, `@RecordLocationAccess`
- Idempotency-Key: no
- Query: `opIds`, `includeSlots`, `sinceVersion`
- `sinceVersion`: optional previous `boardResponseVersion` reload watermark. The response remains a full snapshot for the requested `opIds`/`includeSlots`; S3-2 must not use this aggregate value as a source-owner delta or `minVersion` filter.
- Response: `200 {incidentId, boardResponseVersion, serverTs, activeOpId, selectedOpIds, slots, sourceVersions, geometryHash, sourceHashes, slotSources, lastSseSequence}`
- `lastSseSequence`: number. The incident's last committed SSE sequence, or `0` when the incident has no events. It is read before the board source data is read, so every change whose event has a sequence at or below this value is in this response. An event above this sequence may still be for a change already in this response; in that case the board is reloaded once more. The value is per incident and means the same for any `opIds` and `includeSlots`. It does not change the meaning of `boardResponseVersion` or `sinceVersion`.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`
- Note: `gone_refetch_required` is emitted by the event stream replay path; clients recover by reloading this full board snapshot and replacing the requested slot state. The web map update connection is then reopened with that response's `lastSseSequence` as `Last-Event-ID`.

#### GET `/api/incidents/{incidentId}/events`

- Consumer: WEB, S3-2
- Headers: `Authorization`, optional `Last-Event-ID`
- Guard: `public-session`, `incident-read`, `@RequireChannel(WEB)`
- Idempotency-Key: no
- Request: path `incidentId`, optional `lastEventId` or `Last-Event-ID`
- Response: `200 text/event-stream`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`, `gone_refetch_required`
- 시작 위치: `Last-Event-ID`가 없으면 과거 이벤트는 전송되지 않는다. 연결을 등록하기 전의 마지막 확정 순번이 시작 위치로 정해진다. 그 다음 순번부터 빈틈없이 전송된다. 시작 위치 이하의 순번은 재시도돼도 전송되지 않는다. 시작 위치 다음 이력에 빈틈이 있으면 `409 gone_refetch_required`로 거절된다. 종료된 사건에는 확정된 종료 알림이 전송된다. 파기가 완료된 사건에 연결하면 `409 gone_refetch_required`로 거절된다. `Last-Event-ID`가 있으면 그 순번 다음부터 빈틈없이 전송된다. 그 순번 이하는 재시도돼도 전송되지 않는다. `0`은 "0번까지 반영했다"는 순번이므로 1번부터 전송된다. 이어 받을 이력에 빈틈이 있거나 순번이 잘못됐으면 `409 gone_refetch_required`로 거절된다.
- 저장하지 않는 이벤트(2026-11-20 #54, Backend 실제 SSE 연결 테스트로 확인): `ACCOUNT_HEARTBEAT_UPDATED`와 `CONNECTION_STATUS_SNAPSHOT`은 `id:` 줄 없이 전송된다. 두 이벤트는 마지막 순번을 바꾸지 않는다. 재연결 때 다시 전송되지도 않는다. 진행 중인 사건에 연결되면 `CONNECTION_STATUS_SNAPSHOT`이 맨 먼저 전송된다. 저장된 이벤트의 재전송은 그 뒤에 시작된다. payload는 `{serverTime, accounts: [{accountId, lastHeartbeatAt, lastSyncAt}]}`이다. 종료되거나 파기된 사건의 연결과 `409` 응답에는 이 이벤트가 없다. 저장된 이벤트를 다시 보내는 중에 생긴 heartbeat 이벤트는 그 연결에 전송되지 않는다.
- Note: Android product client는 EventSource를 만들지 않고 FCM data message와 REST/Outbox 복구 경로를 사용한다.

#### GET `/api/incidents/events`

- Consumer: WEB incident list / command dashboard
- Headers: `Authorization`, optional `Last-Event-ID`
- Guard: `public-session`, account assignment scope, `@RequireChannel(WEB)`
- Idempotency-Key: no
- Request: optional `lastEventId` or `Last-Event-ID`
- Response: `200 text/event-stream`
- Events: `INCIDENT_CREATED`, `INCIDENT_ASSIGNMENT_CHANGED`, `INCIDENT_CLOSED`
- Errors: `channel_not_allowed`, `gone_refetch_required`
- Note: incident 목록 단위 refetch signal이다. payload는 PII를 싣지 않고 `incidentId`, `eventId`, `type`, `version`, optional `assignmentAccountIds`처럼 REST refetch에 필요한 최소 필드만 포함한다. 상세 화면/상황판은 기존 `GET /api/incidents/{incidentId}/events`를 계속 사용한다.

### 4.6 Marker / Photo

#### GET `/api/markers`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`, `@RecordLocationAccess`
- Idempotency-Key: no
- Request: query `incidentId`, optional `opId`, `type`, `status`
- Response: `200 {incidentId, markers:[{id, incidentId, opId, accountId, type, supportRequestType, source, status, version, location, memo, occurredAt, photoSummary:[{photoId, status, version, contentType, sizeBytes, attachedAt, photoUrl, thumbnailUrl}]}]}`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`
- Note: 기본 조회는 `ACTIVE`, `UPDATED` marker만 반환한다. `photoSummary`는 `ATTACHED` 사진만 `attachedAt` 오름차순으로 포함한다. `photoUrl`과 `thumbnailUrl`은 S3/MinIO-compatible object storage 조회용 presigned URL이며 만료될 수 있다.

#### POST `/api/markers`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, incident access by `accountId`, current OP, idempotent write
- Idempotency-Key: yes
- Request: optional `id`, `incidentId`, `opId`, `type`, `location`, `clientTs`, optional `supportRequestType`, `memo`, `clockOffsetMs`, `photos:[{photoId, sizeBytes, contentType, optional width, height, checksumSha256}]`
- Response: `201 {id, incidentId, opId, status, version, photos:[{photoId, status, version, markerId, markerVersion}]}`
- Errors: `invalid_geometry`, `invalid_photo_content_type`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- Photo validation: `photos[].contentType`은 `image/jpeg`, `image/png`, `image/webp`만 허용한다. 누락·null·빈 문자열·공백·미지원 형식은 `400 invalid_photo_content_type`으로 거부한다. 허용된 형식이더라도 기존 업로드 정보와 다르면 `409 write_conflict`를 유지한다.
- Note: `photos`가 있으면 `id`는 클라이언트가 미리 생성한 markerId여야 한다. 앱은 먼저 `POST /api/markers/photos/upload-url`로 object storage 업로드를 끝낸 뒤 같은 markerId와 photoId를 `POST /api/markers`에 포함해 marker create와 photo attach를 한 write로 확정한다. 전체 수색구역과 담당 구역은 현장 마커 생성의 선행조건이 아니며, 구역 밖 좌표도 유효한 EPSG:4326 Point이면 저장한다. `invalid_geometry`는 Point type, 좌표 개수, SRID, NaN, lon/lat 범위 오류처럼 좌표 자체가 잘못된 경우에 한정한다.

#### PATCH `/api/markers/{markerId}`

- Consumer: APP, WEB according to S5 marker policy
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `field-or-web-write`, `incident-read`, `write-common`, S5 marker policy
- Idempotency-Key: yes
- Request: `version`, optional `location`, `memo`, `type`
- Response: `200 {id, status, version}`
- Errors: `invalid_geometry`, `role_denied`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

#### DELETE `/api/markers/{markerId}`

- Consumer: APP, WEB according to S5 marker policy
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `field-or-web-write`, `incident-read`, `write-common`, S5 marker policy
- Idempotency-Key: yes
- Request: `version`, optional `reason`
- Response: `200 {id, status, version}`
- Errors: `role_denied`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

#### POST `/api/markers/{markerId}/photos/upload-url`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `contentType`, `sizeBytes`, optional `checksumSha256`
- Response: `201 {photoId, uploadUrl, expiresAt, maxSizeBytes, version}`
- Errors: `invalid_photo_content_type`, `photo_limit_exceeded`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`
- 사진 형식 검증: 요청 본문의 `contentType`은 `image/jpeg`, `image/png`, `image/webp` 중 하나여야 한다. 누락/null, 빈 문자열·공백, 미지원 값은 `400 {"error":"invalid_photo_content_type"}`으로 거부한다. 형식과 크기가 모두 잘못되면 형식 오류를 먼저 반환한다. 이 규칙은 아래 마커 생성 전 업로드 주소 발급과 사진 첨부 API에도 적용한다. 저장된 사진·업로드 파일의 메타데이터 불일치 등 상태 충돌은 기존 `409 write_conflict`를 유지한다.
- Note: response의 `uploadUrl`은 S3/MinIO-compatible presigned URL for upload다. API endpoint 이름은 storage 구현 용어인 `presign`이 아니라 클라이언트 동작인 `upload-url`로 둔다.

#### POST `/api/markers/photos/upload-url`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, incident access by `accountId`, current OP, idempotent write
- Idempotency-Key: yes
- Request: `markerId`, `incidentId`, `opId`, `contentType`, `sizeBytes`, optional `checksumSha256`
- Response: `201 {photoId, uploadUrl, expiresAt, maxSizeBytes, version}`
- Errors: `invalid_photo_content_type`, `photo_limit_exceeded`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `op_required`, `op_mismatch`
- Note: 마커 생성 화면에서 사진을 먼저 업로드하기 위한 staged upload-url이다. 응답 photo row는 `PENDING_UPLOAD`이고, `POST /api/markers`의 `photos` 배열에 같은 `photoId`를 포함해야 `ATTACHED`로 확정된다.

#### POST `/api/markers/{markerId}/photos/{photoId}/attach`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `sizeBytes`, `contentType`, optional `width`, `height`, `checksumSha256`
- Response: `200 {photoId, status, version, markerId, markerVersion}`
- Errors: `invalid_photo_content_type`, `photo_limit_exceeded`, `channel_not_allowed`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`
- Note: object storage 업로드 완료 후 photo row를 marker에 연결·확정하는 단계다. API endpoint 이름은 `finalize`가 아니라 `attach`로 둔다.

### 4.7 Sync / Offline

#### POST `/api/sync/clock`

- Consumer: APP
- Headers: `Authorization`, `X-PolicePhone-Id`
- Guard: `@RequireChannel(APP)`, `X-PolicePhone-Id` UUID
- Idempotency-Key: no
- Request: `incidentId`, `clientTs`
- Response: `200 {clientTs, serverTs, clockOffsetMs, clockSyncedAt, maxAllowedSkewMs}`
- Errors: `channel_not_allowed`, `police_phone_required`, `clock_skew_exceeded`

#### POST `/api/sync/outbox/requeue`

- Consumer: APP
- Headers: `Authorization`, `X-PolicePhone-Id`
- Guard: `@RequireChannel(APP)`, `X-PolicePhone-Id` UUID
- Idempotency-Key: no. S6 local operation uses `operationId` instead.
- Request: `operationId`, `incidentId`, `reason`, `clientTs`, `clockOffsetMs`, `clockSyncedAt`, optional `attemptCount`
- Response: `202 {operationId, accepted, serverTs}`
- Errors: `channel_not_allowed`, `police_phone_required`, `incident_closed`

#### GET `/api/incidents/{incidentId}/offline-package/manifest`

- Consumer: APP, S3-2.
- Headers: `Authorization`
- Guard: `public-session`, 요청한 `incidentId`의 사건 권한 확인, `policePhoneId`를 보냈을 때 UUID 형식인지 확인
- Idempotency-Key: no
- Query: optional `policePhoneId`, `knownManifestRevision`
- Response: `200 {manifestId, incidentId, manifestVersion, expiresAt, packageHash, incident, missingPerson, operationalPeriods, assignedAreas, initialMarkers, overallSearchArea, tileItems, packageItems}`
- Incident access: 토큰의 계정이 요청한 사건에 사건 권한을 가질 때만 manifest를 받는다. 사건 권한의 기준은 `GET /api/search-paths`와 같다. 사건 권한이 없거나 `incidentId`가 UUID가 아니면 403 `incident_access_denied`다.
- PolicePhone: 업무폰 인증은 MDM 같은 인프라 계층이 맡으므로(ADR-0037) 서버는 업무폰의 등록 여부를 확인하지 않는다. `policePhoneId`를 보내면 UUID 형식인지만 확인한다. UUID가 아닌 값은 400 `police_phone_required`다. 서버에는 업무폰마다 두는 기록이 없다. `assignedAreas`에는 요청한 계정에 배정된 구역만 담긴다. 업무폰 ID를 보냈는지, 그 업무폰을 누가 썼는지와 관계없이 `assignedAreas`는 같다. 2026-11-26 #61에서 응답의 `policePhoneContext`를 없앴다. `policePhoneId`를 보내지 않으면 `packageItems`의 설치 상태는 지금처럼 고정 업무폰 ID로 조회된다.
- Check order: 거절 조건은 사건 권한(403 `incident_access_denied`), 업무폰 ID 형식(400 `police_phone_required`), 준비 전(409 `package_manifest_not_ready`), 파기(410 `package_purged`), 원천 없음(409 `package_manifest_not_ready`) 순서로 확인된다. 원천 없음은 manifest가 이미 있지만 사건, 수색 차수, `ACTIVE`인 사건 전체 구역 가운데 하나를 찾지 못한 경우다. 사건 권한이 없으면 패키지가 준비되지 않았거나 파기된 사건도 `incident_access_denied`로 거절된다.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`, `police_phone_required`, `package_manifest_not_ready`, `package_purged`, `overall_search_area_required`, `tile_unavailable`
- Note: 오프라인 패키지는 사건 전체 구역과 타일 기준 범위가 준비된 뒤 생성된다. `ACTIVE`인 사건 전체 구역이 없으면 manifest 요청에 `409 {error: "package_manifest_not_ready"}` 또는 기존 호환 오류 `overall_search_area_required`를 응답한다. 이때 고정 타일은 내려가지 않는다. 2026-12-02 Issue #70부터 업무폰에 다 받아 둔 버전이 없으면 이 응답을 받은 사건에 들어갈 수 없다. 이때 앱에는 패키지 대기 상태가 표시된다. 다 받아 둔 버전이 있으면 그 버전으로 사건에 들어간다.

#### POST `/api/incidents/{incidentId}/offline-package/installations`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`, `X-PolicePhone-Id`
- Guard: 헤더 확인(`Authorization`, APP 채널, `Idempotency-Key`, 헤더와 본문의 업무폰 일치), 요청한 `incidentId`의 사건 권한 확인, 본문의 `policePhoneId`가 UUID 형식인지 확인
- Idempotency-Key: yes
- Request: `policePhoneId`, `manifestId`, `manifestVersion`, `status`, `totalItems`, `completedItems`, `failedItems`, `version`, `clientTs`, optional `readyForOfflineUse`, `failedItemKeys`, `lastError`, `sequence`, `clockOffsetMs`
- Response: `200 {id, status, version, manifestVersion, readyForOfflineUse, serverTs}`
- Incident access: 토큰의 계정이 요청한 사건에 사건 권한을 가질 때만 설치 상태가 저장된다. 사건 권한의 기준은 `GET /api/search-paths`와 같다. 사건 권한이 없거나 `incidentId`가 UUID가 아니면 403 `incident_access_denied`다.
- PolicePhone: 본문의 `policePhoneId`는 UUID 형식이어야 한다. 확인 기준은 manifest와 같다. UUID가 아닌 값은 400 `police_phone_required`다. 등록 기록이 없는 업무폰 ID도 그대로 설치 상태에 저장된다. 헤더와 본문의 업무폰이 다르면 지금처럼 헤더 확인에서 403 `police_phone_not_assigned`다.
- Check order: 거절 조건은 헤더 확인, 사건 권한(403 `incident_access_denied`), 업무폰 ID 형식(400 `police_phone_required`), 같은 `Idempotency-Key`의 저장된 응답, 사건 종료(409 `incident_closed`), manifest 불일치(409 `write_conflict`), 파기(409 `incident_closed`) 순서로 확인된다. 같은 `Idempotency-Key`의 저장된 응답이 있어도 사건 권한과 업무폰 ID 형식을 확인한 뒤에만 저장된 응답이 돌아간다. 종료 전에 저장된 같은 `Idempotency-Key`의 응답은 사건이 종료된 뒤에도 그대로 돌아온다. 종료된 사건의 새 보고는 패키지가 파기되기 전이어도 409 `incident_closed`로 거절된다. 거절된 요청에서는 설치 상태 행과 요청 처리 기록이 바뀌지 않는다.
- Errors: `tile_unavailable`, `channel_not_allowed`, `police_phone_required`, `police_phone_not_assigned`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

### 4.8 Operational Period / Duty Shift / Handover

기존 요구·현재 구현·테스트 입력의 차이는 [수색 차수와 인수인계](../features/handover.md)에서 확인한다. 아래 형식은 구현·검증 완료를 뜻하지 않는다.

#### POST `/api/operational-periods`

- Consumer: WEB
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `incidentId`, `reason`, `clientTs`, optional `reasonMemo`, `handoverMemo`
- Response: `201 {id, incidentId, status, reason, version, sequenceNumber, openedAt, endedAt}`
- Errors: `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

#### GET `/api/incidents/{incidentId}/operational-periods`

- Consumer: APP, WEB, S3-2, S7
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Response: `200 {currentOpId, items[{id, status, reason, sequenceNumber, openedAt, endedAt, version}]}`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### POST `/api/operational-periods/comparisons`

- Consumer: WEB, S3-2
- Headers: `Authorization`, `Idempotency-Key`, `X-Client-Channel: WEB`
- Guard: `web-command`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `incidentId`, `operationalPeriodIds[]` (minimum 2 OP IDs in the same incident)
- Response: `202 {comparisonId, incidentId, operationalPeriodIds, sourceHash, status, narrativeStatus, metrics, diffFacts, regionFacts, observations, failureReason, requestedAt, generatedAt, version}`.
  - `metrics`, `diffFacts`, `regionFacts` are deterministic server facts from already committed OP/path/marker/memo rows.
  - `observations` is present only when the configured narrative provider returns validated evidence-grounded observations in `{observations:[{sentence, factIds[]}]}` shape.
  - `observations[].factIds[]` must reference `diffFacts[].factId` or `regionFacts[].factId`; provider output must not reconstruct `source`, `key`, `value`, or `operationalPeriodId`.
  - `narrativeStatus=SKIPPED` means deterministic thresholds found no material fact requiring narrative generation.
  - `failureReason` values include `provider_failure`, `empty_output`, `schema_invalid`, `forbidden_phrase`, `unsupported_fact_id`, `validation_rejected`.
- Event: `OP_COMPARISON_ANALYSIS_CHANGED {id, comparisonId, incidentId, operationalPeriodIds, status, narrativeStatus, sourceHash, version}`
- Errors: `channel_not_allowed`, `role_denied`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`, `invalid_operational_period_comparison`
- Channel rule: WEB command only. This endpoint writes only `op_comparison_analysis` and the analysis event. It must not mutate `overall_search_area`, `search_area`, `search_path`, `marker`, `handover_memo`, or `operational_period` source rows, and it must not generate recommendations, missing-area conclusions, or risk judgments.

#### POST `/api/duty-shifts`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`, current OP
- Idempotency-Key: yes
- Request: `incidentId`, `opId`, `clientTs`
- Response: `201 {id, incidentId, opId, accountId, accountDisplayName, status, startedAt, endedAt, version}`
- Errors: S8/S1-2 write-common errors

#### PATCH `/api/duty-shifts/{dutyShiftId}`

- Consumer: APP
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `@RequireChannel(APP)`, `incident-read`, `write-common`, current OP
- Idempotency-Key: yes
- Request: `action`, `clientTs`, optional `memo`
- Response: `200 {id, status, version, endedAt}`
- Errors: S8/S1-2 write-common errors

#### GET `/api/duty-shifts`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Query: `incidentId`, optional `opId`, `accountId(UUID)`, `status`
- Response: `200 {items[{id, incidentId, opId, accountId, accountDisplayName, status, startedAt, endedAt, version}]}`
- `accountDisplayName`은 근무를 시작한 사건 배정 계정의 이름이다. 사건 배정이 해제된 계정의 근무에도 이름이 들어간다.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### POST `/api/handover-memos`

- Consumer: APP, WEB according to field-or-web-write policy
- Headers: `Authorization`, `Idempotency-Key`
- Guard: `field-or-web-write`, `incident-read`, `write-common`
- Idempotency-Key: yes
- Request: `incidentId`, `opId`, `memoTargetType`, `content`, `clientTs`, optional `memoTargetId`
- Response: `201 {id, opId, version, memoTargetType, memoTargetId}`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`, `incident_closed`, `idempotency_mismatch`, `write_conflict`

#### GET `/api/handover-memos`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Query: `incidentId`, `opId`, `memoTargetType`, `memoTargetId`
- Response: `200 {items}`
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`

#### Search history summary generation

- Public client endpoint: none
- Product scope labels:
  - `scopeType=DUTY_SHIFT`: 인수인계 요약. 다음 근무자가 이전 근무 기록을 빠르게 읽도록 정리하며, Android 현장 앱의 인수인계 화면은 이 범위를 기본 표시한다.
  - `scopeType=OP`: OP 정보 요약. Web 지휘 화면의 수색 이력에서 해당 OP의 경로·마커·메모 기록을 읽기 쉽게 정리한다. Android 현장 앱의 하단 탭 또는 top-level destination으로 노출하지 않는다.
- Client placement: APP read 계약은 근무 교대 인수인계와 원본 기록 확인을 위한 것이며, Android에 OP 요약/OP 비교 전용 화면을 추가한다는 의미가 아니다. OP 정보 요약과 OP 비교는 Web 상황판의 지휘 검토 흐름에 둔다.
- Trigger: server-side after successful handover boundary writes:
  - `PATCH /api/duty-shifts/{dutyShiftId}` with `action=END`
  - `POST /api/operational-periods` when the previous OP is ended and the next OP is opened
- Worker: S8 summary generation job builds a minimized source snapshot from OP, duty shift, path, marker, area, and handover memo records, calls the configured provider, then stores `GENERATING` -> `READY` or `FAILED`.
- Retry: server-managed job retry/requeue only. APP and WEB do not call summary generation or retry APIs.
- Event: `SEARCH_HISTORY_SUMMARY_CHANGED` after `READY`/`FAILED` state is stored or `sourceReadiness=STALE` is detected.
- Source readiness:
  - APP duty shift end is a handover boundary write. Android/S6 replay must not send it before lower-sequence path, marker, photo finalize, and handover memo writes for the same `incidentId`/`policePhoneId`/`opId` are `ACKED` or `FAILED_FINAL`/`PURGED`.
  - The server computes a summary `sourceHash` from committed OP, duty shift, path, marker, area, and handover memo source rows. While the handover boundary is not ready, the public read response remains `GENERATING` with `sourceReadiness=PENDING_SYNC`.
  - If a late committed source row changes `sourceHash` after a summary is `READY` or `FAILED`, the existing summary is treated as stale and server-side regeneration is enqueued. Clients still do not call a retry endpoint.

#### GET `/api/operational-periods/{operationalPeriodId}/handover-timeline`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Query: `incidentId`, optional `scopeType` (`DUTY_SHIFT`, `OP`, `RANGE`), optional `dutyShiftId`, optional `startAt`, `endAt`, optional `includeOtherActors`
- Response: `200 {incidentId, operationalPeriodId, scope, actors, paths, events, metrics, summary}`.
  - `actors[]` exposes only replay-local `actorId`, `displayName`, and `colorKey`; it must not expose `accountId` or `policePhoneId`.
  - `paths[]` includes `pathId`, replay `actorId`, movement `mode`, `startedAt`, `endedAt`, and raw points `{at, lat, lng, accuracyMeters}` for interpolation.
  - `events[]` merges path start/segment/end, marker, and handover memo records in `occurredAt` order.
  - `metrics` includes deterministic `distanceMeters`, `walkingDistanceMeters`, `drivingDistanceMeters`, `averageSpeedKmh`, `stoppedSegmentCount`, `markerCount`, `handoverMemoCount`, `syncStatus`.
  - `summary` is the safe `search-history-summaries` item for the selected OP or duty shift when available.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`, `write_conflict`
- Channel rule: APP and WEB are read-only. This endpoint does not trigger AI generation or retry and does not expose source prompts, provider secrets, account IDs, or police phone IDs.

#### GET `/api/operational-periods/{operationalPeriodId}/search-history-summaries`

- Consumer: APP, WEB, S3-2
- Headers: `Authorization`
- Guard: `public-session`, `incident-read`
- Idempotency-Key: no
- Query: `incidentId`, optional `scopeType`, `scopeId`, `dutyShiftId`, `status`
- Response: `200 {items}`. `READY` items may include safe `content`; `GENERATING`/`FAILED` items expose status/displayStatus without source prompt, provider secret, recommendation, missing-area conclusion, or risk wording. Each item includes `sourceReadiness` (`PENDING_SYNC`, `READY`, `STALE`) and `sourceHash`.
- Errors: `channel_not_allowed`, `incident_access_denied`, `team_not_assigned`
- Channel rule: APP and WEB are read-only for this resource. Summary generation/retry is server-side and is triggered by duty shift end or OP transition.

### 4.9 Tiles

Tileserver는 Spring Boot JSON API가 아니므로 `/api` prefix를 붙이지 않는다.

#### GET `/tiles/styles/{styleId}.json`

- Consumer: APP, WEB MapLibre
- Headers: `Authorization`
- Guard: `public-session` over tile HTTPS
- Response: `200 {version, sources, layers, metadata}`
- Errors: `channel_not_allowed`, `tile_unavailable`

#### GET `/tiles/{style}/{z}/{x}/{y}.pbf`

- Consumer: APP, WEB MapLibre
- Headers: `Authorization`
- Guard: `public-session` over tile HTTPS
- Response: `200 application/x-protobuf`
- Errors: `channel_not_allowed`, `tile_unavailable`

#### GET `/tiles/fonts/{fontStack}/{range}.pbf`

- Consumer: APP, WEB MapLibre
- Headers: `Authorization`
- Guard: `public-session` over tile HTTPS
- Response: `200 application/x-protobuf`
- Errors: `channel_not_allowed`, `tile_unavailable`

## 5. Public API 제외 항목

옛 S1-3의 아래 계약은 public HTTP API가 아니다. 필요한 요구와 실제 연결 여부는 [사건 데이터 파기와 접근기록](../features/data-retention.md)에서 구분한다.

- `PurgeCoordinator.closeIncident(incidentId)`
- `PurgeCoordinator.purgeIncident(incidentId)`
- `LocationAccessRecorder.record(accountId, incidentId, access_purpose, serverTs)`
- `IncidentTombstoneSnapshot.byIncident(incidentId)`
- `RetentionPurgeStatus.byIncident(incidentId)`

이 계약은 backend internal port 또는 server-side API assembly 전용으로 유지한다.

## 6. 과거 URL·소유권 기록

중복된 prefix 변환표와 Spec 반영 절차는 [정리 전 원문](https://github.com/sonic8-8/suri-map/blob/fcc88c8e77c615a83a9a8038941a45d55537ce0b/docs/api/api-spec.md)에 보존했다. 2026-09-21 정리에서는 HTTP 제목 46개와 각 API의 요청·응답·오류·동작 설명을 유지하고 `Owner`·`Source spec` 줄을 제거했다. URL·DTO·권한을 바꾸거나 새 API를 추가하지 않았다.

옛 문서에만 있는 필요한 요구는 위 기능별 문서와 함께 검토한다. 문서 삭제, 경로 검사 통과, 코드 존재 중 어느 것도 그 요구의 구현·검증 완료를 뜻하지 않는다.

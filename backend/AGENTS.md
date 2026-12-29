# Backend Agent Rules

Suri-Map Spring Boot API 전용 규칙이다. 저장소 공통 규칙은 `../AGENTS.md`를 먼저 따른다.

## 확인 위치

| 확인할 내용 | 위치 |
|---|---|
| 의존성·버전·빌드 작업 | `build.gradle` |
| 런타임 설정 | `src/main/resources/application.yml` |
| HTTP 입력·출력·업무 흐름 | `src/main/java/com/surimap/api/`, `src/main/java/com/surimap/app/`의 Controller·DTO·Service와 관련 테스트 |
| 저장·조회·DB schema | `src/main/resources/mapper/`, `src/main/resources/db/migration/`와 관련 Mapper |
| 검증 범위 | `src/test/`의 실제 연결 구성·검증 내용 |

## 프로젝트 / 플랫폼 개요

- Backend는 REST JSON API, SSE endpoint, domain write transaction, MyBatis mapper, Flyway migration, event staging, purge/audit internal port를 구현한다.
- Android·Web·외부 연동에 영향을 주는 변경은 실제 소비자까지 확인하고 루트의 변경 범위·호환성 규칙을 따른다.
- "프로젝트 전반" 정책은 root `AGENTS.md`에 둔다. 이 파일에는 backend 구현 규칙만 둔다.

## 핵심 규칙

- 패키지명 `api`는 URL prefix `/api`와 다르다. `app` 패키지 controller도 public JSON endpoint이면 `/api` prefix를 사용한다.
- Domain model, mapper, SQL, 핵심 정책은 채널별로 복제하지 않는다. 공통 로직은 `domain` 기준으로 공유한다.
- Controller는 HTTP 요청 수신, 입력 검증, channel/principal 해석, Service 호출, Response DTO 반환만 담당한다.
- Service는 도메인 객체의 메서드·Mapper·외부 연동을 사용해 업무 흐름, transaction, 권한 검사 순서, event staging을 조율한다.
- Mapper는 SQL 실행과 row/DTO mapping만 담당한다. domain 판단과 transaction 흐름을 넣지 않는다.
- Public response로 DB row나 domain object를 직접 반환하지 않는다. API 계약에 맞는 Response DTO로 변환한다.
- 보호 API를 추가하거나 보안 설정을 바꿀 때는 request parameter보다 인증 principal과 `SecurityContext` 기반 해석을 우선한다.
- 이름은 `Controller`, `Service`, `Mapper`, `Request`, `ServiceRequest`, `Response`, `Config`, `Test`, `TestSupport`처럼 역할을 드러낸다. `QueryService`·`CommandService`는 아래 Service 분리 기준을 충족할 때만 사용한다.
- 이벤트를 조립·발행하는 클래스는 `MarkerEventPublisher`처럼 `{Domain}EventPublisher`로 이름짓고, 실제로 여러 구현을 구분해야 할 때만 `EventHub...Publisher` 같은 구현 방식 접두사를 붙인다.
- `Reader`, `Provider`, `Manager` 같은 넓은 추상화는 구현 교체 필요나 외부 시스템 경계가 분명할 때만 도입한다.
- Java 포맷은 Spotless의 Google Java Format AOSP 형식(4칸 들여쓰기, 줄 폭 100자)으로 맞춘다. 사용하지 않는 import도 제거한다. 설정은 `build.gradle`에 있다. 검사와 수정 명령은 `../AGENTS.md`의 "검증과 보고"에서 확인한다.

## 메서드 배치

- `public` 메서드를 먼저 배치하고, `private` 메서드는 그 아래에 모은다.
- `private` 메서드는 위에서부터 `public` 메서드를 읽을 때 처음 호출되는 순서로 배치한다. 여러 곳에서 사용하는 메서드도 최초 호출을 기준으로 한다.

## 패키지 설계 원칙

- `SuriMapApplication`은 `com.surimap` 루트에 둔다. 신규 최상위 패키지는 `api`, `app`, `client`, `config`, `domain`, `global`만 사용한다.
- 새 도메인 패키지는 실제 업무 대상과 책임이 드러나게 둔다.
- Web/프론트엔드 controller와 request DTO는 `api/controller/{domain}/...`에 둔다.
- Android 앱 controller와 request DTO는 `app/controller/{domain}/...`에 둔다.
- Web/프론트엔드 service와 Service Request/Response DTO는 `api/service/{domain}/...`에 둔다.
- Android 앱 service와 Service Request/Response DTO는 `app/service/{domain}/...`에 둔다.
- APP/WEB 공용 read라도 Web 상황판 응답 조립이면 `api`, Android 현장 앱 응답 조립이면 `app`에 둔다. 양쪽에서 쓰는 domain 조회/정책/mapper는 `domain`에 둔다.
- `domain` 하위는 DB 테이블 개수보다 애그리거트 경계를 우선한다.
- 모든 백엔드 도메인 객체는 `class`로 작성한다. 현재 로직이 없는 값 객체도 이후 상태 변경, 검증, 계산 로직을 담을 수 있으므로 `record`로 만들지 않는다. `enum`과 역할이 분명한 `interface`만 예외로 둔다.
- 도메인 객체 필드는 `private`으로 선언하고 기본적으로 `final`을 붙이지 않는다. 상태 변경·검증·계산 규칙은 해당 도메인 객체의 동작 메서드에 구현하고 Service에서 호출한다.
- 도메인 객체는 Lombok `@Getter`와 `@NoArgsConstructor(access = AccessLevel.PROTECTED)`를 기본으로 사용한다. MyBatis와 프레임워크가 객체를 만들 수 있게 열어두되, 애플리케이션 코드가 빈 객체를 직접 만들지 못하게 한다.
- `@Setter`는 사용하지 않는다. 상태 변경은 `start`, `end`, `append...`, `correct...`처럼 업무 의미가 드러나는 메서드로 만든다.
- 생성 경로가 필요하면 `@Builder`나 정적 팩터리를 사용한다. UUID와 시간이 많은 생성자는 public all-args 생성자로 열지 않는다.
- DB 테이블 행과 도메인 객체가 같은 업무 대상을 나타내면 하나의 도메인 `class`로 표현하고, MyBatis Mapper가 해당 객체를 직접 저장하고 조회한다.
- 같은 대상을 저장과 조회 단계에 따라 `SaveData`, `ReadRecord`, `PersistenceRecord`, `Aggregate`, `Model`로 나누지 않는다. 여러 테이블을 합친 조회 결과나 통계처럼 기존 도메인 객체로 표현할 수 없는 결과에만 별도 projection을 둔다.
- 컬렉션 필드도 처음에는 Lombok getter로 단순하게 노출한다. 컬렉션 자체에 변경 규칙이 생기거나 외부 임의 변경이 실제 문제가 되면 그때 일급 컬렉션으로 분리한다.
- MyBatis mapper interface는 해당 domain 가까이에 두고, XML은 `resources/mapper/{domain}/...Mapper.xml`처럼 찾기 쉽게 맞춘다.
- `common`, `util`, `misc`처럼 owner가 흐려지는 신규 패키지는 만들지 않는다. 기존 `common` 코드는 수정할 때 `global` 또는 더 구체적인 패키지로 옮긴다.

좋은 예시:

- `api/controller/searcharea/SearchAreaController`
- `api/controller/searcharea/request/CreateSearchAreaRequest`
- `api/controller/board/IncidentBoardController`
- `app/controller/path/AppSearchPathController`
- `app/controller/path/request/StartSearchPathRequest`
- `app/controller/marker/AppMarkerController`
- `api/service/searcharea/SearchAreaService`
- `app/service/path/AppSearchPathService`
- `app/service/path/request/StartSearchPathServiceRequest`
- `domain/searcharea/SearchArea`, `domain/searcharea/SearchAreaMapper`
- `domain/path/SearchPath`, `domain/op/OperationalPeriod`, `domain/op/DutyShift`
- `client/fcm/FcmDispatcher`
- `config/SecurityConfig`
- `global/health/HealthController`

지양 예시:

- 독립 애그리거트 근거 없이 `domain/area`, `domain/pathsegment`, `domain/report`를 평평하게 늘리는 구조
- API DTO, mapper row, domain model을 한 클래스에 섞는 구조
- `api`와 `app` service에 같은 domain 정책, SQL, mapper 조합을 복붙하는 구조
- Web/App channel 정책을 controller마다 문자열 조건문으로 흩뿌리는 구조

## 예외 처리 기준

- 비즈니스 규칙 위반은 `global/error/BusinessException` 하나로 표현하고, 세부 내용은 `global/error/ErrorCode`로 분류한다.
- `ErrorCode`는 HTTP status와 API error code를 함께 가진다. 응답 body는 `{ "error": "<code>" }` 기본형과 기존 소비자 호환성을 유지한다.
- `GlobalExceptionHandler`는 `BusinessException`을 공통으로 처리한다. controller 또는 도메인마다 같은 모양의 exception handler를 새로 만들지 않는다.
- 특정 도메인 예외 타입은 catch 타입을 다르게 잡아 복구해야 하는 실제 이유가 있을 때만 추가한다.
- 예상하지 못한 시스템 예외, DB 장애, 외부 API 장애는 `BusinessException`으로 감싸지 않는다.
- 허용 목록에 없는 예외 class나 `@ExceptionHandler`가 들어 있는 main class(Controller 포함)가 생기면 `ExceptionStructureTest`가 실패한다. 허용 목록에서 옮길 예정으로 표시한 기존 class만 별도 Issue에서 `BusinessException`과 `ErrorCode`로 옮긴다. 바로 위 두 기준에 해당할 때만 허용 목록에 더한다. 더할 때는 그 이유를 PR에 쓴다.

## Persistence

- Persistence 기술 선택은 루트의 MyBatis 방침을 따른다.
- Mapper interface + XML mapper를 기본으로 한다.
- Transaction boundary는 기본적으로 Service layer `@Transactional`에 둔다.
- 사진 첨부 거부 후에도 실패 상태를 남기는 `PhotoService.failPendingPhoto()`는 예외적으로 `TransactionTemplate`과 `REQUIRES_NEW`를 사용한다. 같은 클래스 내부 호출에서도 실패 상태만 독립 저장하고, 마커·이벤트·요청 처리 기록은 기존 트랜잭션에서 롤백한다.
- PostGIS 컬럼은 SRID 4326을 명시한다. 예: `geometry(Point,4326)`, `geometry(Polygon,4326)`.
- geometry 컬럼에는 GIST index를 둔다.
- Geometry 변환은 공용 MyBatis TypeHandler 또는 명시적 mapper DTO 변환으로 처리한다.
- Flyway migration은 `V{n}__name.sql`, forward-only, expand-and-contract 원칙을 따른다.

## DTO / Layer

- Controller Request DTO와 Service DTO는 분리한다.
- Controller Request DTO는 HTTP 입력 검증과 테스트 요청 객체 생성을 담당한다.
- Controller Request DTO는 Bean Validation으로 입력을 검증하고, 필요한 경우 `toServiceRequest(...)`로 변환한다.
- Service Request DTO는 Controller 계층과 분리된 use case 입력이다.
- Service는 Controller 패키지의 Request/Response DTO를 import하지 않는다.
- Service Response DTO는 domain object, mapper row, 조회 결과를 Service 반환 형태로 변환한다.
- Controller Response DTO는 `from(ServiceResponse)`으로 Public API 응답을 만든다. Service Response를 HTTP 응답으로 직접 반환하지 않는다.
- DTO의 공개 필드명은 실제 소비자·Controller 테스트·fixture와 대조한다. 승인 없이 축약하거나 재명명하지 않는다.
- 새로 작성하거나 리팩토링하는 DTO는 기본적으로 `class`와 Lombok `@Getter`, `@NoArgsConstructor`, `@Builder`를 사용한다. `@Setter`는 사용하지 않는다. 단순 projection에만 `record`를 예외적으로 사용할 수 있다.
- Request/Response 이름은 `도메인 + 동작 + 역할` 순서로 짓는다. 예: `SearchPathStartRequest`, `SearchPathStartServiceRequest`, `SearchPathStartResponse`.
- Controller 응답은 `ResponseEntity<계약 Response DTO>`를 기본으로 사용한다. 공통 `ApiResponse`
  wrapper를 만들거나 사용하지 않는다. 응답 body는 합의한 계약을 따르며 소비자 코드와 Controller 테스트로 검증한다.

```java
@PostMapping("/api/search-paths")
ResponseEntity<SearchPathStartResponse> start(
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody SearchPathStartRequest request
) {
    SearchPathStartServiceResponse serviceResponse =
            searchPathService.start(request.toServiceRequest(currentAppAccountId(), idempotencyKey));
    return ResponseEntity.status(HttpStatus.CREATED)
            .body(SearchPathStartResponse.from(serviceResponse));
}
```

## 테스트 기준

- 테스트 클래스명은 `<검증 대상>Test`로 작성한다. 예: `MarkerControllerTest`, `MarkerServiceTest`, `MarkerMapperTest`, `MarkerTest`, `ServerSentEventConnectionRegistryTest`.
- 클래스의 검증 대상은 클래스명으로 드러내고, `@DisplayName`은 테스트 메서드에 한글로 작성한다. 조건과 기대 결과를 표현하되 `[A할 경우, B한다]` 같은 문장 형식을 강제하지 않는다.
- 테스트 메서드명은 영어로 작성하고 밑줄로 조건, 동작, 결과를 구분한다. 테스트 주석과 `@DisplayName`은 루트 `AGENTS.md`의 주석 규칙대로 쓴다.
- 클래스명은 실제 대상이나 업무 동작으로 구분한다. TDD 단계(`Red`, `Failing`)나 테스트 분류(`Unit`, `Integration`, `Scenario`, `E2E`)를 접미사로 덧붙이지 않는다.
- 단위·통합·E2E의 검증 범위는 실제 연결한 구성 요소, 대역 사용 여부와 검증 내용으로 판단한다. 이름 정리를 이유로 필요한 통합·전체 흐름 검증을 생략하지 않는다.
- Domain 규칙은 Spring 없이 단위 테스트로 확인한다. 예: 계산, 상태 변경, 값 검증.
- `*MapperTest`는 `SpringBootTest`로 실제 MyBatis mapper, PostgreSQL/PostGIS, SQL result mapping을 확인한다.
- `*ServiceTest`는 `SpringBootTest`로 실제 mapper, DB, transaction, event staging이 함께 동작하는지 확인한다.
- `*ControllerTest`는 `WebMvcTest`로 HTTP request/response, header, validation, status code, error body를 확인한다. 이 레이어에서는 service mocking을 허용한다.
- API 계약은 Controller Test, DB 매핑은 Mapper Test, 업무 흐름과 이벤트 저장은 Service Test에서 확인한다.
- 버그 재발 검증은 해당 동작을 담당하는 대상의 테스트에 포함한다. 회귀 여부를 기준으로 별도 테스트 종류나 클래스 이름을 만들지 않는다.
- `HarnessTest`, `HarnessRunner`는 테스트 종류나 최종 테스트 클래스 이름으로 사용하지 않는다. 테스트 지원 코드가 필요하면 `FixtureLoader`, `ScenarioDriver`, `ApiClient`처럼 실제 역할이 드러나는 이름을 사용한다.
- Service Test는 Controller를 호출하지 않고 Mapper와 DB를 Fake나 Mock으로 바꾸지 않는다. Mapper Test도 Service를 호출하지 않는다.
- 테스트에서 이벤트를 기록만 하는 구현은 `Capturing...Publisher`처럼 실제 역할을 드러낸다.
- 테스트는 기존 JUnit 5·AssertJ·Spring Security Test·MyBatis 테스트 구성을 사용한다. Controller는 channel/role guard·validation·오류 응답도 확인한다.
- Event/SSE는 envelope·Last-Event-ID 재전송·`gone_refetch_required`를 검증한다. Parser·변환·정책처럼 순수 로직은 Spring 없이 검증한다.
- PostGIS가 필요한 Spring 통합 테스트에서는 `PostGisIntegrationTestSupport`를 상속해 컨텍스트마다 새 DB를 받는다. `PostGisIntegrationTestSupport`를 상속하지 않는 Spring 테스트에서는 `@DynamicPropertySource`에서 `SharedPostGisTestSupport.registerDataSourceProperties(registry)`를 호출한다. Spring 없이 실행하는 테스트에서는 `SharedPostGisTestSupport.createIsolatedDatabase()`를 호출해 새 DB를 받는다. 테스트 시간이 늘어나므로 공용 PostGIS 컨테이너 외에 별도 컨테이너를 띄우지 않는다.
- Spring REST Docs와 `ValidationMessages.properties`는 현재 의존성 기준 강제하지 않는다.

## Service 분리 기준

- 서비스 계층 로직은 먼저 `{Domain}Service`에 작성한다. 메서드 이름으로 동작을 명확히 구분하고, 처음부터 `CommandService`, `QueryService`, `UseCaseService`로 쪼개지 않는다.
- Service는 하나의 업무 흐름에 필요한 여러 도메인 객체를 조합할 수 있다. SRP는 참조하는 도메인 개수가 아니라 변경 이유를 기준으로 판단한다.
- 메서드 안에서 책임이 여러 개로 갈라지면 SRP 기준의 분리 신호로 본다. 단, 실제 신호가 보일 때만 진행한다. 예: 변경 이유가 둘 이상으로 갈라짐, 서로 관련 없는 의존성이 많아짐, 테스트 준비가 메서드별로 크게 달라짐, 조회 성능 최적화가 쓰기 흐름과 충돌함, 멱등성/이벤트 저장/재시도 같은 부수효과가 한쪽에만 커짐.
- 애플리케이션 흐름 조율 책임이면 `{Domain}{Action/Responsibility}Service`로 분리하고, 순수 계산/판단/검증 같은 도메인 로직이면 도메인 객체나 `Calculator`, `Policy`, `Validator` 같은 이름으로 분리한다.
- 분리할 때도 추상적인 모듈 이름보다 현재 업무 이름을 우선한다. 기능이 작으면 유지하고, 책임이 커진 뒤에만 더 구체적인 이름으로 나눈다.

## API / Transaction Rule

domain write에서 지켜야 할 순서다. 각 호출부가 실제로 지키는지는 코드와 테스트로 확인한다.

1. authorization
2. incident lifecycle guard
3. channel guard
4. idempotency key reserve
5. domain table write
6. `EventPublisher.publish(EventPublishRequest)`로 `event_dispatch_job` stage
7. transaction commit
8. `ServerSentEventJobWorker`가 SSE 전송 작업 처리
9. idempotency response cache

- 통신 상태 이벤트 `ACCOUNT_HEARTBEAT_UPDATED`와 `CONNECTION_STATUS_SNAPSHOT`은 위 6, 8단계 대신 `ServerSentEventMessage.unsequenced`로 만들어 연결된 상황판에 바로 보낸다. 두 이벤트는 `event_dispatch_job`에 저장하지 않는다. 중복 확인 목록과 재전송 불가(`gone_refetch_required`) 처리의 대상도 아니다. 보내는 시점과 Backend 서버 한 대 전제는 `../docs/features/event-delivery.md`에서 확인한다.

- Public JSON API는 `/api` prefix를 사용한다.
- Tileserver는 Spring Boot JSON API가 아니므로 `/tiles`를 사용한다.
- SSE endpoint는 `text/event-stream` 계약을 따르며 `SseEmitter` 또는 스트림 전용 응답을 쓸 수 있다.
- Error response 기본형은 `{ "error": "incident_closed" }`다.
- Validation 상세 응답을 확장하려면 소비자 영향을 확인하고 응답 형식을 합의한 뒤 테스트로 검증한다.
- Controller는 `Idempotency-Key`와 인증 정보를 Service Request에 담아 전달한다. 요청 해시 생성, 응답 재사용, 임시 `Map` 관리는 Service와 `IdempotentResponseCache` 경계에서 처리한다.
- 멱등성 요청 해시는 DTO의 `toString()`이 아니라 구조화된 JSON 직렬화 결과로 계산한다.

## Guard / Security

- Channel은 `X-Client-Channel` 기준으로 `APP`, `WEB`, `INTERNAL`을 구분한다.
- 권한 검사는 `config/SecurityConfig`와 해당 Controller·Service의 실제 검증 경로를 확인한다. 문서에 적힌 검사만으로 보호되고 있다고 판단하지 않는다.
- `@RequireIncidentAccess`, `@RequireRole`, `@RequireChannel`, `@RequirePolicePhone`, `@RequireOpenIncident`, `@RequireCurrentOp`, `@IdempotentWrite`의 책임을 섞지 않는다.
- 앱 전용 write를 웹에서 허용하지 않는다. 웹 전용 command를 앱에서 허용하지 않는다.
- 위치 데이터 조회 API는 `@RecordLocationAccess` 적용 여부를 확인한다.
- 기록 주체와 배정 기준은 개인 `accountId`다. 업무폰 인증은 MDM 같은 인프라 계층에서 맡는다(ADR-0037). 마커, 사진, 수색 경로, 근무, 인수인계 메모 쓰기는 계정과 권한만으로 처리한다. 이 쓰기에서는 업무폰 ID 헤더를 확인하지 않는다. 업무폰 ID 헤더가 필요한 나머지 API에서는 업무폰 ID의 형식과 값의 일치만 확인한다. 업무폰 ID는 전송 컨텍스트로만 저장한다.

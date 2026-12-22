# 수색 지도 첫 표시 목표의 근거 조사

- 날짜: 2026-12-23
- 조사한 물음: 2026-12-19에 정한 수색 지도 첫 표시 5초 목표가 Google SRE 책이나 레퍼런스 앱, 논문, 실무 기준에 근거하는지 확인한다.
- 외부 문서와 논문의 수치와 정책은 조사 시점의 기록이다. 원문을 열지 못한 자료는 "확인하지 못한 것"에 따로 적었다.

## 결론

1. 2026-12-19에 정한 수색 지도 첫 표시 5초 목표가 Google SRE 책이나 CalTopo 같은 레퍼런스 앱에서 나왔다는 근거는 찾지 못했다. SRE 책에는 5초 권장값이 없다. 프로젝트 기록에도 레퍼런스 앱을 참고한 흔적이 없다. 당시 5초는 상황판 경로 표시 목표 5초(포트폴리오 시험 가정)에 맞춘 값으로 보인다(에이전트 가설). 두 목표를 이은 기록은 찾지 못했다.
2. Google SRE 책 두 권(SRE Book, Site Reliability Workbook)에는 사용자 화면이나 요청이 "5초 안에" 보여야 한다는 권장값이 없다. 화면 첫 표시에 쓸 권장 지연 시간 숫자 자체가 없다. 책에 나오는 숫자(100 ms, 1 ms, 10 ms, 400 ms, 450 ms, 900 ms, 5 s)는 모두 SLO를 적는 방법을 보여 주는 예시다. 5 s는 Workbook에 한 번 나오지만 "CSV 다운로드는 90%가 5초 안에 시작한다"는 요청 중요도 분류 예시일 뿐이다.
3. SRE 책에 담긴 권고는 특정 숫자가 아니라 목표를 정하는 방법이다. 사용자가 무엇을 신경 쓰는지에서 출발한다. 평균 대신 백분위수를 쓴다. 처음에는 느슨하게 시작해 점차 좁혀 간다. 숫자를 정한 근거가 실험인지 관찰인지 문서에 남긴다.
4. 지도 타일 표시 시간에 대한 논문, 지도 SDK 문서, 수색 구조 앱의 공개 목표값은 찾지 못했다. 따라서 근거는 일반 응답 시간 연구와 플랫폼 지침에서 빌려 와야 한다.
5. "5초"와 같은 숫자를 쓰는 1차 출처는 둘이다. Google은 Android vitals에서 콜드 스타트 5초 이상을 "과도함"으로 분류한다. RAIL 모델에서는 첫 로드 목표를 "중급 휴대폰과 느린 3G에서 5초 이하"로 둔다. 둘 다 좋은 목표가 아니라 나쁨의 경계이거나 최악 조건의 목표다.
6. 더 엄격한 쪽 근거가 더 많다. Google은 LCP 기준으로 75번째 백분위수에서 2.5초 이하를 "좋음", 4초 초과를 "나쁨"으로 본다. Android vitals에서는 웜 스타트 2초, 핫 스타트 1.5초 이상을 과도하다고 본다. RAIL 모델에서는 재방문 로드를 2초 미만으로 둔다. Nielsen과 Card는 1초를 생각의 흐름이 끊기지 않는 한계로 본다.
7. 오프라인 패키지에서 지도 타일을 읽을 때는 네트워크를 거치지 않으므로 "느린 3G 첫 로드"보다 "재방문 로드"나 "웜 스타트" 조건에 가깝다(이 판단은 조사자의 추론이다). 그렇다면 5초는 상한(나쁨 경계)으로, 2~2.5초는 좋음 목표로 나누어 두는 방식이 출처들과 맞는다.
8. 10초를 넘으면 사용자는 주의를 잃는다(Nielsen, Card, RAIL 공통). 2~10초 대기에는 진행 표시가 필요하다는 것이 Nielsen의 지침이다.
9. Android TTFD 정의에서는 시작점을 사용자 동작(실행 intent)으로 본다. 이 정의를 따르면 사건 진입은 사용자가 사건 카드를 누른 순간부터 재는 편이 출처와 맞는다.

## 사용자 결정

- 날짜: 2026-12-23
- **목표 기준**: 지도 타일과 사건 전체 구역이 모두 보일 때까지 2.5초 이하면 좋음, 4초를 넘으면 나쁨으로 정했다. 근거는 Google의 LCP 기준이다. 2026-12-19에 정한 "사건 화면이 열린 뒤 또는 수색 차수 전환이 앱에 반영된 뒤 5초" 기준은 이 기준으로 바꿨다.
- **측정 시작 시각**: 사건 진입은 사용자가 사건 카드를 누른 순간부터 잰다. 수색 차수 전환은 사용자가 누르는 동작이 없으므로 지금처럼 수색 차수 전환이 앱에 반영된 때부터 잰다.
- **판정 방법**: 판정은 각 10회 측정의 75번째 백분위수(빠른 순서로 8번째 값)로 한다. 2026-12-23 조사 문서를 위키에 반영하는 중에 Google LCP 기준에 맞춰 정했다.
- **현재 측정값과 후속 조치**: 2026-12-22 측정(문제 해결 기록 45)에서는 사건 진입이 사건 화면이 열린 뒤 2.27~3.25초, 진입 검사 시작부터 5.31~7.24초였다. 사건 카드를 누른 순간부터 잰 값은 아직 없다. 수색 차수 전환은 앱에 반영된 뒤 6.95초와 7.23초였다. 새 기준으로는 둘 다 4초를 넘어 나쁨에 해당한다. 사건 진입과 수색 차수 전환에는 진입 검사의 manifest 요청, 수색 차수 목록 요청, 근무 목록 요청을 차례로 기다리는 같은 원인이 있어 Issue #114에서 함께 다룬다.

## 근거

### 1. Google SRE 책

출처는 sre.google의 SRE Book과 Site Reliability Workbook 웹 원문이다.

**SRE Book, Service Level Objectives**
URL: https://sre.google/sre-book/service-level-objectives/

- 100 ms는 예시이고 임의의 값이다(Objectives 절): "you can say that you want the average latency per request to be under 100 milliseconds" / "100 milliseconds is obviously an arbitrary value, but in general lower latency numbers are good."
- 사용자 체감 지연의 기준선은 숫자 없이 다른 자료로 넘겨져 있다: "user-experienced latency above certain values actually drives people away" / "see "Speed Matters" [Bru09] for more details."
- 백분위수 SLO 예시(1 ms, 10 ms, 100 ms): "90% of `Get` RPC calls will complete in less than 1 ms." / "99.9% of `Get` RPC calls will complete in less than 100 ms."
- 사용자 관심에서 출발한다(Objectives in Practice 절): "Start by thinking about (or finding out!) what your users care about, not what you can measure."
- 현재 성능을 그대로 목표로 삼지 않는다(Choosing Targets 절): "adopting values without reflection may lock you into supporting a system that requires heroic efforts to meet its targets"
- 느슨하게 시작해 좁힌다(Perfection can wait): "It's better to start with a loose target that you tighten than to choose an overly strict target that has to be relaxed when you discover it's unattainable."
- 평균보다 백분위수를 쓴다: "We generally prefer to work with percentiles rather than the mean (arithmetic average) of a set of values."
- 이 앱에서의 의미: 5초를 SRE Book의 권장값으로 들 수 없다. 대신 현장 경찰관이 체감하는 지점에서 출발해 목표를 정하고, 평균 대신 백분위수를 쓰는 원칙을 참고할 수 있다.

**Site Reliability Workbook, Implementing SLOs**
URL: https://sre.google/workbook/implementing-slos/

- 5 s가 나오는 유일한 곳은 요청 종류별 예시 표(Table 2-7, Grading Interaction Importance)다: "Interactive (i.e., requests that block page load) | 90% of requests complete in 100 ms" / "CSV download | 90% of downloads start within 5 s"
- 여러 단계 SLO 예시(A Worked Example): "if 90% of users' requests return within 100 ms, but the remaining 10% take 10 seconds, many users will be unhappy." / "90% of requests are faster than 100 ms, and 99% of requests are faster than 400 ms."
- 예제 측정값에서 만든 시작 SLO: "90% of requests < 450 ms", "99% of requests < 900 ms" (90번째 백분위수 432 ms, 99번째 891 ms를 반올림한 값).
- 반올림 폭 50 ms의 이유도 서비스마다 다르다고 적혀 있다(각주 5): "50 ms because users are unlikely to perceive a 50 ms change in latency, but the appropriate window obviously depends on the service and the users." / "A reporting service will be different from a real-time game."
- 현재 성능에서 정하는 것은 다른 정보가 없을 때의 출발점이다: "we advise against picking an SLO based upon current performance, because this can commit you to unnecessarily strict SLOs." / "your current performance can be a good place to start if you don't have any other information, and if you have a good process for iterating in place."
- 처음부터 맞을 필요는 없다: "Your first attempt at an SLI and SLO doesn't have to be correct."
- 숫자의 근거를 남긴다: SLO 문서에 숫자를 정한 이유와 "whether they were derived from experimental or observational data"를 적으라고 권한다.
- 이 앱에서의 의미: 유일하게 나오는 5 s는 CSV 다운로드 시작 예시이므로 수색 지도 첫 표시 기준이 아니다. 목표를 정할 때는 숫자의 근거가 실험인지 관찰인지 문서에 남기고, 측정 결과를 보며 다듬어 가는 절차를 따를 수 있다.

**Site Reliability Workbook, SLO Engineering Case Studies**
URL: https://sre.google/workbook/slo-engineering-case-studies/

- ms나 초 단위 숫자는 없다. 백분위수 정책만 있다(The Home Depot 사례): "At minimum, services needed to hit a 90th percentile target;" / "user-facing services had a preferred target of 95th and/or 99th percentile."
- 지연 목표는 서비스마다 정하게 했다: "We let each service define its SLO for latency and determine where to best measure it."
- 잘 알려진 UX 응답 시간 기준 여부: 위 세 페이지에는 Nielsen의 0.1초, 1초, 10초 같은 UX 응답 시간 기준이 없다. SRE Book에는 "Speed Matters" [Bru09]가 언급만 되어 있고 숫자는 적혀 있지 않다. 그 밖의 UX 기준은 SRE 책에 없다(not in the SRE books).
- 이 앱에서의 의미: 지연 목표 숫자와 측정 지점은 서비스 특성에 맞게 직접 정해야 한다. 수색 지도의 측정 시작 시각과 기준값도 이 앱의 사용 흐름에 맞춰 정하는 편이 맞다.

### 2. 고전 HCI 응답 시간 연구

**Nielsen, "Response Times: The 3 Important Limits" (1993, 저서 Usability Engineering 5장 발췌)**
URL: https://www.nngroup.com/articles/response-times-3-important-limits/

- "0.1 second is about the limit for having the user feel that the system is reacting instantaneously."
- "1.0 second is about the limit for the user's flow of thought to stay uninterrupted." 지연을 알아채고 "the user does lose the feeling of operating directly on the data."
- "10 seconds is about the limit for keeping the user's attention focused on the dialogue."
- 2~10초 작업: "For reasonably fast operations, taking between 2 and 10 seconds, a true percent-done indicator may be overkill." 대신 바쁨 표시를 권한다.
- 10초 초과: "percent-done progress indicators should be used for operations taking more than about 10 seconds."
- 출처: "The basic advice regarding response times has been about the same for thirty years" 라고 쓰고 Miller(1968)와 Card 외(1991)를 인용했다.
- 이 앱에서의 의미: 5초는 1초와 10초 사이에 있다. 사용자는 기다림을 느끼지만 화면을 떠나지는 않는 구간이다. 이 구간이면 수색 지도 영역에 로딩 표시를 보여야 한다.

**Card, Robertson, Mackinlay, "The Information Visualizer: An Information Workspace" (CHI '91, pp. 181-186)**
URL: https://courses.ischool.berkeley.edu/i213/s99/Readings/p181-card.pdf (PDF 본문에서 텍스트를 추출해 읽었다)

- Table 3 "HUMAN TIME CONSTANTS": "Perceptual processing .1 s", "Immediate response 1s", "Unit task 10 s".
- 즉각 반응: "A person can make an unprepared response to some stimulus within about a second." 저자들은 "we attempt to have agents provide status feedback at intervals no longer than this constant."
- 단위 작업: "we seek to make it possible for the user to complete some elementary task act within 10 sec (say, 5-30 sec)".
- 이 앱에서의 의미: 수색 지도를 열고 지형과 사건 전체 구역을 확인하는 일을 하나의 단위 작업으로 보면 10초(5~30초)가 상한이다. 1초 안에는 상태를 알리는 표시가 떠야 한다.

**Miller, "Response time in man-computer conversational transactions" (AFIPS Fall Joint Computer Conference 1968, pp. 267-277)**
원문 PDF(https://www.iamue.com/wp-content/uploads/2017/08/50720267.pdf)는 두 번 시도했지만 서버에서 응답이 오지 않아 읽지 못했다. 아래는 원문을 인용한 다른 1차 연구자 자료다.

- Shneiderman, "Response Time and Display Rate in Human Performance with Computers", ACM Computing Surveys 16(3), 1984. URL: https://www.cs.umd.edu/users/ben/papers/Shneiderman1984Response.pdf
  - "the frequently mentioned 2-second limit [Miller 1968] seems appropriate for many tasks."
  - "Miller [1968] ... reports that 75 percent of subjects tested could perceive 8 percent of variations in time for time periods in the interval 2-4 seconds."
- Scholz, Graefe, Prinz, "How Participants Respond to Computer Delays" (arXiv 2401.03751). URL: https://arxiv.org/html/2401.03751v1
  - "the process should ideally be faster than four seconds, preferably two."
  - "in some cases (e. g., when a new task is requested), it can take up to fifteen seconds without this being perceived"
  - "Miller emphasizes that all times are based on his experience as behavioral psychologist"
- Google의 web.dev Core Web Vitals 기준 설명(https://web.dev/articles/defining-core-web-vitals-thresholds)에도 Miller의 인용이 있다: 지연은 "will seriously change their character if response delays are greater than two seconds."
- 이 앱에서의 의미: Miller의 2초는 대화형 응답의 기준이다. "새 작업을 요청할 때는 15초까지 괜찮다"는 구분도 있다. 수색 지도를 여는 일은 새 작업을 시작하는 쪽에 가깝다. 다만 Miller 본인이 실험이 아니라 경험에서 나온 값이라고 밝혔다.

### 3. 플랫폼 지침

**Android vitals, App startup time**
URL: https://developer.android.com/google/play/vitals/launch-time

- "Android vitals considers the following startup times for your app excessive:"
  - "Cold startup takes 5 seconds or longer."
  - "Warm startup takes 2 seconds or longer."
  - "Hot startup takes 1.5 seconds or longer."
- "Android vitals uses the time to initial display (TTID) metric."
- 이 앱에서의 의미: 5초는 Google이 "과도함"으로 경고하는 경계이고 좋은 목표는 아니다. 또한 앱 프로세스 시작부터 첫 프레임까지(TTID)를 재는 기준이다. 앱 안에서 화면을 옮기고 수색 지도 내용을 채우는 시간과는 다르다.

**Android developers, App startup time (TTID와 TTFD)**
URL: https://developer.android.com/topic/performance/vitals/launch-time

- "TTID is the time it takes to display the first frame, and TTFD is the time it takes for the app to become fully interactive."
- "TTFD is the time elapsed from when the system receives the app launch intent to when `reportFullyDrawn` is called."
- "If either of these is too long, the user might exit your app before it even fully loads."
- 이 앱에서의 의미: 문서에는 TTFD의 숫자 목표가 없다. 지도 타일과 사건 전체 구역이 보인 시점은 TTFD와 같은 성격의 지표다(주요 내용이 비동기로 채워진 시점). TTFD의 시작점은 사용자 동작(실행 intent)이다. 이 정의를 따르면 사건 진입의 측정 시작점은 사용자가 사건 카드를 누른 순간이 된다. "사건 화면이 열린 뒤"부터 재는 방식과는 다르다.

**web.dev, RAIL 모델**
URL: https://web.dev/articles/rail

- "Currently, a good target for first loads is to load the page and be interactive in 5 seconds or less" ... "on mid-range mobile devices with slow 3G connections."
- "For subsequent loads, a good target is to load the page in under 2 seconds."
- 지각 구간: "Beyond 1000 milliseconds (1 second), users lose focus on the task they are performing." "Beyond 10000 milliseconds (10 seconds), users are frustrated and are likely to abandon tasks."
- 같은 글에는 Core Web Vitals가 "the recommended approach for defining performance goals over RAIL" 이라고 적혀 있다.
- 이 앱에서의 의미: 5초의 가장 직접적인 출처다. 그러나 이 5초는 느린 3G에서 처음 받는 웹 페이지 기준이다. 이미 받아 둔 오프라인 패키지에서 읽는 경우는 "subsequent loads"의 2초에 더 가깝다. 또한 Google은 RAIL보다 Core Web Vitals를 권장한다.

**web.dev, Largest Contentful Paint (LCP)**
URL: https://web.dev/articles/lcp

- "sites should strive to have Largest Contentful Paint of 2.5 seconds or less."
- 그림 설명: "poor values are greater than 4.0 seconds."
- "a good threshold to measure is the 75th percentile of page loads, segmented across mobile and desktop devices."

**web.dev, Defining the Core Web Vitals metrics thresholds**
URL: https://web.dev/articles/defining-core-web-vitals-thresholds

- 기준: "Our primary goal is to optimize for the user and their quality of experience." 그리고 "we require that these thresholds are achievable for existing content on the web."
- 1초 후보에 대해: "less than 10% of origins meet the 1 second threshold." 결론은 "2.5 seconds is a reasonable "good" threshold, and 4 seconds is a reasonable "poor" threshold."
- 백분위수: "the 75th percentile strikes a reasonable balance."
- 이 앱에서의 의미: LCP는 화면의 가장 큰 내용이 그려진 시점이다. 수색 지도 화면에서는 지도 타일이 그 내용에 해당한다. Google은 HCI 연구로 후보 범위(1~3초)를 잡았다. 이어 실제로 달성할 수 있는지 데이터로 좁히고, 75번째 백분위수로 판정하도록 기준을 정했다. 이 방법은 SRE 책의 "사용자 요구에서 출발하고 백분위수로 잰다"는 방향과 같다.

**Google, The Need for Mobile Speed (2016-09-08)**
URL: https://blog.google/products/admanager/the-need-for-mobile-speed/

- "53% of visits are likely to be abandoned if pages take longer than 3 seconds to load"
- 근거 자료: "Aggregated, anonymized Google Analytics data from a sample of mWeb sites opted into sharing benchmark data" (3.7K 사이트, 2016년 3월).
- 이 앱에서의 의미: 광고 사업 맥락의 모바일 웹 이탈 통계다. 업무로 앱을 써야 하는 현장 경찰관은 이탈할 수 없으므로 직접 적용하기 어렵다. 참고로만 둔다.

### 4. 지도 전용 자료

**Mapbox GL JS performance 문서**
URL: https://docs.mapbox.com/help/troubleshooting/mapbox-gl-js-performance/

- "The performance of your Mapbox GL JS maps can be measured as render time, source update time, or layer update time."
- 초나 밀리초 단위의 목표값은 없다.
- 이 앱에서의 의미: 지도 성능을 렌더링 시간, source 갱신 시간, layer 갱신 시간으로 나누어 재는 관점은 참고할 수 있다. 다만 첫 표시 목표값의 근거로는 쓸 수 없다.

**Google Maps Platform Optimization Guide**
URL: https://developers.google.com/maps/optimization-guide

- 지도 로드나 첫 표시 시간의 숫자 목표는 없다. 시간 관련 숫자는 재시도 간격의 변수 `S`뿐이다.
- 이 앱에서의 의미: 지도 플랫폼 공식 최적화 문서에도 첫 표시 목표값은 없어 근거로 쓸 수 없다.

**Netek 외, "Performance Testing on Vector vs. Raster Map Tiles: Comparative Study on Load Metrics", ISPRS IJGI 9(2):101, 2020**
URL: https://www.mdpi.com/2220-9964/9/2/101

- 전체 지도 로드 시간을 "final tile load time - start time of the first request" 로 정의하고 측정했다.
- 측정 결과 예: "A delay of about three seconds was observed in zooming out three zoom-levels." 라벨과 폰트가 "extended the total map loading time by up to 2500 ms."
- 사용자가 받아들일 수 있는 시간이나 Nielsen 같은 기준값은 다루지 않았다.
- 이 앱에서의 의미: "첫 요청부터 마지막 타일까지"라는 측정 정의는 빌려 쓸 수 있다. 목표값의 근거는 아니다.

지도 타일 지연과 사용자 만족도를 직접 잰 연구는 찾지 못했다. 검색 결과에 체코의 웹 지도 서비스 성능 연구(ResearchGate 220963782) 저자들이 "허용 응답 시간 상한 10초"를 썼다는 요약이 있었다. 그러나 페이지에서 403 응답이 돌아와 원문은 확인하지 못했다.

## 레퍼런스 앱

| 앱 | 공개된 지도 로드 또는 오프라인 표시 시간 목표 | 확인한 내용 |
|---|---|---|
| CalTopo/SARTopo | 찾지 못함 | 오프라인 모드 소개 글(https://blog.caltopo.com/2025/08/25/new-feature-offline-mode/)에는 숫자 없이 "immediately display map layers without trying to pull them from the online server (no lag time!)" 라고만 적혀 있다. 같은 글 댓글에서 CalTopo 직원은 "In the past, the app would still try to reach out online first, which could slow down layer loading." 이라고 답했다. 통신이 약할 때 서버를 먼저 시도하면 오프라인 지도가 늦어진다는 문제는 이 프로젝트의 문제와 같은 종류다. |
| ATAK | 찾지 못함 | 검색에서 TAK 공식 문서나 조달 규격의 표시 시간 요구는 나오지 않았다. tak.gov 문서는 직접 열어 보지 않았다. |
| Gaia GPS | 찾지 못함 | 2020-01-28 글 "Easy to Read, Tiny to Download: The All New Gaia Topo"(https://blog.gaiagps.com/?p=2714)에는 다운로드 시간 비교(예: Washington State 28분 20초에서 9분 21초)만 실려 있다. 지도 표시 속도에 대한 주장이나 목표는 없다. |
| Google Maps 앱 | 찾지 못함 | 앱 자체의 표시 시간 목표는 공개 자료에서 찾지 못했다. Maps Platform 개발자 문서에도 숫자 목표가 없다(위 4절). |

## 확인하지 못한 것

- SRE Book과 Site Reliability Workbook의 다른 장(Monitoring Distributed Systems, Handling Overload, Alerting on SLOs 등)은 읽지 않았다. 다만 지연 목표를 다루는 본론은 위 세 장이다.
- SRE Book에 인용된 "Speed Matters" [Bru09] 원문은 SRE 책 밖이라 읽지 않았다.
- SRE 책 페이지 본문은 WebFetch 요약 모델을 거쳐 읽었다. 인용문은 원문 그대로 다시 요청해 확인했지만, 표와 각주의 줄바꿈은 원문과 다를 수 있다.
- Miller(1968) 원문: iamue.com PDF 서버에서 두 번 모두 응답이 오지 않아 읽지 못했다. Miller의 2초, 4초, 15초 구분은 Shneiderman(1984), Scholz 외(arXiv), web.dev의 인용으로만 확인했다. 원문의 17가지 상황별 표는 읽지 못했다.
- 체코 웹 지도 서비스 성능 연구(ResearchGate 220963782)의 10초 상한: 403 응답으로 원문을 읽지 못했다.
- CalTopo 커뮤니티 글 "Tile loading performance": 403 응답으로 원문을 읽지 못했다(검색 요약에는 사용자가 "~6-10 seconds" 지연을 보고했다는 내용이 있었다).
- ATAK: tak.gov와 TAK Product Center 문서는 열어 보지 않았다.
- CHI나 지도학 학술지에서 지도 지연과 만족도를 다룬 연구를 체계적으로 검색하지는 않았다. 일반 검색 두 번에서 나오지 않았다는 뜻이다.

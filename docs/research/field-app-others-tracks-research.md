# 현장 앱에서 다른 사람의 이동 경로를 보여 주는 범위: SAR 지도 앱 조사

조사일: 2026-12-01. 제품사의 공식 문서, 도움말, 교육 자료와 공개 소스만 대조했다. 공식 자료를 열지 못하고 검색 결과나 커뮤니티 글만 확인한 내용은 해당 문장에 따로 표시한다. 이 문서는 외부 제품의 공개 동작을 정리한 기록이다. 수리맵의 표시 규칙을 정하는 결정 기록이 아니다.

조사 계기는 지도 캐시의 큰 행을 읽는 곳에서 앱이 강제 종료된 일이다. 그 수색 차수에는 수색 경로 482개, 경로 좌표 339,119개가 있었다. 큰 행은 수색 차수 전체의 수색 경로 응답으로 추정한다. 현재 위치와 전체 이력을 나눠 조회하는 구조는 [실시간 지도 캐시와 증분 동기화 조사](live-map-cache-and-incremental-sync.md)에서, 재연결 뒤 복구 시간은 [오프라인 동기화와 복구 시간 비교 조사](offline-sync-recovery-benchmarks.md)에서 다뤘다. 이 문서는 그 내용을 반복하지 않는다. 이 문서는 현장 사용자의 모바일 앱이 **다른 사람의 경로를 어디까지 보여 주는지**만 다룬다.

이 문서에서 쓰는 구분은 다음과 같다.

- **(a) 다른 사람의 실시간 위치와 짧은 꼬리**: 지금 위치 점과 최근 몇 개 위치를 이은 선이다.
- **(b) 다른 사람의 전체 경로 이력**: 수색 시작부터 기록된 이동 경로 전체다.
- **(c) 본인 경로**: 그 앱 사용자가 직접 기록한 경로다.

## 한 줄 결론

CalTopo와 ATAK에서는 (a)와 (b)를 다른 기능으로 나눈다. ArcGIS Field Maps에서는 현장 사용자에게 본인 경로만 보인다. CalTopo, ArcGIS, ATAK에서는 (b)를 보여 줄 때 지도 범위, 권한, 사용자 선택 가운데 하나 이상으로 범위를 좁힌다. SarSys에서 확인한 것은 최근 10개 위치의 꼬리다. D4H 도움말에는 (b)가 없다. SARTrack에서 (b)를 어디까지 볼 수 있는지는 확인하지 못했다. 사건 전체 기간의 모든 사람 경로를 현장 앱에 기본으로 내려받아 그리는 사례는 공개 자료에서 찾지 못했다.

## 앱별 비교

| 앱 | (a) 다른 사람 실시간 위치 | (b) 다른 사람 전체 경로 | 기본값과 권한 | 오프라인 | 데이터 크기 관리 | 출처 |
| --- | --- | --- | --- | --- | --- | --- |
| CalTopo (SARTopo) | Shared Locations 오버레이로 팀원 위치 점을 본다. 점을 누르면 이전 궤적을 볼 수 있다. | 같은 지도에 기록된 앱 트랙은 그 지도를 연 사람 모두에게 보인다. | 소속 팀, 하위 팀, 임시 팀의 공유 위치가 기본으로 표시된다. 위치 공유는 Update 이상 권한이 필요하다. 폴더마다 지도 열 때 표시 여부를 정한다. | 공유 위치는 통신이 있어야 보인다. 본인 기록 트랙은 휴대폰에 저장했다가 통신이 돌아오면 동기화한다. | 공유 위치를 지도에 기록하면 3000점 초과나 마지막 갱신 뒤 24시간에서 기록이 멈춘다. 교육 자료는 수색 차수별 작업 지도와 옛 트랙 폴더 숨김을 권한다. | [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking), [Scaling up](https://training.caltopo.com/firstresponse/course/scale) |
| ArcGIS Field Maps와 Track Viewer | 현장 사용자는 본인 위치만 본다. | 현장 사용자는 본인 경로만 본다. 다른 사람 경로는 Track Viewer의 트랙 뷰로 본다. | 다른 사람 경로를 보려면 View location tracks 권한과 트랙 뷰 접근이 모두 필요하다. 이 권한은 기본으로 관리자에게만 있다. | 본인 경로는 기기에 저장된 범위에서 통신 없이 볼 수 있다. 트랙 뷰를 넣은 지도의 오프라인 사용은 확인하지 못했다. | 업로드된 본인 위치는 72시간이 지나면 기기에서 지운다. 표시 기간을 필터로 고른다. 품질 낮은 점은 선 생성에서 뺀다. | [Share location](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android), [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html) |
| ATAK (ATAK-CIV) | 연결된 TAK 사용자의 위치를 본다. 노드마다 브레드크럼을 켜면 꼬리가 그려진다. | 기본 화면에는 없다. Track Search로 TAK 서버에서 특정 사용자 경로를 찾아 받을 수 있다. | 다른 노드의 브레드크럼은 사용자가 노드마다 켠다. 본인 트랙 기록은 기본으로 켜져 있다. | 다른 노드 브레드크럼은 앱이 받은 위치로 기기에서 만든다. 서버 조회 경로는 기기 DB에 저장된다. | 화면의 브레드크럼은 기본 200개, 최대 500개까지만 남긴다. 2m보다 덜 움직이면 새 점을 찍지 않는다. 기기 DB의 경로는 경로 날짜 기준 30일 뒤 자동으로 지운다. | [atak-civ 소스](https://github.com/TAK-Product-Center/atak-civ/tree/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/track) |
| SarSys (DISCOOS 오픈소스) | 단위와 인원의 위치와 꼬리를 그린다. | 앱 지도 레이어는 최근 10개 위치만 선으로 잇는다. | 꼬리 표시 옵션의 기본값은 켜짐이다. | 확인하지 못했다. | 꼬리를 최근 10개 위치로 자른다. | [unit_layer.dart](https://github.com/DISCOOS/sarsys-app/blob/cc42c24a98f18143487ea65b0794473678324edc/lib/features/mapping/presentation/layers/unit_layer.dart) |
| SARTrack 앱 | 작전의 팀이 앱 지도에 보인다. | 트랙을 켜고 끌 수 있다고만 적혀 있다. 범위는 확인하지 못했다. | 확인하지 못했다. | 현장 WiFi의 로컬 DB 서버에 붙어 인터넷 없이 동기화한다. | 확인하지 못했다. | [SARTrack App](https://www.sartrack.co.nz/AndroidApp.html), [App help](https://www.sartrack.co.nz/AppHelp.html) |
| D4H Incident Management | 모바일 앱은 위치를 공유 중인 모든 사람을 보여 준다. | 제공하지 않는다. 트랙 로그는 베타 종료 뒤 유료 추가 기능으로 예고됐다. | 계정 소유자가 기능을 켠다. 사용자가 1, 4, 8시간 중 공유 시간을 고른다. | 확인하지 못했다. | 공유 시간이 끝나면 공유가 자동으로 멈춘다. | [Live Location 도움말](https://help.d4h.com/article/755-tracking-personnel-using-live-location) |
| OsmAnd Tracker | 공유받은 연락처의 위치와 이동 선을 본다. | 날짜별 Timeline으로 공유받은 위치를 본다. | 백그라운드 수집(Monitoring)은 사용자가 켜야 한다. | 확인하지 못했다. | 위치 이력 보관 시간을 5분에서 24시간 사이로 정한다. | [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/) |
| Gaia GPS | 실시간 위치 공유 기능이 없다고 안내한다(검색 결과로만 확인). | 해당 없음 | 해당 없음 | 해당 없음 | 해당 없음 | [Gaia GPS 도움말](https://help.gaiagps.com/hc/en-us/articles/360048679934-Can-I-share-my-current-location-with-someone-Can-I-use-Gaia-GPS-as-an-emergency-beacon) |

## 1. CalTopo (SARTopo)

### 실시간 위치와 기록 트랙은 다른 기능이다

CalTopo 교육 자료는 위치 추적을 두 종류로 나눈다. 첫째는 팀원이 앱으로 트랙을 특정 지도에 기록하는 방식이다. 이 방식은 이동 기록을 빠짐없이 남기지만 그 트랙은 한 지도에서만 보인다. 둘째는 Shared Locations 오버레이다. 이 오버레이는 지도에 속하지 않아 모든 팀 지도에서 위치를 보여 준다. 보고 사이를 직선으로 잇기 때문에 보고가 끊기면 실제 이동 경로가 남지 않는다. 그래서 많은 팀이 두 방식을 함께 쓴다고 설명한다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)

### 다른 사람의 실시간 위치 (a)

- 소속된 팀, 하위 팀, 임시 하위 팀의 공유 위치가 기본으로 표시된다. 드롭다운으로 특정 팀만 골라 볼 수 있다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)
- 위치 공유는 팀 구성원만 쓸 수 있고 Update 이상 팀 권한이 필요하다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)
- 공유 위치를 보려면 오버레이를 켜고 통신이 연결돼 있어야 한다. 오프라인 사용 문서도 공유 위치를 통신이 있을 때만 쓸 수 있는 실시간 데이터로 분류한다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking), [Offline Use](https://training.caltopo.com/all_users/mobile/offline)
- 위치 점을 누르면 이름, 좌표, 마지막 갱신 시각과 함께 이전 궤적을 볼 수 있다. 이전 궤적을 얼마나 오래 보여 주는지는 문서에 없다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)
- 공유 위치를 Record to Map으로 지도에 기록하면 Live Tracks 폴더의 선 객체가 된다. 직접 멈추지 않으면 마지막 위치 갱신 뒤 24시간이 지나거나 점이 3000개를 넘을 때 기록이 멈춘다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)

### 다른 사람의 전체 경로 (b)와 본인 경로 (c)

- 저장된 지도에 기록 중인 트랙은 통신이 있으면 거의 실시간으로 올라간다. 그 지도를 보는 사람은 모두 그 트랙을 볼 수 있다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)
- 지도에 트랙을 기록하려면 그 지도에 Update 이상 권한이 있어야 한다. [Live Team Tracking](https://training.caltopo.com/all_users/team-accounts/team-tracking)
- 통신이 없으면 트랙은 휴대폰에 저장되고 통신이 돌아오면 자동으로 동기화된다. [Recording Tracks](https://training.caltopo.com/all_users/mobile/tracks)
- 오프라인 모드에서도 앱은 새 지도 객체와 트랙을 서버로 보내려고 시도한다. 지도가 공유돼 있으면 다른 사람이 더한 객체로 지도를 갱신한다. [Offline Use](https://training.caltopo.com/all_users/mobile/offline)
- 앱은 트랙을 기록할 때 스무딩을 하지 않는다. 기록 간격은 30초에서 2.5초 사이에서 고른다. [Recording Tracks](https://training.caltopo.com/all_users/mobile/tracks)

### 현장 앱의 데이터 양을 줄이는 방법

CalTopo는 제품 제한보다 운영 방법으로 현장 앱의 데이터 양을 관리하라고 교육한다.

- 교육 과정은 대규모 수색에서 수색 차수마다 작업 지도를 따로 복사하라고 권한다. 전체 수색 데이터를 주면 현장 앱이 지도 객체 양에 압도될 수 있다고 설명한다. 지상 팀에게 지난 8개 수색 차수의 트랙까지 보여 줄 필요는 없을 것이라고 적었다. 현장 팀은 그날의 작업 지도에 기록하고, 정리한 데이터만 주 지도에 옮긴다. [Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale)
- 같은 교육은 데이터가 많은 지도가 느려진다고 설명한다. 대책으로 폴더를 지도 열 때 표시하지 않도록 설정하라고 권한다. 연습 과제도 수색 차수별 트랙 폴더를 지도 열 때 불러오지 않게 설정하도록 요구한다. [Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale)
- 트랙 관리 교육은 트랙이 가장 가치 있는 정보지만 정리하지 않으면 지도를 쓸 수 없게 만든다고 설명한다. 수색 차수마다 새 폴더를 쓰라고 권한다. 항공 트랙은 지도를 덮어 버리므로 별도 폴더에 두고 지도 열 때 불러오지 않게 하라고 권한다. [Managing Tracks and Field Data](https://training.caltopo.com/firstresponse/course/tracks)
- 폴더의 지도 열 때 표시 기본값은 모바일 앱에서도 설정할 수 있다. 새 폴더는 지도 열 때 불러오도록 기본 설정돼 있다. [Folders, Bulk Ops, and Data Management](https://training.caltopo.com/all_users/objects/folders)
- 교육 자료는 현장 인원에게 공유 위치 오버레이를 켤지 브리핑에서 정해 주라고 권한다. [Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale)

## 2. ArcGIS Field Maps와 Track Viewer

### 현장 사용자는 본인 경로만 본다

- 위치 공유를 켜도 현장 사용자는 본인 위치만 본다. 다른 사람의 위치를 보려면 추가 권한이 필요하다. [Enable location sharing](https://doc.esri.com/en/arcgis-field-maps/latest/prepare-maps/enable-location-sharing.html)
- 트랙 뷰 문서도 현장 사용자는 본인 트랙만 볼 수 있다고 적었다. 관리자가 아닌 감독자나 현장 팀 관리자가 다른 사람의 트랙을 볼 때 트랙 뷰를 쓴다. [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html)
- 같은 기기를 나중에 쓰는 다른 사용자는 이전 사용자의 위치 데이터에 접근하지 못한다. [Enable location sharing](https://doc.esri.com/en/arcgis-field-maps/latest/prepare-maps/enable-location-sharing.html)

### 다른 사람 경로는 권한과 트랙 뷰로 연다

- 트랙 뷰는 정한 현장 사용자 묶음의 마지막 위치와 트랙을 담는다. 관리자가 Track Viewer 웹 앱에서 포함할 현장 사용자와 볼 수 있는 사람(track viewer)을 정한다. [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html)
- 트랙을 보려면 View location tracks 권한과 Join organizational groups 권한이 모두 필요하다. View location tracks 권한은 기본으로 관리자에게만 있고 사용자 지정 역할에 더할 수 있다. [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html)
- Track Viewer에서는 기간, 현장 사용자, GPS 정확도 등으로 거른다. 문서 예시 화면은 최근 8시간 트랙만 거른 상태다. 강조하지 않은 사용자의 트랙은 회색으로 보인다. [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html)
- 트랙 뷰의 hosted feature layer view를 다른 지도나 앱에 넣을 수 있다. [Create track views](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html) 이 레이어를 넣은 지도를 Field Maps 모바일에서 열 때의 동작과 오프라인 지원은 공식 문서에서 확인하지 못했다.

### 본인 경로의 기기 보관과 표시 범위 (c)

- 현장 사용자는 기기에 저장된 범위의 트랙을 Field Maps 앱에서 볼 수 있다. 통신이 있든 없든 볼 수 있다. [Share location](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android)
- 오프라인에서 기록한 위치는 올릴 수 있을 때까지 기기에 계속 보관한다. 올라간 위치 중 72시간이 지난 것은 기기에서 지운다. [Share location](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android)
- My tracks 레이어의 Filter에서 표시할 기간을 고른다. 고른 기간은 같은 기기의 다른 모바일 앱에도 적용된다. [Share location](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android)
- 모든 점을 기록하고 올리지만 품질이 낮은 점은 트랙 선을 만들 때 쓰지 않는다(smart rendering). 사용자가 이 기능을 끄면 모든 점을 선에 넣는다. [Share location](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android)
- ArcGIS Online은 위치 트랙을 30일 동안 보관한다. [Track layers](https://doc.esri.com/en/arcgis-online/latest/reference/use-tracks.html)

## 3. ATAK (ATAK-CIV)

공식 사용자 가이드 PDF는 텍스트를 추출하지 못했다. 아래는 TAK Product Center의 공개 소스를 커밋 `9f6893dd657feacc35ec5de03dad721c2e44170e`에 고정해 읽은 결과다. 실제 앱을 설치해 확인하지 않았다.

### 다른 노드의 꼬리는 사용자가 켠 노드에만 생긴다 (a)

- `BreadcrumbReceiver`는 본인과 사용자가 브레드크럼을 켠 노드의 위치를 기록한다고 주석에 적혀 있다. 노드마다 켜고 끄는 `TOGGLE_BREAD` 동작이 있다. [BreadcrumbReceiver.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/track/BreadcrumbReceiver.java)
- 화면의 브레드크럼 최대 개수 설정은 기본 200개이고 슬라이더 최대값은 500개다. 설정 설명은 "Max number of Bread Crumbs on-screen"이다. [bread_preferences.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/xml/bread_preferences.xml), [strings.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/values/strings.xml)
- `CrumbTrail`은 최대 개수를 넘으면 가장 오래된 점부터 화면에서 지운다. 오래된 점일수록 투명하게 그린다. [CrumbTrail.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/maps/CrumbTrail.java)
- 직전 점에서 설정 거리보다 덜 움직이면 새 점을 찍지 않는다. 기본 거리는 2m다. [CrumbTrail.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/maps/CrumbTrail.java)

### 전체 경로는 필요할 때 서버에서 찾는다 (b)

- Track History 화면에는 서버에서 트랙을 찾는 Track Search 기능이 있다. 서버 검색 결과는 연속한 점 사이가 설정 시간보다 벌어지면 별도 트랙으로 나눈다. 기본 간격은 10분이다. [strings.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/values/strings.xml)
- 서버에서 받은 트랙은 사용자와 시작 시각마다 한 번 기기 DB에 저장한다. 기기 DB의 트랙은 사용자가 지우거나 트랙 날짜 기준 30일이 지나면 자동으로 지운다고 주석에 적혀 있다. [CrumbDatabase.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/track/crumb/CrumbDatabase.java)
- 한 사용자의 트랙 목록을 불러올 때 전체 보기를 고르지 않으면 15개까지만 가져온다. 10분보다 짧고 100m보다 덜 움직인 임시 트랙은 숨길 수 있다. [CrumbDatabase.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/track/crumb/CrumbDatabase.java)

### 본인 경로 (c)

- 본인 트랙 기록(`toggle_log_tracks`)은 기본으로 켜져 있다. [bread_preferences.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/xml/bread_preferences.xml)
- 앱 시작 뒤 본인 트랙 전체를 화면에 계속 그리는 설정(`track_infinite`)은 기본으로 꺼져 있다. [bread_preferences.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/xml/bread_preferences.xml)

## 4. SarSys (DISCOOS 오픈소스)

SarSys는 GitHub 조직 DISCOOS의 공개 Flutter 앱이다. 같은 조직에 rodekors.org(노르웨이 적십자)용 로그인 저장소가 있다. [DISCOOS](https://github.com/DISCOOS) 저장소의 마지막 커밋은 2021-07-19이다. 실제 운영 여부는 확인하지 못했다. 커밋 `cc42c24a98f18143487ea65b0794473678324edc`에 고정해 읽었다.

- 단위 레이어와 인원 레이어는 꼬리 표시 옵션 `showTail`을 갖고 기본값은 `true`다. [unit_layer.dart](https://github.com/DISCOOS/sarsys-app/blob/cc42c24a98f18143487ea65b0794473678324edc/lib/features/mapping/presentation/layers/unit_layer.dart), [personnel_layer.dart](https://github.com/DISCOOS/sarsys-app/blob/cc42c24a98f18143487ea65b0794473678324edc/lib/features/mapping/presentation/layers/personnel_layer.dart)
- 꼬리는 위치 이력에서 최근 10개만 골라 선으로 잇는다. [unit_layer.dart](https://github.com/DISCOOS/sarsys-app/blob/cc42c24a98f18143487ea65b0794473678324edc/lib/features/mapping/presentation/layers/unit_layer.dart)
- 앱이 서버에서 위치 이력을 얼마나 받아 오는지와 전체 경로를 그리는 화면이 따로 있는지는 확인하지 못했다.

## 5. SARTrack

- SARTrack 앱은 현장 인원용이다. 앱은 조직의 SARTrack DB 서버에 연결해야 하고 혼자 쓸 수 없다. [SARTrack App](https://www.sartrack.co.nz/AndroidApp.html)
- 앱 지도는 작전의 팀, 객체, 수색 구역, 단서를 보여 준다. 트랙과 라벨은 켜고 끌 수 있다. [SARTrack App](https://www.sartrack.co.nz/AndroidApp.html)
- 과업 목록은 본인 팀의 과업을 먼저 보여 주고 수색 구역을 지도에 표시한다. [SARTrack App](https://www.sartrack.co.nz/AndroidApp.html)
- 앱은 WiFi에서 현장 로컬 DB 서버를 먼저 찾아 인터넷 없이 쓴다. 로컬 서버가 없으면 인터넷 서버에 연결한다. [App help](https://www.sartrack.co.nz/AppHelp.html)
- 위치 전송은 24시간이 지나면 계속할지 앱이 묻는다. [App help](https://www.sartrack.co.nz/AppHelp.html)
- 앱에서 트랙을 켰을 때 다른 팀의 전체 경로를 보여 주는지, 기본값이 무엇인지, 기간 제한이 있는지는 공개 문서에 없다.

## 6. D4H Incident Management

- 실시간 위치 공유는 베타 기능이고 계정 소유자가 켜야 한다. [Live Location 도움말](https://help.d4h.com/article/755-tracking-personnel-using-live-location)
- 사용자는 1시간, 4시간, 8시간 중 공유 시간을 고르고 그 시간이 끝나면 공유가 자동으로 멈춘다. [Live Location 도움말](https://help.d4h.com/article/755-tracking-personnel-using-live-location)
- 모바일 앱은 사건 소속과 관계없이 위치를 공유 중인 모든 사람을 보여 준다. 웹의 Map 모듈은 사건에 추가된 인원 중 공유 중인 사람만 보여 준다. 모바일 앱에는 아직 Map 모듈이 없다. [Live Location 도움말](https://help.d4h.com/article/755-tracking-personnel-using-live-location)
- 도움말에는 위치 이력이나 트랙 표시가 없다. D4H 블로그는 트랙 로그를 베타 종료 뒤 유료 추가 기능으로 예고했다. 출시 여부는 확인하지 못했다. [Critical Alerts, Live Location, and Mobile Inbox](https://www.d4h.com/blog/critical-alerts-live-location-and-mobile-inbox)

## 7. OsmAnd Tracker와 Gaia GPS

SAR 전용 앱은 아니지만 비교를 위해 확인했다.

- OsmAnd Tracker는 Telegram 실시간 위치로 연락처의 위치와 이동 선을 OsmAnd 지도에 보여 준다. Android에서만 쓸 수 있다. [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/)
- 위치 이력 보관 시간은 5분에서 24시간 사이로 정한다. 그 시간이 지난 연락처는 목록과 지도에서 숨긴다. [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/)
- 정해 둔 시간 동안 움직임이 없으면 위치를 오래된 것으로 보고 회색으로 표시한다. 이 시간은 1분에서 1시간 사이다. [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/)
- 백그라운드에서 연락처 위치를 모으는 Monitoring은 사용자가 켜야 한다. [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/)
- Gaia GPS 도움말은 다른 사람의 위치를 실시간으로 추적할 수 없다고 안내한다. 이 내용은 검색 결과 요약으로만 확인했다. 도움말 페이지는 403 응답으로 열지 못했다. [Gaia GPS 도움말](https://help.gaiagps.com/hc/en-us/articles/360048679934-Can-I-share-my-current-location-with-someone-Can-I-use-Gaia-GPS-as-an-emergency-beacon)

## 수리맵 결정에 쓸 수 있는 관찰

아래는 위 출처에서 직접 확인한 사실을 수리맵의 결정 항목에 맞춰 묶은 것이다. 어느 방식을 택하라는 권고가 아니다.

1. **실시간 위치와 전체 경로를 나눈다.** CalTopo는 Shared Locations와 기록 트랙을 나눈다. ATAK는 화면 브레드크럼과 서버 Track Search를 나눈다. ArcGIS는 마지막 위치와 트랙을 같은 트랙 뷰에 담지만 현장 사용자에게는 본인 것만 준다. [CalTopo](https://training.caltopo.com/all_users/team-accounts/team-tracking), [ATAK strings.xml](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/res/values/strings.xml), [ArcGIS](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html)
2. **다른 사람의 꼬리는 개수로 자르는 사례가 있다.** ATAK는 화면 브레드크럼을 기본 200개로 자르고, SarSys는 최근 10개 위치만 잇는다. [CrumbTrail.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/maps/CrumbTrail.java), [unit_layer.dart](https://github.com/DISCOOS/sarsys-app/blob/cc42c24a98f18143487ea65b0794473678324edc/lib/features/mapping/presentation/layers/unit_layer.dart)
3. **다른 사람의 전체 경로는 권한이나 지도 범위로 좁힌다.** ArcGIS는 권한과 트랙 뷰를 모두 요구한다. CalTopo는 그 지도에 기록된 트랙만 보여 주고, 교육 자료는 수색 차수별 작업 지도를 따로 만들라고 권한다. [ArcGIS](https://doc.esri.com/en/arcgis-online/latest/administer/create-track-views.html), [CalTopo Scaling up](https://training.caltopo.com/firstresponse/course/scale)
4. **지난 수색 차수의 경로는 현장 앱의 기본 표시에서 빼는 운영 권고가 있다.** CalTopo 교육은 지상 팀이 지난 8개 수색 차수의 트랙까지 볼 필요는 없을 것이라고 적었다. 수색 차수별 트랙 폴더를 지도 열 때 불러오지 않게 하라고도 권한다. 이 권고는 제품이 강제하는 제한이 아니다. [CalTopo Scaling up](https://training.caltopo.com/firstresponse/course/scale)
5. **기기에 남기는 기간을 정해 둔 사례가 있다.** ArcGIS는 올라간 본인 위치를 72시간 뒤 기기에서 지운다. ATAK는 기기 DB 트랙을 30일 뒤 지운다. OsmAnd Tracker는 다른 사람 위치를 최대 24시간 보관한다. [ArcGIS](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android), [CrumbDatabase.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/track/crumb/CrumbDatabase.java), [OsmAnd Tracker](https://osmand.net/docs/user/plugins/osmand-tracker/)
6. **점을 줄이는 방법은 거리 임계값과 품질 필터가 확인됐다.** ATAK는 2m 미만 이동에 새 점을 찍지 않는다. ArcGIS는 품질이 낮은 점을 선 생성에서 뺀다. Douglas-Peucker 같은 형상 단순화를 현장 앱에 적용한다는 공개 자료는 찾지 못했다. CalTopo는 기록 트랙에 스무딩을 하지 않는다고 밝혔다. [CrumbTrail.java](https://github.com/TAK-Product-Center/atak-civ/blob/9f6893dd657feacc35ec5de03dad721c2e44170e/atak/ATAK/app/src/main/java/com/atakmap/android/maps/CrumbTrail.java), [ArcGIS](https://doc.esri.com/en/arcgis-field-maps/latest/use-maps/track.html?pivots=mobile-android), [CalTopo Recording Tracks](https://training.caltopo.com/all_users/mobile/tracks)
7. **다른 사람의 실시간 위치는 대부분 통신이 있을 때만 보인다.** CalTopo의 공유 위치는 통신이 필요하다. D4H와 OsmAnd Tracker는 오프라인 동작을 설명하지 않는다. 통신 없이 다른 사람의 위치를 받는 사례는 SARTrack의 현장 로컬 서버처럼 별도 현장망을 두는 방식이다. [CalTopo Offline Use](https://training.caltopo.com/all_users/mobile/offline), [SARTrack App help](https://www.sartrack.co.nz/AppHelp.html)

## 확인하지 못한 것

- CalTopo 모바일 앱이 지도 객체(다른 사람 트랙 포함)를 기기에 얼마나 캐시하는지, 객체 수나 크기 제한이 있는지는 공개 문서에 없다.
- CalTopo의 공유 위치 점에서 여는 이전 궤적의 보존 기간과 점 개수는 확인하지 못했다.
- ArcGIS Field Maps 모바일에서 트랙 뷰 레이어를 넣은 지도를 열 때의 표시 범위와 오프라인 지원은 공식 문서에서 확인하지 못했다. 트랙 뷰를 넣은 지도는 오프라인으로 만들 수 없다는 설명은 검색 결과 요약에서만 봤고 공식 출처를 찾지 못했다.
- ATAK의 실제 기본 화면 동작은 소스로만 확인했다. 앱을 실행하거나 공식 사용자 가이드 본문을 읽어 대조하지 않았다. TAK 서버가 Track Search에 주는 기간과 결과 크기 제한도 확인하지 못했다.
- SARTrack 앱에서 트랙을 켰을 때 보이는 범위와 기본값은 확인하지 못했다.
- SarSys가 서버에서 위치 이력을 얼마나 받는지와 현재 운영 여부는 확인하지 못했다.
- D4H의 트랙 로그 유료 기능 출시 여부와 오프라인 동작은 확인하지 못했다.
- Lifeline, PAR Team Connect(Sit(x))의 현장 앱 경로 표시는 공식 문서를 찾지 못했다. Sit(x)는 TAK 클라이언트를 쓰는 서비스로 소개된다. [Sit(x)](https://parteamconnect.com/)
- 한국 경찰이나 다른 나라 경찰이 현장 앱에서 다른 팀 경로를 어떻게 보여 주는지는 공개 자료를 찾지 못했다.
- 모든 외부 제품을 설치해 확인하지 않았다. 대용량 경로에서의 성능 수치도 공개 자료에 없었다.

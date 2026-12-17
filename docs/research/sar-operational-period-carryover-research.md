# 새 수색 차수의 구역과 배정 이월 사례 조사

- 조사일: 2026-12-17
- 질문:
  1. 새 작전 기간(operational period)을 시작할 때 이전 기간의 수색 구역(segment)과 배정(assignment)을 어떻게 다루는가? 복사하는가, 이어받는가, 새로 만드는가? 완료, 미완료, POD 같은 상태를 넘기는가? 지휘관은 그 위에서 어떻게 조정하는가?
  2. 교대하는 팀이나 다음 기간의 팀은 이전 팀의 수색 결과(GPS 경로, debrief, 메모, 발견물, coverage와 POD)를 어떻게 넘겨받거나 확인하는가? 받았다는 확인(acknowledge) 단계가 있는가?
  3. 같은 구역을 다음 기간에 다시 배정할 때(재수색) 이전 결과는 어떻게 보이는가?
- 상태: 조사 결과다. 수리맵 설계 결정은 하지 않았다.
- 배경: 수색 차수, 근무 교대, 인수인계 메모의 기존 요구와 현재 구현 차이는 [수색 차수와 인수인계 기능 정의 문서](../features/handover.md)에 있다. 인수인계의 받는 쪽 확인 사례는 [인수인계의 확인과 되돌리기 사례 조사](handover-confirmation-research.md)에 있다. 그 문서에서 다룬 NIMS 지휘권 이전과 INSARAG 철수 절차는 여기서 필요한 부분만 다시 인용한다.

이 문서에서 **사실:** 은 출처에 적힌 내용이다. **추론:** 은 조사자의 해석이다. 출처의 접근일은 모두 2026-12-17이다. 영어 출처의 상태 이름, 필드 이름, 화면 이름은 원문 표기를 그대로 옮겼다.

## 결론 요약

1. **구역은 사건 내내 유지하고, 배정은 차수마다 그 구역 중에서 고른다.** CalTopo 교육 과정에는 구역(segment)의 경계와 문자를 사건 내내 바꾸지 않고, 차수마다 어떤 구역을 배정할지 고른다고 적혀 있다. 이전 차수의 배정을 새 차수로 자동 복사하는 기능이나 완료 상태를 이월하는 규칙은 CalTopo, ICS, 미국 Land SAR Addendum 어디에서도 찾지 못했다.
2. **넘겨받는 수단은 debrief 기록과 배정 카드의 "Previous Efforts"다.** Land SAR Addendum에는 각 수색 팀이 그 차수의 수색을 마칠 때마다 서면으로 debrief하라고 적혀 있다. debrief 항목에는 수색하지 못한 틈, 배정대로 끝냈는지, 재수색 권고가 있다. 받는 팀이 이전 결과를 "확인했다"고 누르는 단계는 SAR 도구와 표준에서 찾지 못했다. ICS 204에는 자원이 브리핑을 받았는지 적는 메모 칸만 있다.
3. **재수색 배정에는 이전 노력이 배정 안에 붙어 보인다.** CalTopo 교육 과정에서는 같은 구역을 다시 배정하면 옛 설명을 "previous efforts"로 옮기고 실제로 한 일에 맞게 고친다. INSARAG에서는 팀에게 주는 배정 브리핑 묶음에 이전 작업 현장 보고서를 붙인다. Land SAR Addendum에서는 같은 구역의 여러 차수 POD를 누적 POD로 합치고, 찾지 못한 구역의 포함 확률(POC)을 낮춘다.

## 조사 범위

| 분야 | 확인한 출처 | 출처 종류 |
|---|---|---|
| SAR 지도와 배정 | CalTopo(SARTopo) First Response 교육 과정, CalTopo 공식 블로그(2025-04, 2026-02, 2026-03) | 제품 문서 |
| SAR 관리 도구 | D4H 도움말, Juvare EICS 도움말, SarStuff(SarSys) 브로슈어 | 제품 문서 |
| 재난 지휘 체계 | FEMA ICS Form 201, 204, 214, 215(v3, v3.1)의 작성 안내, FEMA Incident Action Planning Process(ICS 300 발췌), FEMA Incident Action Planning Guide(2015) | 정부 지침 |
| 육상 수색 구조 | 미국 National SAR Committee, Land Search and Rescue Addendum to the National SAR Supplement | 정부 지침 |
| 국제 수색 구조 | INSARAG Guidelines 2020 Volume II Manual B(이전 조사 문서에서 인용) | 국제기구 지침 |

IntterraSAR, Lizard, IAMSAR Manual, NASAR 교재는 원문을 읽지 못했다. 자세한 내용은 [확인하지 못한 것](#확인하지-못한-것)에 적었다.

## 1. 새 차수에서 이전 구역과 배정을 다루는 방식

### CalTopo(SARTopo)

- **사실:** CalTopo 교육 과정에서 구역(segment)은 계획 초기에 우선순위와 전술을 고려하지 않고 그리는 지도 객체다. "Once created, segment boundaries and identifiers should generally not change throughout the duration of an incident."라고 적혀 있다. ([Drawing Segments](https://training.caltopo.com/firstresponse/course/segment))
- **사실:** 같은 페이지에서 배정(assignment)은 "a segment that has tactics (e.g. resource type, team size, desired POD (Probability of Detection)) added to it"이다. 구역도 CalTopo 안에서는 "assignment" 객체로 저장된다. ([Drawing Segments](https://training.caltopo.com/firstresponse/course/segment))
- **사실:** 같은 페이지의 예시에는 OP3에서 이전에 수색한 구역 AC를 다시 조사하기로 하고 구역 10개를 고른다고 적혀 있다. 이어서 "Through the whole process your segments remain the same, and their letters remain the same. Each OP you pick and choose which ones are assigned for that particular OP."라고 적혀 있다. ([Drawing Segments](https://training.caltopo.com/firstresponse/course/segment))
- **사실:** CalTopo의 Operational Period(OP)는 "a map object that does not display on the map"이고 "an organizational tool"이다. OP를 만든 뒤 배정을 그 OP에 연결한다. 구역을 꼭 OP에 묶을 필요는 없다고 적혀 있다. ([Using Segments and Assignments](https://training.caltopo.com/firstresponse/course/seg2))
- **사실:** 같은 페이지에서 OP2를 시작하는 절차는 OP2 객체를 새로 만들고, 쓸 구역 몇 개를 골라 "change the OP period attribute for those, either with bulk ops or by editing each object"다. 고르지 않은 구역은 "remain green and tagged as segments"이고, 인원이 더 오면 배정으로 바꿀 수 있다고 적혀 있다. ([Using Segments and Assignments](https://training.caltopo.com/firstresponse/course/seg2))
- **사실:** 같은 페이지에는 "Segments can be used more than once, in multiple operational periods, so we keep the same lettering system throughout the mission."이라고 적혀 있다. 배정 번호는 차수를 첫 자리, 팀 번호를 나머지 자리로 쓴다. 예로 구역 AD가 OP2에서 5팀, OP3에서 3팀에 배정되면 "AD 205", "AD 303"이 된다. ([Using Segments and Assignments](https://training.caltopo.com/firstresponse/course/seg2))
- **사실:** 큰 사건 단원의 마지막 실습에는 "Choose which of your existing segments will become OP3 assignments"라고 적혀 있다. 기존 구역에 팀 번호(301, 302 ...), 인원, 이동 수단을 넣어 배정으로 바꾼다. ([Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale), Exercise #18)
- **사실:** 첫 차수(OP1, hasty)의 배정은 "will be thrown away when we start segmenting for the second operational period (OP2)"라고 적혀 있다. OP1에서 모은 단서와 경로는 다음 차수 계획에 쓴다고 적혀 있다. ([Initial Response and the Hasty Period](https://training.caltopo.com/firstresponse/course/hasty))
- **사실:** 배정의 Status는 draft, prepared, in progress, completed 네 가지로 설명된다. "indicates what is currently happening with the assignment."라고 적혀 있다. ([Creating SAR Objects](https://training.caltopo.com/firstresponse/basics/sarobj))
- **사실:** OP를 지워도 그 OP의 배정은 지워지지 않는다. "Deleting an op period will not delete all of the assignments in that OP."라고 적혀 있다. ([Creating SAR Objects](https://training.caltopo.com/firstresponse/basics/sarobj))
- **사실:** 2026-03 CalTopo 블로그에는 새 Operational Periods Bulk Ops 대화상자에서 OP별 배정 수와 상태를 한눈에 본다고 적혀 있다. 여러 OP를 골라 "Change Related Assignment"로 관련 배정을 한 번에 고칠 수 있다. 이 기능의 쓰임새로 "documenting previous efforts, updating primary and secondary radio frequencies, or changing assignment status"가 적혀 있다. ([Update: Map Object & SAR Tool Changes](https://blog.caltopo.com/2026/03/04/update-map-object-sar-changes/))
- **사실:** 큰 사건 단원에는 전체 데이터를 담은 주 지도(primary map)를 하나 두고, "copy to a new map"으로 차수마다 작업 지도를 만드는 방법이 있다. 작업 지도에는 "the relevant set of information for that operational period"를 담는다. 현장 팀은 "probably do not need to see the last 8 operational periods worth of tracks"라고 적혀 있다. ([Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale))
- **추론:** CalTopo에서 새 차수는 "이전 배정을 복사"가 아니라 "그대로 남아 있는 구역 중 일부의 OP 값을 새 OP로 바꾸는" 방식이다. 같은 지도 객체를 다시 쓰므로 구역의 도형과 문자는 자연스럽게 이어진다. 이전 차수의 Status를 새 차수로 넘기거나 초기화하는 규칙은 문서에서 찾지 못했다. 교육 과정의 절차대로라면 계획 담당자가 손으로 고친다.

### SAR 관리 도구(D4H, Juvare EICS, SarSys)

- **사실:** D4H 도움말에는 "Capture snapshots of the situation report or relevant forms at the end of each operational period"라고 적혀 있다. 교대는 "Capture shift changes within the adjustments roles and/or personnel module, to ensure continuity of operations."라고 적혀 있다. 새 차수로 과업을 넘기는 방법은 이 글에 없다. ([D4H, React to Impact: Response](https://help.d4h.com/article/723-react-to-impact-response))
- **사실:** Juvare EICS 도움말에는 권한 있는 사용자가 사건의 operational period를 바꾸면 "any objectives associated with that operational period become visible"이고 "any objectives that had a final objective status become hidden"이라고 적혀 있다. 숨겨진 목표가 다음 차수로 넘어가는지는 적혀 있지 않다. ([Juvare EICS, Incident Elements](https://docs.juvare.com/eics/help/incidents/incident-elements.htm))
- **사실:** SarStuff 브로슈어에는 SarSys에서 팀을 수색 구역에 배정하고 "Debrief all search activities"를 한다고 적혀 있다. 차수 이월 방식은 브로슈어에 없다. ([SarStuff 브로슈어](https://cdn.asp.events/CLIENT_Nineteen_F7A1E73F_5056_B725_6BE81DEAAC036B43/sites/ESS-2022/media/libraries/exhibitor-brochures/15385-SARSTUFF%20Brochure%20V1.2%20--pages.pdf))
- **추론:** Juvare EICS는 SAR 전용이 아닌 일반 사건 관리 도구다. 그래도 "차수를 바꾸면 끝난 항목은 숨기고 끝나지 않은 항목은 보인다"는 동작은 상태 이월의 한 사례다.

### 재난 지휘 체계(ICS)

- **사실:** FEMA의 Incident Action Planning Process(ICS 300 발췌, 2018-03)에는 "Personnel managing the incident develop an IAP for each operational period."라고 적혀 있다. Planning P의 다리 부분은 한 번만 하고, 그 뒤에는 "a cycle of planning and operations, informed by ongoing situational awareness and repeated each operational period"가 이어진다고 적혀 있다. ([Incident Action Planning Process](https://training.fema.gov/emiweb/is/icsresource/assets/Incident%20Action%20Planning%20Process.pdf))
- **사실:** 같은 문서에는 첫 차수 뒤에 IC/UC가 "reviews the incident objectives and may validate them, modify them, or develop new objectives"라고 적혀 있다. ([Incident Action Planning Process](https://training.fema.gov/emiweb/is/icsresource/assets/Incident%20Action%20Planning%20Process.pdf))
- **사실:** FEMA Incident Action Planning Guide(2015)에는 사건 목표가 차수마다 정해지지만 "they frequently carry over from one operational period to the next"라고 적혀 있다. ([Incident Action Planning Guide](https://www.fema.gov/sites/default/files/2020-07/Incident_Action_Planning_Guide_Revision1_august2015.pdf), 51쪽)
- **사실:** 같은 지침의 Assess Progress and Effectiveness 절에는 "Determining the effectiveness of the work accomplished during each operational period is essential to drive activities for the following operational period."라고 적혀 있다. 평가의 핵심 자료는 "reports from field personnel"이라고 적혀 있다. ([Incident Action Planning Guide](https://www.fema.gov/sites/default/files/2020-07/Incident_Action_Planning_Guide_Revision1_august2015.pdf), 44쪽)
- **사실:** ICS 215 Operational Planning Worksheet는 Tactics Meeting에서 정한 "resource assignments and needs for the next operational period"를 전달한다. Resources Unit은 이 양식으로 ICS 204를 만든다. ([ICS Form 215 v3](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20215,%20Operational%20Planning%20Worksheet%20(v3).pdf))
- **사실:** ICS 204 Assignment List에는 양식이 적용되는 차수의 시작과 끝 일시를 적는다. 6번 칸 Work Assignments에는 "the tactical objectives to be achieved within the operational period"를 적는다. ICS 204는 IC의 승인을 받아 IAP의 일부로 배포한다. ([ICS Form 204 v3.1](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20204,%20Assignment%20List%20(v3.1).pdf))
- **사실:** ICS 215 양식 안내에는 "It may be useful in some disciplines or jurisdictions to prefill ICS 215 copies prior to incidents."라고 적혀 있다. ([ICS Form 215 v3](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20215,%20Operational%20Planning%20Worksheet%20(v3).pdf))
- **추론:** ICS에서 배정 목록(ICS 204)은 차수마다 새로 만들어 승인한다. 목표는 이어지는 경우가 많고, 배정은 이전 차수 평가를 바탕으로 다시 정한다. 이전 차수의 ICS 204를 그대로 이어 쓰라는 규칙은 찾지 못했다.

### 육상 수색 구조(Land SAR Addendum)

- **사실:** Land SAR Addendum 용어집에서 segment는 "A delineated portion or subset of the search area bounded and sized to be searchable by assigned facilities."다. "For the purposes of tracking POC and search progress, it is generally inadvisable to allow a segment to cross-region boundaries."라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), xxiii쪽)
- **사실:** 같은 문서 5-1절에는 "When one or more searches have been conducted, information gained from these searches must be applied to planning any additional searches."라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-4쪽)
- **사실:** 5-5절의 장기 수색 계획 항목에는 "Planning for the next operational period", "Debriefing field resources", "Evaluating search results", "Revising POC for searched areas", "Reassessing priority of where to deploy resources"가 차례로 나온다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-37쪽)
- **사실:** 5-9절에는 수색 대상이 움직이면 "search planners should start over each period"라고 적혀 있다. 이때는 "The revised consensus must ignore the fact that some segments and regions have already been searched."라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-56쪽)
- **추론:** Land SAR Addendum에서 차수 사이에 이어지는 것은 배정 자체가 아니라 구역별 수색 결과(POD, POC)다. 다음 차수의 배정은 그 결과로 우선순위를 다시 정해 만든다. 실종자가 움직인다고 보면 이전 결과를 계획에서 빼고 새로 시작한다.

## 2. 이전 팀의 수색 결과를 넘겨받는 방식

### debrief

- **사실:** Land SAR Addendum 4-9절에는 "SAR personnel debriefs are used to review and verify information after completion of a SAR assignment and at the conclusion of the SAR incident."라고 적혀 있다. 목적은 "to preserve the observations and impressions of the field units for documentation and the development of future plans"다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-55쪽)
- **사실:** 같은 절에는 "debriefing should take place as each searcher accomplishes their respective search for that period"라고 적혀 있다. 계획에서 벗어난 변경은 "should be debriefed and may affect any future plans"라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-55쪽에서 4-56쪽)
- **사실:** 같은 절에는 "The debriefing should be in writing, or recorded."라고 적혀 있다. 서면으로 하면 "it becomes part of the incident record"라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-56쪽)
- **사실:** 표 4-9-1 Debriefing Checklist에는 실제 수색 시간, 인원, 간격, 수색 면적, 날씨와 지형, "Hazards noted", "Was task completed as assigned?", "Were there any gaps in the search area?", "Searchers observations", "Recommendation for re-search of area"가 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-57쪽)
- **사실:** 5-7절에는 "The searchers must let the search planners know the actual conditions encountered."라고 적혀 있다. 속도나 간격이 달랐거나 구역 일부만 수색했으면 계획 담당자가 결과를 조정한다고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-46쪽)
- **사실:** 2025-04 CalTopo 블로그에는 앞으로 "we'd like to allow teams to capture debriefing information directly within a map"이라고 적혀 있다. 지금 방식의 문제로 출력한 경로 지도를 기다려야 debrief할 수 있다는 점을 든다. ([What's Ahead for Search and Rescue Users](https://blog.caltopo.com/2025/04/17/whats-ahead-for-search-and-rescue-users/))

### GPS 경로

- **사실:** CalTopo 교육 과정에는 "Use a new folder for each op period set of tracks."라고 적혀 있다. 경로를 모으는 목적은 "to have a permanent record of how the search progressed and what areas were searched"라고 적혀 있다. ([Managing Tracks and Field Data](https://training.caltopo.com/firstresponse/course/tracks))
- **사실:** 마지막 실습에는 OP2와 OP3 경로 폴더를 "NOT load on page load"로 설정하라고 적혀 있다. 지도를 열 때 이전 차수 경로는 폴더를 열기 전까지 보이지 않는다. ([Scaling up for Large Incidents](https://training.caltopo.com/firstresponse/course/scale), Exercise #18)
- **사실:** 2025-04 CalTopo 블로그에는 "Assignment-linked tracks and waypoints will be fully deprecated."라고 적혀 있다. 이미 저장된 객체는 보이지만 상위 배정의 색과 표시 여부를 더는 물려받지 않는다. ([What's Ahead for Search and Rescue Users](https://blog.caltopo.com/2025/04/17/whats-ahead-for-search-and-rescue-users/))
- **추론:** CalTopo에서 이전 차수 경로는 배정이 아니라 차수별 폴더로 묶인다. 다음 차수 계획 담당자나 팀이 이전 경로를 보려면 그 폴더를 직접 연다.

### 배정 브리핑에 붙는 이전 기록

- **사실:** CalTopo 배정의 "Previous Efforts" 칸은 "an area to provide additional information and context about anything that has previously occurred"다. ([Creating SAR Objects](https://training.caltopo.com/firstresponse/basics/sarobj))
- **사실:** INSARAG Guidelines 2020 Manual B에서 UCC가 팀을 배정할 때 만드는 Assignment Briefing Package의 부록 C는 이전 Worksite Report Form이다. Worksite Report Form은 "Report of activity at a worksite for a specific work period or to handover the worksite"다. ([INSARAG Manual B](https://insarag.org/wp-content/uploads/2021/09/INSARAG20Guidelines20Vol20II2C20Man20B.pdf), 표 8과 표 9, 이전 조사 문서에서 인용)
- **사실:** ICS 214 Activity Log는 "records details of notable activities at any ICS level, including single resources"다. 작성한 양식은 감독자를 거쳐 Documentation Unit에 보낸다. ([ICS Form 214 v3.1](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20214,%20Activity%20Log%20(v3.1).pdf))

### 받았다는 확인 단계

- **사실:** ICS 204의 5번 칸 메모에는 "whether or not the resource received briefings"를 적을 수 있다. ([ICS Form 204 v3.1](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20204,%20Assignment%20List%20(v3.1).pdf))
- **사실:** FEMA Incident Action Planning Process에는 "Each operational period starts with an Operational Period Briefing."이라고 적혀 있다. 브리핑 뒤에 "supervisors brief their assigned personnel on their respective assignments"라고 적혀 있다. ([Incident Action Planning Process](https://training.fema.gov/emiweb/is/icsresource/assets/Incident%20Action%20Planning%20Process.pdf))
- **사실:** Land SAR Addendum 4-9절에는 "All involved personnel must be briefed before commencing SAR operations."라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-55쪽)
- **사실:** ICS 201 Incident Briefing은 IC가 "for presentation to the incoming Incident Commander along with a more detailed oral briefing"으로 작성한다. 이 양식은 지휘관 교대용이다. ([ICS Form 201 v3](https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20201,%20Incident%20Briefing%20(v3).pdf))
- **추론:** 표준에서 다음 팀이 이전 결과를 받는 방식은 배정 전에 받는 브리핑이다. 받은 사실은 ICS 204 메모 칸에 적을 수 있는 정도다. 현장 팀이 이전 팀의 결과를 읽었다고 따로 확인하는 단계는 CalTopo, D4H, ICS 양식, Land SAR Addendum에서 찾지 못했다.

## 3. 같은 구역을 다시 배정할 때 이전 결과가 보이는 방식

- **사실:** CalTopo 교육 과정에는 "If re-assigning a segment for a second or third OP, in the assignment description field, the old description gets moved to "previous efforts" and adjusted to reflect the actual efforts, and the description is updated to the current assignment description."이라고 적혀 있다. ([Using Segments and Assignments](https://training.caltopo.com/firstresponse/course/seg2))
- **사실:** 2026-03 CalTopo 블로그에는 여러 OP의 관련 배정을 한 번에 고치는 기능의 쓰임새로 "documenting previous efforts"가 적혀 있다. ([Update: Map Object & SAR Tool Changes](https://blog.caltopo.com/2026/03/04/update-map-object-sar-changes/))
- **사실:** Land SAR Addendum 5-2절에는 "If the coverage factor for each search period in a segment is known, the graph and equation may be used to compute cumulative POD (PODc) for two or more searches of the same segment."라고 적혀 있다. 그림 5-9-1의 식은 `POD_cum = 1 - [(1-POD_1) X (1-POD_2)]`이다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-15쪽, 5-51쪽에서 5-52쪽)
- **사실:** 5-9절에는 "POD is calculated for individual segments and cannot be combined with POD of different segments."라고 적혀 있다. 여러 구역의 POD를 평균 내는 것은 "invalid"라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-51쪽)
- **사실:** 같은 절에는 구역을 수색해 찾지 못하면 계획 담당자가 그 구역의 POC를 낮춰야 한다고 적혀 있다. 식은 `POC_new = POC_original X (1 - POD_cum)`이고 "This formula is used to adjust POC after each search period."라고 적혀 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-52쪽)
- **사실:** 같은 절의 표 5-9-1에는 재수색을 정할 때 물을 질문으로 "Will re-searching a segment with a different type of SAR resource uncover more or different clues?"가 있다. 5-1절에는 좋은 구역의 조건으로 다른 간격이나 방향으로 "Easy to re-search"를 든다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 5-54쪽, 5-5쪽)
- **사실:** 표 4-9-1 Debriefing Checklist의 팀장 항목에 "Recommendation for re-search of area"가 있다. ([Land SAR Addendum](https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf), 4-57쪽)
- **추론:** 재수색 배정에서 이전 결과는 두 갈래로 보인다. 하나는 배정 카드 안의 글(CalTopo Previous Efforts, INSARAG 이전 Worksite Report)이다. 다른 하나는 구역별 수치(누적 POD, 낮아진 POC)다. 어느 쪽이든 결과는 같은 구역에 붙어 다음 배정으로 이어진다. 다만 CalTopo에서 Previous Efforts는 계획 담당자가 손으로 옮겨 적는 칸이다. 이전 경로를 배정에 자동으로 붙여 보여 주는 기능은 찾지 못했다.

## 확인하지 못한 것

- **IntterraSAR, Lizard:** 제품 이름과 "operational period", "assignment", "segment"로 검색했지만 공식 문서를 찾지 못했다.
- **SarSys:** SarStuff 브로슈어 외의 사용자 문서를 찾지 못했다. 차수 이월 방식은 확인하지 못했다.
- **D4H:** 도움말에서 SAR 차수 이월이나 배정 복사를 다룬 글을 찾지 못했다. 위 인용은 일반 사건 대응 글이다.
- **CalTopo 배정 복사 기능:** training.caltopo.com의 First Response 과정(seg2, segment, scale, tracks, hasty, deploy, sarobj)과 CalTopo 블로그 2025-04, 2026-02, 2026-03 글을 읽었다. 배정을 다음 OP로 복제하는 기능은 찾지 못했다. "copy to a new map"은 차수별 작업 지도를 만드는 기능이다. CalTopo 고객 지원 센터(help.caltopo.com)의 글은 읽지 않았다.
- **Kentucky SAR 104, SAR 110 양식:** 검색 발췌에는 SAR 104에 "PREVIOUS AND PRESENT SEARCH EFFORTS IN AREA" 칸이 있다고 나왔다. 원문 PDF는 403으로 열지 못해 인용하지 않았다.
- **IAMSAR Manual, NASAR 교재:** 유료 출판물이라 원문을 읽지 못했다. 누적 POD 규칙은 Land SAR Addendum으로만 확인했다.
- **NIMS 2017 원문:** 이번에는 다시 내려받지 못했다. 지휘권 이전과 철수 브리핑 내용은 [인수인계의 확인과 되돌리기 사례 조사](handover-confirmation-research.md)에 있다.

## suri-map 결정에 주는 시사점 (조사자 해석)

1. 구역은 사건 내내 유지하고 차수마다 배정할 구역과 팀만 고르는 CalTopo 방식은 "이전 구역을 기반으로 시작하고 지휘관이 조정"하는 방향과 맞다. 다만 이전 배정을 새 차수에 자동으로 채워 주는 사례는 찾지 못했으므로, 이 부분은 수리맵이 새로 정할 설계다.
2. 재수색할 때 이전 결과는 같은 구역에 붙어 보이는 것이 공통이다(Previous Efforts, 이전 작업 현장 보고서, 구역별 누적 POD). 수리맵에서 인수인계 메모와 수색 경로를 구역 단위로 묶어 다음 배정에 보여 주는 방향의 근거가 된다. POD와 POC 계산은 자동 판단 금지 원칙과 부딪히므로 참고만 한다.
3. 받는 팀이 이전 결과를 읽었다고 누르는 확인 단계는 SAR 도구와 표준에서 찾지 못했다. 표준에서는 배정 전 브리핑과 그 브리핑을 받았다는 기록으로 다룬다.

## 출처

### SAR 도구

- CalTopo, Drawing Segments(First Response 과정): https://training.caltopo.com/firstresponse/course/segment
- CalTopo, Using Segments and Assignments: https://training.caltopo.com/firstresponse/course/seg2
- CalTopo, Scaling up for Large Incidents: https://training.caltopo.com/firstresponse/course/scale
- CalTopo, Managing Tracks and Field Data: https://training.caltopo.com/firstresponse/course/tracks
- CalTopo, Initial Response and the Hasty Period: https://training.caltopo.com/firstresponse/course/hasty
- CalTopo, Creating SAR Objects: https://training.caltopo.com/firstresponse/basics/sarobj
- CalTopo 블로그, What's Ahead for Search and Rescue Users(2025-04-17): https://blog.caltopo.com/2025/04/17/whats-ahead-for-search-and-rescue-users/
- CalTopo 블로그, Preview Upcoming Map Object & SAR Changes(2026-02-02): https://blog.caltopo.com/2026/02/02/preview-upcoming-map-object-sar-changes/
- CalTopo 블로그, Update: Map Object & SAR Tool Changes(2026-03-04): https://blog.caltopo.com/2026/03/04/update-map-object-sar-changes/
- D4H, React to Impact: Response: https://help.d4h.com/article/723-react-to-impact-response
- Juvare EICS, Incident Elements: https://docs.juvare.com/eics/help/incidents/incident-elements.htm
- SarStuff, SarSys 브로슈어 V1.2: https://cdn.asp.events/CLIENT_Nineteen_F7A1E73F_5056_B725_6BE81DEAAC036B43/sites/ESS-2022/media/libraries/exhibitor-brochures/15385-SARSTUFF%20Brochure%20V1.2%20--pages.pdf

### 재난 지휘 체계

- FEMA, ICS Form 201 Incident Briefing(v3): https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20201,%20Incident%20Briefing%20(v3).pdf
- FEMA, ICS Form 204 Assignment List(v3.1): https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20204,%20Assignment%20List%20(v3.1).pdf
- FEMA, ICS Form 214 Activity Log(v3.1): https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20214,%20Activity%20Log%20(v3.1).pdf
- FEMA, ICS Form 215 Operational Planning Worksheet(v3): https://training.fema.gov/EMIWeb/IS/ICSResource/assets/ICS%20Forms//ICS%20Form%20215,%20Operational%20Planning%20Worksheet%20(v3).pdf
- FEMA, Incident Action Planning Process(ICS 300 발췌, 2018-03): https://training.fema.gov/emiweb/is/icsresource/assets/Incident%20Action%20Planning%20Process.pdf
- FEMA, Incident Action Planning Guide Revision 1(2015-08): https://www.fema.gov/sites/default/files/2020-07/Incident_Action_Planning_Guide_Revision1_august2015.pdf

### 수색 구조

- National SAR Committee, Land Search and Rescue Addendum to the National SAR Supplement(Aside 브라우저로 열람): https://www.dco.uscg.mil/Portals/9/CG-5R/nsarc/Land_SAR_Addendum/Published_Land%20SAR%20Addendum%20(1118111)%20-%20Bookmark.pdf
- INSARAG, Guidelines 2020 Volume II Manual B Operations: https://insarag.org/wp-content/uploads/2021/09/INSARAG20Guidelines20Vol20II2C20Man20B.pdf

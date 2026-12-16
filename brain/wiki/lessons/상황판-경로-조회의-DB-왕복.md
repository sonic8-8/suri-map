---
title: 상황판 경로 조회의 DB 왕복
description: 상황판 경로 조회 한 번의 SQL 수와 DB 왕복 수가 구간 수나 좌표 수에 비례하지 않게 한다. fetch size는 SQL마다 정한다.
type: lesson
created: 2026-12-16
updated: 2026-12-16
checked: 8f1afdb8a5a357fbdf41588fe8f32d48708ee1a1
---
상황판 경로 조회 SQL과 MyBatis 설정을 바꿀 때 지킬 교훈이다.

## 교훈

구간마다 좌표 SQL을 따로 실행하면 80구간에 SQL이 80번 나간다. 구간과 좌표는 각각 SQL 한 번으로 읽는다. [[docs/problem-solving-records/38-repeated-search-path-page-queries#원인 분석과 선택지]] fetch size도 왕복 수를 정한다. 트랜잭션 안에서 fetch size가 0보다 크면 그 행 수마다 DB와 다시 왕복하고, PostgreSQL의 병렬 실행도 꺼진다. 전역 기본값 100에 맡기지 말고 SQL마다 정한다. 결과가 응답 한도 안에 드는 좌표 배열 SQL은 0으로 받는다. [[docs/problem-solving-records/44-board-point-runs-not-parallel-unused-times#원인 분석과 선택지]] 응답에 쓰지 않는 열은 계산하지 않는다. [[docs/problem-solving-records/44-board-point-runs-not-parallel-unused-times]]

## 관측

- [[docs/problem-solving-records/38-repeated-search-path-page-queries]] 전체 이력을 받는 데 652초가 걸렸다. 페이지 왕복, 구간마다의 좌표 SQL, 트랜잭션 안의 fetch size 100 왕복이 쌓였다.
- [[docs/problem-solving-records/44-board-point-runs-not-parallel-unused-times]] 좌표 배열 SQL이 병렬로 실행되지 않았고, 응답에 두 개만 쓰는 시각을 34만 개 계산했다.

## 코드

- [코드:: `backend/src/main/resources/mapper/path/SearchPathMapper.xml#findBoardSegments`] 구간을 SQL 한 번으로 읽는다
- [코드:: `backend/src/main/resources/mapper/path/SearchPathMapper.xml#findBoardPointRuns`] 좌표 배열을 SQL 한 번으로 읽는다. fetch size 0
- [코드:: `backend/src/main/resources/mapper/path/SearchPathMapper.xml#findBoardSegmentTimes`] 응답에 쓰는 경계 시각만 따로 읽는다

## 관계

- [지지:: [[brain/wiki/domains/수색-경로]]] 상황판은 경로를 변경분으로 받는다

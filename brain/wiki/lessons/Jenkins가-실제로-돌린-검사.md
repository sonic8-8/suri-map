---
title: Jenkins가 실제로 돌린 검사
description: 로컬 통과를 Jenkins 통과로 세지 않는다. 실제 Jenkins 작업이 무엇을 실행했는지 보고, 건너뛴 테스트는 실패로 본다.
type: lesson
created: 2026-12-16
updated: 2026-12-16
checked: 8f1afdb8a5a357fbdf41588fe8f32d48708ee1a1
---
배포 파이프라인과 Backend 테스트 입력을 바꿀 때 지킬 교훈이다.

## 교훈

실제 Jenkins 작업은 Jenkins에 저장된 inline 스크립트이고, 저장소의 `infra/ci/hetzner.Jenkinsfile`은 대조용 사본이다. 사본을 고친 뒤에는 inline 설정을 저장하고, 다시 읽어 대조하고, 빌드한다. 저장소 Jenkinsfile 전체를 적용하는 안은 배포 설정까지 바뀌어서 버렸다. 테스트가 통과했다는 것은 건너뛴 테스트가 0이고 보고서가 있다는 뜻까지 포함한다. [[docs/problem-solving-records/26-jenkins-backend-tests-not-connected#원인 분석과 선택지]] Docker 빌드 안은 파일 배치가 로컬과 다르다. 테스트 입력은 작업 디렉터리 기준 경로가 아니라 classpath로 읽고, 저장소 공용 파일을 옮기면 `backend/Dockerfile`의 COPY도 함께 고친다. [[docs/problem-solving-records/23-backend-docker-test-fixtures-missing#변경 내용과 트레이드오프]]

## 관측

- [[docs/problem-solving-records/23-backend-docker-test-fixtures-missing]] 공용 테스트 입력을 옮긴 뒤 Jenkins의 Docker 빌드가 파일을 찾지 못해 배포가 막혔다.
- [[docs/problem-solving-records/26-jenkins-backend-tests-not-connected]] 저장소 Jenkinsfile에 DB 테스트를 넣었지만 실제 작업은 그 파일을 읽지 않아 테스트 없이 배포했다. 그 뒤에는 DB 테스트가 Ryuk 포트에 접속하지 못해 건너뛰어졌다.

## 코드

설정 파일은 코드 지도에 없다: `infra/ci/hetzner.Jenkinsfile`, `backend/Dockerfile`.

## 관계

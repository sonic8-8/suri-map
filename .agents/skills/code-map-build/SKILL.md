---
name: code-map-build
description: 코드 지도를 지금 코드로 만든다. 지도 명령이 "지도가 없다"나 "지도가 늦음"을 알렸을 때, 또는 지도 빌드가 실패했을 때 쓴다.
---

# Code map build

지금 작업 트리의 코드로 코드 지도(`brain/code-map/map-index.db`)를 만든다. 목적은 호출 관계와 영향 범위를 낡은 지도로 답하지 않게 하는 것이다. 평소에는 커밋, pull, 브랜치 전환, rebase 뒤 hook이 만들고, 이 스킬은 hook이 만들지 못한 때를 맡는다: 새 클론이나 worktree, 커밋 전 수정, 실패한 빌드.

## 1. 만들기

저장소 루트에서 `python3 -I brain/code-map/build.py`를 제한 시간 10분으로 실행한다. Gradle 컴파일이 먼저 돌아 보통 30초, 새 클론이나 worktree에서는 1분 30초쯤 걸리고, hook이 만드는 중이면 그 빌드가 끝날 때까지 기다린다.

출력의 마지막 줄이 `nodes …`(새로 만듦)이거나 `지도가 최신이다`이면 3단계로 간다. 그 밖의 출력은 실패다.

## 2. 실패 원인 찾기

실패해도 있던 지도는 그대로 남는다. 실패를 알린 줄(`… failed`)과 그 뒤의 오류로 원인을 가른다.

| 출력 | 원인 | 할 일 |
|---|---|---|
| `backend compile failed`, `mock-112 compile failed`, `android compile failed`와 소스 줄의 오류 | 코드가 컴파일되지 않음 | 이번 작업에서 고친 코드면 고치고 1단계를 다시 한다. 아니면 오류의 `경로:줄`을 사용자에게 알린다 |
| `compile failed`와 `JAVA_HOME` 오류 | Gradle을 돌릴 JDK 21이 기본 경로에 없음 | `ls /usr/lib/jvm`에서 찾은 JDK 21 경로를 `CODE_MAP_JDK`로 주고 다시 한다 |
| `node failed`와 `Cannot find module …typescript` | frontend 의존성이 없음 | `frontend`에서 `npm ci`를 하고 다시 한다 |
| `java failed` | 추출기는 기본 `java`가 JDK 25여야 돌아감 | `java -version`이 25가 아니면 그 결과를 사용자에게 알린다. 25이면 "그 밖"으로 다룬다 |
| 제한 시간을 넘김 | 다른 빌드를 오래 기다렸거나 컴파일이 멈춤 | 마지막 출력과 hook 빌드의 로그(`git rev-parse --git-path code-map.log`가 알려 주는 파일)를 사용자에게 보인다 |
| 그 밖 | 지도 도구의 결함 | 출력을 사용자에게 보인다 |

원인을 고쳐 1단계가 성공했거나, 원인과 근거 줄을 사용자에게 알릴 수 있으면 이 단계가 끝난다.

## 3. 알리기

성공하면 출력의 마지막 줄을 알리고, 지도를 쓰려던 작업으로 돌아간다. 지도가 없던 클론이면 `git config core.hooksPath`도 본다. `.githooks`가 아니면 hook이 꺼져 있어 지도가 다시 늦어지므로, 켜는 명령(`git config core.hooksPath .githooks`)을 사용자에게 알린다.

실패로 끝나면 원인과 함께, 이어지는 답이 옛 지도에 기대는지, 지도 없이 하는지를 밝힌다.

## 완료 기준

지도가 지금 코드로 만들어졌거나, 만들지 못한 원인을 사용자가 안다.

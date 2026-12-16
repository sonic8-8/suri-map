#!/bin/sh
# .githooks의 훅을 임시 저장소에서 실행해 통과와 차단을 확인한다. 실행: sh .githooks/test.sh
hooks=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
failed=0

# 사례마다 빈 저장소를 새로 만든다.
reset() { rm -rf "$tmp/r"; git init -q "$tmp/r"; }

# 인자로 받은 경로에 파일을 만들어 스테이징한다.
stage() {
  for f; do
    mkdir -p "$tmp/r/$(dirname "$f")"
    echo x > "$tmp/r/$f"
    git -C "$tmp/r" add "$f"
  done
}

# 기대(pass 또는 block), 사례 이름, 메시지를 받아 commit-msg 훅의 결과와 비교한다.
expect() {
  printf '%s\n' "$3" > "$tmp/msg"
  if (cd "$tmp/r" && sh "$hooks/commit-msg" "$tmp/msg") > /dev/null 2>&1; then got=pass; else got=block; fi
  if [ "$got" = "$1" ]; then echo "ok   $2"; else echo "FAIL $2 (기대 $1, 결과 $got)"; failed=1; fi
}

# fix 커밋이 통과하려면 원인 커밋을 적은 Fixes 줄이 있어야 한다.
fixes_line='Fixes: 0123456789ab ("[BE] feat: 원인 기능 추가")'
fixes=$(printf '\n\n%s' "$fixes_line")

reset; stage docs/a.md
expect pass "문서만 바꾸고 area 없이 docs" "docs: 문서 정리"

reset; stage docs/a.md
expect block "목록에 없는 type" "wip: 문서 정리"

reset; stage docs/a.md
expect block "없는 area" "[Docs] docs: 문서 정리"

reset; stage backend/A.java infra/a.yml
expect block "순서가 틀린 area" "[Infra/BE] fix: 설정 수정"

reset; stage backend/A.java
expect block "backend 코드에 area 없음" "fix: 오류 수정"
expect pass "backend 코드에 BE" "[BE] fix: 오류 수정$fixes"

reset; stage backend/AGENTS.md
expect pass "backend 아래 문서만 바꿈" "docs: 지침 정리"

reset; stage backend/A.java
expect block "fix 커밋에 Fixes 줄 없음" "[BE] fix: 오류 수정"
expect block "fix(scope) 커밋에 Fixes 줄 없음" "[BE] fix(path): 오류 수정"
expect block "Fixes 줄에 제목 없음" "[BE] fix: 오류 수정

Fixes: 0123456789ab"
expect block "주석 줄의 Fixes 줄" "[BE] fix: 오류 수정
# $fixes_line"
expect pass "feat 커밋은 Fixes 줄 없이" "[BE] feat: 기능 추가"

reset; stage mock-112/A.java
expect block "mock-112에 area 없음" "fix: 오류 수정"
expect pass "mock-112에 BE" "[BE] fix: 오류 수정$fixes"

reset; stage test-fixtures/a.json
expect block "test-fixtures에 BE만" "[BE] test: 입력 수정"
expect pass "test-fixtures에 BE/Android" "[BE/Android] test: 입력 수정"

reset; stage frontend/a.ts android/A.kt infra/a.yml
expect block "frontend, android, infra에 FE/Android만" "[FE/Android] fix: 오류 수정"
expect pass "frontend, android, infra에 FE/Android/Infra" "[FE/Android/Infra] fix: 오류 수정$fixes"

reset; stage backend/Dockerfile
expect pass "area를 더 붙임" "[BE/Infra] fix(build): Docker 빌드 수정$fixes"

reset; stage backend/A.java
expect pass "Merge 메시지" "Merge branch 'feature' into develop"
expect pass "Revert 메시지" 'Revert "[BE] fix: 오류 수정"'
expect pass "fixup! 메시지" "fixup! [BE] fix: 오류 수정"
expect pass "squash! 메시지" "squash! [BE] fix: 오류 수정"

reset; stage docs/a.md
expect block "제목의 가운뎃점" "docs: 설계·구현 정리"
expect block "본문의 가운뎃점" "docs: 문서 정리

- 설계·구현 정리"
expect pass "주석 줄의 가운뎃점" "docs: 문서 정리
# 설계·구현"
expect block "Merge 메시지의 가운뎃점" "Merge branch 'a·b'"
expect pass "git commit -v가 붙인 diff의 가운뎃점" "docs: 문서 정리
# ------------------------ >8 ------------------------
# Do not modify or remove the line above.
diff --git a/a.md b/a.md
 a·b"

reset; stage "backend/한글.java"
expect block "한글 파일명의 backend 코드에 area 없음" "fix: 오류 수정"

# core.hooksPath로 연결한 훅이 실제 커밋을 막는지 확인한다.
reset; stage backend/A.java
git -C "$tmp/r" config core.hooksPath "$hooks"
if git -C "$tmp/r" -c user.name=t -c user.email=t@t commit -q -m "fix: 오류 수정" > /dev/null 2>&1; then
  echo "FAIL 실제 커밋에서 빠진 area (기대 block, 결과 pass)"; failed=1
else
  echo "ok   실제 커밋에서 빠진 area"
fi
if git -C "$tmp/r" -c user.name=t -c user.email=t@t commit -q -m "[BE] fix: 오류 수정" -m "$fixes_line" > /dev/null 2>&1; then
  echo "ok   실제 커밋에서 맞는 area"
else
  echo "FAIL 실제 커밋에서 맞는 area (기대 pass, 결과 block)"; failed=1
fi

# 기대, 사례 이름, 문서 경로, 추가할 줄을 받아 그 줄을 문서 끝에 붙여 스테이징하고 pre-commit 훅의 결과와 비교한다.
expect_pre() {
  mkdir -p "$tmp/r/$(dirname "$3")"
  printf '%s\n' "$4" >> "$tmp/r/$3"
  git -C "$tmp/r" add "$3"
  if (cd "$tmp/r" && sh "$hooks/pre-commit") > /dev/null 2>&1; then got=pass; else got=block; fi
  if [ "$got" = "$1" ]; then echo "ok   $2"; else echo "FAIL $2 (기대 $1, 결과 $got)"; failed=1; fi
}

reset
expect_pre block "문서에 가운뎃점 줄 추가" docs/a.md "설계·구현"

# 이 파일도 같은 훅으로 커밋하므로, 주석 사례의 가운뎃점은 변수로 만든다.
dot=$(printf '\302\267')

reset
expect_pre block "코드 주석 줄에 가운뎃점" frontend/a.ts "// 설계${dot}구현"

reset
expect_pre block "줄 끝 주석에 가운뎃점" android/A.kt "val a = 1 // 설계${dot}구현"

reset
expect_pre block "SQL 주석에 가운뎃점" backend/a.sql "-- 설계${dot}구현"

reset
expect_pre block "shell 주석에 가운뎃점" infra/a.sh "  # 설계${dot}구현"

reset
expect_pre pass "화면 문구의 구분자 가운뎃점" android/A.kt 'subtitle = "기동대 1부대 A팀 · 14:23",'

reset
expect_pre pass "URL 뒤 문자열의 가운뎃점" frontend/a.ts 'const a = "http://a.b · c";'

reset
expect_pre block "문서에 .scratch 링크 추가" docs/a.md "[기록](.scratch/a/result.md)"

reset
expect_pre block "문서에 상대 경로 .scratch 링크 추가" docs/issues/a.md "[기록](../../.scratch/a/result.md)"

reset
expect_pre block "기능 정의 문서에 미배포 표시" docs/features/a.md "- **수정 (2026-11-15, 미배포)**: 내용"

reset
expect_pre block "기능 정의 문서에 배포 전 표시" docs/features/a.md "- **수정 (2026-11-15, 배포 전)**: 내용"

reset
expect_pre pass "기능 정의 문서에 실서버 적용 날짜" docs/features/a.md "- **수정 (2026-11-15 실서버 적용)**: 내용"

reset
expect_pre pass "문제 해결 기록의 미배포 표시" docs/problem-solving-records/a.md "- 비차단 쓰기(2026-09-29, 미배포)"

reset
expect_pre pass "문서에 .scratch 경로만 언급" agents/a.md "티켓은 \`.scratch/<도메인>/issues/\`에 둔다."

reset
printf '%s\n' "[기록](.scratch/a/result.md)" > "$tmp/r/a.md"
git -C "$tmp/r" add a.md
git -C "$tmp/r" -c user.name=t -c user.email=t@t commit -q --no-verify -m "docs: 기록"
expect_pre pass "기존 .scratch 링크는 두고 다른 줄 추가" a.md "새 줄"

# 코드 지도 hook: 가짜 build.py가 느리고 실패해도 git 명령은 바로 성공하고, 빌드의 출력은 code-map.log에 남아야 한다.
reset
git -C "$tmp/r" -c user.name=t -c user.email=t@t commit -q --allow-empty -m "docs: a"
git -C "$tmp/r" config core.hooksPath "$hooks"
mkdir -p "$tmp/r/brain/code-map"
printf 'import sys, time\ntime.sleep(2)\nsys.exit("build ran")\n' > "$tmp/r/brain/code-map/build.py"
log="$tmp/r/.git/code-map.log"

# 사례 이름과 git 명령을 받아, 명령이 빌드보다 먼저 성공하고 그 뒤 로그가 생기는지 본다.
expect_map() {
  name=$1; shift
  rm -f "$log"
  if git -C "$tmp/r" -c user.name=t -c user.email=t@t "$@" && [ ! -e "$log" ]; then got=pass; else got=block; fi
  n=0; while [ ! -e "$log" ] && [ $n -lt 10 ]; do sleep 1; n=$((n + 1)); done
  if [ $got = pass ] && grep -q "build ran" "$log" 2> /dev/null; then echo "ok   $name"; else echo "FAIL $name"; failed=1; fi
}
expect_map "브랜치 전환 뒤 지도 빌드" checkout -q -b other
expect_map "커밋 뒤 지도 빌드" commit -q --allow-empty -m "docs: b"
git -C "$tmp/r" -c core.hooksPath=/dev/null checkout -q -
expect_map "병합 뒤 지도 빌드" merge -q other

exit $failed

#!/usr/bin/env bash
# check-sources.py 자기 점검. 임시 초안과 근거 파일로 경우마다 결과를 본다.
set -u
here=$(cd "$(dirname "$0")" && pwd)
w=$(mktemp -d)
trap 'rm -rf "$w"' EXIT
failed=0
printf -- '- 2026-11-30 사용자 결정: 질문 "백업 없이 병합할까요?", 답 원문: "응"\n- 2026-11-30 배정 제목 "2회차 추가"\n' >"$w/log.md"
case_() { # name, draft, sources, expected exit, expected output part
  printf '%b' "$2" >"$w/d.md"; printf '%b' "$3" >"$w/d.md.sources.md"
  out=$(python3 "$here/check-sources.py" "$w/d.md" 2>&1); code=$?
  if [ "$code" = "$4" ] && case $out in *"$5"*) true ;; *) false ;; esac; then echo "PASS $1"; else echo "FAIL $1: exit=$code out=$out"; failed=1; fi
}
case_ "every fact line has a source" '## 제목\n\n사실 하나\n| a |\n|---|\n| 1 |\n사실 둘\n' '- 3(메모): x\n- 6~7행: y\n' 0 ok
case_ "a fact line without a source fails" '사실 하나\n사실 둘\n' '- 1: x\n' 1 'd.md:2: 근거 항목이 없다'
case_ "a range past the draft fails" '사실 하나\n' '- 1-3: x\n' 1 '밖이다'
case_ "a range starting at 0 fails" '사실 하나\n' '- 0-1: x\n' 1 '밖이다'
case_ "a range on a blank line fails" '사실 하나\n\n' '- 1: x\n- 2: y\n' 1 '빈 줄이나 제목 줄만'
case_ "an unreadable entry is reported instead of ignored" '사실 하나\n' '- 1: x\n- 첫 줄: y\n' 1 '형식을 읽을 수 없다'
case_ "another range written inside one entry fails" '사실 하나\n사실 둘\n' '- 1: x. 2: y\n' 1 '이어 썼다'
case_ "a plain mention of the term needs no quote" '`사용자 결정` 기준을 더했다\n' '- 1: x\n' 0 ok
case_ "an undated user decision fails" '- 사용자 결정: 진행\n' '- 1: x\n' 1 '날짜가 없다'
case_ "a user decision without a quote fails" '사용자 결정(2026-11-30): 진행\n' "- 1: $w/log.md 1행\n" 1 '인용("...")이 없다'
case_ "a one-letter answer quoted from the answer line passes" '사용자 결정(2026-11-30): 병합\n' "- 1: $w/log.md 1-2행 \"응\"\n" 0 ok
case_ "a quote from a line that is not an answer fails" '사용자 결정(2026-11-30): 추가\n' "- 1: $w/log.md 2행 \"2회차 추가\"\n" 1 '찾지 못했다'
case_ "a cited line past the file fails even if the quote is elsewhere" '사용자 결정(2026-11-30): 병합\n' "- 1: $w/log.md 99행, 1행 \"응\"\n" 1 '파일(2줄) 밖이다'
case_ "a quote of the question fails" '사용자 결정(2026-11-30): 백업 없이 병합\n' "- 1: $w/log.md 1행 \"백업 없이 병합할까요?\"\n" 1 '찾지 못했다'
case_ "a made-up quote beside a real one fails" '사용자 결정(2026-11-30): 병합\n' "- 1: $w/log.md 1행 \"응\", \"백업은 생략\"\n" 1 '백업은 생략'
case_ "a quote without a cited line number fails" '사용자 결정(2026-11-30): 병합\n' "- 1: $w/log.md \"응\"\n" 1 '찾지 못했다'
case_ "a decision named only in the source checks its quote" '사실 하나\n' "- 1: 사용자 결정(2026-11-30) $w/log.md 2행 \"응\"\n" 1 '찾지 못했다'
case_ "a decision named only in the source with the right line passes" '사실 하나\n' "- 1: 사용자 결정(2026-11-30) $w/log.md 1행 \"응\"\n" 0 ok
case_ "a decision named only in the source without a quote fails" '사실 하나\n' "- 1: 사용자 결정(2026-11-30) $w/log.md 1행\n" 1 '인용("...")이 없다'
exit $failed

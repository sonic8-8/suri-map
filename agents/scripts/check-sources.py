#!/usr/bin/env python3
"""글 초안과 근거 파일(<초안>.sources.md)의 줄 번호와 사용자 답 인용을 확인한다.

글을 고치면서 줄이 밀려 근거 파일의 줄 번호가 어긋나는 일이 반복됐다. 이 스크립트에서는 줄 번호의 짝과 인용만 확인한다.
근거의 내용이 그 줄의 사실과 맞는지, 사용자 결정을 답보다 넓게 썼는지는 검수자가 판단한다.

근거 항목 형식: `- <범위>[(메모)][ 메모]: <근거>`. 범위는 `3`, `3-5`, `3~5`, `3행`, `3, 7`로 쓴다. 첫 줄 제목은 `제목`으로 쓴다.
근거 안의 위치는 `<경로> 12행`, `<경로> 12-14행, 20행`, `<경로>:12`로 쓴다. 상대 경로는 저장소 루트 기준이다.

- 사실을 적을 수 있는 줄(NO_FACT에 걸리지 않는 줄)마다 근거 항목이 있어야 한다.
- 근거 항목의 범위는 초안 안에 있어야 한다. 그 범위는 사실을 적을 수 있는 줄을 하나 이상 가리켜야 한다.
- `- `로 시작하는데 형식을 읽을 수 없는 근거 항목과, 한 항목 안에 이어 쓴 다른 범위(`85: ... 86: ...`)는 오류다.
- 초안의 사용자 결정 줄은 `사용자 결정(2026-11-30)`이나 `2026-11-30 사용자 결정`처럼 날짜를 붙인다. 줄머리에 날짜 없이 쓴 `사용자 결정:`은 오류다.
- 사용자 결정 줄의 근거 항목에는 사용자 답을 `"..."`로 인용한다. 그 항목의 인용은 모두 확인한다.
- 초안 줄에는 없고 근거 항목에만 `사용자 결정(날짜)`를 적은 항목도 같은 규칙으로 인용을 확인한다.
- 인용은 그 항목에 줄 번호와 함께 적은 파일의 그 줄에서 `답 원문: "..."`의 따옴표 안에 있어야 한다. 질문이나 설명에 있는 글은 통과하지 않는다.
- 사용자 결정 줄의 인용이 있는 근거 항목에서는, 적은 줄 번호가 파일 밖이면 인용을 다른 줄에서 찾았어도 오류다.

usage: check-sources.py <초안> [<근거 파일>]
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RANGE = r"\d+(?:\s*[-~]\s*\d+)?행?"
ENTRY = re.compile(rf"^- ((?:{RANGE})(?:\s*,\s*{RANGE})*|제목)(?=[\s:(]|$)[^:]*:\s*(.*)$")
INLINE_RANGE = re.compile(r"(?:^|[.;]\s+)(\d+(?:-\d+)?):\s")
CITE = re.compile(r"`?([\w./~-]*[\w-]\.\w+)`?(?::(\d+)|((?:\s*,?\s*\d+(?:\s*[-~]\s*\d+)?행)+))?")
QUOTE = re.compile(r"\"([^\"]+)\"")
ANSWER = re.compile(r"답 원문:?\s*\"([^\"]*)\"")
# 용어로 언급한 "사용자 결정"과 구분하려고 날짜를 붙인 결정만 사용자 결정 줄로 본다.
DECISION = re.compile(r"사용자 결정\s*\(\d{4}-\d{2}-\d{2}|\d{4}-\d{2}-\d{2}\s*사용자 결정")
UNDATED = re.compile(r"^\s*[-*]?\s*사용자 결정\s*:")
SEPARATOR = re.compile(r"\|?[\s:|-]+\|?")
# 제목, 굵은 글씨만 있는 소제목, 코드 울타리, 표 구분선, 이슈 연결, 서명 줄은 사실을 적은 줄이 아니다.
NO_FACT = re.compile(r"#{1,6}\s.*|\*\*[^*]+\*\*:?|```.*|<!--.*|(Closes|Part of) #\d+|Co-Authored-By:.*|🤖 Generated with .*")


def fact_lines(lines: list[str]) -> set[int]:
    out = set()
    for i, line in enumerate(lines, 1):
        s = line.strip()
        nxt = lines[i].strip() if i < len(lines) else ""
        is_table_head = s.startswith("|") and nxt.startswith("|") and SEPARATOR.fullmatch(nxt)
        if s and not NO_FACT.fullmatch(s) and not SEPARATOR.fullmatch(s) and not is_table_head:
            out.add(i)
    return out


def parse_ranges(key: str, is_commit: bool) -> list[tuple[int, int]]:
    if key == "제목":
        return [(1, 1)] if is_commit else []
    out = []
    for part in key.split(","):
        nums = re.findall(r"\d+", part)
        out.append((int(nums[0]), int(nums[-1])))
    return out


def cited_lines(text: str):
    """근거 문장에서 (적은 경로, 파일, 줄 범위 목록)을 꺼낸다. 줄 번호가 없으면 목록이 비어 있다."""
    for path, colon, rows in CITE.findall(text):
        p = Path(path).expanduser()
        p = p if p.is_absolute() else ROOT / p
        if colon:
            nums = [(int(colon), int(colon))]
        else:
            nums = [(int(r[0]), int(r[-1])) for r in (re.findall(r"\d+", x) for x in re.findall(r"\d+(?:\s*[-~]\s*\d+)?행", rows))]
        yield path, p, nums


def check_quotes(quotes: list[str], text: str) -> list[str]:
    """근거에 적은 줄의 `답 원문: "..."`에서 인용을 모두 찾는다. 찾지 못한 이유를 돌려준다."""
    reasons, answers = [], []
    for shown, p, nums in cited_lines(text):
        if not nums:
            continue
        if not p.is_file():
            reasons.append(f"{shown} 파일이 없다")
            continue
        lines = p.read_text(errors="replace").splitlines()
        for a, b in nums:
            if a < 1 or b > len(lines) or a > b:
                reasons.append(f"{shown} {a}-{b}행이 파일({len(lines)}줄) 밖이다")
                continue
            answers += [ans for line in lines[a - 1:b] for ans in ANSWER.findall(line)]
    for q in quotes:
        if not any(q in ans for ans in answers):
            reasons.append(f"줄 번호를 적은 줄의 `답 원문: \"...\"`에서 인용을 찾지 못했다: \"{q[:40]}\"")
    return reasons


def check(draft: Path, sources: Path) -> list[str]:
    lines = draft.read_text().splitlines()
    facts = fact_lines(lines)
    is_commit = draft.suffix != ".md"
    errors, covered, entries = [], set(), []
    for no, raw in enumerate(sources.read_text().splitlines(), 1):
        if not raw.startswith("- "):
            continue
        m = ENTRY.match(raw)
        if not m:
            errors.append(f"{sources.name}:{no}: 근거 항목 형식을 읽을 수 없다(예: `- 3-5: 근거`): {raw[:50]}")
            continue
        if INLINE_RANGE.search(m.group(2)):
            errors.append(f"{sources.name}:{no}: 한 항목에 다른 범위를 이어 썼다. 범위마다 항목을 나눈다")
        for a, b in parse_ranges(m.group(1), is_commit):
            if a < 1 or a > b or b > len(lines):
                errors.append(f"{sources.name}:{no}: 범위 {a}-{b}가 초안({len(lines)}줄) 밖이다")
                continue
            rng = set(range(a, b + 1))
            if not rng & facts:
                errors.append(f"{sources.name}:{no}: 범위 {a}-{b}가 빈 줄이나 제목 줄만 가리킨다")
            covered |= rng
            entries.append((rng, no, m.group(2)))
    for i, line in enumerate(lines, 1):
        if i in facts and i not in covered:
            errors.append(f"{draft.name}:{i}: 근거 항목이 없다: {line.strip()[:60]}")
        if UNDATED.match(line):
            errors.append(f"{draft.name}:{i}: 사용자 결정에 날짜가 없다. `사용자 결정(2026-11-30):`처럼 쓴다")
        if DECISION.search(line):
            quoted = [(no, QUOTE.findall(text), text) for rng, no, text in entries if i in rng]
            if not any(qs for _, qs, _ in quoted):
                errors.append(f"{draft.name}:{i}: 사용자 결정의 근거에 사용자 답 인용(\"...\")이 없다")
            for no, qs, text in quoted:
                if qs:
                    errors += [f"{sources.name}:{no}: {r}" for r in check_quotes(qs, text)]
    # 초안 줄에는 결정이라고 쓰지 않고 근거에만 `사용자 결정(날짜)`를 적은 항목도 인용을 대조한다.
    decided = {no for rng, no, _ in entries for i in rng if DECISION.search(lines[i - 1])}
    for _, no, text in entries:
        if no not in decided and DECISION.search(text):
            qs = QUOTE.findall(text)
            errors += [f"{sources.name}:{no}: {r}" for r in check_quotes(qs, text)] if qs else [
                f"{sources.name}:{no}: 사용자 결정의 근거에 사용자 답 인용(\"...\")이 없다"]
    return errors


def main() -> int:
    if len(sys.argv) not in (2, 3):
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        return 2
    draft = Path(sys.argv[1])
    sources = Path(sys.argv[2]) if len(sys.argv) == 3 else draft.with_name(draft.name + ".sources.md")
    errors = check(draft, sources)
    print("\n".join(errors) if errors else "ok")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())

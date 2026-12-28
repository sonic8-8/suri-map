#!/usr/bin/env python3
"""PR을 열기 전에 문제 해결 기록을 검토했는지 확인하는 PreToolUse hook.

`gh pr create --body-file <실행 기록 폴더>/writing/<본문>`이면 그 실행 기록 폴더의
log.md에 `문제 해결 기록 검토:` 줄이 있어야 통과한다. 없으면 명령이 exit 2로 막힌다.
막힌 이유는 stderr로 Claude에 돌아간다.
"""
import json
import shlex
import sys
from pathlib import Path

MARK = "문제 해결 기록 검토:"
HOW = (
    "PR을 열기 전에 이번 작업에 문제 해결 기록으로 남길 것이 있는지 판단한다. "
    "루트 AGENTS.md의 세 조건(원인을 찾는 과정, 해결법 선택, 전후 수치 확인)을 모두 충족하면 대상이다. "
    "판단 결과는 실행 기록 폴더의 log.md에 "
    f"'- {MARK} 대상(<경로>)' 또는 '- {MARK} 대상 아님(<이유>)'으로 한 줄 적는다. "
    "대상이면 기록 작성과 승인 절차는 agents/orchestrator.md의 '문제 해결 기록' 항목을 따른다."
)


def words_of(command: str) -> list[str]:
    try:
        lexer = shlex.shlex(command, posix=True, punctuation_chars=True)
        lexer.whitespace_split = True
        return list(lexer)
    except ValueError:
        return command.split()


def is_pr_create(words: list[str]) -> bool:
    return any(words[i : i + 3] == ["gh", "pr", "create"] for i in range(len(words)))


def body_file(words: list[str]) -> str | None:
    for i, word in enumerate(words):
        if word in ("--body-file", "-F") and i + 1 < len(words):
            return words[i + 1]
        if word.startswith("--body-file="):
            return word.split("=", 1)[1]
    return None


def check(command: str, cwd: str) -> str | None:
    """막을 이유. 통과면 None."""
    words = words_of(command)
    if not is_pr_create(words):
        return None
    path = body_file(words)
    if path is None:
        return "PR 본문을 실행 기록 폴더의 writing/ 아래 파일로 넘기지 않았다. " + HOW
    body = Path(cwd, path).resolve()
    if body.parent.name != "writing":
        return f"PR 본문 {path}가 실행 기록 폴더의 writing/ 아래에 없다. " + HOW
    log = body.parent.parent / "log.md"
    if log.is_file() and MARK in log.read_text(encoding="utf-8"):
        return None
    return f"{log}에 '{MARK}' 줄이 없다. " + HOW


def self_test() -> int:
    import tempfile

    with tempfile.TemporaryDirectory() as d:
        run = Path(d, "run")
        (run / "writing").mkdir(parents=True)
        (run / "writing/pr-body.md").write_text("본문", encoding="utf-8")
        cmd = f"gh pr create --base develop --title t --body-file {run}/writing/pr-body.md"
        cases = [
            ("other commands pass", "git status", True),
            ("searching for the command text passes", 'grep -n "gh pr create" a.md', True),
            ("text inside a heredoc passes", "python3 - <<'EOF'\nx = 'gh pr create'\nEOF", True),
            ("a pr create after another command blocks", "git push; " + cmd, False),
            ("a pr create joined by && blocks", "git push&&" + cmd, False),
            ("no review line blocks", cmd, False),
            ("body outside writing/ blocks", f"gh pr create --body-file {d}/x.md", False),
            ("no body file blocks", "gh pr create --title t --body b", False),
        ]
        failed = 0
        for name, command, passes in cases:
            ok = (check(command, d) is None) == passes
            print(("PASS " if ok else "FAIL ") + name)
            failed += not ok
        (run / "log.md").write_text(f"- {MARK} 대상 아님(코드 제거만 했다)\n", encoding="utf-8")
        ok = check(cmd, d) is None
        print(("PASS " if ok else "FAIL ") + "review line passes")
        failed += not ok
    return 1 if failed else 0


def main() -> int:
    if sys.argv[1:] == ["--self-test"]:
        return self_test()
    data = json.load(sys.stdin)
    reason = check(data.get("tool_input", {}).get("command", ""), data.get("cwd", "."))
    if reason is None:
        return 0
    print(reason, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())

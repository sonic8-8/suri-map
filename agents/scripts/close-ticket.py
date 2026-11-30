#!/usr/bin/env python3
"""검수를 통과한 티켓 Issue를 완료로 표시한다.

본문의 `## Acceptance criteria` 체크박스를 체크하고, 댓글 하나를 쓰고, Issue를 닫는다.
옵션 없이 실행하면 바뀔 본문 diff와 댓글만 보여 준다. 사용자 승인을 받은 뒤 `--apply`로 실행한다.
PR의 `Closes`로 이미 닫힌 티켓은 `--checks-only`로 댓글 없이 체크박스만 체크한다.

usage: close-ticket.py <issue> <comment-file> [--apply]
       close-ticket.py <issue> --checks-only [--apply]
       close-ticket.py --self-check
"""
import difflib
import json
import re
import subprocess
import sys
import tempfile

HEADING = '## Acceptance criteria'
# 댓글 목록 줄의 머리말. agents/orchestrator.md 흐름 5의 머리말 기준이 이 목록이다.
PREFIX = re.compile(
    r'- (커밋|사용자 결정(\(\d{4}-\d{2}-\d{2}\))?|리뷰에서 찾아 고친 것|검수에서 찾아 고친 것'
    r'|(\S+ )*확인에서 찾은 동작|(\S+ )*확인의 조건|실행하지 않은 검증): ')


def comment_problems(text):
    """첫 줄 다음의 들여 쓰지 않은 줄이 머리말 목록으로 시작하지 않으면 그 줄을 돌려준다.

    목록이 아닌 문단도 거절된다. 들여 쓴 하위 목록은 검사 대상이 아니다.
    """
    problems = []
    for n, line in enumerate(text.split('\n')[1:], 2):
        if line.strip() and not line.startswith(' ') and not PREFIX.match(line):
            problems.append(f'{n}: {line[:40]}')
    return problems


def section_bounds(lines):
    try:
        start = lines.index(HEADING)
    except ValueError:
        raise SystemExit(f'no "{HEADING}" heading')
    end = next((i for i in range(start + 1, len(lines)) if lines[i].startswith('## ')), len(lines))
    return start, end


def check_acceptance_criteria(body):
    """AC 절의 `- [ ]`만 `- [x]`로 바꾼다. 다른 절의 체크박스는 그대로 둔다."""
    lines = body.split('\n')
    start, end = section_bounds(lines)
    section = [line.replace('- [ ] ', '- [x] ', 1) for line in lines[start:end]]
    return '\n'.join(lines[:start] + section + lines[end:])


def gh(*args):
    return subprocess.run(['gh', *args], check=True, capture_output=True, text=True).stdout


def main(issue, comment_file, apply):
    """comment_file이 None이면 이미 닫힌 티켓의 체크박스만 체크한다."""
    current = json.loads(gh('issue', 'view', issue, '--json', 'body,state'))
    if current['state'] != ('CLOSED' if comment_file is None else 'OPEN'):
        raise SystemExit(f'#{issue} is {current["state"]}')
    checked = check_acceptance_criteria(current['body'])
    sys.stdout.writelines(difflib.unified_diff(
        current['body'].splitlines(True), checked.splitlines(True), f'#{issue} before', f'#{issue} after'))
    if comment_file is not None:
        with open(comment_file, encoding='utf-8') as f:
            comment = f.read()
        problems = comment_problems(comment.rstrip('\n'))
        if problems:
            raise SystemExit('댓글 줄의 머리말이 agents/orchestrator.md 흐름 5의 목록과 다르다:\n' + '\n'.join(problems))
        print(f'\n--- comment on #{issue}\n{comment}\n--- then close #{issue} as completed')
    if not apply:
        return
    with tempfile.NamedTemporaryFile('w', suffix='.md', encoding='utf-8') as body_file:
        body_file.write(checked)
        body_file.flush()
        gh('issue', 'edit', issue, '--body-file', body_file.name)
    if comment_file is None:
        if '- [ ] ' in after_section(json.loads(gh('issue', 'view', issue, '--json', 'body'))['body']):
            raise SystemExit(f'#{issue} has unchecked criteria')
        print(f'#{issue} checked')
        return
    gh('issue', 'comment', issue, '--body-file', comment_file)
    gh('issue', 'close', issue, '--reason', 'completed')
    after = json.loads(gh('issue', 'view', issue, '--json', 'body,state'))
    if after['state'] != 'CLOSED' or '- [ ] ' in after_section(after['body']):
        raise SystemExit(f'#{issue} not fully closed: {after["state"]}')
    print(f'#{issue} closed')


def after_section(body):
    lines = body.split('\n')
    start, end = section_bounds(lines)
    return '\n'.join(lines[start:end])


def self_check():
    body = '## What\n\n- [ ] keep\n\n## Acceptance criteria\n\n- [ ] a\n  - nested\n- [x] b\n- [ ] c\n\n## Blocked by\n\n- [ ] keep too'
    got = check_acceptance_criteria(body)
    assert got == body.replace('- [ ] a', '- [x] a').replace('- [ ] c', '- [x] c'), got
    assert check_acceptance_criteria('## Acceptance criteria\n- [ ] last') == '## Acceptance criteria\n- [x] last'
    try:
        check_acceptance_criteria('## Other\n- [ ] x')
        raise AssertionError('missing heading accepted')
    except SystemExit:
        pass
    first = '검수를 통과해 닫는다.'
    good = first + '\n\n- 커밋: abc.\n- 사용자 결정(2026-11-27): a.\n  - 하위 목록\n- 로컬 Keycloak 확인에서 찾은 동작: b.\n- 로컬 확인의 조건: c.\n- 실행하지 않은 검증: d.'
    assert comment_problems(good) == [], comment_problems(good)
    assert [p[0] for p in comment_problems(first + '\n- 받아들인 동작: a.\n남은 차이')] == ['2', '3']
    assert comment_problems(first + '\n- 사용자 결정: 날짜 없음') == []
    assert comment_problems(first + '\n- 남은 일: a.') != []
    print('PASS only the Acceptance criteria section is checked, and a body without it is refused')
    print('PASS a comment is refused unless every top-level line after the first starts with a listed prefix')


if __name__ == '__main__':
    if sys.argv[1:] == ['--self-check']:
        self_check()
    elif len(sys.argv) in (3, 4) and sys.argv[3:] in ([], ['--apply']):
        main(sys.argv[1], None if sys.argv[2] == '--checks-only' else sys.argv[2], sys.argv[3:] == ['--apply'])
    else:
        print(__doc__, file=sys.stderr)
        sys.exit(2)

# Run: python3 -I brain/wiki/test_check.py  (builds a throwaway repo, checks every item once)
import sqlite3, subprocess, sys, tempfile
from pathlib import Path

CHECK = Path(__file__).with_name('check.py')
r = Path(tempfile.mkdtemp())
git = lambda *a: subprocess.run(['git', *a], cwd=r, check=True, capture_output=True, text=True).stdout.strip()
git('init', '-q')
(r / 'docs/inbox').mkdir(parents=True)
(r / 'docs/prd.md').write_text('# PRD\n## 3. Goals\n옛 줄\n')
(r / 'docs/inbox/new.md').write_text('# 새 문서\n')
git('add', '.')
git('-c', 'user.name=t', '-c', 'user.email=t@t', 'commit', '-qm', 'docs')
old = git('rev-parse', 'HEAD')
(r / 'docs/prd.md').write_text('# PRD\n## 3. Goals\n새 줄\n')
(r / 'brain/wiki/domains').mkdir(parents=True)
(r / 'brain/code-map').mkdir()
con = sqlite3.connect(r / 'brain/code-map/map-index.db')
con.execute('create table nodes(id text primary key, kind text, file text, line int, end_line int)')
con.execute('create table edges(src text, dst text, kind text, line int, certainty text, path text)')
con.execute("insert into nodes values ('be/A.java#A.save(Marker)', 'method', 'be/A.java', 1, 2)")
con.commit()
(r / 'brain/wiki/domains/마커.md').write_text(f'''---
title: 마커
description: 마커 도메인
type: pattern
created: 2026-12-10
updated: 2026-12-10
checked: {old}
---
마커 페이지. [[docs/late]] [[docs/prd#3. Goals]] [[docs/prd#없는 절]] [[brain/wiki/없는-페이지]] `[[예시]]` `a` 뒤 [[brain/wiki/숨은-페이지]] `b`

## 설계 결정

### 왜 마커인가

이유. [[docs/prd#3. Goals]] [[docs/inbox/new]] [[docs/prd#3. Goals]]

## 열린 질문

- 왜 계정인가 (미확인)

## 코드

- [코드:: `be/A.java#A.save`] 괄호 없이 모든 오버로드
- [코드:: `be/A.java#A`] 클래스만
- [코드:: `be/Gone.java#Gone.x`] 없는 것

## 관계

- [충족:: [[docs/prd#3. Goals]]] 목표
- [관련:: [[docs/prd]]] 모르는 관계
''')
(r / 'docs/late.md').write_text('# 늦게 들어온 원본\n')
git('add', 'docs/late.md')
git('-c', 'user.name=t', '-c', 'user.email=t@t', 'commit', '-qm', 'late')
(r / 'brain/wiki/domains/옛.md').write_text('---\ntitle: 옛\ndescription: d\ntype: domain\ncreated: 2026-12-10\nupdated: 2026-12-10\nchecked: 0000000\n---\n[[docs/late]]\n')
(r / 'brain/wiki/LOG.md').write_text('## [2026-12-10] ingest | docs/prd.md\n## 틀린 제목\n')
p = subprocess.run([sys.executable, '-I', str(CHECK), str(r)], capture_output=True, text=True)
out = p.stdout
for want in ('없는 절 brain/wiki/domains/마커.md: [[docs/prd#없는 절]]', '깨진 링크 brain/wiki/domains/마커.md: [[brain/wiki/없는-페이지]]', '깨진 링크 brain/wiki/domains/마커.md: [[brain/wiki/숨은-페이지]]',
             'type이 폴더와 다름', '지도에 없는 코드 ID brain/wiki/domains/마커.md: be/Gone.java#Gone.x',
             '모르는 관계 brain/wiki/domains/마커.md: 관련', '메서드까지 쓰지 않은 코드 ID brain/wiki/domains/마커.md: be/A.java#A ', '관계 형식 brain/wiki/domains/마커.md: - [관련::',
             'LOG 제목 형식: ## 틀린 제목', '원본이 바뀜', '-옛 줄', '+새 줄', '열린 질문 brain/wiki/domains/마커.md: - 왜 계정인가',
             'inbox 대기 0일 docs/inbox/new.md', 'Error 10, Warning 1, Info 2, 대조 1', 'checked 커밋이 없음 brain/wiki/domains/옛.md: 0000000',
             '[대조] brain/wiki/domains/마커.md "왜 마커인가"\n    docs/prd.md:2-3 (3. Goals)\n    docs/inbox/new.md (절 없음: 규칙의 낱말로 grep)\n    페이지 코드 be/A.java#A.save'):
    assert want in out, (want, out)
for wrong in ('docs/late.md (', 'A.save]', '[[예시]]', '3. Goals]]\n', '충족'):
    assert wrong not in out.split('[대조]')[0].replace('지도에 없는 코드 ID brain/wiki/domains/마커.md: be/Gone', ''), (wrong, out)
assert p.returncode == 1
print('ok')

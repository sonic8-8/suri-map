"""Mechanical wiki check shared by the wiki-ingest and wiki-lint skills. Usage: python3 -I check.py [repo]
Error: code ids missing from the map or naming only a class or a file, broken links, page head fields, relation lines, LOG titles.
Warning: a source the page links to that changed since the page's `checked` commit, with the changed lines; code changed after
the code map was built (the map's ids may be missing or old). Info: docs/inbox waits, open questions.
Comparison list: for each design decision (### under 설계 결정, a bullet under 지키지 않으면), the rule sources it links
with the line range of the linked section, and the page's code ids. wiki-lint judges every line; it is not an Error.
Exits 1 when there is an Error. Whether a sentence still matches its source is the semantic check, left to the agent."""
import datetime, re, sqlite3, subprocess, sys
from pathlib import Path

R = Path(sys.argv[1] if len(sys.argv) > 1 else '.').resolve()
KINDS = ('속함', '사례', '지지', '반박', '대체', '충족')
TYPES = {'domains': 'domain', 'patterns': 'pattern', 'lessons': 'lesson', 'syntheses': 'synthesis'}
WL = re.compile(r'\[\[([^\]|#]+)(?:#([^\]|]+))?(?:\|[^\]]*)?\]\]')
CODE = re.compile(r'\[코드::\s*`([^`]+)`\]')
REL = re.compile(r'^- \[(' + '|'.join(KINDS) + r'):: \[\[[^\]]+\]\]\] \S')
err, warn, info = [], [], []


def git(*a):
    return subprocess.run(['git', *a], cwd=R, capture_output=True, text=True)


def nocode(t):  # example links and relations inside code are not checked; [코드:: `ID`] keeps its plain id
    return re.sub(r'`[^`\n]*`', lambda m: '' if '[[' in m[0] or '::' in m[0] else m[0], re.sub(r'```.*?```', '', t, flags=re.S))


def headings(f):
    return {h.replace('`', '').strip() for h in re.findall(r'^#{1,6}\s+(.*)$', f.read_text(encoding='utf-8'), re.M)}


def span(f, anchor):  # 1-based lines of the section the anchor names, up to the next heading of its level or higher
    lines = f.read_text(encoding='utf-8').splitlines()
    for i, l in enumerate(lines):
        m = re.match(r'^(#{1,6})\s+(.*)$', l)
        if m and m.group(2).replace('`', '').strip() == anchor:
            end = next((j for j in range(i + 1, len(lines)) if (n := re.match(r'^(#{1,6})\s', lines[j])) and len(n.group(1)) <= len(m.group(1))), len(lines))
            return f'{i + 1}-{end}'
    return None


def decisions(text):  # (title, body) of each decision item: ### under 설계 결정, each bullet under 지키지 않으면
    out = []
    for block in re.split(r'^### ', '\n'.join(section(text, '설계 결정')), flags=re.M)[1:]:
        title, _, body = block.partition('\n')
        out.append((title.strip(), body))
    out += [(WL.sub('', l[2:]).strip()[:40], l) for l in section(text, '지키지 않으면') if l.startswith('- ')]
    return out


def section(text, name):
    m = re.search(r'^## ' + name + r'\n(.*?)(?=^## |\Z)', text, re.M | re.S)
    return m.group(1).splitlines() if m else []


files = sorted(p for p in (R / 'brain/wiki').rglob('*.md') if p.name != 'AGENTS.md')
pages = [p for p in files if p.name != 'LOG.md']
db = R / 'brain/code-map/map-index.db'
con = sqlite3.connect(db) if db.exists() else None
if not con:
    info.append('지도 없음(brain/code-map/map-index.db): 코드 ID 점검을 건너뜀')
else:
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent / 'code-map'))
    from read import stale
    if notice := stale(con)[1]:
        warn.append(notice)

for f in files:
    p, text = f.relative_to(R).as_posix(), nocode(f.read_text(encoding='utf-8'))
    for t, a in WL.findall(text):
        t = t.strip()
        g = R / t if (R / t).is_file() else R / (t + '.md')
        if not g.is_file():
            err.append(f'깨진 링크 {p}: [[{t}]]')
        elif a and a.replace('`', '').strip() not in headings(g):
            err.append(f'없는 절 {p}: [[{t}#{a}]]')
    for i in CODE.findall(text) if con else []:
        # a name without parameter types means every overload; a class or a file alone does not name a method
        if con.execute("select 1 from nodes where id=? or id like ? limit 1", (i, i + '(%')).fetchone() or \
                con.execute('select 1 from edges where dst=? limit 1', (i,)).fetchone():
            continue
        if con.execute("select 1 from nodes where id like ? or id like ? limit 1", (i + '.%', i + '#%')).fetchone():
            err.append(f'메서드까지 쓰지 않은 코드 ID {p}: {i} (결정을 지키는 메서드의 ID로 바꾼다: find-id)')
        else:
            err.append(f'지도에 없는 코드 ID {p}: {i}')

for f in pages:
    p, raw = f.relative_to(R).as_posix(), f.read_text(encoding='utf-8')
    head = re.match(r'---\n(.*?)\n---\n', raw, re.S)
    head = head.group(1) if head else ''
    for k in ('title', 'description', 'type', 'created', 'updated', 'checked'):
        if not re.search(r'^' + k + r':\s*\S', head, re.M):
            err.append(f'페이지 머리에 {k} 없음 {p}')
    want = TYPES.get(f.relative_to(R / 'brain/wiki').parts[0])
    got = re.search(r'^type:\s*(\S+)', head, re.M)
    if got and got.group(1) != want:
        err.append(f'type이 폴더와 다름 {p}: {got.group(1)}, 폴더는 {want}')
    chk = re.search(r'^checked:\s*(\S+)', head, re.M)
    if chk and git('cat-file', '-e', chk.group(1) + '^{commit}').returncode:
        err.append(f'checked 커밋이 없음 {p}: {chk.group(1)}')
        chk = None
    srcs = sorted({g.relative_to(R).as_posix() for t, _ in WL.findall(nocode(raw)) for g in [R / t.strip(), R / (t.strip() + '.md')]
                   if g.is_file() and not g.relative_to(R).as_posix().startswith('brain/wiki/')})
    for s in srcs if chk else []:
        base = chk.group(1)
        if git('cat-file', '-e', f'{base}:{s}').returncode:
            # shortcut: a source first committed after `checked` counts as read in that first version (ingest commits the
            # page with the source it moved out of docs/inbox); a later link to an older file would skip its changes
            added = git('log', '--diff-filter=A', '--format=%H', f'{base}..HEAD', '--', s).stdout.split()
            if not added:
                continue                      # not committed yet: the page was written against this working copy
            base = added[-1]
        lines = [l for l in git('diff', '--unified=0', base, '--', s).stdout.splitlines()
                 if l[:1] in '+-' and l[:3] not in ('+++', '---')]
        if lines:
            warn.append(f'원본이 바뀜 {p}: {s} ({base[:8]} 이후)\n    ' +
                        '\n    '.join(lines[:20] + ([f'… {len(lines) - 20}줄 더'] if len(lines) > 20 else [])))
    text = nocode(raw)
    for k in re.findall(r'\[([^\[\]:`]+)::', text):
        if k not in KINDS + ('코드',):
            err.append(f'모르는 관계 {p}: {k}')
    for line in section(text, '관계'):
        if line.strip() and not REL.match(line):
            err.append(f'관계 형식 {p}: {line[:60]}')
    for line in section(text, '열린 질문'):
        if line.strip():
            info.append(f'열린 질문 {p}: {line.strip()[:80]}')

pairs = []
for f in pages:
    text = nocode(f.read_text(encoding='utf-8'))
    ids = [i for line in section(text, '코드') for i in CODE.findall(line)]
    for title, body in decisions(text):
        rows = []
        for t, a in WL.findall(body):
            g = R / t.strip() if (R / t.strip()).is_file() else R / (t.strip() + '.md')
            if t.strip().startswith('docs/') and g.is_file():
                where = span(g, a.replace('`', '').strip()) if a else None
                rows.append(f'{g.relative_to(R).as_posix()}' + (f':{where} ({a})' if where else ' (절 없음: 규칙의 낱말로 grep)'))
        rows += [f'코드 {i}' for i in CODE.findall(body)] or [f'페이지 코드 {i}' for i in ids]
        pairs.append(f'{f.relative_to(R).as_posix()} "{title}"\n    ' + '\n    '.join(dict.fromkeys(rows) or ['(링크 없음)']))

log = R / 'brain/wiki/LOG.md'
for line in log.read_text(encoding='utf-8').splitlines() if log.exists() else []:
    if line.startswith('## ') and not re.match(r'^## \[\d{4}-\d{2}-\d{2}\] (ingest|query|lint) \| \S', line):
        err.append(f'LOG 제목 형식: {line[:60]}')

inbox = R / 'docs/inbox'
for e in sorted(inbox.iterdir()) if inbox.is_dir() else []:
    if e.name.startswith('.'):
        continue
    added = git('log', '--diff-filter=A', '--format=%as', '--', e.relative_to(R).as_posix()).stdout.split()
    since = datetime.date.fromisoformat(added[-1]) if added else datetime.date.fromtimestamp(e.stat().st_mtime)
    info.append(f'inbox 대기 {(datetime.date.today() - since).days}일 docs/inbox/{e.name}')

print('\n'.join(['[Error] ' + e for e in err] + ['[Warning] ' + w for w in warn] + ['[Info] ' + i for i in info]))
print('\n'.join('[대조] ' + x for x in pairs))
print(f'Error {len(err)}, Warning {len(warn)}, Info {len(info)}, 대조 {len(pairs)}')
sys.exit(1 if err else 0)

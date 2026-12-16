"""Mechanical check of the code map for the code-map-lint skill. Usage: python3 -I check.py [map db]
Prints the places where the map may have missed a call or joined one by guess. The skill judges each line against the code.
Exits 1 when the map has no node from a source folder that has code: the map is unusable for that part."""
import os, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from build import AN, BE, MOCK
from read import base, is_test, runtime_url_requests, meta_of, open_db, stale


def overlapping(routes):
    """pairs of same-verb routes where one has a literal word and the other {} in the same slot. routes: {route id: path
    with {UUID} slots, or None}. A {UUID} never takes a literal word, so it makes no pair with one."""
    split = [(r, r[6:].split(' ', 1)[0], (p or r[6:].split(' ', 1)[1].split(' [')[0]).split('/')) for r, p in sorted(routes.items())]
    for i, (a, va, pa) in enumerate(split):
        for b, vb, pb in split[i + 1:]:
            # the slots that differ; {UUID} and {} are both variables, not a difference
            diff = [(x, y) for x, y in zip(pa, pb) if x != y and {x, y} != {'{}', '{UUID}'}]
            if va == vb and len(pa) == len(pb) and diff and all('{}' in d for d in diff):
                yield a, b


def findings(con):
    con.create_function('is_test', 1, lambda p: is_test((p or '').split('#')[0]))  # backend, mock-112 and web tests (a.test.ts)
    for src, line, path, dst in con.execute("select src, line, path, dst from edges where kind='requests' and "
                                            "dst not in (select id from nodes) order by src, line"):
        yield '받는 경로 없음', f'{src} (줄 {line}) → {dst} (호출 경로 {path})'
    # a route whose controller is a test class is a fixture: no client is expected
    for route, ctrl in con.execute("select n.id, h.dst from nodes n join edges h on h.src=n.id and h.kind='handles' where "
                                   "not is_test(h.dst) and not exists "
                                   "(select 1 from edges e where e.kind='requests' and e.certainty<>'guess' and e.dst=n.id "
                                   "and not is_test(e.src)) order by n.id"):
        yield '부르는 곳 없음', f'{route} ← {ctrl}'
    # a guessed request a person can confirm by writing it down by hand; a guessed read (an enum name in SQL) is shown by impact
    for src, line, path, dst in con.execute("select src, line, path, dst from edges where kind='requests' and certainty='guess' "
                                            "and not is_test(src) order by dst, src"):
        yield '추측 연결', f'{src} (줄 {line}) → {dst} (호출 경로 {path})'
    # a call to or from an id the map has no node for: the builder made a wrong id (a bug of build.py, not of the code)
    for src, line, dst in con.execute("select src, line, dst from edges where kind='call' and (dst not in (select id from nodes) "
                                      "or src not in (select id from nodes)) order by src, line"):
        yield '없는 노드로 가는 호출', f'{src} (줄 {line}) → {dst}'
    for a, b in overlapping(dict(con.execute("select n.id, h.path from nodes n left join edges h on h.src=n.id and h.kind='handles' "
                                             "where n.kind='route'"))):
        yield '겹치는 경로', f'{a} / {b}'


def broken_runtime_url_requests(con, repo):
    ids = {i for (i,) in con.execute('select id from nodes')}
    ids |= {base(i) for i in ids}
    wrong = []
    for src, dst, _why in runtime_url_requests(repo, wrong):
        if gone := [n for n in (src, dst) if n not in ids]:
            yield '직접 적은 연결이 끊김', f'{src} → {dst} ({", ".join(gone)} 없음)'
    for n, why in wrong:
        yield '직접 적은 줄이 틀림', f'{n}줄: {why}'


def empty_roots(con, repo):
    for root in BE[1] + AN[1] + MOCK[1] + ['frontend/src']:
        files = subprocess.run(['git', '-C', repo, 'ls-files', root], capture_output=True, text=True).stdout.split('\n')
        has_code = any(f.endswith(('.java', '.kt', '.ts', '.tsx')) for f in files)
        if has_code and not con.execute('select 1 from nodes where file like ? limit 1', (root + '/%',)).fetchone():
            yield root


if __name__ == '__main__':
    con = open_db(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, 'map-index.db'))
    if notice := stale(con)[1]:
        print(f'[{notice}]')
    repo = meta_of(con)['repo']
    missing = list(empty_roots(con, repo))
    rows = [('빠진 폴더', r) for r in missing] + list(findings(con)) + list(broken_runtime_url_requests(con, repo))
    for kind, text in rows:
        print(f'[{kind}] {text}')
    print(f'모두 {len(rows)}줄')
    sys.exit(1 if missing else 0)

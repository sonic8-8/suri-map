# Run: python3 -I brain/code-map/test_check.py  (a tiny made-up map with every finding once)
import os, sqlite3, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
with tempfile.TemporaryDirectory() as repo:
    for f in ('frontend/src/a.ts', 'android/app/src/main/java/B.kt', 'backend/src/main/java/C.java'):
        os.makedirs(os.path.dirname(os.path.join(repo, f)))
        open(os.path.join(repo, f), 'w').close()
    os.makedirs(os.path.join(repo, 'brain/code-map'))
    with open(os.path.join(repo, 'brain/code-map/requests-to-runtime-urls.tsv'), 'w') as f:
        f.write('# from\tto\twhy\nfrontend/src/a.ts#get\troute:GET /t\tx\r\nfrontend/src/a.ts#gone\troute:GET /api/a/events\tx\n'
                '  # an indented comment\nroute:GET /t\tfrontend/src/a.ts#get\tthe two ends swapped\nfrontend/src/a.ts#get\troute:GET /t\n')
    git = lambda *a: subprocess.run(['git', '-C', repo, '-c', 'user.name=t', '-c', 'user.email=t@t', *a],
                                    check=True, capture_output=True, text=True).stdout.strip()
    git('init', '-q'), git('add', '.'), git('commit', '-qm', 'a')
    db = os.path.join(repo, 'm.db')
    con = sqlite3.connect(db)
    con.executescript('create table meta(key, value); create table nodes(id, kind, file, line, end_line);'
                      'create table edges(src, dst, kind, line, certainty, path);')
    con.executemany('insert into meta values (?, ?)', [('commit', git('rev-parse', 'HEAD')), ('repo', repo)])
    con.executemany('insert into nodes values (?, ?, ?, 1, 1)', [
        ('frontend/src/a.ts#get', 'function', 'frontend/src/a.ts'),
        ('backend/src/main/java/C.java#C.x()', 'method', 'backend/src/main/java/C.java')] +
        [(r, 'route', None) for r in ('route:GET /api/a/events', 'route:GET /api/a/{}', 'route:GET /api/a/{} [X=1]', 'route:GET /t',
                                    'route:GET /u/events', 'route:GET /u/{}', 'route:GET /v/{}', 'route:GET /v/{} [X=1]')])
    con.executemany('insert into edges values (?, ?, ?, 3, ?, ?)', [
        ('frontend/src/a.ts#get', 'route:GET /api/a/events', 'requests', 'guess', '/api/a/{string}'),
        ('frontend/src/a.test.ts#t', 'route:GET /api/a/{}', 'requests', 'certain', '/api/a/{}'),  # a web test is a test
        ('frontend/src/a.test.ts#t', 'route:GET /api/a/events', 'requests', 'guess', '/api/a/{string}'),
        ('frontend/src/a.ts#get', 'route:GET /gone', 'requests', 'certain', '/gone'),
        ('route:GET /api/a/{}', 'backend/src/main/java/C.java#C.x()', 'handles', 'certain', None),
        ('route:GET /api/a/events', 'backend/src/main/java/C.java#C.x()', 'handles', 'certain', None),
        ('route:GET /t', 'backend/src/test/java/T.java#T.t()', 'handles', 'certain', None),
        ('route:GET /u/events', 'backend/src/test/java/T.java#T.u()', 'handles', 'certain', '/u/events'),
        ('route:GET /u/{}', 'backend/src/test/java/T.java#T.v()', 'handles', 'certain', '/u/{UUID}'),
        ('backend/src/test/java/T.java#T.t()', 'route:GET /api/a/{}', 'requests', 'certain', '/api/a/{}'),
        ('backend/src/test/java/T.java#T.t()', 'route:GET /api/a/events', 'requests', 'guess', '/api/a/{String}'),
        ('route:GET /v/{}', 'backend/src/test/java/T.java#T.w()', 'handles', 'certain', '/v/{UUID}'),
        ('route:GET /v/{} [X=1]', 'backend/src/test/java/T.java#T.w()', 'handles', 'certain', '/v/{}'),
        ('backend/src/main/java/C.java#C.x()', 'backend/src/main/java/C.java#C.y()', 'call', 'certain', None)])  # a build bug
    con.commit()
    p = subprocess.run([sys.executable, '-I', os.path.join(HERE, 'check.py'), db], capture_output=True, text=True)
    for want in ('[빠진 폴더] android/app/src/main/java\n',
                 '[받는 경로 없음] frontend/src/a.ts#get (줄 3) → route:GET /gone (호출 경로 /gone)',
                 '[부르는 곳 없음] route:GET /api/a/{} ← backend/src/main/java/C.java#C.x()',
                 '[부르는 곳 없음] route:GET /api/a/events ← ',  # a guess is not a client
                 '[추측 연결] frontend/src/a.ts#get (줄 3) → route:GET /api/a/events (호출 경로 /api/a/{string})',
                 '[겹치는 경로] route:GET /api/a/events / route:GET /api/a/{}\n', 
                 '[직접 적은 연결이 끊김] frontend/src/a.ts#gone → route:GET /api/a/events (frontend/src/a.ts#gone 없음)\n',
                 # a row must be "code <tab> route:… <tab> reason"; a wrong one is reported, not read and not a crash
                 '[직접 적은 줄이 틀림] 5줄: 요청을 보내는 쪽이 route:이다\n', '[직접 적은 줄이 틀림] 6줄: 칸이 3개가 아니다\n',
                 '[없는 노드로 가는 호출] backend/src/main/java/C.java#C.x() (줄 3) → backend/src/main/java/C.java#C.y()\n', '모두 11줄'):
        assert want in p.stdout, (want, p.stdout, p.stderr)
    # a test's request is neither a client nor a guess to judge
    # a test controller's route needs no client, two routes that differ only by header do not overlap
    assert 'a.test.ts' not in p.stdout, p.stdout
    assert 'route:GET /t ' not in p.stdout and '/api/a/{} / route:GET /api/a/{} [X=1]' not in p.stdout, p.stdout
    # a UUID is never the word "events", and differs from another type only by name
    assert '/u/events' not in p.stdout and '/v/' not in p.stdout, p.stdout
    assert '지도가 늦음' not in p.stdout and p.returncode == 1, p.stdout
print('ok')

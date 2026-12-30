#!/usr/bin/env python3
"""바뀐 코드에 영향받는 테스트만 돌리는 명령을 출력한다(Test Impact Analysis).

- 코드 지도(brain/code-map)에서 `read.py impact <ID> --list`와 같은 호출 관계로 테스트 파일을 찾는다.
- 바뀐 파일의 이름이 적힌 테스트와, 소스 폴더 전체를 검사하도록 작성된 테스트도 고른다. 소스를 텍스트로 검사하도록 작성된
  테스트는 호출 관계로 찾을 수 없다.
- 영향 범위를 알 수 없는 파일이 바뀌면 그 플랫폼의 전체 테스트를 돌린다. 다음 파일이 해당한다.
  - 코드 지도에 노드가 없는 파일(migration, 빌드 설정, 애플리케이션 설정 등)과 지운 파일
  - 코드 지도에 테스트까지 이어지는 호출이 없는 파일
  - 프레임워크를 거쳐 앱이나 요청 전체에서 실행되는 파일(예외 처리기, Aspect, Interceptor, Filter, 설정 클래스, MyBatis TypeHandler,
    Android Application)
  - `test-fixtures/`의 파일(`.md` 제외). 이때는 Backend와 Android의 전체 테스트를 돌린다.
- 코드 지도가 없거나 대상 커밋의 코드와 다르면 명령을 출력하지 않고 끝낸다.

usage: affected-tests.py [--db <map-index.db>] [--json] <base> [<head>]    (head를 빼면 스테이징한 변경)
       affected-tests.py --self-check

Jenkins에서 돌릴 테스트를 고를 때는 --json을 붙인다. 결과는 플랫폼마다 tests와 reasons로 나온다. tests의 값은 "full"(전체), 테스트 목록,
null(없음) 가운데 하나다. reasons에는 그렇게 정한 이유가 적힌다. --json을 붙이면 `backend/Dockerfile`이나 `frontend/Dockerfile`이 바뀌었을 때도
그 플랫폼의 전체 테스트를 고른다. Jenkins에서는 이 파일로 만든 이미지 안에서 테스트를 돌리기 때문이다.
"""
import collections
import contextlib
import io
import json
import re
import sqlite3
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'brain/code-map'))
import read

CHECKS = {
    'backend': './gradlew spotlessCheck compileTestJava',
    'frontend': 'npm run format:check && npm run typecheck && npm run build',
    'android': './gradlew ktlintCheck :app:assembleDebug',
    'mock-112': './gradlew compileTestJava',
}
GRADLE_TASK = {'backend': 'test', 'android': 'testDebugUnitTest', 'mock-112': 'test'}
# android/app/build.gradle.kts에서 testDebugUnitTest의 제외 대상이라 별도 task로 실행해야 하는 테스트다.
MEMORY_TEST = 'com.surimap.feature.search.SearchMapPathCacheMemoryTest'
MEMORY_TASK = 'searchMapPathCacheMemoryTest'
# @Service 같은 생성자 연결까지 넣으면 Backend 변경 대부분이 전체 실행이 된다.
CONTEXT_WIDE = re.compile(
    r'framework:(@(Bean|Configuration|SpringBootApplication|ControllerAdvice|RestControllerAdvice|ExceptionHandler|InitBinder|ModelAttribute'
    r'|Aspect|Around|Before|After|AfterReturning|AfterThrowing)|Application|[\w.]*(Interceptor|Filter|Configurer|TypeHandler))$')
NO_TEST_NEEDED = re.compile(r'\.md$|(^|/)(Dockerfile|nginx\.conf|\.dockerignore|\.gitignore|\.gitkeep)$')
CI_TEST_IMAGES = ('backend/Dockerfile', 'frontend/Dockerfile')
TEST_NAME = re.compile(r'/src/test/.*(Test|Tests|IT)\.(java|kt)$|\.(test|spec)\.tsx?$')
TEST_PATHS = (':(glob)*/src/test/**/*.java', ':(glob)*/app/src/test/**/*.kt', ':(glob)frontend/**/*.test.ts*', ':(glob)frontend/**/*.spec.ts*')
MAP_SOURCE = re.compile(r'\.(java|kt|tsx?)$|^backend/src/.*\.xml$|^mock-112/src/main/resources/static/.*\.js$')


def plan(changed, nodes_of, up, runnable, naming, scanning, performance):
    """바뀐 파일 {경로: 상태}에서 (전체 실행 이유, 돌릴 테스트, 파일이 바뀐 플랫폼, 영향받는 성능 테스트)를 정한다."""
    full, tests = collections.defaultdict(list), collections.defaultdict(set)
    touched, slow = set(), set()

    def reach(files):
        return {read.file_of(n) for n in read.reach(up, [n for f in files for n in nodes_of.get(f, ())], False)}

    for path, status in sorted(changed.items()):
        platform = path.split('/', 1)[0]
        reached, named = reach([path]), naming(path)
        hit = {path} | reached | named | reach(named)
        if platform == 'test-fixtures' and not NO_TEST_NEEDED.search(path):
            for consumer in ('backend', 'android'):
                full[consumer].append(f'{path}: Backend와 Android 테스트에서 함께 쓰는 입력이다')
        if platform in CHECKS and not NO_TEST_NEEDED.search(path):
            touched.add(platform)
            if '/src/main/' in path:
                hit |= {t for t in scanning if t.startswith(platform + '/')}
            is_test = path in runnable | performance or status == 'D' and TEST_NAME.search(path)
            reason = None if is_test else unknown_impact(path, status, platform, nodes_of.get(path, ()), up, reached & runnable)
            if reason:
                full[platform].append(f'{path}: {reason}')
        for test in hit & runnable:
            tests[test.split('/', 1)[0]].add(test)
        slow |= hit & performance
    return dict(full), dict(tests), touched, slow


def unknown_impact(path, status, platform, nodes, up, reached_tests):
    """호출 관계만으로 영향받는 테스트를 정할 수 없는 이유. 정할 수 있으면 None."""
    if status == 'D':
        return '지운 파일이라 호출 관계를 찾을 수 없다'
    if not nodes:
        return '코드 지도에 노드가 없다'
    links = sorted({src for n in nodes for src, _ in up.get(n, ()) if CONTEXT_WIDE.match(src)})
    if links:
        return f'프레임워크를 거쳐 앱이나 요청 전체에서 실행된다({", ".join(links)})'
    if not any(t.startswith(platform + '/') for t in reached_tests):
        return '코드 지도에 이 플랫폼의 테스트까지 이어지는 호출이 없다'
    return None


def class_names(files):
    return sorted(re.sub(r'^.*/src/test/java/|\.\w+$', '', f).replace('/', '.') for f in files)


def test_names(platform, files):
    """테스트 도구에 넘길 이름. Gradle은 클래스 이름, vitest는 frontend/ 아래 경로다."""
    return sorted(f.split('/', 1)[1] for f in files) if platform == 'frontend' else class_names(files)


def test_command(platform, files):
    """files가 None이면 전체 테스트 명령을 만든다."""
    if platform == 'frontend':
        return 'npx vitest run' + ''.join(f' \\\n  {f}' for f in test_names(platform, files or ()))
    task = GRADLE_TASK[platform]
    if files is None:
        return f'./gradlew {task}' + (f' {MEMORY_TASK}' if platform == 'android' else '')
    classes = test_names(platform, files)
    memory = MEMORY_TEST in classes
    classes = [c for c in classes if c != MEMORY_TEST]
    args = (f' {task}' + ''.join(f' \\\n  --tests {c}' for c in classes) if classes else '') + (f' {MEMORY_TASK}' if memory else '')
    return './gradlew' + args


def report(full, tests, touched, slow):
    out = []
    for platform in CHECKS:
        if platform not in touched and platform not in full and platform not in tests:
            continue
        check = CHECKS[platform] if platform in touched else None
        if platform in full:
            notes = ['# 전체 테스트를 돌린다. 이유:'] + [f'#   {reason}' for reason in full[platform]]
            command = test_command(platform, None)
        elif platform in tests:
            notes = [f'# 영향받는 테스트 파일 {len(tests[platform])}개']
            command = test_command(platform, tests[platform])
        else:
            notes, command = ['# 돌릴 테스트가 없다'], None
        if platform == 'android' and check and command:
            check, command = None, check + command.removeprefix('./gradlew')
        out.append(f'# {platform}')
        if check:
            out.append(f'(cd {platform} && {check})')
        out += notes
        if command:
            out.append(f'(cd {platform} && {command})')
        out.append('')
    if slow:
        filters = ''.join(f' --tests {c}' for c in class_names(slow))
        out += ['# 영향받는 성능 테스트가 있다. 기본 실행에서 제외되므로, 필요하면 아래 명령으로 따로 돌린다.',
                f'#   (cd backend && ./gradlew test -PincludePerformance{filters})']
    return '\n'.join(out).rstrip() or '# 돌릴 검증과 테스트가 없다'


def verdicts(full, tests, changed):
    """플랫폼마다 --json으로 출력할 판정과 이유."""
    out = {}
    for platform in CHECKS:
        image = [f'{f}: Jenkins에서 테스트를 돌리는 이미지가 바뀐다' for f in CI_TEST_IMAGES if f in changed and f.startswith(platform + '/')]
        if platform in full or image:
            out[platform] = {'tests': 'full', 'reasons': full.get(platform, []) + image}
        elif platform in tests:
            out[platform] = {'tests': test_names(platform, tests[platform]), 'reasons': [f'영향받는 테스트 파일 {len(tests[platform])}개']}
        else:
            out[platform] = {'tests': None, 'reasons': ['돌릴 테스트가 없다']}
    return out


def git(*args, ok=(0,)):
    done = subprocess.run(['git', '-C', str(ROOT), *args], capture_output=True, text=True)
    if done.returncode not in ok:
        sys.exit(f'git {args[0]}: {done.stderr.strip()}')
    return done.stdout


def grep_tests(tree, *pattern):
    found = git('grep', '-lz', *pattern, tree, '--', *TEST_PATHS, ok=(0, 1))
    return {f.split(':', 1)[1] for f in found.split('\0') if f}


def differing_from_map(con, tree):
    """지도를 만든 코드와 대상 커밋의 코드가 다른 파일."""
    meta = read.meta_of(con)
    built = json.loads(meta.get('dirty', '{}'))
    paths = set(git('diff', '--name-only', '--no-renames', '-z', meta['commit'], tree).split('\0')) | built.keys()

    def blobs(at):
        rows = (row.split('\t', 1) for row in git('ls-tree', '-rz', at).split('\0') if row)
        return {path: info.split()[2] for info, path in rows}

    mapped, target = {**blobs(meta['commit']), **built}, blobs(tree)
    return sorted(p for p in paths if MAP_SOURCE.search(p) and mapped.get(p, 'deleted') != target.get(p, 'deleted'))


def main(base, head, db, as_json):
    tree = head or git('write-tree').strip()
    con = read.open_db(db or str(ROOT / 'brain/code-map/map-index.db'))
    notice = read.stale(con)[1]
    if notice:
        sys.exit(notice)
    differing = differing_from_map(con, tree)
    if differing:
        shown = ', '.join(differing[:3]) + (' 외' if len(differing) > 3 else '')
        sys.exit(f'지도가 늦음: 지도를 만든 코드와 대상 커밋이 다른 파일 {len(differing)}개({shown}). {read.BUILD}')
    fields = git('diff', '--name-status', '--no-renames', '-z', base, tree).split('\0')
    nodes_of, up = collections.defaultdict(list), collections.defaultdict(list)
    for (node,) in con.execute('select id from nodes'):
        nodes_of[read.file_of(node)].append(node)
    for src, dst, certainty in con.execute('select src, dst, certainty from edges'):
        up[dst].append((src, certainty == 'certain'))
    test_files = set(git('ls-tree', '-r', '--name-only', '-z', tree).split('\0'))
    runnable = {f for f in test_files if TEST_NAME.search(f)} | grep_tests(tree, '-wE', '-e', '@(Test|ParameterizedTest|RepeatedTest|TestFactory)')
    performance = grep_tests(tree, '-E', '-e', r'^@Tag\("performance"\)')
    changed = dict(zip(fields[1::2], fields[::2]))
    planned = plan(
        changed, nodes_of, up, runnable - performance,
        lambda path: grep_tests(tree, '-wF', '-e', path.rsplit('/', 1)[-1]),
        grep_tests(tree, '-E', '-e', r'Files\.(walk|list|find)|walkTopDown'), performance)
    if as_json:
        ends = {'base': git('rev-parse', base).strip(), 'head': git('rev-parse', tree).strip()}
        print(json.dumps({**ends, 'platforms': verdicts(*planned[:2], changed)}, ensure_ascii=False, indent=2))
    else:
        print(report(*planned))


def self_check():
    be, an = 'backend/src/main/java/com/surimap/', 'android/app/src/main/java/com/surimap/'
    bt, at = 'backend/src/test/java/com/surimap/', 'android/app/src/test/java/com/surimap/'
    service, repo, page = be + 'Marker.java', an + 'Repo.kt', 'frontend/src/Page.tsx'
    mapper, helper = 'backend/src/main/resources/mapper/M.xml', bt + 'Fixtures.java'
    service_test, scan_test, repo_test = bt + 'MarkerTest.java', bt + 'ScanTest.java', at + 'RepoTest.kt'
    text_test, page_test = at + 'SourceTextTest.kt', 'frontend/src/Page.test.tsx'
    slow_test, slow_only = bt + 'QueryPerformanceServiceTest.java', be + 'SlowOnly.java'
    lone, app_only, wired = be + 'Lone.java', be + 'AppOnly.java', be + 'WiredService.java'
    stubs = bt + 'support/auth/GuardPortTestStubs.java'
    context_wide = {be + 'GlobalExceptionHandler.java': '@ExceptionHandler', be + 'SecurityConfig.java': '@Bean',
                    be + 'GuardInterceptor.java': 'HandlerInterceptor', be + 'IdempotentWriteAspect.java': '@Aspect',
                    be + 'OidcBearerAuthenticationFilter.java': 'OncePerRequestFilter', be + 'UuidTypeHandler.java': 'BaseTypeHandler',
                    an + 'SuriMapApplication.kt': 'Application'}
    calls = [(service, mapper), (service_test, service), (service_test, helper), ('route:GET /x', service), (repo, 'route:GET /x'),
             (repo_test, repo), (page_test, page), (bt + 'Unused.java', service), (stubs, stubs), (slow_test, slow_only),
             ('route:GET /y', app_only), (repo, 'route:GET /y'), ('framework:@Service', wired), (service_test, wired)]
    for path, link in context_wide.items():
        calls += [('framework:' + link, path), (repo_test if path.startswith(an) else service_test, path)]
    ident = lambda f: f if f.startswith(('route:', 'framework:')) else f + '#n'
    up, nodes_of = collections.defaultdict(list), collections.defaultdict(list)
    for src, dst in calls:
        up[ident(dst)].append((ident(src), True))
        for f in (src, dst):
            nodes_of[f] = [ident(f)]
    nodes_of[lone] = [ident(lone)]
    runnable = {service_test, scan_test, repo_test, text_test, page_test}

    def run(*paths, status='M', runnable=runnable):
        naming = lambda p: {text_test} if p in (repo, lone, 'docs/named.md') else set()
        return plan(dict.fromkeys(paths, status), nodes_of, up, runnable, naming, {scan_test}, {slow_test})

    def passed(name, condition, got):
        assert condition, f'{name}: {got}'
        print('PASS', name)

    got = run(mapper)
    passed('a mapper XML reaches backend tests and, across the API, android tests',
           got[:3] == ({}, {'backend': {service_test, scan_test}, 'android': {repo_test}}, {'backend'}), got)
    con = sqlite3.connect(':memory:')
    con.execute('create table edges(src, dst, certainty)')
    con.executemany("insert into edges values (?, ?, 'certain')", [(ident(a), ident(b)) for a, b in calls])
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        read.impact(con, [ident(mapper)], '', True)
    listed = {line.split('  ')[1] for line in out.getvalue().split('\n') if line.endswith('  test')}
    passed('the map gives the same tests as impact --list',
           listed & runnable == {service_test, repo_test} == set().union(*got[1].values()) - {scan_test}, listed)
    got = run(repo)
    passed('a test that names the changed source file is chosen', got[:2] == ({}, {'android': {repo_test, text_test}}), got)
    got = run('docs/named.md')
    passed('a document runs only the tests that name it', got[:3] == ({}, {'android': {text_test}}, set()), got)
    got = run(helper)
    passed('a changed test helper reaches the tests that use it', got[:2] == ({}, {'backend': {service_test}}), got)
    got = run(page_test)
    passed('a changed test file runs itself', got[:3] == ({}, {'frontend': {page_test}}, {'frontend'}), got)
    got = run(service_test, status='D', runnable=runnable - {service_test})
    passed('a deleted test file runs nothing', got[:2] == ({}, {}), got)
    for path in ('backend/src/main/resources/db/migration/V1__a.sql', 'backend/build.gradle', 'backend/src/main/resources/application.yml',
                 'backend/src/test/resources/a.sql', 'android/app/build.gradle.kts', 'android/gradle.properties', 'android/settings.gradle.kts',
                 'android/app/src/main/AndroidManifest.xml', 'android/app/src/main/res/values/strings.xml', 'frontend/package.json',
                 'frontend/package-lock.json', 'frontend/vite.config.ts', 'frontend/src/types.ts'):
        got = run(path)
        passed(f'{path} runs every test of its platform only', set(got[0]) == {path.split('/')[0]}, got)
    got = run('test-fixtures/common-fixtures.json')
    passed('a shared fixture runs every backend and android test', set(got[0]) == {'backend', 'android'} and not got[2], got)
    got = run(service, status='D')
    passed('a deleted product file runs every test of its platform', set(got[0]) == {'backend'}, got)
    got = run('backend/README.md', 'infra/x.sh', 'frontend/Dockerfile')
    passed('files no test needs run nothing', got == ({}, {}, set(), set()) and report(*got) == '# 돌릴 검증과 테스트가 없다', got)

    got = run(lone)
    passed('a file no call links to a test runs every test, even if tests name it or scan its folder',
           set(got[0]) == {'backend'} and got[1] == {'backend': {scan_test}, 'android': {text_test}}, got)
    got = run(app_only)
    passed('a backend file only android tests reach runs every backend test',
           set(got[0]) == {'backend'} and got[1]['android'] == {repo_test}, got)
    got = run(stubs)
    passed('GuardPortTestStubs, used only through @Import, runs every backend test', set(got[0]) == {'backend'}, got)
    for path, link in context_wide.items():
        got = run(path)
        passed(f'{path} runs every test of its platform even though a test calls it',
               list(got[0]) == [path.split('/')[0]] and f'framework:{link}' in str(got[0]), got)
    got = run(wired)
    passed('a @Service constructor link alone does not run every test', got[:2] == ({}, {'backend': {service_test, scan_test}}), got)

    got = run(slow_test)
    text = report(*got)
    passed('a changed performance test leaves no gradle command that matches no test',
           got[:2] == ({}, {}) and '\n(cd backend && ./gradlew test' not in text
           and text.endswith('#   (cd backend && ./gradlew test -PincludePerformance --tests com.surimap.QueryPerformanceServiceTest)'), text)
    got = run(slow_only)
    passed('a file only a performance test reaches runs every test of its platform', set(got[0]) == {'backend'} and got[3] == {slow_test}, got)

    got = test_command('backend', {service_test, scan_test})
    passed('gradle takes class names', got == './gradlew test \\\n  --tests com.surimap.MarkerTest \\\n  --tests com.surimap.ScanTest', got)
    got = test_command('frontend', {page_test})
    passed('vitest takes paths from frontend/', got == 'npx vitest run \\\n  src/Page.test.tsx', got)
    memory = at + 'feature/search/SearchMapPathCacheMemoryTest.kt'
    got = test_command('android', {repo_test, memory})
    passed('the memory test runs in its own task',
           got == f'./gradlew testDebugUnitTest \\\n  --tests com.surimap.RepoTest {MEMORY_TASK}', got)
    got = test_command('android', {memory})
    passed('the memory test alone leaves testDebugUnitTest out', got == f'./gradlew {MEMORY_TASK}', got)
    got = test_command('android', None)
    passed('a full android run uses the debug variant and the memory test', got == f'./gradlew testDebugUnitTest {MEMORY_TASK}', got)
    one_run = '(cd android && ./gradlew ktlintCheck :app:assembleDebug'
    got = report({}, {'android': {repo_test, memory}}, {'android'}, set())
    passed('android lint, build and affected tests share one gradle run',
           got == f'# android\n# 영향받는 테스트 파일 2개\n{one_run} testDebugUnitTest \\\n  --tests com.surimap.RepoTest {MEMORY_TASK})', got)
    got = report(*run('android/build.gradle.kts'))
    passed('a full android run is one gradle run too',
           got.count('./gradlew') == 1 and got.endswith(f'\n{one_run} testDebugUnitTest {MEMORY_TASK})'), got)
    got = report({}, {}, {'android'}, set())
    passed('android without tests runs lint and build only', got == f'# android\n{one_run})\n# 돌릴 테스트가 없다', got)
    got = report(*run(service))
    passed('backend checks and tests stay separate commands',
           '(cd backend && ./gradlew spotlessCheck compileTestJava)\n# 영향받는 테스트 파일 2개\n(cd backend && ./gradlew test \\\n' in got, got)
    got = report(*run('backend/build.gradle', service))
    passed('a full run prints its reason and no --tests for that platform',
           '#   backend/build.gradle: 코드 지도에 노드가 없다' in got and '&& ./gradlew test)' in got
           and '(cd android && ./gradlew testDebugUnitTest \\\n  --tests com.surimap.RepoTest)' in got and 'ktlintCheck' not in got, got)

    images = ('backend/Dockerfile', 'frontend/Dockerfile', 'mock-112/Dockerfile')
    got = verdicts(*run(*images, page_test)[:2], images)
    passed('--json runs every test of a platform whose Jenkins test image changed, and only there',
           [got[p]['tests'] for p in CHECKS] == ['full', 'full', None, None] and 'backend/Dockerfile' in got['backend']['reasons'][0]
           and report(*run(*images)) == '# 돌릴 검증과 테스트가 없다', got)
    got = verdicts(*run('backend/build.gradle', repo, page_test)[:2], ())
    passed('--json gives full, a test list or null for every platform, each with a reason',
           got == {'backend': {'tests': 'full', 'reasons': ['backend/build.gradle: 코드 지도에 노드가 없다']},
                   'frontend': {'tests': ['src/Page.test.tsx'], 'reasons': ['영향받는 테스트 파일 1개']},
                   'android': {'tests': ['com.surimap.RepoTest', 'com.surimap.SourceTextTest'], 'reasons': ['영향받는 테스트 파일 2개']},
                   'mock-112': {'tests': None, 'reasons': ['돌릴 테스트가 없다']}}, got)


if __name__ == '__main__':
    argv = sys.argv[1:]
    db = None
    if argv[:1] == ['--db'] and len(argv) > 1:
        db, argv = argv[1], argv[2:]
    as_json = argv[:1] == ['--json']
    if as_json:
        argv = argv[1:]
    if argv == ['--self-check']:
        self_check()
    elif len(argv) in (1, 2) and not argv[0].startswith('-'):
        main(argv[0], argv[1] if len(argv) == 2 else None, db, as_json)
    else:
        print(__doc__, file=sys.stderr)
        sys.exit(2)

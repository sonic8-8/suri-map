# Ask map-index.db what the wiki skills need. Usage: python3 -I read.py [--db brain/code-map/map-index.db] <command> ...
#   find-id <text>       node ids that contain the text (to get an id from a class, method, file or API path)
#   callers <id>         methods and clients that call or request this node directly (a controller method:
#                        the clients that request its API route)
#   impact <id> [--list] [--hops N]
#                        everything that may break if this node changes: callers of callers, across API routes to the
#                        clients. A table of files per hop (a route is crossed, not counted) and the wiki pages that
#                        point there; --list adds every file (tests marked), --hops N stops N hops out
#   wiki-pages <id>...   wiki pages whose "## 코드" section points at the node, its class or its file
#   show-code <id>       the node's source lines (a route: the controller methods that handle it)
# The wiki is the wiki folder beside the db's folder (brain/wiki beside brain/code-map). "guess" marks a file reached only through a guessed API match.
# Every command first says so when code changed after the map was built (committed or not).
import collections, json, os, re, sqlite3, subprocess, sys

LINK = re.compile(r'\[코드::\s*`([^`]+)`\]')
RUNTIME_URLS = 'brain/code-map/requests-to-runtime-urls.tsv'  # requests to an address known only at run time, written by hand
EXTRACTORS = ('brain/code-map/build.py', 'brain/code-map/ts-extractor.mjs', RUNTIME_URLS)  # JvmExtractor.java and JavaConstants.java are .java files
UNREAD = '지도가 읽지 못한 호출일 수 있다. 이름이나 경로의 고정 단어로 grep해 확인'
BUILD = '만들기: code-map-build 스킬(python3 -I brain/code-map/build.py)'


def open_db(path):
    if not os.path.exists(path):
        sys.exit(f'지도가 없다({path}). {BUILD}')
    return sqlite3.connect(path)


def code_state(repo, commit):
    """{path: content hash} of the files a map is made from (code and the extractors) that differ from commit in
    the working tree; None if commit is unknown"""
    git = lambda *a: subprocess.run(['git', '-C', repo, *a], capture_output=True, text=True)
    diff = git('diff', '--name-only', '--no-renames', commit)
    if diff.returncode:
        return None
    paths = sorted(p for p in diff.stdout.split('\n') + git('ls-files', '--others', '--exclude-standard').stdout.split('\n')
                   if p.endswith(('.java', '.kt', '.ts', '.tsx')) or p in EXTRACTORS
                   or p.startswith('backend/src/') and p.endswith('.xml')  # MyBatis mappers
                   or p.startswith('mock-112/src/main/resources/static/') and p.endswith('.js'))  # mock-112's page
    here = [p for p in paths if os.path.exists(os.path.join(repo, p))]
    hashes = git('hash-object', '--', *here).stdout.split() if here else []
    return {p: dict(zip(here, hashes)).get(p, 'deleted') for p in paths}


def runtime_url_requests(repo, wrong=None):
    """rows (from id, to id, why) of the requests written by hand; an id without parameter types means every overload.
    A row of another shape is left out, and added to wrong as (line number, what is wrong) if wrong is a list."""
    path = os.path.join(repo, RUNTIME_URLS)
    if not os.path.exists(path):
        return []
    rows = []
    with open(path, encoding='utf-8') as f:
        for n, line in enumerate(f, 1):
            cols = line.rstrip('\r\n').split('\t')
            if not line.strip() or line.lstrip().startswith('#'):
                continue
            why = ('칸이 3개가 아니다' if len(cols) != 3 else '요청을 보내는 쪽이 route:이다' if cols[0].startswith('route:')
                   else '받는 쪽이 route:가 아니다' if not cols[1].startswith('route:') else None)
            if why is None:
                rows.append(tuple(cols))
            elif wrong is not None:
                wrong.append((n, why))
    return rows


def meta_of(con):
    has_meta = con.execute("select 1 from sqlite_master where name='meta'").fetchone()
    return dict(con.execute('select key, value from meta')) if has_meta else {}


def stale(con):
    """(code files that differ from what the map was built from, a one-line notice); ([], None) when the map is current"""
    meta = meta_of(con)
    repo, commit = meta.get('repo'), meta.get('commit')
    if not commit or not os.path.exists(os.path.join(repo or '', '.git')):  # a worktree's .git is a file
        return [], None  # an old map or a copy away from its repo: nothing to compare against
    now = code_state(repo, commit)
    if now is None:
        return [], f'지도가 늦음: 지도를 만든 커밋 {commit[:8]}이 저장소에 없다. {BUILD}'
    built = json.loads(meta.get('dirty', '{}'))
    changed = sorted(p for p in now.keys() | built.keys() if now.get(p) != built.get(p))
    if not changed:
        return [], None
    shown = ', '.join(changed[:3]) + (' 외' if len(changed) > 3 else '')
    return changed, f'지도가 늦음: 지도를 만든 뒤 바뀐 코드 파일 {len(changed)}개({shown}). 이 파일들의 호출과 줄 번호는 지도와 다를 수 있다. {BUILD}'


def base(node):
    """the id without its parameter types: every overload of a method shares it"""
    return node if node.startswith('route:') else node.split('(', 1)[0]


def resolve(con, node):
    """the node ids a name means: an exact id, or an unambiguous tail ("MarkerService.update", not
    AppMarkerService.update). Without parameter types a name means every overload."""
    if con.execute('select 1 from nodes where id=?', (node,)).fetchone() or \
            con.execute('select 1 from edges where dst=? limit 1', (node,)).fetchone():
        return [node]
    tail = re.compile(r'(^|[/#.])' + re.escape(node) + r'(\(.*\))?$')
    ends = [i for (i,) in con.execute('select id from nodes where id like ?', ('%' + node + '%',)) if tail.search(i)]
    if ends and len({base(i) for i in ends}) == 1:
        return sorted(ends)
    ids = [r[0] for r in con.execute('select id from nodes where id like ? limit 6', ('%' + node + '%',))]
    sys.exit(f'no node {node!r}' + (': did you mean\n  ' + '\n  '.join(ids) if ids else ' (try: find-id <text>)'))


def is_test(path):
    return '/src/test/' in path or bool(re.search(r'\.(test|spec)\.tsx?$', path))


def file_of(node):
    return None if node.startswith(('route:', 'framework:')) else node.split('#', 1)[0]


def find_id(con, text):
    ids = [i for (i,) in con.execute('select id from nodes where id like ? order by id', ('%' + text + '%',))]
    print('\n'.join(ids[:40]))
    if len(ids) > 40:
        print(f'… {len(ids) - 40}개 더: 글자를 늘려 좁힌다(예: 경로, 클래스 이름)')


def callers(con, nodes):
    """what points at each node directly. A controller method is called through its API route, so the route is
    crossed and the clients that request it are shown under it."""
    def edges_to(node):
        return con.execute('select src, kind, line, certainty, path from edges where dst=? order by src, line', (node,))

    def show(indent, src, kind, line, cert, path):
        print(f'{indent}{src}{":" + str(line) if line else ""}  {kind}'
              f'{"  guess" if cert == "guess" else ""}{"  " + path if path else ""}')

    for node in nodes:
        pad = '  ' if len(nodes) > 1 else ''
        if pad:
            print(f'{node}:')
        for src, kind, line, cert, path in edges_to(node):
            if kind == 'entry':
                print(f'{pad}프레임워크가 부름: {src.split(":", 1)[1]}')
                continue
            if kind != 'handles':
                show(pad, src, kind, line, cert, path)
                continue
            clients = edges_to(src).fetchall()
            print(f'{pad}API 경로 {src[6:]}를 지나{":" if clients else f": 요청하는 클라이언트 없음 ({UNREAD})"}')
            for row in clients:
                show(pad + '  ', *row)


def reach(up, nodes, only_certain):
    """Shortest hop count of every node that reaches one of `nodes` through callers and API routes (0-1 BFS:
    entering a route or the framework costs 0, so a client of the changed controller is 1 hop away)."""
    dist = {n: 0 for n in nodes}
    queue = collections.deque(nodes)
    while queue:
        n = queue.popleft()
        for src, sure in up[n]:
            if only_certain and not sure:
                continue
            d = dist[n] + (0 if src.startswith(('route:', 'framework:')) else 1)  # the framework runs that caller: same hop
            if d < dist.get(src, 1 << 30):
                dist[src] = d
                (queue.appendleft if d == dist[n] else queue.append)(src)
    return dist


def impact(con, nodes, wiki, listing=False, hops=None):
    up = collections.defaultdict(list)
    for src, dst, cert in con.execute('select src, dst, certainty from edges'):
        up[dst].append((src, cert == 'certain'))
    dist, sure = reach(up, nodes, False), reach(up, nodes, True)
    start = file_of(nodes[0])
    files = {}  # file -> (hops, reached without a guess)
    for n, d in dist.items():
        f = file_of(n)
        if n in nodes or f is None or f == start:
            continue
        d = sure.get(n, d)  # a certain path, if any, gives the distance: the hop and the "guess" mark describe one path
        if hops is not None and d > hops:
            continue
        lv, ok = files.get(f, (1 << 30, False))
        if n in sure and not ok:  # the first certain path replaces any guessed one
            files[f] = (d, True)
        elif (n in sure) == ok:
            files[f] = (min(lv, d), ok)
    within = {n for n, d in dist.items() if hops is None or sure.get(n, d) <= hops}  # --hops cuts every list below
    for node in nodes:
        print(f'바꾸는 것: {node}')
    for r in sorted(n for n in within if n.startswith('route:')):
        print(f'  API 건넘: {r[6:]}{"" if r in sure else "  guess"}')
    entries = sorted({s.split(':', 1)[1] for n in nodes for s, _ in up[n] if s.startswith('framework:')})
    if entries:
        print(f'  프레임워크가 부름: {", ".join(entries)} (코드에 부르는 줄이 없다)')
    via = sorted({n.split(':', 1)[1] for n in within if n.startswith('framework:')} - set(entries))
    if via:
        print(f'  프레임워크가 부르는 코드를 거쳐 실행됨: {", ".join(via)}')
        entries += via
    by_hop = collections.defaultdict(list)
    for f, (h, ok) in files.items():
        by_hop[h].append((f, ok))
    farther = {file_of(n) for n in dist if n not in nodes and file_of(n) not in (None, start)}
    if not files and farther:  # --hops cut them all
        print(f'  {hops} hop 안에 다른 파일 없음 (더 멀리 {len(farther)}개 파일: --hops를 늘려 본다)')
    elif not files:
        inside = sum(1 for n in dist if n not in nodes and file_of(n) == start)
        if inside or not entries:
            print(f'  같은 파일 안의 {inside}곳에서만 쓰임' if inside else f'  부르는 곳 없음 ({UNREAD})')
    else:
        print('  hop  파일  테스트  추측  누적  예')
        total = 0
        for h in sorted(by_hop):
            fs = sorted(by_hop[h])
            total += len(fs)
            examples = ', '.join(['/'.join(f.split('/')[-2:]) for f, _ in fs if not is_test(f)][:2])
            tests = sum(is_test(f) for f, _ in fs)
            print(f'  {h:>3}  {len(fs):>4}  {tests:>6}  {sum(not ok for _, ok in fs):>4}  {total:>4}  {examples}')
        tests = sum(is_test(f) for f in files)
        print(f'  총 {total}개 파일(테스트 {tests})이 영향받을 수 있음, {max(by_hop)} hop'
              + (f'까지' if hops is not None else '') + ('' if listing else ' (파일 목록: --list, N hop까지만: --hops N)'))
    if listing:
        for h in sorted(by_hop):
            for f, ok in sorted(by_hop[h]):
                print(f'{h}  {f}' + ('  test' if is_test(f) else '') + ('' if ok else '  guess'))
    hits = wiki_pages(wiki, list(within))
    if hits:
        print('관련 페이지 (낡을 수 있는 설계 결정):')
        for page, ids in sorted(hits.items()):
            print(f'  {page}  ← {", ".join(sorted(ids)[:3])}{" …" if len(ids) > 3 else ""}')


def wiki_pages(wiki, nodes):
    """page path -> node ids it points at (a link to the node, to the method without parameter types (every
    overload), to its class "path#Class", or to its file)."""
    links = collections.defaultdict(set)  # link id -> pages
    for d, _, fs in os.walk(wiki):
        for f in fs:
            if not f.endswith('.md'):
                continue
            p = os.path.join(d, f)
            with open(p, encoding='utf-8') as fh:
                text = fh.read()
            code = text.split('\n## 코드', 1)
            if len(code) == 2:
                for link in LINK.findall(code[1].split('\n## ', 1)[0]):
                    links[link].add(os.path.relpath(p, wiki))
    hits = collections.defaultdict(set)
    for n in nodes:
        f = file_of(n)
        b = base(n)
        owners = {n, b, f} | ({b.rsplit('.', 1)[0]} if '#' in b and '.' in b.split('#', 1)[1] else set())
        for o in owners:
            for page in links.get(o, ()):
                hits[page].add(n)
    return hits


def show_code(con, nodes, changed=()):
    for node in nodes:
        # a route has no source of its own: show the controller methods that handle it
        handlers = [d for (d,) in con.execute("select dst from edges where src=? and kind='handles'", (node,))]
        if handlers:
            print(f'API 경로 {node}를 처리하는 메서드:')
        for h in handlers or [node]:
            show_one(con, h, changed)


def show_one(con, node, changed=()):
    row = con.execute('select kind, file, line, end_line from nodes where id=?', (node,)).fetchone()
    repo = con.execute("select value from meta where key='repo'").fetchone()
    if not row or not row[2] or row[2] < 1 or not repo:
        sys.exit(f'no source lines for {node} (abstract, inherited or a route)')
    kind, file, start, end = row
    with open(os.path.join(repo[0], file), encoding='utf-8') as fh:
        lines = fh.read().split('\n')
    if kind in ('method', 'value'):  # the compiler gives the first and last statement: add the signature and the closing brace
        wrapped = prop = own_val = None
        single = False  # (a record's component: that one line)
        name = base(node).split('#')[-1].rsplit('.', 1)[-1]
        java = file.endswith('.java')
        if name == '<init>':  # a constructor is written with its class's name (Kotlin: the nearest class Name( or constructor)
            cls = base(node).split('#')[-1].rsplit('.', 1)[0].rsplit('.', 1)[-1]
            decl = r'\b' + re.escape(cls) + r'\b' if java else r'\bconstructor\b|\b(?:class|object)\s+' + re.escape(cls) + r'\b' + (r'|\bcompanion\s+object\b' if cls == 'Companion' else '')
        elif kind == 'method':  # its declaration, not a call or a read of the same name in its body
            decl = (r'^(?!\s*(?:return|throw|new|else)\b)\s*[\w<>\[\],.?@ ]*[\w>\]]\s+' if java else r'\bfun\b[^=(]*(?:\b|`)') \
                + re.escape(name) + r'`?\s*[(<]'  # (Kotlin: fun `a test name`())
            if java:  # google-java-format: the type on the line above, the name first on its own line
                wrapped = r'^\s*' + re.escape(name) + r'\s*\('
            else:  # a lambda kept in a val (val Saver = listSaver(save = { ... })) has the val's name
                decl += r'|\b(?:val|var)\s+' + re.escape(name) + r'\b'
            prop = not java and re.fullmatch(r'(?:get|set|is)([A-Z]\w*)', name)  # a Kotlin property's getX: its val x
            if prop:  # (getWEB_TOKENS: val WEB_TOKENS; getTitle: val title)
                own_val = r'\b(?:val|var)\s+(?:[\w.<>?, ]+\.)?(?:' + re.escape(prop[1][0].lower() + prop[1][1:]) + '|' + re.escape(prop[1]) + r')\b' \
                    + (r'|\b(?:val|var)\s+(?:[\w.<>?, ]+\.)?' + re.escape(name) + r'\b' if name.startswith('is') else '')
                if prop[1] == 'Companion':  # the companion object's field
                    own_val = r'\bcompanion\s+object\b'
                decl += '|' + own_val
            elif not java:
                own_val = r'\b(?:val|var)\s+' + re.escape(name) + r'\b'
        else:  # (not another type's value of the same name: Reason.LOW in the value LOW's initializer)
            decl = r'(?<!\.)\b' + re.escape(name) + r'\b'
        # a value's name may be far above the line the compiler gives (a long text block); a method's is near
        ahead = range(start + 1, min(start + 30, len(lines)) + 1) if name == '<init>' and not java else ()  # (below
        # an annotation line the compiler gave)
        header = lambda i: re.match(r'^\s*(?:[\w@()]+\s+)*(?:class|object|interface|enum|record)\s+[A-Za-z_]\w*\s*(?![\w=])', lines[i - 1])
        start0, found = start, False
        if kind == 'method' and java and node.endswith(name + '()'):  # a record's accessor: its component in the header
            rec = next((i for i in range(start, min(start + 8, len(lines)) + 1) if re.search(r'\brecord\s+\w+', lines[i - 1])), None)
            comp = rec and next((i for i in range(rec, min(rec + 60, len(lines)) + 1)
                                 if re.search(r'[\w>\]]\s+' + re.escape(name) + r'\s*(?:[,)]|$)', lines[i - 1])), None)
            if comp:
                start = end = comp
                found = single = True
        if own_val and (header(start) or lines[start - 1].lstrip().startswith(('@', 'package ')) or start == 1):
            # an accessor the compiler puts on its class's (or file's) first line: the property is further down
            # in its own class's body, not a nested class's (their companion objects): depth 1, or 0 at the file
            # level and on the class line itself (enum class Kind(val label: String) {)
            # (or 2 in its own companion object)
            top, stack, hit = not header(start) and (start == 1 or lines[start - 1].startswith('package ')), [], None
            depth, companion = 0, False
            for i in range(start, len(lines) + 1):
                if re.search(own_val, lines[i - 1]) and (depth == 0 if top else depth == 1 or depth == 0 and header(i)
                                                         or depth == 2 and companion):
                    hit = i
                    break
                opens = depth == 1 and re.search(r'\bcompanion\s+object\b', lines[i - 1])
                depth += brackets(lines[i - 1], stack, not java)
                companion = depth >= 2 and (companion or bool(opens))
                if not top and depth <= 0 and '{' in lines[i - 1]:
                    break  # (its class closed)
            if hit:
                start, found = hit, True
                single = bool(header(hit))  # a property in a one-line class header: that line
        up = range(start, max(start - 16, 0) if kind == 'method' else 0, -1)
        # (an annotation line the compiler gave: the class is below it, and above it is another class)
        for i in [] if found else [*ahead, *up] if lines[start - 1].lstrip().startswith('@') else [*up, *ahead]:
            if re.search(decl, lines[i - 1]):
                start, found = i, True
                break
            above = lines[i - 2].strip() if i > 1 else ''
            if wrapped and re.match(wrapped, lines[i - 1]) and re.search(r'[\w>\]]$', above) and not above.startswith(('@', 'return')):
                start, found = i - 1, True
                break
            if kind == 'method' and (i < start0 or not java) and header(i):
                break  # a class's first line: above it is another class's code (Java: one at the start is a local class)
        if not found and kind == 'method' and name != '<init>':  # a declaration far above: val Saver = listSaver(save = {...}, restore = {...}),
            for i in range(start, max(start - 300, 0), -1):  # a long text block the compiler starts at an interpolation
                if re.search(decl, lines[i - 1]):
                    start = i
                    break
                if (i < start0 or not java) and header(i):
                    break
        if name == '<init>' and java:  # field initializers run first: the constructor itself is further down, if written
            own = [i for i in range(start, min(end, len(lines)) + 1)  # (the last: the others are its other constructors)
                   if re.match(r'^\s*(?:(?:public|protected|private)\s+)?' + re.escape(cls) + r'\s*\(', lines[i - 1])]
            # none written (Lombok's, a default one): its class, whose annotation line the compiler may give
            start = own[-1] if own else next((i for i in range(start, min(max(start, start0) + 10, len(lines)) + 1)  # (past the line given)
                                              if re.search(r'\b(?:class|record|enum)\s+' + re.escape(cls) + r'\b', lines[i - 1])), start)
        primary = name == '<init>' and not java and re.search(r'\b(?:class|object)\s', lines[start - 1])  # body stays open
        held = own_val and re.search(r'\b(?:val|var)\b', lines[start - 1])  # a property's getter: its whole value
        constant = kind == 'value' and '=' not in lines[start - 1]  # an enum constant: ends at its "," or ";"
        end = max(end, start)  # (the declaration itself, below the annotations)
        while start > 1 and not single:  # its annotations above, each maybe on several lines: @Scheduled(\n  x = 1)
            above, up, stack = lines[start - 2].strip(), start - 1, []
            if above.endswith(')') and not above.startswith('@'):
                depth = 0
                while up > 1 and (depth := depth + brackets(lines[up - 1], stack, False)) < 0:
                    up -= 1
            code = re.sub(r'\s*//.*$', '', lines[up - 1]).strip()  # (@Test @Disabled, @Override // why)
            rest = re.sub(r'@[\w.:]+(?:\s*\((?:[^()]|\([^()]*\))*\)?)?', '', code).strip()  # (Kotlin @get:JvmName)
            if not code.startswith('@') or rest or brackets(lines[up - 1], [], False) < 0:
                break
            start = up
        # the last line number is where the last statement starts: read on until every bracket and text block opened
        # since the signature is closed, and a value's expression is complete (Java: its ";", Kotlin: no "=" or "+" left
        # open). Brackets in strings, text blocks and // comments are not counted
        depth, stack = 0, []
        for i in [] if single else range(start, len(lines) + 1):
            depth += brackets(lines[i - 1], stack, not java)
            if primary and '{' in lines[i - 1]:
                depth, primary = depth - 1, False
            code = re.sub(r'(?<![:"])//.*$', '', lines[i - 1]).rstrip()
            after = next((x.strip() for x in lines[i:] if x.strip()), '')
            going = (kind == 'value' and not constant and (code.endswith(('=', '+', ',', '(')) or java and not code.endswith(';'))
                     or held and (code.endswith(('=', '+', '(', '&&', '||', '?:', '.'))  # (a constructor's val x: T, ends at
                                  or re.match(r'(?:\.|\?\.|\?:|&&|\|\||(?:(?:private|internal|protected)\s+)?[gs]et\b)', after)))  # its ",")
            if i >= end and depth <= 0 and not stack and not going:
                end = i
                break
    print(f'{file}:{start}-{end}' + ('  (지도를 만든 뒤 바뀐 파일: 줄이 어긋날 수 있다)' if file in changed else ''))
    for i in range(start, end + 1):
        print(f'{i:5}  {lines[i - 1]}')


def brackets(line, stack, kotlin):
    """how many brackets the line opens, less those it closes, outside strings, text blocks and // comments.
    stack: what is open at the line's end, for the next line: a string, a text block, or a Kotlin ${ template (the
    braces open in it). shortcut: /* */ comments are code"""
    n, i = 0, 0
    while i < len(line):
        top, ch = stack[-1] if stack else None, line[i]
        if top in ('"', '"""'):  # in a string
            if kotlin and line.startswith('${', i):
                stack.append(0)
                i += 2
            elif top == '"' and ch == '\\':
                i += 2
            elif line.startswith(top, i):
                stack.pop()
                i += len(top)
                while kotlin and top == '"""' and line.startswith('"', i):  # (a Kotlin raw string ends at its last quotes)
                    i += 1
            else:
                i += 1
            continue
        if line.startswith('//', i):
            break
        if line.startswith('"""', i) or ch == '"':
            stack.append('"""' if line.startswith('"""', i) else '"')
            i += len(stack[-1])
            continue
        if ch == "'" and (m := re.match(r"'(?:\\.|[^'\\])'", line[i:])):
            i += len(m.group())
            continue
        if top is not None and ch == '}' and top == 0:  # a template's end
            stack.pop()
        else:
            if top is not None and ch in '{}':
                stack[-1] += 1 if ch == '{' else -1
            n += (ch in '({[') - (ch in ')}]')
        i += 1
    if stack and stack[-1] == '"':  # (a "..." string ends with its line)
        stack.pop()
    return n


def main(argv):
    db = 'brain/code-map/map-index.db'
    if argv[:1] == ['--db']:
        db, argv = argv[1], argv[2:]
    if not argv:
        sys.exit(__doc__ or 'usage: read.py [--db path] find-id|callers|impact|wiki-pages|show-code ...')
    con, cmd, args = open_db(db), argv[0], argv[1:]
    wiki = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(db))), 'wiki')
    changed, notice = stale(con)
    if notice:
        print(f'[{notice}]')
    if cmd == 'find-id' and args:
        find_id(con, args[0])
    elif cmd == 'callers' and args:
        callers(con, resolve(con, args[0]))
    elif cmd == 'impact' and args:
        hops = int(args[args.index('--hops') + 1]) if '--hops' in args else None
        impact(con, resolve(con, args[0]), wiki, '--list' in args, hops)
    elif cmd == 'wiki-pages' and args:
        for page, ids in sorted(wiki_pages(wiki, [n for a in args for n in resolve(con, a)]).items()):
            print(f'{page}  ← {", ".join(sorted(ids))}')
    elif cmd == 'show-code' and args:
        show_code(con, resolve(con, args[0]), changed)
    else:
        sys.exit('usage: read.py [--db path] find-id|callers|impact|wiki-pages|show-code ...')


if __name__ == '__main__':
    main(sys.argv[1:])

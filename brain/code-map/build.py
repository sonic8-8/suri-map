# Build map-index.db from suri-map's compiled classes (backend and mock-112 Java, android Kotlin) and frontend TypeScript.
# Usage: python3 -I build.py [<suri-map repo> [<db path>]] [--ts <typescript package>]
# (default: the repo this file is in, and map-index.db beside this file)
# One build runs at a time: a second caller waits, then builds only if the code still differs from the map.
# It first runs Gradle's incremental compile (Gradle decides what is out of date), then reads the build output.
# On any failure, a compile error included, the old db stays as it was.
#
# nodes(id, kind, file, line, end_line): line..end_line is the code (JVM: first..last statement; TS: the whole
# function); kind "method" (id "path#Class.method"), "inherited" (called on our class but declared in a
# library, e.g. a Spring Data JPA repository's save), "function" (frontend), "statement" (a MyBatis XML statement "file.xml#id",
# and what statements share: "file.xml#sql:id", "file.xml#resultMap:id") or "route" (id "route:VERB /path/{} [header=value]")
# edges(src, dst, kind, line, certainty): "call" method -> method (or function used as a value, or mapper method -> its
# statement), "handles" route -> controller method, "requests"
# client -> route, "entry" framework:<annotation or library type> -> a method the framework calls. certainty is "guess" when a run-time value in the call must equal a literal route word to match.
# path on "requests" is the client's path with the type of each run-time part: /api/incidents/{String}. On "handles" it
# is the route's path, with {UUID} where the controller takes a UUID. On a request written by hand (requests-to-runtime-urls.tsv) it is the reason;
# on names-address, the string.
# A "requests" edge whose dst has no node row is a client call no backend route serves.
# meta: commit (HEAD when the build started), repo, dirty (code files that differed from commit then: {path: content hash}).
import collections, csv, itertools, fcntl, json, os, re, sqlite3, subprocess, sys, tempfile
import xml.parsers.expat

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from read import base, code_state, runtime_url_requests, meta_of, stale

HERE = os.path.dirname(os.path.abspath(__file__))
MOCK_REQUEST = 'org/springframework/mock/web/MockHttpServletRequest'  # a request a test builds by hand
VERBS = {'GET', 'POST', 'PUT', 'PATCH', 'DELETE'}
COMPARE = {'startsWith', 'endsWith', 'areEqual', 'equals', 'contains'}  # a route string compared, not requested
# (compiled class folders, source folders). Tests are part of the map: impact lists the tests a change may break.
BE = (['backend/build/classes/java/main', 'backend/build/classes/java/test'], ['backend/src/main/java', 'backend/src/test/java'])
AN = (['android/app/build/tmp/kotlin-classes/debug', 'android/app/build/tmp/kotlin-classes/debugUnitTest'],
      ['android/app/src/main/java', 'android/app/src/debug/java', 'android/app/src/test/java'])
MOCK = (['mock-112/build/classes/java/main', 'mock-112/build/classes/java/test'], ['mock-112/src/main/java', 'mock-112/src/test/java'])
# a framework calls a method that has one of these annotations (or Spring's *Mapping)
ENTRY = {'Bean', 'Scheduled', 'EventListener', 'TransactionalEventListener', 'ExceptionHandler', 'PostConstruct', 'PreDestroy', 'Around',
         'Before', 'After', 'AfterReturning', 'AfterThrowing', 'InitBinder', 'ModelAttribute', 'JsonCreator', 'JsonValue', 'JsonSetter',
         'JsonGetter', 'TypeConverter', 'Preview'}
# Spring makes the object of a class that has one of these
# what Android makes itself (named in the manifest, or by WorkManager): its constructor is where the framework starts
ANDROID_MADE = {'android/app/Application', 'android/app/Activity', 'androidx/activity/ComponentActivity', 'androidx/appcompat/app/AppCompatActivity',
                'androidx/fragment/app/FragmentActivity', 'androidx/fragment/app/Fragment', 'android/app/Service', 'android/content/BroadcastReceiver',
                'android/content/ContentProvider', 'androidx/work/Worker', 'androidx/work/CoroutineWorker', 'androidx/work/ListenableWorker',
                'com/google/firebase/messaging/FirebaseMessagingService'}
MADE = {'Component', 'Service', 'Repository', 'Controller', 'RestController', 'RestControllerAdvice', 'ControllerAdvice', 'Configuration',
        'SpringBootApplication', 'Aspect'}
# the types every class or Kotlin lambda has above it: overriding them says nothing about a framework
def split_params(sig):
    """the parameter types of a method signature's '(...' part, generic arguments kept: '(ILa/B<La/C;>;' -> ['I', 'La/B<La/C;>;']"""
    bounds = {}
    if sig.startswith('<'):  # a generic method: <T:Lb/Body;>(TT;... (a type variable is its first bound)
        head, sig = sig[1:sig.index('>(')], sig[sig.index('>(') + 1:]
        bounds = {'T' + n + ';': b for n, b in re.findall(r'(\w+)::?(L[\w/$]+;|T\w+;)', head)}
    out, i, sig = [], 0, sig.lstrip('(')
    while i < len(sig):
        j = i
        while sig[j] == '[':
            j += 1
        if sig[j] in 'LT':
            depth = 0
            while not (sig[j] == ';' and depth == 0):
                depth += {'<': 1, '>': -1}.get(sig[j], 0)
                j += 1
        out.append(bounds.get(sig[i:j + 1], sig[i:j + 1]))
        i = j + 1
    return out


HTTP_CLIENTS = ('org/springframework/web/client/RestTemplate', 'org/springframework/web/client/RestOperations',
                'org/springframework/web/client/RestClient', 'org/springframework/web/reactive/function/client/WebClient',
                'java/net/http/HttpRequest', 'java/net/http/HttpClient')


def http_verb(owner, name):
    """the verb of a Java HTTP client call: RestTemplate, RestClient and WebClient, java.net.http; None if not one"""
    if owner in ('org/springframework/web/client/RestTemplate', 'org/springframework/web/client/RestOperations'):
        return {'getForObject': 'GET', 'getForEntity': 'GET', 'postForObject': 'POST', 'postForEntity': 'POST',
                'postForLocation': 'POST', 'put': 'PUT', 'delete': 'DELETE', 'patchForObject': 'PATCH'}.get(name)
    if owner.startswith(('org/springframework/web/client/RestClient', 'org/springframework/web/reactive/function/client/WebClient')):
        return name.upper() if name.upper() in VERBS else None
    if owner == 'java/net/http/HttpRequest$Builder':
        return name if name in VERBS else None
    return None


def closing(text, i):
    """the index of the bracket that closes the one at text[i], leaving out brackets inside '...', "..." and `...` strings
    and // and /* */ comments"""
    depth, quote, j = 0, None, i
    while j < len(text):
        ch = text[j]
        if not quote and text.startswith(('//', '/*'), j):
            end = text.find('\n' if text[j + 1] == '/' else '*/', j + 2)
            j = len(text) if end < 0 else end + (text[j + 1] == '*') * 2
            continue
        if quote:
            j += ch == '\\'
            quote = None if ch == quote else quote
        elif ch in '\'"`':
            quote = ch
        else:
            depth += 1 if ch in '([{' else -1 if ch in ')]}' else 0
            if depth == 0:
                return j
        j += 1
    return len(text)


PLAIN = ('java/lang/Object', 'java/lang/Record', 'java/lang/Enum', 'java/lang/Comparable', 'java/io/Serializable', 'kotlin/',
         'java/lang/Throwable')
plain = lambda t: t.startswith(PLAIN) or t.startswith('java/') and t.endswith(('Exception', 'Error'))  # standard exceptions too
MYBATIS_SPECIAL = {'Lorg/apache/ibatis/session/RowBounds;', 'Lorg/apache/ibatis/session/ResultHandler;'}
# every class has these: overriding one says nothing of a framework (a library's own Call clone() does)
OBJECT = {'toString': '()Ljava/lang/String;', 'equals': '(Ljava/lang/Object;)Z', 'hashCode': '()I', 'clone': '()Ljava/lang/Object;',
          'finalize': '()V'}
MAPPERS = ['backend/src/main/resources', 'backend/src/test/resources']  # MyBatis XML
# --no-daemon leaves no resident process (ADR 0001). Kotlin compiles incrementally only in its daemon strategy
# (in-process rebuilds all 1,900 classes); that Kotlin daemon exits by itself after Gradle does.
GRADLE = [('backend', ['compileJava', 'compileTestJava']), ('mock-112', ['compileJava', 'compileTestJava']),
          ('android', ['-Pkotlin.compiler.execution.strategy=daemon', ':app:compileDebugKotlin', ':app:compileDebugUnitTestKotlin'])]
# shortcut: Gradle 8.14 does not run on JDK 25 (the default java here), so a fixed JDK 21 path unless CODE_MAP_JDK
# is set; move to Gradle's own setting when suri-map pins one.
JDK = os.environ.get('CODE_MAP_JDK', '/usr/lib/jvm/java-21-openjdk-amd64')


def tsv(p):
    with open(p, encoding='utf-8') as f:
        return list(csv.reader(f, delimiter='\t', quoting=csv.QUOTE_NONE))


def norm(p):
    p = p.split('?', 1)[0]
    p = re.sub(r'\{[^/}]*\}', '{}', p)
    p = re.sub(r'(?<=[^/]){}$', '', p)  # "map-revisions{}": a query suffix glued on by a template
    return p.rstrip('/') or '/'


MARKER = 'Lkotlin/jvm/internal/DefaultConstructorMarker;)V'
PRIM = {'Z': 'boolean', 'B': 'byte', 'C': 'char', 'S': 'short', 'I': 'int', 'J': 'long', 'F': 'float', 'D': 'double'}


def params(desc):
    """(Ljava/lang/String;[IJ)V -> ['String', 'int[]', 'long']; a Kotlin suspend function's Continuation is dropped"""
    out, i, arr = [], 1, ''
    while desc[i] != ')':
        if desc[i] == '[':
            arr += '[]'
            i += 1
            continue
        if desc[i] == 'L':
            j = desc.index(';', i)
            t = desc[i + 1:j]
            i = j + 1
            out.append(t.rsplit('/', 1)[-1].replace('$', '.') + arr if t != 'kotlin/coroutines/Continuation' else None)
        else:
            out.append(PRIM[desc[i]] + arr)
            i += 1
        arr = ''
    if out and out[-1] is None:  # shortcut: drops a last Continuation even on a non-suspend function that takes one
        out.pop()
    return [p or 'Continuation' for p in out]


def line_or_none(line):
    """a line number from an extractor, or None where the class file has none (-1: code the compiler made)"""
    return int(line) if int(line) > 0 else None


def internal(m):
    """a Kotlin internal function's JVM name: its name and the module's, read$app_debug"""
    x = re.fullmatch(r'([A-Za-z_]\w*)\$([A-Za-z_]\w*)', m)
    return bool(x) and x[1] not in ('lambda', 'access') and x[2] not in ('default', 'annotations', 'suspendImpl', 'lambda', 'delegate', 'cbs')


def static_value(src, name):
    """a static field of source file src whose value is made when the class loads: in Java one named like a constant
    (READY_HASH = "1".repeat(64)); in Kotlin any val (val PoliTypography = ...), less what Kotlin makes ($stable, Companion)"""
    if src.endswith('.kt'):
        return '$' not in name and name != 'Companion'  # (INSTANCE: the object itself, made when its class loads)
    return re.fullmatch(r'[A-Z][A-Z0-9_]*', name) is not None


def base_name(m):
    """lambda$collect$0 -> collect, collect$lambda$0 -> collect, update$default -> update, access$get -> get"""
    if x := re.match(r'getLambda\$(-?\w+)\$', m):  # Compose's getter of one lambda: getLambda$-12$app_debug -> getLambda__12
        return 'getLambda_' + x[1].replace('-', '_')
    for pre in ('lambda$', 'access$'):
        if m.startswith(pre):
            m = m[len(pre):]
    m = m.split('$', 1)[0] if '$' in m.strip('$') else m
    return {'new': '<init>', '_init_': '<init>', 'static': '<clinit>'}.get(m, m)  # (Kotlin: _init_$lambda$0)


class Classes:
    """Turns a JVM class + method + descriptor into a node id: repo path#Class.method(Type,Type).
    Code the compiler makes for a method (lambdas, $default, access$, bridges) belongs to that method's overload."""

    def __init__(self, repo, prefix, roots):
        self.repo, self.sources = repo, {}
        by_pkg = {}
        for r in roots:
            for d, _, fs in os.walk(os.path.join(repo, r)):
                for f in fs:
                    if f.endswith(('.java', '.kt')):
                        p = os.path.join(d, f)
                        with open(p, encoding='utf-8') as fh:
                            m = re.search(r'^\s*package\s+([\w.]+)', fh.read(), re.M)
                        by_pkg[((m.group(1) if m else '').replace('.', '/'), f)] = os.path.relpath(p, repo)
        self.info, self.supers = {}, {}
        for cls, src, sup, itf, enc_c, enc_m, enc_d in tsv(prefix + '.classes.tsv'):
            self.info[cls] = (by_pkg.get((cls.rsplit('/', 1)[0] if '/' in cls else '', src)), src, enc_c, enc_m, enc_d)
            self.supers[cls] = [t for t in [sup, *itf.split(',')] if t]
        self.overloads = collections.defaultdict(list)  # (class, name) -> [(descriptor, first line)] of real methods
        self.first, self.last, self.bridges, self.delegated = {}, {}, {}, set()
        for cls, m, first, last, desc, flag in tsv(prefix + '.methods.tsv'):
            self.first[(cls, m, desc)], self.last[(cls, m, desc)] = int(first), int(last)
            if x := re.match(r'(\w+?)_delegate\$lambda\$', m):
                self.delegated.add((cls, x[1]))
            if flag == 'bridge':
                self.bridges[(cls, m, desc)] = None
            elif ('$' not in m or m.startswith('<')) and not desc.endswith(MARKER):
                self.overloads[(cls, m)].append((desc, int(first)))
            elif internal(m) and flag != 'private' or m.startswith('getLambda$'):  # Kotlin internal fun read: read$app_debug
                self.overloads[(cls, base_name(m))].append((desc, int(first)))  # (a local fun is private); Compose getters
        for cls, caller, _line, _kind, owner, name, desc, caller_desc in tsv(prefix + '.calls.tsv'):
            if (cls, caller, caller_desc) in self.bridges and owner == cls and name == caller:
                self.bridges[(cls, caller, caller_desc)] = desc  # a bridge just calls the real override

    def overload(self, cls, m, desc):
        """the descriptor of the real method that compiler-made method (cls, m, desc) belongs to"""
        if (cls, m, desc) in self.bridges:
            return m, self.bridges[(cls, m, desc)] or desc
        if ('$' not in m or m.startswith('<')) and not desc.endswith(MARKER):
            return m, desc
        name = base_name(m)
        if name.endswith('_delegate') and (g := self.lazy(cls, name[:-9])):  # `val store by lazy {}`: store_delegate$lambda$0
            return g
        if not self.overloads.get((cls, name)) and self.overloads.get((cls, x := re.sub(r'_(\w{7})$', r'-\1', name))):
            name = x  # a function taking a value class is PoliCard-cf5BqRc; its lambdas are PoliCard_cf5BqRc$lambda$0
        cands = self.overloads.get((cls, name), [])
        if len(cands) == 1:
            return name, cands[0][0]
        line = self.first.get((cls, m, desc), -1)
        inside = [(self.last.get((cls, name, c), 0) - f, c) for c, f in cands if 0 < f <= line <= self.last.get((cls, name, c), 0)]
        if inside and 'lambda$' in m:  # a lambda's parameters are what it captures: the overload is the one around its line
            return name, min(inside)[1]
        ps = params(desc)
        for c, _ in cands:  # $default adds (mask, marker); a static helper adds the receiver first;
            # a Kotlin constructor with default values gets a hidden twin taking (mask, DefaultConstructorMarker)
            if params(c) in (ps, ps[1:], ps[:-2], ps[1:-2], ps[:-1]):
                return name, c
        line = self.first.get((cls, m, desc), -1)
        inside = [(self.last.get((cls, name, c), 0) - f, c) for c, f in cands if 0 < f <= line <= self.last.get((cls, name, c), 0)]
        if inside:  # a lambda inside the lines of its overload (javac starts the one that calls super() at the fields)
            return name, min(inside)[1]
        before = [(f, c) for c, f in cands if 0 < f <= line]
        if before:  # a lambda lies after the start of the overload it belongs to, and before the next one
            return name, max(before)[1]
        return name, cands[0][0] if cands else desc

    def room(self, cls):
        """the DAO (or database) of ours that Room's generated cls (LocalMarkerDao_Impl, outside our sources) implements"""
        i = cls[:-5] if cls.endswith('_Impl') else None
        return i if i and i in self.supers.get(cls, []) and self.info.get(i, (None,))[0] else None

    def room_adapter(self, cls):
        """the Room-generated class whose entity adapter cls is (the object : EntityInsertAdapter its constructor makes)"""
        enc = self.info.get(cls, (None,) * 5)[2]
        sup = (self.supers.get(cls) or [''])[0]
        return enc if enc and self.room(enc) and sup.startswith('androidx/room/Entity') and sup.endswith('Adapter') else None

    def lazy(self, cls, prop):
        """the getter that runs the block of Kotlin's `val prop by lazy {}` (its block is prop_delegate$lambda$0)"""
        if (cls, prop) not in self.delegated:
            return None
        g = prop if re.match(r'is[A-Z]', prop) else 'get' + prop[:1].upper() + prop[1:]
        return next(((g, d) for d, _ in self.overloads.get((cls, g), []) if d.startswith('()')), None)

    def source(self, file):
        if file not in self.sources:
            with open(os.path.join(self.repo, file), encoding='utf-8') as f:
                self.sources[file] = f.read().split('\n')
        return self.sources[file]

    def ancestors(self, cls):
        """our own superclasses and interfaces of cls, nearest first"""
        out, todo = [], list(self.supers.get(cls, []))
        while todo:
            t = todo.pop(0)
            if t in self.info and t not in out:
                out.append(t)
                todo += self.supers.get(t, [])
        return out

    def declarer(self, cls, name, desc):
        """the class that declares the method a call names on cls: javac names the receiver's type (Sub.code() for
        a code() of our Base, Impl.link() for a default method of our interface)"""
        if '$' in name or name.startswith('<') or any(d == desc for d, _ in self.overloads.get((cls, name), [])):
            return cls
        chain, c = [], cls  # a superclass's method wins over an interface's default method (JLS 8.4.8)
        while (c := (self.supers.get(c) or [None])[0]) in self.info:
            chain.append(c)
        return next((a for a in [*chain, *self.ancestors(cls)] if any(d == desc for d, _ in self.overloads.get((a, name), []))), cls)

    def library_supers(self, cls):
        """the library superclasses and interfaces of cls and of its own ancestors"""
        return {t for c in [cls, *self.ancestors(cls)] for t in self.supers.get(c, []) if t not in self.info}

    @staticmethod
    def simple(cls):
        simple = cls.rsplit('/', 1)[-1]
        if '$' in simple:  # inner class Foo$Bar -> Foo.Bar; a numbered anonymous class -> its outer class
            simple = '.'.join(p for p in simple.split('$') if p and not p.isdigit())
        return simple

    def value(self, cls, name):
        """the node id of a value declared in a class: repo path#Class.NAME"""
        path = self.info.get(cls, (None,))[0]
        return f'{path}#{self.simple(cls)}.{name}' if path else None

    def node(self, cls, method, desc):
        if cls not in self.info or '$sam$' in cls or re.fullmatch(r'access\$\d+', method):  # javac's accessor to an outer private field, or Kotlin's SAM wrapper:
            return None  # no code of ours (shortcut: one that wraps a private method loses that call; seen only on fields)
        path, src, enc_c, enc_m, enc_d = self.info[cls]
        lazy = re.fullmatch(re.escape(enc_c or '') + r'\$([^$]+)\$\d+(?:\$\d+)*', cls) if enc_m == '<init>' else None
        if lazy and (g := self.lazy(enc_c, lazy[1])):  # a class Kotlin makes inside `val store by lazy {}`: Kt$store$2$1
            return self.node(enc_c, *g)
        if enc_c and enc_m:  # a lambda or anonymous class belongs to the method around it
            return self.node(enc_c, enc_m, enc_d) if enc_d else None
        if not path and (i := self.room(cls)):  # Room's LocalMarkerDao_Impl (no source of ours): its methods run the DAO's
            name, d = self.overload(cls, method, desc)
            return self.node(i, name, d) if any(x == d for x, _ in self.overloads.get((i, name), [])) else None
        if not path:
            return None
        if not desc.startswith('('):  # a field handle from a method reference, not a method
            return None
        if cls.endswith('$DefaultImpls') and cls[:-13] in self.info:  # a Kotlin interface's default arguments, or its
            if self.overloads.get((cls, base_name(method))) and '$' not in method:  # default method kept for old callers
                desc = re.sub(r'^\(\[*(?:L[^;]+;|[ZBCSIFJD])', '(', desc)  # (less the interface it is given first)
            return self.node(cls[:-13], method, desc)  # : the interface method
        name, desc = self.overload(cls, method, desc)
        simple = self.simple(cls)
        sig = f'{name}({",".join(params(desc))})'
        if simple == src.rsplit('.', 1)[0] + 'Kt':  # Kotlin top-level function: no class part
            return f'{path}#{sig}'
        return f'{path}#{simple}.{sig}'


class Shapes:
    """What a framework reads and fills by reflection: the properties of a class and of the classes inside it."""

    def __init__(self, prefix, cl):
        self.cl, self.ann, self.sig = cl, collections.defaultdict(set), {}
        self.deser = collections.defaultdict(set)  # class -> our deserializers its fields (or it) are read with
        self.queries = collections.defaultdict(list)  # (class, method, desc) -> Room @Query SQL strings
        self.fields, self.methods, self.subs = (collections.defaultdict(dict), collections.defaultdict(list), collections.defaultdict(list))
        for cls, kind, name, desc, a in tsv(prefix + '.annotations.tsv'):
            if a.startswith('Query.value='):
                self.queries[(cls, name, desc)].append(re.sub(
                    r'\\([\\ntr])', lambda m: {'\\': '\\', 'n': '\n', 't': '\t', 'r': '\r'}[m[1]], a.split('=', 1)[1]))
                continue
            self.ann[(cls, kind, name, desc)].add(a)
            if a.startswith('JsonDeserialize.using='):
                self.deser[cls].add(a.split('=', 1)[1])
            if a == 'JsonIgnore' and (kind == 'f' or kind == 'm' and desc.startswith('()')):  # a record's accessor: sec()
                g = re.fullmatch(r'(?:get|is)([A-Z]\w*)', name) if kind == 'm' else None
                self.ann[(cls, 'ignored', g[1][0].lower() + g[1][1:] if g else name, '')].add(a)
        for cls, kind, name, desc, sig in tsv(prefix + '.signatures.tsv'):
            if kind == 'f':
                self.fields[cls][name] = self.own(sig)
            self.sig[(cls, name, desc)] = sig  # (a field read held in a Map or ResponseEntity: 'call' its class and name)
        for (cls, name), descs in cl.overloads.items():
            self.methods[cls] += [(name, d) for d, _ in descs]
        for cls, sups in cl.supers.items():
            for s in sups:
                self.subs[s].append(cls)

    def held(self, t):
        """a wrapped value's type: its descriptor or signature, or 'call owner name desc' for what that call returns"""
        if t.startswith('call '):
            _, owner, name, desc = t.split(' ')
            return self.sig.get((owner, name, desc), '').rsplit(')', 1)[-1]
        return t

    def own(self, sig):
        return [t for t in re.findall(r'L([\w/$]+)', sig) if t in self.cl.info]

    def inside(self, types, json=False):
        """types, their subclasses (the value may be any of them), their superclasses, the types of their fields, and so
        on; not a sibling below a superclass. JSON leaves a @JsonIgnore field alone"""
        out, todo = set(), [(t, True) for t in types]
        while todo:
            t, down = todo.pop()
            if (t, down) in out or 'java/lang/Enum' in self.cl.supers.get(t, []):
                continue
            out.add((t, down))
            fields = [x for f, ts in self.fields[t].items() if not (json and self.ann[(t, 'ignored', f, '')]) for x in ts]
            todo += [(x, True) for x in fields + (self.subs[t] if down else [])] + [(x, False) for x in self.cl.ancestors(t)]
        return {t for t, _ in out}

    def walk(self, types, path):
        """the getters a property path (inner.deep) reads from an object of types: each name in the class the last one gave"""
        out = []
        for name in path:
            types = {a for t in types for a in [t, *self.cl.ancestors(t)]}
            got = [g for g, prop, _ in self.getters([], types) if prop == name]
            if not got:
                break
            out += got
            cap = name[:1].upper() + name[1:]  # the next class: the field's, or what the getter gives (an interface)
            types = {x for t in types for x in self.fields[t].get(name, [])} | {
                x for t in types for m, d in self.methods[t] if m in ('get' + cap, 'is' + cap, name) and d.startswith('()')
                for x in self.own(self.sig.get((t, m, d), d).rsplit(')', 1)[1])}
        return out

    def getters(self, types, classes=None):
        """the getters of types and the classes inside them as JSON reads them, or of exactly classes if given"""
        for c in self.inside(types, json=True) if classes is None else classes:
            record = 'java/lang/Record' in self.cl.supers[c]
            for m, d in self.methods[c]:
                g = re.fullmatch(r'(?:get|is)([A-Z].*)', m)
                name = m if record and m in self.fields[c] else g[1][0].lower() + g[1][1:] if g else None
                if name and d.startswith('()') and not d.endswith('V'):
                    hidden = 'JsonIgnore' in self.ann[(c, 'm', m, d)] or self.ann[(c, 'ignored', name, '')]
                    yield self.cl.node(c, m, d), name, hidden

    def setters(self, types, classes=None, json=False):
        """the setters and the constructor a framework uses to fill an object of types and the classes inside them, or of
        exactly classes if given: JSON's @JsonCreator one if there is one"""
        for c in self.inside(types, json) if classes is None else classes:
            record = 'java/lang/Record' in self.cl.supers[c]
            creator = [(m, d) for m, d in self.methods[c] if json and 'JsonCreator' in self.ann[(c, 'm', m, d)]]
            for m, d in self.methods[c]:
                if (m, d) in creator and m != '<init>':  # a static factory: @JsonCreator static Request of(...)
                    yield self.cl.node(c, m, d)
                prop = m[3].lower() + m[4:] if re.match(r'set[A-Z]', m) and len(params(d)) == 1 else None
                if prop and not (json and (self.ann[(c, 'ignored', prop, '')] or 'JsonIgnore' in self.ann[(c, 'm', m, d)])):
                    yield self.cl.node(c, m, d)
                elif m == '<init>' and ((m, d) in creator if creator else record or d == '()V'):
                    yield self.cl.node(c, m, d)
            for x in self.deser[c] if json else ():  # @JsonDeserialize(using = PointOrder.class) on a field
                for m, d in self.methods[x]:
                    if m == 'deserialize' or m == '<init>' and d == '()V':
                        yield self.cl.node(x, m, d)

    def library_type(self, cls, m, desc):
        """the library class or interface above cls whose method this one overrides, as the source says with "override\""""
        ours = self.cl.ancestors(cls)
        above = [t for c in [cls, *ours] for t in self.cl.supers.get(c, []) if t not in self.cl.info and not plain(t)]
        line = self.cl.first.get((cls, m, desc), -1)
        file, _, _, around, _ = self.cl.info[cls]
        if around or OBJECT.get(m) == desc:  # an unnamed class stands for the method that makes it, and the library does not call that one
            return None
        if not above or line < 1 or not file or any((m, desc) in self.methods[a] for a in ours):
            return None
        head = self.cl.source(file)[max(line - 16, 0):line]
        at = next((i for i in range(len(head) - 1, -1, -1) if re.search(r'(?<![.\w])' + re.escape(m.split('-')[0]) + r'\s*\(', head[i])), None)
        if at is None:
            return None
        decl = head[at]
        while at and head[at - 1].strip().startswith('@'):
            at -= 1
            decl += head[at]
        return above[0].rsplit('/', 1)[-1].replace('$', '.') if re.search(r'@Override\b|\boverride\b', decl) else None


def run(cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode:
        sys.exit(f'{cmd[0]} failed:\n{r.stderr[-2000:]}')
    return r.stdout


def compile_jvm(repo):
    env = dict(os.environ, JAVA_HOME=JDK)
    procs = [(d, subprocess.Popen([os.path.join(repo, d, 'gradlew'), '-q', '--no-daemon', *tasks], cwd=os.path.join(repo, d),
                                  env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)) for d, tasks in GRADLE]
    done = [(d, p.communicate()[0], p.returncode) for d, p in procs]
    failed = [f'{d} compile failed (the old map stays):\n{out[-2000:]}' for d, out, code in done if code]
    if failed:
        sys.exit('\n'.join(failed))


def jvm(repo, tmp, name, spec):
    classes_dirs, roots = spec
    found = [os.path.join(repo, d) for d in classes_dirs if os.path.isdir(os.path.join(repo, d))]
    for d in classes_dirs:
        if not os.path.isdir(os.path.join(repo, d)):
            print(f'warning: {d} is missing (not compiled?): the map has nothing from it', file=sys.stderr)
    prefix = os.path.join(tmp, name)
    run(['java', os.path.join(HERE, 'JvmExtractor.java'), prefix, *found])
    return prefix, Classes(repo, prefix, roots)


def statements(repo):
    """the SQL in MyBatis XML: {(namespace, id): node id}, node rows, edges to the shared parts a statement uses,
    {node id: the paths it reads from its parameters, as filter.status in #{filter.status}}, {resultMap node: [(class, the javaType
    of each arg) of each <constructor>, its own or an inner association's]}, {node id: the classes it fills: resultType, a resultMap's type, ofType, javaType}, and
    {resultMap node with autoMapping="false": (its type, the properties it and the resultMaps it extends name)}, and {node id: the
    words written in quotes in its SQL, as 'OPEN'}"""
    # shortcut: two statements with one id and different databaseIds become one node, read both when one appears
    ids, nodes, uses, names = {}, {}, [], collections.defaultdict(set)  # uses: (node, (namespace, shared id), line)
    ctors, fills = {}, collections.defaultdict(set)
    props, manual, parents = collections.defaultdict(set), set(), collections.defaultdict(list)  # of resultMap nodes
    inline, open_inline = collections.defaultdict(list), []  # resultMap -> (class, properties) of an <association
    # autoMapping="false"> written inside it; those still open: [class, properties, depth]
    own_type = {}  # resultMap node -> its type
    quoted = collections.defaultdict(set)
    handlers = collections.defaultdict(set)  # node -> {(typeHandler class, 'r'|'w')}
    prefix = {'sql': 'sql:', 'resultMap': 'resultMap:', 'select': '', 'insert': '', 'update': '', 'delete': ''}

    def read(file):
        p = xml.parsers.expat.ParserCreate()
        ns = cur = None
        text, outer, items, depth, owners, loops = '', {}, {}, [0], [], []  # depth: of the tag inside a resultMap  # items: <foreach item="k" collection="filter.kids">: k is filter.kids
        paths = lambda s: {items.get(p.split('.')[0], p.split('.')[0]) + p[len(p.split('.')[0]):]
                           for p in re.findall(r'[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*', re.sub(r"'[^']*'", '', s))}

        def start(tag, at):
            nonlocal ns, cur, text
            if tag == 'mapper':
                ns = at.get('namespace')
            if not ns:
                return  # another kind of XML file
            full = lambda kind, ref: tuple(ref.rsplit('.', 1)[:-1] or [ns]) + (kind + ref.rsplit('.', 1)[-1],)
            if tag in prefix:
                name = prefix[tag] + at['id']
                cur, text = f'{file}#{name}', ''
                ids[(ns, name)] = cur
                nodes[cur] = ('statement', file, p.CurrentLineNumber, None)
            if tag == 'resultMap':
                depth[0] = 0
                if at.get('autoMapping') == 'false':
                    manual.add(cur)
                own_type[cur] = at.get('type', '')
                parents[cur] += [full('resultMap:', r.strip()) for r in at.get('extends', '').split(',') if r.strip()]
            elif outer or tag == 'resultMap':
                depth[0] += 1
                if depth[0] == 1 and tag in ('id', 'result', 'association', 'collection') and 'property' in at:
                    props[cur].add(at['property'])
                if open_inline and depth[0] == open_inline[-1][2] + 1 and 'property' in at:
                    open_inline[-1][1].add(at['property'])
                if tag in ('association', 'collection') and at.get('autoMapping') == 'false' and (at.get('javaType') or at.get('ofType')):
                    open_inline.append([at.get('ofType') or at.get('javaType'), set(), depth[0]])
            # the class a <constructor> makes: the resultMap's, or that of the <association> or <collection> it is inside
            if tag == 'resultMap':
                owners[:] = [at.get('type')]
            elif tag in ('association', 'collection') and outer:
                owners.append(at.get('javaType') or at.get('ofType'))
            if tag == 'constructor' and owners and owners[-1]:
                ctors.setdefault(cur, []).append((owners[-1].replace('.', '/'), []))
            if tag in ('arg', 'idArg') and cur in ctors:
                ctors[cur][-1][1].append(at.get('javaType', ''))
            outer.update(at if tag == 'resultMap' else {})
            fills[cur].update(at[k] for k in ('resultType', 'type', 'ofType', 'javaType') if k in at and tag not in ('arg', 'idArg')
                              and (k != 'type' or tag == 'resultMap'))
            names[cur].update(p for k in ('test', 'collection') if k in at for p in paths(at[k]))
            quoted[cur].update(literals(at.get('test', '')))  # <if test="s == 'CLOSED'">
            if cur and at.get('typeHandler'):
                handlers[cur].add((at['typeHandler'], 'r'))
            if tag == 'foreach' and 'item' in at and 'collection' in at:  # the item names its collection inside this foreach
                loops.append((at['item'], items.get(at['item']), len(text)))
                items[at['item']] = next(iter(paths(at['collection'])), at['collection'])
            # <bind name="pattern" value="'%' + filter.memo + '%'"/> reads filter.memo
            names[cur].update(paths(at.get('value', '')) if tag == 'bind' else ())
            refs = [('sql:', at['refid'])] if tag == 'include' else []
            refs += [('resultMap:', r.strip()) for k in ('resultMap', 'extends') if k in at for r in at[k].split(',')]
            refs += [('', at['select'])] if tag in ('collection', 'association') and 'select' in at else []
            uses.extend((cur, full(*r), p.CurrentLineNumber, dict(items)) for r in refs)  # (the foreach items around it)

        def end(tag):
            nonlocal text
            if tag == 'foreach' and loops:  # read its text with its item now, then give the name back
                item, before, at = loops.pop()
                names[cur].update(p for slot in re.findall(r'[#$]\{([^},]*)', text[at:]) for p in paths(slot))
                quoted[cur].update(literals(text[at:]))
                handlers[cur].update((h, 'w') for h in re.findall(r'#\{[^}]*,\s*typeHandler\s*=\s*([\w.$]+)', text[at:]))
                text = text[:at]
                if before is None:
                    items.pop(item, None)
                else:
                    items[item] = before
            if tag in ('association', 'collection') and outer and len(owners) > 1:
                owners.pop()
            if tag == 'resultMap':
                outer.clear()
            elif outer:
                if open_inline and tag in ('association', 'collection') and depth[0] == open_inline[-1][2]:
                    inline[cur].append(tuple(open_inline.pop()[:2]))
                depth[0] -= 1
            if ns and tag in prefix:
                nodes[cur] = nodes[cur][:3] + (p.CurrentLineNumber,)
                names[cur].update(p for slot in re.findall(r'[#$]\{([^},]*)', text) for p in paths(slot))
                quoted[cur].update(literals(text))
                handlers[cur].update((h, 'w') for h in re.findall(r'#\{[^}]*,\s*typeHandler\s*=\s*([\w.$]+)', text))
                items.clear()

        def chars(s):
            nonlocal text
            text += s

        p.StartElementHandler, p.EndElementHandler, p.CharacterDataHandler = start, end, chars
        with open(os.path.join(repo, file), 'rb') as f:
            try:
                p.ParseFile(f)
            except xml.parsers.expat.ExpatError as e:
                sys.exit(f'{file} is not valid XML (the old map stays): {e}')

    for root in MAPPERS:
        for d, _, fs in os.walk(os.path.join(repo, root)):
            for f in sorted(fs):
                if f.endswith('.xml'):
                    read(os.path.relpath(os.path.join(d, f), repo))
    uses = [(src, ids[to], line, env) for src, to, line, env in uses if to in ids]
    for _ in range(3):  # a statement reads what the shared parts inside it read (inside a foreach: with its item)
        for src, to, _line, env in uses:
            names[src] |= {env.get(p.split('.')[0], p.split('.')[0]) + p[len(p.split('.')[0]):] for p in names[to]}
            quoted[src] |= quoted[to]
    only = {}
    for rm in manual:
        todo, seen = [rm], set()
        while todo:
            x = todo.pop()
            if x not in seen:
                seen.add(x)
                todo += [ids[r] for r in parents.get(x, []) if r in ids]
        only[rm] = [(own_type.get(rm, ''), set().union(*(props[x] for x in seen)))]  # its own class, the properties it names
    for rm, entries in inline.items():
        only.setdefault(rm, []).extend(entries)
    return ids, nodes, [(src, to, 'call', line, 'certain', None) for src, to, line, _env in uses], names, ctors, fills, only, quoted, handlers


def build(repo, db, ts_pkg):
    # the code this map is built from, taken before compiling: an edit made during the build reads as a later change
    head = subprocess.run(['git', '-C', repo, 'rev-parse', 'HEAD'], capture_output=True, text=True).stdout.strip()
    dirty = code_state(repo, head) or {}
    compile_jvm(repo)
    nodes, edges = {}, set()
    with tempfile.TemporaryDirectory() as tmp:
        be, be_cls = jvm(repo, tmp, 'be', BE)
        an, an_cls = jvm(repo, tmp, 'an', AN)
        mo, mo_cls = jvm(repo, tmp, 'mo', MOCK)
        modules = ((be, be_cls), (an, an_cls), (mo, mo_cls))
        for prefix, spec in ((be, BE), (mo, MOCK)):  # Java source: constants, and the lines of every static field
            run(['java', os.path.join(HERE, 'JavaConstants.java'), prefix + '.constants.tsv', *[os.path.join(repo, r) for r in spec[1]]])
        fe = run(['node', os.path.join(HERE, 'ts-extractor.mjs'), ts_pkg, os.path.join(repo, 'frontend/src')])

        # 1. methods and calls between them (calls into libraries are dropped)
        made_by, library_calls = {}, []  # a constructor node -> (its Classes, its class); calls into a library
        clinit_rows, clinit_spans, clinit_stmts = collections.defaultdict(list), {}, {}  # (module, class) -> (line, value)
        # of <clinit> rows; declaration lines; statements of static blocks

        def clinit_value(prefix, c, line):
            """the value a line of a class's <clinit> makes: Java by its declaration lines, Kotlin the next value stored"""
            if (prefix, c) in clinit_spans:
                at = [v for a, b, v in clinit_spans[(prefix, c)] if a <= line <= b]
                if not at:  # in a static block: the field its statement gives a value or fills
                    at = [min(((b - a, v) for a, b, v in clinit_stmts.get((prefix, c), []) if a <= line <= b),
                              default=(0, None), key=lambda x: x[0])[1]]
                return at[0] if len(at) == 1 and at[0] in nodes else None
            return next((v for ln, v in clinit_rows[(prefix, c)] if ln >= line), None)
        for prefix, cl in modules:
            bridge = {}
            for cls, m, first, last, desc, _flag in tsv(prefix + '.methods.tsv'):
                n = cl.node(cls, m, desc)
                if not n:
                    continue
                # lambdas and $default belong to their method: its lines span all of them
                _, f, lo, hi = nodes.get(n, ('method', n.split('#', 1)[0], None, None))
                if int(first) > 0 and (m.startswith('access$') or _flag == 'bridge'):  # a bridge carries the class line:
                    # used only alone
                    bridge.setdefault(n, (int(first), int(last)))
                elif int(first) > 0 and cl.info[cls][1] in ('', os.path.basename(f)):  # (an $$inlined$ class copied
                    lo, hi = min(lo or 1 << 30, int(first)), max(hi or 0, int(last))  # from sortedBy carries its lines)
                nodes[n] = ('method', f, lo, hi)
            for n, (lo, hi) in bridge.items():
                if nodes[n][2] is None:
                    nodes[n] = ('method', nodes[n][1], lo, hi)
            # Compose's getLambda_12() gives the lambda lambda_12$lambda$0 kept in a static field: it runs that lambda
            lambdas = collections.defaultdict(set)
            for cls, m, _first, _last, desc, _flag in tsv(prefix + '.methods.tsv'):
                if '$lambda$' in m and m.startswith('lambda_') and (n := cl.node(cls, m, desc)):
                    lambdas[(cls, m.split('$', 1)[0][len('lambda'):])].add(n)
            for (cls, m), descs in cl.overloads.items():
                if m.startswith('getLambda_'):
                    edges.update((cl.node(cls, m, d), n, 'call', None, 'certain', None) for d, _ in descs
                                 for n in lambdas[(cls, m[len('getLambda'):])])
            for c, m, line, op, owner, name, _t, m_desc in tsv(prefix + '.fields.tsv'):  # a lambda reading another's field
                if op == 'get' and m != '<clinit>' and not m.startswith('getLambda$') and name.startswith('lambda$') \
                        and (src := cl.node(c, m, m_desc)):
                    edges.update((src, n, 'call', line_or_none(line), 'certain', None)
                                 for n in lambdas[(owner, '_' + name[len('lambda$'):].replace('-', '_'))] if n != src)
            inherited, inside = [], collections.defaultdict(list)  # calls of a method our receiver's ancestor declares;
            bound, writes = collections.defaultdict(set), collections.defaultdict(set)  # Room: what its adapters read; who uses them
            for cls, m, line, kind, owner, name, desc, m_desc in tsv(prefix + '.calls.tsv'):  # what each method calls
                inside[(cls, m, m_desc)].append((owner, name, desc))
                declared = cl.declarer(owner, name, desc)
                src, dst = cl.node(cls, m, m_desc), cl.node(declared, name, desc)
                if (impl := cl.room_adapter(cls)) and dst:  # the adapter binds the entity: entity.getMemo()
                    bound[impl].add(dst)
                if src and owner.startswith('androidx/room/Entity') and owner.endswith('Adapter') and cl.room(cls):
                    writes[cls].add((src, None))  # (upsert -> EntityInsertAdapter.insert -> the adapter's bind; its line is Room's file)
                if src and dst and src != dst:  # (a line of an $$inlined$ class is a line of the inline function's file)
                    at = line_or_none(line) if cl.info[cls][1] in ('', os.path.basename(src.split('#', 1)[0])) else None
                    edges.add((src, dst, 'call', at, 'certain', None))
                    if declared != owner:
                        inherited.append((src, owner, declared, name, desc, at))
                    if name == '<init>':
                        made_by[dst] = (cl, owner)
                elif src and owner not in cl.info and kind in ('invokevirtual', 'invokeinterface') and name[0] != '<' and OBJECT.get(name) != desc:
                    library_calls.append((cl, src, line_or_none(line), owner, name, desc))  # Migration.migrate: maybe ours
            edges.update((src, dst, 'call', at, 'certain', None) for impl, srcs in writes.items() for src, at in srcs for dst in bound[impl] if dst != src)
            # f.put(k) on a FakeStore runs Store2's default put(k), which calls put(k, 1) on itself: FakeStore's override
            for src, owner, declared, name, desc, at in inherited:
                for o2, n2, d2 in inside[(declared, name, desc)]:
                    if o2 == declared and (runs := cl.declarer(owner, n2, d2)) != declared and (dst := cl.node(runs, n2, d2)):
                        edges.add((src, dst, 'call', at, 'certain', None))

        # enum values: a node per value (its line is where the enum makes it), "reads" from code that names it.
        # A Kotlin when / Java switch reads the values once, in a table class ($WhenMappings, $SwitchMap$); the method
        # that branches reads that table and calls ordinal() of the enum: it reads the values of that enum in the table
        for prefix, cl in modules:
            enums = {c for c, s in cl.supers.items() if s and s[0] == 'java/lang/Enum'}
            rows = tsv(prefix + '.fields.tsv')
            is_value = lambda owner, name, t: owner in enums and t == f'L{owner};'
            # a static field named like a constant (READY_HASH = "1".repeat(64)): its value is made when the class loads
            # and read with getstatic (a compile-time constant is not: JavaConstants.java reads those).
            # Anonymous or method-local classes (Kotlin's numbered lambda/method-ref classes Foo$2) carry a cached INSTANCE: not a value
            is_const = lambda owner, name, t: (owner in cl.info and not cl.info[owner][3]
                                               and not re.search(r'\$\d+(?:\$|$)', owner)
                                               and static_value(cl.info[owner][1], name)
                                               and not (owner in enums and t == f'L{owner};'))
            lines = {}  # source file -> its lines
            made = []  # (enum, value)
            for c, m, line, op, owner, name, t, _d in rows:
                if op == 'put' and c == owner and m == '<clinit>' and (v := cl.value(owner, name)) and v not in nodes:
                    if is_value(owner, name, t):
                        nodes[v] = ('value', v.split('#', 1)[0], line_or_none(line), line_or_none(line))
                        made.append((owner, name))
                    elif is_const(owner, name, t):
                        nodes[v] = ('value', v.split('#', 1)[0], line_or_none(line), line_or_none(line))
            # the value each row of a <clinit> makes. Java: the value whose declaration holds the row's line, and in a
            # static block the value it last read once made (BY_KEY.put(c.key(), c) fills BY_KEY). Kotlin (no lines):
            # the value the next putstatic stores, not past a stored field that is no value
            spans = collections.defaultdict(list)  # class -> (first, last line, value) of its static fields
            blocks = collections.defaultdict(list)  # class -> (first, last line) of its static blocks
            stmts = collections.defaultdict(list)  # class -> (first, last line, value) of the statements in them
            if os.path.exists(prefix + '.constants.tsv'):
                for r in tsv(prefix + '.constants.tsv'):
                    if r[0] in ('field', 'decl'):
                        spans[r[3]].append((int(r[2]), int(r[5]), cl.value(r[3], r[4])))
                    elif r[0] == 'block':
                        blocks[r[3]].append((int(r[2]), int(r[5])))
                    elif r[0] == 'stmt':  # a statement of a static block, and the field it gives a value or fills
                        stmts[r[3]].append((int(r[2]), int(r[5]), cl.value(r[3], r[4]) if r[4] else None))
            for_value, nxt = {}, {}
            for i in range(len(rows) - 1, -1, -1):
                c, m, _line, op, owner, name, t, *_ = rows[i]
                if m == '<clinit>':
                    if op == 'put' and c == owner:
                        nxt[c] = v if (is_value(owner, name, t) or is_const(owner, name, t)) and (v := cl.value(owner, name)) in nodes else None
                    for_value[i] = nxt.get(c)
            alias, made_now, filling = {}, collections.defaultdict(set), {}
            for i, (c, m, line, op, owner, name, *_) in enumerate(rows):
                if m != '<clinit>' or c not in spans:
                    continue
                at = [v for a, b, v in spans[c] if a <= int(line) <= b]
                block = next(((a, b) for a, b in blocks[c] if a <= int(line) <= b), None)
                if len(at) == 1:
                    for_value[i] = at[0] if at[0] in nodes else None
                elif not at:  # (several on one line, LOW(1), HIGH(2): the next putstatic decides)
                    # in a static block: the field the innermost statement gives a value or fills; a statement of no
                    # field (m.put(...) of a local map) is part of the next value the block stores (FILLED = copyOf(m))
                    holding = [(b - a, v) for a, b, v in stmts[c] if a <= int(line) <= b]
                    inner = {v for n_, v in holding if n_ == min(n_ for n_, _ in holding)} if holding else set()
                    v = next(iter(inner)) if len(inner) == 1 else None
                    if v is None and block:
                        v = next((cl.value(o, n_) for c2, m2, l2, op2, o, n_, *_x in itertools.islice(rows, i + 1, None)
                                  if m2 == '<clinit>' and c2 == c and op2 == 'put' and o == c and block[0] <= int(l2) <= block[1]), None)
                    for_value[i] = (v if v in nodes else None) if holding else filling.get((c, block)) if block else None
                if op == 'put' and c == owner:
                    v = cl.value(owner, name)
                    if len(at) == 1 and at[0] != v and v in nodes:
                        alias[v] = at[0]  # CHAINED in FIRST_TOO = CHAINED = name(): the same value
                    made_now[c].add(v)
                    filling[(c, block)] = None
                elif op == 'get' and block and c == owner and (v := cl.value(owner, name)) in made_now[c] and v in nodes:
                    filling[(c, block)] = v
            # a value made by calls (an enum value by its constructor, BASE = new Line(...)), and by the calls of a
            # lambda in it (NAMER = c -> c.label())
            lambda_calls, lambda_reads = collections.defaultdict(list), collections.defaultdict(list)
            for c, m, _line, _kind, owner, name, desc, _md in tsv(prefix + '.calls.tsv'):
                if m.startswith('lambda$static$'):
                    lambda_calls[(c, m)].append((owner, name, desc))
            for c, m, line, op, owner, name, t, _d in rows:
                if op == 'get' and m.startswith('lambda$static$'):
                    lambda_reads[(c, m)].append((owner, name, t, line))

            def in_lambdas(o, n):
                """the lambdas a lambda of a static value runs, itself and those inside it"""
                out, todo = [], [(o, n)]
                while todo:
                    x = todo.pop()
                    if x not in out and (x in lambda_calls or x in lambda_reads):
                        out.append(x)
                        todo += [(o2, n2) for o2, n2, _d in lambda_calls.get(x, []) if n2.startswith('lambda$static$')]
                return out
            for i, (c, m, line, op, owner, name, t, _d) in enumerate(rows):
                if op == 'call' and (v := for_value.get(i)):
                    lams = in_lambdas(owner, name)
                    for o, n, d in [(owner, name, t)] + [x for lam in lams for x in lambda_calls.get(lam, [])]:
                        if (dst := cl.node(o, n, d)) and not dst.endswith('<clinit>()'):
                            edges.add((v, dst, 'call', line_or_none(line), 'certain', None))
                    edges.update((v, dst, 'reads', line_or_none(ln), 'certain', None) for lam in lams
                                 for o, n, tt, ln in lambda_reads.get(lam, [])
                                 if (is_value(o, n, tt) or is_const(o, n, tt)) and (dst := cl.value(o, n)) in nodes and dst != v)
            tables = {c for c, *_ in rows if c.endswith('$WhenMappings')} | {
                owner for _c, _m, _l, _op, owner, name, *_ in rows if name.startswith(('$SwitchMap$', '$EnumSwitchMapping$'))}
            # (table class, table field) -> (enum, value) it reads: one field per switch or when. Java stores the field
            # and then reads the values after a getstatic of it; Kotlin reads the values and then stores the field
            in_table = collections.defaultdict(set)
            cur, waiting_values = {}, collections.defaultdict(list)
            for c, m, line, op, owner, name, t, _d in rows:
                if m != '<clinit>' or c not in tables:
                    continue
                if owner == c and name.startswith(('$SwitchMap$', '$EnumSwitchMapping$')):
                    cur[c] = name if op == 'get' else None
                    if op == 'put' and waiting_values[c]:
                        in_table[(c, name)].update(waiting_values.pop(c))
                elif op == 'get' and is_value(owner, name, t):
                    if cur.get(c):
                        in_table[(c, cur[c])].add((owner, name))
                    else:
                        waiting_values[c].append((owner, name))
            in_classes = {c for c, _ in in_table}
            ordinals = collections.defaultdict(set)  # (class, method, descriptor) -> enums whose ordinal() it calls
            for c, m, _line, _kind, owner, name, _desc, m_desc in tsv(prefix + '.calls.tsv'):
                if name == 'ordinal' and owner in enums:
                    ordinals[(c, m, m_desc)].add(owner)
            # a static value made of other values (URLS = List.of(BASE)): what <clinit> reads for it
            for i, (c, m, line, op, owner, name, t, m_desc) in enumerate(rows):
                if op == 'get' and m == '<clinit>' and c not in in_classes and for_value.get(i) and for_value[i] != cl.value(owner, name):
                    srcs = [for_value[i]]
                elif op == 'get' and c not in in_classes and not (c == owner and m in ('<clinit>', '$values')):
                    srcs = [cl.node(c, m, m_desc)]
                elif op == 'ann-m':  # the annotated method, or the annotation's own method that has the default
                    srcs = [cl.node(c, m, m_desc)]
                elif op in ('ann-c', 'ann-f'):  # an annotated class or field: the object it makes
                    srcs = [cl.node(c, '<init>', d) for d, _ in cl.overloads.get((c, '<init>'), [])]
                else:
                    continue
                if is_value(owner, name, t) or (op == 'get' and is_const(owner, name, t)):
                    targets = [(owner, name)]
                elif (owner, name) in in_table:
                    # the table holds the cases of every switch on that enum in the file: keep those this method's code
                    # names (comments and strings left out)
                    body = source_lines(repo, srcs[0], nodes, lines) if srcs[0] else ''
                    body = re.sub(r'//[^\n]*|/\*.*?\*/|"(?:\\.|[^"\\\n])*"', ' ', body, flags=re.S)
                    targets = [(e, v) for e, v in in_table[(owner, name)] if e in ordinals[(c, m, m_desc)]
                               and re.search(r'\b' + re.escape(v) + r'\b', body)]
                else:
                    continue
                for src in filter(None, srcs):
                    for e, v in targets:
                        if (dst := cl.value(e, v)) in nodes:
                            edges.add((src, dst, 'reads', int(line) if int(line) > 0 else None, 'certain', None))
            for x, v in alias.items():
                edges |= {(x, d, k, at, cc, p) for s, d, k, at, cc, p in list(edges) if s == v and k in ('call', 'reads')}
            for i, (c, m, line, *_r) in enumerate(rows):  # for a string of <clinit> (an address): the value on its line
                if m == '<clinit>':
                    clinit_rows[(prefix, c)].append((int(line), for_value.get(i)))
            clinit_spans.update({(prefix, c): s for c, s in spans.items()})
            clinit_stmts.update({(prefix, c): s for c, s in stmts.items()})
            # Kotlin writes OutboxStatus.ACKED.name as the string "ACKED": take it where the source line names the value
            values_of = collections.defaultdict(dict)  # value name -> {enum simple name: value node}
            for owner, name in made:
                values_of[name][cl.simple(owner).split('.')[-1]] = cl.value(owner, name)
            for c, m, line, _order, s, _next, m_desc in tsv(prefix + '.strings.tsv'):
                if not values_of.keys() & set(re.findall(r'[A-Za-z_]\w*', s)) or not (src := cl.node(c, m, m_desc)):
                    continue
                f = read_lines(repo, src.split('#', 1)[0], lines)
                text = f[int(line) - 1] if 0 < int(line) <= len(f) else ''
                for v in folded_reads(s, text, values_of):
                    edges.add((src, v, 'reads', line_or_none(line), 'certain', None))

        # Java constants: the compiler copies their value into the code that reads them, so javac reads the sources
        for prefix, cl in ((be, be_cls), (mo, mo_cls)):
            rows = tsv(prefix + '.constants.tsv')
            enums = {c for c, s in cl.supers.items() if s and s[0] == 'java/lang/Enum'}
            decl = {}  # (class, constant) -> value node
            for r in rows:
                if r[0] == 'decl':
                    f = os.path.relpath(r[1], repo)
                    decl[(r[3], r[4])] = v = f'{f}#{cl.simple(r[3])}.{r[4]}'
                    nodes[v] = ('value', f, int(r[2]), int(r[5]))
            last = lambda ps: [p.rsplit('.', 1)[-1] for p in ps]
            for r in rows:
                if r[0] != 'use' or (dst := decl.get((r[7], r[8]))) is None:
                    continue
                _, _f, line, cls, kind, member, ps, *_ = r
                if kind == 'm':
                    cands = [n for n in (cl.node(cls, member, d) for d, _ in cl.overloads.get((cls, member), [])) if n]
                    want = last(ps.split(',')) if ps else []
                    # javac puts the outer object (inner class) or the name and ordinal (enum) before a constructor's own parameters
                    of = lambda n: last(n.rsplit('(', 1)[1][:-1].split(',')) if n.rsplit('(', 1)[1][:-1] else []
                    outer = cls.rsplit('$', 1)[0].rsplit('/', 1)[-1].rsplit('$', 1)[-1] if '$' in cls else None
                    own = lambda ps: (ps[2:] if member == '<init>' and cls in enums else
                                      ps[1:] if member == '<init>' and ps[:1] == [outer] and ps[1:] == want else ps)
                    srcs = [n for n in cands if of(n) == want and cls not in enums] or [n for n in cands if own(of(n)) == want]
                    srcs = srcs or (cands if len(cands) == 1 else [])
                elif (cls, member) in decl:  # a constant made from another constant
                    srcs = [decl[(cls, member)]]
                elif kind == 's' and cl.value(cls, member) in nodes:  # a static value made from a constant
                    srcs = [cl.value(cls, member)]
                elif kind == 's':
                    srcs = [cl.node(cls, '<clinit>', '()V')]
                else:  # an instance field or the class itself: the object, made by its constructors (an interface: its methods)
                    srcs = [cl.node(cls, '<init>', d) for d, _ in cl.overloads.get((cls, '<init>'), [])] or [
                        cl.node(cls, mm, d) for (c2, mm), ds in cl.overloads.items() if c2 == cls for d, _ in ds]
                for src in filter(None, srcs):
                    if src != dst:
                        edges.add((src, dst, 'reads', line_or_none(line), 'certain', None))

        # a call through an interface or superclass of ours reaches the methods that override it (same name and
        # descriptor, so another overload does not count): edge "interface or super method -> override".
        # A test class overriding production code (a fake) is never reached from production code: its methods are
        # reached by whoever creates it instead (edge "constructor -> method").
        for prefix, cl in modules:
            declared = collections.defaultdict(set)
            for cls, m, _first, _last, desc, flag in tsv(prefix + '.methods.tsv'):
                if not m.startswith('<') and ('$' not in m or internal(m) and flag != 'private') and flag != 'bridge':
                    declared[cls].add((m, desc))  # (work$app_debug: a Kotlin internal fun, overridden by the same name)
            for cls, ms in declared.items():
                fake = '/src/test/' in (cl.info.get(cls, (None,))[0] or '')
                inits = [cl.node(cls, '<init>', d) for d, _ in cl.overloads.get((cls, '<init>'), [])]
                for anc in cl.ancestors(cls):
                    for m, desc in ms & declared.get(anc, set()):
                        dst = cl.node(cls, m, desc)
                        up = cl.node(anc, m, desc)
                        for src in (inits if fake and '/src/test/' not in (up or '') else [up]):
                            if src and dst and src != dst:
                                edges.add((src, dst, 'call', None, 'certain', None))

        # MyBatis runs the statement whose namespace and id are the mapper interface's and the method's names
        sql, sql_nodes, sql_edges, sql_names, sql_ctors, sql_fills, sql_only, sql_quoted, sql_handlers = statements(repo)
        maps = collections.defaultdict(set)  # statement -> the resultMaps it uses, and those they extend
        for src, to, *_ in sql_edges:
            maps[src].add(to)
        for _ in range(3):
            for st in list(maps):
                maps[st] |= {y for x in maps[st] for y in maps.get(x, ())}
        nodes.update(sql_nodes)
        edges.update(sql_edges)
        shapes = {cl: Shapes(prefix, cl) for prefix, cl in modules}
        # an enum value's name written in SQL ('OPEN'): that value. When more than one enum has the name, the one the
        # classes of the method hold; a guess when they hold none or more than one of them (MyBatis XML and Room @Query)
        def link_sql_enums(cl, quoted_map, held_map, group_of, in_group):
            by_name = collections.defaultdict(list)  # value name -> (enum, value node)
            for c, sups in cl.supers.items():
                if sups and sups[0] == 'java/lang/Enum' and (pre := cl.value(c, '')) and '/src/test/' not in pre:
                    for v in (v for v in nodes if v.startswith(pre) and nodes[v][0] == 'value' and '.' not in v[len(pre):]):
                        by_name[v[len(pre):]].append((c, v))
            for n, words in quoted_map.items():
                for w in words:
                    cands = by_name.get(w, [])
                    sure = [x for x in cands if x[0] in held_map[n]]
                    if len(sure) == 1 and sum(x[0] in in_group[group_of.get(n)] for x in cands) > 1:
                        sure = [x for x in cands if x[0] in in_group[group_of[n]]]  # another enum of the mapper or DAO has the name
                    for _enum, v in sure or cands:
                        edges.add((n, v, 'reads', None, 'certain' if len(sure) == 1 else 'guess', None))

        def held_enums(cl, cls, name, desc):
            sh = shapes[cl]
            own = sh.own(sh.sig.get((cls, name, desc), desc))
            inner = sh.inside(own)  # (an enum is not inside: the types of the fields are)
            return set(own) | inner | {x for t in inner for ts in sh.fields[t].values() for x in ts}

        held = collections.defaultdict(set)  # statement -> the classes its mapper methods take and give, and those inside them
        in_ns = collections.defaultdict(set)  # namespace -> the same for all its methods: an UPDATE ... SET status = 'READY'
        for (ns, name), n in sql.items():  # writes a column its method does not take, of a class the mapper reads
            for desc, _ in be_cls.overloads.get((ns.replace('.', '/'), name), []):
                held[n] |= held_enums(be_cls, ns.replace('.', '/'), name, desc)
            in_ns[ns] |= held[n]
        link_sql_enums(be_cls, sql_quoted, held, {n: ns for (ns, _name), n in sql.items()}, in_ns)
        an_quoted, an_held, an_group, an_in_group = collections.defaultdict(set), collections.defaultdict(set), {}, collections.defaultdict(set)
        for (cls, m, desc), sqls in shapes[an_cls].queries.items():
            if src := an_cls.node(cls, m, desc):
                an_quoted[src].update(w for q in sqls for w in literals(q))
                an_held[src] |= held_enums(an_cls, cls, m, desc)
                an_group[src] = cls
        daos = set(an_group.values())
        for (cls, m), ds in an_cls.overloads.items():
            if cls in daos:
                for desc, _ in ds:
                    an_in_group[cls] |= held_enums(an_cls, cls, m, desc)
        link_sql_enums(an_cls, an_quoted, an_held, an_group, an_in_group)
        use = lambda src, dst, kind='call': src and dst and edges.add((src, dst, kind, None, 'certain', None))
        # a custom TypeHandler named in a resultMap (reads) or #{..., typeHandler=...} (writes)
        for n, hs in sql_handlers.items():
            for h, rw in hs:
                cls = h.replace('.', '/')
                if cls in be_cls.info:
                    want = {'getNullableResult', 'getResult'} if rw == 'r' else {'setNonNullParameter', 'setParameter'}
                    for m, d in shapes[be_cls].methods[cls]:
                        if (m in want and (rw != 'r' or d.startswith('(Ljava/sql/ResultSet;Ljava/lang/String;)'))
                                or m == '<init>' and d in ('()V', '(Ljava/lang/Class;)V')):
                            use(n, be_cls.node(cls, m, d))
        sql_params = collections.defaultdict(list)  # (class, method, descriptor) -> (@Param name, parameter index)
        own_names = collections.defaultdict(list)  # (class, method, descriptor) -> (its own name, parameter index)
        for c, m, a, key, val, m_desc in tsv(be + '.routes.tsv'):
            if a == 'Param':
                sql_params[(c, m, m_desc)].append((key, val))
            elif a == 'Name':
                own_names[(c, m, m_desc)].append((key, val))
        for (ns, name), n in sql.items():
            cls, sh = ns.replace('.', '/'), shapes[be_cls]
            for desc, _ in be_cls.overloads.get((cls, name), []):
                method = be_cls.node(cls, name, desc)
                use(method, n)
                takes, gives = sh.sig[(cls, name, desc)].rsplit(')', 1)
                # a path starts at the @Param of that name; with one parameter and no @Param, at that parameter
                raw = split_params(takes)  # (RowBounds and ResultHandler are no SQL parameters: MyBatis skips them)
                types = [[] if t in MYBATIS_SPECIAL else sh.own(t) for t in raw]
                real = [i for i, t in enumerate(raw) if t not in MYBATIS_SPECIAL]
                named = {k: types[int(i)] for k, i in sql_params[(cls, name, desc)]}
                if named or len(real) > 1 and own_names[(cls, name, desc)]:  # (MyBatis' ParamNameResolver) the rest by
                    # their own names, all as paramN (compiled without -parameters: no names, paths read from every one)
                    named |= {k: types[int(i)] for k, i in own_names[(cls, name, desc)] if int(i) not in
                              {int(j) for _, j in sql_params[(cls, name, desc)]}}
                    named |= {f'param{n_ + 1}': types[i] for n_, i in enumerate(real)}
                    named |= {} if own_names[(cls, name, desc)] else {f'arg{i}': types[i] for i in real}
                for p in sql_names[n]:
                    first, *rest = p.split('.')
                    for getter in (sh.walk(named[first], rest) if first in named else [] if named
                                   else sh.walk(sum(types, []), [first, *rest]) or sh.walk(sum(types, []), rest)):
                        use(method, getter)
                # the classes its resultType and resultMaps name (with their superclasses), else the class it returns
                fills = {t.replace('.', '/') for x in [n, *maps[n]] for t in sql_fills.get(x, ())} & set(be_cls.info)
                # a resultMap with autoMapping="false" fills only the properties it names
                only = collections.defaultdict(set)
                for rm in maps[n] & sql_only.keys():  # (also a resultMap inside another: its own class)
                    for t, names_ in sql_only[rm]:  # its class and the classes above it (not an inner association's
                        for a in [t.replace('.', '/'), *be_cls.ancestors(t.replace('.', '/'))]:  # class), and an inner one's
                            only[be_cls.value(a, '')] |= names_
                for setter in sh.setters([], {a for t in fills or sh.own(gives) for a in [t, *be_cls.ancestors(t)]}):
                    pre = next((p for p in only if p and setter.startswith(p)), None)
                    m = setter[len(pre):].split('(')[0] if pre else ''
                    if not (m.startswith('set') and m[3:4].lower() + m[4:] not in only[pre]):
                        use(method, setter)
                for cls2, args in (c for x in maps[n] for c in sql_ctors.get(x, [])):  # <constructor>: the one with those args
                    for d, _ in be_cls.overloads.get((cls2, '<init>'), []):
                        ps = [q.rsplit('/', 1)[-1].lower() for q in params(d)]
                        if len(ps) == len(args) and all(not a or a.rsplit('.', 1)[-1].lower().lstrip('_') == q for a, q in zip(args, ps)):
                            use(method, be_cls.node(cls2, '<init>', d))

        # what a framework calls: "entry" edges, and the properties that JSON reads and fills for a request handler
        for prefix, cl in modules:
            sh = shapes[cl]
            not_body = collections.defaultdict(set)  # (class, method, descriptor) -> parameters Spring fills from elsewhere
            not_body_names = {'AuthenticationPrincipal', 'PathVariable', 'RequestParam', 'RequestHeader', 'CookieValue',
                              'RequestAttribute', 'SessionAttribute', 'MatrixVariable'}
            by_simple = collections.defaultdict(list)
            for k in cl.info:
                by_simple[cl.simple(k)].append(k)

            def made_of(key, seen=()):
                """an annotation made of one that says Spring fills the parameter (@AdminUser of @CurrentUser of ...)"""
                names = sh.ann.get((key, 'c', '', ''), set())
                return bool(names & not_body_names) or any(made_of(k, (*seen, key)) for n in names for k in by_simple[n]
                                                           if k not in seen and k != key)
            for c, m, a, key, i, m_desc in tsv(prefix + '.routes.tsv'):
                if a == 'NotBody' or a == 'AnnotatedBy' and made_of(key):
                    not_body[(c, m, m_desc)].add(int(i))
            wrapped = collections.defaultdict(set)  # (class, method, descriptor) -> objects it puts in a Map or ResponseEntity
            rows_w = tsv(prefix + '.wrapped-values.tsv')
            # a helper's parameter it writes as JSON, or reads into the class it is: toJson(Object), fromJson(body, Class),
            # and the helpers that pass their own parameter on to one (replayOrRun(key, request, Res.class))
            writes = {(c, m, desc, t.split(' ')[1]) for c, m, _l, t, desc in rows_w if t.startswith('json-write-param ')}
            reads = {(c, m, desc, t.split(' ')[1]) for c, m, _l, t, desc in rows_w if t.startswith('json-read-param ')}
            passes = [(c, m, desc, *t.split(' ')[1:]) for c, m, _l, t, desc in rows_w if t.startswith('pass ')]
            for _ in range(5):
                for c, m, desc, owner_, name_, d_, k, j in passes:
                    for held_ in (writes, reads):
                        if (owner_, name_, d_, k) in held_:
                            held_.add((c, m, desc, j))
            # a helper that reads JSON into the Class<T> it is given and, in it or its lambdas, writes a value of a type
            # erased to Object (toJson(supplier.get()) of a Supplier<T>): it writes that class too.
            # shortcut: matched by the method's name in its class, not its overload
            unknown = {(c, m.split('$')[1] if m.startswith('lambda$') else m) for c, m, _l, t, desc in rows_w
                       if t.startswith('json-unknown-arg ') and tuple(t.split(' ')[1:5]) in writes}
            saves = {r for r in reads if (r[0], r[1]) in unknown}
            for _ in range(5):
                for c, m, desc, owner_, name_, d_, k, j in passes:
                    if (owner_, name_, d_, k) in saves:
                        saves.add((c, m, desc, j))
            for c, m, _line, t, desc in rows_w:
                if t.startswith(('json-unknown-arg ', 'pass ', 'json-write-param ', 'json-read-param ')):
                    continue  # (what a helper does with its parameters: no value it returns)
                if t.startswith(('json-arg ', 'json-class-arg ')):  # what a call gives such a parameter: written, or read
                    kind_, owner_, name_, d_, i_, t = t.split(' ', 5)
                    if (owner_, name_, d_, i_) not in (writes if kind_ == 'json-arg' else reads):
                        continue
                    if kind_ == 'json-class-arg' and (owner_, name_, d_, i_) in saves:
                        for getter, _prop, hidden in sh.getters(sh.own(sh.held(t))):
                            if not hidden:
                                use(cl.node(c, m, desc), getter)
                    t = ('json-write ' if kind_ == 'json-arg' else 'json-read ') + t
                if t.startswith(('json-read ', 'json-write ')):  # ObjectMapper: it fills, or reads, that object as JSON
                    kind_, t = t.split(' ', 1)
                    if kind_ == 'json-read':
                        for setter in sh.setters(sh.own(sh.held(t)), json=True):
                            use(cl.node(c, m, desc), setter)
                    else:
                        for getter, _prop, hidden in sh.getters(sh.own(sh.held(t))):
                            if not hidden:
                                use(cl.node(c, m, desc), getter)
                    continue
                wrapped[(c, m, desc)].add(t)
                if m.startswith('lambda$') and (own := cl.node(c, m, desc)):  # d -> ResponseEntity.ok(d): its method's
                    wrapped[('node', own)].add(t)
            for (cls, kind, m, desc), names in list(sh.ann.items()):
                file = cl.info[cls][0]
                if not file or '/src/test/' in file:
                    continue
                if 'ConfigurationProperties' in names:
                    for setter in sh.setters([cls] if kind == 'c' else sh.own(sh.sig[(cls, m, desc)].rsplit(')', 1)[1])):
                        use('framework:@ConfigurationProperties', setter, 'entry')
                if made := sorted(names & MADE) if kind == 'c' else []:
                    ctors = [d for d, _ in cl.overloads.get((cls, '<init>'), [])]
                    if len(ctors) > 1:  # Spring takes the marked one, else the one without parameters
                        ctors = [d for d in ctors if 'Autowired' in sh.ann.get((cls, 'm', '<init>', d), ())] or [d for d in ctors if d == '()V']
                    for d in ctors:
                        use('framework:@' + made[0], cl.node(cls, '<init>', d), 'entry')
                if kind != 'm':
                    continue
                routed = {a for a in names if a.endswith('Mapping')}
                for a in names & ENTRY:
                    use('framework:@' + a, cl.node(cls, m, desc), 'entry')
                if routed or 'ExceptionHandler' in names:
                    takes, gives = sh.sig[(cls, m, desc)].rsplit(')', 1)
                    # a handler that returns Map<String, Object> or ResponseEntity<?> returns what it put in them
                    loose = 'Ljava/lang/Object;' in gives or '<*>' in gives or gives == 'Lorg/springframework/http/ResponseEntity;'
                    held = wrapped[(cls, m, desc)] | wrapped[('node', cl.node(cls, m, desc))]
                    out = sh.own(gives) + (sorted(x for t in held for x in sh.own(sh.held(t))) if loose else [])
                    for getter, _prop, hidden in sh.getters(out):
                        if not hidden:
                            use(cl.node(cls, m, desc), getter)
                    body = [t for i, p in enumerate(split_params(takes)) if i not in not_body[(cls, m, desc)] for t in sh.own(p)]
                    for setter in sh.setters(body, json=True) if routed else []:
                        use(cl.node(cls, m, desc), setter)
            for (cls, m), descs in cl.overloads.items():
                made = m == '<init>' and not cl.info[cls][3] and next(  # (not an object our method makes: object : BroadcastReceiver())
                    (t for c in [cls, *cl.ancestors(cls)] for t in cl.supers.get(c, []) if t in ANDROID_MADE), None)
                for desc, _ in descs if made and '/src/test/' not in (cl.info[cls][0] or '/src/test/') else []:
                    use('framework:' + made.rsplit('/', 1)[-1], cl.node(cls, m, desc), 'entry')  # Android makes it itself
                for desc, _ in descs if '/src/test/' not in (cl.info[cls][0] or '/src/test/') and not m.startswith('<') else []:
                    if lib := sh.library_type(cls, m, desc):
                        use('framework:' + lib, cl.node(cls, m, desc), 'entry')
                    elif m == 'main' and desc == '([Ljava/lang/String;)V':
                        use('framework:main', cl.node(cls, m, desc), 'entry')

        # a call to a method our class inherits but does not declare (JpaRepository.save, Enum.ordinal):
        # the compiler names our class as the owner, so the node is ours, declared in a library
        for src, dst, *_ in list(edges):
            if dst not in nodes:
                nodes[dst] = ('inherited', dst.split('#', 1)[0], None, None)

        # 2. backend and mock-112 routes: class prefix + method path, verb, header condition
        ann = collections.defaultdict(lambda: collections.defaultdict(list))
        uuids = set()  # (class, method, descriptor, path variable name)
        owner = {}  # class -> the module's classes
        for prefix, cl in ((be, be_cls), (mo, mo_cls)):
            for cls, m, a, key, val, m_desc in tsv(prefix + '.routes.tsv'):
                owner[cls] = cl
                if a in ('Param', 'NotBody', 'Name', 'AnnotatedBy'):
                    continue
                if a == 'PathVariable':
                    if val == 'UUID':
                        uuids.add((cls, m, m_desc, key))
                    continue
                ann[(cls, m, m_desc)][(a, key)].append(val)
        mock_routes = set()  # mock-112's: backend code that writes their address requests them
        routes = []  # (route id, verb, path, header condition, path with {UUID} slots)
        for (cls, m, m_desc), kv in ann.items():
            if not m or '/src/test/' in (owner[cls].info[cls][0] or ''):  # a test's own controller is no API of the app
                continue
            prefixes = [v for (a, k), vs in ann.get((cls, '', ''), {}).items() if k in ('value', 'path') for v in vs] or ['']
            for (a, k), vs in kv.items():
                if k not in ('value', 'path'):
                    continue
                verb = a.replace('Mapping', '').upper()
                verbs = [verb] if verb in VERBS else (kv.get((a, 'method')) or sorted(VERBS))
                hdr = (kv.get((a, 'headers')) or [''])[0].replace(' ', '')
                for pre in prefixes:
                    for v in vs:
                        typed = re.sub(r'\{(\w+)[^/}]*\}', lambda x: '{UUID}' if (cls, m, m_desc, x[1]) in uuids else '{}', pre + v).rstrip('/')
                        for vb in verbs:
                            rid = f'route:{vb} {norm(pre + v)}' + (f' [{hdr}]' if hdr else '')
                            routes.append((rid, vb, norm(pre + v), hdr, typed))
                            nodes[rid] = ('route', None, None, None)
                            if owner[cls] is mo_cls:
                                mock_routes.add(rid)
                            if owner[cls].node(cls, m, m_desc):
                                edges.add((rid, owner[cls].node(cls, m, m_desc), 'handles', None, 'certain', typed))

        def serve(src, vb, typed, channel, line, test=False):
            hits = {}  # route id -> reached only through a guess
            for p in map(norm, expand(typed)):
                matches = [r for r in routes if (vb == r[1] or vb == '?') and path_match(r[2], p) and header_ok(r[3], channel)]
                for r in matches:
                    if not any(q[1] == r[1] and shadows(q[2], r[2], p) for q in matches):
                        # a run-time "{}" in the call that meets a literal route segment (/incidents/{} vs
                        # /incidents/events) matches only if the value happens to be that word: keep it as a guess
                        guess = any(a not in ('{}', '**') and b == '{}' for a, b in zip(r[2].split('/'), p.split('/')))
                        if guess and any(q[1] == r[1] and uuid_only(q[4], r[2], p) for q in matches):
                            continue
                        hits[r[0]] = hits.get(r[0], True) and guess
            for rid, guess in hits.items():
                edges.add((src, rid, 'requests', line, 'guess' if guess else 'certain', typed))
            if not hits and not test:  # a test also requests routes that must not be there
                edges.add((src, f'route:{vb} {norm(typed)}', 'requests', line, 'certain', typed))

        # a backend or mock-112 test that requests a route. shortcut: its headers are not read, so it reaches the route of
        # every channel
        for prefix, cl in ((be, be_cls), (mo, mo_cls)):
            made = collections.defaultdict(set)  # a test's request class -> the verbs its constructors give the library's
            for r in tsv(prefix + '.strings.tsv'):
                if r[4] in VERBS and r[1] == '<init>' and r[5] == '<init>' and MOCK_REQUEST in cl.library_supers(r[0]):
                    made[r[0]].add(r[4])
            for c, m, line, name, p, m_desc in tsv(prefix + '.requests.tsv'):
                vb = {'multipart': 'POST'}.get(name, name.upper())
                if name.startswith('new '):  # new Deferred(ctx, "/api/x"): the verb its class gives, when it is one
                    vb = next(iter(made[name[4:]])) if len(made.get(name[4:], ())) == 1 else None
                if vb in VERBS and cl.node(c, m, m_desc):
                    serve(cl.node(c, m, m_desc), vb, p, None, line_or_none(line), test=True)
                    # mock-112's page is a static file, served under /mock-112/ without a route
                    page = 'mock-112/src/main/resources/static/' + p.split('?', 1)[0].rsplit('/', 1)[-1]
                    if prefix == mo and vb == 'GET' and p.startswith('/mock-112/') and page.endswith('.js') and os.path.exists(os.path.join(repo, page)):
                        edges.add((cl.node(c, m, m_desc), page, 'requests', line_or_none(line), 'certain', p))

        # 3. android: strings in a method that start like a backend route ("/api/", "/tiles/");
        #    verb from "GET"/"POST" strings in the same method,
        #    or, for a path-building method without a verb, from the methods that call it
        starts = tuple({'/' + r[2].split('/')[1] + '/' for r in routes if r[2].split('/')[1] not in ('', '{}')})
        strings = collections.defaultdict(list)
        for r in tsv(an + '.strings.tsv'):
            strings[(r[0], r[1], r[6])].append((r[4], int(r[2]), re.sub(r'\$default$', '', r[5])))
        callers = collections.defaultdict(set)  # callee node -> the methods that call it
        for c, m, _line, _kind, owner, name, desc, m_desc in tsv(an + '.calls.tsv'):
            callers[an_cls.node(owner, name, desc)].add((c, m, m_desc))
        an_compared = []
        for (c, m, m_desc), ss in list(strings.items()):
            src = an_cls.node(c, m, m_desc)
            paths = [(s, line) for s, line, nxt in ss if s.startswith(starts) and nxt not in COMPARE]
            # a test's route strings are stubs and assertions, not requests: tests reach routes by calling the client
            if src and '/src/test/' not in src:  # endpoint == "/api/search-paths": names the address (3b below)
                an_compared += [(src, s, line, nxt, {v for v, ln, _ in ss if v in VERBS and ln == line})  # (method == "POST"
                                for s, line, nxt in ss if s.startswith(starts) and nxt in COMPARE]  # on its line: that verb)
            if not src or not paths or '/src/test/' in src:
                continue
            verbs = {s for s, _, _ in ss if s in VERBS}
            if not verbs:
                verbs = {s for k in callers[src] for s, _, _ in strings.get(k, []) if s in VERBS}
            for p, line in paths:
                for vb in verbs or {'?'}:
                    # shortcut: every Android request is assumed to go through SuriMapApiClient (X-Client-Channel: APP)
                    serve(src, vb, p.split('?', 1)[0], 'APP', line)

        # 3b. backend code that writes down the address of its own route (builds a URL for a client, sets a security
        #     rule, compares a path): "names-address". A string without a verb ("POST /api/...") names every verb of the path
        # "{String}/mock-112/incidents": a base URL known only at run time, then the path
        address = lambda s: re.sub(r'^(?:(?:GET|POST|PUT|PATCH|DELETE)\s+)?(?:https?://[^/]+|\{[^}/]*\}(?=/))?', '', s)

        def named(s, nxt=None, sending=False):
            vb = s.split(None, 1)[0] if s.split(None, 1)[0] in VERBS else None
            return [r for r in by_path(address(s).split('?', 1)[0], nxt == 'startsWith' or sending) if vb in (None, r[1])]

        def by_path(p, prefix=False):
            # (prefix: p.startsWith("/mock-112/incidents/") is every route under it, not the page; and so is a "/x/" in a
            # method that sends HTTP: the start of an address it joins, u + id)
            if p.endswith('/') and not prefix and (page := [r for r in routes if r[2] == p.rstrip('/')]):
                return page  # "/mock-112/": the page at that path (Spring serves it with or without the last slash)
            if p.endswith(('/', '/**')):  # a prefix: "/mock-upload/", "/tiles/fonts/"
                pre = p[:-2] if p.endswith('**') else p
                hits = [r for r in routes if r[2].startswith(pre) or path_match(r[2], pre + 'x')]
                if len([x for x in pre.split('/') if x]) <= 1 and len({r[2] for r in hits}) > 1:
                    return []  # "/api/**" covers every route: no one route is named
                return hits
            q = norm(p)
            hits = [r for r in routes if path_match(r[2], q)]
            # a value where a route has a literal word names that route only if no route takes a value there
            exact = [r for r in hits if not any(a != '{}' and b == '{}' for a, b in zip(r[2].split('/'), q.split('/')))] or hits
            # and a literal word names the route that has that word, not the one that takes a value there (as Spring)
            return [r for r in exact if not any(shadows(o[2], r[2], q) for o in exact)]
        paths = {r[2] for r in routes}  # "/mock-112": a route's whole path, though not followed by a slash
        for (cls, m, desc), sqls in shapes[an_cls].queries.items():  # Room @Query SQL: '/api/...' paths
            src = an_cls.node(cls, m, desc)
            if not src or '/src/test/' in src:
                continue
            for q in sqls:
                text = re.sub(r"('[^']*')|--[^\n]*|/\*.*?\*/", lambda m_: m_[1] or '\n' * m_[0].count('\n'), q, flags=re.S)
                for ln in text.split('\n'):
                    on_line = {v for v in re.findall(r"'([A-Z]+)'", ln) if v in VERBS}
                    for s in re.findall(r"'(/[^']*)'", ln):
                        p = s[:-1] if s.endswith('/%') else s.replace('%', '{}')
                        if p.startswith(starts) or p in paths:
                            an_compared.append((src, p, -1, 'startsWith' if s.endswith('/%') else None, on_line))
        for src, s, line, nxt, on_line in an_compared:
            for r in (r for r in named(s, nxt) if not on_line or r[1] in on_line):
                edges.add((src, r[0], 'names-address', line_or_none(line), 'certain', s))
        # the address of the module's own route is named; another module's (mock-112 <-> backend) is requested with
        # the verb of the HTTP call in the same method; a method that makes no HTTP call names it
        for prefix, cl in ((be, be_cls), (mo, mo_cls)):
            sends = collections.defaultdict(set)  # (class, method, descriptor) -> verbs of the HTTP calls it makes
            client, built, helpers = set(), collections.Counter(), collections.defaultdict(set)  # methods that use an HTTP
            # client; that build a java.net.http request (how often); the methods of its class it hands a URL
            for c, m, _line, _kind, owner, name, desc, m_desc in tsv(prefix + '.calls.tsv'):
                if vb := http_verb(owner, name):
                    sends[(c, m, m_desc)].add(vb)
                if owner.startswith(HTTP_CLIENTS):
                    client.add((c, m, m_desc))
                if owner == 'java/net/http/HttpRequest$Builder' and name in ('build', 'method', *VERBS):
                    built[(c, m, m_desc, name if name in ('build', 'method') else 'verb')] += 1
                if owner == c and re.search(r'Ljava/lang/String;|Ljava/net/URI;', desc.split(')')[0]):
                    helpers[(c, m, m_desc)].add((owner, name, desc))
            for c, m, _line, op, owner, name, _t, m_desc in tsv(prefix + '.fields.tsv'):
                # exchange(url, HttpMethod.POST, ...): the verb of a call; read alone it sends nothing
                if op == 'get' and owner == 'org/springframework/http/HttpMethod' and name in VERBS and (c, m, m_desc) in client:
                    sends[(c, m, m_desc)].add(name)
            strings = tsv(prefix + '.strings.tsv')
            for c, m, m_desc, name in list(built):  # method("PATCH", body) as written; a build() without one sends GET
                if name == 'method':
                    sends[(c, m, m_desc)] |= {s for c2, m2, _l, _o, s, _n, d2 in strings if (c2, m2, d2) == (c, m, m_desc) and s in VERBS}
                elif name == 'build' and built[(c, m, m_desc, 'build')] > built[(c, m, m_desc, 'method')] + built[(c, m, m_desc, 'verb')]:
                    sends[(c, m, m_desc)].add('GET')
            for key in [k for k in helpers if not sends[k]]:  # a URL handed to a helper of this module that sends it
                sends[key] = {vb for h in helpers[key] for vb in sends.get(h, ())}
            for c, m, line, _order, s, nxt, m_desc in strings:
                src = (m == '<clinit>' and clinit_value(prefix, c, int(line))) or cl.node(c, m, m_desc)
                if src and '/src/test/' not in src and (address(s).startswith(starts) or address(s) in paths):
                    for r in named(s, nxt, bool(sends[(c, m, m_desc)])):
                        if (r[0] in mock_routes) == (cl is mo_cls):
                            edges.add((src, r[0], 'names-address', line_or_none(line), 'certain', s))
                        elif not sends[(c, m, m_desc)]:  # a URL it hands on (in a response, to a client): it names it
                            edges.add((src, r[0], 'names-address', line_or_none(line), 'certain', s))
                        elif r[1] in sends[(c, m, m_desc)]:
                            edges.add((src, r[0], 'requests', line_or_none(line), 'certain', s))

        # 4. frontend
        fe_node = lambda f, fn: 'frontend/' + f + (f'#{fn}' if fn else '')  # top-level code (a test file) is the file
        for r in csv.reader(fe.splitlines(), delimiter='\t', quoting=csv.QUOTE_NONE):
            if r[0] == 'fn':
                nodes[fe_node(r[1], r[2])] = ('function', 'frontend/' + r[1], int(r[3]), int(r[4]))
            elif r[0] == 'call':
                src, dst = fe_node(r[1], r[2]), fe_node(r[4], r[5])
                nodes.setdefault(src, ('function', 'frontend/' + r[1], None, None))
                if src != dst:
                    edges.add((src, dst, 'call', int(r[3]) if r[3] else None, 'certain', None))
            elif r[0] == 'value':
                nodes[fe_node(r[1], r[2])] = ('value', 'frontend/' + r[1], int(r[3]), int(r[3]))
            elif r[0] == 'reads':
                src = fe_node(r[1], r[2])
                nodes.setdefault(src, ('function', 'frontend/' + r[1], None, None))
                edges.add((src, fe_node(r[4], r[5]), 'reads', int(r[3]), 'certain', None))
            elif r[0] == 'route':
                src = fe_node(r[1], r[5])
                nodes.setdefault(src, ('function', 'frontend/' + r[1], None, None))
                serve(src, r[3], r[4].split('?', 1)[0], 'WEB', int(r[2]))

        # 4b. mock-112's page: api('GET', `/mock-112/incidents/${id}`) and fetch(BASE + '/mock-112/photos', { method: 'POST' })
        # shortcut: the page is one node (its file) and only these two shapes are read; a call of another shape is printed
        # as unread, read it when one appears
        static = os.path.join(repo, 'mock-112/src/main/resources/static')
        for f in sorted(os.listdir(static)) if os.path.isdir(static) else []:
            if not f.endswith('.js'):
                continue
            src = os.path.relpath(os.path.join(static, f), repo)
            text = open(os.path.join(static, f), encoding='utf-8').read()
            nodes[src] = ('function', src, 1, text.count('\n') + 1)
            shapes = (r"\bapi\(\s*'([A-Z]+)'\s*,\s*(['`])([^'`]*)\2", r"\bfetch\(\s*BASE\s*\+\s*()(['`])([^'`]*)\2")
            read_at = set()
            for shape in shapes:
                for x in re.finditer(shape, text):
                    vb = x[1] or (re.search(r"method:\s*'([A-Z]+)'", text[x.end():closing(text, x.end() - len(x[0]) + x[0].index('('))])
                                  or [None, 'GET'])[1]
                    path = re.sub(r'\$\{([^}]*)\}', r'{\1}', x[3]).split('?', 1)[0]
                    serve(src, vb, path, 'WEB', text.count('\n', 0, x.start()) + 1)
                    read_at.add(x.start())
            for x in re.finditer(r'(?<!function )\b(?:api|fetch)\(', text):
                if x.start() not in read_at and not re.match(r'fetch\(\s*BASE\s*\+\s*path\b', text[x.start():]):
                    print(f'warning: {src}:{text.count(chr(10), 0, x.start()) + 1}: a request the map cannot read', file=sys.stderr)

    # a library method called on a value that is an object of ours (MIGRATION_3_4.migrate(db), the value read on the same
    # line, itself or by its getter): that object's own method runs
    reads_at = collections.defaultdict(set)  # (code, line) -> values it reads there
    for s, d, k, line, _c, _p in edges:
        if k == 'reads' and nodes.get(d, ('',))[0] == 'value':
            reads_at[(s, line)].add(d)
    getter_of = collections.defaultdict(set)  # a getter with no parameters -> the values it reads
    for (s, _line), vs in reads_at.items():
        if s.split('#')[-1].rsplit('.', 1)[-1].startswith('get') and s.endswith('()'):
            getter_of[s] |= vs
    calls_at = collections.defaultdict(set)
    makes = collections.defaultdict(set)  # a value -> the classes it makes
    for s, d, k, line, _c, _p in edges:
        if k == 'call':
            calls_at[(s, line)].add(d)
            if d in made_by and nodes.get(s, ('',))[0] == 'value':
                makes[s].add(made_by[d])
    for cl, src, line, owner, name, desc in library_calls:
        values = reads_at[(src, line)] | {v for g in calls_at[(src, line)] for v in getter_of[g]}
        for c, cls in {x for v in values for x in makes[v]}:  # the class must extend the library type and declare the method
            if owner in c.library_supers(cls) and any(d == desc for d, _ in c.overloads.get((cls, name), [])):
                edges.add((src, c.node(cls, name, desc), 'call', line, 'certain', None))

    # 5. requests to an address the code gets only while it runs (from a config file, a server's answer), written by hand
    names = collections.defaultdict(set)  # an id, or an id without parameter types -> ids
    for n in nodes:
        names[n].add(n)
        names[base(n)].add(n)
    for src, dst, why in runtime_url_requests(repo):
        edges |= {(s, d, 'requests', None, 'certain', '직접 적음: ' + why)
                  for s in names[src] for d in names[dst]}

    out = db + '.tmp'
    if os.path.exists(out):
        os.remove(out)
    con = sqlite3.connect(out)
    con.executescript('''
      create table meta(key text primary key, value text);
      create table nodes(id text primary key, kind text, file text, line int, end_line int);
      create table edges(src text, dst text, kind text, line int, certainty text, path text);
      create index edges_src on edges(src); create index edges_dst on edges(dst);''')
    con.executemany('insert into meta values (?, ?)', [('commit', head), ('repo', repo), ('dirty', json.dumps(dirty))])
    con.executemany('insert into nodes values (?, ?, ?, ?, ?)', [(k, *v) for k, v in nodes.items()])
    con.executemany('insert into edges values (?, ?, ?, ?, ?, ?)', sorted(edges, key=lambda e: tuple(map(str, e))))
    con.commit()
    con.close()
    os.replace(out, db)
    kinds = collections.Counter(e[2] for e in edges)
    unserved = sum(1 for e in edges if e[2] == 'requests' and e[1] not in nodes)
    guesses = sum(1 for e in edges if e[4] == 'guess')
    print(f'nodes {len(nodes)}, edges {dict(kinds)} (guesses {guesses}), client calls no route serves {unserved}, commit {head[:8]}')


def expand(typed):
    """a slot whose type is a union of string literals stands for each value:
    /x/{'segments'|'changes'}/q -> /x/segments/q, /x/changes/q"""
    m = re.search(r"\{('[^'/{}]*'(?:\|'[^'/{}]*')*)\}", typed)
    if not m:
        return [typed]
    return [x for v in re.findall(r"'([^']*)'", m.group(1)) for x in expand(typed[:m.start()] + v + typed[m.end():])]


def read_lines(repo, f, cache):
    if f not in cache:
        with open(os.path.join(repo, f), encoding='utf-8') as fh:
            cache[f] = fh.read().split('\n')
    return cache[f]


def source_lines(repo, node, nodes, cache):
    """the source lines of a method node's statements (the lines above may be another method's)"""
    _kind, f, lo, hi = nodes.get(node, (None, None, None, None))
    return '\n'.join(read_lines(repo, f, cache)[lo - 1:hi]) if f and lo else ''


def literals(sql):
    """the names written as text in SQL ('OPEN'), leaving out its comments (a '--' in a string is no comment)"""
    text = re.sub(r"('[^']*')|--[^\n]*|/\*.*?\*/", lambda m: m[1] or ' ', sql, flags=re.S)
    return set(re.findall(r"'([A-Z][A-Z0-9_]*)'", text))


def folded_reads(s, text, values_of):
    """the value nodes a string the compiler folded names on its source line: "${A.X.name}|${A.Y.name}" became X|Y"""
    return {values_of[w][e] for w in set(re.findall(r'[A-Za-z_]\w*', s)) if w in values_of
            for e in folded_values(text, w, set(values_of[w]))}


def folded_values(text, name, enums):
    """the enums whose value `name` this source line names (Enum.NAME), leaving out a // comment"""
    text = re.sub(r'(?<![:"])//.*$', '', text)
    text = re.sub(r'"((?:\\.|[^"\\])*)"', lambda m: ' '.join(re.findall(r'\$\{[^}]*\}', m[1])), text)  # in quotes: templates
    return {e for e in enums if re.search(r'\b' + re.escape(e) + r'\.' + re.escape(name) + r'\b', text)}


def path_match(route, call):
    if route.endswith('/**'):
        return call.startswith(route[:-2])
    r, c = route.split('/'), call.split('/')
    return len(r) == len(c) and all(a == b or a == '{}' or b == '{}' for a, b in zip(r, c))


def shadows(q, r, call):
    """Spring serves the call by route q, not r: they differ only where q has the call's own word and r has {}"""
    return q != r and all(a == b or (b == '{}' and a == c) for a, b, c in zip(q.split('/'), r.split('/'), call.split('/')))


def uuid_only(q, r, call):
    """route q surely serves the call, and takes a UUID where r has a literal word: the call's value is an id, never that word"""
    slots = list(zip(q.split('/'), r.split('/'), call.split('/')))
    return (all(a == c or a in ('{}', '{UUID}') for a, _, c in slots)
            and any(a == '{UUID}' and b != '{}' and c == '{}' for a, b, c in slots))


def header_ok(cond, channel):
    if not cond or channel is None:
        return True
    name, op, val = re.match(r'([\w-]+)(!?=)(.*)', cond).groups()
    return (channel == val) == (op == '=')


def is_current(db, repo):
    if not os.path.exists(db):
        return False
    con = sqlite3.connect(db)
    meta = meta_of(con)
    return bool(meta.get('commit')) and meta.get('repo') == repo and stale(con)[1] is None


def default_ts(repo):
    """the repo's TypeScript, or the main worktree's when this worktree has no node_modules (a fresh git worktree)"""
    # shortcut: library types still come from the worktree's own node_modules, so without it calls typed by a library
    # (zustand store members, React props) are missing: 7 of 21,176 nodes in a test. Run npm ci there to get them.
    own = os.path.join(repo, 'frontend/node_modules/typescript')
    if os.path.isdir(own):
        return own
    first = subprocess.run(['git', '-C', repo, 'worktree', 'list', '--porcelain'], capture_output=True, text=True).stdout
    return os.path.join(first.split('\n', 1)[0].removeprefix('worktree '), 'frontend/node_modules/typescript')


if __name__ == '__main__':
    args = sys.argv[1:]
    ts_pkg = None
    if '--ts' in args:
        i = args.index('--ts')
        ts_pkg = args[i + 1]
        del args[i:i + 2]
    if len(args) > 2:
        sys.exit('usage: build.py [<suri-map repo> [<db path>]] [--ts <typescript package>]')
    repo = os.path.abspath(args[0] if args else os.path.join(HERE, '../..'))
    db = os.path.abspath(args[1] if len(args) > 1 else os.path.join(HERE, 'map-index.db'))
    with open(db + '.lock', 'w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if is_current(db, repo):
            print('지도가 최신이다: 지도를 만든 뒤 바뀐 코드가 없다')
        else:
            build(repo, db, ts_pkg or default_ts(repo))

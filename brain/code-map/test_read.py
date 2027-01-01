# Self-check for read.py on a tiny made-up map. Usage: python3 -I test_read.py
import contextlib, io, os, sqlite3, sys, tempfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import read

with tempfile.TemporaryDirectory() as brain:
    wiki = os.path.join(brain, 'wiki')  # read.py finds the wiki beside the map's folder
    os.makedirs(os.path.join(brain, 'code-map'))
    db = os.path.join(brain, 'code-map', 'map-index.db')
    con = sqlite3.connect(db)
    con.executescript('create table meta(key, value); create table nodes(id, kind, file, line, end_line);'
                      'create table edges(src, dst, kind, line, certainty, path);')
    M, S, C = 'be/Mapper.java#Mapper.del', 'be/Service.java#Service.del', 'be/Ctrl.java#Ctrl.del'
    R, G, A, W = 'route:DELETE /x/{}', 'route:GET /x/events', 'an/Repo.kt#Repo.del', 'an/Screen.kt#Screen.show'
    for n in (M, S, C, A, W, 'be/Other.java#AppService.del'):
        con.execute('insert into nodes values (?, ?, ?, ?, ?)', (n, 'method', n.split('#')[0], 1, 1))
    con.executemany('insert into nodes values (?, ?, null, null, null)', [(R, 'route'), (G, 'route')])
    con.executemany('insert into edges values (?, ?, ?, null, ?, null)', [
        (S, M, 'call', 'certain'), (C, S, 'call', 'certain'), (R, C, 'handles', 'certain'),
        (A, R, 'requests', 'certain'), (W, A, 'call', 'certain'), (W, G, 'requests', 'guess')])
    con.commit()
    os.makedirs(os.path.join(wiki, 'domains'))
    with open(os.path.join(wiki, 'domains', '마커.md'), 'w', encoding='utf-8') as f:
        f.write('# 마커\n\n삭제 정책\n\n## 코드\n\n- [코드:: `be/Service.java#Service`] 삭제 규칙\n')

    def run(*args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            read.main(['--db', db, *args])
        return out.getvalue()

    out = run('impact', 'Mapper.del')
    assert '1  be/Service.java\n' in out and '2  be/Ctrl.java\n' in out, out   # callers by hop
    assert 'API 건넘: DELETE /x/{}' in out and '3  an/Repo.kt\n' in out, out  # a route adds no hop
    assert '4  an/Screen.kt\n' in out, out          # reached certainly through Repo, so no "guess"
    assert 'domains/마커.md' in out, out              # a class link covers its methods
    assert 'domains/마커.md' in run('wiki-pages', 'Service.del')  # code -> the wiki pages that point at it
    c = run('callers', 'Ctrl.del')
    assert 'API 경로 DELETE /x/{}를 지나:\n  an/Repo.kt#Repo.del  requests' in c, c  # the route is crossed to its clients
    g = run('callers', G)
    assert 'requests  guess' in g, g
    con.execute("insert into nodes values ('be/Job.java#Job.run()', 'method', 'be/Job.java', 1, 1)")
    con.execute("insert into edges values ('framework:@Scheduled', 'be/Job.java#Job.run()', 'entry', null, 'certain', null)")
    con.commit()
    assert run('callers', 'Job.run') == '프레임워크가 부름: @Scheduled\n', run('callers', 'Job.run')
    out = run('impact', 'Job.run')
    assert '프레임워크가 부름: @Scheduled' in out and '부르는 곳 없음' not in out and '총' not in out, out
    # a helper the framework reaches through a method of the same file: the reader sees that it runs, and through what
    con.execute("insert into nodes values ('be/Job.java#Job.help()', 'method', 'be/Job.java', 2, 2)")
    con.execute("insert into edges values ('be/Job.java#Job.run()', 'be/Job.java#Job.help()', 'call', 2, 'certain', null)")
    con.commit()
    out = run('impact', 'Job.help')
    assert '프레임워크가 부르는 코드를 거쳐 실행됨: @Scheduled' in out and '부르는 곳 없음' not in out, out
    # two overloads with no caller: each is a node being changed, not a use in the same file
    for d in ('run(int)', 'run(long)'):
        con.execute("insert into nodes values (?, 'method', 'be/Over.java', 1, 1)", ('be/Over.java#Over.' + d,))
    con.commit()
    out = run('impact', 'Over.run')
    assert '같은 파일 안의' not in out and '부르는 곳 없음' in out, out
    assert read.resolve(con, 'Service.del') == [S]   # tail at a name boundary; AppService.del does not count
    P = 'fe/Page.tsx#Page'
    con.execute('insert into nodes values (?, ?, ?, 1, 1)', (P, 'function', 'fe/Page.tsx'))
    con.executemany('insert into edges values (?, ?, ?, null, ?, null)', [(P, M, 'call', 'guess'), (P, W, 'call', 'certain')])
    con.commit()
    out = run('impact', 'Mapper.del', '--list')
    assert '5  fe/Page.tsx\n' in out, out  # a short guessed path loses to a longer certain one: the hop is the certain one
    con.executemany('insert into nodes values (?, ?, ?, 1, 1)', [
        ('be/Conn.java#Conn.send(String)', 'method', 'be/Conn.java'), ('be/Conn.java#Conn.send(Event,int)', 'method', 'be/Conn.java')])
    assert read.resolve(con, 'Conn.send') == ['be/Conn.java#Conn.send(Event,int)', 'be/Conn.java#Conn.send(String)']  # every overload
    assert read.resolve(con, 'Conn.send(String)') == ['be/Conn.java#Conn.send(String)']
    # --hops N cuts the routes, the framework entries and the wiki pages too, not only the files
    out = run('impact', 'Mapper.del', '--hops', '1')
    assert 'API 건넘' not in out, out
    # the framework that calls a 1-hop caller is in 1 hop; a file only farther than N hops is not "used in this file only"
    out = run('impact', 'Job.help', '--hops', '1')
    assert '@Scheduled' in out, out
    con.executemany('insert into nodes values (?, ?, ?, 1, 1)', [('be/Pair.java#Pair.a()', 'method', 'be/Pair.java'),
        ('be/Pair.java#Pair.b()', 'method', 'be/Pair.java'), ('be/Far.java#Far.c()', 'method', 'be/Far.java')])
    con.executemany('insert into edges values (?, ?, ?, null, ?, null)', [
        ('be/Pair.java#Pair.b()', 'be/Pair.java#Pair.a()', 'call', 'certain'), ('be/Far.java#Far.c()', 'be/Pair.java#Pair.b()', 'call', 'certain')])
    con.commit()
    out = run('impact', 'Pair.a', '--hops', '1')
    assert '1 hop 안에 다른 파일 없음' in out and '더 멀리 1개 파일' in out and '에서만 쓰임' not in out, out
    # show-code: a constructor from its signature, a value over all its lines, no line for code the compiler made
    con.execute("insert into meta values ('repo', ?)", (brain,))
    os.makedirs(os.path.join(brain, 'be'), exist_ok=True)
    with open(os.path.join(brain, 'be', 'Two.java'), 'w') as f:
        f.write('class Two {\n  static final java.util.List<String> NAMES = java.util.List.of(\n      "a",\n      "b");\n'
                '  private final int x;\n  Two(\n      int x) {\n    this.x = x;\n  }\n}\n')
    con.executemany('insert into nodes values (?, ?, ?, ?, ?)', [
        ('be/Two.java#Two.NAMES', 'value', 'be/Two.java', 3, 3), ('be/Two.java#Two.<init>(int)', 'method', 'be/Two.java', 8, 8),
        ('be/Two.java#Two.INSTANCE', 'value', 'be/Two.java', -1, -1)])
    con.commit()
    out = run('show-code', 'Two.NAMES')
    assert out.startswith('be/Two.java:2-4') and 'NAMES' in out and '"b");' in out, out
    out = run('show-code', 'Two.<init>(int)')
    assert out.startswith('be/Two.java:6-9'), out
    # a Java value whose first line ends at "=" (the compiler gives the line of new), a Kotlin text value whose name is
    # far above the line the compiler gives, a Kotlin secondary constructor (not the whole class)
    with open(os.path.join(brain, 'be', 'Geo.java'), 'w') as f:
        f.write('class Geo {\n  static final Object FACTORY =\n      new Object(\n          );\n  int y;\n}\n')
    with open(os.path.join(brain, 'be', 'Svc.java'), 'w') as f:  # a body that calls or reads the same name
        f.write('class Svc {\n  public int run() {\n    return mapper.run();\n  }\n  int version() {\n    return version;\n  }\n'
                '  @Override\n  public java.util.List<Row>\n      wrapped(String a) {\n    return List.of();\n  }\n'
                '  Row need(String id) {\n    Row record = rows.get(id);\n    return record;\n  }\n'
                '  int again(int x) {\n    return again(x - 1);\n  }\n}\n')  # (a variable named record; a call of itself)
    with open(os.path.join(brain, 'be', 'Shapes.kt'), 'w') as f:  # accessors the compiler puts on the class or file line
        f.write('package a\n\nprivate val sessionLock = Any()\nclass Holder2 {\n    companion object {\n        private val SECRET_NAMES =\n'
                '            listOf(1)\n    }\n}\nfun parse(s: String): Int {\n    if (s.startsWith("[")) return 1\n    return 0\n}\nfun other() = 2\n'
                'private val LongSaver =\n    listSaver<A, Any>(\n' + '        // a comment line\n' * 20 + '        restore = { it },\n    )\n@RunWith(X::class)\nclass Holder3 {\n    companion object {\n        val ID = 1\n    }\n}\n'
                'interface Tok {\n    fun drop() {}\n}\nobject NoTok : Tok {\n}\n'
                'data class Point(\n    val pointId: String,\n    val at: Long = 0\n)\nclass WithComp {\n    fun a() = 1\n    companion object {\n        val Z = 1\n    }\n}\n'
                'fun body(h: String): String =\n    """\n' + '    "k": 1,\n' * 20 + '    "h": "$h"\n    """.trimIndent()\n'
                'fun next() =\n    """\n    x\n    """\n')
    with open(os.path.join(brain, 'be', 'Shapes2.kt'), 'w') as f:  # chained getters, nested companions, templates
        f.write('class Big {\n    val layer: String? =\n        focused\n            ?.takeIf { it.isNotEmpty() }\n            ?.let { it }\n    val show: Boolean =\n        a &&\n            b\n    var open by mutableStateOf(false)\n        private set\n    class Inner(val x: Int) {\n        companion object {\n            val Q = 1\n        }\n    }\n    private companion object {\n        val R = 2\n    }\n}\nenum class Kind(val label: String) {\n    A("a"),\n    B("b");\n}\nfun path(id: String): String {\n    return "/a/${id.replace("x", "y")}/b"\n}\nfun after() = 1\nclass Row(\n    @PrimaryKey val draftId: String,\n    val incidentId: String,\n)\nfun query(pairs: List<String>): String {\n    return "/a?${pairs.joinToString("&") { p ->\n        "${p}=1"\n    }}"\n}\nfun after2() = 2\n' + 'class Deep(\n    val a: Int,\n) {\n    fun field(name: String): String? {\n        val p = Regex(""""$name":"([^"]+)"""")\n        return p.find("")?.value\n    }\n    companion object {\n        val M = listOf(\n            mapOf(1 to 2),\n        )\n        val N = 3\n    }\n}\n' + '@Database(\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n    x = 1,\n)\nabstract class Db {\n}\n')
    with open(os.path.join(brain, 'be', 'Anno.java'), 'w') as f:  # multi-line annotations, a record's last component
        f.write('class Anno {\n  @Test\n  @WithMock(\n      id = "a")\n  void run() {\n    go();\n  }\n  record Hist(\n      String id,\n      Instant changedAt\n  ) {}\n  private java.util.Map<String, String> m = new java.util.HashMap<>();\n  Anno(int a) {\n    this(a, 1);\n  }\n  Anno(int a, int b) {\n    go();\n  }\n}\n' + '@Getter\n@NoArgsConstructor\nclass Dto {\n  private int a;\n}\nclass Fix {\n  static final Fixture LOW =\n      new Fixture(\n          Reason.LOW,\n          1);\n}\n' + 'class Dis {\n  @Test @Disabled\n  @Override // why\n  void skip() {\n    go();\n  }\n}\n')
    with open(os.path.join(brain, 'be', 'Rec.java'), 'w') as f:  # a record's accessor: the compiler gives the annotation line
        f.write('@Deprecated\npublic record Rec(\n    String id,\n    int n) {\n  void loc() {\n    record P(int a) {}\n    use(new P(1));\n  }\n}\n')
    with open(os.path.join(brain, 'be', 'Outer.java'), 'w') as f:  # Lombok's constructor: the class line, its type in a field above
        f.write('class Outer {\n  Inner inner;\n' + '  int n;\n' * 20 + '  @Data\n  static class Inner {\n    int a;\n  }\n}\n')
    with open(os.path.join(brain, 'be', 'Outer2.java'), 'w') as f:  # the same, the field close above, the line on an annotation
        f.write('class Outer2 {\n  @Valid private Inner inner;\n' + '  int n;\n' * 12 + '  @Getter\n  @NoArgsConstructor\n  @AllArgsConstructor\n  static class Inner {\n    int a;\n  }\n}\n')
    with open(os.path.join(brain, 'be', 'Fielded.java'), 'w') as f:  # javac puts field initializers in the constructor
        f.write('class Fielded {\n  private final int a = 1;\n  private int b;\n\n  Fielded(int b) {\n    this.b = b;\n  }\n\n  void x() {}\n}\n')  # a type wrapped above the name
    with open(os.path.join(brain, 'be', 'Loader.kt'), 'w') as f:  # the compiler gives the annotation's line
        f.write('@RunWith(X::class)\nclass Loader {\n    fun go() = 1\n}\nenum class Speed(val n: Int) {\n    X1(1),\n    X4(4),\n}\nprivate val Thing.label: String\n    get() = "x"\n'
                'class LoaderTest {\n    @Test\n    fun `does not alert`() {\n        go()\n    }\n}\n'
                'private val StateSaver =\n    listSaver<A, Any>(\n        save = { state ->\n            listOf(state)\n        },\n    )\n'
                'class Other {\n    private val baseUrl: String = "a"\n}\nclass Client(\n    private val baseUrl: String = "b",\n) {\n}\n'
                'class Eng {\n    val displayMs: Long =\n        compute(\n            1)\n    val WEB_TOKENS =\n        listOf(1)\n}\n')
    with open(os.path.join(brain, 'be', 'Kind.java'), 'w') as f:  # enum constants end at "," or ";", not at the last one
        f.write('enum Kind {\n  A("a",\n      1),\n  B("b", 2);\n  Kind(String s, int n) {}\n}\n')
    with open(os.path.join(brain, 'be', 'Tiles.kt'), 'w') as f:
        f.write('object Tiles {\n    val STYLE = """\n' + '        { "a": 1 }\n' * 20 + '        """.trimIndent()\n    val Z = 1\n}\n'
                'class Replay(\n    private val a: Int,\n) {\n    constructor(\n        b: String,\n    ) : this(\n        b.length,\n    )\n\n'
                '    fun go() = a\n}\n')
    con.executemany('insert into nodes values (?, ?, ?, ?, ?)', [
        ('be/Geo.java#Geo.FACTORY', 'value', 'be/Geo.java', 2, 2), ('be/Tiles.kt#Tiles.STYLE', 'value', 'be/Tiles.kt', 23, 23),
        ('be/Tiles.kt#Replay.<init>(String)', 'method', 'be/Tiles.kt', 32, 32), ('be/Tiles.kt#Replay.<init>(int)', 'method', 'be/Tiles.kt', 27, 27),
        ('be/Kind.java#Kind.A', 'value', 'be/Kind.java', 2, 2), ('be/Kind.java#Kind.B', 'value', 'be/Kind.java', 4, 4),
        ('be/Tiles.kt#Tiles.<init>()', 'method', 'be/Tiles.kt', 1, 1),
        ('be/Loader.kt#Loader.<init>()', 'method', 'be/Loader.kt', 1, 1), ('be/Loader.kt#Speed.X1', 'value', 'be/Loader.kt', 6, 6),
        ('be/Loader.kt#LoaderKt.getLabel(Thing)', 'method', 'be/Loader.kt', 10, 10), ('be/Svc.java#Svc.run()', 'method', 'be/Svc.java', 3, 3), ('be/Svc.java#Svc.version()', 'method', 'be/Svc.java', 6, 6),
        ('be/Svc.java#Svc.wrapped(String)', 'method', 'be/Svc.java', 11, 11), ('be/Svc.java#Svc.need(String)', 'method', 'be/Svc.java', 14, 15),
        ('be/Loader.kt#LoaderTest.does not alert()', 'method', 'be/Loader.kt', 14, 14),
        ('be/Loader.kt#LoaderKt.StateSaver(SaverScope,A)', 'method', 'be/Loader.kt', 20, 20),
        ('be/Loader.kt#Client.getBaseUrl(Client)', 'method', 'be/Loader.kt', 26, 26),
        ('be/Loader.kt#Eng.getDisplayMs()', 'method', 'be/Loader.kt', 31, 31), ('be/Loader.kt#Eng.getWEB_TOKENS()', 'method', 'be/Loader.kt', 34, 34),
        ('be/Svc.java#Svc.again(int)', 'method', 'be/Svc.java', 18, 18), ('be/Fielded.java#Fielded.<init>(int)', 'method', 'be/Fielded.java', 2, 6),
        ('be/Shapes.kt#ShapesKt.getSessionLock()', 'method', 'be/Shapes.kt', 1, 1), ('be/Shapes.kt#Holder2.getSECRET_NAMES()', 'method', 'be/Shapes.kt', 4, 4),
        ('be/Shapes.kt#ShapesKt.parse(String)', 'method', 'be/Shapes.kt', 11, 12), ('be/Shapes.kt#ShapesKt.LongSaver(List)', 'method', 'be/Shapes.kt', 37, 37),
        ('be/Shapes.kt#Holder3.getID()', 'method', 'be/Shapes.kt', 39, 39), ('be/Shapes.kt#Point.getPointId()', 'method', 'be/Shapes.kt', 51, 51),
        ('be/Shapes.kt#NoTok.drop()', 'method', 'be/Shapes.kt', 48, 48),
        ('be/Shapes2.kt#Big.getLayer()', 'method', 'be/Shapes2.kt', 3, 3),
        ('be/Shapes2.kt#Big.getShow()', 'method', 'be/Shapes2.kt', 7, 7),
        ('be/Shapes2.kt#Big.getOpen()', 'method', 'be/Shapes2.kt', 9, 9),
        ('be/Shapes2.kt#Big.getCompanion()', 'method', 'be/Shapes2.kt', 1, 1),
        ('be/Shapes2.kt#Kind.getLabel()', 'method', 'be/Shapes2.kt', 20, 20),
        ('be/Shapes2.kt#Shapes2Kt.path(String)', 'method', 'be/Shapes2.kt', 25, 25),
        ('be/Shapes2.kt#Row.getIncidentId()', 'method', 'be/Shapes2.kt', 30, 30),
        ('be/Shapes2.kt#Shapes2Kt.query(List)', 'method', 'be/Shapes2.kt', 33, 35),
        ('be/Shapes2.kt#Deep.getN()', 'method', 'be/Shapes2.kt', 38, 38), ('be/Shapes2.kt#Deep.field(String)', 'method', 'be/Shapes2.kt', 42, 43),
        ('be/Anno.java#Dto.<init>()', 'method', 'be/Anno.java', 21, 21), ('be/Anno.java#Fix.LOW', 'value', 'be/Anno.java', 29, 29),
        ('be/Shapes2.kt#Db.<init>()', 'method', 'be/Shapes2.kt', 52, 52), ('be/Anno.java#Dis.skip()', 'method', 'be/Anno.java', 35, 35),
        ('be/Anno.java#Anno.run()', 'method', 'be/Anno.java', 6, 6),
        ('be/Anno.java#Anno.Hist.changedAt()', 'method', 'be/Anno.java', 8, 8),
        ('be/Anno.java#Anno.<init>(int,int)', 'method', 'be/Anno.java', 12, 17),
        ('be/Shapes.kt#WithComp.getCompanion()', 'method', 'be/Shapes.kt', 54, 54), ('be/Shapes.kt#ShapesKt.body(String)', 'method', 'be/Shapes.kt', 82, 83),
        ('be/Rec.java#Rec.id()', 'method', 'be/Rec.java', 1, 1), ('be/Outer.java#Outer.Inner.<init>()', 'method', 'be/Outer.java', 23, 24), ('be/Outer2.java#Outer2.Inner.<init>()', 'method', 'be/Outer2.java', 16, 16), ('be/Rec.java#Rec.loc()', 'method', 'be/Rec.java', 6, 7)])
    con.commit()
    out = run('show-code', 'Geo.FACTORY')
    assert out.startswith('be/Geo.java:2-4'), out
    out = run('show-code', 'Tiles.STYLE')
    assert out.startswith('be/Tiles.kt:2-23'), out
    out = run('show-code', 'Replay.<init>(String)')
    assert out.startswith('be/Tiles.kt:29-33'), out
    out = run('show-code', 'Replay.<init>(int)')  # the primary constructor: the class header, not the whole class body
    assert out.startswith('be/Tiles.kt:26-28'), out
    assert run('show-code', 'Kind.A').startswith('be/Kind.java:2-3') and run('show-code', 'Kind.B').startswith('be/Kind.java:4-4')
    assert run('show-code', 'Svc.run()').startswith('be/Svc.java:2-4'), run('show-code', 'Svc.run()')
    assert run('show-code', 'Svc.version()').startswith('be/Svc.java:5-7'), run('show-code', 'Svc.version()')
    assert run('show-code', 'Loader.<init>()').startswith('be/Loader.kt:1-2'), run('show-code', 'Loader.<init>()')
    assert run('show-code', 'Speed.X1').startswith('be/Loader.kt:6-6'), run('show-code', 'Speed.X1')  # a Kotlin enum value
    out = run('show-code', 'LoaderKt.getLabel(Thing)')  # a property's getter: from the property
    assert out.startswith('be/Loader.kt:9-10'), out
    assert run('show-code', 'Svc.need(String)').startswith('be/Svc.java:13-16'), run('show-code', 'Svc.need(String)')
    out = run('show-code', 'Svc.wrapped(String)')  # google-java-format: the type on the line above the name
    assert out.startswith('be/Svc.java:8-12'), out
    out = run('show-code', 'LoaderTest.does not alert()')  # a Kotlin name in backticks
    assert out.startswith('be/Loader.kt:12-15'), out
    out = run('show-code', 'LoaderKt.StateSaver(SaverScope,A)')  # a lambda kept in a val: from the val
    assert out.startswith('be/Loader.kt:17-'), out
    out = run('show-code', 'Client.getBaseUrl(Client)')  # (not the property of the class above)
    assert out.startswith('be/Loader.kt:27-'), out  # (its property, in the constructor below)
    for node, want in (('Eng.getDisplayMs()', 'be/Loader.kt:31-33'), ('Eng.getWEB_TOKENS()', 'be/Loader.kt:34-35'),  # the whole value
                       ('Svc.again(int)', 'be/Svc.java:17-19'), ('Fielded.<init>(int)', 'be/Fielded.java:5-7'),
                       ('ShapesKt.getSessionLock()', 'be/Shapes.kt:3-3'), ('Holder2.getSECRET_NAMES()', 'be/Shapes.kt:6-7'),
                       ('ShapesKt.parse(String)', 'be/Shapes.kt:10-13'), ('ShapesKt.LongSaver(List)', 'be/Shapes.kt:15-'), ('Holder3.getID()', 'be/Shapes.kt:42-42'), ('Point.getPointId()', 'be/Shapes.kt:51-51'), ('WithComp.getCompanion()', 'be/Shapes.kt:56-58'), ('ShapesKt.body(String)', 'be/Shapes.kt:60-83'),
                       ('NoTok.drop()', 'be/Shapes.kt:48-49'),
                       ('Big.getLayer()', 'be/Shapes2.kt:2-5'),
                       ('Big.getShow()', 'be/Shapes2.kt:6-8'),
                       ('Big.getOpen()', 'be/Shapes2.kt:9-10'),
                       ('Big.getCompanion()', 'be/Shapes2.kt:16-18'),
                       ('Kind.getLabel()', 'be/Shapes2.kt:20-20'),
                       ('Shapes2Kt.path(String)', 'be/Shapes2.kt:24-26'),
                       ('Row.getIncidentId()', 'be/Shapes2.kt:30-30'),
                       ('Shapes2Kt.query(List)', 'be/Shapes2.kt:32-36'),
                       ('Deep.getN()', 'be/Shapes2.kt:49-49'), ('Deep.field(String)', 'be/Shapes2.kt:41-44'),
                       ('Dto.<init>()', 'be/Anno.java:20-24'), ('Fix.LOW', 'be/Anno.java:26-29'),
                       ('Db.<init>()', 'be/Shapes2.kt:52-66'), ('Dis.skip()', 'be/Anno.java:32-36'),
                       ('Anno.run()', 'be/Anno.java:2-7'),
                       ('Anno.Hist.changedAt()', 'be/Anno.java:10-10'),
                       ('Anno.<init>(int,int)', 'be/Anno.java:16-18'),
                       ('Rec.id()', 'be/Rec.java:3-3'), ('Outer.Inner.<init>()', 'be/Outer.java:23-26'), ('Outer2.Inner.<init>()', 'be/Outer2.java:15-20'), ('Rec.loc()', 'be/Rec.java:5-8')):
        assert run('show-code', node).startswith(want), (node, run('show-code', node))
    out = run('show-code', 'Tiles.<init>()')  # an object: its header line
    assert out.startswith('be/Tiles.kt:1-1'), out
    try:
        run('show-code', 'Two.INSTANCE')
        assert False, 'a node without a line has no source lines'
    except SystemExit as e:
        assert 'no source lines' in str(e), e

# stale: code changed after the map was built, committed or not, says so; docs-only commits and edits the map has do not
import json, subprocess
import build
with tempfile.TemporaryDirectory() as repo:
    git = lambda *a: subprocess.run(['git', '-C', repo, '-c', 'user.name=t', '-c', 'user.email=t@t', *a],
                                    capture_output=True, text=True, check=True).stdout.strip()
    git('init', '-q')
    src = os.path.join(repo, 'A.java')
    with open(src, 'w') as f:
        f.write('class A {}\n')
    git('add', '.'), git('commit', '-qm', 'a')
    con = sqlite3.connect(':memory:')
    con.execute('create table meta(key, value)')
    def built(commit, dirty={}):
        con.execute('delete from meta')
        con.executemany('insert into meta values (?, ?)', [('commit', commit), ('repo', repo), ('dirty', json.dumps(dirty))])
    built(git('rev-parse', 'HEAD'))
    assert read.stale(con) == ([], None)
    with open(os.path.join(repo, 'notes.md'), 'w') as f:
        f.write('x\n')
    git('add', '.'), git('commit', '-qm', 'docs')
    assert read.stale(con) == ([], None)  # HEAD moved, code did not
    with open(src, 'w') as f:
        f.write('class A { void b() {} }\n')
    changed, notice = read.stale(con)
    assert changed == ['A.java'] and '바뀐 코드 파일 1개(A.java)' in notice, notice  # uncommitted edit
    built(git('rev-parse', 'HEAD'), read.code_state(repo, git('rev-parse', 'HEAD')))
    assert read.stale(con) == ([], None)  # the map was built from that uncommitted edit
    git('checkout', '--', 'A.java')
    assert read.stale(con)[0] == ['A.java']  # the edit the map has was undone
    with open(os.path.join(repo, 'B.kt'), 'w') as f:
        f.write('fun b() {}\n')
    assert read.stale(con)[0] == ['A.java', 'B.kt']  # a new file not yet added
    mapper = 'backend/src/main/resources/mapper/A.xml'
    os.makedirs(os.path.dirname(os.path.join(repo, mapper)))
    with open(os.path.join(repo, mapper), 'w') as f:
        f.write('<mapper namespace="A"/>')
    assert read.stale(con)[0] == ['A.java', 'B.kt', mapper]  # the map has the SQL of MyBatis mappers
    os.remove(os.path.join(repo, mapper))
    page = 'mock-112/src/main/resources/static/app.js'
    os.makedirs(os.path.dirname(os.path.join(repo, page)))
    with open(os.path.join(repo, page), 'w') as f:
        f.write("api('GET', '/mock-112/incidents');")
    assert read.stale(con)[0] == ['A.java', 'B.kt', page]  # and the requests of mock-112's page
    os.remove(os.path.join(repo, page))
    git('mv', 'A.java', 'C.java')
    assert set(read.code_state(repo, 'HEAD')) == {'A.java', 'B.kt', 'C.java'}  # a moved file keeps its old path
    git('mv', 'C.java', 'A.java')
    assert not build.is_current(os.path.join(repo, 'none.db'), repo)  # no map yet
    with sqlite3.connect(os.path.join(repo, 'm.db')) as m:
        m.execute('create table meta(key, value)')
        m.executemany('insert into meta values (?, ?)', [('commit', git('rev-parse', 'HEAD')), ('repo', repo),
                                                         ('dirty', json.dumps(read.code_state(repo, 'HEAD')))])
    assert build.is_current(os.path.join(repo, 'm.db'), repo)
    assert not build.is_current(os.path.join(repo, 'm.db'), repo + '/other')  # a map copied from another worktree
    tree = os.path.join(repo, 'wt')
    git('worktree', 'add', '-q', tree)  # a worktree's .git is a file, not a folder
    built(git('rev-parse', 'HEAD'))
    con.execute("update meta set value=? where key='repo'", (tree,))
    assert read.stale(con) == ([], None)
    with open(os.path.join(tree, 'A.java'), 'w') as f:
        f.write('class A { int c; }\n')
    assert read.stale(con)[0] == ['A.java']
    built('0' * 40)
    assert '커밋 00000000이 저장소에 없다' in read.stale(con)[1]

assert build.params('(Ljava/lang/String;[IJLcom/x/Outer$Inner;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;') \
    == ['String', 'int[]', 'long', 'Outer.Inner']  # suspend's Continuation is not a source parameter
assert build.expand("/x/{string}/{'a'|'b'}/q") == ['/x/{string}/a/q', '/x/{string}/b/q']
assert build.base_name('lambda$collect$0') == 'collect' and build.base_name('update$default') == 'update'
print('ok')

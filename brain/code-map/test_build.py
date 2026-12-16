# Builds the map of a tiny made-up repo and checks which client calls reach a route, which functions and SQL
# statements are joined, and what a framework calls.
# Run: python3 -I brain/code-map/test_build.py [--ts <typescript package>]  (default: this repo's frontend/node_modules)
import collections, os, sqlite3, subprocess, sys, tempfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build

ts = sys.argv[2] if sys.argv[1:2] == ['--ts'] else build.default_ts(os.path.join(build.HERE, '../..'))
if not os.path.isdir(ts):
    sys.exit(f'no TypeScript package at {ts}: give one with --ts')
def annotation(name, body=''):
    pkg, simple = name.rsplit('.', 1)
    return {f'stub/{name.replace(".", "/")}.java': f'package {pkg};\n@java.lang.annotation.Retention('
            f'java.lang.annotation.RetentionPolicy.RUNTIME) public @interface {simple} {{ {body} }}'}


FILES = {
    # stand in for the frameworks: the extractor reads their types by name
    **annotation('org.springframework.web.bind.annotation.GetMapping', 'String[] value();'),
    **annotation('org.springframework.web.bind.annotation.PostMapping', 'String[] value();'),
    **annotation('org.springframework.web.bind.annotation.RequestMapping', 'String[] value();'),
    **annotation('org.springframework.web.bind.annotation.ExceptionHandler'),
    **annotation('org.springframework.web.bind.annotation.PathVariable', 'String value() default "";'),
    **annotation('org.springframework.scheduling.annotation.Scheduled'),
    **annotation('org.springframework.stereotype.Service'),
    **annotation('org.springframework.beans.factory.annotation.Autowired'),
    **annotation('org.springframework.boot.context.properties.ConfigurationProperties'),
    **annotation('com.fasterxml.jackson.annotation.JsonIgnore'),
    **annotation('org.junit.jupiter.params.provider.ValueSource', 'String[] strings() default {};'),
    **annotation('org.apache.ibatis.annotations.Param', 'String value();'),
    **annotation('org.springframework.security.core.annotation.AuthenticationPrincipal'),
    **annotation('com.fasterxml.jackson.annotation.JsonCreator'),
    **annotation('com.fasterxml.jackson.databind.annotation.JsonDeserialize', 'Class<?> using() default Void.class;'),
    'stub/org/springframework/test/web/servlet/request/MockMvcRequestBuilders.java': '''package org.springframework.test.web.servlet.request;
public class MockMvcRequestBuilders { public static Object get(String u, Object... v) { return u; } public static Object post(String u, Object... v) { return u; }
  public static Object get(java.net.URI u) { return u; } }''',
    'stub/org/springframework/mock/web/MockHttpServletRequest.java': 'package org.springframework.mock.web;\npublic class MockHttpServletRequest { public MockHttpServletRequest(Object c, String method, String uri) {} }',
    'stub/org/springframework/http/HttpMethod.java': 'package org.springframework.http;\npublic enum HttpMethod { GET, POST, PUT, PATCH, DELETE }',
    'stub/org/springframework/web/client/RestTemplate.java': '''package org.springframework.web.client;
public class RestTemplate { public <T> T getForObject(String u, Class<T> t, Object... v) { return null; }
  public <T> T postForObject(String u, Object body, Class<T> t, Object... v) { return null; }
  public <T> Object exchange(String u, org.springframework.http.HttpMethod m, Object e, Class<T> t, Object... v) { return null; } }''',
    'stub/org/springframework/http/ResponseEntity.java': '''package org.springframework.http;
public class ResponseEntity<T> { public ResponseEntity(T body, int status) {} public static <T> ResponseEntity<T> ok(T b) { return null; }
  public static Builder status(int s) { return null; } public interface Builder { <T> ResponseEntity<T> body(T b); } }''',
    'stub/lib/Job.java': 'package lib; public abstract class Job { public abstract void doWork(); }',
    'stub/lib/Callish.java': 'package lib; public interface Callish { Callish clone(); }',
    'stub/android/app/Service.java': 'package android.app; public abstract class Service { }',
    'stub/androidx/room/EntityInsertAdapter.java': 'package androidx.room; public abstract class EntityInsertAdapter<T> { public abstract void bind(Object s, T t); public void insert(T t) {} }',
    'stub/androidx/room/Query.java': 'package androidx.room;\n@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS) public @interface Query { String value(); }',
    'stub/org/apache/ibatis/session/RowBounds.java': 'package org.apache.ibatis.session; public class RowBounds {}',
    'stub/org/apache/ibatis/type/BaseTypeHandler.java': '''package org.apache.ibatis.type;
import java.sql.*;
public abstract class BaseTypeHandler<T> {
  public abstract void setNonNullParameter(PreparedStatement ps, int i, T p, Object jt);
  public abstract T getNullableResult(ResultSet rs, String col);
  public abstract T getNullableResult(ResultSet rs, int idx);
  public abstract T getNullableResult(CallableStatement cs, int idx); }''',
    'stub/com/fasterxml/jackson/databind/ObjectMapper.java': '''package com.fasterxml.jackson.databind;
public class ObjectMapper { public <T> T readValue(String s, Class<T> c) { return null; } public String writeValueAsString(Object o) { return ""; } }''',
    'stub/lib/Step.java': 'package lib; public abstract class Step { public abstract void run(String s); }',
    'backend/src/main/java/b/Orders.java': '''package b;
import java.util.List; import java.sql.*;
import org.springframework.web.bind.annotation.*;
class Orders {
  @PostMapping("/api/orders/{id}") List<OrderView> order(@PathVariable String id, OrderRequest body) { return null; }
  @ExceptionHandler Line failed(Broken e) { return null; }
  @GetMapping("/api/one") OneView one() { return null; }
  @PostMapping("/api/make") void make(MakeRequest r) {}
  @PostMapping("/api/page") void page(PageReq r) {}
  @PostMapping("/api/loose") java.util.Map<String, Object> loose(String q) { Fmt.f(q, null); return null; }  // (it passes q on: no value)
  @GetMapping("/api/wild") org.springframework.http.ResponseEntity<?> wild(boolean x) {
    return x ? org.springframework.http.ResponseEntity.ok(new OneView()) : org.springframework.http.ResponseEntity.status(500).body(new Hidden("")); }
  @GetMapping("/api/bag") java.util.Map<String, Object> bag() {
    java.util.Map<String, Object> b = new java.util.LinkedHashMap<>(); OneView v = new OneView(); b.put("v", v); return b; }
  @GetMapping("/api/me") String me(@org.springframework.security.core.annotation.AuthenticationPrincipal Me me) { return ""; }  // no JSON body
  @GetMapping("/api/me2") String me2(@CurrentUser Me me) { return ""; }  // an annotation made of it: no JSON body either
  @GetMapping("/api/me3") String me3(@AdminUser Me me) { return ""; }  // and one made of that
  @GetMapping("/api/rec") RecView rec() { return null; }
  @GetMapping("/api/view") View view() { return null; }
  @GetMapping("/api/built") org.springframework.http.ResponseEntity<?> built() { Built b = new Built(); return new org.springframework.http.ResponseEntity<>(b, 200); }
  @GetMapping("/api/entries") java.util.Map<String, Object> entries() { return java.util.Map.ofEntries(java.util.Map.entry("e", new Entried())); }
  @PostMapping("/api/factory") void factory(Factored f) {}
  @GetMapping("/api/maybe") org.springframework.http.ResponseEntity<?> maybe() {
    return find().<org.springframework.http.ResponseEntity<?>>map(org.springframework.http.ResponseEntity::ok).orElse(null); }
  java.util.Optional<Kept> find() { return java.util.Optional.empty(); }
  // what a library call gives (Optional.ofNullable, a List straight from a call), a lambda that wraps, and the body of a new
  // ResponseEntity made by a call on a field (not the field's own class)
  @GetMapping("/api/nullable") org.springframework.http.ResponseEntity<?> nullable() {
    return java.util.Optional.ofNullable(oneKept()).<org.springframework.http.ResponseEntity<?>>map(org.springframework.http.ResponseEntity::ok).orElse(null); }
  Kept oneKept() { return null; }
  @GetMapping("/api/lambda") org.springframework.http.ResponseEntity<?> lambda() {
    return find().<org.springframework.http.ResponseEntity<?>>map(d -> org.springframework.http.ResponseEntity.ok(d)).orElse(null); }
  @GetMapping("/api/list-ok") org.springframework.http.ResponseEntity<?> listOk() { return org.springframework.http.ResponseEntity.ok(allEntried()); }
  java.util.List<Entried> allEntried() { return null; }
  Helper helper;
  @GetMapping("/api/helped") org.springframework.http.ResponseEntity<?> helped() { return new org.springframework.http.ResponseEntity<>(helper.make(), 200); }
  @GetMapping("/api/maybe-local") org.springframework.http.ResponseEntity<?> maybeLocal() {  // the Optional in a local variable
    java.util.Optional<Kept> r = find();
    return r.<org.springframework.http.ResponseEntity<?>>map(org.springframework.http.ResponseEntity::ok).orElse(null); }
  java.util.List<Entried> keptList;  // a List field put straight in the answer
  @GetMapping("/api/field-list") org.springframework.http.ResponseEntity<?> fieldList() { return org.springframework.http.ResponseEntity.ok(keptList); }
  @GetMapping("/api/leak") org.springframework.http.ResponseEntity<?> leak() {  // an Optional that is not the answer
    java.util.Optional.ofNullable(oneSecretive()).ifPresent(x -> {}); return org.springframework.http.ResponseEntity.ok("x"); }
  Secretive oneSecretive() { return null; }
  @PostMapping("/api/gen") <T extends GenBody> void gen(T body) {}  // a body of a type variable: its bound
  @GetMapping("/api/listed") java.util.Map<String, Object> listed() {
    java.util.Map<String, Object> b = new java.util.HashMap<>(); List<Listed> all = new java.util.ArrayList<>(); b.put("all", all); return b; }
}
class Me { public Me() {} public void setName(String n) {} }
// JSON that code turns into an object, or an object into, with Jackson's ObjectMapper (a webhook's raw body)
class Hook { com.fasterxml.jackson.databind.ObjectMapper om;
  Event parse(String raw) throws Exception { return om.readValue(raw, Event.class); }
  String dump(Event e) throws Exception { return om.writeValueAsString(e); }
  String format(Msg m) throws Exception { return toJson(m.getData()); }  // a helper that takes Object: the caller's type
  String formatAll(Msg m) throws Exception { return toJson(m.all()); }  // (a call's generic result: its items)
  private String toJson(Object data) throws Exception { return om.writeValueAsString(data); } }
class Msg { Payload getData() { return null; } java.util.List<Payload> all() { return null; } } class Payload { public String getBody() { return ""; } }
// a cache that writes the request and reads the response as JSON, two calls down, given in the middle of its arguments
class Replay { com.fasterxml.jackson.databind.ObjectMapper om;
  public <T> T run(String key, Object request, int status, Class<T> type, java.util.function.Supplier<T> op) throws Exception { return go(key, toJson(request), type, op); }
  private <T> T go(String key, String body, Class<T> type, java.util.function.Supplier<T> op) throws Exception {  // (it saves op's T too)
    java.util.function.Supplier<String> save = () -> store(op.get()); save.get(); return fromJson(body, type); }
  private String store(Object v) { try { return toJson(v); } catch (Exception e) { return null; } }
  private String toJson(Object o) throws Exception { return om.writeValueAsString(o); }
  private <T> T fromJson(String body, Class<T> type) throws Exception { return om.readValue(body, type); } }
class StartReq { public long getClockOffsetMs() { return 0; } } class StartRes { public StartRes() {} public void setId(String i) {} public String getId() { return ""; } }
// javac puts field initializers in the constructor that calls super(): it starts above the other constructors
class Multi { java.util.Map<String, String> m = new java.util.HashMap<>();
  Multi(String a, String b) { this(a); }
  Multi(String a) {
    Runnable r = () -> helper(); r.run(); }
  static void helper() {} }
class Starts { Replay replay; StartRes start(StartReq r) throws Exception { return replay.run("k", r, 201, StartRes.class, StartRes::new); } }
class Event { public Event() {} public void setKind(String k) {} public String getKind() { return ""; } }
class Secretive { public String getToken() { return ""; } } class GenBody { public GenBody() {} public void setField(String f) {} }
@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
@org.springframework.security.core.annotation.AuthenticationPrincipal @interface CurrentUser {}
@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) @CurrentUser @interface AdminUser {}
record RecView(String pub, Secret sec) { @com.fasterxml.jackson.annotation.JsonIgnore public Secret sec() { return sec; } }
class Holder { static final int CAP = 5; static class Nest { Nest() { int x = CAP; } Nest(Holder h) {} } }  // static: no hidden Holder
interface Worker { void work$app_debug(); }  // Kotlin internal fun work in an interface, and its override
class WorkerImpl implements Worker { public void work$app_debug() {} }
class View { private Secret secret; public String getA() { return ""; } @com.fasterxml.jackson.annotation.JsonIgnore public Secret getSecret() { return secret; } }
class Secret { public String getKey() { return ""; } }
class Built { public String getB2() { return ""; } }
class BaseErr { int code() { return 1; } } class SubErr extends BaseErr {}  // called on the child: the parent's method
class ByLength
    implements java.util.Comparator<String> {  // javac's bridge compare(Object, Object) carries the class line
  public int compare(String a, String b) {
    return a.length() - b.length();
  }
}
interface Port { default String link(String k) { return k; } } class PortImpl implements Port {}
class ErrUser { int a(SubErr s) { return s.code(); } String b(PortImpl p) { return p.link("k"); } }
// a default method that calls the interface's own method: on a FakeStore, FakeStore's override runs
interface Store2 { default int put(String k) { return put(k, 1); } int put(String k, int n); }
class FakeStore implements Store2 { public int put(String k, int n) { return n; } }
class StoreUser { int c(FakeStore f) { return f.put("k"); } }
// a class's method wins over an interface's default one, however far up the class is
class Far { public int tag() { return 1; } } class Mid extends Far {} interface Labeled { default int tag() { return 2; } }
class Near extends Mid implements Labeled {} class TagUser { int t(Near n) { return n.tag(); } }
class Helper { public String getConfig() { return ""; } Built make() { return null; } }
class Entried { public String getE() { return ""; } }
class Factored { private Factored() {} @com.fasterxml.jackson.annotation.JsonCreator static Factored of(String v) { return new Factored(); } public void setX(String x) {} }
@Size(max = Limits.MAX) interface Tagged { void go(); }  // an annotation on an interface: its methods carry it
class ParentRow { ParentRow(long id) {} ParentRow(String s) {} }
class ChildRow { ChildRow(String n, int k) {} ChildRow(String n) {} }
class Kept { public String getK() { return ""; } }
class Listed { public String getL() { return ""; } }
interface ReadView {}
class OneView implements ReadView { public String getA() { return ""; } }
class ListView implements ReadView { public String getB() { return ""; } }
class MakeRequest { @com.fasterxml.jackson.annotation.JsonCreator MakeRequest(String v) {} MakeRequest(int other) {} }
// a field Jackson fills with our deserializer
class Wire { public String getW() { return ""; } } class Fmt { static String f(Object o, Wire w) { return ""; } }
class Parse { public Parse() {} public Integer deserialize(Object p, Object c) { return 1; } }
class PageReq { @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = Parse.class) private Integer order; public void setOrder(Integer o) {} }
class Hidden { Hidden(String x) {} public String getX() { return ""; } public void setX(String x) {} }
class Broken extends RuntimeException { Broken() {} }
class OrderView { private Line line; public Line getLine() { return line; } @com.fasterxml.jackson.annotation.JsonIgnore public String getSecret() { return ""; } public void setLine(Line l) {} }
record Line(String text) { String shout() { return text; } }
class OrderRequest { private String memo; public String getMemo() { return memo; } public void setMemo(String m) { memo = m; }
  @com.fasterxml.jackson.annotation.JsonIgnore private Hidden hidden; public void setHidden(Hidden h) {} }
interface TierMapper { void regrade(Phase phase); List<TierRow> graded(); }
interface OrderMapper { List<OrderRow> rows(OrderFilter filter); List<OrderRow> search(OrderFilter filter); ImmutableRow one();
  List<OrderRow> deep(OrderFilter filter); Tree tree(); Picky picky(); List<Staged> staged(); ParentRow parent();
  List<OrderRow> twice(@org.apache.ibatis.annotations.Param("a") List<ItemA> a, @org.apache.ibatis.annotations.Param("b") List<ItemB> b);
  List<OrderRow> iface(@org.apache.ibatis.annotations.Param("f") FilterIf f);
  List<Staged> tested(@org.apache.ibatis.annotations.Param("p") String p);
  // MyBatis names a parameter without @Param by its own name (javac -parameters) and every one as param1, param2...
  List<OrderRow> mixed(@org.apache.ibatis.annotations.Param("id") String id, Left other, Right more);
  List<OrderRow> pair(@org.apache.ibatis.annotations.Param("filter") Pair filter, @org.apache.ibatis.annotations.Param("since") String since);
  // RowBounds is no SQL parameter: param1 is filter; a resultMap inside another keeps its own autoMapping="false"
  List<OrderRow> paged(org.apache.ibatis.session.RowBounds b, @org.apache.ibatis.annotations.Param("filter") OrderFilter filter);
  List<OrderRow> inc(@org.apache.ibatis.annotations.Param("g") Pair g); AutoHolder held(); List<Staged> dashed(); AutoHolder inline();
  List<OrderRow> handled(@org.apache.ibatis.annotations.Param("tag") String tag, @org.apache.ibatis.annotations.Param("tags") List<String> tags); }
class TagHandler extends org.apache.ibatis.type.BaseTypeHandler<String> {
  public void setNonNullParameter(PreparedStatement ps, int i, String p, Object jt) {}
  public void setParameter(PreparedStatement ps, int i, String p, Object jt) {}
  public String getNullableResult(ResultSet rs, String col) { return parse(col); }
  public String getNullableResult(ResultSet rs, int idx) { return parse(""); }
  public String getNullableResult(CallableStatement cs, int idx) { return parse(""); }
  public String getResult(ResultSet rs, String col) { return parse(col); }
  public String getResult(ResultSet rs, int idx) { return parse(""); }
  public String getResult(CallableStatement cs, int idx) { return parse(""); }
  private String parse(String s) { return s; } }
class LoopHandler extends org.apache.ibatis.type.BaseTypeHandler<String> {
  public void setNonNullParameter(PreparedStatement ps, int i, String p, Object jt) {}
  public String getNullableResult(ResultSet rs, String col) { return col; }
  public String getNullableResult(ResultSet rs, int idx) { return ""; }
  public String getNullableResult(CallableStatement cs, int idx) { return ""; } }
class AutoHolder { public void setChild(AutoKid k) {} } class AutoKid { public void setUsed(String s) {} public void setUnused(String s) {} }
class Pair { private Left left; private Right right; private List<Kid> kids;
  public Left getLeft() { return left; } public Right getRight() { return right; } public List<Kid> getKids() { return kids; } public String getSince() { return ""; } }
class Staged { private Phase phase; public void setPhase(Phase p) { phase = p; } }
class Picky extends PickyBase { public Picky() {} public void setUsed(String s) {} public void setUnused(String s) {} public void setKid(PickyKid k) {} }
class PickyBase { public void setBaseUnused(String s) {} }
class PickyKid { public void setDetail(String d) {} }
class ItemA { public String getAlpha() { return ""; } } class ItemB { public String getBeta() { return ""; } }
interface FilterIf { Left getLeft(); }  // a path through a getter with no field
class Left { public String getCode() { return ""; } public String getName() { return ""; } }
class Right { public String getCode() { return ""; } public String getName() { return ""; } }
class Child { public Child() {} public void setX(String x) {} }
class Inner { public String getUsed() { return ""; } public String getDeep() { return ""; } }
class Kid { public Kid() {} public void setX(String x) {} public String getX() { return ""; } }
class Tree { private List<Kid> kids; public Tree() {} public void setKids(List<Kid> k) {} }
class ImmutableRow { ImmutableRow(String v) {} ImmutableRow(String a, String b) {} }
class OrderRow { private int n; private Child child; public int getN() { return n; } public void setN(int v) { n = v; } }
class OrderFilter { private Inner inner; public Inner getInner() { return inner; } public String getUsed() { return ""; } public String getUnused() { return ""; } public String getMemo() { return ""; } }
@org.springframework.boot.context.properties.ConfigurationProperties class Settings { public void setUrl(String u) {} public String getUrl() { return ""; } }
@org.springframework.stereotype.Service class Made { Made(String only) {} }
@org.springframework.stereotype.Service class MadeByMark {
  MadeByMark() {}
  @org.springframework.beans.factory.annotation.Autowired MadeByMark(String marked) {}
}
// overriding a standard exception or Object is no framework calling in
class Failure extends RuntimeException {
  @Override public synchronized Throwable getCause() { return null; }
}
class Gone extends IllegalStateException { @Override public String getMessage() { return ""; } }
// a value that is an object of a library type (a Room Migration): calling the library method on it runs its own method
class Steps { static class One extends lib.Step { public void run(String s) {} } static class Two extends lib.Step { public void run(String s) {} }
  static final lib.Step FIRST = new One(); static final lib.Step SECOND = new Two();
  static lib.Step getSecond() { return SECOND; } }
class RunsSteps { void go() { Steps.FIRST.run("x"); } void go2() { Steps.getSecond().run("y"); }
  void mixed() { Steps.FIRST.run(new StringBuilder().append(1).toString()); } }  // other library calls on the line
// what a static value is made of in Java: the calls and reads on its declaration's lines
class Codes {
  static final java.util.Map<String, Code> BY_KEY = new java.util.HashMap<>();
  static { for (Code c : Code.values()) BY_KEY.put(c.key(), c); }  // fills BY_KEY: key() decides what from() finds
  static { Registry.register(); }  // a static block before a value is not part of it
  static final String LATER = Registry.name();
  static final java.util.Comparator<Code> ORDER = java.util.Comparator.comparing(Code::key);  // a method reference
  static final java.util.function.Function<Code, String> NAMER = c -> c.label();  // a lambda
  private static int counter = Registry.count();  // a field that is no value: its call is no value's
  static final String AFTER = "a" + Registry.tail();
  static Object CHAINED;
  static final Object FIRST_TOO = CHAINED = Registry.name();  // one result in two values
  static final String PAGE = String.join("",
      "/api/direct");  // an address in a value: the value names it
  static final java.util.Map<String, String> FILLED = new java.util.HashMap<>();
  static { FILLED.put(LATER, Registry.compute()); }  // fills FILLED, not LATER that it passes
  static final Object ASSIGNED;
  static { ASSIGNED = Registry.box(); }  // given its value in a static block
  static final java.util.Map<String, String> BUILT;
  static { java.util.Map<String, String> m = new java.util.HashMap<>(); m.put("a", Registry.count2()); BUILT = java.util.Map.copyOf(m); }
  static final java.util.List<String> URLS = new java.util.ArrayList<>();
  static { URLS.add("/api/direct"); }
  static final java.util.function.Predicate<Code> IS_A = x -> x == Code.A;  // a value read in a lambda
  static final java.util.function.Function<java.util.List<Code>, java.util.List<String>> LABELS =
      xs -> xs.stream().map(y -> y.label()).toList();  // a lambda in a lambda
}
enum Code { A; String key() { return ""; } String label() { return ""; } }
class Registry { static void register() {} static String name() { return ""; } static String compute() { return ""; } static Object box() { return null; } static String count2() { return ""; } static int count() { return 0; } static String tail() { return ""; } }
class Copy implements lib.Callish { @Override public lib.Callish clone() { return this; } }  // a library's own clone()
class Shown extends lib.Job {
  @Override public void doWork() { int x = 1; }
  @Override public String toString() { return "x"; }
}
class Nightly extends lib.Job {
  @org.springframework.scheduling.annotation.Scheduled void run() {}
  @Override
  public void doWork() {
    Runnable r = null;
    other.doWork();
  }
  static lib.Job other;
  lib.Job inner() {
    return new lib.Job() {
      @Override public void doWork() { int x = 1; }
    };
  }
  void nobody() { int x = 1; }
}
class Links {
  private static final String BASE = "http://h:1/files/";
  String link(String k) { return BASE + k; }
  boolean isStyle(String u) { return u.startsWith("/tiles/styles/"); }
  String word(String w) { return "/api/words/" + w; }
  String events() { return "/api/words/events"; }
  String endpoint() { return "POST /api/orders/{id}"; }
  void every() { allow("/api/**"); }
  void allow(String p) {}
}
enum Status { OPEN, CLOSED, GONE }
enum Phase { OPEN, DONE }
enum Tier { OPEN, LOW }  // shares OPEN with Phase: an UPDATE that fixes one column and takes the other's enum
class TierRow { Tier tier; Phase phase; }
enum Level { LOW(1), HIGH(2); Level(int n) {} }  // each value is made by calling the constructor
class Uses {
  boolean open(Status s) { return s == Status.OPEN; }
  int code(Status s) { switch (s) { case CLOSED: return 2; default: return 0; } }
  int gone(Status s) {
    switch (s) { case GONE: return 3; default: return 0; }
  }
  int onlyOpen(Status s) {
    switch (s) { case OPEN: return 1; default: return 0; }  // CLOSED and "GONE" are cases elsewhere
  }
}
// two switches in one class share a table class; each reads the values of its own enum on its own line
class Both { int both(Status s, Phase p) {
    switch (s) {
      case OPEN:
        switch (p) { case DONE: return 1; default: return 2; }
      default: return 0;
    } } }
// Kotlin's names: internal fun fromBytes is fromBytes$app_debug, its default arguments fromBytes$app_debug$default;
// an interface's default arguments live in Cache$DefaultImpls
class Reader { static String fromBytes$app_debug(String a, long n) { return a; }
  static String fromBytes$app_debug$default(Reader r, String a, long n, int mask, Object marker) { return fromBytes$app_debug(a, n); }
  private static String read$local(int k) { return ""; }  // a local function inside read: private, part of read
  String read() { return fromBytes$app_debug$default(this, "x", 1L, 0, null) + read$local(2); } }
interface Cache { String upsert(String k); default int size(String k) { return 1; } }
class Cache$DefaultImpls { static String upsert$default(Cache c, String k, int mask, Object marker) { return c.upsert(k); }
  static int size(Cache c, String k) { return 1; } }  // (an interface's default method, kept for old callers: the method itself)
class CacheUser { int n(Cache c) { return Cache$DefaultImpls.size(c, "k"); } }
@interface Need { Status value() default Status.GONE; Status[] also() default {}; }
class Guarded { @Need(Status.OPEN) void open() {} @Need(also = {Status.CLOSED}) void closed() {} }
class Limits {
  static final String PROMPT =
      \"\"\"
      one
      two
      \"\"\";  // a text block: its value runs to the closing quotes
  public static final long MAX = 10L;
  static final String PREFIX = "p-" + MAX;
  private static final int LOCAL = 3;
  static final String SALT = "s".repeat(2);
  static Object cache = null;
  static final Line BASE = new Line(PREFIX);
  static final java.util.List<String> SALTS = java.util.List.of(SALT), URLS = java.util.List.of(PREFIX);  // values made of values
  @Size(max = MAX) private String name;
  long check(long n, java.util.List<String> xs) { return n > MAX ? LOCAL : 0; }
  long check(int n) { return Limits.MAX + n + SALT.length() + (cache == null ? 0 : 1); }
}
@interface Size { long max(); }
class Table { static long size; static { size = Limits.MAX; } Table() {} Table(int x) {} }  // a static block: <clinit>
class Outer { static final int LIMIT = 4;
  class Inner { Inner(int a) { int x = LIMIT; } Inner(String s) { int y = LIMIT + 1; } } }  // javac adds Outer to their parameters
enum Grade { A(1), B(1, 2); Grade(int a) { long x = Limits.MAX; } Grade(int a, int b) { long y = Limits.MAX; } }
class Other { Runnable r() { return () -> System.out.println(Limits.PREFIX); } }''',
    'backend/src/main/resources/mapper/TierMapper.xml': '''<mapper namespace="b.TierMapper">
  <update id="regrade">UPDATE t SET tier = 'OPEN', phase = #{phase}</update>
  <select id="graded" resultType="b.TierRow">SELECT tier, phase FROM t</select>
</mapper>''',
    'backend/src/main/resources/mapper/OrderMapper.xml': '''<mapper namespace="b.OrderMapper">
  <select id="rows" resultType="b.OrderRow">SELECT n FROM t WHERE <if test="filter.used != null">u = #{filter.used}</if></select>
  <resultMap id="pickyBase" type="b.Picky"><result property="used" column="used"/></resultMap>
  <resultMap id="pickyMap" type="b.Picky" extends="pickyBase" autoMapping="false">
    <association property="kid" javaType="b.PickyKid"><result property="detail" column="d"/></association></resultMap>
  <select id="twice" resultType="b.OrderRow">SELECT n FROM t WHERE a IN <foreach collection="a" item="x">#{x.alpha}</foreach>
    AND b IN <foreach collection="b" item="x">#{x.beta}</foreach></select>
  <select id="mixed" resultType="b.OrderRow">SELECT n FROM t WHERE a = #{other.code} AND b = #{param3.name}</select>
  <select id="iface" resultType="b.OrderRow">SELECT n FROM t WHERE c = #{f.left.code}</select>
  <select id="picky" resultMap="pickyMap">SELECT used, unused FROM t</select>
  <resultMap id="parentMap" type="b.ParentRow"><constructor><arg javaType="long" column="id"/></constructor>
    <association property="child" javaType="b.ChildRow"><constructor><arg javaType="String" column="n"/><arg javaType="int" column="k"/></constructor></association></resultMap>
  <select id="parent" resultMap="parentMap">SELECT id, n, k FROM t</select>
  <select id="staged" resultType="b.Staged">SELECT phase FROM t WHERE phase = 'OPEN' /* was 'DONE' */ -- or 'DONE'
  </select>
  <select id="tested" resultType="b.Staged">SELECT phase FROM t <if test="p == 'DONE'">WHERE 1 = 1</if></select>
  <select id="named" resultType="b.OrderRow">SELECT n FROM t WHERE s = 'GONE' OR p = 'OPEN' OR x = 'nothing'</select>
  <select id="pair" resultType="b.OrderRow">SELECT n FROM t WHERE c = #{filter.left.code} AND m = #{filter.right.name} AND s = #{since}
    AND k IN <foreach collection="filter.kids" item="k">#{k.x}</foreach></select>
  <select id="deep" resultType="b.OrderRow">SELECT n FROM t WHERE d = #{filter.inner.deep}</select>
  <resultMap id="kidMap" type="b.Kid"><result property="x" column="x"/></resultMap>
  <resultMap id="treeMap" type="b.Tree"><collection property="kids" resultMap="kidMap"/></resultMap>
  <select id="tree" resultMap="treeMap">SELECT x FROM t</select>
  <select id="search" resultType="b.OrderRow"><bind name="pattern" value="'%' + filter.memo + '%'"/>SELECT n FROM t WHERE m LIKE #{pattern}</select>
  <resultMap id="rowCtor" type="b.ImmutableRow"><constructor><arg javaType="String" column="v"/></constructor></resultMap>
  <select id="one" resultMap="rowCtor">SELECT v FROM t</select>
  <select id="paged" resultType="b.OrderRow">SELECT n FROM t WHERE m = #{param1.memo}</select>
  <sql id="kidX">#{kk.x}</sql>
  <select id="inc" resultType="b.OrderRow">SELECT n FROM t WHERE k IN <foreach collection="g.kids" item="kk"><include refid="kidX"/></foreach></select>
  <resultMap id="autoKid" type="b.AutoKid" autoMapping="false"><result property="used" column="u"/></resultMap>
  <resultMap id="autoHolder" type="b.AutoHolder"><association property="child" resultMap="autoKid"/></resultMap>
  <select id="held" resultMap="autoHolder">SELECT u, unused FROM t</select>
  <resultMap id="inlineHolder" type="b.AutoHolder"><association property="child" javaType="b.AutoKid" autoMapping="false">
    <result property="used" column="u"/></association></resultMap>
  <select id="inline" resultMap="inlineHolder">SELECT u, unused FROM t</select>
  <select id="dashed" resultType="b.Staged">SELECT '--' AS x FROM t WHERE phase = 'OPEN'</select>
  <resultMap id="handledMap" type="b.OrderRow"><result property="n" column="n" typeHandler="b.TagHandler"/>
    <result property="x" column="x" typeHandler="org.apache.ibatis.type.ArrayTypeHandler"/></resultMap>
  <resultMap id="handledArgMap" type="b.ImmutableRow"><constructor><arg column="v" javaType="String" typeHandler="b.TagHandler"/></constructor></resultMap>
  <select id="handled" resultMap="handledMap">SELECT n FROM t WHERE t = #{tag,
    typeHandler=b.TagHandler} AND k IN <foreach collection="tags" item="t">#{t, typeHandler=b.LoopHandler}</foreach></select>
</mapper>''',
    'backend/src/test/java/b/OrdersTest.java': '''package b;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
class OrdersTest {
  void creates() { post("/api/orders/{id}", String.valueOf(1)); }
  void missing() { get("/api/removed"); }
  void file(String name) { get("/files/" + name); get("/files/a/b.png"); }
  void both() { post("/api/orders/{id}", "/api/direct".length()); }  // the URL is the first argument, not the last "/" string
  void stale(String url) { log("/api/direct"); get(url); }  // a string another call took is not the next request's URL
  static void log(String s) {}
  void unused(String url) { String other = "/api/direct"; get(url); }  // a string kept in a variable nobody passes
  void kept() { String url = "/api/orders/{id}"; post(url, 1); }  // the variable passed is the URL
  // a request class of the test: its constructor gives the verb, and the address comes from where it is made
  static class Deferred extends org.springframework.mock.web.MockHttpServletRequest {
    Deferred(Object c) { this(c, "/api/orders/" + 7); }
    Deferred(Object c, String path) { super(c, "POST", path); }
    Deferred(Object c, String path, java.util.function.Consumer<Runnable> k) { this(c, path); } }
  void deferredRef(java.util.List<Runnable> l) { new Deferred(null, "/api/orders/{id}", l::add); }  // (javac checks l for null)
  void deferredLambda(java.util.List<Runnable> l) { String p = "/api/orders/{id}"; java.util.function.Supplier<Object> s = () -> new Deferred(null, p, l::add); s.get(); }
  void deferred() { new Deferred(null); }
  void deferredAt() { new Deferred(null, "/api/orders/{id}"); }
  // an address a branch may change: both reach the lambda; one a later statement replaces: only the last
  void deferredEither(boolean b, java.util.List<Runnable> l) { String p = "/api/orders/{id}"; if (b) { p = "/api/direct"; } String q = p;
    java.util.function.Supplier<Object> s = () -> new Deferred(null, q, l::add); s.get(); }
  void deferredSeq(java.util.List<Runnable> l) { String p = "/api/orders/{id}"; p = "/api/direct"; String q = p;
    java.util.function.Supplier<Object> s = () -> new Deferred(null, q, l::add); s.get(); }
  void checked(String url) { check("/api/direct"); get(url); }  // a string an Object parameter took
  static void check(Object o) {}
  // an Object argument made from something else is not the URL; a URI made from it is
  void valued(Object id) { post("/api/orders/{id}", String.valueOf(id)); }
  void fromMap(java.util.Map<String, Object> m) { post("/api/orders/{id}", m.get("k")); }
  void uri() { get(java.net.URI.create("/api/direct")); }
  // a parameterized test gets its URLs from @ValueSource
  @org.junit.jupiter.params.provider.ValueSource(strings = {"/api/orders/{id}", "not a path"}) void each(String path) { post(path, 1); }
  // a string an earlier statement left (an Object parameter it did not take) is no URL; a helper given another
  // argument does not take the URL
  void afterCheck(Object actual) { same("/api/removed", actual); get("/api/direct"); }
  static void same(Object a, Object b) {}
  void normed(String id) { post("/api/orders/{id}", norm(id)); }
  static String norm(String s) { return s; }
  String frame() { return "data:x\\r\\n"; }  // a carriage return in a string must not end the extractor's row
}''',
    'mock-112/src/main/java/m/MockCtrl.java': '''package m;
import org.springframework.web.bind.annotation.*;
@RequestMapping("/mock-112")
class MockCtrl {
  @GetMapping("/incidents/{id}") String one(@PathVariable String id) { return id; }
  @PostMapping("/incidents/{id}") void close(@PathVariable String id) {}
  @PostMapping("/photos") void photo() {}
  String self() { return "/mock-112/photos"; }  // its own address
  @GetMapping("") String index() { return ""; }
  String home() { return "/mock-112/"; }  // the page itself, with or without the last slash, not every route under it
  String home2() { return "/mock-112"; }
  @GetMapping("/incidents") String list() { return ""; }
  // a prefix compared (a token filter): every route under it, though a route has that path without the slash
  boolean isApi(String p) { return p.startsWith("/mock-112/incidents/"); }
  String photoUrl(String key) { return "/api/orders/" + key; }  // the backend's: a request to it
}''',
    'mock-112/src/main/resources/static/app.js': '''const BASE = '';
const note = () => fetch(BASE + '/mock-112/incidents/1', { note: 'a))', method: 'POST' });  // brackets in a string
async function api(method, path) { return fetch(BASE + path, { method }); }
async function load(id) { return api('GET', `/mock-112/incidents/${id}`); }
async function upload() {
  return fetch(BASE + '/mock-112/photos', { body: JSON.stringify({ a: 1 }),
    method: 'POST' });  // the options hold parentheses before the method
}
const peek = () => fetch(BASE + '/mock-112/incidents/2', {  // don't post: a quote in a comment
  cache: 'no-store' });
const send = () => fetch(BASE + '/mock-112/photos', { method: 'POST' });''',
    'backend/src/test/java/b/FakePhase.java': 'package b; enum FakePhase { OPEN }',  # a test's enum: not the SQL's
    'backend/src/test/java/b/FakeCtrl.java': '''package b;
import org.springframework.web.bind.annotation.*;
class FakeCtrl { @GetMapping("/api/one") String one() { return ""; } @GetMapping("/api/test-only") String only() { return ""; } }''',
    'mock-112/src/test/java/m/MockCtrlTest.java': '''package m;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
class MockCtrlTest { void photo() { post("/mock-112/photos"); } void page() { get("/mock-112/app.js"); } }''',
    'backend/src/main/java/b/Adapter.java': '''package b;
// another module's address: the verb of the HTTP call in the same method, else every verb as a guess
class Adapter { String base; org.springframework.web.client.RestTemplate rest;
  String one(String id) { return rest.getForObject(base + "/mock-112/incidents/" + id, String.class); }
  void close(String id) { rest.exchange(base + "/mock-112/incidents/" + id, org.springframework.http.HttpMethod.POST, null, String.class); }
  String link(String id) { return base + "/mock-112/incidents/" + id; }
  // an HttpMethod read with no HTTP call names the address; java.net.http sends GET by default and method("POST", ...)
  // as written; a helper of the same class that makes the call is the call
  String onlyVerb(String id) { org.springframework.http.HttpMethod m = org.springframework.http.HttpMethod.GET; return base + "/mock-112/incidents/" + id; }
  void netGet(String id) throws Exception { java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
      java.net.URI.create(base + "/mock-112/incidents/" + id)).build(), java.net.http.HttpResponse.BodyHandlers.discarding()); }
  Object netPost(String id) { return java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/mock-112/incidents/" + id))
      .method("POST", java.net.http.HttpRequest.BodyPublishers.noBody()).build(); }
  void viaHelper(String id) { postIt(base + "/mock-112/incidents/" + id); }
  private void postIt(String url) { rest.postForObject(url, null, String.class); }
  // a call to another class that sends is no helper: the address it gives back is named; a request built with
  // method("POST") and one built plain in one method send POST and GET
  Pinger pinger;
  // an address ending in "/" that a sending method joins later is the start of an address, not the page with that path
  String listThen(String id) { String u = base + "/mock-112/incidents/"; return rest.getForObject(u + id, String.class); }
  String linkAfterPing(String id) { pinger.ping("x"); return base + "/mock-112/incidents/" + id; }
  void both(String id) throws Exception {
    java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/mock-112/incidents/" + id)).method("POST", java.net.http.HttpRequest.BodyPublishers.noBody()).build();
    java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/mock-112/incidents/" + id)).build(); } }
class Pinger { org.springframework.web.client.RestTemplate rest; void ping(String url) { rest.postForObject(url, null, String.class); } }''',
    'mock-112/src/main/java/m/Sender.java': '''package m;
class Sender { void send(String url) { log(); } void log() {} }''',
    'brain/code-map/requests-to-runtime-urls.tsv': '''# from\tto\twhy
mock-112/src/main/java/m/Sender.java#Sender.send\troute:POST /api/orders/{}\tthe address is in a config file
mock-112/src/main/java/m/Sender.java#Sender.gone\troute:POST /api/orders/{}\tthis method was deleted
''',
    'backend/src/main/java/b/Ctrl.java': '''package b;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
class Ctrl {
  @GetMapping("/api/things/events") void all() {}
  @GetMapping("/api/things/{id}") void detail(String other, @PathVariable UUID id) {}
  @GetMapping("/api/things/{id}/events") void one() {}
  @GetMapping("/api/named/events") void namedAll() {}
  @GetMapping("/api/named/{id}") void named(@PathVariable("id") UUID thing) {}
  @GetMapping("/api/words/events") void wordAll() {}
  @GetMapping("/api/words/{id}") void word(@PathVariable String id, UUID other) {}
  @GetMapping("/api/lone/{id}/events") void lone(@PathVariable UUID id) {}
  @GetMapping("/api/lone/all/events") void loneAll() {}
  @GetMapping("/api/only/events") void only() {}
  @GetMapping("/api/direct") void direct() {}
  @GetMapping("/tiles/styles/{id}.json") void style() {}
  @GetMapping("/files/**") void file() {}
}''',
    # Kotlin's names: a constructor's default-value lambda is _init_$lambda$0; the block of `val store by lazy {}` is
    # store_delegate$lambda$0, run by getStore. Android makes a Service (and an Activity, a Worker) itself
    'android/app/src/main/java/a/Kt.java': '''package a;
class Kt { private final Object store$delegate;
  Kt(java.util.function.Supplier<String> s) { store$delegate = null; }
  Kt() { this(Kt::_init_$lambda$0); }
  private static String _init_$lambda$0() { return Ids.id(); }
  public Object getStore() { return store$delegate; }
  private static Object store_delegate$lambda$0(Kt k) { return Ids.other(); }
}
class Ids { static String id() { return ""; } static String other() { return ""; } }
class Svc extends android.app.Service { public Svc() {} }
class Host { void listen() { new android.app.Service() { }; } }  // our code makes this one: no framework entry
class Clock2 { Clock2() {}
  Clock2(String s) {
    Runnable r = () -> Ids.id();  // a lambda without parameters belongs to the constructor around it, not to Clock2()
  }
}
// Kotlin's numbered lambda/method-ref classes (Foo$2) hold a cached INSTANCE field: not a value node; a real object's INSTANCE is
class RefHost {
  RefHost(int a) { var r = new Object() { static final Object INSTANCE = Ids.id(); }; Object x = r.INSTANCE; }
  RefHost(String s) { var r = new Object() { static final Object INSTANCE = Ids.other(); }; Object x = r.INSTANCE; }
}
class RefHost$9 { static final Object INSTANCE = Ids.id(); }
class RealObj {
  static final RealObj INSTANCE = new RealObj();
  void work() { var r = new Object() { static final Object INSTANCE = Ids.other(); }; Object x = r.INSTANCE; }
  static Object useObj() { return INSTANCE; }
}
// Kotlin's SAM wrapper class ($sam$...$0) for a Java library interface: no source of ours, not a node
class SamHost$sam$lib_OnDone$0 { SamHost$sam$lib_OnDone$0(Object fn) {} public void onDone(Object v) {} }
class SamHost { void start() { new SamHost$sam$lib_OnDone$0(null).onDone(null); } }''',
    # Room writes NoteDao_Impl (outside our sources): its methods run the DAO's, and the adapter it inserts with reads the entity
    'android/app/src/main/java/a/Note.java': '''package a;
enum SyncState { ACKED, PENDING }
enum OtherState { ACKED, LOCAL }
interface NoteDao {
  void upsert(Note n);
  Note find(String id);
  @androidx.room.Query("SELECT COUNT(*) FROM t WHERE\\n"
      + "(request_method = 'POST' AND request_path = '/mock-112/incidents/7')\\n"
      + "OR (request_method = 'GET' AND request_path LIKE '/api/things/%')\\n"
      + "AND status IN ('ACKED', 'PENDING') -- 'LOCAL'")
  int countPending(String id);
  @androidx.room.Query("SELECT 1 FROM t WHERE status = 'ACKED'")
  int countByState(SyncState s);
}
class Note { Note(String m) {} String getMemo() { return ""; } }''',
    'android/app/build/generated/a/NoteDao_Impl.java': '''package a;
public final class NoteDao_Impl implements NoteDao {
  private final androidx.room.EntityInsertAdapter<Note> adapter;
  public NoteDao_Impl() { adapter = new androidx.room.EntityInsertAdapter<Note>() { public void bind(Object s, Note n) { n.getMemo(); } }; }
  public void upsert(Note n) { adapter.insert(n); }
  public Note find(String id) { return new Note(id); }
  public int countPending(String id) { return 0; }
  public int countByState(SyncState s) { return 0; }
}''',
    # Kotlin compiles a string template to the same bytecode as Java's +
    'android/app/src/main/java/a/Tile.java': '''package a;
class Tile {
  String style(String id) { return "/tiles/styles/" + id + ".json"; }
  boolean isTile(String url) { return url.startsWith("/tiles/"); }
  boolean isOrder(String e) { return e.equals("/api/orders/7"); }  // a backend address compared: named, not requested
  boolean isPost(String m, String e) { return m.equals("POST") && e.equals("/mock-112/incidents/7"); }  // with the verb on its line
  String image() { return "/images/logo.png"; }
}''',
    # like Kotlin (no declaration lines): a stored field that is no value ends what the next value is made of
    'android/app/src/main/java/a/Dims.java': '''package a;
class Sizes { static final int WIDTH = Dims.size(); }
class Dims { static int size() { return 1; } static int tail() { return 2; }
  private static int cached = Sizes.WIDTH;
  static final int LAST = tail();
}''',
    # Compose keeps a lambda that captures nothing in a static field, given by a getter: the getter runs that lambda
    'android/app/src/main/java/a/ComposableSingletons$ScreenKt.java': '''package a;
class ComposableSingletons$ScreenKt {
  private static Runnable lambda$12; private static Runnable lambda$_7;
  static { lambda$12 = ComposableSingletons$ScreenKt::lambda_12$lambda$0; lambda$_7 = ComposableSingletons$ScreenKt::lambda__7$lambda$0; }
  public final Runnable getLambda$12$app_debug() { return lambda$12; }
  public final Runnable getLambda$_7$app_debug() { return lambda$_7; }
  private static void lambda_12$lambda$0() { Dims.tail(); }
  private static void lambda__7$lambda$0() { Dims.size(); }
  private static void lambda_3$lambda$0() { lambda$_7.run(); }  // a lambda in a lambda reads the field itself
}
class Screen { void show() { new ComposableSingletons$ScreenKt().getLambda$12$app_debug().run(); } }''',
    'frontend/src/stream.ts': '''const base = (): string => '/api';
export const direct = () => fetch('/api/direct');
export const one = (id: string, impl?: typeof fetch) => open(`${base().replace(/x/, '')}/things/${encodeURIComponent(id)}/events`, impl);
export const all = () => open(`${base()}/things/events`);
async function open(url: string, fetchImpl = fetch) { await fetchImpl(url, { headers: {} }); }
export const detail = (id: string) => fetch(`/api/things/${id}`);
export const named = (id: string) => fetch(`/api/named/${id}`);
export const word = (id: string) => fetch(`/api/words/${id}`);
export const lone = (id: string, kind: string) => fetch(`/api/lone/${id}/${kind}`);
export const only = (id: string) => fetch(`/api/only/${id}`);
export const login = () => fetch(new URL('/realms/token', 'http://idp'));
const apiClient = { get: (p: string) => fetch(p) };
export const byClient = () => apiClient.get('/api/direct');  // our client: a request
const cacheByClient = new Map<string, string>();
export const notHttp = () => cacheByClient.get('/api/words/x');  // a Map's get, though its name has "client": no request
const client = { get(key: string) { return key; } };
export const lookupCache = () => client.get('/api/direct');  // our own object, but no Promise: not HTTP
// an object that implements an interface with a shorthand property; a top-level const that is not exported
interface Api { load(): Promise<Response>; }
function createApi(): Api { const load = () => fetch('/api/named/1'); return { load }; }
const real = createApi();
export const page = () => real.load();
''',
    # a function used without calling it: an argument, a handler, a shorthand property, a destructured member
    'frontend/src/values.tsx': '''const isRow = (x: number) => x > 0;
const api = { close: () => 1, open: () => 2 };
export const rows = (xs: number[]) => xs.filter(isRow);
export const View = () => <button onClick={api.close} />;
export const bundle = () => { const made = { isRow }; return made; };
export const unpack = () => { const { open } = api; return open(); };
export type Row = typeof isRow;
export { isRow as renamed };
''',
    # a value that a library makes from our function: a store, a lazily loaded page
    'frontend/node_modules/zustand/index.d.ts': '''type Hook<T> = { <U>(pick: (s: T) => U): U; getState(): T };
export function create<T>(): (init: (set: (part: Partial<T>) => void) => T) => Hook<T>;''',
    'frontend/src/store.ts': '''import { create } from 'zustand';
type State = { n: number; up: () => void; reset?: () => void };
const next = () => 1;
export const useCount = create<State>()((set) => ({ n: 0, up: () => set({ n: next() }), reset() { set({ n: 0 }); } }));
export const useUp = () => useCount((s) => s.up);
export const clear = () => useCount.getState().reset?.();
export const read = () => { const { n, reset } = useCount.getState(); return [n, useCount((s) => s.n), reset]; };
''',
    # an HTTP library's client sends; another library's client that gives a Promise (a cache) does not, nor does our
    # own async cache; an implementation given by name ({ load: loadImpl }); a destructured top-level const; typeof
    'frontend/node_modules/axios/index.d.ts': 'export interface AxiosInstance { get(url: string): Promise<unknown>; }\nexport function create(): AxiosInstance;',
    'frontend/node_modules/idb-cache/index.d.ts': 'export function open(): { get(key: string): Promise<string> };',
    'frontend/src/useStore.ts': "import type { Store } from './more';\nimport { direct } from './stream';\nexport const mine: Store = { load: direct };\n",
    'frontend/src/more.ts': '''import { create } from 'axios';
import { open } from 'idb-cache';
const httpClient = create();
export const viaAxios = () => httpClient.get('/api/direct');
const cacheClient = open();
export const readCache = () => cacheClient.get('/api/words/x');
const ownCacheClient = { get: async (key: string) => key };
export const readOwn = () => ownCacheClient.get('/api/words/y');
export interface Store { load(): Promise<Response>; }
function createStore(): Store { const loadImpl = () => fetch('/api/named/2'); return { load: loadImpl }; }
import { direct } from './stream';
export const other: Store = { load: direct };  // a function of another file
const store = createStore();
export const page2 = () => store.load();
const CONFIG = { limit: 3 };
const { limit: LIMIT } = CONFIG;
export function readLimit() { return LIMIT; }
export type Shape = keyof typeof CONFIG;
export function colorsA() { const visit = (x: number) => helperA(x); return visit(1); }  // two local functions of one name
export function colorsB() { const visit = (x: number) => x; return visit(2); }
export const suite = [() => { function Tile() { return helperA(1); } return Tile(); },  // two in unnamed callbacks: told by their line
  () => { function Tile() { return 2; } return Tile(); }];
export function Tile() { return 3; }  // a top-level one keeps its name: wiki pages link to it
export const useTile = () => Tile();
function helperA(x: number) { return x; }
export const typed = (x: typeof CONFIG) => x;
export const pairs = Object.entries(CONFIG).map(([k, v]) => k + v);  // a parameter's names are no values
''',
    'frontend/node_modules/react/index.d.ts': 'export function lazy<T>(load: () => Promise<{ default: T }>): T; export function useCallback<T extends Function>(cb: T, deps: readonly unknown[]): T; export class Component<P = {}, S = {}> { props: P; state: S; }',
    'frontend/src/limits.ts': '''export const MAX_PHOTOS = 5;
export const LABELS = { open: 'Open' } as const;
export const api = { load: () => 1 };
export const keys = { all: ['k'] as const, one: (id: string) => ['k', id] };
export const toLabel = (k: keyof typeof LABELS) => LABELS[k];
const LOCAL = 2;
export const TOTAL = MAX_PHOTOS * LOCAL;
export const UNUSED = 7;
export const ALL = ['a', 'b'];
export const SOME = ALL.filter((x) => x !== 'a');  // data made with a callback: a value, not a function
export function makeApi(n: number) { return { get: () => n }; }
export const made = makeApi(MAX_PHOTOS);  // a value made by a call: the value calls it
export const settings = { MAX_PHOTOS };''',
    'frontend/src/usesLimits.ts': '''import { MAX_PHOTOS, LABELS, api, TOTAL, keys, SOME, made } from './limits';
export const allKeys = () => keys.all;
export function canAdd(n: number) { return n < MAX_PHOTOS && api.load() > 0; }
export const title = () => LABELS.open + TOTAL;
export const some = () => SOME.length + made.get();''',
    # a hook hands its functions back in an object: { save }, { again: refresh }, { run: inner.run }, { notify } (useCallback)
    'frontend/src/useBoard.ts': '''import { useCallback } from 'react';
function useInner() { function run() { return 3; } return { run }; }
export function useBoard() { const inner = useInner(); const save = (n: number) => n; function refresh() { return 1; }
  const notify = useCallback((id: string) => refresh() + id.length, []);
  return { save, refresh, again: refresh, run: inner.run, notify }; }
export function Board() { const b = useBoard(); b.save(1); b.notify('a'); return b.again() + b.run(); }
export function DestructuredBoard() { const { save, again: runAgain, notify } = useBoard();
  function apply() { notify('b'); return save(1) + runAgain(); } return apply(); }
interface Row { id: string; label: string }  // data, not functions: a value copied from one is no call
export function pick(r: Row) { const rid = r.id; const other: Row = { id: rid, label: rid }; return other.label; }
''',
    'frontend/src/lazy.tsx': '''import { lazy, Component } from 'react';
const Page = lazy(() => import('./values').then(({ View }) => ({ default: View })));
export const Route = () => <Page />;
export class Boundary extends Component {  // a class component: React calls its render and lifecycle methods
  static getDerivedStateFromError() { return {}; }
  componentDidCatch() { log(); }
  render() { return null; }
  helper() { return 1; }
}
function log() {}
export const Shell = () => <Boundary />;
''',
    # JSX callback passed to our component: props function declaration -> implementation (not inline arrow, non-callable prop, or test fake)
    'frontend/src/memo.tsx': '''export type MemoProps = { title: string; onSubmit: () => void; onExtra?: () => void; data?: unknown };
export function MemoSection({ onSubmit, onExtra: triggerExtra }: MemoProps) {
  function handleClick() { onSubmit(); triggerExtra?.(); }
  return <button onClick={handleClick} />;
}
''',
    'frontend/src/workspace.tsx': '''import { MemoSection } from './memo';
const api = { extra: () => 1 };
function inlineHelper() {}
export function Workspace() {
  const handleSubmit = () => 1;
  return <div>
    <MemoSection title="a" onSubmit={handleSubmit} onExtra={api.extra} data={handleSubmit} />
    <MemoSection title="b" onSubmit={() => inlineHelper()} />
  </div>;
}
''',
    'frontend/src/memo.test.tsx': '''import { MemoSection } from './memo';
function fakeSubmit() {}
export const testRender = () => <MemoSection title="t" onSubmit={fakeSubmit} />;
''',
    'backend/src/main/java/b/ThingMapper.java': '''package b;
interface ThingMapper { int find(String id); int find(int id); void save(); default void twice() { save(); } }''',
    'backend/src/main/resources/mapper/ThingMapper.xml': '''<?xml version="1.0" encoding="UTF-8" ?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="b.ThingMapper">
  <sql id="cols">id, name</sql>
  <resultMap id="thing" type="b.Thing"><collection property="tags" select="b.TagMapper.tags"/></resultMap>
  <select id="find" resultMap="thing">
    SELECT <include refid="cols"/> FROM thing
    <if test="id != null">WHERE id = #{id}</if>
  </select>
  <update id="save">UPDATE thing SET n = 1</update>
</mapper>''',
    'backend/src/main/resources/mapper/TagMapper.xml': '''<mapper namespace="b.TagMapper">
  <select id="tags">SELECT <include refid="b.ThingMapper.cols"/> FROM tag</select>
</mapper>''',
    'backend/src/main/resources/logback.xml': '<configuration/>',
}
with tempfile.TemporaryDirectory() as repo:
    for f, text in FILES.items():
        os.makedirs(os.path.dirname(os.path.join(repo, f)), exist_ok=True)
        with open(os.path.join(repo, f), 'w') as out:
            out.write(text)
    stubs = [os.path.join(repo, f) for f in FILES if f.startswith('stub/')]
    lib = os.path.join(repo, 'lib')
    subprocess.run(['javac', '-d', lib, *stubs], check=True)
    for src, out in (('backend/src/main', build.BE[0][0]), ('backend/src/test', build.BE[0][1]), ('android/app/src/main', build.AN[0][0]),
                     ('mock-112/src/main', build.MOCK[0][0]), ('mock-112/src/test', build.MOCK[0][1])):
        java = [os.path.join(repo, f) for f in FILES if f.endswith('.java') and (f.startswith(src) or src == 'android/app/src/main' and f.startswith('android/app/build/'))]
        subprocess.run(['javac', '-g', '-parameters', '-cp', lib, '-d', os.path.join(repo, out), *java], check=True)
    subprocess.run(['git', '-C', repo, 'init', '-q'], check=True)
    build.compile_jvm = lambda _: None  # the classes are compiled above, without Gradle
    db = os.path.join(repo, 'm.db')
    build.build(repo, db, ts)
    got = set(sqlite3.connect(db).execute("select src, dst, certainty from edges where kind='requests'"))
    # a backend test requests the route it posts to (its request for a route that is not there is no finding);
    # a request written by hand joins what cannot be read, and is dropped when one end is gone
    orders = {('backend/src/test/java/b/OrdersTest.java#OrdersTest.creates()', 'route:POST /api/orders/{}', 'certain'),
              ('mock-112/src/main/java/m/Sender.java#Sender.send(String)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.file(String)', 'route:GET /files/**', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.both()', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.each(String)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.kept()', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.valued(Object)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.fromMap(Map)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.uri()', 'route:GET /api/direct', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.afterCheck(Object)', 'route:GET /api/direct', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.normed(String)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.Deferred.<init>(Object)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.deferredAt()', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.deferredRef(List)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.deferredLambda(List)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/test/java/b/OrdersTest.java#OrdersTest.deferredEither(boolean,List)', 'route:POST /api/orders/{}', 'certain'),
              ('backend/src/main/java/b/Adapter.java#Adapter.one(String)', 'route:GET /mock-112/incidents/{}', 'certain'),
              ('backend/src/main/java/b/Adapter.java#Adapter.close(String)', 'route:POST /mock-112/incidents/{}', 'certain'),
              ('mock-112/src/main/resources/static/app.js', 'route:GET /mock-112/incidents/{}', 'certain'),
              ('mock-112/src/main/resources/static/app.js', 'route:POST /mock-112/photos', 'certain'),
              ('mock-112/src/test/java/m/MockCtrlTest.java#MockCtrlTest.photo()', 'route:POST /mock-112/photos', 'certain'),
              ('mock-112/src/test/java/m/MockCtrlTest.java#MockCtrlTest.page()', 'mock-112/src/main/resources/static/app.js', 'certain')}
    assert orders <= got, orders - got
    assert not any('deferredSeq' in s for s, d, c in got), [x for x in got if 'deferredSeq' in x[0]]
    assert not {e for e in got if e[0].endswith(('Adapter.one(String)', 'Adapter.close(String)')) and e not in orders}, got
    assert not {e for e in got if '#OrdersTest.stale' in e[0] or e[0].endswith(('#OrdersTest.unused(String)', '#OrdersTest.checked(String)')) or (e[0].endswith('both()') and e not in orders)}, got
    got -= orders
    S = 'frontend/src/stream.ts#'
    assert not [e for e in got if e[0] in (S + 'notHttp', S + 'lookupCache')], got
    fe = set(sqlite3.connect(db).execute("select src, dst, kind from edges where src like 'frontend/src/stream.ts#%'"))
    assert {(S + 'Api.load', S + 'load', 'call'), (S + 'real', S + 'createApi', 'call'), (S + 'page', S + 'real', 'reads'),
            (S + 'page', S + 'Api.load', 'call')} <= fe, sorted(e for e in fe if 'load' in e[1] or 'real' in e[1] or 'Api' in e[1])
    want = {(S + 'direct', 'route:GET /api/direct', 'certain'),              # fetch itself
            (S + 'byClient', 'route:GET /api/direct', 'certain'),
            (S + 'one', 'route:GET /api/things/{}/events', 'certain'),       # fetch in a function that is given the URL:
            (S + 'all', 'route:GET /api/things/events', 'certain'),          # the caller that wrote the URL is the client
            # (and not /api/things/{}: Spring serves a literal word by the route that has it)
            # a UUID is never the word "events", a String may be
            (S + 'detail', 'route:GET /api/things/{}', 'certain'), (S + 'named', 'route:GET /api/named/{}', 'certain'),
            (S + 'word', 'route:GET /api/words/{}', 'certain'), (S + 'word', 'route:GET /api/words/events', 'guess'),
            # no route is sure to serve these calls, so no UUID rules the others out
            (S + 'lone', 'route:GET /api/lone/{}/events', 'guess'), (S + 'lone', 'route:GET /api/lone/all/events', 'guess'),
            (S + 'only', 'route:GET /api/only/events', 'guess'),
            ('android/app/src/main/java/a/Tile.java#Tile.style(String)', 'route:GET /tiles/styles/{}.json', 'certain')}
    want |= {(f'backend/src/main/java/b/Adapter.java#Adapter.{m}(String)', f'route:{vb} /mock-112/incidents/{{}}', 'certain')
             for m, vb in (('netGet', 'GET'), ('netPost', 'POST'), ('viaHelper', 'POST'), ('both', 'POST'), ('both', 'GET'), ('listThen', 'GET'))}
    want.add(('mock-112/src/main/resources/static/app.js', 'route:POST /mock-112/incidents/{}', 'certain'))  # note()
    want.add((S + 'load', 'route:GET /api/named/{}', 'certain'))  # createApi's load
    want |= {('frontend/src/more.ts#viaAxios', 'route:GET /api/direct', 'certain'),
             ('frontend/src/more.ts#loadImpl', 'route:GET /api/named/{}', 'certain')}
    assert got == want, f'missing {sorted(want - got)}\nextra {sorted(got - want)}'
    # backend code that writes down the address of its own route: a prefix, a comparison, a built path (not the route
    # that has a literal word where the path has a value), and not a pattern that covers every route; never a test's string
    named = {(s.split('#')[1], d) for s, d in sqlite3.connect(db).execute("select src, dst from edges where kind='names-address'")}
    assert ('Tile.isOrder(String)', 'route:POST /api/orders/{}') in named, named
    assert {d for s, d in named if s.startswith("Tile.isPost(")} == {"route:POST /mock-112/incidents/{}"}, named
    # Room @Query SQL: '/api/...' paths with verb on the same line, and LIKE '/api/things/%' prefix
    assert {d for s, d in named if s.startswith("NoteDao.countPending(")} == {
        'route:POST /mock-112/incidents/{}', 'route:GET /api/things/events',
        'route:GET /api/things/{}', 'route:GET /api/things/{}/events'}, {x for x in named if x[0].startswith('NoteDao.')}
    named = {x for x in named if not x[0].startswith(('Tile.', 'NoteDao.'))}
    assert named == {('Links.link(String)', 'route:GET /files/**'), ('Links.isStyle(String)', 'route:GET /tiles/styles/{}.json'),
                     ('Links.word(String)', 'route:GET /api/words/{}'), ('Links.events()', 'route:GET /api/words/events'),
                     ('Links.endpoint()', 'route:POST /api/orders/{}'), ('MockCtrl.self()', 'route:POST /mock-112/photos'),
                     ('MockCtrl.home()', 'route:GET /mock-112'), ('MockCtrl.home2()', 'route:GET /mock-112'),
                     ('MockCtrl.isApi(String)', 'route:GET /mock-112/incidents/{}'), ('MockCtrl.isApi(String)', 'route:POST /mock-112/incidents/{}'),
                     ('MockCtrl.photoUrl(String)', 'route:POST /api/orders/{}'), ('Adapter.link(String)', 'route:GET /mock-112/incidents/{}'),
                     ('Adapter.link(String)', 'route:POST /mock-112/incidents/{}'),
                     ('Adapter.onlyVerb(String)', 'route:GET /mock-112/incidents/{}'), ('Adapter.onlyVerb(String)', 'route:POST /mock-112/incidents/{}'),
                     ('Codes.PAGE', 'route:GET /api/direct'), ('Codes.URLS', 'route:GET /api/direct'),
                     ('Adapter.linkAfterPing(String)', 'route:GET /mock-112/incidents/{}'), ('Adapter.linkAfterPing(String)', 'route:POST /mock-112/incidents/{}')}, named
    sent = {(s.split('#')[1], d) for s, d in sqlite3.connect(db).execute("select src, dst from edges where kind='requests' and src like '%#Adapter.%'")}
    assert sent >= {('Adapter.netGet(String)', 'route:GET /mock-112/incidents/{}'), ('Adapter.netPost(String)', 'route:POST /mock-112/incidents/{}'),
                    ('Adapter.viaHelper(String)', 'route:POST /mock-112/incidents/{}')} and not {
        x for x in sent if x[0].startswith(('Adapter.net', 'Adapter.via')) and x[1].split()[0].split(':')[1] != {'netGet(String)': 'GET'}.get(x[0][8:], 'POST')}, sent
    assert {('Adapter.both(String)', 'route:GET /mock-112/incidents/{}'), ('Adapter.both(String)', 'route:POST /mock-112/incidents/{}')} <= sent, sent
    peek = set(sqlite3.connect(db).execute("select dst from edges where kind='requests' and src like '%app.js' and line = 9"))
    assert peek == {('route:GET /mock-112/incidents/{}',)}, peek
    note = {d for (d,) in sqlite3.connect(db).execute("select dst from edges where kind='requests' and src like '%app.js' and dst like '%incidents/{}'")}
    assert note == {'route:POST /mock-112/incidents/{}', 'route:GET /mock-112/incidents/{}'}, note  # (GET: load)
    # a module with no Java sources (a repo without mock-112) gives no constants, not a failure
    empty = tempfile.mkdtemp()
    subprocess.run(['java', os.path.join(os.path.dirname(os.path.abspath(build.__file__)), 'JavaConstants.java'), os.path.join(empty, 'c.tsv'), empty], check=True)
    assert open(os.path.join(empty, 'c.tsv')).read() == ''
    calls = lambda s: {d.split('#')[1] for (d,) in sqlite3.connect(db).execute("select dst from edges where kind='call' and src like ?", ('%#' + s + '%',))}
    # JSON reads the type a handler returns and its own supertypes, not a sibling below a shared interface;
    # it leaves an ignored property alone (its setter and the class inside it); it makes an object with its @JsonCreator
    # a handler that returns ResponseEntity<?> returns what it gives ok(...) or body(...)
    assert {'OneView.getA()', 'Hidden.getX()'} <= calls('Orders.wild(') and 'ListView.getB()' not in calls('Orders.wild('), calls('Orders.wild(')
    # what a handler puts in the Map it returns is read too
    # what a generic type holds: the Optional a method reference ResponseEntity::ok wraps, the List put in a Map
    assert 'Kept.getK()' in calls('Orders.maybe()') and 'Kept.getK()' in calls('Orders.maybeLocal()'), calls('Orders.maybeLocal()')
    assert 'Kept.getK()' in calls('Orders.nullable()') and 'Kept.getK()' in calls('Orders.lambda()'), calls('Orders.nullable()') | calls('Orders.lambda()')
    assert 'Entried.getE()' in calls('Orders.listOk()') and 'Entried.getE()' in calls('Orders.fieldList()'), calls('Orders.fieldList()')
    assert 'Secretive.getToken()' not in calls('Orders.leak()') and 'GenBody.setField(String)' in calls('Orders.gen('), calls('Orders.gen(')
    assert 'Built.getB2()' in calls('Orders.helped()') and 'Helper.getConfig()' not in calls('Orders.helped()'), calls('Orders.helped()')
    assert build.split_params('<T:Ljava/lang/Object;>(TT;Lb/Body;') == ['Ljava/lang/Object;', 'Lb/Body;']  # a generic method's
    assert 'Built.getB2()' in calls('Orders.built()') and 'Entried.getE()' in calls('Orders.entries()'), calls('Orders.built()') | calls('Orders.entries()')
    assert 'Factored.of(String)' in calls('Orders.factory(') and 'Factored.<init>()' not in calls('Orders.factory('), calls('Orders.factory(')
    got = {c for c in calls('OrderMapper.parent(') if '<init>' in c}
    assert got == {'ParentRow.<init>(long)', 'ChildRow.<init>(String,int)'}, got
    assert 'Me.setName(String)' not in calls('Orders.me(') and 'Secret.getKey()' not in calls('Orders.view()'), calls('Orders.me(') | calls('Orders.view()')
    assert 'Payload.getBody()' in calls('Hook.format('), calls('Hook.format(')
    assert 'Payload.getBody()' in calls('Hook.formatAll('), calls('Hook.formatAll(')
    assert 'Multi.helper()' in calls('Multi.<init>(String)') and 'Multi.helper()' not in calls('Multi.<init>(String,String)'), calls('Multi.<init>(String,String)')
    assert {'StartReq.getClockOffsetMs()', 'StartRes.<init>()', 'StartRes.setId(String)', 'StartRes.getId()'} <= calls('Starts.start('), calls('Starts.start(')
    assert {'BaseErr.code()', 'Port.link(String)'} <= calls('ErrUser.'), calls('ErrUser.')
    assert {'Store2.put(String)', 'FakeStore.put(String,int)'} <= calls('StoreUser.c('), calls('StoreUser.c(')
    assert calls('TagUser.t(') == {'Far.tag()'}, calls('TagUser.t(')
    span = list(sqlite3.connect(db).execute("select line, end_line from nodes where id like '%#ByLength.compare(String,String)'"))
    assert len(span) == 1 and span[0][0] == span[0][1], span  # (its one statement, not from the class line)
    assert {'Event.<init>()', 'Event.setKind(String)'} <= calls('Hook.parse(') and 'Event.getKind()' in calls('Hook.dump('), calls('Hook.parse(') | calls('Hook.dump(')
    assert 'Me.setName(String)' not in calls('Orders.me3(') and 'Me.setName(String)' not in calls('Orders.me2(') and 'Secret.getKey()' not in calls('Orders.rec()'), calls('Orders.me2(') | calls('Orders.rec()')
    assert 'WorkerImpl.work()' in calls('Worker.work()'), calls('Worker.work()')
    assert 'Listed.getL()' in calls('Orders.listed()'), calls('Orders.listed()')
    assert 'OneView.getA()' in calls('Orders.bag()') and 'ListView.getB()' not in calls('Orders.bag()'), calls('Orders.bag()')
    assert 'OneView.getA()' in calls('Orders.one()') and 'ListView.getB()' not in calls('Orders.one()'), calls('Orders.one()')
    assert not {'OrderRequest.setHidden(Hidden)', 'Hidden.<init>(String)', 'Hidden.setX(String)'} & calls('Orders.order('), calls('Orders.order(')
    assert 'Parse.deserialize(Object,Object)' in calls('Orders.page('), calls('Orders.page(')
    assert 'Wire.getW()' not in calls('Orders.loose('), calls('Orders.loose(')
    assert 'MakeRequest.<init>(String)' in calls('Orders.make(') and 'MakeRequest.<init>(int)' not in calls('Orders.make('), calls('Orders.make(')
    # MyBatis reads what a <bind> names, and makes a result with the constructor its <constructor> describes
    # MyBatis reads a field's class only when the SQL names the field (filter.inner.deep), and fills the classes its
    # resultType and resultMaps name, not every class inside them
    assert {'OrderFilter.getInner()', 'Inner.getDeep()'} <= calls('OrderMapper.deep(') and 'Inner.getUsed()' not in calls('OrderMapper.deep('), calls('OrderMapper.deep(')
    assert not {'Inner.getUsed()', 'Child.<init>()', 'Child.setX(String)'} & calls('OrderMapper.rows('), calls('OrderMapper.rows(')
    # a value name written in the SQL ('GONE'): the enum value of that name; a guess unless the mapper method's classes
    # hold that enum (a text status column of another table may share the name: duty_shift.status = 'ENDED')
    named = set(sqlite3.connect(db).execute("select dst, certainty from edges where kind='reads' and src like '%OrderMapper.xml#named'"))
    assert {(d.split('#')[1], c) for d, c in named} == {('Status.GONE', 'guess'), ('Status.OPEN', 'guess'), ('Phase.OPEN', 'guess'), ('Tier.OPEN', 'guess')}, named
    # the enum the mapper method's classes hold decides between them
    staged = set(sqlite3.connect(db).execute("select dst, certainty from edges where kind='reads' and src like '%OrderMapper.xml#staged'"))
    assert {(d.split('#')[1], c) for d, c in staged} == {('Phase.OPEN', 'certain')}, staged  # (not a name in a comment)
    # the method takes Phase, but the mapper's rows hold Tier too: either may be the one, a guess
    regrade = set(sqlite3.connect(db).execute("select dst, certainty from edges where kind='reads' and src like '%TierMapper.xml#regrade'"))
    assert {(d.split('#')[1], c) for d, c in regrade} == {('Phase.OPEN', 'guess'), ('Tier.OPEN', 'guess')}, regrade
    tested = set(sqlite3.connect(db).execute("select dst, certainty from edges where kind='reads' and src like '%OrderMapper.xml#tested'"))
    assert {(d.split('#')[1], c) for d, c in tested} == {('Phase.DONE', 'certain')}, tested  # a name in <if test>
    # autoMapping="false": MyBatis fills only the properties the resultMap (and the one it extends) names
    assert {'Picky.<init>()', 'Picky.setUsed(String)'} <= calls('OrderMapper.picky(') and 'Picky.setUnused(String)' not in calls('OrderMapper.picky('), calls('OrderMapper.picky(')
    # (not the inherited setter it does not name; an inner association's class is not limited by the outer's names)
    assert 'PickyKid.setDetail(String)' in calls('OrderMapper.picky(') and 'PickyBase.setBaseUnused(String)' not in calls('OrderMapper.picky('), calls('OrderMapper.picky(')
    # two foreach with the same item name each read their own list; a path goes on through a getter with no field
    assert {'ItemA.getAlpha()', 'ItemB.getBeta()'} <= calls('OrderMapper.twice('), calls('OrderMapper.twice(')
    assert {'FilterIf.getLeft()', 'Left.getCode()'} <= calls('OrderMapper.iface('), calls('OrderMapper.iface(')
    got = {c for c in calls('OrderMapper.mixed(') if '.get' in c}
    assert got == {'Left.getCode()', 'Right.getName()'}, got
    # a name in the SQL is a path from one @Param: filter.left.code is not Right.getCode(), since is not Pair.getSince()
    got = {c for c in calls('OrderMapper.pair(') if c.endswith(')') and '.get' in c}
    assert got == {'Pair.getLeft()', 'Left.getCode()', 'Pair.getRight()', 'Right.getName()', 'Pair.getKids()', 'Kid.getX()'}, got
    assert {'Tree.<init>()', 'Tree.setKids(List)', 'Kid.<init>()', 'Kid.setX(String)'} <= calls('OrderMapper.tree('), calls('OrderMapper.tree(')
    assert 'OrderFilter.getMemo()' in calls('OrderMapper.search(') and 'OrderFilter.getUnused()' not in calls('OrderMapper.search('), calls('OrderMapper.search(')
    assert 'OrderFilter.getMemo()' in calls('OrderMapper.paged('), calls('OrderMapper.paged(')
    assert 'Kid.getX()' in calls('OrderMapper.inc('), calls('OrderMapper.inc(')  # a shared part inside a foreach
    assert 'AutoKid.setUsed(String)' in calls('OrderMapper.inline(') and 'AutoKid.setUnused(String)' not in calls('OrderMapper.inline('), calls('OrderMapper.inline(')
    assert 'AutoKid.setUsed(String)' in calls('OrderMapper.held(') and 'AutoKid.setUnused(String)' not in calls('OrderMapper.held('), calls('OrderMapper.held(')
    dashed = set(sqlite3.connect(db).execute("select dst from edges where kind='reads' and src like '%OrderMapper.xml#dashed'"))
    assert {d.split('#')[1] for (d,) in dashed} == {'Phase.OPEN'}, dashed  # '--' in a string is no comment
    assert 'ImmutableRow.<init>(String)' in calls('OrderMapper.one(') and 'ImmutableRow.<init>(String,String)' not in calls('OrderMapper.one('), calls('OrderMapper.one(')
    # resultMap reads by column name, never by index; SQL and foreach parameters only write
    xml_calls = lambda s: {d.split('#')[1] for (d,) in sqlite3.connect(db).execute("select dst from edges where kind='call' and src like ?", ('%OrderMapper.xml#' + s,))}
    for result_map in ('handledMap', 'handledArgMap'):
        assert xml_calls('resultMap:' + result_map) == {'TagHandler.<init>()', 'TagHandler.getNullableResult(ResultSet,String)',
                                                      'TagHandler.getResult(ResultSet,String)'}, xml_calls('resultMap:' + result_map)
    assert {'TagHandler.<init>()', 'TagHandler.setNonNullParameter(PreparedStatement,int,String,Object)',
            'TagHandler.setParameter(PreparedStatement,int,String,Object)', 'LoopHandler.<init>()',
            'LoopHandler.setNonNullParameter(PreparedStatement,int,String,Object)'} <= xml_calls('handled'), xml_calls('handled')
    assert not any(c.startswith(('TagHandler.get', 'LoopHandler.get')) for c in xml_calls('handled')), xml_calls('handled')
    # a test's own controller is no API of the app: its routes join no route node
    con = sqlite3.connect(db)
    assert not con.execute("select 1 from edges where kind='handles' and dst like '%FakeCtrl%'").fetchall()
    assert not con.execute("select 1 from nodes where id like 'route:% /api/test-only'").fetchall()
    # mock-112's page and the backend's adapter request mock-112's routes (the adapter's base URL is known only at run time)
    con = sqlite3.connect(db)
    mock = set(con.execute("select src, dst, kind from edges where dst like 'route:% /mock-112/%'"))
    assert mock >= {('mock-112/src/main/resources/static/app.js', 'route:GET /mock-112/incidents/{}', 'requests'),
                    ('mock-112/src/main/resources/static/app.js', 'route:POST /mock-112/photos', 'requests'),
                    ('backend/src/main/java/b/Adapter.java#Adapter.one(String)', 'route:GET /mock-112/incidents/{}', 'requests'),
                    ('mock-112/src/test/java/m/MockCtrlTest.java#MockCtrlTest.photo()', 'route:POST /mock-112/photos', 'requests'),
                    ('mock-112/src/main/java/m/MockCtrl.java#MockCtrl.self()', 'route:POST /mock-112/photos', 'names-address')}, mock
    # a test that fetches the page (a static file, no route) requests the file
    assert ('mock-112/src/test/java/m/MockCtrlTest.java#MockCtrlTest.page()', 'mock-112/src/main/resources/static/app.js') in set(
        con.execute("select src, dst from edges where kind='requests'"))
    # another module's address in a method that makes no HTTP call (a URL handed to a client) names it, as its own does
    named_other = set(con.execute("select src, dst, kind from edges where src like '%MockCtrl.photoUrl%' or src like '%Adapter.link(%'"))
    assert named_other == {('mock-112/src/main/java/m/MockCtrl.java#MockCtrl.photoUrl(String)', 'route:POST /api/orders/{}', 'names-address'),
                           ('backend/src/main/java/b/Adapter.java#Adapter.link(String)', 'route:GET /mock-112/incidents/{}', 'names-address'),
                           ('backend/src/main/java/b/Adapter.java#Adapter.link(String)', 'route:POST /mock-112/incidents/{}', 'names-address')}, named_other
    assert ('route:GET /mock-112/incidents/{}', 'mock-112/src/main/java/m/MockCtrl.java#MockCtrl.one(String)') in set(
        con.execute("select src, dst from edges where kind='handles'"))
    assert not con.execute("select 1 from edges where kind='entry' and dst like '%MockCtrl%'").fetchall()
    # a frontend top-level const that is not a function is a value (exported or not), read where code names it (not a
    # container of functions)
    con = sqlite3.connect(db)
    fe = {(s.split('#')[-1], d.split('#')[-1]) for s, d in con.execute("select src, dst from edges where kind='reads' and dst like 'frontend/%'")}
    assert fe == {('canAdd', 'MAX_PHOTOS'), ('title', 'LABELS'), ('title', 'TOTAL'), ('toLabel', 'LABELS'), ('TOTAL', 'MAX_PHOTOS'), ('allKeys', 'keys'),
                  ('SOME', 'ALL'), ('some', 'SOME'), ('some', 'made'), ('made', 'MAX_PHOTOS'), ('settings', 'MAX_PHOTOS'),
                  ('TOTAL', 'LOCAL'), ('notHttp', 'cacheByClient'), ('page', 'real'), ('LIMIT', 'CONFIG'), ('readLimit', 'LIMIT'),
                  ('viaAxios', 'httpClient'), ('readCache', 'cacheClient'), ('page2', 'store'), ('pairs', 'CONFIG')}, fe  # (ownCacheClient holds only functions)
    assert not list(con.execute("select id from nodes where id in ('frontend/src/more.ts#k', 'frontend/src/more.ts#v')"))
    impl = {d for (d,) in con.execute("select dst from edges where kind='call' and src like '%more.ts#Store.load%'")}
    assert impl == {'frontend/src/more.ts#loadImpl', 'frontend/src/stream.ts#direct'}, impl
    local = {(s.split('#')[1], d.split('#')[1]) for s, d in con.execute("select src, dst from edges where kind='call' and src like '%more.ts#colors%'")}
    assert local == {('colorsA', 'colorsA.visit'), ('colorsA.visit', 'helperA'), ('colorsB', 'colorsB.visit')}, local
    tiles = {i.split('#')[1] for (i,) in con.execute("select id from nodes where id like '%more.ts#Tile%'")}
    helped = {s.split('#')[1] for (s,) in con.execute("select src from edges where kind='call' and src like '%more.ts#Tile%' and dst like '%#helperA'")}
    assert len(tiles) == 3 and 'Tile' in tiles and len(helped) == 1 and 'Tile' not in helped, (tiles, helped)
    lines = {l for (l,) in con.execute("select line from edges where kind='call' and src like '%more.ts#Store.load%' and dst like '%#direct'")}
    assert 3 not in lines, lines  # (line 3 of useStore.ts is no line of more.ts: an edge from another file has none)
    kinds = dict(con.execute("select id, kind from nodes where id like 'frontend/src/limits.ts#%'"))
    assert kinds.get('frontend/src/limits.ts#UNUSED') == 'value' and kinds.get('frontend/src/limits.ts#SOME') == 'value', kinds
    assert ('frontend/src/limits.ts#made', 'frontend/src/limits.ts#makeApi') in set(con.execute("select src, dst from edges where kind='call'"))
    assert con.execute("select line from nodes where id='frontend/src/limits.ts#MAX_PHOTOS' and kind='value'").fetchone() == (1,)
    prompt = con.execute("select line, end_line from nodes where id like '%#Limits.PROMPT'").fetchone()
    assert prompt and prompt[1] - prompt[0] == 4, prompt  # 5 lines
    # an enum value is a node, read where code names it and where a switch has a case for it (through javac's switch table)
    con = sqlite3.connect(db)
    O = 'backend/src/main/java/b/Orders.java#'
    values = dict(con.execute("select id, line from nodes where kind='value' and id like ?", (O + 'Status.%',)))
    assert set(values) == {O + 'Status.OPEN', O + 'Status.CLOSED', O + 'Status.GONE'} and all(values.values()), values
    reads = {(s.split('#')[1], d.split('#')[1]) for s, d in con.execute("select src, dst from edges where kind='reads' and dst like ?", (O + 'Status.%',))}
    # and an annotation that has the value (an argument, an array element, a default)
    # (two switches share one table: each reads only its own cases)
    assert reads == {('named', 'Status.OPEN'), ('named', 'Status.GONE'), ('Uses.open(Status)', 'Status.OPEN'), ('Uses.onlyOpen(Status)', 'Status.OPEN'),
                     ('Both.both(Status,Phase)', 'Status.OPEN'), ('Uses.code(Status)', 'Status.CLOSED'), ('Uses.gone(Status)', 'Status.GONE'),
                     ('Guarded.open()', 'Status.OPEN'),
                     ('Guarded.closed()', 'Status.CLOSED'), ('Need.value()', 'Status.GONE')}, reads
    # a Java constant (the compiler copies its value into the code that uses it) is read from the source: by a method
    # (matched by its parameter types, a lambda belongs to its method), by another constant, by a field's annotation
    # (the object: the constructor)
    values = dict(con.execute("select id, line from nodes where kind='value' and id like ?", (O + 'Limits.%',)))
    # (and a static field named like a constant whose value is made when the class loads; not a lower-case one)
    assert set(values) == {O + 'Limits.MAX', O + 'Limits.PREFIX', O + 'Limits.LOCAL', O + 'Limits.SALT', O + 'Limits.SALTS', O + 'Limits.URLS', O + 'Limits.BASE', O + 'Limits.PROMPT'} and all(values.values()), values
    reads = {(s.split('#')[1], d.split('#')[1]) for s, d in con.execute("select src, dst from edges where kind='reads' and dst like ?", (O + 'Limits.%',))}
    assert reads == {('Limits.check(long,List)', 'Limits.MAX'), ('Limits.check(long,List)', 'Limits.LOCAL'), ('Limits.check(int)', 'Limits.MAX'), ('Limits.check(int)', 'Limits.SALT'),
                     ('Limits.PREFIX', 'Limits.MAX'), ('Limits.<init>()', 'Limits.MAX'), ('Other.r()', 'Limits.PREFIX'),
                     ('Limits.SALTS', 'Limits.SALT'), ('Limits.URLS', 'Limits.PREFIX'), ('Limits.BASE', 'Limits.PREFIX'),
                     ('Table.<clinit>()', 'Limits.MAX'), ('Tagged.go()', 'Limits.MAX'), ('Grade.<init>(String,int,int)', 'Limits.MAX'), ('Grade.<init>(String,int,int,int)', 'Limits.MAX')}, reads
    readers = lambda v: sorted(s.split('#')[1] for (s,) in con.execute("select src from edges where kind='reads' and dst like ?", ('%#' + v,)))
    assert 'Table.<clinit>()' in readers('Limits.MAX') and not [r for r in readers('Limits.MAX') if r.startswith('Table.<init>')], readers('Limits.MAX')
    assert len([r for r in readers('Outer.LIMIT') if '<init>' in r]) == 2, readers('Outer.LIMIT')
    assert [r for r in readers('Holder.CAP') if '<init>' in r] == ['Holder.Nest.<init>()'], readers('Holder.CAP')
    assert len([r for r in readers('Limits.MAX') if r.startswith('Grade.<init>')]) == 2, readers('Limits.MAX')
    # a value made by a call (an enum value by its constructor): the value calls it, so a change there reaches its readers
    assert 'Line.<init>(String)' in calls('Limits.BASE'), calls('Limits.BASE')
    assert 'Level.<init>(String,int,int)' in calls('Level.LOW') and 'Level.<init>(String,int,int)' in calls('Level.HIGH'), calls('Level.LOW')
    # Kotlin compiles OutboxStatus.ACKED.name to the string "ACKED": the source line says which enum it was
    assert build.folded_values('    assertEquals(OutboxStatus.ACKED.name, x) // Other.ACKED', 'ACKED', {'OutboxStatus', 'Other', 'Third'}) == {'OutboxStatus'}
    # plain text in quotes names nothing; a template in quotes does
    assert build.folded_values('    log("Other.ACKED: ${OutboxStatus.ACKED.name}")', 'ACKED', {'OutboxStatus', 'Other'}) == {'OutboxStatus'}
    assert build.folded_values('    val s = "ACKED"', 'ACKED', {'OutboxStatus'}) == set()
    # a static field made when the class loads is a value: in Java one named like a constant; in Kotlin any val
    # (val PoliTypography = Typography(...)), less what Kotlin makes itself (Companion, $stable, x$delegate); INSTANCE is the object itself
    assert build.static_value('Type.kt', 'PoliTypography') and build.static_value('Type.kt', 'baseTextStyle') and build.static_value('A.java', 'READY') and build.static_value('A.kt', 'INSTANCE')
    assert not any(build.static_value(f, n) for f, n in (('A.java', 'cache'), ('A.kt', 'Companion'), ('A.kt', '$stable'), ('A.kt', 'x$delegate')))
    # a template folds several names into one string: "${OutboxStatus.FAILED_RETRYABLE.name}|${OutboxStatus.FAILED_FINAL.name}"
    of = {'FAILED_RETRYABLE': {'OutboxStatus': 'v1'}, 'FAILED_FINAL': {'OutboxStatus': 'v2'}}
    assert build.folded_reads('FAILED_RETRYABLE|FAILED_FINAL', '"${OutboxStatus.FAILED_RETRYABLE.name}|${OutboxStatus.FAILED_FINAL.name}"', of) == {'v1', 'v2'}
    assert build.folded_reads('FAILED_FINAL', 'val s = "FAILED_FINAL"', of) == set()
    # a value named in mixed case (IncidentDetailTab.MissingPerson.name became "MissingPerson")
    assert build.folded_reads('MissingPerson', 'key = IncidentDetailTab.MissingPerson.name', {'MissingPerson': {'IncidentDetailTab': 'v3'}}) == {'v3'}
    both = {}
    for d, line in con.execute("select dst, line from edges where kind='reads' and src like '%#Both.both(%'"):
        both.setdefault(d.split('#')[1], set()).add(line)
    assert set(both) == {'Status.OPEN', 'Phase.DONE'} and all(len(v) == 1 for v in both.values()) and both['Status.OPEN'] != both['Phase.DONE'], both
    names = [n.split('#')[1] for (n,) in con.execute("select id from nodes where (id like '%#Reader.%' or id like '%Cache%') and id not like '%<init>%' and id like 'backend/%'")]
    assert sorted(names) == ['Cache.size(String)', 'Cache.upsert(String)', 'CacheUser.n(Cache)', 'Reader.fromBytes(String,long)', 'Reader.read()'], names  # no read(int)
    paths = dict(sqlite3.connect(db).execute("select src, path from edges where kind='handles'"))
    assert paths['route:GET /api/named/{}'] == '/api/named/{UUID}' and paths['route:GET /api/words/{}'] == '/api/words/{}', paths

    con = sqlite3.connect(db)
    calls = {(s.split('/')[-1], d.split('/')[-1]) for s, d in con.execute("select src, dst from edges where kind='call'")}
    want = {('values.tsx#rows', 'values.tsx#isRow'), ('values.tsx#View', 'values.tsx#api.close'), ('values.tsx#bundle', 'values.tsx#isRow'),
            ('values.tsx#unpack', 'values.tsx#api.open'),
            ('store.ts#useUp', 'store.ts#useCount'), ('store.ts#useUp', 'store.ts#State.up'), ('store.ts#State.up', 'store.ts#useCount.up'),
            ('store.ts#useCount.up', 'store.ts#next'), ('store.ts#clear', 'store.ts#State.reset'), ('store.ts#clear', 'store.ts#useCount'), ('store.ts#State.reset', 'store.ts#useCount.reset'),
            ('store.ts#read', 'store.ts#useCount'), ('store.ts#read', 'store.ts#State.reset'),
            ('lazy.tsx#Route', 'lazy.tsx#Page'), ('lazy.tsx#Page', 'values.tsx#View'),
            ('useBoard.ts#Board', 'useBoard.ts#save'), ('useBoard.ts#Board', 'useBoard.ts#refresh'), ('useBoard.ts#Board', 'useBoard.ts#run'),

            ('lazy.tsx#Shell', 'lazy.tsx#Boundary.render'), ('lazy.tsx#Shell', 'lazy.tsx#Boundary.getDerivedStateFromError'),
            ('lazy.tsx#Shell', 'lazy.tsx#Boundary.componentDidCatch'), ('lazy.tsx#Boundary.componentDidCatch', 'lazy.tsx#log'),
            # every overload of a mapper method runs the one statement with its name; a default method has none
            ('ThingMapper.java#ThingMapper.find(String)', 'ThingMapper.xml#find'), ('ThingMapper.java#ThingMapper.find(int)', 'ThingMapper.xml#find'),
            ('ThingMapper.java#ThingMapper.save()', 'ThingMapper.xml#save'),
            ('ThingMapper.xml#find', 'ThingMapper.xml#sql:cols'), ('ThingMapper.xml#find', 'ThingMapper.xml#resultMap:thing'),
            ('ThingMapper.xml#resultMap:thing', 'TagMapper.xml#tags'), ('TagMapper.xml#tags', 'ThingMapper.xml#sql:cols')}
    assert want <= calls, f'missing {sorted(want - calls)}'
    of = lambda *names: {e for e in calls if e[0].split('#')[0] in names or e[1].split('#')[0] in names}
    # a type query and a re-export use nothing, and a data field (n) is not a function
    extra = of('values.tsx', 'store.ts', 'lazy.tsx', 'ThingMapper.xml', 'TagMapper.xml') - want
    assert not extra, extra
    short = lambda n: n.split('/')[-1].split('.java#')[-1]
    edge = lambda kind, name: {(short(s), short(d)) for s, d in con.execute('select src, dst from edges where kind=?', (kind,))
                               if name in s or name in d}
    # JSON is written from the getters of what a handler returns and read into the setters of what it takes
    got = {d for s, d in edge('call', 'Orders.order')}
    assert got == {'OrderView.getLine()', 'Line.text()', 'OrderRequest.setMemo(String)', 'OrderRequest.<init>()'}, got
    got = {d for s, d in edge('call', 'Orders.failed')}  # Spring makes the exception, not JSON
    assert got == {'Line.text()'}, got
    # MyBatis fills the result and reads the parameters that the statement names
    got = {d for s, d in edge('call', 'OrderMapper.rows')}
    assert got == {'OrderMapper.xml#rows', 'OrderRow.setN(int)', 'OrderRow.<init>()', 'OrderFilter.getUsed()'}, got
    entry = {(short(s), short(d)) for s, d in con.execute("select src, dst from edges where kind='entry'")}
    # (inner() is not called by the library: the class made inside it is)
    makes = dict(con.execute("select src, dst from edges where kind='call' and (src like '%#Steps.FIRST' or src like '%#Steps.SECOND')"))
    runs = lambda g: {d for (d,) in con.execute(f"select dst from edges where kind='call' and src like '%RunsSteps.{g}()' and dst like '%run(String)'")}
    first, second = (makes[k].replace('<init>()', 'run(String)') for k in sorted(makes))
    assert runs('go') == {first} and runs('go2') == {second}, (makes, runs('go'), runs('go2'))
    mixed = {d.split('#')[1] for (d,) in con.execute("select dst from edges where kind='call' and src like '%RunsSteps.mixed()'")}
    assert mixed == {first.split('#')[1]}, mixed
    assert not list(con.execute("select src, dst from edges where kind <> 'requests' and dst not in (select id from nodes)"))
    made = collections.defaultdict(set)
    for s, d in con.execute("select src, dst from edges where kind='call' and (src like '%#Codes.%' or src like '%#Dims.%')"):
        made[s.split('#')[1]].add(d.split('#')[1])
    assert made['Codes.BY_KEY'] >= {'Code.key()'} and made['Codes.LATER'] == {'Registry.name()'}, made
    assert 'Code.key()' in made['Codes.ORDER'] and 'Code.label()' in made['Codes.NAMER'], made
    assert made['Codes.AFTER'] == {'Registry.tail()'} and made['Dims.LAST'] == {'Dims.tail()'}, made
    assert made['Codes.CHAINED'] == made['Codes.FIRST_TOO'] == {'Registry.name()'}, made
    assert 'Registry.compute()' in made['Codes.FILLED'] and 'Registry.compute()' not in made['Codes.LATER'], made
    assert 'Registry.count2()' in made['Codes.BUILT'], made  # a local filled first, then stored
    assert made['Codes.ASSIGNED'] == {'Registry.box()'} and 'Code.label()' in made['Codes.LABELS'], made
    assert list(con.execute("select 1 from edges where kind='reads' and src like '%#Codes.IS_A' and dst like '%#Code.A'")), 'IS_A'
    assert not list(con.execute("select 1 from edges where kind='reads' and src like '%#Dims.LAST'"))
    compose = {(s.split('#')[1], d.split('#')[1]) for s, d in con.execute("select src, dst from edges where kind='call' and src like '%ScreenKt%' or src like '%Screen.show%'")}
    K = 'ComposableSingletons.ScreenKt.'
    assert {('Screen.show()', K + 'getLambda_12()'), (K + 'getLambda_12()', K + 'lambda_12()'), (K + 'lambda_12()', 'Dims.tail()')} <= compose, compose
    assert (K + 'getLambda_12()', K + 'lambda__7()') not in compose, compose
    assert (K + 'lambda_3()', K + 'lambda__7()') in compose, compose
    page = {(s.split('#')[1], d) for s, d in con.execute("select src, dst from edges where kind='names-address' and src like '%#Codes.%'")}
    assert page == {('Codes.PAGE', 'route:GET /api/direct'), ('Codes.URLS', 'route:GET /api/direct')}, page
    assert entry == {('framework:@ExceptionHandler', 'Orders.failed(Broken)'), ('framework:Job', 'Shown.doWork()'), ('framework:@JsonCreator', 'MakeRequest.<init>(String)'), ('framework:@JsonCreator', 'Factored.of(String)'), ('framework:@Scheduled', 'Nightly.run()'),
                     ('framework:@Service', 'Made.<init>(String)'), ('framework:@Service', 'MadeByMark.<init>(String)'), ('framework:Job', 'Nightly.doWork()'),
                     ('framework:@ConfigurationProperties', 'Settings.setUrl(String)'), ('framework:@ConfigurationProperties', 'Settings.<init>()'),
                     ('framework:Callish', 'Copy.clone()'), ('framework:Service', 'Svc.<init>()')}, entry
    assert ('Kt.java#Clock2.<init>(String)', 'Kt.java#Ids.id()') in calls and ('Kt.java#Clock2.<init>()', 'Kt.java#Ids.id()') not in calls, sorted(c for c in calls if 'Clock2' in c[0])
    # a numbered lambda class's INSTANCE is no value node; a real Kotlin object's INSTANCE stays one (and an anonymous class inside it does not write to it)
    assert not con.execute("select id from nodes where id like '%#RefHost.INSTANCE'").fetchall(), con.execute("select id from nodes where id like '%#RefHost.INSTANCE'").fetchall()
    assert con.execute("select kind from nodes where id like '%#RealObj.INSTANCE'").fetchall() == [('value',)]
    obj_reads = {(s.split('/')[-1], d.split('/')[-1]) for s, d in con.execute("select src, dst from edges where kind='reads' and dst like '%#RealObj.INSTANCE'")}
    assert ('Kt.java#RealObj.useObj()', 'Kt.java#RealObj.INSTANCE') in obj_reads and ('Kt.java#RealObj.work()', 'Kt.java#RealObj.INSTANCE') not in obj_reads, obj_reads
    assert ('Kt.java#RealObj.INSTANCE', 'Kt.java#Ids.other()') not in calls, [c for c in calls if 'RealObj.INSTANCE' in c[0]]
    # Kotlin's $sam$ wrapper class becomes no node
    assert not con.execute("select id from nodes where id like '%SamHost.sam.%'").fetchall(), con.execute("select id from nodes where id like '%SamHost.sam.%'").fetchall()
    # a call in Room's generated file has its line there, not in our DAO
    assert not con.execute("select id from nodes where id glob '*useBoard.ts#Row.*'").fetchall(), con.execute("select id from nodes where id glob '*useBoard.ts#Row.*'").fetchall()
    # JSX callback: props declaration -> implementation (cross-file has no line; skip inline arrow, non-callable prop, test fake)
    memo_impl = {(s.split('/')[-1], d.split('/')[-1], ln) for s, d, ln in con.execute("select src, dst, line from edges where kind='call' and src like '%memo.tsx#MemoProps.%'")}
    assert memo_impl == {('memo.tsx#MemoProps.onSubmit', 'workspace.tsx#handleSubmit', None),
                         ('memo.tsx#MemoProps.onExtra', 'workspace.tsx#api.extra', None)}, memo_impl
    assert not con.execute("select id from nodes where id like '%memo.tsx#MemoProps.data'").fetchall()
    # destructured functions (props and hook returns, including renamed bindings) called by identifier from a local function
    assert {('memo.tsx#handleClick', 'memo.tsx#MemoProps.onSubmit'),
            ('memo.tsx#handleClick', 'memo.tsx#MemoProps.onExtra')} <= calls, [c for c in calls if 'handleClick' in c[0]]
    assert {('useBoard.ts#apply', 'useBoard.ts#save'),
            ('useBoard.ts#apply', 'useBoard.ts#refresh'),
            ('useBoard.ts#apply', 'useBoard.ts#notify'),
            ('useBoard.ts#Board', 'useBoard.ts#notify'),
            ('useBoard.ts#notify', 'useBoard.ts#refresh')} <= calls, [c for c in calls if 'useBoard.ts#' in c[0] or 'useBoard.ts#' in c[1]]
    assert con.execute("select line from edges where src like '%NoteDao.upsert(Note)' and dst like '%Note.getMemo()'").fetchall() == [(None,)]
    assert ('Note.java#NoteDao.upsert(Note)', 'Note.java#Note.getMemo()') in calls and ('Note.java#NoteDao.find(String)', 'Note.java#Note.<init>(String)') in calls, sorted(c for c in calls if 'Note' in c[0])
    # Room @Query SQL enum literals follow the same rule as MyBatis SQL (comments ignored)
    q_pending = {(d.split('#')[1], c) for d, c in con.execute("select dst, certainty from edges where kind='reads' and src like '%NoteDao.countPending(String)'")}
    assert q_pending == {('SyncState.ACKED', 'guess'), ('OtherState.ACKED', 'guess'), ('SyncState.PENDING', 'guess')}, q_pending
    q_state = {(d.split('#')[1], c) for d, c in con.execute("select dst, certainty from edges where kind='reads' and src like '%NoteDao.countByState(SyncState)'")}
    assert q_state == {('SyncState.ACKED', 'certain')}, q_state
    assert ('Kt.java#Kt.<init>()', 'Kt.java#Ids.id()') in calls and ('Kt.java#Kt.getStore()', 'Kt.java#Ids.other()') in calls, sorted(c for c in calls if 'Kt.java' in c[0])
    assert not con.execute("select 1 from nodes where id glob '*#Kt._init_*' or id glob '*#Kt.store_delegate*'").fetchone(), con.execute("select id from nodes where id like '%#Kt.%'").fetchall()
    assert ('Sender.send(String)', 'Sender.log()') in edge('call', 'Sender.send')
    assert con.execute("select kind, line, end_line from nodes where id like '%ThingMapper.xml#find'").fetchone() == ('statement', 6, 9)
    assert con.execute("select line, end_line from nodes where id like '%store.ts#useCount'").fetchone() == (4, 4)
# a class Kotlin makes inside `val store by lazy {}` (a suspend lambda, a function reference) names <init> as its
# enclosing method, and Kt$store$2$1 as its name: it belongs to getStore
with tempfile.TemporaryDirectory() as kt:
    os.makedirs(os.path.join(kt, 'app/a'))
    open(os.path.join(kt, 'app/a/Kt.kt'), 'w').write('package a\n')
    rows = {'classes': ['a/Kt\tKt.kt\tjava/lang/Object\t\t\t\t', 'a/Kt$store$2$1\tKt.kt\tkotlin/jvm/internal/Lambda\t\ta/Kt\t<init>\t()V'],
            'methods': ['a/Kt\t<init>\t1\t3\t()V\t', 'a/Kt\tgetStore\t4\t4\t()Ljava/lang/Object;\t', 'a/Kt\tstore_delegate$lambda$0\t5\t6\t(La/Kt;)Ljava/lang/Object;\tprivate',
                        'a/Kt$store$2$1\tinvoke\t5\t5\t()Ljava/lang/Object;\t'], 'calls': []}
    for k, v in rows.items():
        open(os.path.join(kt, 'x.' + k + '.tsv'), 'w').write(''.join(r + '\n' for r in v))
    lazy = build.Classes(kt, os.path.join(kt, 'x'), ['app'])
    assert lazy.node('a/Kt$store$2$1', 'invoke', '()Ljava/lang/Object;') == 'app/a/Kt.kt#Kt.getStore()', lazy.node('a/Kt$store$2$1', 'invoke', '()Ljava/lang/Object;')
# a function taking a value class (Dp) has a mangled name, PoliCard-cf5BqRc; Kotlin names its lambdas PoliCard_cf5BqRc$lambda$0
with tempfile.TemporaryDirectory() as kt:
    os.makedirs(os.path.join(kt, 'app/a'))
    open(os.path.join(kt, 'app/a/Ui.kt'), 'w').write('package a\n')
    rows = {'classes': ['a/UiKt\tUi.kt\tjava/lang/Object\t\t\t\t'],
            'methods': ['a/UiKt\tPoliCard-cf5BqRc\t1\t3\t(F)V\t', 'a/UiKt\tPoliCard_cf5BqRc$lambda$0\t2\t2\t(FI)V\tprivate'], 'calls': []}
    for k, v in rows.items():
        open(os.path.join(kt, 'x.' + k + '.tsv'), 'w').write(''.join(r + '\n' for r in v))
    ui = build.Classes(kt, os.path.join(kt, 'x'), ['app'])
    assert ui.node('a/UiKt', 'PoliCard_cf5BqRc$lambda$0', '(FI)V') == 'app/a/Ui.kt#PoliCard-cf5BqRc(float)', ui.node('a/UiKt', 'PoliCard_cf5BqRc$lambda$0', '(FI)V')
print('ok')

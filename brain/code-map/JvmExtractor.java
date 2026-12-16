// Read compiled .class files with the JDK 25 Class-File API and print the call edges the compiler resolved.
// Usage: java JvmExtractor.java <out-prefix> <classes-dir>...
// Writes <out-prefix>.classes.tsv (class, source file, super, interfaces, enclosing class, method, method descriptor),
// <out-prefix>.methods.tsv (class, method, first line, last line: of the statements, -1 for an abstract method; descriptor;
// "bridge" for a compiler-made bridge to a generic override, "private" for a private method),
// and <out-prefix>.calls.tsv (caller class, caller method, line, kind, owner, name, descriptor, caller descriptor),
// <out-prefix>.strings.tsv (class, method, line, order, string constant or concat recipe with {type} slots, name of the next call,
// method descriptor),
// <out-prefix>.routes.tsv (class, method, annotation, attribute, value, method descriptor) for Spring *Mapping annotations,
// and for each @PathVariable parameter (class, method, "PathVariable", path variable name, parameter type, method descriptor),
// <out-prefix>.requests.tsv (class, method, line, MockMvcRequestBuilders method, path, method descriptor) for requests in tests,
// <out-prefix>.annotations.tsv (class, c|m|f, member, descriptor, annotation name) and
// <out-prefix>.signatures.tsv (class, m|f, member, descriptor, generic signature) of classes, methods and fields,
// <out-prefix>.fields.tsv (class, method, line, get|put, owner, field, field type, method descriptor) for static fields,
// and (class, member, -1, ann-c|ann-m|ann-f, enum, value, enum type, member descriptor) for an enum value in an annotation,
// <out-prefix>.wrapped-values.tsv (class, method, line, value type, method descriptor) for an object put in a java.util
// Map or collection (put, add, of) or given to ResponseEntity (ok, body, of), so a handler that returns Map<String, Object>
// or ResponseEntity<?> is known to return that object too; and (…, json-read|json-write type, …) for what Jackson's
// ObjectMapper fills from JSON (readValue(raw, View.class)) or reads into JSON (writeValueAsString(view)).
// shortcut: readValue with a TypeReference or a Class held in a variable is not read, add it when code needs it
import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.attribute.*;
import java.lang.classfile.constantpool.*;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

public class JvmExtractor {
  // a value on the modeled operand stack: its type (when known), the parameter it is (when loaded from one), the class
  // it is (Dto.class)
  record V(String type, Integer param, String cls, String call) {
    V(String type, Integer param, String cls) { this(type, param, cls, null); }
  }
  static final V UNKNOWN = new V(null, null, null);
  static final String ALT = "\u001f";  // between the addresses a variable may hold (one stored in a branch)
  static V pop(List<V> vs) { return vs.isEmpty() ? UNKNOWN : vs.remove(vs.size() - 1); }

  public static void main(String[] args) throws IOException {
    long t0 = System.nanoTime();
    var cf = ClassFile.of();
    int nClass = 0, nCall = 0;
    try (var classes = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".classes.tsv")));
         var calls = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".calls.tsv")));
         var strings = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".strings.tsv")));
         var routes = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".routes.tsv")));
         var requests = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".requests.tsv")));
         var annotations = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".annotations.tsv")));
         var signatures = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".signatures.tsv")));
         var fields = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".fields.tsv")));
         var wrapped = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".wrapped-values.tsv")));
         var methods = new PrintWriter(Files.newBufferedWriter(Path.of(args[0] + ".methods.tsv")))) {
      for (int a = 1; a < args.length; a++) {
        List<Path> files;
        try (Stream<Path> s = Files.walk(Path.of(args[a]))) {
          files = s.filter(p -> p.toString().endsWith(".class")).toList();
        }
        for (Path f : files) {
          ClassModel cm = cf.parse(Files.readAllBytes(f));
          String cls = cm.thisClass().asInternalName();
          String src = cm.findAttribute(Attributes.sourceFile()).map(x -> x.sourceFile().stringValue()).orElse("");
          String sup = cm.superclass().map(ClassEntry::asInternalName).orElse("");
          String itf = cm.interfaces().stream().map(ClassEntry::asInternalName).collect(Collectors.joining(","));
          String encC = "", encM = "", encD = "";
          var em = cm.findAttribute(Attributes.enclosingMethod());
          if (em.isPresent()) {
            encC = em.get().enclosingClass().asInternalName();
            encM = em.get().enclosingMethodName().map(Utf8Entry::stringValue).orElse("");
            encD = em.get().enclosingMethodType().map(Utf8Entry::stringValue).orElse("");
          }
          classes.println(String.join("\t", cls, src, sup, itf, encC, encM, encD));
          cm.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> mappings(routes, cls, "", "", x.annotations()));
          names(annotations, cls, "c", "", "", cm);
          enumValues(fields, cls, "c", "", "", cm);
          for (FieldModel fm : cm.fields()) {
            names(annotations, cls, "f", fm.fieldName().stringValue(), fm.fieldType().stringValue(), fm);
            enumValues(fields, cls, "f", fm.fieldName().stringValue(), fm.fieldType().stringValue(), fm);
            signature(signatures, cls, "f", fm.fieldName().stringValue(), fm.fieldType().stringValue(), fm);
          }
          int fileLines = fileLines(cm);
          nClass++;
          // a "/..." string a lambda captures (String p = "/x"; () -> new Req(p)): lambda -> slot -> string. javac puts
          // the lambda's method after the method that makes it, so the lambda finds it in its own stored strings
          Map<String, Map<Integer, String>> captured = new HashMap<>();
          for (MethodModel mm : cm.methods()) {
            String caller = mm.methodName().stringValue(), callerDesc = mm.methodType().stringValue();
            mm.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> mappings(routes, cls, caller, callerDesc, x.annotations()));
            pathVariables(routes, cls, mm);
            List<String> sourced = valueSource(mm);  // a parameterized test's "/..." values: the URLs a request may get
            names(annotations, cls, "m", caller, callerDesc, mm);
            enumValues(fields, cls, "m", caller, callerDesc, mm);
            signature(signatures, cls, "m", caller, callerDesc, mm);
            var code = mm.code();
            String bridge = mm.flags().has(java.lang.reflect.AccessFlag.BRIDGE) ? "bridge"
                : mm.flags().has(java.lang.reflect.AccessFlag.PRIVATE) ? "private" : "";  // a Kotlin local function: outer$local, private
            if (code.isEmpty()) { methods.println(String.join("\t", cls, caller, "-1", "-1", mm.methodType().stringValue(), bridge)); continue; }  // abstract: still a node
            int line = -1, order = 0;
            // strings pushed and not yet taken by a call that has String parameters: a MockMvc request's URL is the first
            // "/..." one left (later arguments come after it; a string another call took is gone)
            List<String> left = new ArrayList<>();
            List<String> pending = new ArrayList<>();  // strings waiting for the name of the next call
            // a string stored in a variable leaves the list, and comes back when the variable is loaded
            Map<Integer, String> stored = new HashMap<>(captured.getOrDefault(mm.methodName().stringValue() + mm.methodType().stringValue(), Map.of()));
            String pushed = null, classOnTop = null;  // the string, the class (View.class) the last instruction pushed
            boolean nullCheck = false;  // the parameter the last instruction loaded (toJson(Object data): data)
            Map<Integer, Integer> paramAt = new HashMap<>();  // local slot -> parameter index
            int slot0 = mm.flags().has(java.lang.reflect.AccessFlag.STATIC) ? 0 : 1;
            for (ClassDesc p : mm.methodTypeSymbol().parameterList()) {
              paramAt.put(slot0, paramAt.size());
              slot0 += p.descriptorString().equals("J") || p.descriptorString().equals("D") ? 2 : 1;
            }
            int first = -1, last = -1;
            // the type of the value an instruction leaves on top of the stack: the last argument of the next call
            // shortcut: only the last argument (Map.of(k1, v1, k2, v2) gives v2), read more when a handler needs it
            // a value's type is its descriptor, or its generic signature when it has one (List<Item>: the items count)
            Map<Integer, List<LocalVariable>> locals = new HashMap<>();
            Map<Integer, List<LocalVariableType>> generic = new HashMap<>();
            for (CodeElement e : code.get()) {
              if (e instanceof LocalVariable lv) locals.computeIfAbsent(lv.slot(), k -> new ArrayList<>()).add(lv);
              if (e instanceof LocalVariableType lt) generic.computeIfAbsent(lt.slot(), k -> new ArrayList<>()).add(lt);
            }
            Set<Label> passed = new HashSet<>();
            // an address stored where a branch may skip it keeps the one stored before: both, apart by ALT
            Set<Label> ahead = new HashSet<>();  // forward branch targets not reached yet
            Map<Integer, Set<Label>> storedUnder = new HashMap<>();
            // the arguments of a call: what helpers pass on (toJson(request) in replayOrRun(key, request, Res.class)).
            // shortcut: an instruction it does not model, and a branch target, empty it; a value it cannot know is UNKNOWN
            List<V> vs = new ArrayList<>();
            String top = null, topCall = null;  // topCall: the call whose result is on top; its generic return is in its class
            List<String[]> sinceNew = null;  // new ResponseEntity<>(body, status): (type, what to write) loaded since the new,
            // less the objects a getfield or a call took (helper in helper.make())
            for (CodeElement e : code.get()) {
              String justPushed = pushed, justClass = classOnTop;
              if (e instanceof Instruction) { pushed = null; classOnTop = null; }
              if (e instanceof ConstantInstruction cc && cc.constantValue() instanceof ClassDesc cd) classOnTop = cd.descriptorString();
              if (e instanceof StoreInstruction st && st.typeKind() == TypeKind.REFERENCE) {
                if (justPushed != null && !left.isEmpty() && left.get(left.size() - 1).equals(justPushed)) {
                  left.remove(left.size() - 1);
                  String old = stored.get(st.slot());
                  boolean maybe = old != null && !storedUnder.getOrDefault(st.slot(), Set.of()).containsAll(ahead)
                      && old.startsWith("/") && justPushed.startsWith("/") && !old.equals(justPushed);
                  stored.put(st.slot(), maybe ? old + ALT + justPushed : justPushed);
                  storedUnder.put(st.slot(), new HashSet<>(ahead));
                } else { stored.remove(st.slot()); left.clear(); }  // (a statement ends: x = ...;)
              }
              if (e instanceof LoadInstruction ld && ld.typeKind() == TypeKind.REFERENCE && stored.containsKey(ld.slot())) {
                left.add(stored.get(ld.slot()));
                pushed = stored.get(ld.slot());
              }
              boolean afterNullCheck = nullCheck;  // (javac's Objects.requireNonNull(x); pop before a method reference x::add)
              if (e instanceof Instruction) nullCheck = false;
              if (e instanceof StackInstruction si && (si.opcode() == Opcode.POP || si.opcode() == Opcode.POP2) && !afterNullCheck) left.clear();  // a result unused
              String was = top, wasCall = topCall;
              top = null; topCall = null;
              if (e instanceof LabelTarget lt) { passed.add(lt.label()); ahead.remove(lt.label()); top = was; topCall = wasCall; }
              if (e instanceof BranchInstruction bi && !passed.contains(bi.target())) ahead.add(bi.target());
              else if (e instanceof LineNumber || e instanceof LocalVariable || e instanceof LocalVariableType) { top = was; topCall = wasCall; }
              else if (e instanceof LoadInstruction ld && ld.typeKind() == TypeKind.REFERENCE) {
                for (LocalVariable lv : locals.getOrDefault(ld.slot(), List.of()))
                  if (passed.contains(lv.startScope()) && !passed.contains(lv.endScope())) top = lv.typeSymbol().descriptorString();
                for (LocalVariableType lt : generic.getOrDefault(ld.slot(), List.of()))
                  if (passed.contains(lt.startScope()) && !passed.contains(lt.endScope())) top = lt.signature().stringValue();
              }
              if (e instanceof TypeCheckInstruction tc && tc.opcode() == Opcode.CHECKCAST) top = tc.type().asSymbol().descriptorString();
              if (e instanceof NewObjectInstruction no && no.className().asInternalName().equals("org/springframework/http/ResponseEntity")) sinceNew = new ArrayList<>();
              if (e instanceof FieldInstruction fi && (fi.opcode() == Opcode.GETFIELD || fi.opcode() == Opcode.GETSTATIC)) {
                top = fi.typeSymbol().descriptorString();  // (a List<View> field: its generic type is in its class)
                topCall = String.join(" ", fi.owner().asInternalName(), fi.name().stringValue(), fi.type().stringValue());
              }
              if (sinceNew != null && (e instanceof FieldInstruction fi && fi.opcode() == Opcode.GETFIELD
                  || e instanceof InvokeInstruction iv && iv.opcode() != Opcode.INVOKESTATIC && !iv.name().stringValue().equals("<init>"))) {
                String taken = "L" + (e instanceof FieldInstruction f2 ? f2.owner() : ((InvokeInstruction) e).owner()).asInternalName() + ";";
                for (int k = sinceNew.size() - 1; k >= 0; k--) if (sinceNew.get(k)[0].equals(taken)) { sinceNew.remove(k); break; }
              }
              if (e instanceof InvokeInstruction inv) {
                String owner = inv.owner().asInternalName(), name = inv.name().stringValue();
                boolean wraps = owner.startsWith("java/util/") && List.of("put", "putIfAbsent", "add", "of", "entry", "singletonMap", "singletonList").contains(name)
                    && !owner.equals("java/util/Optional")
                    || owner.startsWith("org/springframework/http/ResponseEntity") && List.of("ok", "body", "of").contains(name);
                String held = held(was, wasCall);
                if (wraps && held != null)
                  wrapped.println(String.join("\t", cls, caller, String.valueOf(line), held, callerDesc));
                if (owner.startsWith("com/fasterxml/jackson/databind/")) {
                  if (List.of("readValue", "treeToValue", "convertValue").contains(name) && justClass != null && justClass.startsWith("L"))
                    wrapped.println(String.join("\t", cls, caller, String.valueOf(line), "json-read " + justClass, callerDesc));
                  else if (List.of("writeValueAsString", "writeValueAsBytes", "writeValue", "valueToTree").contains(name) && held != null)
                    wrapped.println(String.join("\t", cls, caller, String.valueOf(line), "json-write " + held, callerDesc));
                  // a helper's own parameter written, or read into the class it is given: its callers' values
                  V lastArg = vs.isEmpty() || inv.typeSymbol().parameterList().isEmpty() ? UNKNOWN : vs.get(vs.size() - 1);
                  if (lastArg.param() != null && List.of("writeValueAsString", "writeValueAsBytes", "writeValue", "valueToTree").contains(name))
                    wrapped.println(String.join("\t", cls, caller, String.valueOf(line), "json-write-param " + lastArg.param(), callerDesc));
                  if (lastArg.param() != null && List.of("readValue", "treeToValue", "convertValue").contains(name))
                    wrapped.println(String.join("\t", cls, caller, String.valueOf(line), "json-read-param " + lastArg.param(), callerDesc));
                }
                // what a call gives our method's Object or Class parameters: a type, a class, or a parameter of its own
                var ps = inv.typeSymbol().parameterList();
                if (!owner.startsWith("java/") && !owner.startsWith("com/fasterxml/"))
                  for (int k = 0; k < ps.size(); k++) {
                    String pd = ps.get(k).descriptorString();
                    if (!pd.equals("Ljava/lang/Object;") && !pd.equals("Ljava/lang/Class;")) continue;
                    V av = vs.size() - ps.size() + k >= 0 ? vs.get(vs.size() - ps.size() + k) : UNKNOWN;
                    String to = String.join(" ", owner, name, inv.type().stringValue(), String.valueOf(k));
                    String typed = held(av.type(), av.call());  // (a call's result: its generic return, looked up by build.py)
                    List<String> what = new ArrayList<>();  // (a parameter of its own is passed on, and has its type too)
                    if (av.param() != null) what.add("pass " + av.param());
                    if (pd.equals("Ljava/lang/Class;") && av.cls() != null) what.add("json-class-arg " + av.cls());
                    if (pd.equals("Ljava/lang/Object;") && typed != null) what.add("json-arg " + typed);
                    if (pd.equals("Ljava/lang/Object;") && typed == null && av.param() == null) what.add("json-unknown-arg -");  // (supplier.get())
                    for (String w : what)
                      wrapped.println(String.join("\t", cls, caller, String.valueOf(line), w.split(" ")[0] + " " + to + " " + w.split(" ", 2)[1], callerDesc));
                  }
                if (name.equals("<init>") && owner.equals("org/springframework/http/ResponseEntity") && sinceNew != null) {
                  for (String[] t : sinceNew) wrapped.println(String.join("\t", cls, caller, String.valueOf(line), t[1], callerDesc));
                  sinceNew = null;
                }
                top = name.equals("<init>") ? "L" + owner + ";" : inv.typeSymbol().returnType().descriptorString();
                topCall = String.join(" ", owner, name, inv.type().stringValue());
                if (owner.equals("java/util/Optional") && List.of("of", "ofNullable").contains(name) && held != null) {
                  // an Optional of what it was given: what a later map(ResponseEntity::ok) wraps
                  if (held.startsWith("call ")) topCall = held.substring(5);
                  else { top = "Ljava/util/Optional<" + held + ">;"; topCall = null; }
                }
              }
              if (e instanceof LabelTarget) vs.clear();
              else if (e instanceof ConstantInstruction c)
                vs.add(c.constantValue() instanceof ClassDesc cd ? new V("Ljava/lang/Class;", null, cd.descriptorString())
                    : c.constantValue() instanceof String ? new V("Ljava/lang/String;", null, null) : UNKNOWN);
              else if (e instanceof LoadInstruction ld) vs.add(new V(ld.typeKind() == TypeKind.REFERENCE ? top : null, paramAt.get(ld.slot()), null));
              else if (e instanceof StoreInstruction) pop(vs);
              else if (e instanceof FieldInstruction fi) {
                if (fi.opcode() == Opcode.GETFIELD || fi.opcode() == Opcode.PUTSTATIC) pop(vs);
                if (fi.opcode() == Opcode.PUTFIELD) { pop(vs); pop(vs); }
                if (fi.opcode() == Opcode.GETFIELD || fi.opcode() == Opcode.GETSTATIC) vs.add(new V(fi.typeSymbol().descriptorString(), null, null, topCall));
              } else if (e instanceof NewObjectInstruction no) vs.add(new V("L" + no.className().asInternalName() + ";", null, null));
              else if (e instanceof StackInstruction si && si.opcode() == Opcode.DUP) vs.add(vs.isEmpty() ? UNKNOWN : vs.get(vs.size() - 1));
              else if (e instanceof StackInstruction si && si.opcode() == Opcode.POP) pop(vs);
              else if (e instanceof TypeCheckInstruction tc && tc.opcode() == Opcode.CHECKCAST) { V v = pop(vs); vs.add(new V(tc.type().asSymbol().descriptorString(), v.param(), v.cls())); }
              else if (e instanceof InvokeInstruction iv) {
                for (int k = 0; k < iv.typeSymbol().parameterList().size(); k++) pop(vs);
                if (iv.opcode() != Opcode.INVOKESTATIC) pop(vs);
                if (!iv.typeSymbol().returnType().descriptorString().equals("V")) vs.add(new V(top, null, null, topCall));
              } else if (e instanceof InvokeDynamicInstruction dy) {
                for (int k = 0; k < dy.typeSymbol().parameterList().size(); k++) pop(vs);
                vs.add(new V(dy.typeSymbol().returnType().descriptorString(), null, null));
              } else if (e instanceof Instruction) vs.clear();
              if (sinceNew != null && top != null && top != was && held(top, topCall) != null)
                sinceNew.add(new String[] {top, held(top, topCall)});
              if (e instanceof LineNumber ln) {
                if (ln.line() > fileLines) continue;  // Kotlin inline code from another file: not a line of this file
                line = ln.line(); if (first < 0 || line < first) first = line; last = Math.max(last, line);
              }
              else if (e instanceof ConstantInstruction ci && ci.constantValue() instanceof String str) {
                pending.add(String.join("\t", cls, caller, String.valueOf(line), String.valueOf(order++), esc(str)));
                left.add(esc(str));
                pushed = esc(str);
              } else if (e instanceof InvokeInstruction inv) {
                nullCheck = inv.owner().asInternalName().equals("java/util/Objects") && inv.name().stringValue().equals("requireNonNull");
                for (String p : pending) strings.println(p + "\t" + inv.name().stringValue() + "\t" + callerDesc);
                pending.clear();
                if (inv.owner().asInternalName().equals("org/springframework/test/web/servlet/request/MockMvcRequestBuilders")) {
                  String url = left.stream().filter(x -> x.startsWith("/")).findFirst().orElse(null);
                  for (String path : url != null ? List.of(url.split(ALT)) : sourced)
                    requests.println(String.join("\t", cls, caller, String.valueOf(line), inv.name().stringValue(), path, callerDesc));
                  left.clear();
                } else if (inv.owner().asInternalName().equals("java/net/URI") && List.of("create", "<init>").contains(inv.name().stringValue())) {
                  if (inv.name().stringValue().equals("create")) pushed = justPushed;  // a URI of the string: still the URL
                } else {
                  // a constructor given an address: a test's own request class (extends MockHttpServletRequest)
                  // makes its request there; build.py keeps the row only for such a class ("new <class>")
                  String given = null;
                  for (String x : left) if (x.startsWith("/")) given = x;
                  if (given != null && inv.name().stringValue().equals("<init>") && inv.typeSymbol().parameterList().contains(ConstantDescs.CD_String))
                    for (String g : given.split(ALT))
                      requests.println(String.join("\t", cls, caller, String.valueOf(line), "new " + inv.owner().asInternalName(), g, callerDesc));
                  take(left, inv.typeSymbol().parameterList(), justPushed != null);
                  // a void call is a whole statement: what it did not take was an argument of something done
                  if (inv.typeSymbol().returnType().descriptorString().equals("V") && !inv.name().stringValue().equals("<init>")) left.clear();
                }
                calls.println(String.join("\t", cls, caller, String.valueOf(line), inv.opcode().name().toLowerCase(),
                    inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), callerDesc));
                if (caller.equals("<clinit>"))  // in order with the putstatic after it: the value these calls make
                  fields.println(String.join("\t", cls, caller, String.valueOf(line), "call",
                      inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), callerDesc));
                nCall++;
              } else if (e instanceof FieldInstruction fi && (fi.opcode() == Opcode.GETSTATIC || fi.opcode() == Opcode.PUTSTATIC)) {
                fields.println(String.join("\t", cls, caller, String.valueOf(line), fi.opcode() == Opcode.GETSTATIC ? "get" : "put",
                    fi.owner().asInternalName(), fi.name().stringValue(), fi.type().stringValue(), callerDesc));
              } else if (e instanceof InvokeDynamicInstruction indy) {
                if (indy.name().stringValue().equals("makeConcatWithConstants") && indy.bootstrapArgs().size() > 0
                    && indy.bootstrapArgs().get(0) instanceof String recipe) {
                  String text = typed(recipe, indy.typeSymbol().parameterList());
                  pending.add(String.join("\t", cls, caller, String.valueOf(line), String.valueOf(order++), esc(text)));
                  take(left, indy.typeSymbol().parameterList(), justPushed != null);
                  left.add(esc(text));
                  pushed = esc(text);
                }
                // method references and lambdas: the target method handle sits in the bootstrap arguments
                for (ConstantDesc arg : indy.bootstrapArgs()) {
                  if (arg instanceof DirectMethodHandleDesc mh && mh.owner().descriptorString().equals("L" + cls + ";")
                      && mh.methodName().startsWith("lambda$")) {
                    // its String captures take the last strings pushed, in order; each one's slot in the lambda
                    var ps = indy.typeSymbol().parameterList();
                    int slot = 0, strs = (int) ps.stream().filter(ConstantDescs.CD_String::equals).count(), seen = 0;
                    for (ClassDesc p : ps) {
                      if (p.equals(ConstantDescs.CD_String) && strs <= left.size()) {
                        String v = left.get(left.size() - strs + seen++);
                        if (v.startsWith("/"))
                          captured.computeIfAbsent(mh.methodName() + mh.lookupDescriptor(), k -> new HashMap<>()).put(slot, v);
                      }
                      slot += List.of("J", "D").contains(p.descriptorString()) ? 2 : 1;
                    }
                  }
                  if (arg instanceof DirectMethodHandleDesc mh) {
                    // opt.map(ResponseEntity::ok): it wraps what opt holds, written as the call that made opt, or opt's
                    // generic type when it is a local variable (Optional<View> r = find())
                    if (mh.owner().descriptorString().startsWith("Lorg/springframework/http/ResponseEntity") && (wasCall != null
                        || was != null && was.contains("<")) && List.of("ok", "body", "of").contains(mh.methodName()))
                      wrapped.println(String.join("\t", cls, caller, String.valueOf(line), wasCall != null ? "call " + wasCall : was, callerDesc));
                    calls.println(String.join("\t", cls, caller, String.valueOf(line), "indy",
                        mh.owner().descriptorString().replaceAll("^L|;$", ""), mh.methodName(), mh.lookupDescriptor(), callerDesc));
                    if (caller.equals("<clinit>"))  // ORDER = comparing(Code::key): part of the value too
                      fields.println(String.join("\t", cls, caller, String.valueOf(line), "call",
                          mh.owner().descriptorString().replaceAll("^L|;$", ""), mh.methodName(), mh.lookupDescriptor(), callerDesc));
                    nCall++;
                  }
                }
              }
            }
            for (String p : pending) strings.println(p + "\t\t" + callerDesc);
            methods.println(String.join("\t", cls, caller, String.valueOf(first), String.valueOf(last), mm.methodType().stringValue(), bridge));
          }
        }
      }
    }
    System.err.printf("classes %d, call edges %d, %.2f s%n", nClass, nCall, (System.nanoTime() - t0) / 1e9);
  }

  static void names(PrintWriter out, String cls, String kind, String member, String desc, AttributedElement e) {
    var all = new ArrayList<Annotation>();
    e.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> all.addAll(x.annotations()));
    e.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(x -> all.addAll(x.annotations()));
    for (Annotation a : all) {
      String t = a.className().stringValue();
      out.println(String.join("\t", cls, kind, member, desc, t.substring(Math.max(t.lastIndexOf('/'), t.lastIndexOf('$')) + 1, t.length() - 1)));
      // @JsonDeserialize(using = Ours.class): the class Jackson reads that field (or class) with
      if (t.equals("Lcom/fasterxml/jackson/databind/annotation/JsonDeserialize;"))
        for (var el : a.elements())
          if (el.name().stringValue().equals("using") && el.value() instanceof AnnotationValue.OfClass c)
            out.println(String.join("\t", cls, kind, member, desc, "JsonDeserialize.using=" + c.classSymbol().descriptorString().replaceAll("^L|;$", "")));
      // @Query("SELECT ..."): Room DAO SQL (enum names and API paths written as SQL strings)
      if (t.equals("Landroidx/room/Query;"))
        for (var el : a.elements())
          if (el.name().stringValue().equals("value") && el.value() instanceof AnnotationValue.OfString s)
            out.println(String.join("\t", cls, kind, member, desc, "Query.value=" + esc(s.stringValue())));
    }
  }

  // enum values in the annotations of a class, field or method, and in the default of an annotation's own method
  static void enumValues(PrintWriter out, String cls, String kind, String member, String desc, AttributedElement e) {
    var values = new ArrayList<AnnotationValue>();
    var all = new ArrayList<Annotation>();
    e.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> all.addAll(x.annotations()));
    e.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(x -> all.addAll(x.annotations()));
    for (Annotation a : all) for (AnnotationElement el : a.elements()) values.add(el.value());
    e.findAttribute(Attributes.annotationDefault()).ifPresent(x -> values.add(x.defaultValue()));
    while (!values.isEmpty()) {
      AnnotationValue v = values.remove(values.size() - 1);
      if (v instanceof AnnotationValue.OfEnum en) {
        String t = en.className().stringValue();
        out.println(String.join("\t", cls, member, "-1", "ann-" + kind, t.substring(1, t.length() - 1), en.constantName().stringValue(), t, desc));
      } else if (v instanceof AnnotationValue.OfArray arr) {
        values.addAll(arr.values());
      } else if (v instanceof AnnotationValue.OfAnnotation in) {
        for (AnnotationElement el : in.annotation().elements()) values.add(el.value());
      }
    }
  }

  static void signature(PrintWriter out, String cls, String kind, String member, String desc, AttributedElement e) {
    out.println(String.join("\t", cls, kind, member, desc, e.findAttribute(Attributes.signature()).map(x -> x.signature().stringValue()).orElse(desc)));
  }

  // each \u0001 in a concat recipe is the next argument: write it as {its type}, e.g. {String}, {UUID}, {long}
  static String typed(String recipe, List<ClassDesc> params) {
    var sb = new StringBuilder();
    int k = 0;
    for (char ch : recipe.toCharArray()) {
      if (ch == '\u0001') sb.append('{').append(k < params.size() ? params.get(k++).displayName() : "").append('}');
      else sb.append(ch);
    }
    return sb.toString();
  }

  // Kotlin numbers the code it inlines from other files past the end of this file. The SMAP in SourceDebugExtension
  // says how many lines are this file's own: "*L" then "1#1,<lines>:1".
  static int fileLines(ClassModel cm) {
    return cm.findAttribute(Attributes.sourceDebugExtension()).map(x -> {
      var m = java.util.regex.Pattern.compile("\\*L\\s+1#1,(\\d+):1").matcher(new String(x.contents(), java.nio.charset.StandardCharsets.UTF_8));
      return m.find() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
    }).orElse(Integer.MAX_VALUE);
  }

  static String esc(String s) { return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r").replace("\u0001", "{}"); }

  // @PathVariable UUID id, or @PathVariable("id") UUID x: print id and UUID. A name the compiler did not keep is skipped.
  // the "/..." strings of a method's @ValueSource(strings = {...})
  static List<String> valueSource(MethodModel mm) {
    List<String> out = new ArrayList<>();
    mm.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> {
      for (Annotation a : x.annotations()) {
        if (!a.classSymbol().descriptorString().equals("Lorg/junit/jupiter/params/provider/ValueSource;")) continue;
        for (AnnotationElement el : a.elements())
          if (el.name().stringValue().equals("strings") && el.value() instanceof AnnotationValue.OfArray arr)
            for (AnnotationValue v : arr.values())
              if (v instanceof AnnotationValue.OfString str && str.stringValue().startsWith("/")) out.add(esc(str.stringValue()));
      }
    });
    return out;
  }

  // what a wrapped value is, as wrapped-values.tsv writes it: its type when that says more than a java/ class, else the
  // call that gave it ("call owner name desc": its generic return, List<Dto>, is in that method's signature)
  static String held(String type, String call) {
    if (type == null || !type.startsWith("L")) return null;
    if (!type.startsWith("Ljava/") || type.contains("<")) return type;
    return call != null && !call.startsWith("java/") ? "call " + call : null;
  }

  // a call takes the last strings pushed, one for each String parameter, and for an Object or CharSequence last
  // parameter, when the instruction before the call pushed a string (check("/x"); not String.valueOf(id), norm(id))
  static void take(List<String> left, List<ClassDesc> ps, boolean stringOnTop) {
    if (!stringOnTop) return;
    for (int i = 0; i < ps.size(); i++) {
      String p = ps.get(i).descriptorString();
      if (!left.isEmpty() && (p.equals("Ljava/lang/String;") || i == ps.size() - 1 && stringOnTop
          && List.of("Ljava/lang/Object;", "Ljava/lang/CharSequence;").contains(p)))
        left.remove(left.size() - 1);
    }
  }

  static void pathVariables(PrintWriter out, String cls, MethodModel mm) {
    var anns = mm.findAttribute(Attributes.runtimeVisibleParameterAnnotations()).map(x -> x.parameterAnnotations()).orElse(List.of());
    var names = mm.findAttribute(Attributes.methodParameters()).map(x -> x.parameters()).orElse(List.of());
    var types = mm.methodTypeSymbol().parameterList();
    if (names.size() == types.size())  // a parameter's own name (javac -parameters): MyBatis calls it that without @Param
      for (int i = 0; i < types.size(); i++)
        if (names.get(i).name().isPresent())
          out.println(String.join("\t", cls, mm.methodName().stringValue(), "Name", names.get(i).name().get().stringValue(), String.valueOf(i), mm.methodType().stringValue()));
    if (anns.size() != types.size()) return;
    for (int i = 0; i < types.size(); i++) {
      for (Annotation a : anns.get(i)) {
        String an = a.className().stringValue();
        // a handler parameter Spring fills from elsewhere than the body (the user, a path, a header): JSON does not fill it
        if (an.equals("Lorg/springframework/security/core/annotation/AuthenticationPrincipal;") || an.startsWith("Lorg/springframework/web/bind/annotation/")
            && List.of("PathVariable;", "RequestParam;", "RequestHeader;", "CookieValue;", "RequestAttribute;", "SessionAttribute;", "MatrixVariable;")
                .contains(an.substring(an.lastIndexOf('/') + 1)))
          out.println(String.join("\t", cls, mm.methodName().stringValue(), "NotBody", "", String.valueOf(i), mm.methodType().stringValue()));
        else if (!an.startsWith("Ljava/") && !an.startsWith("Lorg/springframework/"))  // maybe made of one (@CurrentUser)
          out.println(String.join("\t", cls, mm.methodName().stringValue(), "AnnotatedBy", an.substring(1, an.length() - 1), String.valueOf(i), mm.methodType().stringValue()));
        if (a.className().stringValue().equals("Lorg/apache/ibatis/annotations/Param;"))  // MyBatis: the name SQL calls it
          for (AnnotationElement el : a.elements())
            if (el.value() instanceof AnnotationValue.OfString s)
              out.println(String.join("\t", cls, mm.methodName().stringValue(), "Param", s.stringValue(), String.valueOf(i), mm.methodType().stringValue()));
        if (!a.className().stringValue().equals("Lorg/springframework/web/bind/annotation/PathVariable;")) continue;
        String name = names.size() == types.size() ? names.get(i).name().map(Utf8Entry::stringValue).orElse("") : "";
        for (AnnotationElement el : a.elements()) {
          if (el.value() instanceof AnnotationValue.OfString s && !s.stringValue().isEmpty()) name = s.stringValue();
        }
        if (!name.isEmpty()) out.println(String.join("\t", cls, mm.methodName().stringValue(), "PathVariable", name,
            types.get(i).displayName(), mm.methodType().stringValue()));
      }
    }
  }

  // Spring @RequestMapping / @GetMapping ...: print path and method values
  static void mappings(PrintWriter out, String cls, String method, String desc, List<Annotation> anns) {
    for (Annotation a : anns) {
      String t = a.className().stringValue();
      if (!t.startsWith("Lorg/springframework/web/bind/annotation/") || !t.endsWith("Mapping;")) continue;
      String name = t.substring(t.lastIndexOf('/') + 1, t.length() - 1);
      boolean any = false;
      for (AnnotationElement el : a.elements()) {
        String key = el.name().stringValue();
        if (!List.of("value", "path", "method", "headers").contains(key)) continue;
        List<AnnotationValue> vals = el.value() instanceof AnnotationValue.OfArray arr ? arr.values() : List.of(el.value());
        for (AnnotationValue v : vals) {
          String sv = v instanceof AnnotationValue.OfString os ? os.stringValue()
              : v instanceof AnnotationValue.OfEnum oe ? oe.constantName().stringValue() : v.toString();
          out.println(String.join("\t", cls, method, name, key, sv, desc));
          any = true;
        }
      }
      if (!any) out.println(String.join("\t", cls, method, name, "value", "", desc));
    }
  }
}

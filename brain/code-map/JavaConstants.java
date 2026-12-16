// Read Java sources with javac and print where code reads a constant of this repo. The compiler copies a constant's
// value (static final String MAX = "..."; @Max(MAX)) into the code that uses it, so the .class files no longer name it.
// Usage: java JavaConstants.java <out.tsv> <source-root>...
// Writes rows: decl, file, line, class, constant
//          and use, file, line, class, m|f|s|c, member, parameter types (simple names, comma-separated), owner class, constant
// for a read in a method (m), an instance field's initializer or annotation (f), a static field's (s), or a class
// annotation (c). Classes are binary
// names (a/b/Outer$Inner). Libraries are not on the class path: their types stay unresolved, which is enough here.
import com.sun.source.tree.*;
import com.sun.source.util.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.*;
import javax.lang.model.util.*;
import javax.tools.*;

public class JavaConstants {
  public static void main(String[] args) throws IOException {
    List<Path> files = new ArrayList<>();
    for (int a = 1; a < args.length; a++) {
      if (!Files.isDirectory(Path.of(args[a]))) continue;
      try (var w = Files.walk(Path.of(args[a]))) { w.filter(p -> p.toString().endsWith(".java")).forEach(files::add); }
    }
    if (files.isEmpty()) { Files.writeString(Path.of(args[0]), ""); return; }  // no sources (a repo without that module)
    var javac = ToolProvider.getSystemJavaCompiler();
    var fm = javac.getStandardFileManager(null, null, null);
    var task = (JavacTask) javac.getTask(null, fm, d -> {}, List.of("-proc:none", "-implicit:none"), null, fm.getJavaFileObjectsFromPaths(files));
    List<CompilationUnitTree> units = new ArrayList<>();
    task.parse().forEach(units::add);
    task.analyze();
    Trees trees = Trees.instance(task);
    Elements elements = task.getElements();
    Types types = task.getTypes();
    try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))) {
      for (CompilationUnitTree u : units) {
        String file = u.getSourceFile().toUri().getPath();
        LineMap lines = u.getLineMap();
        new TreePathScanner<Void, Void>() {
          long line(Tree t) { return lines.getLineNumber(trees.getSourcePositions().getStartPosition(u, t)); }

          String binary(Element e) { return e instanceof TypeElement t ? elements.getBinaryName(t).toString().replace('.', '/') : ""; }

          String simple(TypeMirror t) {
            if (t.getKind() == TypeKind.ARRAY) return simple(((ArrayType) t).getComponentType()) + "[]";
            String s = types.erasure(t).toString().replaceAll("<.*>", "");
            return s.substring(s.lastIndexOf('.') + 1);
          }

          @Override public Void visitBlock(BlockTree b, Void x) {  // a static block's lines
            if (b.isStatic() && trees.getElement(getCurrentPath().getParentPath()) instanceof TypeElement t)
              out.println(String.join("\t", "block", file, String.valueOf(line(b)), binary(t), "",
                  String.valueOf(lines.getLineNumber(trees.getSourcePositions().getEndPosition(u, b)))));
            return super.visitBlock(b, x);
          }

          // a statement of a static block: the static field it gives a value (X = ...) or fills (X.put(...)), else ""
          @Override public Void visitExpressionStatement(ExpressionStatementTree s, Void x) {
            TreePath p = getCurrentPath().getParentPath();
            while (p != null && !(p.getLeaf() instanceof ClassTree) && !(p.getLeaf() instanceof MethodTree)
                   && !(p.getLeaf() instanceof LambdaExpressionTree)
                   && !(p.getLeaf() instanceof BlockTree b && b.isStatic())) p = p.getParentPath();
            if (p != null && p.getLeaf() instanceof BlockTree && trees.getElement(p.getParentPath()) instanceof TypeElement t) {
              ExpressionTree e = s.getExpression();
              if (e instanceof AssignmentTree a) e = a.getVariable();
              else if (e instanceof CompoundAssignmentTree a) e = a.getVariable();
              String target = "";
              while (true) {
                if (e instanceof MethodInvocationTree m) e = m.getMethodSelect();
                Element el = trees.getElement(new TreePath(getCurrentPath(), e));
                if (el instanceof VariableElement f && f.getKind() == ElementKind.FIELD && f.getModifiers().contains(Modifier.STATIC)
                    && f.getEnclosingElement().equals(t)) { target = f.getSimpleName().toString(); break; }
                if (e instanceof MemberSelectTree ms) e = ms.getExpression();
                else break;
              }
              out.println(String.join("\t", "stmt", file, String.valueOf(line(s)), binary(t), target,
                  String.valueOf(lines.getLineNumber(trees.getSourcePositions().getEndPosition(u, s)))));
            }
            return super.visitExpressionStatement(s, x);
          }

          @Override public Void visitVariable(VariableTree v, Void x) {
            // every static field's declaration lines: what <clinit> does on them makes that field (a static block: none)
            if (trees.getElement(getCurrentPath()) instanceof VariableElement f && (f.getKind() == ElementKind.ENUM_CONSTANT
                || f.getKind() == ElementKind.FIELD && f.getModifiers().contains(Modifier.STATIC) && f.getConstantValue() == null))
              out.println(String.join("\t", "field", file, String.valueOf(line(v)), binary(f.getEnclosingElement()), f.getSimpleName().toString(),
                  String.valueOf(lines.getLineNumber(trees.getSourcePositions().getEndPosition(u, v)))));
            if (trees.getElement(getCurrentPath()) instanceof VariableElement f && f.getKind() == ElementKind.FIELD && f.getConstantValue() != null)
              out.println(String.join("\t", "decl", file, String.valueOf(line(v)), binary(f.getEnclosingElement()), f.getSimpleName().toString(),
                  String.valueOf(lines.getLineNumber(trees.getSourcePositions().getEndPosition(u, v)))));  // its last line: a text block's closing quotes
            return super.visitVariable(v, x);
          }

          void read(Tree t) {
            if (!(trees.getElement(getCurrentPath()) instanceof VariableElement c) || c.getKind() != ElementKind.FIELD
                || c.getConstantValue() == null || trees.getPath(c) == null) return;  // only constants declared in these sources
            String kind = "c", member = "", params = "", cls = "";
            for (TreePath p = getCurrentPath().getParentPath(); p != null; p = p.getParentPath()) {
              Tree leaf = p.getLeaf();
              if (leaf instanceof MethodTree && kind.equals("c") && trees.getElement(p) instanceof ExecutableElement m) {
                kind = "m";
                member = m.getKind() == ElementKind.CONSTRUCTOR ? "<init>" : m.getSimpleName().toString();
                params = String.join(",", m.getParameters().stream().map(q -> simple(q.asType())).toList());
              } else if (leaf instanceof VariableTree && kind.equals("c") && p.getParentPath().getLeaf() instanceof ClassTree) {
                Element f = trees.getElement(p);
                kind = f != null && f.getModifiers().contains(Modifier.STATIC) ? "s" : "f";
                member = ((VariableTree) leaf).getName().toString();
              } else if (leaf instanceof BlockTree b && kind.equals("c") && b.isStatic() && p.getParentPath().getLeaf() instanceof ClassTree) {
                kind = "s";  // static { ... }: the class loading, as a static field's initializer; an instance block is every constructor
              } else if (leaf instanceof ClassTree) {
                cls = binary(trees.getElement(p));
                break;
              }
            }
            out.println(String.join("\t", "use", file, String.valueOf(line(t)), cls, kind, member, params,
                binary(c.getEnclosingElement()), c.getSimpleName().toString()));
          }

          @Override public Void visitIdentifier(IdentifierTree t, Void x) { read(t); return super.visitIdentifier(t, x); }

          @Override public Void visitMemberSelect(MemberSelectTree t, Void x) { read(t); return super.visitMemberSelect(t, x); }
        }.scan(u, null);
      }
    }
  }
}

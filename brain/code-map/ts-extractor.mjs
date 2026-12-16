// Read the frontend with the TypeScript compiler and print, tab-separated:
//   fn     file  function  first line  last line          a named function (a node of the map)
//   call   file  function  line  callee file  callee      a call (or JSX use) the compiler resolved to one of our functions,
//                                                          or the function used as a value (rows.filter(isRow)),
//                                                          or an interface member to a function that implements it
//   route  file  line  METHOD  path  function            an HTTP call
//   value  file  name  line                              an exported top-level const that is not a function (MAX_PHOTOS = 5)
//   reads  file  function  line  value file  value        code that names such a value (function is the value itself when one
//                                                          value is made from another)
// "function" is the nearest named function around the code, or empty for top-level code (a test's it(...) blocks).
// A run-time part of the path is written as {its type}, e.g. /api/incidents/{string}.
// Usage: node ts-extractor.mjs <path-to-typescript-package> <frontend/src>
// function is the nearest named function around the call (an unnamed arrow belongs to the function around it), or empty.
// Recognises client.get/post/put/patch/delete/request(...), apiRequest(...) and the platform's fetch(...); resolves a path given as a
// variable or as a call to a path-building function by following the compiler's symbol to its definition.
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const ts = createRequire(import.meta.url)(process.argv[2]);
const root = path.resolve(process.argv[3]);
const files = [];
(function walk(d) {
  for (const e of fs.readdirSync(d, { withFileTypes: true })) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) walk(p);
    else if (/\.tsx?$/.test(e.name) && !e.name.endsWith('.d.ts')) files.push(p);
  }
})(root);

const program = ts.createProgram(files, {
  target: ts.ScriptTarget.ESNext, module: ts.ModuleKind.ESNext, moduleResolution: ts.ModuleResolutionKind.Bundler,
  jsx: ts.JsxEmit.Preserve, noEmit: true, skipLibCheck: true,
});
const checker = program.getTypeChecker();
const VERBS = new Set(['get', 'post', 'put', 'patch', 'delete', 'request']);

// the method a client.get(...) calls sends HTTP: a known HTTP library's, or ours whose body (or, declared in an
// interface, whose file) calls fetch. shortcut: another HTTP library is not known, add it to HTTP_LIBS
const HTTP_LIBS = /\/node_modules\/(@types\/)?(axios|ky|ofetch|redaxios|got|wretch|superagent|undici)\//;
function sends(d) {
  if (!d) return false;
  const file = d.getSourceFile().fileName;
  if (file.includes('/node_modules/')) return HTTP_LIBS.test(file);
  const body = ts.isPropertyAssignment(d) ? d.initializer : ts.isMethodDeclaration(d) ? d.body : null;
  return /\bfetch\b/.test((body ?? d.getSourceFile()).getText());
}

function declOf(node) {
  let s = checker.getSymbolAtLocation(node);
  if (s && s.flags & ts.SymbolFlags.Alias) s = checker.getAliasedSymbol(s);
  return s?.valueDeclaration ?? s?.declarations?.[0];
}

// A run-time part of a path as "{type}": the literal values if the type is a union of them, else the type's name.
function slot(e) {
  const t = checker.getTypeAtLocation(e);
  const parts = t.isUnion() ? t.types : [t];
  if (parts.every(p => p.isStringLiteral() || p.isNumberLiteral())) return '{' + parts.map(p => `'${p.value}'`).join('|') + '}';
  return '{' + checker.typeToString(t).replace(/[/{}\s]/g, '') + '}';
}

// The path an expression evaluates to, with "{type}" or "{}" for each part only known at run time; null if unknown.
function pathOf(e, depth = 0) {
  if (!e || depth > 5) return null;
  if (ts.isParenthesizedExpression(e) || ts.isAsExpression(e)) return pathOf(e.expression, depth);
  if (ts.isStringLiteral(e) || ts.isNoSubstitutionTemplateLiteral(e)) return e.text;
  if (ts.isTemplateExpression(e)) return e.head.text + e.templateSpans.map(s => slot(s.expression) + s.literal.text).join('');
  if (ts.isBinaryExpression(e) && e.operatorToken.kind === ts.SyntaxKind.PlusToken)
    return (pathOf(e.left, depth + 1) ?? '{}') + (pathOf(e.right, depth + 1) ?? '{}');
  if (ts.isIdentifier(e)) {
    const d = declOf(e);
    return d && ts.isVariableDeclaration(d) && d.initializer ? pathOf(d.initializer, depth + 1) : null;
  }
  if (ts.isCallExpression(e)) {
    let d = declOf(e.expression);
    if (d && ts.isVariableDeclaration(d)) d = d.initializer;
    if (!d || !(ts.isFunctionDeclaration(d) || ts.isArrowFunction(d) || ts.isFunctionExpression(d) || ts.isMethodDeclaration(d)) || !d.body) return null;
    if (!ts.isBlock(d.body)) return pathOf(d.body, depth + 1);
    let found = null;
    (function visit(n) {
      if (found !== null || ts.isFunctionLike(n)) return;
      if (ts.isReturnStatement(n)) found = pathOf(n.expression, depth + 1);
      else ts.forEachChild(n, visit);
    })(d.body);
    return found;
  }
  return null;
}

function propName(n) { return n.name && (ts.isIdentifier(n.name) || ts.isStringLiteral(n.name)) ? n.name.text : null; }

// owner of an object literal that is an API of its own: the variable it is assigned to, or the function that returns
// it. An object passed as an argument (useMutation({ mutationFn })) has no owner: its functions are lambdas of the
// function around them, like any unnamed arrow.
function objectOwner(obj) {
  let v = obj.parent;
  while (v && (ts.isParenthesizedExpression(v) || ts.isAsExpression(v) || ts.isSatisfiesExpression(v))) v = v.parent;
  if (v && ts.isVariableDeclaration(v) && ts.isIdentifier(v.name)) return v.name.text;
  if (v && (ts.isReturnStatement(v) || ts.isArrowFunction(v))) return enclosing(obj) || null;
  return null;
}

const isWrapper = n => ts.isParenthesizedExpression(n) || ts.isAsExpression(n) || ts.isSatisfiesExpression(n) || ts.isNonNullExpression(n);

// The variable that a library makes from this unnamed function: top-level const useX = create()(fn), const Page = lazy(fn),
// or a local const f = useCallback(fn, deps). The function goes by that name.
function wrappingVar(fn) {
  if (!ts.isCallExpression(fn.parent)) return null;
  let p = fn.parent;
  while (ts.isCallExpression(p.parent) || ts.isPropertyAccessExpression(p.parent) || isWrapper(p.parent)) p = p.parent;
  const v = p.parent;
  if (!ts.isVariableDeclaration(v) || !ts.isIdentifier(v.name) || !callable(v)) return null;
  if (ts.isSourceFile(v.parent.parent.parent)) return v;
  let e = fn.parent;
  while (isWrapper(e.parent)) e = e.parent;
  const c = fn.parent.expression;
  const name = ts.isIdentifier(c) ? c.text : ts.isPropertyAccessExpression(c) ? c.name.text : null;
  return e.parent === v && name === 'useCallback' && fn.parent.arguments[0] === fn ? v : null;
}

const aliased = s => s && s.flags & ts.SymbolFlags.Alias ? checker.getAliasedSymbol(s) : s;

// a variable a library made into a function or component (lazy, create()(fn)), not data made with a callback (xs.filter(fn))
function callable(v) { return checker.getTypeAtLocation(v.name).getCallSignatures().length > 0; }

// the function that wrappingVar names after a variable with this initializer
function wrappedFn(e) {
  if (isWrapper(e) || ts.isPropertyAccessExpression(e)) return wrappedFn(e.expression);
  if (!ts.isCallExpression(e)) return null;
  for (const a of e.arguments) {
    const f = ts.isArrowFunction(a) || ts.isFunctionExpression(a) ? a : wrappedFn(a);
    if (f) return f;
  }
  return wrappedFn(e.expression);
}

// a function's node name. Two local functions of one name in a file (const visit = ... in two functions) are told apart
// by the named function around them (colorsA.visit), or else by their line (Tile@12)
const named = new Map();  // source file -> how many functions have each own name
function fnName(fn) {
  const own = ownName(fn);
  if (!own || own.includes('.')) return own;
  const sf = fn.getSourceFile();
  if (!named.has(sf)) {
    const count = new Map();
    named.set(sf, count);  // (first: ownName may ask for an outer object's name while counting)
    const walk = n => { const m = ts.isFunctionLike(n) && ownName(n); if (m) count.set(m, (count.get(m) ?? 0) + 1); ts.forEachChild(n, walk); };
    walk(sf);
  }
  if (named.get(sf).get(own) < 2) return own;
  for (let p = fn.parent; p; p = p.parent) if (ts.isFunctionLike(p) && ownName(p)) return fnName(p) + '.' + own;
  for (let p = fn.parent; p; p = p.parent)  // (in unnamed callbacks: test(..., () => {})); a top-level one keeps its name
    if (ts.isFunctionLike(p)) return own + '@' + (sf.getLineAndCharacterOfPosition(fn.getStart()).line + 1);
  return own;
}

function ownName(fn) {
  if (ts.isFunctionDeclaration(fn)) return fn.name?.text ?? null;
  if (ts.isMethodDeclaration(fn) || ts.isMethodSignature(fn) || ts.isPropertySignature(fn)) {
    const c = fn.parent;
    if (ts.isClassLike(c) || ts.isInterfaceDeclaration(c)) return c.name ? c.name.text + '.' + propName(fn) : null;
    if (ts.isTypeLiteralNode(c) && ts.isTypeAliasDeclaration(c.parent)) return c.parent.name.text + '.' + propName(fn);
    if (ts.isObjectLiteralExpression(c)) { const o = objectOwner(c); return o ? o + '.' + propName(fn) : null; }
    return null;
  }
  if (!(ts.isArrowFunction(fn) || ts.isFunctionExpression(fn))) return null;
  const p = fn.parent;
  if (ts.isVariableDeclaration(p) && ts.isIdentifier(p.name)) return p.name.text;
  if (ts.isPropertyAssignment(p)) { const o = objectOwner(p.parent); return o ? o + '.' + propName(p) : null; }
  return wrappingVar(fn)?.name.text ?? null;
}

// the member of an interface or type that an object-literal property, class method or JSX attribute implements, if it is ours
function implemented(member) {
  const c = member.parent, name = propName(member);
  if (!name) return [];
  const types = ts.isObjectLiteralExpression(c) || ts.isJsxAttributes(c) ? [checker.getContextualType(c)]
    : ts.isClassLike(c) ? (c.heritageClauses ?? []).flatMap(h => h.types.map(t => checker.getTypeAtLocation(t))) : [];
  return types.filter(Boolean).flatMap(t => t.isUnion() ? t.types : [t]).flatMap(t => t.getProperty(name)?.declarations ?? [])
    .filter(d => d.getSourceFile().fileName.startsWith(root) && d !== member && fnName(d)
      && (!ts.isPropertySignature(d) || checker.getNonNullableType(checker.getTypeAtLocation(d)).getCallSignatures().length));
}

function enclosingFn(n) {
  for (let p = n.parent; p; p = p.parent) if (ts.isFunctionLike(p) && fnName(p)) return p;
  return null;
}

function enclosing(n) { const f = enclosingFn(n); return f ? fnName(f) : ''; }

// first and last line of a function, from its declaration (the property or variable that names an arrow function)
function lines(fn, sf) {
  const decl = ts.isArrowFunction(fn) || ts.isFunctionExpression(fn) ? wrappingVar(fn) ?? fn.parent : fn;
  const at = pos => sf.getLineAndCharacterOfPosition(pos).line + 1;
  return [at(decl.getStart(sf)), at(fn.getEnd())];
}

// the platform's fetch, also under another name (a parameter of type typeof fetch): the compiler resolves the call to its declaration
function isFetch(call) {
  const d = checker.getResolvedSignature(call)?.declaration;
  return !!d && ts.isFunctionDeclaration(d) && d.name?.text === 'fetch' && d.getSourceFile().isDeclarationFile;
}

function methodOption(arg) {
  if (!arg || !ts.isObjectLiteralExpression(arg)) return null;
  for (const p of arg.properties)
    if (ts.isPropertyAssignment(p) && p.name.getText() === 'method') return pathOf(p.initializer);
  return null;
}

const rel = f => path.relative(path.dirname(root), f);
const isTest = f => /\.(test|spec)\.tsx?$/.test(f);
const seen = new Set();
function fnRecord(fn) {
  const sf = fn.getSourceFile(), key = rel(sf.fileName) + '#' + fnName(fn);
  if (!seen.has(key)) { seen.add(key); console.log(['fn', rel(sf.fileName), fnName(fn), ...lines(fn, sf)].join('\t')); }
}

// <Boundary />, a class component of ours: React calls its render and lifecycle methods
const LIFECYCLE = new Set(['render', 'componentDidMount', 'componentDidUpdate', 'componentWillUnmount', 'shouldComponentUpdate',
  'getSnapshotBeforeUpdate', 'componentDidCatch', 'getDerivedStateFromProps', 'getDerivedStateFromError']);
function lifecycle(tag) {
  const d = declOf(tag);
  if (!d || !ts.isClassDeclaration(d) || !d.getSourceFile().fileName.startsWith(root)) return [];
  return d.members.filter(m => ts.isMethodDeclaration(m) && LIFECYCLE.has(propName(m)) && fnName(m));
}

// the function a call or JSX tag resolves to, if it is a named function of ours
function calleeFn(expr) { return fnOf(declOf(expr)); }

function fnOf(d, depth = 0) {
  if (!d || !d.getSourceFile().fileName.startsWith(root) || depth > 4) return null;
  if ((ts.isVariableDeclaration(d) || ts.isPropertyAssignment(d)) && d.initializer)
    d = (ts.isPropertyAssignment(d) || callable(d) ? wrappedFn(d.initializer) : null) ?? d.initializer;
  // a hook hands its functions back in an object: return { save }, { again: refresh }, { run: inner.run }
  if (ts.isShorthandPropertyAssignment(d)) return fnOf(aliased(checker.getShorthandAssignmentValueSymbol(d))?.valueDeclaration, depth + 1);
  if (ts.isBindingElement(d) && ts.isObjectBindingPattern(d.parent) && !d.dotDotDotToken) {
    const key = d.propertyName ?? d.name;
    const name = ts.isIdentifier(key) || ts.isStringLiteral(key) ? key.text : null;
    const s = name ? checker.getNonNullableType(checker.getTypeAtLocation(d.parent)).getProperty(name) : null;
    return fnOf(s?.valueDeclaration ?? s?.declarations?.[0], depth + 1);
  }
  if (ts.isIdentifier(d) || ts.isPropertyAccessExpression(d)) return fnOf(declOf(d), depth + 1);
  // a member of an interface is a function only if its type can be called: { onClose?: () => void }, not { id: string }
  if (ts.isPropertySignature(d) && !checker.getNonNullableType(checker.getTypeAtLocation(d)).getCallSignatures().length) return null;
  return (ts.isFunctionLike(d) || ts.isPropertySignature(d)) && fnName(d) ? d : null;
}

// the function that name n uses without calling it: rows.filter(isRow), onClick={api.close}, { isRow }, const { open } = api
function valueFn(n) {
  const d = usedFn(n);
  // a member of an interface is a function only if its type can be called: { onClose?: () => void }, not { title: string }
  return d && ts.isPropertySignature(d) && !checker.getNonNullableType(checker.getTypeAtLocation(d)).getCallSignatures().length ? null : d;
}

function usedFn(n) {
  const p = n.parent;
  if (ts.isShorthandPropertyAssignment(p)) {
    const s = checker.getShorthandAssignmentValueSymbol(p);
    return fnOf(aliased(s)?.valueDeclaration);
  }
  if (ts.isBindingElement(p) && ts.isObjectBindingPattern(p.parent) && (p.propertyName ?? p.name) === n) {
    const s = checker.getTypeAtLocation(p.parent).getProperty(n.text);
    return fnOf(s?.valueDeclaration);
  }
  if (p.name === n && !ts.isPropertyAccessExpression(p)) return null;  // a declaration, or the name of a property or attribute
  if (ts.isImportSpecifier(p) || ts.isExportSpecifier(p) || ts.isExportAssignment(p) || ts.isTypeQueryNode(p) || ts.isQualifiedName(p)) return null;
  const e = ts.isPropertyAccessExpression(p) && p.name === n ? p : n;  // api.close: the name at the end is the function
  const q = e.parent;
  if ((ts.isCallExpression(q) || ts.isNewExpression(q)) && q.expression === e) return null;  // a call: printed as one
  if (ts.isJsxOpeningElement(q) || ts.isJsxSelfClosingElement(q) || ts.isJsxClosingElement(q)) return null;
  return calleeFn(n);
}

// the calls outside tests that the compiler resolves to fn
function callsTo(fn) {
  const found = [];
  for (const sf of program.getSourceFiles()) if (sf.fileName.startsWith(root) && !isTest(sf.fileName)) (function visit(n) {
    if (ts.isCallExpression(n) && calleeFn(n.expression) === fn) found.push(n);
    ts.forEachChild(n, visit);
  })(sf);
  return found;
}

// Print the HTTP call n makes to url. When a fetch is given its URL by a parameter, the client is the caller that wrote it.
function route(n, verb, url, depth = 0) {
  const sf = n.getSourceFile(), line = sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1;
  const d = url && ts.isIdentifier(url) && (depth > 0 || isFetch(n)) ? declOf(url) : null;
  if (d && ts.isParameter(d) && fnName(d.parent) && depth < 3) {
    for (const call of callsTo(d.parent)) route(call, verb, call.arguments[d.parent.parameters.indexOf(d)], depth + 1);
    return;
  }
  const p = pathOf(url)?.replace(/^\{[^}]*\}(?=\/)/, '');  // `${baseUrl}/incidents`: the base is added below
  if (!p) console.error('unresolved', path.relative(root, sf.fileName), line, url?.getText(sf) ?? '');
  if (!p?.startsWith('/')) return;
  // shortcut: base URL '/api' is the default in shared/config.ts; a different VITE_API_BASE_URL is not followed.
  const fn = enclosingFn(n);
  if (fn) fnRecord(fn);
  console.log(['route', rel(sf.fileName), line, verb.toUpperCase(), p.startsWith('/api') ? p : '/api' + p, fn ? fnName(fn) : ''].join('\t'));
}

// a top-level const that holds data (keys = { all: ['k'], one: (id) => [...] } too, real = createApi()), exported or
// not, and not a function or an object of only functions (api = { load: () => 1 })
function valueDecl(d) {
  if (d && ts.isBindingElement(d) && ts.isIdentifier(d.name)) {  // const { limit: LIMIT } = CONFIG: LIMIT
    let top = d.parent;  // (only through the patterns: a parameter's ([k, v]) => ... is no value)
    while (top && (ts.isObjectBindingPattern(top) || ts.isArrayBindingPattern(top) || ts.isBindingElement(top))) top = top.parent;
    return top && ts.isVariableDeclaration(top) && valueTop(top) ? d : null;
  }
  if (!d || !ts.isVariableDeclaration(d) || !ts.isIdentifier(d.name)) return null;
  return valueTop(d);
}
// the values a top-level const declares: itself, or each name it destructures
function valuesOf(d) {
  if (!ts.isVariableDeclaration(d) || ts.isIdentifier(d.name)) return valueDecl(d) ? [d] : [];
  if (!valueTop(d)) return [];
  const out = [];
  (function walk(p) { for (const e of p.elements ?? []) if (ts.isBindingElement(e)) ts.isIdentifier(e.name) ? out.push(e) : walk(e.name); })(d.name);
  return out;
}
function valueTop(d) {
  if (!d.initializer || !d.getSourceFile().fileName.startsWith(root)) return null;
  const list = d.parent, stmt = list?.parent;
  if (!(list.flags & ts.NodeFlags.Const) || !ts.isVariableStatement(stmt) || !ts.isSourceFile(stmt.parent)) return null;
  if (fnOf(d)) return null;
  let e = d.initializer;
  while (isWrapper(e)) e = e.expression;
  const isFn = p => ts.isMethodDeclaration(p) || (ts.isPropertyAssignment(p) && ts.isFunctionLike(p.initializer));
  if (ts.isObjectLiteralExpression(e) && e.properties.length && e.properties.every(isFn)) return null;  // its functions are nodes
  return d;
}
const values = new Set();
function valueRecord(d) {
  const sf = d.getSourceFile(), key = rel(sf.fileName) + '#' + d.name.text;
  if (!values.has(key)) { values.add(key); console.log(['value', rel(sf.fileName), d.name.text, sf.getLineAndCharacterOfPosition(d.getStart(sf)).line + 1].join('\t')); }
}

for (const sf of program.getSourceFiles()) {
  if (!sf.fileName.startsWith(root)) continue;
  (function visit(n) {
    if (ts.isVariableDeclaration(n)) valuesOf(n).forEach(valueRecord);  // a value no code reads yet is a node too
    let q = n.parent;  // (typeof CONFIG is a type: no read)
    while (q && ts.isQualifiedName(q)) q = q.parent;
    const typeOnly = ts.isIdentifier(n) && q && ts.isTypeQueryNode(q);
    const short = ts.isIdentifier(n) && ts.isShorthandPropertyAssignment(n.parent);  // { MAX_PHOTOS }
    const v = short ? valueDecl(aliased(checker.getShorthandAssignmentValueSymbol(n.parent))?.valueDeclaration)
      : ts.isIdentifier(n) && !typeOnly && !(n.parent.name === n && !ts.isPropertyAccessExpression(n.parent))
      && !ts.isImportSpecifier(n.parent) && !ts.isExportSpecifier(n.parent) ? valueDecl(declOf(n)) : null;
    if (v) {
      const fn = enclosingFn(n);
      let owners = [];  // the values whose initializer this is: TOTAL = MAX_PHOTOS * LOCAL, { limit: LIMIT } = CONFIG
      for (let p = n.parent; p && !fn; p = p.parent) if (ts.isVariableDeclaration(p) && (owners = valuesOf(p)).length) break;
      if (fn) fnRecord(fn);
      owners.forEach(valueRecord);
      valueRecord(v);
      for (const owner of fn || !owners.length ? [null] : owners) if (owner !== v) console.log(['reads', rel(sf.fileName),
        fn ? fnName(fn) : owner ? owner.name.text : '', sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1,
        rel(v.getSourceFile().fileName), v.name.text].join('\t'));
    }
    const target = ts.isCallExpression(n) || ts.isNewExpression(n) ? n.expression
      : ts.isJsxSelfClosingElement(n) || ts.isJsxOpeningElement(n) ? n.tagName : null;
    const found = target ? calleeFn(target) : ts.isIdentifier(n) ? valueFn(n) : null;
    for (const callee of found ? [found] : target && !ts.isCallExpression(n) && !ts.isNewExpression(n) ? lifecycle(target) : []) {
      const caller = enclosingFn(n);
      let made = null;  // the value whose initializer makes this call: api = createApi(client)
      for (let p = n.parent; p && !caller; p = p.parent) if (ts.isVariableDeclaration(p) && valueDecl(p)) { made = p; break; }
      if (caller) fnRecord(caller);
      if (made) valueRecord(made);
      fnRecord(callee);
      console.log(['call', rel(sf.fileName), caller ? fnName(caller) : made ? made.name.text : '', sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1,
        rel(callee.getSourceFile().fileName), fnName(callee)].join('\t'));
    }
    // a call through an interface reaches the functions that implement it: interface member -> implementation
    const impl = ts.isPropertyAssignment(n) && n.initializer && ts.isFunctionLike(n.initializer) ? n.initializer
      : ts.isPropertyAssignment(n) && n.initializer && ts.isIdentifier(n.initializer) ? fnOf(aliased(checker.getSymbolAtLocation(n.initializer))?.valueDeclaration)  // { load: loadImpl }
      : ts.isMethodDeclaration(n) ? n
      : ts.isShorthandPropertyAssignment(n) ? fnOf(aliased(checker.getShorthandAssignmentValueSymbol(n))?.valueDeclaration)  // { load }
      : ts.isJsxAttribute(n) && n.initializer && ts.isJsxExpression(n.initializer) && n.initializer.expression ? calleeFn(n.initializer.expression)
      : null;
    if (impl && fnName(impl)) for (const d of implemented(ts.isMethodDeclaration(n) ? impl : n)) {
      if (d === impl || isTest(impl.getSourceFile().fileName) && !isTest(d.getSourceFile().fileName)) continue;  // a test fake is not called from production code
      fnRecord(d);
      fnRecord(impl);
      console.log(['call', rel(d.getSourceFile().fileName), fnName(d),  // (a line of this file, so none for another's member)
        d.getSourceFile() === sf ? sf.getLineAndCharacterOfPosition(n.getStart(sf)).line + 1 : '',
        rel(impl.getSourceFile().fileName), fnName(impl)].join('\t'));
    }
    if (ts.isCallExpression(n) && n.arguments.length && !isTest(sf.fileName)) {
      const c = n.expression;
      let verb = null;
      // client.get(...) of an HTTP client (ours, an axios instance): it gives a Promise, a Map's or a cache's get does not
      const promised = ts.isPropertyAccessExpression(c) && !!checker.getApparentType(checker.getTypeAtLocation(n)).getProperty('then');
      if (promised && VERBS.has(c.name.text) && /client/i.test(c.expression.getText(sf)) && sends(declOf(c.name))) {
        verb = c.name.text === 'request' ? methodOption(n.arguments[1]) ?? 'GET' : c.name.text;
      } else if ((ts.isIdentifier(c) && c.text === 'apiRequest') || isFetch(n)) {
        verb = methodOption(n.arguments[1]) ?? 'GET';
      }
      if (verb) route(n, verb, n.arguments[0]);
    }
    ts.forEachChild(n, visit);
  })(sf);
}

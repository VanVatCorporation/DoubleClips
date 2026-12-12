package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Advanced editing, script language v2 (experimental): a few statements around the formula expressions of {@link Expression}.
 * Python-flavoured, not Python: indentation blocks, if / elif / else, for name in range(...), name = value, object.property = value,
 * object.method(...) as a statement, pass, # comments. No def, class, import, while, lists, files or network.
 *
 * What a script can reach is only what the editor hands to run() (names -> numbers, text, booleans and {@link Expression.Host} objects).
 * Everything shares one step budget, so a script always ends. The same source gives the same result on every platform.
 */
public final class Script {
    public static final int MAX_SOURCE = 20_000;
    public static final int MAX_LINES = 500;
    public static final int MAX_NEST = 8;
    public static final int MAX_STEPS = 50_000;
    public static final int MAX_WRITES = 1_000;
    public static final int MAX_LOOP = 1_000;

    public static final class ScriptException extends Exception {
        public final int line;   // 1-based, 0 when not known
        public final String detail;
        public ScriptException(String detail, int line) {
            super(line > 0 ? "Line " + line + ": " + detail : detail);
            this.line = line;
            this.detail = detail;
        }
    }

    // ---- statements ---------------------------------------------------------------------------------------------

    private abstract static class Stmt {
        final int line;
        Stmt(int line) { this.line = line; }
        abstract void run(Run r) throws ScriptException;
    }

    private static final class Pass extends Stmt {
        Pass(int line) { super(line); }
        void run(Run r) throws ScriptException { r.step(line); }
    }

    private static final class ExprStmt extends Stmt {
        final Expression e;
        ExprStmt(Expression e, int line) { super(line); this.e = e; }
        void run(Run r) throws ScriptException { r.step(line); r.eval(e, line); }
    }

    private static final class Assign extends Stmt {
        final String local;          // set for "name = ..."
        final Expression receiver;   // set for "receiver.name = ..."
        final String attr;
        final String op;             // "=", "+", "-", "*", "/"
        final Expression value;
        Assign(String local, Expression receiver, String attr, String op, Expression value, int line) {
            super(line); this.local = local; this.receiver = receiver; this.attr = attr; this.op = op; this.value = value;
        }
        void run(Run r) throws ScriptException {
            r.step(line);
            if (local != null) {
                Object v = r.eval(value, line);
                if (!op.equals("=")) v = combine(op, r.scope.containsKey(local) ? r.scope.get(local) : missing(local, line), v, line);
                r.setLocal(local, v, line);
                return;
            }
            Object target = r.eval(receiver, line);
            if (!(target instanceof Expression.Host)) throw new ScriptException("Cannot set ." + attr + " on " + typeName(target) + ".", line);
            Expression.Host h = (Expression.Host) target;
            Object v = r.eval(value, line);
            try {
                if (!op.equals("=")) v = combine(op, h.get(attr), v, line);
                r.write(line);
                h.set(attr, v);
            } catch (Expression.ExprException e) { throw new ScriptException(e.detail, line); }
        }
        private static Object missing(String n, int line) throws ScriptException { throw new ScriptException("Unknown name '" + n + "'.", line); }
    }

    private static final class If extends Stmt {
        final List<Expression> tests = new ArrayList<>();
        final List<List<Stmt>> blocks = new ArrayList<>();
        List<Stmt> otherwise;
        If(int line) { super(line); }
        void run(Run r) throws ScriptException {
            r.step(line);
            for (int i = 0; i < tests.size(); i++) {
                if (Expression.truthy(r.eval(tests.get(i), line))) { r.runAll(blocks.get(i)); return; }
            }
            if (otherwise != null) r.runAll(otherwise);
        }
    }

    private static final class For extends Stmt {
        final String var;
        final Expression from, to;   // from may be null (range(n))
        final List<Stmt> body;
        For(String var, Expression from, Expression to, List<Stmt> body, int line) { super(line); this.var = var; this.from = from; this.to = to; this.body = body; }
        void run(Run r) throws ScriptException {
            r.step(line);
            long a = from == null ? 0 : whole(r.eval(from, line), line), b = whole(r.eval(to, line), line);
            if (b - a > MAX_LOOP) throw new ScriptException("A loop may repeat at most " + MAX_LOOP + " times.", line);
            for (long i = a; i < b; i++) {
                r.setLocal(var, (double) i, line);
                r.runAll(body);
            }
        }
    }

    private static long whole(Object v, int line) throws ScriptException {
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (!(v instanceof Double)) throw new ScriptException("range() needs numbers.", line);
        double d = (Double) v;
        if (Double.isNaN(d) || Math.abs(d) > 1e9) throw new ScriptException("range() value is out of range.", line);
        return (long) Math.floor(d);
    }

    private static String typeName(Object v) {
        if (v == null) return "None";
        if (v instanceof Boolean) return "a boolean";
        if (v instanceof String) return "a string";
        if (v instanceof Expression.Host) return "an object (" + ((Expression.Host) v).hostType() + ")";
        return "a number";
    }

    private static Object combine(String op, Object l, Object r, int line) throws ScriptException {
        try {
            Map<String, Object> m = new HashMap<>();
            m.put("l", l); m.put("r", r);
            return Expression.compile("l " + op + " r").eval(m);
        } catch (Expression.ExprException e) { throw new ScriptException(e.detail, line); }
    }

    // ---- running ------------------------------------------------------------------------------------------------

    private static final class Run {
        final Map<String, Object> scope;
        final Set<String> readOnly;
        final Expression.Budget budget = new Expression.Budget(MAX_STEPS);
        int writes;
        Run(Map<String, ?> vars) {
            scope = new HashMap<>();
            for (Map.Entry<String, ?> e : vars.entrySet()) scope.put(e.getKey(), e.getValue());
            readOnly = new HashSet<>(scope.keySet());
        }
        void step(int line) throws ScriptException {
            if (++budget.used > budget.max) throw new ScriptException("The script is too long to run.", line);
        }
        void write(int line) throws ScriptException {
            if (++writes > MAX_WRITES) throw new ScriptException("A script may change at most " + MAX_WRITES + " values per run.", line);
        }
        Object eval(Expression e, int line) throws ScriptException {
            try { return e.eval(scope, budget); }
            catch (Expression.ExprException ex) { throw new ScriptException(ex.getMessage(), line); }
        }
        void setLocal(String name, Object v, int line) throws ScriptException {
            if (readOnly.contains(name)) throw new ScriptException("'" + name + "' is read-only.", line);
            scope.put(name, v);
        }
        void runAll(List<Stmt> block) throws ScriptException { for (Stmt s : block) s.run(this); }
    }

    private final List<Stmt> program;
    private final List<Expression> expressions;
    private final Set<String> locals;

    private Script(List<Stmt> program, List<Expression> expressions, Set<String> locals) {
        this.program = program; this.expressions = expressions; this.locals = locals;
    }

    /** Runs the script. vars: Double / String / Boolean / null / Expression.Host values (names are read-only inside the script). */
    public void run(Map<String, ?> vars) throws ScriptException {
        Run r = new Run(vars);
        r.runAll(program);
    }

    /** Names the script reads that are neither in `allowed` nor assigned by the script itself (for "unknown name" warnings before running). */
    public List<String> unknownNames(Set<String> allowed) {
        List<String> out = new ArrayList<>();
        for (Expression e : expressions)
            for (String n : e.names())
                if (!allowed.contains(n) && !locals.contains(n) && !out.contains(n)) out.add(n);
        return out;
    }

    // ---- compiling ----------------------------------------------------------------------------------------------

    private static final class Line {
        final int no, indent;
        final String text;
        Line(int no, int indent, String text) { this.no = no; this.indent = indent; this.text = text; }
    }

    public static Script compile(String source) throws ScriptException {
        if (source == null || source.trim().isEmpty()) throw new ScriptException("The script is empty.", 0);
        if (source.length() > MAX_SOURCE) throw new ScriptException("The script is longer than " + MAX_SOURCE + " characters.", 0);
        String[] raw = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        if (raw.length > MAX_LINES) throw new ScriptException("The script has more than " + MAX_LINES + " lines.", 0);
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < raw.length; i++) {
            String t = stripComment(raw[i]);
            if (t.trim().isEmpty()) continue;
            int ind = 0;
            while (ind < t.length() && t.charAt(ind) == ' ') ind++;
            if (ind < t.length() && t.charAt(ind) == '\t') throw new ScriptException("Indent with spaces, not tabs.", i + 1);
            lines.add(new Line(i + 1, ind, t.trim()));
        }
        if (lines.isEmpty()) throw new ScriptException("The script is empty.", 0);
        Compiler c = new Compiler(lines);
        if (lines.get(0).indent != 0) throw new ScriptException("The first line must not be indented.", lines.get(0).no);
        List<Stmt> prog = c.block(0, 0);
        if (c.i < lines.size()) throw new ScriptException("Unexpected indentation.", lines.get(c.i).no);
        return new Script(prog, c.exprs, c.locals);
    }

    private static String stripComment(String s) {
        char q = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) { if (c == '\\') i++; else if (c == q) q = 0; }
            else if (c == '"' || c == '\'') q = c;
            else if (c == '#') return s.substring(0, i);
        }
        return s;
    }

    private static final class Compiler {
        final List<Line> lines;
        final List<Expression> exprs = new ArrayList<>();
        final Set<String> locals = new HashSet<>();
        int i;
        Compiler(List<Line> lines) { this.lines = lines; }

        Expression expr(String text, int line) throws ScriptException {
            try { Expression e = Expression.compile(text); exprs.add(e); return e; }
            catch (Expression.ExprException ex) { throw new ScriptException(ex.getMessage(), line); }
        }

        List<Stmt> block(int indent, int depth) throws ScriptException {
            if (depth > MAX_NEST) throw new ScriptException("Blocks are nested too deeply (at most " + MAX_NEST + ").", lines.get(Math.min(i, lines.size() - 1)).no);
            List<Stmt> out = new ArrayList<>();
            while (i < lines.size() && lines.get(i).indent == indent) out.add(statement(indent, depth));
            if (i < lines.size() && lines.get(i).indent > indent) throw new ScriptException("Unexpected indentation.", lines.get(i).no);
            return out;
        }

        List<Stmt> body(Line head, int indent, int depth) throws ScriptException {
            if (i >= lines.size() || lines.get(i).indent <= indent) throw new ScriptException("Expected an indented block after '" + head.text + "'.", head.no);
            return block(lines.get(i).indent, depth + 1);
        }

        Stmt statement(int indent, int depth) throws ScriptException {
            Line l = lines.get(i++);
            String t = l.text;
            if (word(t, "if")) {
                If st = new If(l.no);
                st.tests.add(expr(header(t, "if", l), l.no));
                st.blocks.add(body(l, indent, depth));
                while (i < lines.size() && lines.get(i).indent == indent && word(lines.get(i).text, "elif")) {
                    Line e = lines.get(i++);
                    st.tests.add(expr(header(e.text, "elif", e), e.no));
                    st.blocks.add(body(e, indent, depth));
                }
                if (i < lines.size() && lines.get(i).indent == indent && lines.get(i).text.equals("else:")) {
                    Line e = lines.get(i++);
                    st.otherwise = body(e, indent, depth);
                }
                return st;
            }
            if (word(t, "elif") || t.equals("else:")) throw new ScriptException("'" + (t.startsWith("elif") ? "elif" : "else") + "' without a matching 'if'.", l.no);
            if (word(t, "for")) {
                String h = header(t, "for", l);
                int in = h.indexOf(" in ");
                if (in < 0) throw new ScriptException("Write: for name in range(...):", l.no);
                String var = h.substring(0, in).trim(), rng = h.substring(in + 4).trim();
                if (!ident(var)) throw new ScriptException("'" + var + "' is not a valid name.", l.no);
                if (!rng.startsWith("range(") || !rng.endsWith(")")) throw new ScriptException("Loops only work over range(...).", l.no);
                List<String> args = splitTop(rng.substring(6, rng.length() - 1));
                if (args.size() < 1 || args.size() > 2) throw new ScriptException("range() takes 1 or 2 numbers.", l.no);
                Expression from = args.size() == 2 ? expr(args.get(0), l.no) : null;
                Expression to = expr(args.get(args.size() - 1), l.no);
                locals.add(var);
                return new For(var, from, to, body(l, indent, depth), l.no);
            }
            if (t.equals("pass")) return new Pass(l.no);
            if (word(t, "while") || word(t, "def") || word(t, "class") || word(t, "import") || word(t, "return") || word(t, "from") || word(t, "lambda"))
                throw new ScriptException("'" + t.split("[ (:]")[0] + "' is not supported in scripts.", l.no);
            int eq = assignAt(t);
            if (eq < 0) return new ExprStmt(expr(t, l.no), l.no);
            String op = "=";
            int lhsEnd = eq;
            if (eq > 0 && "+-*/".indexOf(t.charAt(eq - 1)) >= 0) { op = String.valueOf(t.charAt(eq - 1)); lhsEnd = eq - 1; }
            String lhs = t.substring(0, lhsEnd).trim(), rhs = t.substring(eq + 1).trim();
            if (rhs.isEmpty()) throw new ScriptException("Nothing after '='.", l.no);
            if (ident(lhs)) {
                locals.add(lhs);
                return new Assign(lhs, null, null, op, expr(rhs, l.no), l.no);
            }
            int dot = lastTopDot(lhs);
            if (dot < 0) throw new ScriptException("Cannot assign to '" + lhs + "'.", l.no);
            String attr = lhs.substring(dot + 1).trim();
            if (!ident(attr)) throw new ScriptException("Cannot assign to '" + lhs + "'.", l.no);
            return new Assign(null, expr(lhs.substring(0, dot), l.no), attr, op, expr(rhs, l.no), l.no);
        }

        static boolean word(String t, String w) {
            return t.startsWith(w) && t.length() > w.length() && (t.charAt(w.length()) == ' ' || t.charAt(w.length()) == '(' || t.charAt(w.length()) == ':');
        }

        static String header(String t, String kw, Line l) throws ScriptException {
            if (!t.endsWith(":")) throw new ScriptException("'" + kw + "' needs a ':' at the end.", l.no);
            String h = t.substring(kw.length(), t.length() - 1).trim();
            if (h.isEmpty()) throw new ScriptException("Nothing after '" + kw + "'.", l.no);
            return h;
        }

        static boolean ident(String s) {
            if (s.isEmpty() || !(Character.isLetter(s.charAt(0)) || s.charAt(0) == '_')) return false;
            for (int k = 1; k < s.length(); k++) if (!(Character.isLetterOrDigit(s.charAt(k)) || s.charAt(k) == '_')) return false;
            return !s.equals("True") && !s.equals("False") && !s.equals("None") && !s.equals("pi");
        }

        /** Index of the assignment '=' (not ==, !=, <=, >=), or -1. Ignores text and brackets. */
        static int assignAt(String t) {
            char q = 0; int depth = 0;
            for (int k = 0; k < t.length(); k++) {
                char c = t.charAt(k);
                if (q != 0) { if (c == '\\') k++; else if (c == q) q = 0; continue; }
                if (c == '"' || c == '\'') q = c;
                else if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == '=' && depth == 0) {
                    char prev = k > 0 ? t.charAt(k - 1) : ' ', next = k + 1 < t.length() ? t.charAt(k + 1) : ' ';
                    if (next == '=') { k++; continue; }
                    if (prev == '!' || prev == '<' || prev == '>' ) continue;
                    return k;
                }
            }
            return -1;
        }

        static int lastTopDot(String t) {
            char q = 0; int depth = 0, last = -1;
            for (int k = 0; k < t.length(); k++) {
                char c = t.charAt(k);
                if (q != 0) { if (c == '\\') k++; else if (c == q) q = 0; continue; }
                if (c == '"' || c == '\'') q = c;
                else if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == '.' && depth == 0 && !(k > 0 && Character.isDigit(t.charAt(k - 1)) && k + 1 < t.length() && Character.isDigit(t.charAt(k + 1)))) last = k;
            }
            return last;
        }

        static List<String> splitTop(String t) {
            List<String> out = new ArrayList<>();
            char q = 0; int depth = 0, start = 0;
            for (int k = 0; k < t.length(); k++) {
                char c = t.charAt(k);
                if (q != 0) { if (c == '\\') k++; else if (c == q) q = 0; continue; }
                if (c == '"' || c == '\'') q = c;
                else if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) { out.add(t.substring(start, k).trim()); start = k + 1; }
            }
            out.add(t.substring(start).trim());
            return out;
        }
    }
}

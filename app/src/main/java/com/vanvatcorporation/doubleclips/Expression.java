package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The expression language of Advanced editing (experimental): a formula that returns ONE value (a number, a string, true/false or
 * None) for a property such as a text, a position, a scale or an opacity, from variables the editor provides (frame, time, ...).
 *
 * Python-flavoured on purpose ("Frame: " + str(frame), a if cond else b, and / or / not), but it is NOT Python: no statements, no
 * loops, no names the editor did not give, no attributes, no lists, no files, no network. It is safe by construction: the only
 * things a formula can touch are its variables and the whitelisted functions below, and it is stopped by hard limits
 * (source length, nesting, evaluation steps, string length). It is deterministic: the same variables always give the same result,
 * so the preview matches the export. (Float functions such as sin() can differ in the very last digit between platforms; the
 * shared test vectors only compare results written with {@link #format} / round().)
 *
 * Plain Java, identical on Desktop and Android; iOS has the same rules in Swift (Expression.swift). Shared test vectors:
 * expression-tests.tsv.
 *
 * Language (version 1)
 *   literals     12  3.5  1e3  "text"  'text'  True  False  None            (strings: \\ \" \' \n)
 *   operators    ** (right)  - (unary)  * / // %  + -  == != < <= > >=  not  and  or  a if cond else b
 *   functions    abs min max round floor ceil sqrt sin cos tan atan2 pow clamp lerp smoothstep random
 *                str int float len upper lower pad format substr
 *   constants    pi
 *   variables    given by the caller (frame, time, duration, fps, progress, width, height, ...)
 * Python rules kept: // floors, % takes the sign of the divisor, "a" * 3 repeats, "a" + 1 is an error (use str()), 0 "" None False
 * are false, and / or return one of their operands.
 */
public final class Expression {

    public static final int MAX_SOURCE = 1000;
    public static final int MAX_NODES = 400;
    public static final int MAX_DEPTH = 40;
    public static final int MAX_STEPS = 20_000;
    public static final int MAX_STRING = 1000;

    /** A formula that can't be read or can't be evaluated; the message is for the user. */
    public static final class ExprException extends Exception {
        public final int column;   // 0-based position in the source, -1 when not known
        public final String detail;   // the message without the "(at n)" part
        public ExprException(String message, int column) {
            super(column >= 0 ? message + " (at " + (column + 1) + ")" : message);
            this.column = column;
            this.detail = message;
        }
    }

    /** An object a script can reach (v2). Values crossing this boundary are Double / String / Boolean / null / Host. Throw ExprException (column -1) for anything unknown or read-only. */
    public interface Host {
        String hostType();
        Object get(String name) throws ExprException;
        void set(String name, Object value) throws ExprException;
        Object call(String name, Object[] args) throws ExprException;
    }

    /** A step budget shared by every expression of one script run. */
    public static final class Budget {
        public final int max;
        public int used;
        public Budget(int max) { this.max = max; }
    }

    private final Node root;
    private final List<String> names;
    public final String source;

    private Expression(String source, Node root, List<String> names) {
        this.source = source;
        this.root = root;
        this.names = names;
    }

    /** The variable names the formula uses (so the editor can say "unknown name 'frme'" before running). */
    public List<String> names() { return names; }

    public static Expression compile(String source) throws ExprException {
        if (source == null || source.trim().isEmpty()) throw new ExprException("The formula is empty.", -1);
        if (source.length() > MAX_SOURCE) throw new ExprException("The formula is longer than " + MAX_SOURCE + " characters.", -1);
        Parser p = new Parser(source);
        Node root = p.parseAll();
        return new Expression(source, root, p.names);
    }

    /** Evaluates with these variables (Double / String / Boolean values; unknown names are an error). Result: Double, String, Boolean or null (None). */
    public Object eval(Map<String, ?> vars) throws ExprException {
        Ctx c = new Ctx(vars, null);
        Object v = root.eval(c);
        return v;
    }

    /** Same, but the steps count against a budget shared with the rest of a script. */
    public Object eval(Map<String, ?> vars, Budget budget) throws ExprException {
        return root.eval(new Ctx(vars, budget));
    }

    public double evalNumber(Map<String, ?> vars) throws ExprException {
        Object v = eval(vars);
        if (v instanceof Double) {
            double d = (Double) v;
            if (Double.isNaN(d) || Double.isInfinite(d)) throw new ExprException("The result is not a finite number.", -1);
            return d;
        }
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        throw new ExprException("This formula must return a number, not " + typeName(v) + ".", -1);
    }

    public String evalString(Map<String, ?> vars) throws ExprException {
        Object v = eval(vars);
        return v instanceof String ? (String) v : str(v);
    }

    /** The text shown for a value (what str() gives): whole numbers without ".0", others up to 6 decimals without trailing zeros. */
    public static String str(Object v) {
        if (v == null) return "None";
        if (v instanceof Boolean) return ((Boolean) v) ? "True" : "False";
        if (v instanceof String) return (String) v;
        if (v instanceof Host) return "<" + ((Host) v).hostType() + ">";
        return number((Double) v);
    }

    static String number(double d) {
        if (Double.isNaN(d)) return "nan";
        if (Double.isInfinite(d)) return d > 0 ? "inf" : "-inf";
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        return fixed(d, 6, true);
    }

    /** d with exactly `decimals` decimals (half away from zero), optionally without trailing zeros. */
    static String fixed(double d, int decimals, boolean trim) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return number(d);
        java.math.BigDecimal bd = new java.math.BigDecimal(Double.toString(d)).setScale(decimals, java.math.RoundingMode.HALF_UP);
        String s = bd.toPlainString();
        if (trim && s.indexOf('.') >= 0) {
            int end = s.length();
            while (s.charAt(end - 1) == '0') end--;
            if (s.charAt(end - 1) == '.') end--;
            s = s.substring(0, end);
        }
        if (s.equals("-0")) s = "0";
        return s;
    }

    private static String typeName(Object v) {
        if (v == null) return "None";
        if (v instanceof Boolean) return "a boolean";
        if (v instanceof String) return "a string";
        if (v instanceof Host) return "an object (" + ((Host) v).hostType() + ")";
        return "a number";
    }

    // ---- evaluation ---------------------------------------------------------------------------------------------

    private static final class Ctx {
        final Map<String, ?> vars;
        final Budget budget;
        int steps;
        Ctx(Map<String, ?> vars, Budget budget) { this.vars = vars; this.budget = budget; }
        void step(int col) throws ExprException {
            if (budget != null) {
                if (++budget.used > budget.max) throw new ExprException("The script is too long to run.", col);
                return;
            }
            if (++steps > MAX_STEPS) throw new ExprException("The formula is too long to run.", col);
        }
    }

    private abstract static class Node {
        final int col;
        Node(int col) { this.col = col; }
        abstract Object eval(Ctx c) throws ExprException;
    }

    private static final class Lit extends Node {
        final Object value;
        Lit(Object value, int col) { super(col); this.value = value; }
        Object eval(Ctx c) throws ExprException { c.step(col); return value; }
    }

    private static final class Name extends Node {
        final String name;
        Name(String name, int col) { super(col); this.name = name; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            if (name.equals("pi")) return Math.PI;
            if (!c.vars.containsKey(name)) throw new ExprException("Unknown name '" + name + "'.", col);
            Object v = c.vars.get(name);
            if (v instanceof Number) return ((Number) v).doubleValue();
            return v;
        }
    }

    private static final class Unary extends Node {
        final String op;
        final Node a;
        Unary(String op, Node a, int col) { super(col); this.op = op; this.a = a; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            Object v = a.eval(c);
            if (op.equals("not")) return !truthy(v);
            return -num(v, col);
        }
    }

    private static final class Binary extends Node {
        final String op;
        final Node a, b;
        Binary(String op, Node a, Node b, int col) { super(col); this.op = op; this.a = a; this.b = b; }

        Object eval(Ctx c) throws ExprException {
            c.step(col);
            if (op.equals("and")) { Object l = a.eval(c); return truthy(l) ? b.eval(c) : l; }
            if (op.equals("or")) { Object l = a.eval(c); return truthy(l) ? l : b.eval(c); }
            Object l = a.eval(c), r = b.eval(c);
            switch (op) {
                case "==": return equal(l, r);
                case "!=": return !equal(l, r);
                case "<": case "<=": case ">": case ">=": return compare(op, l, r, col);
                case "+":
                    if (l instanceof String && r instanceof String) return limit(((String) l) + r, col);
                    if (l instanceof String || r instanceof String) {
                        throw new ExprException("Can't add " + typeName(l) + " and " + typeName(r) + "; use str() to turn the number into text.", col);
                    }
                    return num(l, col) + num(r, col);
                case "-": return num(l, col) - num(r, col);
                case "*":
                    if (l instanceof String || r instanceof String) {
                        String s = l instanceof String ? (String) l : (String) r;
                        Object n = l instanceof String ? r : l;
                        if (n instanceof String) throw new ExprException("Can't multiply two strings.", col);
                        double times = num(n, col);
                        if (times <= 0) return "";
                        if (times * s.length() > MAX_STRING) throw new ExprException("The text would be longer than " + MAX_STRING + " characters.", col);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < (int) times; i++) sb.append(s);
                        return sb.toString();
                    }
                    return num(l, col) * num(r, col);
                case "/": {
                    double d = num(r, col);
                    if (d == 0) throw new ExprException("Division by zero.", col);
                    return num(l, col) / d;
                }
                case "//": {
                    double d = num(r, col);
                    if (d == 0) throw new ExprException("Division by zero.", col);
                    return Math.floor(num(l, col) / d);
                }
                case "%": {
                    double d = num(r, col);
                    if (d == 0) throw new ExprException("Division by zero.", col);
                    double x = num(l, col);
                    return x - Math.floor(x / d) * d;
                }
                case "**": {
                    double x = num(l, col), y = num(r, col);
                    double p = Math.pow(x, y);
                    if (Double.isNaN(p) || Double.isInfinite(p)) throw new ExprException("The power is not a finite number.", col);
                    return p;
                }
                default: throw new ExprException("Unknown operator " + op, col);
            }
        }
    }

    private static final class Cond extends Node {
        final Node then, test, otherwise;
        Cond(Node then, Node test, Node otherwise, int col) { super(col); this.then = then; this.test = test; this.otherwise = otherwise; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            return truthy(test.eval(c)) ? then.eval(c) : otherwise.eval(c);
        }
    }

    private static final class Call extends Node {
        final String fn;
        final List<Node> args;
        Call(String fn, List<Node> args, int col) { super(col); this.fn = fn; this.args = args; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            Object[] v = new Object[args.size()];
            for (int i = 0; i < v.length; i++) v[i] = args.get(i).eval(c);
            return call(fn, v, col);
        }
    }

    private static Object fromHost(Object v) {
        return v instanceof Number ? (Object) ((Number) v).doubleValue() : v;
    }

    private static Host hostOf(Object v, String what, int col) throws ExprException {
        if (v instanceof Host) return (Host) v;
        throw new ExprException("Cannot use ." + what + " on " + typeName(v) + ".", col);
    }

    private static ExprException at(ExprException e, int col) {
        return e.column >= 0 ? e : new ExprException(e.detail, col);
    }

    private static final class Attr extends Node {
        final Node target;
        final String name;
        Attr(Node target, String name, int col) { super(col); this.target = target; this.name = name; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            Host h = hostOf(target.eval(c), name, col);
            try { return fromHost(h.get(name)); } catch (ExprException e) { throw at(e, col); }
        }
    }

    private static final class MethodCall extends Node {
        final Node target;
        final String name;
        final List<Node> args;
        MethodCall(Node target, String name, List<Node> args, int col) { super(col); this.target = target; this.name = name; this.args = args; }
        Object eval(Ctx c) throws ExprException {
            c.step(col);
            Host h = hostOf(target.eval(c), name, col);
            Object[] v = new Object[args.size()];
            for (int i = 0; i < v.length; i++) v[i] = args.get(i).eval(c);
            try { return fromHost(h.call(name, v)); } catch (ExprException e) { throw at(e, col); }
        }
    }

    static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) return !((String) v).isEmpty();
        if (v instanceof Host) return true;
        return (Double) v != 0;
    }

    private static boolean equal(Object l, Object r) {
        if (l == null || r == null) return l == r;
        if (l instanceof Host || r instanceof Host) return l == r;
        if (l instanceof Boolean || r instanceof Boolean) {
            if (l instanceof Boolean && r instanceof Boolean) return l.equals(r);
            Object other = l instanceof Boolean ? r : l;
            Object b = l instanceof Boolean ? l : r;
            return other instanceof Double && ((Double) other) == (((Boolean) b) ? 1 : 0);
        }
        if (l instanceof String || r instanceof String) return l.equals(r);
        return ((Double) l).doubleValue() == ((Double) r).doubleValue();
    }

    private static Object compare(String op, Object l, Object r, int col) throws ExprException {
        int cmp;
        if (l instanceof String && r instanceof String) {
            cmp = Integer.signum(compareCodePoints((String) l, (String) r));
        } else if (l instanceof String || r instanceof String || l == null || r == null) {
            throw new ExprException("Can't compare " + typeName(l) + " with " + typeName(r) + ".", col);
        } else {
            double x = num(l, col), y = num(r, col);
            cmp = x < y ? -1 : x > y ? 1 : 0;
        }
        switch (op) {
            case "<": return cmp < 0;
            case "<=": return cmp <= 0;
            case ">": return cmp > 0;
            default: return cmp >= 0;
        }
    }

    private static int compareCodePoints(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            int x = a.codePointAt(i), y = b.codePointAt(j);
            if (x != y) return x < y ? -1 : 1;
            i += Character.charCount(x);
            j += Character.charCount(y);
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    private static double num(Object v, int col) throws ExprException {
        if (v instanceof Double) return (Double) v;
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        throw new ExprException("Expected a number but got " + typeName(v) + ".", col);
    }

    private static String limit(String s, int col) throws ExprException {
        if (s.length() > MAX_STRING) throw new ExprException("The text would be longer than " + MAX_STRING + " characters.", col);
        return s;
    }

    private static String text(Object v, int col) throws ExprException {
        if (v instanceof String) return (String) v;
        throw new ExprException("Expected text but got " + typeName(v) + ".", col);
    }

    // ---- functions (the whole standard library) -----------------------------------------------------------------

    private static void arity(String fn, Object[] a, int min, int max, int col) throws ExprException {
        if (a.length < min || a.length > max) {
            throw new ExprException(fn + "() takes " + (min == max ? String.valueOf(min) : min + " to " + max) + " argument" + (max == 1 ? "" : "s") + ".", col);
        }
    }

    private static Object call(String fn, Object[] a, int col) throws ExprException {
        switch (fn) {
            case "abs": arity(fn, a, 1, 1, col); return Math.abs(num(a[0], col));
            case "floor": arity(fn, a, 1, 1, col); return Math.floor(num(a[0], col));
            case "ceil": arity(fn, a, 1, 1, col); return Math.ceil(num(a[0], col));
            case "sqrt": {
                arity(fn, a, 1, 1, col);
                double x = num(a[0], col);
                if (x < 0) throw new ExprException("sqrt() of a negative number.", col);
                return Math.sqrt(x);
            }
            case "sin": arity(fn, a, 1, 1, col); return Math.sin(num(a[0], col));
            case "cos": arity(fn, a, 1, 1, col); return Math.cos(num(a[0], col));
            case "tan": arity(fn, a, 1, 1, col); return finite(Math.tan(num(a[0], col)), fn, col);
            case "atan2": arity(fn, a, 2, 2, col); return Math.atan2(num(a[0], col), num(a[1], col));
            case "pow": arity(fn, a, 2, 2, col); return finite(Math.pow(num(a[0], col), num(a[1], col)), fn, col);
            case "min": case "max": {
                arity(fn, a, 2, 16, col);
                double best = num(a[0], col);
                for (int i = 1; i < a.length; i++) {
                    double x = num(a[i], col);
                    best = fn.equals("min") ? Math.min(best, x) : Math.max(best, x);
                }
                return best;
            }
            case "round": {
                arity(fn, a, 1, 2, col);
                double x = num(a[0], col);
                int n = a.length == 2 ? (int) Math.max(0, Math.min(6, num(a[1], col))) : 0;
                double f = Math.pow(10, n);
                return Math.floor(Math.abs(x) * f + 0.5) / f * (x < 0 ? -1 : 1);   // half away from zero
            }
            case "clamp": {
                arity(fn, a, 3, 3, col);
                return Math.max(num(a[1], col), Math.min(num(a[2], col), num(a[0], col)));
            }
            case "lerp": {
                arity(fn, a, 3, 3, col);
                double x = num(a[0], col), y = num(a[1], col), t = num(a[2], col);
                return x + (y - x) * t;
            }
            case "smoothstep": {
                arity(fn, a, 3, 3, col);
                double e0 = num(a[0], col), e1 = num(a[1], col), x = num(a[2], col);
                if (e0 == e1) return x < e0 ? 0.0 : 1.0;
                double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
                return t * t * (3 - 2 * t);
            }
            case "random": {
                arity(fn, a, 1, 1, col);
                return random(num(a[0], col));
            }
            case "str": arity(fn, a, 1, 1, col); return limit(str(a[0]), col);
            case "int": {
                arity(fn, a, 1, 1, col);
                if (a[0] instanceof String) return parseNumber((String) a[0], col, true);
                double x = num(a[0], col);
                return x < 0 ? Math.ceil(x) : Math.floor(x);
            }
            case "float": {
                arity(fn, a, 1, 1, col);
                if (a[0] instanceof String) return parseNumber((String) a[0], col, false);
                return num(a[0], col);
            }
            case "len": arity(fn, a, 1, 1, col); return (double) text(a[0], col).codePointCount(0, text(a[0], col).length());
            case "upper": arity(fn, a, 1, 1, col); return text(a[0], col).toUpperCase(java.util.Locale.ROOT);
            case "lower": arity(fn, a, 1, 1, col); return text(a[0], col).toLowerCase(java.util.Locale.ROOT);
            case "pad": {
                // pad(value, width[, fill]) : the text of value, filled on the left up to width (default "0")
                arity(fn, a, 2, 3, col);
                String s = str(a[0]);
                int width = (int) Math.max(0, Math.min(MAX_STRING, num(a[1], col)));
                String fill = a.length == 3 ? text(a[2], col) : "0";
                if (fill.codePointCount(0, fill.length()) != 1) throw new ExprException("pad() fills with exactly one character.", col);
                StringBuilder sb = new StringBuilder();
                for (int i = s.codePointCount(0, s.length()); i < width; i++) sb.append(fill);
                return limit(sb.append(s).toString(), col);
            }
            case "format": {
                // format(number, decimals) : exactly that many decimals
                arity(fn, a, 2, 2, col);
                return fixed(num(a[0], col), (int) Math.max(0, Math.min(6, num(a[1], col))), false);
            }
            case "substr": {
                // substr(text, start[, count]) : by characters, start from 0; negative start counts from the end
                arity(fn, a, 2, 3, col);
                int[] cps = text(a[0], col).codePoints().toArray();
                int start = (int) num(a[1], col);
                if (start < 0) start = Math.max(0, cps.length + start);
                start = Math.min(start, cps.length);
                int count = a.length == 3 ? (int) Math.max(0, num(a[2], col)) : cps.length - start;
                int end = Math.min(cps.length, start + count);
                return new String(cps, start, end - start);
            }
            default:
                throw new ExprException("Unknown function '" + fn + "'.", col);
        }
    }

    private static Object finite(double d, String fn, int col) throws ExprException {
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new ExprException(fn + "() is not a finite number here.", col);
        return d;
    }

    private static double parseNumber(String s, int col, boolean whole) throws ExprException {
        String t = s.trim();
        if (!t.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?")) throw new ExprException("Can't turn \"" + s + "\" into a number.", col);
        double d = Double.parseDouble(t);
        if (Double.isInfinite(d)) throw new ExprException("Can't turn \"" + s + "\" into a number.", col);
        return whole ? (d < 0 ? Math.ceil(d) : Math.floor(d)) : d;
    }

    /** A repeatable "random" in [0, 1): the same seed gives the same value (an integer hash, identical on every platform). */
    static double random(double seed) {
        long h = ((long) Math.floor(seed)) & 0xFFFFFFFFL;
        h ^= h >>> 16;
        h = (h * 0x7feb352dL) & 0xFFFFFFFFL;
        h ^= h >>> 15;
        h = (h * 0x846ca68bL) & 0xFFFFFFFFL;
        h ^= h >>> 16;
        return (h & 0xFFFFFFL) / 16777216.0;
    }

    // ---- parsing ------------------------------------------------------------------------------------------------

    private static final class Tok {
        final String kind;   // num, str, id, op, end
        final String text;
        final Object value;
        final int col;
        Tok(String kind, String text, Object value, int col) { this.kind = kind; this.text = text; this.value = value; this.col = col; }
    }

    private static final class Parser {
        final String src;
        final List<Tok> toks = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        int pos, nodes, depth;

        Parser(String src) throws ExprException {
            this.src = src;
            lex();
        }

        void lex() throws ExprException {
            int i = 0, n = src.length();
            while (i < n) {
                char c = src.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') { i++; continue; }
                int start = i;
                if ((c >= '0' && c <= '9') || (c == '.' && i + 1 < n && Character.isDigit(src.charAt(i + 1)))) {
                    while (i < n && Character.isDigit(src.charAt(i))) i++;
                    if (i < n && src.charAt(i) == '.') { i++; while (i < n && Character.isDigit(src.charAt(i))) i++; }
                    if (i < n && (src.charAt(i) == 'e' || src.charAt(i) == 'E')) {
                        int j = i + 1;
                        if (j < n && (src.charAt(j) == '+' || src.charAt(j) == '-')) j++;
                        if (j < n && Character.isDigit(src.charAt(j))) { while (j < n && Character.isDigit(src.charAt(j))) j++; i = j; }
                    }
                    String t = src.substring(start, i);
                    double d = Double.parseDouble(t);
                    if (Double.isInfinite(d)) throw new ExprException("This number is too large.", start);
                    toks.add(new Tok("num", t, d, start));
                } else if (c == '"' || c == '\'') {
                    StringBuilder sb = new StringBuilder();
                    i++;
                    boolean closed = false;
                    while (i < n) {
                        char d = src.charAt(i);
                        if (d == c) { closed = true; i++; break; }
                        if (d == '\\') {
                            if (i + 1 >= n) break;
                            char e = src.charAt(i + 1);
                            if (e == 'n') sb.append('\n');
                            else if (e == '\\' || e == '"' || e == '\'') sb.append(e);
                            else throw new ExprException("Unknown escape \\" + e + " in the text.", i);
                            i += 2;
                        } else { sb.append(d); i++; }
                        if (sb.length() > MAX_STRING) throw new ExprException("The text is longer than " + MAX_STRING + " characters.", start);
                    }
                    if (!closed) throw new ExprException("The text is not closed.", start);
                    toks.add(new Tok("str", sb.toString(), sb.toString(), start));
                } else if (Character.isLetter(c) || c == '_') {
                    while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_')) i++;
                    toks.add(new Tok("id", src.substring(start, i), null, start));
                } else {
                    String two = i + 1 < n ? src.substring(i, i + 2) : "";
                    if (two.equals("**") || two.equals("//") || two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=")) {
                        toks.add(new Tok("op", two, null, start));
                        i += 2;
                    } else if ("+-*/%<>(),.".indexOf(c) >= 0) {
                        toks.add(new Tok("op", String.valueOf(c), null, start));
                        i++;
                    } else {
                        throw new ExprException("Unexpected character '" + c + "'.", start);
                    }
                }
            }
            toks.add(new Tok("end", "", null, n));
        }

        Tok peek() { return toks.get(pos); }
        Tok next() { return toks.get(pos++); }
        boolean isOp(String t) { Tok k = peek(); return k.kind.equals("op") && k.text.equals(t); }
        boolean isWord(String t) { Tok k = peek(); return k.kind.equals("id") && k.text.equals(t); }

        Node count(Node nd) throws ExprException {
            if (++nodes > MAX_NODES) throw new ExprException("The formula is too complex.", nd.col);
            return nd;
        }

        Node parseAll() throws ExprException {
            Node n = parseCond();
            if (!peek().kind.equals("end")) throw new ExprException("Unexpected '" + peek().text + "'.", peek().col);
            return n;
        }

        void enter() throws ExprException {
            if (++depth > MAX_DEPTH) throw new ExprException("The formula is nested too deeply.", peek().col);
        }

        // then-value if test else other-value   (lowest precedence, right associative)
        Node parseCond() throws ExprException {
            enter();
            try {
                Node then = parseOr();
                if (isWord("if")) {
                    int col = next().col;
                    Node test = parseOr();
                    if (!isWord("else")) throw new ExprException("Expected 'else' after 'if'.", peek().col);
                    next();
                    Node other = parseCond();
                    return count(new Cond(then, test, other, col));
                }
                return then;
            } finally { depth--; }
        }

        Node parseOr() throws ExprException {
            Node l = parseAnd();
            while (isWord("or")) { int col = next().col; l = count(new Binary("or", l, parseAnd(), col)); }
            return l;
        }

        Node parseAnd() throws ExprException {
            Node l = parseNot();
            while (isWord("and")) { int col = next().col; l = count(new Binary("and", l, parseNot(), col)); }
            return l;
        }

        Node parseNot() throws ExprException {
            if (isWord("not")) {
                int col = next().col;
                enter();
                try { return count(new Unary("not", parseNot(), col)); } finally { depth--; }
            }
            return parseCompare();
        }

        Node parseCompare() throws ExprException {
            Node l = parseSum();
            while (peek().kind.equals("op") && (isOp("==") || isOp("!=") || isOp("<") || isOp("<=") || isOp(">") || isOp(">="))) {
                Tok t = next();
                l = count(new Binary(t.text, l, parseSum(), t.col));
            }
            return l;
        }

        Node parseSum() throws ExprException {
            Node l = parseTerm();
            while (isOp("+") || isOp("-")) { Tok t = next(); l = count(new Binary(t.text, l, parseTerm(), t.col)); }
            return l;
        }

        Node parseTerm() throws ExprException {
            Node l = parseUnary();
            while (isOp("*") || isOp("/") || isOp("//") || isOp("%")) { Tok t = next(); l = count(new Binary(t.text, l, parseUnary(), t.col)); }
            return l;
        }

        Node parseUnary() throws ExprException {
            if (isOp("-") || isOp("+")) {
                Tok t = next();
                enter();
                try {
                    Node a = parseUnary();
                    return t.text.equals("-") ? count(new Unary("-", a, t.col)) : a;
                } finally { depth--; }
            }
            return parsePower();
        }

        // a ** b is right associative and binds tighter than a unary minus on its left (-2 ** 2 is -4), but allows one on its right (2 ** -1)
        Node parsePower() throws ExprException {
            Node base = parsePrimary();
            if (isOp("**")) {
                Tok t = next();
                enter();
                try { return count(new Binary("**", base, parseUnary(), t.col)); } finally { depth--; }
            }
            return base;
        }

        Node parsePrimary() throws ExprException {
            Node base = parseAtom();
            while (isOp(".")) {
                next();
                Tok n = next();
                if (!n.kind.equals("id")) throw new ExprException("Expected a name after '.'.", n.col);
                if (isOp("(")) {
                    next();
                    List<Node> args = new ArrayList<>();
                    if (!isOp(")")) {
                        do { args.add(parseCond()); } while (isOp(",") && next() != null);
                    }
                    if (!isOp(")")) throw new ExprException("Expected ')'.", peek().col);
                    next();
                    base = count(new MethodCall(base, n.text, args, n.col));
                } else {
                    base = count(new Attr(base, n.text, n.col));
                }
            }
            return base;
        }

        Node parseAtom() throws ExprException {
            Tok t = next();
            switch (t.kind) {
                case "num": return count(new Lit(t.value, t.col));
                case "str": return count(new Lit(t.value, t.col));
                case "id": {
                    switch (t.text) {
                        case "True": return count(new Lit(Boolean.TRUE, t.col));
                        case "False": return count(new Lit(Boolean.FALSE, t.col));
                        case "None": return count(new Lit(null, t.col));
                        case "and": case "or": case "not": case "if": case "else":
                            throw new ExprException("Unexpected '" + t.text + "'.", t.col);
                        default:
                    }
                    if (isOp("(")) {
                        next();
                        List<Node> args = new ArrayList<>();
                        if (!isOp(")")) {
                            do { args.add(parseCond()); } while (isOp(",") && next() != null);
                        }
                        if (!isOp(")")) throw new ExprException("Expected ')'.", peek().col);
                        next();
                        if (!KNOWN.contains(t.text)) throw new ExprException("Unknown function '" + t.text + "'.", t.col);
                        return count(new Call(t.text, args, t.col));
                    }
                    if (!t.text.equals("pi") && !names.contains(t.text)) names.add(t.text);
                    return count(new Name(t.text, t.col));
                }
                case "op":
                    if (t.text.equals("(")) {
                        enter();
                        try {
                            Node inner = parseCond();
                            if (!isOp(")")) throw new ExprException("Expected ')'.", peek().col);
                            next();
                            return inner;
                        } finally { depth--; }
                    }
                    throw new ExprException("Unexpected '" + t.text + "'.", t.col);
                default:
                    throw new ExprException("The formula ends too early.", t.col);
            }
        }
    }

    private static final java.util.Set<String> KNOWN = new java.util.HashSet<>(java.util.Arrays.asList(
            "abs", "min", "max", "round", "floor", "ceil", "sqrt", "sin", "cos", "tan", "atan2", "pow", "clamp", "lerp", "smoothstep",
            "random", "str", "int", "float", "len", "upper", "lower", "pad", "format", "substr"));
}

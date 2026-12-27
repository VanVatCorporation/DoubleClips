package com.vanvatcorporation.doubleclips.i18n;

import com.vanvatcorporation.doubleclips.AppLanguage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Text in the app's language for code that has no {@link android.content.Context} at hand: error messages, names of kinds and
 * modes, undo names, and the plain Java files that are the same on Android and desktop. Screens keep using
 * {@code res/values/strings.xml}. The English text IS the key: {@code I18n.t("Cancel")} is "Cancel" in English and whatever
 * {@code src/main/resources/i18n/<code>.strings} says for it in another language; a text the language doesn't have shows in
 * English. The same class as on desktop, with {@link AppLanguage} choosing the language.
 *
 * <p>{@link #f} is for text with values: the English key is a Java format pattern ({@code "%s of %d"}) and a translation may
 * reorder the values with {@code %2$s ... %1$s}. Use it instead of gluing a translated sentence to a value with +.
 */
public final class I18n {

    private static volatile String code = AppLanguage.FALLBACK;
    private static volatile Map<String, String> table = Collections.emptyMap();
    private static final Map<String, Map<String, String>> loaded = new HashMap<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private I18n() {}

    /** {@code key} (the English text) in the current language; the key itself when there is no translation. */
    public static String t(String key) {
        if (key == null) return null;
        String value = table.get(key);
        return value != null ? value : key;
    }

    /** {@link #t} then {@link String#format} with the current language's number rules. */
    public static String f(String key, Object... args) {
        try {
            return String.format(Locale.forLanguageTag(code), t(key), args);
        } catch (java.util.IllegalFormatException e) {
            // a translation with a broken placeholder must not crash the screen: fall back to the English pattern
            return String.format(Locale.forLanguageTag(code), key, args);
        }
    }

    /** Each of {@code keys} in the current language (the entries of a list dialog). */
    public static String[] all(String... keys) {
        String[] out = new String[keys.length];
        for (int i = 0; i < keys.length; i++) out[i] = t(keys[i]);
        return out;
    }

    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("\\d+");
    private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("(?<![A-Za-z])'([^']+)'|\"([^\"]+)\"");
    private static final java.util.regex.Pattern VERB =
            java.util.regex.Pattern.compile("^(Add|Change|Delete|Keyframe|Move|Preset|Remove|Reset|Speed Curve|Velocity Effect) (.+)$");

    /**
     * A text that was put together in English somewhere else (an undo name, a task's title, a feature an export can't draw):
     * the parts the language knows are translated and the values in it are kept. "Delete Clip: a.mp4" needs only "Delete Clip",
     * "Split 3 Clips" needs "Split %d Clips", "The 'Ink' effect" needs "The '%s' effect" and "Reset Opacity" needs "Reset %s"
     * and "Opacity". Text it knows nothing about is returned as it is.
     */
    public static String loose(String text) {
        if (text == null || table.isEmpty() || table.containsKey(text)) return t(text);
        java.util.regex.Matcher q = QUOTED.matcher(text);
        if (q.find()) {
            String name = q.group(1) != null ? q.group(1) : q.group(2), mark = q.group(1) != null ? "'" : "\"";
            String key = text.substring(0, q.start()) + mark + "%s" + mark + text.substring(q.end());
            if (table.containsKey(key)) return f(key, name);
        }
        int colon = text.indexOf(": ");
        if (colon > 0) {
            String head = loose(text.substring(0, colon));
            if (!head.equals(text.substring(0, colon))) return head + text.substring(colon);
        }
        if (text.endsWith(")")) {
            int open = text.lastIndexOf(" (");
            if (open > 0 && table.containsKey(text.substring(0, open))) return t(text.substring(0, open)) + text.substring(open);
        }
        java.util.regex.Matcher n = NUMBER.matcher(text);
        java.util.List<Object> values = new java.util.ArrayList<>();
        while (n.find() && n.group().length() < 10) values.add(Integer.parseInt(n.group()));
        String counted = NUMBER.matcher(text).replaceAll("%d");
        if (!values.isEmpty() && table.containsKey(counted)) return f(counted, values.toArray());
        java.util.regex.Matcher v = VERB.matcher(text);
        if (v.matches() && table.containsKey(v.group(1) + " %s")) return f(v.group(1) + " %s", t(v.group(2)));
        return text;
    }

    /** The code of the language shown right now ("en", "vi"...). */
    public static String currentCode() {
        return code;
    }

    /**
     * Switches the language ({@code languageCode} is an already resolved code, see {@link AppLanguage#resolve}) and tells the
     * listeners when it actually changed. An unknown code means English.
     */
    public static void setLanguage(String languageCode) {
        String next = AppLanguage.isSupported(languageCode) ? languageCode : AppLanguage.FALLBACK;
        boolean changed = !next.equals(code);
        table = tableFor(next);
        code = next;
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag(next)); // numbers and dates formatted in code follow it
        if (changed) {
            for (Runnable r : listeners) {
                try {
                    r.run();
                } catch (RuntimeException ignored) {
                    // one screen failing to refresh must not stop the others
                }
            }
        }
    }

    public static void addChangeListener(Runnable listener) {
        if (listener != null) listeners.add(listener);
    }

    public static void removeChangeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static synchronized Map<String, String> tableFor(String languageCode) {
        Map<String, String> cached = loaded.get(languageCode);
        if (cached != null) return cached;
        Map<String, String> result = Collections.emptyMap();
        if (!AppLanguage.FALLBACK.equals(languageCode)) { // English is the keys themselves
            try (InputStream in = I18n.class.getResourceAsStream("/i18n/" + languageCode + ".strings")) {
                if (in != null) result = parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
            } catch (IOException e) {
                System.err.println("LOG Could not read the " + languageCode + " strings: " + e.getMessage());
            }
        }
        loaded.put(languageCode, result);
        return result;
    }

    /** Reads a {@code .strings} table. Lines that aren't {@code "key" = "value";} (comments, blanks) are skipped. */
    static Map<String, String> parse(Reader reader) throws IOException {
        StringBuilder all = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = reader.read(buf)) > 0) all.append(buf, 0, n);
        String s = all.toString();
        Map<String, String> out = new HashMap<>();
        int i = 0, len = s.length();
        while (i < len) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < len && s.charAt(i + 1) == '*') { // block comment
                int end = s.indexOf("*/", i + 2);
                i = end < 0 ? len : end + 2;
            } else if (c == '/' && i + 1 < len && s.charAt(i + 1) == '/') { // line comment
                int end = s.indexOf('\n', i);
                i = end < 0 ? len : end + 1;
            } else if (c == '"') {
                int[] pos = {i};
                String key = quoted(s, pos);
                i = skipSpace(s, pos[0]);
                if (i < len && s.charAt(i) == '=') {
                    i = skipSpace(s, i + 1);
                    if (i < len && s.charAt(i) == '"') {
                        pos[0] = i;
                        String value = quoted(s, pos);
                        out.put(key, value);
                        i = pos[0];
                    }
                }
            } else {
                i++;
            }
        }
        return out;
    }

    private static int skipSpace(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** Reads the quoted string that starts at pos[0] (on its opening quote); pos[0] ends after the closing quote. */
    private static String quoted(String s, int[] pos) {
        StringBuilder sb = new StringBuilder();
        int i = pos[0] + 1;
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') break;
            if (c == '\\' && i < s.length()) {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'u':
                    case 'U':
                        if (i + 4 <= s.length()) {
                            try {
                                sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                i += 4;
                            } catch (NumberFormatException ex) {
                                sb.append('\\').append(e);
                            }
                        } else {
                            sb.append('\\').append(e);
                        }
                        break;
                    default: sb.append(e); // \" \\ and anything else: the character itself
                }
            } else {
                sb.append(c);
            }
        }
        pos[0] = i;
        return sb.toString();
    }
}

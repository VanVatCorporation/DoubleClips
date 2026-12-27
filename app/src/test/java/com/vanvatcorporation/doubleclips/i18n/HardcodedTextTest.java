package com.vanvatcorporation.doubleclips.i18n;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every text on screen can be translated: none is typed into the code, and each one the code asks for has its Vietnamese. */
public class HardcodedTextTest {
    private static final File SOURCE = new File("src/main/java"), STYLES = new File("src/main/assets/animations");
    private static final Pattern SCREEN_CALL = Pattern.compile(
            "(?:\\.(?:setText|setTitle|setMessage|setHint|setError|setContentDescription|setPositiveButton|setNegativeButton|setNeutralButton|setSubtitle)\\(\\s*|Toast\\.makeText\\([^,\"]+,\\s*)"
                    + "(\"(?:[^\"\\\\\\n]|\\\\.)*\")(?!\\s*\\.equals)");
    /** Names that are the same in every language. */
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList("OpenEditz", "DoubleClips", "FFmpeg", "OpenGL", "#RRGGBB"));

    @After
    public void english() {
        I18n.setLanguage("en");
    }

    @Test
    public void noTextIsTypedIntoTheCode() throws Exception {
        assertEquals("Use a string resource or I18n.t:", "", hardcoded(SOURCE, ALLOWED));
    }

    /** Sample text belongs in tools:text, which only the layout editor shows. */
    @Test
    public void noTextIsTypedIntoTheLayouts() throws Exception {
        Pattern typed = Pattern.compile("(?:android:(?:text|hint|contentDescription|title|label|summary)|app:\\w*(?:Title|Text|Label|title|text|label|hint))=\"([^@?\"][^\"]*)\"");
        StringBuilder bad = new StringBuilder();
        for (File folder : new File("src/main/res").listFiles()) {
            if (!folder.getName().matches("(layout|menu|xml).*")) continue;
            for (File f : folder.listFiles()) {
                Matcher m = typed.matcher(read(f));
                while (m.find()) {
                    if (hasWords(m.group(1)) && !m.group(1).startsWith("#") && !m.group(1).matches("fps|Mbps")) bad.append("\n").append(f.getName()).append(": ").append(m.group());
                }
            }
        }
        assertEquals("", bad.toString());
    }

    @Test
    public void everyTextHasItsVietnamese() throws Exception {
        try (java.io.Reader in = Files.newBufferedReader(new File("src/main/resources/i18n/vi.strings").toPath(), StandardCharsets.UTF_8)) {
            assertEquals("", untranslated(SOURCE, I18n.parse(in)));
        }
    }

    @Test
    public void everyBuiltInStyleHasItsVietnameseName() throws Exception {
        assertEquals("", unnamedStyles(STYLES));
    }

    /** Undo names and task titles are put together in English; their parts are translated. */
    @Test
    public void looseTexts() {
        assertEquals("Delete Clip: a.mp4", I18n.loose("Delete Clip: a.mp4"));
        I18n.setLanguage("vi");
        assertEquals("zzz qqq", I18n.loose("zzz qqq"));
        String deleted = I18n.loose("Delete Clip: a.mp4");
        assertEquals(deleted, I18n.t("Delete Clip") + ": a.mp4", deleted);
    }

    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
    /** A literal, or literals glued with +, as the whole first argument of I18n.t / I18n.f. */
    private static final Pattern KEY = Pattern.compile("I18n\\.[tf]\\(\\s*(\"(?:[^\"\\\\\\n]|\\\\.)*\"(?:\\s*\\+\\s*\"(?:[^\"\\\\\\n]|\\\\.)*\")*)\\s*[,)]");
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[-+,0]*\\d*(?:\\.\\d+)?([a-zA-Z%])");

    /** The text of one or more glued literals. */
    private static String text(String literals) {
        StringBuilder out = new StringBuilder();
        Matcher m = LITERAL.matcher(literals);
        while (m.find()) out.append(m.group(1));
        String s = out.toString();
        Matcher u = Pattern.compile("\\\\u([0-9a-fA-F]{4})").matcher(s);
        StringBuffer b = new StringBuffer();
        while (u.find()) u.appendReplacement(b, Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(u.group(1), 16))));
        u.appendTail(b);
        return b.toString().replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\'", "'").replace("\\\\", "\\");
    }

    /** Something a person reads: a word of three letters or more once the placeholders are gone. */
    private static boolean hasWords(String s) {
        return Pattern.compile("[A-Za-z]{3}").matcher(PLACEHOLDER.matcher(s).replaceAll("")).find();
    }

    private static List<String> placeholders(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(s);
        while (m.find()) out.add(m.group(1));
        Collections.sort(out);
        return out;
    }

    private static String withoutComments(String s) {
        s = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL).matcher(s).replaceAll("");
        return Pattern.compile("(?m)^\\s*//.*$").matcher(s).replaceAll("");
    }

    private static List<File> javaFiles(File dir) {
        List<File> out = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all == null) return out;
        java.util.Arrays.sort(all);
        for (File f : all) {
            if (f.isDirectory()) out.addAll(javaFiles(f));
            else if (f.getName().endsWith(".java") && !f.getName().endsWith("SelfTest.java") && !f.getName().equals("I18n.java")) out.add(f);
        }
        return out;
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** Calls that put text on screen, given a plain literal. */
    private static String hardcoded(File source, Set<String> allowed) throws Exception {
        StringBuilder bad = new StringBuilder();
        for (File f : javaFiles(source)) {
            Matcher m = SCREEN_CALL.matcher(withoutComments(read(f)));
            while (m.find()) {
                String s = text(m.group(1));
                if (hasWords(s) && !allowed.contains(s)) bad.append("\n").append(f.getName()).append(": ").append(m.group());
            }
        }
        return bad.toString();
    }

    /** Keys without a translation, or whose translation has other placeholders. */
    private static String untranslated(File source, Map<String, String> vi) throws Exception {
        StringBuilder bad = new StringBuilder();
        for (File f : javaFiles(source)) {
            Matcher m = KEY.matcher(withoutComments(read(f)));
            while (m.find()) {
                String key = text(m.group(1));
                if (!hasWords(key)) continue;
                String value = vi.get(key);
                if (value == null) bad.append("\n").append(f.getName()).append(": no Vietnamese for \"").append(key).append('"');
                else if (m.group().startsWith("I18n.f") && !placeholders(key).equals(placeholders(value))) bad.append("\nother placeholders: ").append(key);
            }
        }
        return bad.toString();
    }

    /** Built-in styles without a Vietnamese name. */
    private static String unnamedStyles(File dir) throws Exception {
        StringBuilder bad = new StringBuilder();
        File[] all = dir.listFiles();
        if (all == null) return "\nno folder " + dir;
        for (File f : all) {
            if (f.isDirectory()) bad.append(unnamedStyles(f));
            else if (f.getName().endsWith(".json") && !Pattern.compile("\"names\"\\s*:\\s*\\{[^}]*\"vi\"").matcher(read(f)).find()) bad.append("\n").append(f.getName());
        }
        return bad.toString();
    }
}

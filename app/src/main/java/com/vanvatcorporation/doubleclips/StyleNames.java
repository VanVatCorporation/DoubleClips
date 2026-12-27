package com.vanvatcorporation.doubleclips;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The translated names a style file may carry next to its "name", so whoever makes an animation, effect, transition or text
 * animation also says what it is called in other languages:
 *
 * <pre>
 *   "name": "Bad Signal",
 *   "names": { "vi": "Băng hỏng" },                                    // optional
 *   "intensity": { "label": "Strength", "labels": { "vi": "Cường độ" } }   // effects: the slider's label, the same way
 * </pre>
 *
 * The keys are language codes ("vi", "pt-br"). A language that isn't there shows "name". Plain Java, the same file on Android and
 * desktop; iOS has StyleNames.swift.
 */
final class StyleNames {

    static final int MAX_LANGUAGES = 32;

    private StyleNames() {}

    /** Reads {@code m[key]}; empty when the file doesn't have it. */
    static Map<String, String> read(Map<String, Object> m, String key, String path, int maxChars) throws ClipAnimationLoader.FormatException {
        if (!m.containsKey(key)) return Collections.emptyMap();
        String at = path + "." + key;
        Map<String, Object> raw = ClipAnimationLoader.asObject(m.get(key), at);
        if (raw.size() > MAX_LANGUAGES) throw new ClipAnimationLoader.FormatException(at + ": more than " + MAX_LANGUAGES + " languages");
        Map<String, String> out = new LinkedHashMap<>();
        for (String code : raw.keySet()) {
            if (!code.matches("[a-z]{2,3}(-[a-z0-9]{2,8})?")) {
                throw new ClipAnimationLoader.FormatException(at + "." + code + ": use a language code such as \"vi\" or \"pt-br\"");
            }
            String name = ClipAnimationLoader.reqString(raw, code, at, maxChars).trim();
            if (name.isEmpty()) throw new ClipAnimationLoader.FormatException(at + "." + code + ": required");
            out.put(code, name);
        }
        return out;
    }

    /** The name in the app's language, or null when the file doesn't translate it. */
    static String translated(Map<String, String> names) {
        if (names.isEmpty()) return null;
        // Both apps set this default when their language changes (on desktop only the FORMAT one).
        Locale now = Locale.getDefault(Locale.Category.FORMAT);
        String full = names.get(now.toLanguageTag().toLowerCase(Locale.ROOT));
        return full != null ? full : names.get(now.getLanguage());
    }

    /** The name in the app's language, else {@code name}. */
    static String pick(Map<String, String> names, String name) {
        String own = translated(names);
        return own != null ? own : name;
    }
}

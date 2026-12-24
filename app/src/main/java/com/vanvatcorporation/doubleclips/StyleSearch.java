package com.vanvatcorporation.doubleclips;

import java.text.Normalizer;
import java.util.Locale;

/**
 * The search box of the style pickers (transitions, effects, in / out / combo and text animations). Every word typed has to be
 * somewhere in the tile's texts, in any order; upper case and accents don't matter ("chuyen" finds "Chuyển"). Plain Java, the same
 * file on Android and desktop; iOS has StyleSearch.swift.
 */
public final class StyleSearch {
    private StyleSearch() {}

    /** Lower case, without accents; dashes and underscores (in ids) read as spaces. */
    public static String fold(String text) {
        if (text == null) return "";
        String plain = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return plain.toLowerCase(Locale.ROOT).replace('\u0111', 'd').replace('-', ' ').replace('_', ' ').trim();
    }

    /** True when every word of {@code query} is in one of {@code texts}. An empty query matches everything. */
    public static boolean matches(String query, String... texts) {
        String wanted = fold(query);
        if (wanted.isEmpty()) return true;
        StringBuilder all = new StringBuilder();
        for (String text : texts) all.append(fold(text)).append('\n');
        for (String word : wanted.split("\\s+")) if (all.indexOf(word) < 0) return false;
        return true;
    }
}

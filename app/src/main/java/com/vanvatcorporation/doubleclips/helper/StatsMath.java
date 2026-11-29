package com.vanvatcorporation.doubleclips.helper;

import java.util.Locale;

/** Pure helpers of the Statistics screen (no Android types, tested on the JVM). */
public final class StatsMath {
    private StatsMath() {}

    private static final String[] SUFFIXES = {"", "K", "M", "B", "T"};

    /**
     * 950 -> "950", 1234 -> "1.2K", 3_400_000 -> "3.4M". The unit is picked AFTER rounding, so 999_960 is "1M" and not
     * "1000K".
     */
    public static String compact(long n) {
        if (n < 1000) return Long.toString(n);
        int unit = 0;
        double v = n;
        while (unit < SUFFIXES.length - 1 && Math.round(v * 10) / 10.0 >= 1000) {
            v /= 1000.0;
            unit++;
        }
        String s = String.format(Locale.ROOT, "%.1f", v);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + SUFFIXES[unit];
    }

    /** The day under a touch at {@code x} on a chart {@code width} wide that shows {@code count} equal bars. */
    public static int dayIndex(float x, int width, int count) {
        if (count <= 0 || width <= 0) return 0;
        int index = (int) Math.floor(x / width * count);
        return Math.max(0, Math.min(count - 1, index));
    }
}

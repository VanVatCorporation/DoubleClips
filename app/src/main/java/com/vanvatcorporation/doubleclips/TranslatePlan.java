package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure rules for sending the texts of text clips to the translation service: the same text is translated once, blank texts are
 * never sent, a text longer than one item may be is left as it is (and counted), and the rest is cut into requests that respect the
 * service's limits (items and characters per request). No JavaFX / Clip here so it can be tested on its own.
 */
public final class TranslatePlan {
    /** The distinct texts to send, in order of first appearance. */
    public final List<String> texts = new ArrayList<>();
    /** The requests: each is a list of indexes into {@link #texts}. */
    public final List<List<Integer>> batches = new ArrayList<>();
    /** How many distinct texts were too long for one item and are not translated. */
    public int tooLong;
    /** Characters that will be sent (what is priced). */
    public long chars;

    private TranslatePlan() {}

    public static TranslatePlan of(List<String> clipTexts, int maxItems, int maxCharsPerItem, int maxCharsPerRequest) {
        TranslatePlan plan = new TranslatePlan();
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (String raw : clipTexts) {
            String t = raw == null ? "" : raw.trim();
            if (t.isEmpty() || seen.containsKey(t)) continue;
            if (t.length() > maxCharsPerItem) {
                seen.put(t, -1);
                plan.tooLong++;
                continue;
            }
            seen.put(t, plan.texts.size());
            plan.texts.add(t);
            plan.chars += t.length();
        }
        List<Integer> batch = new ArrayList<>();
        int batchChars = 0;
        for (int i = 0; i < plan.texts.size(); i++) {
            int len = plan.texts.get(i).length();
            if (!batch.isEmpty() && (batch.size() >= Math.max(1, maxItems) || batchChars + len > maxCharsPerRequest)) {
                plan.batches.add(batch);
                batch = new ArrayList<>();
                batchChars = 0;
            }
            batch.add(i);
            batchChars += len;
        }
        if (!batch.isEmpty()) plan.batches.add(batch);
        return plan;
    }
}

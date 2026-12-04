package com.vanvatcorporation.doubleclips.popups;

import android.view.View;
import android.widget.AdapterView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.ClipGrouping;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TranslatePlan;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.OpenEditzServices;
import com.vanvatcorporation.drivekit.DriveException;
import com.vanvatcorporation.drivekit.QuotaUi;
import com.vanvatcorporation.drivekit.SttClient;
import com.vanvatcorporation.drivekit.TranslateClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Translates the text of text clips, whatever made them (captions, titles, anything typed). Which clips: the selected text clips and every
 * text clip in the same group as one of them (the captions of one run are one group), or all the text on the timeline. The result either
 * replaces the text in place or is added as copies on a new track; both are one undo step. The same as the desktop editor's Translate tab.
 */
public final class TranslateSheet extends TextAiSheet {
    /** Copies made here share a group id with this prefix (captions use "cap-", so "delete current captions" leaves them alone). */
    public static final String GROUP_PREFIX = "tr-";
    private static final String PREF_SOURCE = "translate_source";
    private static final String PREF_TARGET = "translate_target";

    private final TranslateClient client;

    private Spinner scope, source, target;
    private RadioButton replaceRadio, copyRadio;
    private TextView found;

    private volatile TranslateClient.Me me;
    private boolean languagesReady;
    private boolean statusIsHint;

    public TranslateSheet(TextAiHost host) {
        super(host);
        client = OpenEditzServices.translate(act);
    }

    @Override
    protected void build() {
        heading(R.string.ai_translate_title);

        label(R.string.ai_translate_which);
        scope = spinner(Arrays.asList(s(R.string.ai_scope_selected), s(R.string.ai_scope_all)));
        scope.setOnItemSelectedListener(refresher());
        found = note();

        label(R.string.ai_translate_from);
        source = spinner(new ArrayList<SttClient.Language>());
        source.setOnItemSelectedListener(refresher());

        label(R.string.ai_translate_to);
        target = spinner(new ArrayList<SttClient.Language>());
        target.setOnItemSelectedListener(refresher());

        label(R.string.ai_translate_result);
        RadioGroup group = new RadioGroup(act);
        replaceRadio = new RadioButton(act);
        replaceRadio.setText(R.string.ai_result_replace);
        replaceRadio.setId(View.generateViewId());
        copyRadio = new RadioButton(act);
        copyRadio.setText(R.string.ai_result_copy);
        copyRadio.setId(View.generateViewId());
        group.addView(replaceRadio);
        group.addView(copyRadio);
        replaceRadio.setChecked(true);
        root.addView(group);

        buildFooter(R.string.ai_translate_button);
        primary.setOnClickListener(v -> start());
        cancel.setOnClickListener(v -> { cancelRequested = true; cancel.setEnabled(false); setStatus(s(R.string.ai_canceling), false); });
    }

    private AdapterView.OnItemSelectedListener refresher() {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { refreshState(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        };
    }

    @Override
    protected void onShown() {
        OpenEditzServices.askTermsOn(act);
        refreshState();
        loadMe();
        loadLanguages();
    }

    // ── what will be translated ─────────────────────────────────────────────

    private static boolean isText(EditingActivity.Clip c) {
        return c != null && c.type == EditingActivity.ClipType.TEXT && c.textContent != null && !c.textContent.trim().isEmpty();
    }

    private boolean allScope() { return scope != null && scope.getSelectedItemPosition() == 1; }

    /** The text clips to translate now, in timeline order. */
    private List<EditingActivity.Clip> targets() {
        List<EditingActivity.Clip> all = host.timeline().getAllClips();
        Set<EditingActivity.Clip> picked = Collections.newSetFromMap(new IdentityHashMap<>());
        if (allScope()) {
            for (EditingActivity.Clip c : all) if (isText(c)) picked.add(c);
        } else {
            Set<String> groups = new LinkedHashSet<>();
            for (EditingActivity.Clip c : host.selectedClips()) {
                if (!isText(c)) continue;
                picked.add(c);
                if (c.groupId != null && !c.groupId.isEmpty()) groups.add(c.groupId);
            }
            if (!groups.isEmpty()) for (EditingActivity.Clip c : all) if (isText(c) && groups.contains(c.groupId)) picked.add(c);
        }
        List<EditingActivity.Clip> list = new ArrayList<>(picked);
        Collections.sort(list, (x, y) -> x.trackIndex != y.trackIndex ? Integer.compare(x.trackIndex, y.trackIndex) : Float.compare(x.startTime, y.startTime));
        return list;
    }

    private static String code(Spinner sp) {
        Object o = sp.getSelectedItem();
        return o instanceof SttClient.Language ? ((SttClient.Language) o).code : null;
    }

    private TranslatePlan plan(List<EditingActivity.Clip> clips) {
        TranslateClient.Me m = me;
        List<String> texts = new ArrayList<>();
        for (EditingActivity.Clip c : clips) texts.add(c.textContent);
        return TranslatePlan.of(texts, m == null ? 20 : m.maxItems, m == null ? 500 : m.maxCharsPerItem, m == null ? 1500 : m.maxCharsPerRequest);
    }

    private void refreshState() {
        if (primary == null) return;
        boolean signedIn = client.hasSession();
        if (!signedIn) me = null;
        TranslateClient.Me m = me;
        List<EditingActivity.Clip> clips = targets();
        TranslatePlan plan = plan(clips);

        found.setText(clips.isEmpty() ? "" : s(R.string.ai_found_text_clips, clips.size(), plan.texts.size()));
        showQuota(m == null ? 0 : m.creditsUsed, m == null ? 0 : m.creditsLimit, m == null ? 0 : m.remaining(), signedIn);

        String problem = null;
        String from = code(source), to = code(target);
        if (!signedIn) problem = s(R.string.ai_sign_in_needed);
        else if (m != null && !m.ready) problem = s(R.string.ai_translation_offline);
        else if (clips.isEmpty()) problem = allScope() ? s(R.string.ai_no_text_on_timeline) : s(R.string.ai_select_text_clips);
        else if (plan.texts.isEmpty()) problem = s(R.string.ai_none_translatable, m == null ? 500 : m.maxCharsPerItem);
        else if (from != null && from.equals(to)) problem = s(R.string.ai_two_different_languages);

        if (m != null && !plan.texts.isEmpty()) {
            double estimate = m.estimate(plan.chars);
            costText.setText(s(R.string.ai_estimated_cost, credits(Math.ceil(estimate * 10) / 10.0)));
            costText.setTextColor(estimate > m.remaining() ? 0xFFE53935 : quotaText.getTextColors().getDefaultColor());
        } else {
            costText.setText("");
        }

        if (!running) {
            primary.setEnabled(problem == null && m != null && languagesReady && from != null && to != null);
            if (problem != null) setStatus(problem, false);
            else if (statusIsHint) setStatus("", false);
            statusIsHint = problem != null;
        }
    }

    // ── loading ─────────────────────────────────────────────────────────────

    private void loadMe() {
        if (!client.hasSession()) { me = null; refreshState(); return; }
        new Thread(() -> {
            try {
                TranslateClient.Me m = client.me();
                onUi(() -> { me = m; refreshState(); });
            } catch (IOException e) {
                onUi(() -> { if (!running) setStatus(describe(e), true); });
            }
        }, "translate-me").start();
    }

    private void loadLanguages() {
        if (languagesReady || !client.hasSession()) return;
        new Thread(() -> {
            try {
                List<SttClient.Language> all = new ArrayList<>(client.languages());
                final java.text.Collator collator = java.text.Collator.getInstance();
                Collections.sort(all, (a, b) -> collator.compare(a.name, b.name));
                onUi(() -> {
                    setItems(source, all);
                    setItems(target, all);
                    String savedFrom = prefs.getString(PREF_SOURCE, "en");
                    String savedTo = prefs.getString(PREF_TARGET, "vi".equals(act.getResources().getConfiguration().getLocales().get(0).getLanguage()) ? "en" : "vi");
                    select(source, all, savedFrom);
                    select(target, all, savedTo);
                    languagesReady = true;
                    source.setOnItemSelectedListener(remember(PREF_SOURCE, source));
                    target.setOnItemSelectedListener(remember(PREF_TARGET, target));
                    refreshState();
                });
            } catch (IOException ignored) {
                /* Translate stays disabled: reopening the sheet retries */
            }
        }, "translate-languages").start();
    }

    private AdapterView.OnItemSelectedListener remember(String key, Spinner sp) {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                String c = code(sp);
                if (c != null) prefs.edit().putString(key, c).apply();
                refreshState();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        };
    }

    @SuppressWarnings("unchecked")
    private static void setItems(Spinner sp, List<SttClient.Language> items) {
        android.widget.ArrayAdapter<SttClient.Language> a = (android.widget.ArrayAdapter<SttClient.Language>) sp.getAdapter();
        a.clear();
        a.addAll(items);
        a.notifyDataSetChanged();
    }

    private static void select(Spinner sp, List<SttClient.Language> all, String code) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).code.equals(code)) { sp.setSelection(i); return; }
        if (!all.isEmpty()) sp.setSelection(0);
    }

    // ── translate ───────────────────────────────────────────────────────────

    private void start() {
        if (running) return;
        final List<EditingActivity.Clip> clips = targets();
        final TranslatePlan plan = plan(clips);
        final String from = code(source), to = code(target);
        if (plan.texts.isEmpty() || from == null || to == null || from.equals(to)) return;
        final boolean copies = copyRadio.isChecked();

        cancelRequested = false;
        primary.setEnabled(false);
        setRunning(true);
        setStatus(s(R.string.ai_translating), false);

        new Thread(() -> {
            final Map<String, String> done = new LinkedHashMap<>();      // original text -> translation
            double charged = 0;
            String failure = null;
            int finished = 0;
            try {
                for (List<Integer> batch : plan.batches) {
                    if (cancelRequested) break;
                    List<String> texts = new ArrayList<>();
                    for (int i : batch) texts.add(plan.texts.get(i));
                    TranslateClient.Result r = client.translate(from, to, texts);
                    charged += r.chargedCredits;
                    for (int k = 0; k < texts.size(); k++) done.put(texts.get(k), r.items.get(k));
                    finished++;
                    final int pct = (int) (1000.0 * finished / plan.batches.size());
                    onUi(() -> { progress.setIndeterminate(false); progress.setMax(1000); progress.setProgress(Math.max(20, pct)); });
                }
            } catch (DriveException e) {
                if (e instanceof SttClient.SttError && isQuota(e)) {
                    final SttClient.SttError q = (SttClient.SttError) e;
                    onUi(() -> QuotaUi.blocked(act, s(R.string.ai_compute_quota), quotaMessage(q)));
                    failure = s(R.string.ai_not_enough_quota);
                } else if (e.isTosRequired()) {
                    failure = s(R.string.ai_accept_terms_translate);
                } else {
                    failure = describe(e);
                }
            } catch (IOException e) {
                failure = describe(e);
            }
            finish(clips, plan, done, charged, failure, copies);
        }, "translate-job").start();
    }

    /** Worker thread, at the end: applies whatever was translated (even when the run stopped early) on the main thread. */
    private void finish(List<EditingActivity.Clip> clips, TranslatePlan plan, Map<String, String> done, double charged, String failure, boolean copies) {
        final boolean canceled = cancelRequested;
        onUi(() -> {
            Map<EditingActivity.Clip, String> newText = new LinkedHashMap<>();
            for (EditingActivity.Clip c : clips) {
                String t = done.get(c.textContent == null ? "" : c.textContent.trim());
                if (t != null && !t.trim().isEmpty()) newText.put(c, t.trim());
            }
            String message;
            boolean error = failure != null;
            if (newText.isEmpty()) {
                message = failure != null ? failure : s(R.string.ai_canceled);
            } else {
                if (copies) {
                    Map<EditingActivity.Clip, EditingActivity.Clip> twins = new LinkedHashMap<>();
                    String group = GROUP_PREFIX + ClipGrouping.newId().substring(2);
                    for (Map.Entry<EditingActivity.Clip, String> e : newText.entrySet()) {
                        EditingActivity.Clip twin = new EditingActivity.Clip(e.getKey());
                        twin.textContent = e.getValue();
                        twin.groupId = group;
                        twins.put(e.getKey(), twin);
                    }
                    host.addTranslatedCopies(twins);
                } else {
                    host.replaceTexts(newText);
                }
                message = s(R.string.ai_text_clips_translated, newText.size()) + (charged > 0 ? " • " + s(R.string.ai_credits_used, credits(charged)) : "");
                if (failure != null) message += "\n" + failure + " " + s(R.string.ai_rest_not_translated);
                else if (canceled) message += "\n" + s(R.string.ai_canceled_before_end);
                if (plan.tooLong > 0) message += "\n" + s(R.string.ai_too_long_left_as_is, plan.tooLong);
            }
            setRunning(false);
            setStatus(message, error);
            statusIsHint = false;
            loadMe();
            refreshState();
        });
    }
}

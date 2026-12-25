package com.vanvatcorporation.doubleclips.popups;

import android.view.View;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.CaptionAudio;
import com.vanvatcorporation.doubleclips.CaptionPlanner;
import com.vanvatcorporation.doubleclips.ClipGrouping;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.SttPricing;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.OpenEditzServices;
import com.vanvatcorporation.drivekit.DriveException;
import com.vanvatcorporation.drivekit.QuotaUi;
import com.vanvatcorporation.drivekit.SttClient;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Auto captions: sends the audio of the timeline (or of the selected clips) to the speech-to-text service, optionally has the
 * transcript translated, and puts the result on ONE new track of text clips that share one group id (so the whole transcript moves as one).
 * The same flow as the desktop editor's Captions tab.
 */
public final class CaptionsSheet extends TextAiSheet {
    /** Caption clips share a group id with this prefix: "delete current captions" finds them by it. */
    public static final String GROUP_PREFIX = "cap-";
    private static final float CAPTION_OFFSET_Y = 0.30f;
    private static final float MIN_CLIP_DURATION = 0.1f;
    private static final String PREF_LANGUAGE = "captions_language";
    private static final String PREF_WORDS = "captions_words_per_clip";
    private static final String AUTO = "auto";
    /** The choices of "Words per caption"; 0 = as the speech service hears it, usually a sentence. */
    private static final int[] WORDS = {0, 1, 2, 3, 4, 5, 6, 8, 10, 12, 15};

    private final SttClient stt;

    private Spinner language, translateTo, words;
    private CheckBox keepOriginal, deleteOld;
    private LinearLayout audioPicks, lookPicks;
    private TextView transcript;

    private final SttClient.Language autoLanguage;
    private final SttClient.Language noTranslation;
    private volatile SttClient.Me me;
    private volatile String jobId;
    private boolean languagesReady;
    private final List<SttClient.Language> languages = new ArrayList<>();

    public CaptionsSheet(TextAiHost host) {
        super(host);
        stt = OpenEditzServices.stt(act);
        autoLanguage = new SttClient.Language(AUTO, act.getString(R.string.ai_auto_detect));
        noTranslation = new SttClient.Language("", act.getString(R.string.ai_dont_translate));
    }

    @Override
    protected void build() {
        heading(R.string.ai_captions_title);

        label(R.string.ai_captions_range);
        audioPicks = pickBox();

        label(R.string.ai_captions_spoken_language);
        language = spinner(new ArrayList<>(Collections.singletonList(autoLanguage)));
        language.setOnItemSelectedListener(refresher());

        label(R.string.ai_translate_to);
        translateTo = spinner(new ArrayList<>(Collections.singletonList(noTranslation)));
        translateTo.setOnItemSelectedListener(refresher());
        keepOriginal = check(R.string.ai_keep_original_two_lines, false);
        keepOriginal.setVisibility(View.GONE);

        label(R.string.ai_words_per_caption);
        List<SttClient.Language> counts = new ArrayList<>();
        int chosen = 0;
        for (int i = 0; i < WORDS.length; i++) {
            counts.add(new SttClient.Language("", WORDS[i] == 0 ? s(R.string.ai_words_auto) : WORDS[i] == 1 ? s(R.string.ai_words_one) : s(R.string.ai_words_up_to, WORDS[i])));
            if (WORDS[i] == prefs.getInt(PREF_WORDS, 0)) chosen = i;
        }
        words = spinner(counts);
        words.setSelection(chosen);
        words.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt(PREF_WORDS, WORDS[pos]).apply();
                refreshState();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        label(R.string.ai_pick_look);
        lookPicks = pickBox();
        fillPicks();
        deleteOld = check(R.string.ai_delete_old_captions, false);

        transcript = new TextView(act);
        transcript.setTextSize(12);
        transcript.setAlpha(0.8f);
        transcript.setMaxLines(6);
        transcript.setVisibility(View.GONE);
        root.addView(transcript);

        buildFooter(R.string.ai_generate_captions);
        primary.setOnClickListener(v -> generate());
        cancel.setOnClickListener(v -> requestCancel());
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

    // ── state ───────────────────────────────────────────────────────────────

    private List<EditingActivity.Clip> chosenAudio() { return CaptionPicks.alive(host.captionPicks().audio, host.timeline()); }

    private EditingActivity.Clip chosenLook() {
        List<EditingActivity.Clip> l = CaptionPicks.alive(host.captionPicks().look, host.timeline());
        return l.isEmpty() ? null : l.get(0);
    }

    // ── the two "choose file" fields: a button that takes what is selected on the timeline, and what was taken, each with an x ──

    private LinearLayout pickBox() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        root.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private void fillPicks() {
        List<EditingActivity.Clip> sound = new ArrayList<>(), text = new ArrayList<>();
        for (EditingActivity.Clip c : host.selectedClips()) {
            if (c.type == EditingActivity.ClipType.TEXT && text.isEmpty()) text.add(c);
            if (c.type == EditingActivity.ClipType.AUDIO || (c.type == EditingActivity.ClipType.VIDEO && c.isClipHasAudio())) sound.add(c);
        }
        CaptionPicks picks = host.captionPicks();
        fillPicks(audioPicks, picks.audio, sound, R.string.ai_pick_clips, R.string.ai_pick_clips_none);
        fillPicks(lookPicks, picks.look, text, R.string.ai_pick_text, R.string.ai_pick_text_none);
    }

    private void fillPicks(LinearLayout box, List<EditingActivity.Clip> picks, List<EditingActivity.Clip> selected, int take, int none) {
        box.removeAllViews();
        com.google.android.material.button.MaterialButton button = new com.google.android.material.button.MaterialButton(act, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setAllCaps(false);
        button.setText(selected.isEmpty() ? s(take) : s(take) + " (" + selected.size() + ")");
        button.setEnabled(!selected.isEmpty() && !running);
        button.setOnClickListener(v -> {
            picks.clear();
            picks.addAll(selected);
            picksChanged();
        });
        box.addView(button, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        List<EditingActivity.Clip> alive = CaptionPicks.alive(picks, host.timeline());
        if (alive.isEmpty()) {
            TextView hint = new TextView(act);
            hint.setText(selected.isEmpty() ? s(none) + " " + s(R.string.ai_pick_how) : s(none));
            hint.setTextSize(12);
            hint.setAlpha(0.7f);
            box.addView(hint);
            return;
        }
        final int most = 5;
        for (int i = 0; i < Math.min(most, alive.size()); i++) {
            EditingActivity.Clip clip = alive.get(i);
            box.addView(pickRow(title(clip), () -> picks.removeIf(p -> p == clip)));
        }
        if (alive.size() > most) {
            List<EditingActivity.Clip> rest = alive.subList(most, alive.size());
            box.addView(pickRow(s(R.string.ai_pick_more, rest.size()), () -> { for (EditingActivity.Clip r : rest) picks.removeIf(p -> p == r); }));
        }
    }

    private View pickRow(String text, Runnable remove) {
        LinearLayout row = new LinearLayout(act);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView name = new TextView(act);
        name.setText(text);
        name.setTextSize(14);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView x = new TextView(act);
        x.setText("\u00D7");
        x.setTextSize(22);
        x.setGravity(android.view.Gravity.CENTER);
        x.setContentDescription(s(R.string.ai_pick_remove));
        x.setOnClickListener(v -> {
            if (running) return;
            remove.run();
            picksChanged();
        });
        row.addView(x, new LinearLayout.LayoutParams(dp(44), dp(40)));
        return row;
    }

    private static String title(EditingActivity.Clip c) {
        String name = c.type == EditingActivity.ClipType.TEXT && c.textContent != null && !c.textContent.trim().isEmpty()
                ? c.textContent.replace('\n', ' ').trim() : c.getClipName();
        return name + " \u00B7 " + String.format(java.util.Locale.ROOT, "%d:%04.1f", (int) (c.startTime / 60), c.startTime % 60);
    }

    private void picksChanged() {
        fillPicks();
        refreshState();
    }

    /** {start, end} in timeline seconds of what will be transcribed; {-1,-1} when there is nothing to do. */
    private double[] currentRange() {
        List<EditingActivity.Clip> chosen = chosenAudio();
        if (!chosen.isEmpty()) return CaptionAudio.rangeOf(chosen);
        double end = host.timeline().duration;
        return end > 0 ? new double[]{0, end} : new double[]{-1, -1};
    }

    private String languageCode() {
        Object o = language.getSelectedItem();
        String code = o instanceof SttClient.Language ? ((SttClient.Language) o).code : AUTO;
        return AUTO.equals(code) ? null : code;
    }

    /** 0 = automatic. */
    private int wordsPerClip() { return WORDS[Math.max(0, words.getSelectedItemPosition())]; }

    private String translateCode() {
        Object o = translateTo.getSelectedItem();
        String code = o instanceof SttClient.Language ? ((SttClient.Language) o).code : "";
        return code.isEmpty() ? null : code;
    }

    private void refreshState() {
        if (primary == null) return;
        boolean signedIn = stt.hasSession();
        SttClient.Me m = me;
        boolean translating = translateCode() != null;
        keepOriginal.setVisibility(translating ? View.VISIBLE : View.GONE);

        showQuota(m == null ? 0 : m.creditsUsed, m == null ? 0 : m.creditsLimit, m == null ? 0 : m.remaining(), signedIn);

        double[] r = currentRange();
        double seconds = Math.max(0, r[1] - r[0]);
        String problem = null;
        if (!signedIn) problem = s(R.string.ai_sign_in_needed);
        else if (m != null && !m.ready) problem = s(R.string.ai_captions_offline);
        else if (translating && m != null && !m.translateReady) problem = s(R.string.ai_translation_offline);
        else if (r[1] < 0) problem = s(R.string.ai_timeline_empty);
        else if (m != null && m.maxAudioSeconds > 0 && seconds > m.maxAudioSeconds)
            problem = s(R.string.ai_too_long, (int) Math.ceil(m.maxAudioSeconds / 60.0));

        if (m != null && r[1] >= 0) {
            double cost = SttPricing.estimate(seconds, m.creditsPerAudioMinute, m.minBilledSeconds, m.autoDetectSurchargeCredits,
                    m.wordTimestampsMultiplier, languageCode() == null, wordsPerClip() > 0 && !translating, m.translateCreditsPerAudioMinute, translating);
            costText.setText(s(R.string.ai_estimated_cost, credits(Math.ceil(cost * 10) / 10.0)));
            costText.setTextColor(cost > m.remaining() ? 0xFFE53935 : quotaText.getTextColors().getDefaultColor());
        } else {
            costText.setText("");
        }

        if (!running) {
            primary.setEnabled(problem == null && m != null && languagesReady);
            if (problem != null) setStatus(problem, false);
            else if (status.getText().length() == 0 || statusIsHint) setStatus("", false);
            statusIsHint = problem != null;
        }
    }

    private boolean statusIsHint;

    // ── loading ─────────────────────────────────────────────────────────────

    private void loadMe() {
        if (!stt.hasSession()) { me = null; refreshState(); return; }
        new Thread(() -> {
            try {
                SttClient.Me m = stt.me();
                onUi(() -> { me = m; refreshState(); });
            } catch (IOException e) {
                onUi(() -> { if (!running) setStatus(describe(e), true); });
            }
        }, "captions-me").start();
    }

    private void loadLanguages() {
        if (languagesReady || !stt.hasSession()) return;
        new Thread(() -> {
            try {
                List<SttClient.Language> all = new ArrayList<>(stt.languages());
                final java.text.Collator collator = java.text.Collator.getInstance();
                Collections.sort(all, (a, b) -> collator.compare(a.name, b.name));
                onUi(() -> {
                    languages.clear();
                    languages.addAll(all);
                    List<SttClient.Language> spoken = new ArrayList<>();
                    spoken.add(autoLanguage);
                    spoken.addAll(all);
                    List<SttClient.Language> target = new ArrayList<>();
                    target.add(noTranslation);                       // translation always starts off: it costs credits
                    target.addAll(all);
                    setItems(language, spoken);
                    setItems(translateTo, target);
                    String saved = prefs.getString(PREF_LANGUAGE, AUTO);
                    for (int i = 0; i < spoken.size(); i++) if (spoken.get(i).code.equals(saved)) language.setSelection(i);
                    language.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                            Object o = language.getSelectedItem();
                            if (o instanceof SttClient.Language) prefs.edit().putString(PREF_LANGUAGE, ((SttClient.Language) o).code).apply();
                            refreshState();
                        }
                        @Override public void onNothingSelected(AdapterView<?> p) { }
                    });
                    languagesReady = true;
                    refreshState();
                });
            } catch (IOException ignored) {
                /* the sheet stays on auto-detect with Generate disabled: reopening it retries */
            }
        }, "captions-languages").start();
    }

    @SuppressWarnings("unchecked")
    private static void setItems(Spinner sp, List<SttClient.Language> items) {
        android.widget.ArrayAdapter<SttClient.Language> a = (android.widget.ArrayAdapter<SttClient.Language>) sp.getAdapter();
        a.clear();
        a.addAll(items);
        a.notifyDataSetChanged();
    }

    // ── the job ─────────────────────────────────────────────────────────────

    private void requestCancel() {
        cancelRequested = true;
        cancel.setEnabled(false);
        setStatus(s(R.string.ai_canceling), false);
        final String id = jobId;
        if (id != null) new Thread(() -> { try { stt.cancel(id); } catch (IOException ignored) { /* the final read tells */ } }, "captions-cancel").start();
    }

    /** Thrown inside the worker to leave through the normal ending when the user cancelled before the job existed. */
    private static final class CancellationFlow extends RuntimeException {
        CancellationFlow() { super(null, null, false, false); }
    }

    private void generate() {
        if (running) return;
        double[] r = currentRange();
        if (r[1] < 0) return;
        final double rangeStart = r[0], rangeEnd = r[1];
        final String code = languageCode();
        final String target = translateCode();                    // null = no translation
        final int perClip = wordsPerClip();
        final boolean bothLines = target != null && keepOriginal.isChecked();
        final boolean replaceOld = deleteOld.isChecked();
        final EditingActivity.Timeline source = host.timeline();
        final List<EditingActivity.Clip> chosen = chosenAudio();
        final EditingActivity.Timeline mix = chosen.isEmpty() ? source : CaptionAudio.onlyClips(source, identitySet(chosen));
        // The look is fixed NOW, so editing the clip while the job runs changes nothing.
        final EditingActivity.Clip look = chosenLook();
        final EditingActivity.Clip pattern = look == null ? null : new EditingActivity.Clip(look);

        cancelRequested = false;
        jobId = null;
        primary.setEnabled(false);
        setRunning(true);
        transcript.setText("");
        transcript.setVisibility(View.VISIBLE);
        setStatus(s(R.string.ai_preparing_audio), false);

        new Thread(() -> {
            File audio = null;
            List<SttClient.Segment> heard = new ArrayList<>();
            Map<Integer, String> translated = new LinkedHashMap<>();       // segment id -> its translation
            int translatedCount = 0;                                        // how many items the server has sent (translationSince)
            SttClient.Job last = null;
            String failure = null;
            try {
                audio = CaptionAudio.extract(act, mix, host.project(), rangeStart, rangeEnd, () -> cancelRequested);
                if (cancelRequested) throw new CancellationFlow();

                onUi(() -> setStatus(s(R.string.ai_sending_audio), false));
                SttClient.Job job = stt.submit(audio, code, perClip > 0 && target == null, target);
                jobId = job.id;
                last = job;
                if (cancelRequested) { try { stt.cancel(job.id); } catch (IOException ignored) { /* the final read tells */ } }
                int errors = 0;
                while (true) {
                    try {
                        job = stt.job(job.id, heard.size(), translatedCount);
                        errors = 0;
                    } catch (DriveException e) {
                        if ("not_found".equals(e.code) || e.isUnauthorized()) throw e;
                        if (++errors >= 5) throw e;
                        Thread.sleep(2000);
                        continue;
                    } catch (IOException e) {
                        if (++errors >= 5) throw e;
                        Thread.sleep(2000);
                        continue;
                    }
                    last = job;
                    final List<SttClient.Segment> fresh = new ArrayList<>(job.segments);
                    heard.addAll(fresh);
                    if (job.translation != null) {
                        translatedCount += job.translation.items.size();
                        for (SttClient.TranslatedItem item : job.translation.items) translated.put(item.id, item.text);
                    }
                    final SttClient.Job shown = job;
                    onUi(() -> showProgress(shown, fresh));
                    if (job.isOver()) break;
                    Thread.sleep(1500);
                }
            } catch (CancellationFlow e) {
                cancelRequested = true;
            } catch (CaptionAudio.NoAudioException e) {
                failure = s(R.string.ai_no_audio_in_range);
            } catch (DriveException e) {
                if (e instanceof SttClient.SttError && isQuota(e)) {
                    final SttClient.SttError q = (SttClient.SttError) e;
                    onUi(() -> QuotaUi.blocked(act, s(R.string.ai_compute_quota), quotaMessage(q)));
                    failure = s(R.string.ai_not_enough_quota);
                } else if (e.isTosRequired()) {
                    // The popup was shown (and the call repeated if accepted): getting here means the user declined, or could not be asked.
                    failure = s(R.string.ai_accept_terms_captions);
                } else {
                    failure = describe(e);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failure = s(R.string.ai_interrupted);
            } catch (IOException e) {
                failure = describe(e);
            } finally {
                if (audio != null) audio.delete();
            }
            finish(last, heard, translated, target, bothLines, perClip, failure, rangeStart, rangeEnd, pattern, replaceOld);
        }, "captions-job").start();
    }

    private static Set<EditingActivity.Clip> identitySet(List<EditingActivity.Clip> clips) {
        Set<EditingActivity.Clip> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(clips);
        return set;
    }

    private void showProgress(SttClient.Job job, List<SttClient.Segment> fresh) {
        if (!running) return;
        boolean queued = "queued".equals(job.phase) || "queued".equals(job.status);
        if (queued) {
            setStatus(job.position > 0 ? s(R.string.ai_waiting_in_line, job.position) : s(R.string.ai_waiting), false);
            progress.setIndeterminate(true);
        } else {
            boolean translatingNow = "translating".equals(job.phase);
            setStatus(s(translatingNow ? R.string.ai_translating : R.string.ai_transcribing), false);
            progress.setIndeterminate(false);
            progress.setMax(1000);
            progress.setProgress((int) Math.max(5, Math.min(1000, job.progress * 1000)));
        }
        if (!fresh.isEmpty()) {
            StringBuilder sb = new StringBuilder(transcript.getText());
            for (SttClient.Segment sg : fresh) sb.append(sb.length() == 0 ? "" : "\n").append(sg.text == null ? "" : sg.text.trim());
            transcript.setText(sb);
        }
    }

    private void finish(SttClient.Job last, List<SttClient.Segment> heard, Map<Integer, String> translated, String target,
                        boolean bothLines, int perClip, String failure, double rangeStart, double rangeEnd, EditingActivity.Clip pattern, boolean replaceOld) {
        final boolean canceled = cancelRequested;
        final boolean jobFailed = last != null && last.isFailed();
        final String jobError = last != null && last.errorMessage != null ? last.errorMessage : null;
        final double charged = last != null ? last.chargedCredits : 0;
        final String detected = last != null ? last.language : null;
        final List<SttClient.Segment> segments = new ArrayList<>(heard);
        final SttClient.Translation tr = last != null ? last.translation : null;
        final Map<Integer, String> translations = new LinkedHashMap<>(translated);
        onUi(() -> {
            String message;
            boolean error = false;
            if (canceled) {
                message = s(R.string.ai_canceled_refunded);
            } else if (failure != null) {
                message = failure;
                error = true;
            } else {
                // done, or failed half way: whatever was heard is kept.
                // What each caption says: the original, or (when translating) the translation of the same segment, falling back to the
                // original wherever a segment has none; with both lines, the original above it. Then cut to the words per caption: at the
                // times the words were said when they are known (they are only for the original).
                boolean useTranslation = target != null && !translations.isEmpty();
                List<CaptionPlanner.Seg> segs = new ArrayList<>();
                for (SttClient.Segment sg : segments) {
                    String t = useTranslation ? translations.get(sg.id) : null;
                    boolean translatedHere = t != null && !t.trim().isEmpty();
                    List<CaptionPlanner.Seg> said = null;
                    if (!translatedHere && sg.words != null) {
                        said = new ArrayList<>();
                        for (SttClient.Word w : sg.words) said.add(new CaptionPlanner.Seg(w.start, w.end, w.text));
                    }
                    segs.addAll(CaptionPlanner.split(new CaptionPlanner.Seg(sg.start, sg.end, translatedHere ? t : sg.text,
                            translatedHere && bothLines ? sg.text : null), said, perClip));
                }
                int fps = host.frameRate() > 0 ? host.frameRate() : 30;
                List<CaptionPlanner.Spec> specs = CaptionPlanner.plan(segs, rangeStart, rangeEnd, fps, MIN_CLIP_DURATION);
                if (specs.isEmpty()) {
                    message = jobFailed && jobError != null ? jobError : s(R.string.ai_no_speech);
                    error = jobFailed;
                } else {
                    String group = GROUP_PREFIX + ClipGrouping.newId().substring(2);
                    List<EditingActivity.Clip> clips = new ArrayList<>();
                    for (int i = 0; i < specs.size(); i++) {
                        CaptionPlanner.Spec spec = specs.get(i);
                        clips.add(makeClip(spec, spec.text, group, pattern));
                    }
                    host.placeCaptions(clips, replaceOld);
                    message = s(R.string.ai_captions_added, clips.size())
                            + (detected != null && !detected.isEmpty() ? " • " + detected : "")
                            + (useTranslation ? " → " + target : "")
                            + (charged > 0 ? " • " + s(R.string.ai_credits_used, credits(charged)) : "");
                    String translationNote = target == null ? null : translationNote(tr, useTranslation);
                    if (translationNote != null) message += "\n" + translationNote;
                    if (jobFailed) {
                        message += "\n" + s(R.string.ai_run_stopped_early);
                        error = true;
                    }
                }
            }
            setRunning(false);
            transcript.setVisibility(View.GONE);
            setStatus(message, error);
            statusIsHint = false;
            loadMe();
            picksChanged();
        });
    }

    /** One line about the translation when it did not (fully) happen; null when all is well. The transcript is always kept. */
    private String translationNote(SttClient.Translation tr, boolean translatedSome) {
        if (tr == null) return translatedSome ? null : s(R.string.ai_translation_did_not_run);
        if (tr.isSkipped()) {
            if ("same_language".equals(tr.skipReason)) return s(R.string.ai_translation_same_language);
            if ("unknown_source".equals(tr.skipReason)) return s(R.string.ai_translation_unknown_source);
            return s(R.string.ai_translation_nothing);
        }
        if (tr.isFailed() && translatedSome) return s(R.string.ai_translation_stopped_early);
        if (tr.isFailed() || !translatedSome) return s(R.string.ai_translation_failed);
        return null;
    }

    private EditingActivity.Clip makeClip(CaptionPlanner.Spec spec, String text, String group, EditingActivity.Clip pattern) {
        EditingActivity.Clip c;
        if (pattern != null) {
            // The chosen text clip is the pattern: everything of it (look, place, animations) except time, words and grouping.
            c = new EditingActivity.Clip(pattern);
            c.startTime = spec.start;
            c.duration = spec.duration;
            c.originalDuration = spec.duration;
            c.startClipTrim = 0;
            c.endClipTrim = 0;
            c.endTransition = null;
            c.endTransitionEnabled = false;
            c.templateGroup = null;
            c.isLockedForTemplate = false;
        } else {
            c = new EditingActivity.Clip("Caption", spec.start, spec.duration, 0, EditingActivity.ClipType.TEXT, false, 0, 0);
            c.fontSize = 36;
            int h = host.videoHeight();
            if (h > 0) c.videoProperties.valuePosY = CAPTION_OFFSET_Y * h;
        }
        c.textContent = text;
        c.groupId = group;
        return c;
    }

    @Override
    protected void onDismissed() {
        // nothing to release: a job keeps running only while the sheet is locked open
    }
}

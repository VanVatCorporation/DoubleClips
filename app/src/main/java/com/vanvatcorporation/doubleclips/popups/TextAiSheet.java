package com.vanvatcorporation.doubleclips.popups;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.vanvatcorporation.drivekit.DriveException;
import com.vanvatcorporation.drivekit.Quota;
import com.vanvatcorporation.drivekit.SttClient;

import java.util.List;
import java.util.Locale;

/**
 * Shared look of the Captions and Translate sheets: a bottom sheet built in code (so it follows the app theme, light or dark),
 * a heading, labelled fields, a quota line with the price, a status line and a progress bar. A sheet cannot be dismissed while a
 * job runs (use the Cancel button): the result is applied to the project when it ends.
 */
abstract class TextAiSheet {
    protected final TextAiHost host;
    protected final Activity act;
    protected final Handler ui = new Handler(Looper.getMainLooper());
    protected final SharedPreferences prefs;
    private final float density;

    protected BottomSheetDialog dialog;
    protected LinearLayout root;
    protected TextView status, quotaText, costText;
    protected LinearProgressIndicator progress, quotaBar;
    protected MaterialButton primary, cancel;
    protected volatile boolean running;
    protected volatile boolean cancelRequested;

    TextAiSheet(TextAiHost host) {
        this.host = host;
        this.act = host.activity();
        this.density = act.getResources().getDisplayMetrics().density;
        this.prefs = PreferenceManager.getDefaultSharedPreferences(act);
    }

    protected final int dp(int v) { return Math.round(v * density); }

    protected final String s(int res) { return act.getString(res); }
    protected final String s(int res, Object... args) { return act.getString(res, args); }

    /** Fills {@link #root} (heading, fields ...). Called once, before the sheet shows. */
    protected abstract void build();

    public final void show() {
        if (act.isFinishing()) return;
        dialog = new BottomSheetDialog(act);
        ScrollView scroll = new ScrollView(act);
        root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(16), dp(20), dp(24));
        scroll.addView(root);
        build();
        dialog.setContentView(scroll);
        dialog.setOnShowListener(d -> {
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> b = BottomSheetBehavior.from(sheet);
                b.setSkipCollapsed(true);
                b.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
            onShown();
        });
        dialog.setOnDismissListener(d -> onDismissed());
        dialog.show();
    }

    protected void onShown() { }
    protected void onDismissed() { }

    /** True: nothing can close the sheet (a job is running). */
    protected final void lockDialog(boolean locked) {
        if (dialog == null) return;
        dialog.setCancelable(!locked);
        dialog.setCanceledOnTouchOutside(!locked);
    }

    // ── widgets ─────────────────────────────────────────────────────────────

    protected final TextView heading(int res) {
        TextView t = new TextView(act);
        t.setText(res);
        t.setTextSize(20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(t);
        return t;
    }

    protected final TextView label(int res) {
        TextView t = new TextView(act);
        t.setText(res);
        t.setTextSize(12);
        t.setAlpha(0.7f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        root.addView(t, lp);
        return t;
    }

    protected final TextView note() {
        TextView t = new TextView(act);
        t.setTextSize(12);
        t.setAlpha(0.7f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        root.addView(t, lp);
        return t;
    }

    protected final <T> Spinner spinner(List<T> items) {
        Spinner sp = new Spinner(act);
        ArrayAdapter<T> adapter = new ArrayAdapter<>(act, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(adapter);
        root.addView(sp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sp;
    }

    protected final CheckBox check(int res, boolean on) {
        CheckBox c = new CheckBox(act);
        c.setText(res);
        c.setChecked(on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        root.addView(c, lp);
        return c;
    }

    protected final MaterialButton button(int res, boolean filled) {
        MaterialButton b = filled ? new MaterialButton(act)
                : new MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(res);
        b.setAllCaps(false);
        return b;
    }

    /** The status line, the progress bar, the quota line and the primary / Cancel buttons: the bottom of every sheet. */
    protected final void buildFooter(int primaryRes) {
        status = new TextView(act);
        status.setTextSize(13);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(16);
        root.addView(status, sp);

        progress = new LinearProgressIndicator(act);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(8);
        root.addView(progress, pp);

        quotaBar = new LinearProgressIndicator(act);
        quotaBar.setTrackThickness(dp(6));
        quotaBar.setTrackCornerRadius(dp(3));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qp.topMargin = dp(16);
        root.addView(quotaBar, qp);

        LinearLayout line = new LinearLayout(act);
        line.setOrientation(LinearLayout.HORIZONTAL);
        quotaText = new TextView(act);
        quotaText.setTextSize(12);
        quotaText.setAlpha(0.7f);
        costText = new TextView(act);
        costText.setTextSize(12);
        costText.setGravity(android.view.Gravity.END);
        line.addView(quotaText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(costText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        root.addView(line, lp);
        View help = new TextView(act);
        ((TextView) help).setText(com.vanvatcorporation.doubleclips.R.string.ai_get_more_resources);
        ((TextView) help).setTextSize(12);
        ((TextView) help).setPadding(0, dp(6), 0, dp(6));
        ((TextView) help).setTextColor(0xFF1E88E5);
        help.setOnClickListener(v -> com.vanvatcorporation.drivekit.QuotaUi.openPlans(act));
        root.addView(help);

        LinearLayout buttons = new LinearLayout(act);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        cancel = button(com.vanvatcorporation.doubleclips.R.string.cancel, false);
        cancel.setVisibility(View.GONE);
        primary = button(primaryRes, true);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bp.leftMargin = dp(4);
        bp.rightMargin = dp(4);
        buttons.addView(cancel, bp);
        buttons.addView(primary, new LinearLayout.LayoutParams(bp));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = dp(12);
        root.addView(buttons, bl);
    }

    protected final void setStatus(CharSequence text, boolean error) {
        status.setText(text);
        status.setTextColor(error ? 0xFFE53935 : status.getTextColors().getDefaultColor());
        status.setAlpha(error ? 1f : 0.8f);
    }

    protected final void showQuota(double used, double limit, double remaining, boolean signedIn) {
        if (limit > 0) {
            com.vanvatcorporation.drivekit.QuotaUi.apply(quotaBar, used, limit);
            quotaText.setText(s(com.vanvatcorporation.doubleclips.R.string.ai_credits_left, credits(remaining)));
        } else {
            quotaBar.setProgress(0);
            quotaText.setText(signedIn ? s(com.vanvatcorporation.doubleclips.R.string.ai_checking_quota) : "");
        }
    }

    protected final void setRunning(boolean on) {
        running = on;
        cancel.setVisibility(on ? View.VISIBLE : View.GONE);
        cancel.setEnabled(true);
        progress.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) progress.setIndeterminate(true);
        lockDialog(on);
    }

    /** Runs {@code r} on the main thread (from a worker). */
    protected final void onUi(Runnable r) { act.runOnUiThread(r); }

    // ── wording ─────────────────────────────────────────────────────────────

    protected static String credits(double n) {
        return n >= 100 ? String.format(Locale.US, "%.0f", n) : String.format(Locale.US, "%.1f", n);
    }

    /** What a refusal for lack of quota says: how much it needs and what is left. */
    protected final String quotaMessage(SttClient.SttError q) {
        if (!q.fitsOnAnotherDay) {
            return s(com.vanvatcorporation.doubleclips.R.string.ai_quota_too_big, credits(q.neededCredits), credits(q.dailyLimitCredits));
        }
        return s(com.vanvatcorporation.doubleclips.R.string.ai_quota_short, credits(q.neededCredits), credits(q.remainingCredits));
    }

    /** A user-readable line for a failed call. */
    protected final String describe(Throwable e) {
        if (e instanceof DriveException) {
            DriveException d = (DriveException) e;
            if ("no_session".equals(d.code)) return s(com.vanvatcorporation.doubleclips.R.string.ai_sign_in_needed);
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    protected final boolean isQuota(Throwable e) { return Quota.isQuotaLimit(e); }

    protected static SttClient.Language find(List<SttClient.Language> all, String code, int fallbackIndex) {
        for (SttClient.Language l : all) if (l.code.equals(code)) return l;
        return all.isEmpty() ? null : all.get(Math.max(0, Math.min(fallbackIndex, all.size() - 1)));
    }

    protected static Context ctx(Activity a) { return a; }
}

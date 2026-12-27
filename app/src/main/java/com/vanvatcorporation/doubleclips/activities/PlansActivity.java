package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.billing.PlanLogo;
import com.vanvatcorporation.doubleclips.billing.PlanRules;
import com.vanvatcorporation.doubleclips.billing.PlanStore;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.OpenEditzTerms;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.drivekit.PayClient;
import com.vanvatcorporation.drivekit.Quota;

import java.util.ArrayList;
import java.util.List;

/**
 * The account's plan and, bought through Google Play, the other ones. Prices are what Play says, limits and the plan are what the server
 * says. Nothing here leads to a website that sells: Play doesn't allow it.
 */
public class PlansActivity extends AppCompatActivityImpl implements PlanStore.Listener {

    /** Opens the plans; does nothing while the app doesn't sell any (see {@link PlanStore#ENABLED}). */
    public static void open(Context c) {
        if (!PlanStore.ENABLED) return;
        Intent intent = new Intent(c, PlansActivity.class);
        Context base = c;
        while (base instanceof ContextWrapper && !(base instanceof Activity)) base = ((ContextWrapper) base).getBaseContext();
        if (!(base instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(intent);
    }

    private PlanStore store;
    private LinearLayout root;
    private boolean yearly = true, periodChosen;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!PlanStore.ENABLED) { finish(); return; }
        store = PlanStore.get(this);
        if (savedInstanceState != null) {
            yearly = savedInstanceState.getBoolean("yearly", true);
            periodChosen = savedInstanceState.getBoolean("periodChosen");
        } else store.notice = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(MaterialColors.getColor(this, android.R.attr.colorBackground, 0));
        root = column();
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(root);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return androidx.core.view.WindowInsetsCompat.CONSUMED;     // the theme lets every view inside apply them once more
        });
        setContentView(scroll);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("yearly", yearly);
        out.putBoolean("periodChosen", periodChosen);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store == null) return;
        store.listener = this;
        onPlansChanged();
        store.refresh();           // also after coming back from Play's own subscription page
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (store != null && store.listener == this) store.listener = null;
    }

    // ── drawing ─────────────────────────────────────────────────────────────

    @Override
    public void onPlansChanged() {
        PayClient.StoreState s = store.state;
        if (!periodChosen && s != null) yearly = !PlanRules.entitled(s) || !"MONTH".equals(s.interval);   // starts on the period the account pays

        root.removeAllViews();
        header();
        if (store.notice != null) {
            LinearLayout box = card(null, false);
            text(box, store.notice, 14, false);
        }
        status(statusCard(s), s);

        period();
        int free = store.freeMonths();
        if (yearly && free > 0) {
            TextView t = text(root, getResources().getQuantityString(R.plurals.plans_months_free, free, free), 14, true);
            t.setTextColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0));
        }
        if (store.productsFailed) text(root, getString(R.string.plans_no_prices), 13, false);

        for (PayClient.Plan plan : tiers()) tier(plan, s);

        MaterialButton restore = button(root, getString(R.string.plans_restore), false, store::restore);
        restore.setEnabled(!store.busy);
        text(root, getString(R.string.plans_renewal_note), 12, false);
        LinearLayout links = new LinearLayout(this);
        root.addView(links);
        link(links, R.string.plans_terms, "terms");
        link(links, R.string.plans_privacy, "privacy");
    }

    private void header() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton back = new android.widget.ImageButton(this);
        back.setImageResource(R.drawable.baseline_keyboard_return_24);
        back.setImageTintList(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0)));
        back.setBackground(null);
        back.setContentDescription(getString(R.string.plans_back));
        back.setOnClickListener(v -> finish());
        row.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text(row, getString(R.string.plans_title), 24, true);
        title.setPadding(dp(8), 0, 0, 0);
        root.addView(row);
    }

    private void status(LinearLayout box, PayClient.StoreState s) {
        if (s == null) {
            text(box, getString(store.stateFailed ? R.string.plans_state_failed : R.string.plans_loading), 15, false);
            if (store.stateFailed) button(box, getString(R.string.plans_retry), false, store::refresh);
            return;
        }
        boolean waiting = store.purchasePending() || PlanRules.waiting(s);
        if (waiting) text(box, getString(R.string.plans_pending), 15, true);
        if (PlanRules.entitled(s)) {
            text(box, getString(R.string.plans_current), 13, false);
            logo(box, s.plan, name(s.plan), 26);
            if (s.interval != null) text(box, getString("YEAR".equals(s.interval) ? R.string.plans_yearly : R.string.plans_monthly), 15, true);
            if ("GRACE".equals(s.state)) text(box, getString(R.string.plans_grace), 14, false);
            else if (s.periodEnd != null) text(box, getString(s.autoRenew ? R.string.plans_renews : R.string.plans_ends, store.date(s.periodEnd)), 14, false);
        } else if (!waiting && !"plan_managed".equals(s.reason)) {
            text(box, getString(R.string.plans_none), 18, true);
            if (("EXPIRED".equals(s.state) || "REFUNDED".equals(s.state)) && s.periodEnd != null)
                text(box, getString(R.string.plans_ended, store.date(s.periodEnd)), 14, false);
        }
        if ("plan_managed".equals(s.reason)) { text(box, getString(R.string.plans_assigned), 14, false); return; }
        if (!PlanRules.entitled(s)) return;
        String manager = PlanRules.managedBy(s);
        if (manager != null) text(box, getString(R.string.plans_managed_on, manager), 14, false);
        // Only ever Google Play's own page, never one of ours
        if ("GOOGLE".equals(s.provider) && s.manage != null && s.manage.url != null) button(box, getString(R.string.plans_manage), false, () -> web(s.manage.url));
    }

    private void period() {
        MaterialButtonToggleGroup group = new MaterialButtonToggleGroup(this);
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        int[] ids = {View.generateViewId(), View.generateViewId()}, names = {R.string.plans_monthly, R.string.plans_yearly};
        for (int i = 0; i < 2; i++) {
            MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setId(ids[i]);
            b.setText(names[i]);
            group.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        group.check(ids[yearly ? 1 : 0]);
        group.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            yearly = id == ids[1];
            periodChosen = true;
            g.post(this::onPlansChanged);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(12);
        root.addView(group, p);
    }

    private void tier(PayClient.Plan plan, PayClient.StoreState s) {
        PlanRules.Action action = store.action(plan.key, yearly);
        PlanStore.Offer offer = store.offer(plan.key, yearly);
        boolean current = action == PlanRules.Action.CURRENT;
        int tone = PlanLogo.tone(this, plan.key);
        LinearLayout box = card(plan.key, current);
        LinearLayout top = new LinearLayout(this);
        box.addView(top);
        logo(top, plan.key, plan.name, 22);
        if (current) {
            top.addView(new android.widget.Space(this), new LinearLayout.LayoutParams(0, 1, 1));
            TextView badge = text(top, getString(R.string.plans_current), 12, true);
            badge.setTextColor(tone);
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            badge.setBackground(rounded(androidx.core.graphics.ColorUtils.setAlphaComponent(tone, 36), 20));
        }
        if (PlanLogo.about(plan.key) != 0) text(box, getString(PlanLogo.about(plan.key)), 14, false);
        if (offer != null) text(box, getString(yearly ? R.string.plans_per_year : R.string.plans_per_month, offer.price), 20, true);
        if (plan.storageBytes > 0) {
            row(box, R.string.plans_limit_storage, Quota.bytes(plan.storageBytes));
            row(box, R.string.plans_limit_file, Quota.bytes(plan.maxFileBytes));
            row(box, R.string.plans_limit_upload, Quota.bytes(plan.uploadBytesPerDay));
            row(box, R.string.plans_limit_download, Quota.bytes(plan.downloadBytesPerDay));
            row(box, R.string.plans_limit_compute, Quota.credits(plan.computeCreditsPerDay));
        }
        if (current || action == PlanRules.Action.NONE || offer == null) return;
        if (PlanRules.deferred(action) && s.periodEnd != null) text(box, getString(R.string.plans_starts_on, store.date(s.periodEnd)), 13, false);
        int label = action == PlanRules.Action.UPGRADE ? R.string.plans_upgrade : action == PlanRules.Action.DOWNGRADE ? R.string.plans_downgrade
                : action == PlanRules.Action.TO_YEARLY ? R.string.plans_to_yearly : action == PlanRules.Action.TO_MONTHLY ? R.string.plans_to_monthly : R.string.plans_subscribe;
        MaterialButton buy = button(box, getString(label), true, () -> store.buy(this, plan.key, yearly));
        buy.setBackgroundTintList(android.content.res.ColorStateList.valueOf(tone));
        buy.setTextColor(PlanLogo.onTone(this));
        buy.setEnabled(!store.busy);
        buy.setAlpha(store.busy ? .5f : 1);
    }

    /** The tiers that are sold. Without the server's list the names alone, so what Play sells still shows. */
    private List<PayClient.Plan> tiers() {
        List<PayClient.Plan> out = new ArrayList<>();
        for (PayClient.Plan p : store.plans) if (PlanRules.rank(p.key) > 0) out.add(p);
        if (out.isEmpty()) for (String key : PlanRules.TIERS) {
            PayClient.Plan p = new PayClient.Plan();
            p.key = key;
            p.name = name(key);
            out.add(p);
        }
        return out;
    }

    private String name(String key) {
        for (PayClient.Plan p : store.plans) if (p.key.equals(key)) return p.name;
        return key == null || key.isEmpty() ? "" : Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    // ── small views ─────────────────────────────────────────────────────────

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setFitsSystemWindows(false);     // on in the theme for every view: it would replace the padding
        return l;
    }

    private void logo(LinearLayout into, String key, String name, int sp) {
        PlanLogo l = new PlanLogo(this);
        l.set(key, name, sp);
        into.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private android.graphics.drawable.GradientDrawable rounded(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    /** The plan the account has, on a glow of its colour. */
    private LinearLayout statusCard(PayClient.StoreState s) {
        LinearLayout box = card(null, false);
        if (s == null || !PlanRules.entitled(s)) return box;
        int surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow, 0);
        android.graphics.drawable.GradientDrawable glow = new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{PlanLogo.tint(this, s.plan, surface, .24f), surface});
        glow.setCornerRadius(dp(16));
        box.setBackground(glow);
        return box;
    }

    /** {@code plan} null = a card about none of them. */
    private LinearLayout card(String plan, boolean outlined) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(16));
        card.setContentPadding(0, 0, 0, 0);
        card.setCardElevation(0);
        int surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow, 0);
        card.setCardBackgroundColor(plan == null ? surface : PlanLogo.tint(this, plan, surface, "business".equals(plan) ? .14f : .06f));
        card.setStrokeWidth(outlined ? dp(2) : 0);
        if (plan != null) card.setStrokeColor(PlanLogo.tone(this, plan));
        LinearLayout inside = column();
        inside.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.addView(inside);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(12);
        root.addView(card, p);
        return inside;
    }

    private TextView text(LinearLayout into, String s, int sp, boolean strong) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(MaterialColors.getColor(this, strong ? com.google.android.material.R.attr.colorOnSurface : com.google.android.material.R.attr.colorOnSurfaceVariant, 0));
        if (strong) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        into.addView(t);
        return t;
    }

    private void row(LinearLayout into, int label, String value) {
        LinearLayout line = new LinearLayout(this);
        into.addView(line);
        TextView left = text(line, getString(label), 13, false);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        text(line, value, 13, false);
    }

    private MaterialButton button(LinearLayout into, String s, boolean filled, Runnable click) {
        MaterialButton b = filled ? new MaterialButton(this) : new MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setText(s);
        b.setOnClickListener(v -> click.run());
        into.addView(b, new LinearLayout.LayoutParams(filled ? LinearLayout.LayoutParams.MATCH_PARENT : LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void link(LinearLayout into, int label, String page) { button(into, getString(label), false, () -> web(OpenEditzTerms.pageUrl(this, page))); }

    private void web(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException noBrowser) { android.widget.Toast.makeText(this, url, android.widget.Toast.LENGTH_LONG).show(); }
    }
}

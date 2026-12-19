package com.vanvatcorporation.doubleclips.assets;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.CommunityPack;

/** Small view helpers shared by the pack screens (they are built in code: no layout files). */
final class PackUi {
    private PackUi() { }

    static int dp(Context c, float v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }

    static final String[] VISIBILITIES = {CommunityPack.PRIVATE, CommunityPack.UNLISTED, CommunityPack.PUBLIC};

    static String visibilityName(Context c, String v) {
        return c.getString(CommunityPack.PRIVATE.equals(v) ? R.string.packs_private : CommunityPack.UNLISTED.equals(v) ? R.string.packs_unlisted : R.string.packs_public);
    }

    static int visibilityIcon(String v) {
        return CommunityPack.PRIVATE.equals(v) ? R.drawable.baseline_lock_24 : CommunityPack.UNLISTED.equals(v) ? R.drawable.baseline_link_24 : R.drawable.baseline_public_24;
    }

    /** "Who can see it", in the order of {@link #VISIBILITIES}. */
    static android.widget.Spinner visibilitySpinner(Context c, String selected) {
        android.widget.Spinner s = new android.widget.Spinner(c);
        String[] labels = {c.getString(R.string.packs_private_long), c.getString(R.string.packs_unlisted_long), c.getString(R.string.packs_public_long)};
        s.setAdapter(new android.widget.ArrayAdapter<>(c, android.R.layout.simple_spinner_dropdown_item, labels));
        for (int i = 0; i < VISIBILITIES.length; i++) if (VISIBILITIES[i].equals(selected)) s.setSelection(i);
        s.setContentDescription(c.getString(R.string.packs_visibility));
        s.setMinimumHeight(dp(c, 48));
        return s;
    }

    static String countText(Context c, int n) { return c.getResources().getQuantityString(R.plurals.packs_assets, n, n); }

    /** One row: a cover picture, the title and a line of facts. */
    static View packRow(Context c, CommunityPack p) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        ImageView cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(0x22888888);
        row.addView(cover, new LinearLayout.LayoutParams(dp(c, 64), dp(c, 64)));
        AssetImages.load(cover, p.covers.isEmpty() ? null : p.covers.get(0), 256);
        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(c, 12);
        row.addView(text, tp);
        TextView title = new TextView(c);
        title.setText(p.title);
        title.setTextSize(16);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        text.addView(title);
        TextView meta = new TextView(c);
        String by = p.ownerName == null || p.ownerName.isEmpty() ? "" : c.getString(R.string.packs_by, p.ownerName) + " · ";
        String who = CommunityPack.PUBLIC.equals(p.visibility) ? "" : visibilityName(c, p.visibility) + " · ";
        meta.setText(who + by + "♥ " + AssetUi.count(p.heartCount) + " · " + countText(c, p.itemCount));
        meta.setTextSize(12);
        meta.setAlpha(0.7f);
        text.addView(meta);
        if ("review".equals(p.state)) {
            TextView review = new TextView(c);
            review.setText(R.string.packs_review);
            review.setTextSize(12);
            text.addView(review);
        }
        return row;
    }

    static View assetRow(Context c, CommunityAsset a) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        ImageView preview = new ImageView(c);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setBackgroundColor(0x22888888);
        row.addView(preview, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        if (a.previewUrl != null) AssetImages.load(preview, a.previewUrl, 192);
        else preview.setImageResource(AssetUi.icon(a.kind));
        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(c, 12);
        row.addView(text, tp);
        TextView title = new TextView(c);
        title.setText(a.title);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(title);
        TextView meta = new TextView(c);
        meta.setText(AssetUi.singular(c, a.kind) + (a.ownerName == null ? "" : " · " + c.getString(R.string.packs_by, a.ownerName)));
        meta.setTextSize(12);
        meta.setAlpha(0.7f);
        text.addView(meta);
        return row;
    }

    /** A name that is safe as one folder name in the project ("Title_Author"). */
    static String cleanName(String raw, String fallback) {
        String s = raw == null ? "" : raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (s.startsWith(".")) s = s.substring(1);
        while (s.endsWith(".") || s.endsWith(" ")) s = s.substring(0, s.length() - 1);
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s.isEmpty() ? fallback : s;
    }
}

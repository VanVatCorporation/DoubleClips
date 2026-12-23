package com.vanvatcorporation.doubleclips.popups;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;

import java.util.List;

/**
 * "Send to": sends the link of a template or an asset to another app. The apps people use most come first (those that are on this phone),
 * "More" opens the phone's own list, and a second row holds what else can be done with the post. A share counts once an app was opened
 * or picked with the link, or the link was copied; closing the sheet or the phone's list doesn't.
 */
public final class ShareSheet {
    /** In the order they are offered. AndroidManifest's queries lets the app see who can take a text. */
    private static final String[] APPS = {"com.instagram.android", "com.whatsapp", "com.facebook.katana", "com.facebook.orca",
            "com.zing.zalo", "org.telegram.messenger", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"};
    private static final String EXTRA_ID = "shared_id";

    private final Activity activity;
    private final BottomSheetDialog dialog;
    private final LinearLayout appsRow, actionsRow;
    private final String countId, text;

    /**
     * @param countId what the share is counted for: a template id, or {@link TemplateApi#assetKey}
     * @param link    the page anyone can open
     */
    public ShareSheet(Activity activity, String countId, String title, String link) {
        this.activity = activity;
        this.countId = countId;
        text = title == null || title.trim().isEmpty() ? link : title.trim() + "\n" + link;
        dialog = new BottomSheetDialog(activity);
        View root = LayoutInflater.from(activity).inflate(R.layout.sheet_share, null, false);
        appsRow = root.findViewById(R.id.shareApps);
        actionsRow = root.findViewById(R.id.shareActions);
        root.findViewById(R.id.shareCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.setContentView(root);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.setOnShowListener(d -> dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));

        PackageManager packages = activity.getPackageManager();
        for (String app : APPS) {
            List<ResolveInfo> takers = packages.queryIntentActivities(textIntent().setPackage(app), 0);
            if (takers.isEmpty()) continue;
            CharSequence name = takers.get(0).activityInfo.applicationInfo.loadLabel(packages);
            add(appsRow, takers.get(0).activityInfo.applicationInfo.loadIcon(packages), name, () -> sendTo(app));
        }
        addAction(appsRow, R.drawable.baseline_more_horiz_24, R.string.share_more, this::openChooser);
        action(R.drawable.baseline_link_24, R.string.share_copy_link, () -> copy(link));
    }

    /** Another button of the second row. The sheet closes first. */
    public ShareSheet action(int icon, int label, Runnable run) {
        addAction(actionsRow, icon, label, run);
        return this;
    }

    public void show() {
        if (!activity.isFinishing()) dialog.show();
    }

    // ---- sending ---------------------------------------------------------------------------------------------------

    private Intent textIntent() {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
    }

    private void sendTo(String app) {
        try {
            activity.startActivity(textIntent().setPackage(app));
            TemplateApi.postShare(activity, countId);
        } catch (RuntimeException e) {              // removed meanwhile, or it won't take a text after all
            openChooser();
        }
    }

    /** The phone's list says which app was picked through {@link Chosen}; nothing comes when the list is just closed. */
    private void openChooser() {
        Intent told = new Intent(activity, Chosen.class).putExtra(EXTRA_ID, countId);
        PendingIntent chosen = PendingIntent.getBroadcast(activity, countId.hashCode(), told, PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0));   // the system adds the app that was picked
        try {
            activity.startActivity(Intent.createChooser(textIntent(), null, chosen.getIntentSender()));
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.share_no_app, Toast.LENGTH_LONG).show();
        }
    }

    private void copy(String link) {
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("OpenEditz", link));
        Toast.makeText(activity, R.string.share_link_copied, Toast.LENGTH_SHORT).show();
        TemplateApi.postShare(activity, countId);
    }

    /** An app was picked in the phone's list. */
    public static final class Chosen extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            String id = intent.getStringExtra(EXTRA_ID);
            if (id != null) TemplateApi.postShare(context, id);
        }
    }

    // ---- the buttons -----------------------------------------------------------------------------------------------

    private void addAction(LinearLayout row, int icon, int label, Runnable run) {
        View button = add(row, androidx.appcompat.content.res.AppCompatResources.getDrawable(activity, icon), activity.getString(label), run);
        ImageView image = button.findViewById(R.id.shareItemIcon);
        int pad = Math.round(14 * activity.getResources().getDisplayMetrics().density);
        image.setPadding(pad, pad, pad, pad);
        image.setBackgroundResource(R.drawable.share_circle);
        image.setColorFilter(com.google.android.material.color.MaterialColors.getColor(image, com.google.android.material.R.attr.colorOnSurface));
    }

    private View add(LinearLayout row, Drawable icon, CharSequence label, Runnable run) {
        View button = LayoutInflater.from(activity).inflate(R.layout.item_share, (ViewGroup) row, false);
        ((ImageView) button.findViewById(R.id.shareItemIcon)).setImageDrawable(icon);
        ((TextView) button.findViewById(R.id.shareItemLabel)).setText(label);
        button.setOnClickListener(v -> { dialog.dismiss(); run.run(); });
        row.addView(button);
        return button;
    }
}

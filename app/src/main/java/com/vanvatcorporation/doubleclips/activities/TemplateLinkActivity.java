package com.vanvatcorporation.doubleclips.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.assets.AssetDetailSheet;
import com.vanvatcorporation.doubleclips.assets.AssetsSession;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.helper.TemplateFeedSource;
import com.vanvatcorporation.doubleclips.helper.TemplateLink;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;

/**
 * A link to a template or an asset was tapped on the web (see {@link TemplateLink}): fetches it and opens its preview, or the asset's sheet. It comes over whatever the app
 * is showing (an open project stays as it is, Back returns to it); when the app wasn't running, Back leads to the main screen.
 */
public class TemplateLinkActivity extends AppCompatActivity {
    private boolean gone;
    private boolean replaced;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.addView(new ProgressBar(this), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);

        final boolean alone = isTaskRoot();
        String link = getIntent() == null ? null : getIntent().getDataString();
        String assetId = TemplateLink.assetIdOf(link);
        if (assetId != null) { openAsset(alone, assetId, root); return; }
        String id = TemplateLink.idOf(link);
        if (id == null) { leave(alone, getString(R.string.template_link_bad)); return; }
        TemplateApi.fetchOne(this, id, new TemplateApi.ApiCallback<TemplateAreaScreen.TemplateData>() {
            @Override public void onSuccess(TemplateAreaScreen.TemplateData item) { if (!gone) show(alone, item); }
            @Override public void onError(String message) { if (!gone) leave(alone, getString(R.string.template_link_failed, message == null ? "" : message)); }
        });
    }

    /** Another link while this one is loading or its asset is shown: that one takes its place. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        replaced = true;
        Fragment sheet = getSupportFragmentManager().findFragmentByTag("asset_detail");
        if (sheet != null) getSupportFragmentManager().beginTransaction().remove(sheet).commitNowAllowingStateLoss();
        recreate();
    }

    /** The asset's sheet comes over this see-through screen, which goes when the sheet is closed. */
    private void openAsset(boolean alone, String id, FrameLayout root) {
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override public void onFragmentDestroyed(@NonNull FragmentManager manager, @NonNull Fragment sheet) {
                if (!(sheet instanceof AssetDetailSheet) || replaced || isChangingConfigurations() || isFinishing()) return;
                if (alone) startActivity(new Intent(TemplateLinkActivity.this, MainActivity.class));
                finish();
            }
        }, false);
        if (getSupportFragmentManager().findFragmentByTag("asset_detail") != null) { root.removeAllViews(); return; }   // the phone was turned
        final AssetsClient client = AssetsSession.get(this);
        new Thread(() -> {
            try {
                CommunityAsset asset = client.open(id);
                runOnUiThread(() -> {
                    if (gone || getSupportFragmentManager().isStateSaved()) return;
                    root.removeAllViews();
                    AssetDetailSheet.show(this, asset, null, null);
                });
            } catch (java.io.IOException | RuntimeException e) {
                String why = e.getMessage() == null ? "" : e.getMessage();
                runOnUiThread(() -> { if (!gone) leave(alone, getString(R.string.asset_link_failed, why)); });
            }
        }, "asset-link").start();
    }

    @SuppressLint("UnsafeOptInUsageError")
    private void show(boolean alone, TemplateAreaScreen.TemplateData item) {
        Intent open = new Intent(this, TemplatePreviewActivity.class);
        open.putExtra("TemplateDataList", new TemplateAreaScreen.TemplateData[]{item});
        open.putExtra("TemplateFeedSource", TemplateFeedSource.feed());
        open.putExtra("TemplateNextCursor", (String) null);
        if (alone) startActivities(new Intent[]{new Intent(this, MainActivity.class), open});
        else startActivity(open);
        finish();
    }

    private void leave(boolean alone, String why) {
        Toast.makeText(getApplicationContext(), why, Toast.LENGTH_LONG).show();
        if (alone) startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    protected void onDestroy() {
        gone = true;
        super.onDestroy();
    }
}

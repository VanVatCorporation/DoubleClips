package com.vanvatcorporation.doubleclips.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.helper.TemplateFeedSource;
import com.vanvatcorporation.doubleclips.helper.TemplateLink;

/**
 * A link to a template was tapped on the web (see {@link TemplateLink}): fetches it and opens its preview. It comes over whatever the app
 * is showing (an open project stays as it is, Back returns to it); when the app wasn't running, Back leads to the main screen.
 */
public class TemplateLinkActivity extends AppCompatActivity {
    private boolean gone;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.addView(new ProgressBar(this), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);

        final boolean alone = isTaskRoot();
        String id = TemplateLink.idOf(getIntent() == null ? null : getIntent().getDataString());
        if (id == null) { leave(alone, getString(R.string.template_link_bad)); return; }
        TemplateApi.fetchOne(this, id, new TemplateApi.ApiCallback<TemplateAreaScreen.TemplateData>() {
            @Override public void onSuccess(TemplateAreaScreen.TemplateData item) { if (!gone) show(alone, item); }
            @Override public void onError(String message) { if (!gone) leave(alone, getString(R.string.template_link_failed, message == null ? "" : message)); }
        });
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

package com.vanvatcorporation.doubleclips.assets;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.vanvatcorporation.doubleclips.R;

/**
 * Profile: the assets I hearted / bookmarked, the way Liked / Saved templates are listed there. It is the Assets browser opened on
 * that list; a card opens the usual detail (heart, bookmark, comments, Get). Needs an account.
 */
public final class AssetCollectionSheet {
    private AssetCollectionSheet() { }

    public static void show(Activity activity, int mode, AssetDetailSheet.ProjectsProvider projects) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View root = LayoutInflater.from(activity).inflate(R.layout.sheet_assets_browser, null);
        ((TextView) root.findViewById(R.id.assetsSheetTitle)).setText(
                mode == AssetsBrowserView.MODE_BOOKMARKED ? R.string.assets_collection_saved : R.string.assets_collection_liked);
        root.findViewById(R.id.assetsSheetSearch).setVisibility(View.GONE);
        AssetsBrowserView browser = root.findViewById(R.id.assetsSheetBrowser);
        browser.setProjectsProvider(projects);

        int height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f);
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
        dialog.setContentView(root);
        dialog.setOnShowListener(d -> {
            BottomSheetBehavior<?> behavior = dialog.getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        });
        dialog.show();
        browser.showMode(mode);      // the chip starts the list
        browser.ensureLoaded();
    }
}

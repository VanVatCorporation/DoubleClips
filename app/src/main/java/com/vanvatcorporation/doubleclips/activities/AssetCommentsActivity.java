package com.vanvatcorporation.doubleclips.activities;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.widget.FrameLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.activities.template.CommentsAreaScreen;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.drivekit.CommunityAsset;

import java.util.ArrayList;
import java.util.List;

/**
 * The comments of a community asset. They are the template comments of the DoubleClips API (same list, replies, likes, attachments)
 * under the id "asset-&lt;assetId&gt;", so this is the template comments panel opened for that id.
 */
public class AssetCommentsActivity extends AppCompatActivityImpl {
    private static final String EXTRA_ID = "assetId";
    private static final String EXTRA_TITLE = "assetTitle";
    /** Who posted it: their comments say "Author". */
    private static final String EXTRA_OWNER = "assetOwner";
    private static final String EXTRA_PREFIX = "commentPrefix";

    public static Intent intent(Context context, CommunityAsset asset) {
        return new Intent(context, AssetCommentsActivity.class).putExtra(EXTRA_ID, asset.id).putExtra(EXTRA_TITLE, asset.title).putExtra(EXTRA_OWNER, asset.ownerName);
    }

    /** The comments of a pack: the same panel under the id "pack-&lt;packId&gt;". */
    public static Intent intentForPack(Context context, com.vanvatcorporation.drivekit.CommunityPack pack) {
        return new Intent(context, AssetCommentsActivity.class).putExtra(EXTRA_ID, pack.id).putExtra(EXTRA_TITLE, pack.title).putExtra(EXTRA_PREFIX, "pack-").putExtra(EXTRA_OWNER, pack.ownerName);
    }

    private CommentsAreaScreen comments;

    private final ActivityResultLauncher<Intent> filePicker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null || comments == null) return;
                List<Uri> picked = new ArrayList<>();
                ClipData clip = result.getData().getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
                } else if (result.getData().getData() != null) {
                    picked.add(result.getData().getData());
                }
                comments.addAttachments(picked);
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String id = getIntent().getStringExtra(EXTRA_ID);
        if (id == null || id.isEmpty()) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        comments = (CommentsAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_template_comments, root, false);
        root.addView(comments);

        // The comment panel reads a template; an asset is given to it as a bare one with the asset's comment id.
        final TemplateAreaScreen.TemplateData target = new Gson().fromJson(
                "{\"templateId\":\"" + (getIntent().getStringExtra(EXTRA_PREFIX) == null ? "asset-" : getIntent().getStringExtra(EXTRA_PREFIX)) + id + "\",\"templateTitle\":" + new Gson().toJson(getIntent().getStringExtra(EXTRA_TITLE))
                        + ",\"templateAuthor\":" + new Gson().toJson(getIntent().getStringExtra(EXTRA_OWNER)) + ",\"commentsEnabled\":true}", TemplateAreaScreen.TemplateData.class);

        comments.onPickAttachments = () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*", "audio/*"});
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            filePicker.launch(pick);
        };
        comments.onOpen.add(() -> comments.fetchComments(target));
        comments.onClose.add(this::finish);
        comments.open();
    }
}

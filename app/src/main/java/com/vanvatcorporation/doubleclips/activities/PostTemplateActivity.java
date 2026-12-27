package com.vanvatcorporation.doubleclips.activities;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ViewFlipper;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TemplateGrouping;
import com.vanvatcorporation.doubleclips.TemplatePackager;
import com.vanvatcorporation.doubleclips.TemplateProjectZip;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import android.view.View;
import android.widget.TextView;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.FrameLayout;

public class PostTemplateActivity extends AppCompatActivityImpl {

    private ViewFlipper viewFlipper;
    private ExoPlayer player;
    private PlayerView playerView;
    private ImageView thumbnailImageView;
    private EditText titleEditText;
    private EditText descriptionEditText;
    private android.widget.CheckBox allowCommentsCheckBox;
    private android.widget.CheckBox allowEditCheckBox;
    /** "Edit with my resources": the project itself goes up too, so viewers can open it from the preview. Needs allowEditCheckBox. */
    private android.widget.CheckBox shareProjectCheckBox;
    private TextView shareProjectHint;
    /** The project the template comes from; null = unknown, then it can't be shared. */
    private String projectPath;

    private ImageView uploadPreviewImage;
    private View uploadProgressFill;
    private FrameLayout progressContainer;
    private TextView uploadStatusText;
    private LinearLayout uploadFailedActionContainer;
    private TextView successTemplateIdText;
    private Button btnUploadDone;

    private String ffmpegCommand;
    private int totalClip;
    private ArrayList<String> videoFilePaths;
    private ArrayList<String> previewFilePaths;
    /** The posted names of the resources (parallel to videoFilePaths), the timeline file and what the packager wants the author to know. */
    private ArrayList<String> videoFileNames;
    /** The posted document ({@link TemplateGrouping} puts the groups in), null for an old-style post without a timeline. */
    private String templateTimeline;

    // Grouping (iOS: PostTemplateView.groupSwitch). Nothing is changed in the project: it only goes into what is posted.
    private List<TemplateGrouping.Item> groupItems = new ArrayList<>();
    private ArrayList<String> slotMedia;
    private android.widget.CheckBox groupSameCheckBox;
    private TextView groupHintText, customGroupState;
    private View customGroupButton;
    /** What the author made on the Custom group screen; null = the automatic grouping. */
    private String[] customGroups;
    private ArrayList<String> templateWarnings;
    private String defaultTitle;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.layout_post_template);

        // Retrieve Intent Data
        ffmpegCommand = getIntent().getStringExtra("ffmpegCommand");
        totalClip = getIntent().getIntExtra("totalClip", 0);
        videoFilePaths = getIntent().getStringArrayListExtra("videoFilePaths");
        previewFilePaths = getIntent().getStringArrayListExtra("previewFilePaths");
        videoFileNames = getIntent().getStringArrayListExtra("videoFileNames");
        String templateTimelinePath = getIntent().getStringExtra("templateTimelinePath");
        templateTimeline = templateTimelinePath == null ? null : IOHelper.readFromFile(this, templateTimelinePath);
        if (templateTimeline != null && templateTimeline.isEmpty()) templateTimeline = null;
        slotMedia = getIntent().getStringArrayListExtra("slotMedia");
        if (templateTimeline != null) {
            try {
                groupItems = TemplateGrouping.items(templateTimeline);
            } catch (RuntimeException e) {
                templateTimeline = null;            // not a timeline
            }
        }
        templateWarnings = getIntent().getStringArrayListExtra("templateWarnings");
        defaultTitle = getIntent().getStringExtra("defaultTitle");
        projectPath = getIntent().getStringExtra("projectPath");

        initViews();
        setupPreview();
        setupDetails();
        setupGrouping();
        setupShareProject();

        if (templateWarnings != null && !templateWarnings.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.before_you_post)
                    .setMessage(android.text.TextUtils.join("\n", templateWarnings))
                    .setPositiveButton(R.string.ok, null).show();
        }
    }

    private void initViews() {
        viewFlipper = findViewById(R.id.viewFlipper);
        playerView = findViewById(R.id.playerView);

        ImageButton previewBackButton = findViewById(R.id.previewBackButton);
        Button btnNext = findViewById(R.id.btnNext);

        ImageButton detailsBackButton = findViewById(R.id.detailsBackButton);
        thumbnailImageView = findViewById(R.id.thumbnailImageView);
        titleEditText = findViewById(R.id.titleEditText);
        descriptionEditText = findViewById(R.id.descriptionEditText);
        allowCommentsCheckBox = findViewById(R.id.allowCommentsCheckBox);
        allowEditCheckBox = findViewById(R.id.allowEditCheckBox);
        Button btnUpload = findViewById(R.id.btnUpload);
        Button btnSaveDraft = findViewById(R.id.btnSaveDraft);

        previewBackButton.setOnClickListener(v -> finish());
        btnNext.setOnClickListener(v -> {
            // Move to Details View
            player.pause();
            viewFlipper.setInAnimation(this, R.anim.slide_in_right);
            viewFlipper.setOutAnimation(this, R.anim.slide_out_left);
            viewFlipper.showNext();
        });

        detailsBackButton.setOnClickListener(v -> {
            // Move back to Preview View
            viewFlipper.setInAnimation(this, R.anim.slide_in_left);
            viewFlipper.setOutAnimation(this, R.anim.slide_out_right);
            viewFlipper.showPrevious();
            player.play();
        });

        progressContainer = findViewById(R.id.progressContainer);
        uploadProgressFill = findViewById(R.id.uploadProgressFill);
        uploadPreviewImage = findViewById(R.id.uploadPreviewImage);
        uploadStatusText = findViewById(R.id.uploadStatusText);
        uploadFailedActionContainer = findViewById(R.id.uploadFailedActionContainer);
        successTemplateIdText = findViewById(R.id.successTemplateIdText);
        btnUploadDone = findViewById(R.id.btnUploadDone);

        Button btnUploadBack = findViewById(R.id.btnUploadBack);
        Button btnUploadRetry = findViewById(R.id.btnUploadRetry);

        btnUpload.setOnClickListener(v -> {

            titleEditText.clearFocus();
            descriptionEditText.clearFocus();

            uploadTemplate();
        });
        btnSaveDraft.setOnClickListener(v -> finish());
        btnUploadDone.setOnClickListener(v -> finish());

        btnUploadBack.setOnClickListener(v -> {
            uploadProgressFill.getLayoutParams().width = 0;
            uploadProgressFill.requestLayout();
            viewFlipper.setInAnimation(this, R.anim.slide_in_left);
            viewFlipper.setOutAnimation(this, R.anim.slide_out_right);
            viewFlipper.showPrevious(); // Move back to Detail View
        });

        btnUploadRetry.setOnClickListener(v -> {
            // Reset Progress UI
            uploadProgressFill.getLayoutParams().width = 0;
            uploadProgressFill.requestLayout();
            uploadTemplate();
        });
    }

    private void setupPreview() {
        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.setRepeatMode(ExoPlayer.REPEAT_MODE_ALL);

        if (previewFilePaths != null && !previewFilePaths.isEmpty()) {
            for (String path : previewFilePaths) {
                if (path.endsWith(".mp4")) {
                    MediaItem mediaItem = MediaItem.fromUri(Uri.fromFile(new File(path)));
                    player.setMediaItem(mediaItem);
                    player.prepare();
                    player.play();
                    break;
                }
            }
        }
    }

    private void setupDetails() {
        if (defaultTitle != null) {
            // Display the placeholder first.
            // titleEditText.setText(defaultTitle);
            // descriptionEditText.setText(defaultTitle); // Use as default description as
            // well
        }

        if (previewFilePaths != null && !previewFilePaths.isEmpty()) {
            for (String path : previewFilePaths) {
                if (path.endsWith(".png")) {
                    Uri imgUri = Uri.fromFile(new File(path));
                    thumbnailImageView.setImageURI(imgUri);
                    uploadPreviewImage.setImageURI(imgUri);
                    break;
                }
            }
        }
    }

    /** The child of "Let viewers edit this template": greyed out and off without it. Off by default, because it shares the author's media. */
    private void setupShareProject() {
        shareProjectCheckBox = findViewById(R.id.shareProjectCheckBox);
        shareProjectHint = findViewById(R.id.shareProjectHint);
        if (projectPath == null) {
            findViewById(R.id.shareProjectSection).setVisibility(View.GONE);
            return;
        }
        allowEditCheckBox.setOnCheckedChangeListener((b, on) -> refreshShareProject());
        refreshShareProject();
        new Thread(() -> {
            try {
                TemplateProjectZip.Contents contents = collectProject();
                String size = android.text.format.Formatter.formatShortFileSize(this, contents.bytes);
                String text = getString(R.string.edit_with_resources_hint_size, size)
                        + (contents.missing.isEmpty() ? "" : " " + getString(R.string.edit_with_resources_missing, android.text.TextUtils.join(", ", contents.missing)));
                runOnUiThread(() -> shareProjectHint.setText(text));
            } catch (java.io.IOException | RuntimeException e) {
                // the hint stays without a size; the upload reports the real problem
            }
        }, "template-project-size").start();
    }

    private void refreshShareProject() {
        boolean on = allowEditCheckBox.isChecked();
        if (!on) shareProjectCheckBox.setChecked(false);
        shareProjectCheckBox.setEnabled(on);
        shareProjectCheckBox.setAlpha(on ? 1f : 0.4f);
        shareProjectHint.setAlpha(on ? 1f : 0.4f);
    }

    private TemplateProjectZip.Contents collectProject() throws java.io.IOException {
        return TemplateProjectZip.collect(projectPath, IOHelper.readFromFile(this,
                IOHelper.CombinePath(projectPath, com.vanvatcorporation.doubleclips.constants.Constants.DEFAULT_TIMELINE_FILENAME)));
    }

    private void showUploadFailed(String message) {
        uploadStatusText.setText(message);
        uploadFailedActionContainer.setVisibility(View.VISIBLE);
        uploadProgressFill.setBackgroundColor(getColor(R.color.red));
    }

    private void showUploadProgress(int percent) {
        uploadProgressFill.getLayoutParams().width = (int) (progressContainer.getWidth() * (percent / 100f));
        uploadProgressFill.requestLayout();
    }

    private void setupGrouping() {
        groupSameCheckBox = findViewById(R.id.groupSameCheckBox);
        groupHintText = findViewById(R.id.groupHintText);
        customGroupState = findViewById(R.id.customGroupState);
        customGroupButton = findViewById(R.id.customGroupButton);
        groupSameCheckBox.setOnCheckedChangeListener((b, on) -> refreshGrouping());
        customGroupButton.setOnClickListener(v -> new TemplateCustomGroupDialog(this, groupItems, slotMedia, customGroups, groups -> {
            customGroups = groups;
            refreshGrouping();
        }).show());
        if (templateTimeline == null) findViewById(R.id.groupSection).setVisibility(View.GONE);
        else refreshGrouping();
    }

    /** What is posted: no groups with the switch off, else the author's, else the automatic ones. */
    private TemplateGrouping.Result grouping() {
        String[] labels = groupItems.size() < 2 || !groupSameCheckBox.isChecked() ? new String[groupItems.size()]
                : customGroups != null ? customGroups : TemplateGrouping.automatic(groupItems);
        return TemplateGrouping.apply(templateTimeline, labels);
    }

    private void refreshGrouping() {
        int total = groupItems.size();
        boolean canGroup = total > 1;
        if (!canGroup && groupSameCheckBox.isChecked()) {
            groupSameCheckBox.setChecked(false);    // comes back here
            return;
        }
        TemplateGrouping.Result result = grouping();
        boolean on = canGroup && groupSameCheckBox.isChecked();
        groupSameCheckBox.setEnabled(canGroup);
        customGroupButton.setEnabled(on);
        customGroupButton.setAlpha(on ? 1f : 0.4f);
        groupHintText.setText(!canGroup ? getString(R.string.group_only_one)
                : !on ? getString(R.string.group_off, total)
                : result.groupCount == 0 ? getString(R.string.group_none)
                : getResources().getQuantityString(R.plurals.group_some, result.slotCount, result.slotCount, total));
        customGroupState.setText(customGroups == null ? getString(R.string.custom_group_automatic)
                : getResources().getQuantityString(R.plurals.custom_group_edited, result.groupCount, result.groupCount));
    }

    private void uploadTemplate() {
        if (AuthRepository.getInstance(this).getCurrentUser() == null) {
            new AlertDialog.Builder(this).setTitle(R.string.login_required).setMessage(R.string.please_login_to_post_template).create().show();

            return;
        }

        // The resources go up under their posted (server-safe) names; an old-style post has no names: the file's own.
        List<TemplatePackager.PostFile> videoFiles = new ArrayList<>();
        if (videoFilePaths != null) {
            for (int i = 0; i < videoFilePaths.size(); i++) {
                File file = new File(videoFilePaths.get(i));
                String name = videoFileNames != null && i < videoFileNames.size() ? videoFileNames.get(i) : file.getName();
                videoFiles.add(new TemplatePackager.PostFile(file, name));
            }
        }

        List<TemplatePackager.PostFile> previewFiles = new ArrayList<>();
        if (previewFilePaths != null) {
            for (String path : previewFilePaths) {
                File file = new File(path);
                previewFiles.add(new TemplatePackager.PostFile(file, file.getName()));
            }
        }

        String templateTitle = titleEditText.getText().toString();
        String templateDesc = descriptionEditText.getText().toString();

        if (templateTitle.isEmpty()) {
            templateTitle = defaultTitle;
        }
        if (templateDesc.isEmpty()) {
            templateDesc = defaultTitle;
        }

        Map<String, String> field = new HashMap<>();
        field.put("accountUsername", AuthRepository.getInstance(this).getCurrentUser().getUsername());
        field.put("accountPassword", "********");
        field.put("templateTitle", templateTitle);
        field.put("templateDescription", templateDesc);
        // Either can be absent (never both): the timeline is the template for apps that read it, the FFmpeg command for the
        // ones that only know that.
        if (ffmpegCommand != null && !ffmpegCommand.isEmpty()) field.put("ffmpegCommand", ffmpegCommand);
        if (templateTimeline != null) field.put("templateTimelineJson", grouping().timelineJson);
        field.put("templateTotalClips", String.valueOf(totalClip));
        field.put("commentsEnabled", allowCommentsCheckBox == null || allowCommentsCheckBox.isChecked() ? "true" : "false");
        boolean editable = allowEditCheckBox == null || allowEditCheckBox.isChecked();
        field.put("editable", editable ? "true" : "false");
        boolean shareProject = editable && projectPath != null && shareProjectCheckBox.isChecked();
        field.put("editWithResources", shareProject ? "true" : "false");

        // Only advance if we are coming from the Details screen (Index 1)
        if (viewFlipper.getDisplayedChild() == 1) {
            viewFlipper.setInAnimation(this, R.anim.slide_in_right);
            viewFlipper.setOutAnimation(this, R.anim.slide_out_left);
            viewFlipper.showNext();
        }
        
        uploadFailedActionContainer.setVisibility(View.GONE);
        uploadProgressFill.setBackgroundColor(getColor(R.color.ios_blue));

        if (!shareProject) {
            sendTemplate(field, videoFiles, previewFiles, null);
            return;
        }
        // The project is packed first (off the UI thread: it can be big), then it goes up with the rest.
        final String projectTitle = templateTitle;
        uploadStatusText.setText(R.string.packing_project);
        new Thread(() -> {
            File zip = new File(getCacheDir(), "template-project-" + System.currentTimeMillis() + ".zip");
            try {
                TemplateProjectZip.Contents contents = collectProject();
                if (getCacheDir().getUsableSpace() < contents.bytes + 50_000_000L) throw new java.io.IOException(getString(R.string.packing_no_space));
                int[] shown = {-1};
                TemplateProjectZip.write(contents, projectTitle, zip, fraction -> {
                    int percent = (int) (fraction * 100);
                    if (percent != shown[0]) {
                        shown[0] = percent;
                        runOnUiThread(() -> showUploadProgress(percent));
                    }
                    return !isDestroyed();
                });
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        zip.delete();
                        return;
                    }
                    showUploadProgress(0);
                    sendTemplate(field, videoFiles, previewFiles, zip);
                });
            } catch (java.io.IOException | RuntimeException e) {
                zip.delete();
                runOnUiThread(() -> showUploadFailed(getString(R.string.packing_failed, String.valueOf(e.getMessage()))));
            }
        }, "template-project-zip").start();
    }

    /** @param projectZip the packed project (deleted when the upload is over), or null */
    private void sendTemplate(Map<String, String> field, List<TemplatePackager.PostFile> videoFiles,
                              List<TemplatePackager.PostFile> previewFiles, File projectZip) {
        uploadStatusText.setText(R.string.uploading_template);

        ExportActivity.uploadTemplatePackage(
                this,
                "https://app.vanvatcorp.com/doubleclips/api/post-template",
                field,
                videoFiles,
                previewFiles,
                projectZip,
                new ExportActivity.UploadCallback() {
                    @Override
                    public void onProgress(int progress) {
                        runOnUiThread(() -> {
                            showUploadProgress(progress);

                            uploadStatusText.setText(I18n.f("Uploading... %d%%", progress));
                        });
                    }

                    @Override
                    public void onResult(boolean success, String result) {
                        if (projectZip != null) projectZip.delete();
                        runOnUiThread(() -> {
                            if (success) {
                                try {
                                    JSONObject json = new JSONObject(result);
                                    String templateId = json.optString("templateId", "");

                                    viewFlipper.showNext(); // Move to Step 4
                                    successTemplateIdText.setText(I18n.f("Template ID: %s", templateId));
                                } catch (Exception e) {
                                    uploadStatusText.setText(R.string.uploaded_successfully_but_couldn_t);
                                }
                            } else {
                                showUploadFailed(I18n.f("Failed to upload: %s", result));
                            }
                        });
                    }
                });
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) {
            player.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}

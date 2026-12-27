package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.TypedArray;
import android.text.format.Formatter;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.vanvatcorporation.doubleclips.FFmpegEdit;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.helper.AlgorithmHelper;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.helper.IOImageHelper;
import com.vanvatcorporation.doubleclips.helper.ImageHelper;
import com.vanvatcorporation.doubleclips.helper.MimeHelper;
import com.vanvatcorporation.doubleclips.StyleSearch;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.Serializable;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;

public class ProjectFilesEditSpecificAreaScreen extends BaseEditSpecificAreaScreen {
    public EditingActivity activityInstance;
    public MainAreaScreen.ProjectData properties;

    public List<ProjectFilesData> projectFilesList;
    public RecyclerView projectFilesRecyclerView;
    public ProjectFilesAdapter projectFilesAdapter;
    public SwipeRefreshLayout projectFilesSwipeRefreshLayout;


    public EditText hexColorField;

    /** Every file of the project's Clips folder; {@link #projectFilesList} is what the open filter shows of them. */
    private final List<ProjectFilesData> allFiles = new ArrayList<>();
    private enum Filter { ALL("All"), VIDEO("Video"), IMAGE("Image"), AUDIO("Audio"), UNUSED("Unused");
        final String title;
        Filter(String title) { this.title = title; }
    }
    private Filter filter = Filter.ALL;
    /** The folder (inside Clips) the panel shows, "" for Clips itself. A file's {@code fileTitle} is its path inside Clips ("Intro/a.mp4"). */
    public String currentFolder = "";
    private TextView pathBar;
    /** What the search field holds; while it holds something, every folder is looked through. */
    private String query = "";
    private EditText searchField;
    private final List<TextView> filterChips = new ArrayList<>();



    public ProjectFilesEditSpecificAreaScreen(Context context) {
        super(context);
    }

    public ProjectFilesEditSpecificAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ProjectFilesEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public ProjectFilesEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void init()
    {
        super.init();

        hexColorField = findViewById(R.id.hexColorField);

        projectFilesRecyclerView = findViewById(R.id.projectFilesRecyclerView);
        projectFilesSwipeRefreshLayout = findViewById(R.id.projectFilesSwipeRefreshLayout);


        GridLayoutManager layoutManager = new GridLayoutManager(getContext(), 3);
        projectFilesRecyclerView.setLayoutManager(layoutManager);


        projectFilesList = new ArrayList<>();
        projectFilesAdapter = new ProjectFilesAdapter(getContext(), projectFilesList);
        projectFilesRecyclerView.setAdapter(projectFilesAdapter);

        projectFilesSwipeRefreshLayout.setOnRefreshListener(this::reloadingProject);

        searchField = findViewById(R.id.projectFilesSearchField);
        searchField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable s) { query = s.toString().trim(); applyFilter(); }
        });
        findViewById(R.id.projectFilesSearchButton).setOnClickListener(v -> showSearch(searchField.getVisibility() != VISIBLE));

        buildFilterChips();
        pathBar = findViewById(R.id.projectFilesPathBar);
        pathBar.setOnClickListener(v -> {
            if (!currentFolder.isEmpty()) { currentFolder = parentOf(currentFolder); applyFilter(); }
        });
        findViewById(R.id.newFolderButton).setOnClickListener(v -> askNewFolder());
        findViewById(R.id.importFilesButton).setOnClickListener(v -> {
            if (activityInstance != null) activityInstance.importFilesToProject();
        });
        findViewById(R.id.importFolderButton).setOnClickListener(v -> {
            if (activityInstance != null) activityInstance.importFolderToProject();
        });
        findViewById(R.id.browseAssetsButton).setOnClickListener(v -> {
            if (activityInstance != null) activityInstance.openAssetsSheet();
        });
        findViewById(R.id.deleteUnusedButton).setOnClickListener(v -> confirmDeleteUnused());

        findViewById(R.id.createButton).setOnClickListener(v -> {
            FFmpegEdit.generateSolidColorImage(getContext(), IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY), hexColorField.getText().toString());
            postDelayed(this::reloadingProject, 1500); // the image is made by FFmpeg in the background: show it once it is there
        });

        onClose.add(() -> {
            hexColorField.clearFocus();
            showSearch(false);
        });
        onOpen.add(() -> {
            projectFilesSwipeRefreshLayout.setRefreshing(true);
            reloadingProject();
        });

        animationScreen = AnimationScreen.ToBottom;
    }
    // ---- layout: the panel pushes the preview up instead of covering it ----------------------------

    /** The preview zone that shrinks while the panel is open, and the editing zone the panel sits on (set by the editor). */
    public android.view.View previewHost, editingZoneView;
    private android.animation.ValueAnimator slide;
    private boolean panelOpen;

    public boolean isPanelOpen() { return panelOpen; }

    /** Panel height: up to 270dp, but always leaves 200dp of preview above it. */
    private int panelHeight() {
        float d = getResources().getDisplayMetrics().density;
        android.view.View root = previewHost != null ? (android.view.View) previewHost.getParent() : null;
        int rootH = root != null && root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        int editingH = editingZoneView != null && editingZoneView.getHeight() > 0 ? editingZoneView.getHeight() : (int) (300 * d);
        int h = rootH - editingH - (int) (200 * d);
        return Math.min((int) (270 * d), Math.max((int) (170 * d), h));
    }

    private void slideTo(boolean open) {
        if (previewHost == null) { // not hosted by the editor: old behaviour
            if (open) super.open(); else super.close();
            return;
        }
        if (slide != null) slide.cancel();
        final int h = panelHeight();
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && lp.height != h) { lp.height = h; setLayoutParams(lp); }
        final android.widget.RelativeLayout.LayoutParams hostLp = (android.widget.RelativeLayout.LayoutParams) previewHost.getLayoutParams();
        final float from = open ? (getVisibility() == VISIBLE ? 1f - getTranslationY() / Math.max(h, 1) : 0f)
                                : (hostLp.bottomMargin / (float) Math.max(h, 1));
        final float to = open ? 1f : 0f;
        if (open) { setVisibility(VISIBLE); if (getTranslationY() == 0f && from == 0f) setTranslationY(h); }
        slide = android.animation.ValueAnimator.ofFloat(from, to);
        slide.setDuration(280);
        slide.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        slide.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            setTranslationY((1f - f) * h);
            hostLp.bottomMargin = Math.round(f * h);
            previewHost.setLayoutParams(hostLp);
        });
        slide.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator animation) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (cancelled) return;
                if (!open) { setVisibility(GONE); setTranslationY(0f); hostLp.bottomMargin = 0; previewHost.setLayoutParams(hostLp); }
            }
        });
        slide.start();
    }

    @Override
    public void open() {
        if (panelOpen && previewHost != null) return;
        panelOpen = true;
        slideTo(true);
        for (Runnable run : onOpen) run.run();
    }

    @Override
    public void close() {
        if (!panelOpen && previewHost != null) return;
        panelOpen = false;
        slideTo(false);
        for (Runnable run : onClose) run.run();
    }

    public void reloadingProject()
    {
        allFiles.clear();
        allFolders.clear();
        projectFilesList.clear();
        projectFilesAdapter.notifyDataSetChanged();

        fetchClipsFolder();
    }

    // ---- folders ---------------------------------------------------------------------------------

    /** Every folder under Clips, as a path inside Clips ("Intro", "Intro/B-roll"). */
    private final List<String> allFolders = new ArrayList<>();

    public static String parentOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    public static String leafOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    public static String join(String folder, String name) {
        return folder == null || folder.isEmpty() ? name : folder + "/" + name;
    }

    /** A name that is safe as a single path piece (no separators, no dots-only, no reserved characters). */
    public static boolean isSafeName(String name) {
        if (name == null) return false;
        String n = name.trim();
        return !n.isEmpty() && !n.equals(".") && !n.equals("..") && !n.matches(".*[/\\\\:*?\"<>|].*");
    }

    private File folderDir(String folder) {
        return new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY), folder);
    }

    private void askNewFolder() {
        if (properties == null) return;
        final EditText input = new EditText(getContext());
        input.setHint(R.string.folder_name);
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.new_folder)
                .setView(input)
                .setPositiveButton(R.string.create, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!isSafeName(name)) { LoggingManager.LogToToast(getContext(), getContext().getString(R.string.folder_name_invalid)); return; }
                    File dir = folderDir(join(currentFolder, name));
                    if (dir.exists()) { LoggingManager.LogToToast(getContext(), getContext().getString(R.string.folder_exists)); return; }
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    reloadingProject();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmDeleteFolder(final ProjectFilesData folder) {
        int files = 0;
        for (ProjectFilesData f : allFiles) if (f.fileTitle.startsWith(folder.fileTitle + "/")) files++;
        Map<String, Integer> usage = activityInstance != null ? activityInstance.projectFileUsage() : new java.util.HashMap<>();
        int clips = 0;
        for (ProjectFilesData f : allFiles) {
            Integer n = usage.get(f.fileTitle);
            if (f.fileTitle.startsWith(folder.fileTitle + "/") && n != null) clips += n;
        }
        final int fileCount = files;
        new AlertDialog.Builder(getContext())
                .setTitle(getContext().getString(R.string.delete_folder_title, leafOf(folder.fileTitle)))
                .setMessage(getContext().getResources().getQuantityString(R.plurals.folder_holds_files, fileCount, fileCount)
                        + (clips > 0 ? "\n\n" + getContext().getResources().getQuantityString(R.plurals.folder_clips_removed, clips, clips) : ""))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    for (ProjectFilesData f : new ArrayList<>(allFiles)) {
                        if (f.fileTitle.startsWith(folder.fileTitle + "/")) {
                            activityInstance.deleteAllClipWithName(f.fileTitle);
                            deleteFileFromProject(f.fileTitle);
                        }
                    }
                    deleteTree(folderDir(folder.fileTitle));
                    deleteTree(new File(com.vanvatcorporation.doubleclips.PreviewMedia.directory(properties.getProjectPath()), folder.fileTitle));   // the mirrored folder
                    reloadingProject();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Where the file really is (for a pointer, the original), how big it is and how many clips use it. */
    private void showFileDetails(final ProjectFilesData file) {
        com.vanvatcorporation.doubleclips.MediaLinks links = com.vanvatcorporation.doubleclips.MediaLinks.of(properties.getProjectPath());
        boolean pointer = links.isLink(file.fileTitle) && !new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, file.fileTitle)).exists();
        File source = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), file.fileTitle);
        StringBuilder text = new StringBuilder();
        text.append(getContext().getString(R.string.media_detail_name, file.fileTitle)).append('\n');
        text.append(getContext().getString(pointer ? R.string.media_detail_pointer : R.string.media_detail_in_project)).append('\n');
        text.append(getContext().getString(R.string.media_detail_location, source.getAbsolutePath())).append('\n');
        text.append(getContext().getString(R.string.media_detail_size, android.text.format.Formatter.formatShortFileSize(getContext(), source.isFile() ? source.length() : file.bytes))).append('\n');
        text.append(getContext().getString(R.string.media_detail_used, file.usedBy));
        if (!source.isFile()) text.append("\n\n").append(getContext().getString(R.string.media_file_missing));
        new AlertDialog.Builder(getContext()).setTitle(R.string.media_details).setMessage(text.toString())
                .setPositiveButton(android.R.string.ok, null).show();
    }

    /** "Move to folder": a list of every folder (and Clips itself) to move the file into. */
    private void pickMoveTarget(final ProjectFilesData file) {
        final List<String> targets = new ArrayList<>();
        targets.add("");
        targets.addAll(allFolders);
        String[] labels = new String[targets.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = targets.get(i).isEmpty() ? getContext().getString(R.string.clips_root) : targets.get(i);
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.move_to_folder)
                .setItems(labels, (d, which) -> {
                    String target = targets.get(which);
                    if (target.equals(parentOf(file.fileTitle))) return;
                    String newName = join(target, leafOf(file.fileTitle));
                    if (new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, newName)).exists()) {
                        LoggingManager.LogToToast(getContext(), getContext().getString(R.string.file_exists_there));
                        return;
                    }
                    if (activityInstance.moveProjectFile(file.fileTitle, newName)) {
                        LoggingManager.LogToToast(getContext(), getContext().getString(R.string.moved_to, labels[which]));
                        reloadingProject();
                    }
                })
                .show();
    }

    private void showSearch(boolean on) {
        // The panel sits above the timeline, just clear of the keyboard: let the keyboard cover the timeline instead of squeezing the panel.
        if (activityInstance != null) activityInstance.getWindow().setSoftInputMode(on
                ? android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING : android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        searchField.setVisibility(on ? VISIBLE : GONE);
        findViewById(R.id.projectFilesTitle).setVisibility(on ? GONE : VISIBLE);
        android.view.inputmethod.InputMethodManager keyboard = (android.view.inputmethod.InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (on) {
            searchField.requestFocus();
            keyboard.showSoftInput(searchField, 0);
        } else {
            keyboard.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
            searchField.clearFocus();
            if (searchField.length() > 0) searchField.setText("");
        }
    }

    // ---- filters ---------------------------------------------------------------------------------

    private void buildFilterChips() {
        LinearLayout row = findViewById(R.id.projectFilesFilterRow);
        for (final Filter f : Filter.values()) {
            TextView chip = new TextView(getContext());
            chip.setText(I18n.t(f.title));
            chip.setTextSize(14f);
            chip.setGravity(Gravity.CENTER);
            float d = getResources().getDisplayMetrics().density;
            chip.setPadding(Math.round(12 * d), Math.round(8 * d), Math.round(12 * d), Math.round(8 * d));
            chip.setOnClickListener(v -> {
                filter = f;
                applyFilter();
            });
            filterChips.add(chip);
            row.addView(chip);
        }
        styleFilterChips();
    }

    private void styleFilterChips() {
        TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
        int secondary = a.getColor(0, 0xFF888888);
        a.recycle();
        for (int i = 0; i < filterChips.size(); i++) {
            boolean selected = Filter.values()[i] == filter;
            filterChips.get(i).setTextColor(selected ? getContext().getColor(R.color.ios_blue) : secondary);
            filterChips.get(i).setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private void appendCrumb(android.text.SpannableStringBuilder out, String text, final String folder) {
        int start = out.length();
        out.append(text);
        if (folder.equals(currentFolder)) {
            out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length(), 0);
            return;
        }
        out.setSpan(new android.text.style.ClickableSpan() {
            @Override public void onClick(@NonNull View widget) { currentFolder = folder; applyFilter(); }
            @Override public void updateDrawState(@NonNull android.text.TextPaint ds) { ds.setUnderlineText(false); }
        }, start, out.length(), 0);
    }

    /** What each file is used by (clips on the timeline), then the list the open filter shows. */
    private void applyFilter() {
        Map<String, Integer> usage = activityInstance != null ? activityInstance.projectFileUsage() : new java.util.HashMap<>();
        projectFilesList.clear();
        if (filter == Filter.ALL) {
            for (String folder : allFolders) {
                if (query.isEmpty() ? !parentOf(folder).equals(currentFolder) : !StyleSearch.matches(query, leafOf(folder))) continue;
                int count = 0;
                for (ProjectFilesData f : allFiles) if (f.fileTitle.startsWith(folder + "/")) count++;
                ProjectFilesData card = new ProjectFilesData(folderDir(folder).getPath(), folder,
                        ImageHelper.createBitmapFromDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.baseline_folder_24, null)));
                card.isFolder = true;
                card.usedBy = count;
                projectFilesList.add(card);
            }
        }
        if (pathBar != null) {
            pathBar.setVisibility(currentFolder.isEmpty() || !query.isEmpty() ? GONE : VISIBLE);
            // "‹  Clips / A / B": each part takes you to that folder; the arrow (or the rest of the bar) goes one level up
            android.text.SpannableStringBuilder crumbs = new android.text.SpannableStringBuilder("‹  ");
            appendCrumb(crumbs, "Clips", "");
            String walked = "";
            for (String part : currentFolder.split("/")) {
                if (part.isEmpty()) continue;
                walked = walked.isEmpty() ? part : walked + "/" + part;
                crumbs.append(" / ");
                appendCrumb(crumbs, part, walked);
            }
            pathBar.setText(crumbs);
            pathBar.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            pathBar.setHighlightColor(android.graphics.Color.TRANSPARENT);
        }
        for (ProjectFilesData file : allFiles) {
            Integer n = usage.get(file.fileTitle);
            file.usedBy = n == null ? 0 : n;
            boolean show;
            if (query.isEmpty() ? filter != Filter.UNUSED && !parentOf(file.fileTitle).equals(currentFolder) : !StyleSearch.matches(query, file.fileTitle)) continue;
            switch (filter) {
                case VIDEO: show = file.kind == ProjectFilesData.Kind.VIDEO; break;
                case IMAGE: show = file.kind == ProjectFilesData.Kind.IMAGE; break;
                case AUDIO: show = file.kind == ProjectFilesData.Kind.AUDIO; break;
                case UNUSED: show = file.usedBy == 0; break;
                default: show = true; break;
            }
            if (show) projectFilesList.add(file);
        }
        projectFilesAdapter.notifyDataSetChanged();
        styleFilterChips();
    }

    // ---- delete unused ---------------------------------------------------------------------------

    /** Files no clip uses (and nothing else in the timeline mentions): what "Delete unused files" removes. */
    private List<ProjectFilesData> unusedFiles() {
        List<ProjectFilesData> unused = new ArrayList<>();
        if (activityInstance == null) return unused;
        Map<String, Integer> usage = activityInstance.projectFileUsage();
        List<String> candidates = new ArrayList<>();
        for (ProjectFilesData file : allFiles) {
            if (usage.get(file.fileTitle) == null) candidates.add(file.fileTitle);
        }
        java.util.Set<String> mentioned = activityInstance.projectFilesMentionedInTimeline(candidates);
        for (ProjectFilesData file : allFiles) {
            if (candidates.contains(file.fileTitle) && !mentioned.contains(file.fileTitle)) unused.add(file);
        }
        return unused;
    }

    private void confirmDeleteUnused() {
        final List<ProjectFilesData> unused = unusedFiles();
        if (unused.isEmpty()) {
            LoggingManager.LogToToast(getContext(), getContext().getString(R.string.every_file_is_used_by_a_clip));
            return;
        }
        long bytes = 0;
        for (ProjectFilesData file : unused) bytes += file.bytes;
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.delete_unused_files_2)
                .setMessage(unused.size() == 1
                        ? I18n.f("1 file is not used by any clip. Deleting it frees %s and can't be undone.", Formatter.formatShortFileSize(getContext(), bytes))
                        : I18n.f("%d files are not used by any clip. Deleting them frees %s and can't be undone.", unused.size(), Formatter.formatShortFileSize(getContext(), bytes)))
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    for (ProjectFilesData file : unused) deleteFileFromProject(file.fileTitle);
                    reloadingProject();
                    LoggingManager.LogToToast(getContext(), I18n.f("Freed %s", Formatter.formatShortFileSize(getContext(), unusedBytes(unused))));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static long unusedBytes(List<ProjectFilesData> files) {
        long total = 0;
        for (ProjectFilesData file : files) total += file.bytes;
        return total;
    }

    /** The file and its preview copy. */
    private void deleteFileFromProject(String fileName) {
        // Media that is only a pointer: forget the pointer, the user's original file is never touched.
        com.vanvatcorporation.doubleclips.MediaLinks links = com.vanvatcorporation.doubleclips.MediaLinks.of(properties.getProjectPath());
        if (links.isLink(fileName) && !new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, fileName)).exists()) {
            links.remove(fileName);
            com.vanvatcorporation.doubleclips.PreviewMedia.deleteFilesOf(properties.getProjectPath(), fileName);
            return;
        }
        IOHelper.deleteFile(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, fileName));
        com.vanvatcorporation.doubleclips.PreviewMedia.deleteFilesOf(properties.getProjectPath(), fileName);
    }

    public void fetchClipsFolder()
    {
        if(properties == null) {
            projectFilesSwipeRefreshLayout.setRefreshing(false);
            return;
        }

        File file = new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY));
        com.vanvatcorporation.doubleclips.MediaLinks mediaLinks = com.vanvatcorporation.doubleclips.MediaLinks.of(properties.getProjectPath());
        if (file.isDirectory() || !mediaLinks.links().isEmpty()) {
            List<String> names = new ArrayList<>();
            if (file.isDirectory()) collect(file, "", names);
            // Media imported as a pointer is listed next to the copies (a real file of the same name wins).
            for (com.vanvatcorporation.doubleclips.MediaLinks.Link link : mediaLinks.links()) {
                if (names.contains(link.name)) continue;
                names.add(link.name);
                for (int slash = link.name.indexOf('/'); slash > 0; slash = link.name.indexOf('/', slash + 1)) allFolders.add(link.name.substring(0, slash));
            }
            if (!currentFolder.isEmpty() && !allFolders.contains(currentFolder)) currentFolder = ""; // it was deleted
            for (String child : names) {

                String childPath = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), child).getPath();
                boolean mediaLost = com.vanvatcorporation.doubleclips.MediaLinks.isLost(properties.getProjectPath(), child);

                Bitmap previewBitmap;

                MimeHelper.MimeType mimeType = MimeHelper.getMimeTypeFromPath(childPath);
                ProjectFilesData.Kind kind = mimeType.isVideo() ? ProjectFilesData.Kind.VIDEO
                        : mimeType.isImage() ? ProjectFilesData.Kind.IMAGE
                        : mimeType.isAudio() ? ProjectFilesData.Kind.AUDIO : ProjectFilesData.Kind.OTHER;


                if (mediaLost) {
                    // The pointer's file is gone or changed: question mark, "Media not found" on the tile.
                    previewBitmap = ImageHelper.createBitmapFromDrawable( ResourcesCompat.getDrawable(getResources(), R.drawable.baseline_question_mark_24, null));
                }
                else if (mimeType.isAudio()) {
                    previewBitmap = ImageHelper.createBitmapFromDrawable( ResourcesCompat.getDrawable(getResources(), R.drawable.baseline_audio_file_24, null));
                }
                else if (mimeType.isImage()) {
                    previewBitmap = IOImageHelper.LoadFileAsPNGImage(getContext(), childPath, Constants.SAMPLE_SIZE_PREVIEW_CLIP);
                }
                else if (mimeType.isVideo()) {
                    try {
                        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                        retriever.setDataSource(childPath);
                        int originalWidth = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)));
                        int originalHeight = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)));

                        int desiredWidth = originalWidth / Constants.SAMPLE_SIZE_PREVIEW_CLIP;
                        int desiredHeight = originalHeight / Constants.SAMPLE_SIZE_PREVIEW_CLIP;
                        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            previewBitmap = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, desiredWidth, desiredHeight);
                        }
                        else {
                            previewBitmap = Bitmap.createScaledBitmap(
                                    Objects.requireNonNull(retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)),
                                    desiredWidth, desiredHeight, true);

                        }

                        retriever.release();
                        retriever.close();
                    } catch (Exception e) {
                        LoggingManager.LogExceptionToNoteOverlay(getContext(), e);
                        previewBitmap = null;
                    }
                }
                else {
                    previewBitmap = ImageHelper.createBitmapFromDrawable( ResourcesCompat.getDrawable(getResources(), R.drawable.baseline_question_mark_24, null));
                }; // if effect or unknown






                ProjectFilesData entry = new ProjectFilesData(childPath, child, previewBitmap);
                entry.bytes = new File(childPath).length();
                entry.kind = kind;
                entry.lost = mediaLost;
                allFiles.add(entry);
            }
        }

        applyFilter();
        projectFilesSwipeRefreshLayout.setRefreshing(false);
    }








    /** Files of Clips and everything below it as paths inside Clips; folders go to {@link #allFolders}. */
    private void collect(File dir, String prefix, List<String> files) {
        String[] kids = dir.list();
        if (kids == null) return;
        java.util.Arrays.sort(kids, String.CASE_INSENSITIVE_ORDER);
        for (String kid : kids) {
            File f = new File(dir, kid);
            String rel = join(prefix, kid);
            if (f.isDirectory()) { allFolders.add(rel); collect(f, rel, files); }
            else files.add(rel);
        }
    }

    public static class ProjectFilesData implements Serializable {
        public boolean isFolder;

        public enum Kind { VIDEO, IMAGE, AUDIO, OTHER }

        public String filePath;
        public String fileTitle;
        public Bitmap filePreview;
        /** Size on disk, what kind of media it is, and how many clips use it (set when the list is filtered). */
        public long bytes;
        public Kind kind = Kind.OTHER;
        public int usedBy;
        /** Media that is a pointer to a file that is gone or changed. */
        public boolean lost;

        public ProjectFilesData(String filePath, String fileTitle, Bitmap filePreview) {
            this.filePath = filePath;
            this.fileTitle = fileTitle;
            this.filePreview = filePreview;
        }


        public String getFilePath() {
            return filePath;
        }
        public String getFileTitle() {
            return fileTitle;
        }
        public Bitmap getFilePreview() {
            return filePreview;
        }


        public void setFileTitle(String fileTitle) {
            this.fileTitle = fileTitle;
        }
        public void setFilePreview(Bitmap filePreview) {
            this.filePreview = filePreview;
        }

    }
    public class ProjectFilesAdapter extends RecyclerView.Adapter<ProjectFilesViewHolder>
    {

        private List<ProjectFilesData> projectFilesList;
        private Context context;

        // Constructor
        public ProjectFilesAdapter(Context context, List<ProjectFilesData> projectFilesList) {
            this.context = context;
            this.projectFilesList = projectFilesList;
        }
        @Override
        public ProjectFilesViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(context).inflate(R.layout.cpn_project_files_element, parent, false);
            return new ProjectFilesViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ProjectFilesViewHolder holder, int position) {

            ProjectFilesData projectItem = projectFilesList.get(position);

            holder.projectFilesTitle.setText(leafOf(projectItem.getFileTitle()));
            if (projectItem.isFolder)
                holder.projectFilesDetail.setText(context.getResources().getQuantityString(R.plurals.folder_files, projectItem.usedBy, projectItem.usedBy));
            else
                holder.projectFilesDetail.setText(projectItem.lost ? context.getString(R.string.media_not_found)
                        : (projectItem.usedBy > 0 ? "×" + projectItem.usedBy : I18n.t("Unused")) + " · "
                        + Formatter.formatShortFileSize(context, projectItem.bytes));

            Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    Bitmap thumbnailBitmap = projectItem.getFilePreview();

                    if(thumbnailBitmap != null) {
                        holder.wholeView.post(() -> {
                            holder.projectFilesPreview.setImageBitmap(thumbnailBitmap);
                            int targetWidth = holder.wholeView.getWidth();

                            int imageWidth = thumbnailBitmap.getWidth();
                            int imageHeight = thumbnailBitmap.getHeight();

                            int[] res = AlgorithmHelper.scaleByWidth(targetWidth, imageWidth, imageHeight);

                            ViewGroup.LayoutParams imageDimension = holder.projectFilesPreview.getLayoutParams();
                            imageDimension.width = res[0];
                            imageDimension.height = res[1];
                            // A tall picture would push the file's name out of the panel (centerCrop fills the box).
                            imageDimension.height = Math.min(imageDimension.height, Math.round(100 * context.getResources().getDisplayMetrics().density));
                            holder.projectFilesPreview.setLayoutParams(imageDimension);
                        });
                    }
                } catch (Exception e) {
                    LoggingManager.LogExceptionToNoteOverlay(context, e);
                }
            });

            holder.projectFilesTitle.setOnClickListener(v -> {
                holder.wholeView.performClick();
            });

            holder.wholeView.setOnClickListener(v -> {
                if (projectItem.isFolder) { currentFolder = projectItem.fileTitle; applyFilter(); return; }
                if(activityInstance != null)
                    if(EditingActivity.selectedTrack != null) {
                        activityInstance.addProjectFileMediaToTrack(projectItem.getFileTitle(), projectItem.getFilePath());
                    }
                    else new AlertDialog.Builder(getContext()).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
                    else new AlertDialog.Builder(getContext()).setTitle(R.string.error).setMessage(I18n.t("The editor isn't open.")).show();
            });
            holder.wholeView.setOnLongClickListener(v -> {
                if (projectItem.isFolder) {
                    PopupMenu folderMenu = new PopupMenu(context, v);
                    folderMenu.getMenu().add(0, 1, 0, R.string.delete_folder);
                    folderMenu.setOnMenuItemClickListener(item -> { confirmDeleteFolder(projectItem); return true; });
                    folderMenu.show();
                    return true;
                }

                // Hold, then drag onto a track of the timeline (it stays in view under this panel): the file goes where it is dropped.
                // Held without moving, the file's menu opens when the finger lifts.
                final EditingActivity.ProjectFileDrag drag = new EditingActivity.ProjectFileDrag(projectItem.getFileTitle(), projectItem.getFilePath());
                v.setOnDragListener((view, event) -> {
                    if (event.getLocalState() != drag) return false;
                    if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED) {
                        view.setOnDragListener(null);
                        if (!event.getResult() && !drag.moved) view.post(() -> showFileMenu(view, projectItem));
                    }
                    return event.getAction() == android.view.DragEvent.ACTION_DRAG_STARTED || event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED;
                });
                if (v.startDragAndDrop(android.content.ClipData.newPlainText(drag.title, drag.path), new View.DragShadowBuilder(v), drag, 0)) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    return true;
                }
                v.setOnDragListener(null);
                showFileMenu(v, projectItem);
                return true;
            });
        }

        /** The file's own menu (move / rename / delete). */
        private void showFileMenu(View v, ProjectFilesData projectItem) {
            {
                {
                    PopupMenu popup = new PopupMenu(context, v);
                    popup.getMenuInflater().inflate(R.menu.menu_cpn_project_files_more, popup.getMenu());

                    popup.setOnMenuItemClickListener(item -> {
                        if(item.getItemId() == R.id.action_move)
                        {
                            pickMoveTarget(projectItem);
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_edit)
                        {
                            editProjectFileName(properties, projectItem);
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_delete)
                        {
                            new AlertDialog.Builder(context)
                                    .setTitle(context.getString(R.string.alert_delete_media_confirmation_title))
                                    .setMessage(context.getString(R.string.alert_delete_media_confirmation_description)
                                            + (projectItem.usedBy > 0 ? "\n\n" + (projectItem.usedBy == 1 ? I18n.t("1 clip uses this file and will be removed from the timeline too.")
                                            : I18n.f("%d clips use this file and will be removed from the timeline too.", projectItem.usedBy)) : ""))

                                    // Specifying a listener allows you to take an action before dismissing the dialog.
                                    // The dialog is automatically dismissed when a dialog button is clicked.
                                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                        // Continue with delete operation
                                        activityInstance.deleteAllClipWithName(projectItem.getFileTitle());
                                        deleteFileFromProject(projectItem.getFileTitle());
                                        reloadingProject();

                                    })

                                    // A null listener allows the button to dismiss the dialog and take no further action.
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .setIconAttribute(android.R.attr.alertDialogIcon)
                                    .show();
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_duplicate)
                        {
                            activityInstance.duplicateProjectFile(projectItem.getFileTitle());
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_export_copy)
                        {
                            activityInstance.exportProjectFileCopy(projectItem.getFileTitle());
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_details)
                        {
                            showFileDetails(projectItem);
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_copy_path)
                        {
                            File source = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), projectItem.getFileTitle());
                            android.content.ClipboardManager cm = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("path", source.getAbsolutePath()));
                            LoggingManager.LogToToast(context, context.getString(R.string.media_path_copied));
                            return true;
                        }
                        else if(item.getItemId() == R.id.action_swap)
                        {
                            // Replace file: pick a file of the same kind; every clip that uses this one follows it.
                            activityInstance.pickReplacementFor(projectItem.getFileTitle());
                            return true;
                        }
                        return false;
                    });

                    popup.show();
                }
            }
        }


        private void editProjectFileName(MainAreaScreen.ProjectData projectItem, ProjectFilesData projectFile) {

            AlertDialog.Builder builder = new AlertDialog.Builder(context);

            // Inflate your custom layout
            LayoutInflater inflater = LayoutInflater.from(context);
            View dialogView = inflater.inflate(R.layout.popup_edit_project_filename, null);
            builder.setView(dialogView);

            // Get references to the EditText and Buttons in your custom layout
            EditText editText = dialogView.findViewById(R.id.directoryText);
            Button okButton = dialogView.findViewById(R.id.okButton);
            Button cancelButton = dialogView.findViewById(R.id.cancelButton);

            // Create the AlertDialog
            AlertDialog dialog = builder.create();
            editText.setText(leafOf(projectFile.getFileTitle()));

            // Set button click listeners
            okButton.setOnClickListener(vok -> {
                String oldName = projectFile.getFileTitle();
                if (!activityInstance.renameProjectFile(oldName, editText.getText().toString())) {   // it said why
                    editText.setText(leafOf(oldName));
                    return;
                }
                reloadingProject();

                dialog.dismiss();
            });

            cancelButton.setOnClickListener(vcan -> {
                // Just dismiss the dialog
                dialog.dismiss();
            });

            // Show the dialog
            dialog.show();


        }


        @Override
        public int getItemCount() {
            return projectFilesList.size();
        }
    }
    public static class ProjectFilesViewHolder extends RecyclerView.ViewHolder {
        TextView projectFilesTitle;
        TextView projectFilesDetail;
        ImageView projectFilesPreview;
        View wholeView;
        public ProjectFilesViewHolder(@NonNull View itemView) {
            super(itemView);
            wholeView = itemView;

            projectFilesTitle = itemView.findViewById(R.id.titleText);
            projectFilesDetail = itemView.findViewById(R.id.detailText);
            projectFilesPreview = itemView.findViewById(R.id.previewImage);
        }
    }

}

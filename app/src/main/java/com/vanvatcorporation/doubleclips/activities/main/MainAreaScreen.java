package com.vanvatcorporation.doubleclips.activities.main;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.BuildConfig;
import com.vanvatcorporation.doubleclips.FFmpegEdit;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.DebugActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.MainActivity;
import com.vanvatcorporation.doubleclips.activities.editing.BaseEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.ext.rajawali.RajawaliExample;
import com.vanvatcorporation.doubleclips.helper.CompressionHelper;
import com.vanvatcorporation.doubleclips.helper.DateHelper;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.helper.IOImageHelper;
import com.vanvatcorporation.doubleclips.helper.ImageHelper;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class MainAreaScreen extends BaseAreaScreen {
    public ProjectData currentExportingProject;

    // Sort preference keys
    private static final String PREF_SORT_BY = "project_sort_by";
    private static final String PREF_SORT_ORDER = "project_sort_order";
    // Sort-by values
    public static final String SORT_BY_DATE = "date";
    public static final String SORT_BY_NAME = "name";
    public static final String SORT_BY_DURATION = "duration";
    public static final String SORT_BY_SIZE = "size";
    // Sort-order values
    public static final String SORT_ORDER_DESC = "desc"; // newest / A→Z / largest
    public static final String SORT_ORDER_ASC = "asc"; // oldest / Z→A / smallest

    public ActivityResultLauncher<Intent> filePickerLauncher;
    public ActivityResultLauncher<Intent> fileCreatorLauncher;

    public List<ProjectData> projectList;
    public RecyclerView projectListView;
    public ProjectDataAdapter projectAdapter;
    public SwipeRefreshLayout projectSwipeRefreshLayout;

    public TextView titleText;
    public View addNewProjectButton;
    public android.widget.ImageButton sortButton;

    public MainAreaScreen(Context context) {
        super(context);
    }

    public MainAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public MainAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public MainAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void init() {
        super.init();

        projectListView = findViewById(R.id.projectList);
        // progressBarFetchingBook = view.findViewById(R.id.progressBarFetchingBook);
        projectSwipeRefreshLayout = findViewById(R.id.swipeRefreshLayout);
        titleText = findViewById(R.id.title);
        addNewProjectButton = findViewById(R.id.addProjectButton);
        sortButton = findViewById(R.id.sortButton);
        sortButton.setOnClickListener(v -> showSortDialog());

        titleText.setOnClickListener(v -> {
            Intent intent = new Intent(getContext(), DebugActivity.class);
            getContext().startActivity(intent);
        });

        titleText.setOnLongClickListener(v -> {
            Intent intent = new Intent(getContext(), RajawaliExample.class);
            getContext().startActivity(intent);
            return true;
        });

        addNewProjectButton.setOnClickListener(v -> {
            // Two-step bottom-sheet: Option Picker → Name Form (with slide animation)
            android.app.Dialog dialog = new android.app.Dialog(getContext(),
                    com.google.android.material.R.style.ThemeOverlay_Material3_BottomSheetDialog);
            View dialogView = LayoutInflater.from(getContext()).inflate(R.layout.popup_add_project, null);
            dialog.setContentView(dialogView);

            if (dialog.getWindow() != null) {
                dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
                dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }

            android.widget.ViewFlipper viewFlipper = dialogView.findViewById(R.id.viewFlipper);
            com.google.android.material.textfield.TextInputEditText projectTitleInput = dialogView
                    .findViewById(R.id.projectTitleInput);
            com.google.android.material.button.MaterialButton createProjectButton = dialogView
                    .findViewById(R.id.createProjectButton);

            final boolean[] packageMode = {false};
            android.widget.TextView formTitle = dialogView.findViewById(R.id.newProjectFormTitle);
            android.widget.TextView formSub = dialogView.findViewById(R.id.newProjectFormSub);

            // Package (creator) project: the same name form, but it makes a package project
            dialogView.findViewById(R.id.packageProjectCard).setOnClickListener(vpkg -> {
                packageMode[0] = true;
                formTitle.setText(R.string.creator_new_package);
                formSub.setText(R.string.creator_new_package_sub);
                viewFlipper.setInAnimation(getContext(), R.anim.slide_in_right);
                viewFlipper.setOutAnimation(getContext(), R.anim.slide_out_left);
                viewFlipper.showNext();
                projectTitleInput.requestFocus();
            });

            // Step 1 → Step 2: slide left (forward)
            dialogView.findViewById(R.id.newProjectCard).setOnClickListener(vok -> {
                packageMode[0] = false;
                formTitle.setText(R.string.new_project);
                formSub.setText(R.string.give_your_project_a_name_to_get_st);
                viewFlipper.setInAnimation(getContext(), R.anim.slide_in_right);
                viewFlipper.setOutAnimation(getContext(), R.anim.slide_out_left);
                viewFlipper.showNext();
                // Auto-focus the text field
                projectTitleInput.requestFocus();
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getContext()
                        .getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null)
                    imm.showSoftInput(projectTitleInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });

            // Import option
            dialogView.findViewById(R.id.importProjectCard).setOnClickListener(vcan -> {
                importContent();
                dialog.dismiss();
            });

            // A project somebody hosts on this network from DoubleClips on a computer
            dialogView.findViewById(R.id.joinNetworkButton).setOnClickListener(v1 -> {
                dialog.dismiss();
                com.vanvatcorporation.doubleclips.activities.LanJoinDialog.show(getContext());
            });

            // Step 2 → Step 1: slide right (back)
            dialogView.findViewById(R.id.backButton).setOnClickListener(vback -> {
                viewFlipper.setInAnimation(getContext(), R.anim.slide_in_left);
                viewFlipper.setOutAnimation(getContext(), R.anim.slide_out_right);
                viewFlipper.showPrevious();
            });

            // Create Project with typed name
            createProjectButton.setOnClickListener(vcreate -> {
                String title = projectTitleInput.getText() != null
                        ? projectTitleInput.getText().toString().trim()
                        : "";
                if (title.isEmpty()) {
                    projectTitleInput.setError(I18n.t("Please enter a project name"));
                    return;
                }
                dialog.dismiss();
                if (packageMode[0]) addNewPackageProject(title);
                else addNewProjectWithName(title);
            });

            // Also handle IME "Done" action
            projectTitleInput.setOnEditorActionListener((textView, actionId, event) -> {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    createProjectButton.performClick();
                    return true;
                }
                return false;
            });

            dialog.show();
        });

        projectListView.setLayoutManager(new LinearLayoutManager(getContext()));

        projectList = new ArrayList<>();
        projectAdapter = new ProjectDataAdapter(getContext(), projectList);
        projectListView.setAdapter(projectAdapter);

        projectSwipeRefreshLayout.setOnRefreshListener(this::reloadingProject);

    }

    public void addNewProject() {
        String projectPath = IOHelper.getNextIndexPathInFolder(getContext(),
                Constants.DEFAULT_PROJECT_DIRECTORY(getContext()), "project_", "", false);
        String projectName = projectPath.substring(projectPath.lastIndexOf("/") + 1);
        addNewProjectWithName(projectName);
    }

    public void addNewProjectWithName(String title) {
        // String projectPath = IOHelper.getNextIndexPathInFolder(getContext(),
        // Constants.DEFAULT_PROJECT_DIRECTORY(getContext()), "project_", "", false);
        String projectPath = IOHelper.CombinePath(Constants.DEFAULT_PROJECT_DIRECTORY(getContext()), title);

        File file = new File(projectPath);
        if (file.mkdirs()) // If directory created operation was success
        {
            // A new project starts with the app's setting for imports (copy into the project, or keep pointers to the originals).
            com.vanvatcorporation.doubleclips.MediaLinks.initNewProject(projectPath, com.vanvatcorporation.doubleclips.MediaLinks.globalCopyImports(getContext()));
            ProjectData data = new ProjectData(projectPath, title, new Date().getTime(), 31122007, 8032007);
            data.version = BuildConfig.VERSION_NAME;
            data.savePropertiesAtProject(getContext());     // in the list from the start, not from the first save
            projectList.add(data);
            projectAdapter.notifyItemInserted(projectList.size() - 1);

            File basicDir = new File(
                    IOHelper.CombinePath(projectPath, Constants.DEFAULT_CLIP_TEMP_DIRECTORY, "frames"));
            if (!basicDir.exists())
                basicDir.mkdirs();

            File previewDir = new File(IOHelper.CombinePath(projectPath, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY));
            if (!previewDir.exists())
                previewDir.mkdirs();

            applySortAndRefresh();
            enterEditing(getContext(), data);
        }
    }

    /** A package (creator) project: a folder with the draft package and project.properties (kind creator); it opens its own screen. */
    public void addNewPackageProject(String title) {
        String root = Constants.DEFAULT_PROJECT_DIRECTORY(getContext());
        String projectPath = IOHelper.CombinePath(root, title);
        for (int n = 1; new File(projectPath).exists() && n < 1000; n++) projectPath = IOHelper.CombinePath(root, title + " (" + n + ")");
        File dir = new File(projectPath);
        if (!dir.mkdirs()) return;
        String name = dir.getName();
        try {
            java.nio.file.Files.write(new File(dir, com.vanvatcorporation.doubleclips.CreatorProject.FILE).toPath(),
                    com.vanvatcorporation.doubleclips.CreatorProject.create(name, null).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            IOHelper.deleteDir(projectPath);
            return;
        }
        ProjectData data = new ProjectData(projectPath, name, new Date().getTime(), 0, 0);
        data.version = BuildConfig.VERSION_NAME;
        data.setProjectKind("creator");
        data.savePropertiesAtProject(getContext());
        projectList.add(data);
        projectAdapter.notifyItemInserted(projectList.size() - 1);
        applySortAndRefresh();
        enterEditing(getContext(), data);
    }

    public void reloadingProject() {
        int beforeRange = projectList.size();
        projectList.clear();
        projectAdapter.notifyItemRangeRemoved(0, beforeRange);
        String projectsFolderPath = IOHelper.CombinePath(IOHelper.getPersistentDataPath(getContext()), "projects");
        File file = new File(projectsFolderPath);
        if (file.listFiles() == null) {
            projectSwipeRefreshLayout.setRefreshing(false);
            return;
        }
        for (File directory : Objects.requireNonNull(file.listFiles())) {
            if (directory.isDirectory()) {
                ProjectData data = ProjectData.loadProperties(getContext(), directory.getAbsolutePath());

                if (data != null) {
                    projectList.add(data);
                    projectAdapter.notifyItemInserted(projectList.size() - 1);
                }
            }

        }

        applySortAndRefresh();
        projectSwipeRefreshLayout.setRefreshing(false);
    }

    /** Shows the sort bottom-sheet and saves the chosen preference. */
    private void showSortDialog() {
        android.app.Dialog dialog = new android.app.Dialog(getContext(),
                com.google.android.material.R.style.ThemeOverlay_Material3_BottomSheetDialog);
        View dialogView = LayoutInflater.from(getContext()).inflate(R.layout.dialog_sort_projects, null);
        dialog.setContentView(dialogView);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager
                .getDefaultSharedPreferences(getContext());
        String currentSortBy = prefs.getString(PREF_SORT_BY, SORT_BY_DATE);
        String currentSortOrder = prefs.getString(PREF_SORT_ORDER, SORT_ORDER_DESC);

        com.google.android.material.chip.ChipGroup sortByGroup = dialogView.findViewById(R.id.sortByChipGroup);
        com.google.android.material.chip.ChipGroup sortOrderGroup = dialogView.findViewById(R.id.sortOrderChipGroup);

        // Pre-select current sort-by chip
        switch (currentSortBy) {
            case SORT_BY_NAME:
                sortByGroup.check(R.id.chipSortName);
                break;
            case SORT_BY_DURATION:
                sortByGroup.check(R.id.chipSortDuration);
                break;
            case SORT_BY_SIZE:
                sortByGroup.check(R.id.chipSortSize);
                break;
            default:
                sortByGroup.check(R.id.chipSortDate);
                break;
        }
        // Pre-select current order chip
        if (SORT_ORDER_ASC.equals(currentSortOrder)) {
            sortOrderGroup.check(R.id.chipOrderOldest);
        } else {
            sortOrderGroup.check(R.id.chipOrderNewest);
        }

        dialogView.findViewById(R.id.applySortButton).setOnClickListener(v -> {
            // Resolve chosen sort-by
            String chosenSortBy;
            int checkedSortById = sortByGroup.getCheckedChipId();
            if (checkedSortById == R.id.chipSortName)
                chosenSortBy = SORT_BY_NAME;
            else if (checkedSortById == R.id.chipSortDuration)
                chosenSortBy = SORT_BY_DURATION;
            else if (checkedSortById == R.id.chipSortSize)
                chosenSortBy = SORT_BY_SIZE;
            else
                chosenSortBy = SORT_BY_DATE;

            // Resolve chosen order
            String chosenOrder = (sortOrderGroup.getCheckedChipId() == R.id.chipOrderOldest)
                    ? SORT_ORDER_ASC
                    : SORT_ORDER_DESC;

            // Persist
            prefs.edit()
                    .putString(PREF_SORT_BY, chosenSortBy)
                    .putString(PREF_SORT_ORDER, chosenOrder)
                    .apply();

            dialog.dismiss();
            applySortAndRefresh();
        });

        dialog.show();
    }

    /**
     * Sorts projectList in-place according to the saved preference and notifies the
     * adapter.
     */
    public void applySortAndRefresh() {
        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager
                .getDefaultSharedPreferences(getContext());
        String sortBy = prefs.getString(PREF_SORT_BY, SORT_BY_DATE);
        String sortOrder = prefs.getString(PREF_SORT_ORDER, SORT_ORDER_DESC);
        boolean descending = SORT_ORDER_DESC.equals(sortOrder);

        java.util.Comparator<ProjectData> comparator;
        switch (sortBy) {
            case SORT_BY_NAME:
                comparator = java.util.Comparator.comparing(ProjectData::getProjectTitle,
                        String.CASE_INSENSITIVE_ORDER);
                if (descending)
                    comparator = comparator.reversed();
                break;
            case SORT_BY_DURATION:
                comparator = java.util.Comparator.comparingLong(ProjectData::getProjectDuration);
                if (descending)
                    comparator = comparator.reversed();
                break;
            case SORT_BY_SIZE:
                comparator = java.util.Comparator.comparingLong(ProjectData::getProjectSize);
                if (descending)
                    comparator = comparator.reversed();
                break;
            default: // SORT_BY_DATE
                comparator = java.util.Comparator.comparingLong(ProjectData::getProjectTimestamp);
                if (descending)
                    comparator = comparator.reversed();
                break;
        }

        projectList.sort(comparator);
        projectAdapter.notifyDataSetChanged();
    }

    public static void enterEditing(Context context, MainAreaScreen.ProjectData projectItem) {
        // a package project has its own screen
        Intent intent = projectItem.isCreator()
                ? new Intent(context, com.vanvatcorporation.doubleclips.activities.CreatorProjectActivity.class)
                : new Intent(context, EditingActivity.class);
        intent.putExtra("ProjectProperties", projectItem);
        context.startActivity(intent);
    }

    void importContent() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("application/zip");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        filePickerLauncher.launch(Intent.createChooser(intent, I18n.t("Select Import Zip")));
    }

    public void zippingProject(ProjectData data) {
        currentExportingProject = data;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/zip");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE, "export_" + data.projectTitle + ".zip");
        fileCreatorLauncher.launch(Intent.createChooser(intent, I18n.t("Select Export")));
    }

    public static class ProjectData implements Serializable {

        public String version;
        private String projectPath;
        private String projectTitle;
        private long projectTimestamp;
        private long projectSize;
        private long projectDuration;
        /** null / "video" for an editing project, "creator" for a package project (see CreatorProject). */
        private String projectKind;

        public boolean isCreator() {
            return "creator".equals(projectKind);
        }

        public void setProjectKind(String kind) {
            this.projectKind = kind;
        }

        public ProjectData(String projectPath, String projectTitle, long projectTimestamp, long projectSize,
                long projectDuration) {
            this.projectPath = projectPath;
            this.projectTitle = projectTitle;
            this.projectTimestamp = projectTimestamp;
            this.projectSize = projectSize;
            this.projectDuration = projectDuration;
        }

        public String getProjectPath() {
            return projectPath;
        }

        public String getProjectTitle() {
            return projectTitle;
        }

        public long getProjectTimestamp() {
            return projectTimestamp;
        }

        public long getProjectSize() {
            return projectSize;
        }

        public long getProjectDuration() {
            return projectDuration;
        }

        public void setProjectPath(String projectPath) {
            this.projectPath = projectPath;
        }

        public void setProjectTitle(Context context, String projectTitle, boolean changeFilePath) {
            // Provide a fallback if the operation failed
            String oldProjectTitle = this.projectTitle;
            String oldDir = this.getProjectPath();

            this.projectTitle = projectTitle;

            if (!changeFilePath)
                return;

            // Change the path along the way
            String newDir = IOHelper.CombinePath(Constants.DEFAULT_PROJECT_DIRECTORY(context), projectTitle);
            File newName = new File(newDir);
            if (!new File(getProjectPath()).renameTo(newName)) {
                this.projectPath = oldProjectTitle;
                LoggingManager.LogToToast(context, context.getString(R.string.rename_failed_1));
                return;
            }
            setProjectPath(newDir);
            if (!new File(getProjectPath()).exists()) {
                this.projectPath = oldProjectTitle;
                setProjectPath(oldDir);
                LoggingManager.LogToToast(context, context.getString(R.string.rename_failed_2));
                return;
            }

            // Re-update properties after renaming the entire folder
            savePropertiesAtProject(context);
        }

        public void setProjectTimestamp(long projectTimestamp) {
            this.projectTimestamp = projectTimestamp;
        }

        public void setProjectSize(long projectSize) {
            this.projectSize = projectSize;
        }

        public void setProjectDuration(long projectDuration) {
            this.projectDuration = projectDuration;
        }

        public void savePropertiesAtProject(Context context) {
            IOHelper.writeToFile(context,
                    IOHelper.CombinePath(getProjectPath(), Constants.DEFAULT_PROJECT_PROPERTIES_FILENAME),
                    new Gson().toJson(this));
        }

        public void loadPropertiesFromProject(Context context) {
            ProjectData data = loadProperties(context, getProjectPath());
            this.version = data.version;
            this.projectPath = data.projectPath;
            this.projectTitle = data.projectTitle;
            this.projectTimestamp = data.projectTimestamp;
            this.projectSize = data.projectSize;
            this.projectDuration = data.projectDuration;
            this.projectKind = data.projectKind;
        }

        public static ProjectData loadProperties(Context context, String path) {
            return new Gson().fromJson(
                    IOHelper.readFromFile(context,
                            IOHelper.CombinePath(path, Constants.DEFAULT_PROJECT_PROPERTIES_FILENAME)),
                    ProjectData.class);
        }

        @NonNull
        @Override
        protected Object clone() {
            ProjectData copy = new ProjectData(projectPath, projectTitle, projectTimestamp, projectSize, projectDuration);
            copy.projectKind = projectKind;
            return copy;
        }
    }

    public class ProjectDataAdapter extends RecyclerView.Adapter<ProjectDataViewHolder> {

        private List<ProjectData> projectList;
        private Context context;

        // Constructor
        public ProjectDataAdapter(Context context, List<ProjectData> projectList) {
            this.context = context;
            this.projectList = projectList;
        }

        @Override
        public ProjectDataViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(context).inflate(R.layout.cpn_project_element, parent, false);
            return new ProjectDataViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ProjectDataViewHolder holder, int position) {

            ProjectData projectItem = projectList.get(position);

            holder.projectTitle.setText(projectItem.getProjectTitle());
            // holder.projectDatetime.setText(new
            // Date(projectItem.getProjectTimestamp()).toString());
            holder.projectDatetime
                    .setText(DateHelper.convertTimestampToDateTimeStringFormat(projectItem.getProjectTimestamp()));
            holder.projectSize.setText(
                    com.vanvatcorporation.doubleclips.assets.AssetUi.size(projectItem.getProjectSize()));
            holder.projectDuration.setText(projectItem.isCreator() ? context.getString(R.string.creator_project_label)
                    : DateHelper.convertTimestampToHHMMSSFormat(projectItem.getProjectDuration()));

            if (!IOHelper.isFileExist(IOHelper.CombinePath(projectItem.getProjectPath(), "preview.png")))
                IOImageHelper.SaveFileAsPNGImage(context,
                        IOHelper.CombinePath(projectItem.getProjectPath(), "preview.png"),
                        ImageHelper.createBitmapFromDrawable(AppCompatResources.getDrawable(context, R.drawable.logo)));
            Bitmap iconBitmap = IOImageHelper.LoadFileAsPNGImage(context,
                    IOHelper.CombinePath(projectItem.getProjectPath(), "preview.png"));
            if (iconBitmap != null) {
                holder.projectPreview.setImageBitmap((iconBitmap));
            }
            holder.projectTitle.setOnLongClickListener(v -> {
                EditProjectTitle(projectItem);
                return false;
            });
            holder.projectTitle.setOnClickListener(v -> {
                holder.wholeView.performClick();
            });
            holder.moreButton.setOnClickListener(v -> {
                PopupMenu popup = new PopupMenu(context, v);
                popup.getMenuInflater().inflate(R.menu.menu_cpn_project_element_more, popup.getMenu());
                if (projectItem.isCreator()) {
                    // exporting / backing up happens inside the package project (export bundle, post as asset)
                    popup.getMenu().findItem(R.id.action_share).setVisible(false);
                    popup.getMenu().findItem(R.id.action_upload).setVisible(false);
                }

                popup.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == R.id.action_edit) {
                        EditProjectTitle(projectItem);
                        return true;
                    } else if (item.getItemId() == R.id.action_share) {
                        // Add ffmpeg cmd for ready-to-use rendering in other platform. Can be made into
                        // template
                        EditingActivity.VideoSettings videoSettings = new EditingActivity.VideoSettings(1920, 1080, 30,
                                18, Integer.MAX_VALUE,
                                EditingActivity.VideoSettings.FfmpegPreset.MEDIUM,
                                EditingActivity.VideoSettings.FfmpegTune.ZEROLATENCY);
                        EditingActivity.Timeline timeline = EditingActivity.Timeline.loadRawTimeline(context,
                                projectItem);
                        String ffmpegCmdPath = IOHelper.CombinePath(projectItem.getProjectPath(), "ffmpegCmd.txt");
                        FFmpegEdit.RenderSettings renderSettings = new FFmpegEdit.RenderSettings(videoSettings,
                                timeline, new EditingActivity.Clip[0], projectItem, 0, false, false, false);
                        IOHelper.writeToFile(context, ffmpegCmdPath,
                                FFmpegEdit.generateCmdFull(context, renderSettings));

                        zippingProject(projectItem);

                        return true;
                    } else if (item.getItemId() == R.id.action_upload) {
                        Context c = context;
                        while (c instanceof ContextWrapper) {
                            if (c instanceof MainActivity) {
                                ((MainActivity) c).storageAreaScreen.backUp(projectItem);
                                break;
                            }
                            c = ((ContextWrapper) c).getBaseContext();
                        }
                        return true;
                    } else if (item.getItemId() == R.id.action_clone) {
                        String projectPath = IOHelper.CombinePath(projectItem.projectPath + "_clone");
                        String oldProjectPath = projectItem.projectPath;

                        IOHelper.copyDir(context, oldProjectPath, projectPath);
                        new File(projectPath, com.vanvatcorporation.doubleclips.live.LiveRoom.FILE_NAME).delete(); // a clone is nobody's shared copy

                        // Re-update properties after renaming the entire folder
                        ProjectData data = ProjectData.loadProperties(context, projectPath);
                        data.setProjectPath(projectPath);
                        data.setProjectTimestamp(new Date().getTime());
                        data.setProjectTitle(context, data.getProjectTitle() + "_clone", false);

                        data.savePropertiesAtProject(context);

                        reloadingProject();

                        return true;
                    } else if (item.getItemId() == R.id.action_delete) {
                        new AlertDialog.Builder(context)
                                .setTitle(context.getString(R.string.alert_delete_project_confirmation_title))
                                .setMessage(context.getString(R.string.alert_delete_project_confirmation_description))

                                // Specifying a listener allows you to take an action before dismissing the
                                // dialog.
                                // The dialog is automatically dismissed when a dialog button is clicked.
                                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                    // Continue with delete operation
                                    IOHelper.deleteDir(projectItem.projectPath);
                                    int index = projectList.indexOf(projectItem);
                                    projectList.remove(projectItem);
                                    projectAdapter.notifyItemRemoved(index);

                                })

                                // A null listener allows the button to dismiss the dialog and take no further
                                // action.
                                .setNegativeButton(android.R.string.cancel, null)
                                .setIconAttribute(android.R.attr.alertDialogIcon)
                                .show();
                        return true;
                    }
                    return false;
                });

                popup.show();
            });

            MainActivity.MigrationHelper.migrate(projectItem);

            holder.wholeView.setOnClickListener(v -> {
                enterEditing(context, projectItem);
            });
            holder.wholeView.setOnLongClickListener(v -> {
                holder.moreButton.performClick();
                return true;
            });
        }

        private void EditProjectTitle(ProjectData projectItem) {

            AlertDialog.Builder builder = new AlertDialog.Builder(context);

            // Inflate your custom layout
            LayoutInflater inflater = LayoutInflater.from(context);
            View dialogView = inflater.inflate(R.layout.popup_edit_project_title, null);
            builder.setView(dialogView);

            // Get references to the EditText and Buttons in your custom layout
            EditText editText = dialogView.findViewById(R.id.directoryText);
            Button okButton = dialogView.findViewById(R.id.okButton);
            Button cancelButton = dialogView.findViewById(R.id.cancelButton);

            // Create the AlertDialog
            AlertDialog dialog = builder.create();
            editText.setText(projectItem.getProjectTitle());

            // Set button click listeners
            okButton.setOnClickListener(vok -> {
                projectItem.setProjectTitle(context, editText.getText().toString(), true);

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
            return projectList.size();
        }
    }

    public static class ProjectDataViewHolder extends RecyclerView.ViewHolder {
        TextView projectTitle, projectDatetime, projectSize, projectDuration;
        ImageView projectPreview;
        ImageButton moreButton;
        View wholeView;

        public ProjectDataViewHolder(@NonNull View itemView) {
            super(itemView);
            wholeView = itemView;

            projectTitle = itemView.findViewById(R.id.titleText);
            projectDatetime = itemView.findViewById(R.id.dateText);
            projectSize = itemView.findViewById(R.id.sizeText);
            projectDuration = itemView.findViewById(R.id.durationText);
            projectPreview = itemView.findViewById(R.id.previewImage);

            moreButton = itemView.findViewById(R.id.moreButton);
        }
    }
}

package com.vanvatcorporation.doubleclips.activities;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import static com.vanvatcorporation.doubleclips.FFmpegEdit.runAnyCommand;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.AdsHandler;
import com.vanvatcorporation.doubleclips.BuildConfig;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.UncaughtExceptionHandler;
import com.vanvatcorporation.doubleclips.ProjectZip;
import com.vanvatcorporation.doubleclips.activities.main.AssetsAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.ProfileAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.StorageAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.User;
import com.vanvatcorporation.doubleclips.helper.NotificationHelper;
import com.vanvatcorporation.doubleclips.helper.ProgressCompressionHelper;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.doubleclips.impl.ViewPagerImpl;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl2;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;
import com.vanvatcorporation.doubleclips.popups.CompressionPopup;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

public class MainActivity extends AppCompatActivityImpl {


    ViewPagerImpl viewPager;


    MainAreaScreen homeAreaScreen;
    TemplateAreaScreen templateAreaScreen;
    AssetsAreaScreen assetsAreaScreen;
    ProfileAreaScreen profileAreaScreen;
    public StorageAreaScreen storageAreaScreen;


    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.layout_main);

        Thread.setDefaultUncaughtExceptionHandler(new UncaughtExceptionHandler(Thread.getDefaultUncaughtExceptionHandler(), this));


        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);

        // Purchases Google knows but the server doesn't yet (bought while offline, the app was closed...) are reported once an account is signed in.
        if (com.vanvatcorporation.doubleclips.billing.PlanStore.ENABLED)
            AuthRepository.getInstance(this).getUserLiveData().observe(this, user -> com.vanvatcorporation.doubleclips.billing.PlanStore.get(this).accountChanged());

        // Check if already logged in
        AuthRepository.getInstance(this).checkSession(new AuthRepository.AuthCallback<User>() {
            @Override
            public void onSuccess(User user) {
                // Navigate to Main Activity...
                LoggingManager.LogToToast(MainActivity.this, I18n.f("Logged in as %s", user.getUsername()));

                profileAreaScreen.reloadingPage();
                // A restored session needs the current terms accepted too; declining signs the user out.
                com.vanvatcorporation.doubleclips.dynamiclibs.auth.OpenEditzTerms.ensureAccepted(MainActivity.this, accepted -> {
                    if (!accepted) {
                        LoggingManager.LogToToast(MainActivity.this, getString(R.string.terms_declined_signed_out));
                        profileAreaScreen.reloadingPage();
                    }
                });
            }

            @Override
            public void onError(String message) {
                // Not logged in, stay on login screen
                Log.d("Auth", "Session check: " + message);
            }
        });
        // Notification Stuff
        NotificationHelper.createNotificationChannel(this);


        // Initialize Mobile Ads SDK
        AdsHandler.initializeAds(this, this);

        if(prefs.getBoolean("early_access_issues_notification", true))
            loadCurrentIssuesAndShow();


//        pickButton = findViewById(R.id.button);
//        pickButton.setOnClickListener(v -> pickingContent());
//
//        trimButton = findViewById(R.id.button2);
//        trimButton.setOnClickListener(v -> FFmpegMethod.trimVideo(this, pathText.getText().toString(), outputText.getText().toString(), 0, 5));
//
//        pathText = findViewById(R.id.pathText);
//        outputText = findViewById(R.id.outputText);
//
//        errorText = findViewById(R.id.textView);


        // Check and request permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 0);
        }


        // Start initializing critical modules ----------------------------------------------------------


        // Initialize BottomNavigationView
        com.google.android.material.bottomnavigation.BottomNavigationView bottomNavigationView = findViewById(R.id.bottomNavigation);
        bottomNavigationView.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.message_homepage) {
                viewPager.setCurrentItem(0, true);
                return true;
            } else if (itemId == R.id.message_template) {
                viewPager.setCurrentItem(1, true);
                return true;
            } else if (itemId == R.id.message_search) {
                viewPager.setCurrentItem(2, true);
                return true;
            } else if (itemId == R.id.message_storage) {
                viewPager.setCurrentItem(3, true);
                return true;
            } else if (itemId == R.id.message_profile) {
                viewPager.setCurrentItem(4, true);
                return true;
            }
            return false;
        });


        homeAreaScreen = (MainAreaScreen) getLayoutInflater().inflate(R.layout.pager_main_homepage, null);
        templateAreaScreen = (TemplateAreaScreen) getLayoutInflater().inflate(R.layout.pager_main_template, null);
        assetsAreaScreen = (AssetsAreaScreen) getLayoutInflater().inflate(R.layout.pager_main_assets, null);
        assetsAreaScreen.setProjectsProvider(() -> homeAreaScreen.projectList);
        storageAreaScreen = (StorageAreaScreen) getLayoutInflater().inflate(R.layout.pager_main_storage, null);
        profileAreaScreen = (ProfileAreaScreen) getLayoutInflater().inflate(R.layout.pager_main_profile, null);


        viewPager = findViewById(R.id.mainViewPager);
        viewPager.insertView(homeAreaScreen, templateAreaScreen, assetsAreaScreen, storageAreaScreen, profileAreaScreen);
        viewPager.setupActions(
                new RunnableImpl2() {
                    @Override
                    public <T, T2> void runWithParam(T param, T2 param2) {
                        int position = (int) param2;

                        int menuItemId = -1;
                        switch (position) {
                            case 0:
                                menuItemId = R.id.message_homepage;
                                break;
                            case 1:
                                menuItemId = R.id.message_template;
                                break;
                            case 2:
                                menuItemId = R.id.message_search;
                                break;
                            case 3:
                                menuItemId = R.id.message_storage;
                                break;
                            case 4:
                                menuItemId = R.id.message_profile;
                                break;
                        }

                        if (menuItemId != -1) {
                            bottomNavigationView.getMenu().findItem(menuItemId).setChecked(true);
                        }
                        if (position == 2 && assetsAreaScreen != null) assetsAreaScreen.onShown();
                        if (position == 3 && storageAreaScreen != null) storageAreaScreen.onShown();
                    }
                }
        );

        // ---------------------------------------------------------- End initializing critical modules


        homeAreaScreen.reloadingProject();


        homeAreaScreen.filePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                    Uri uri = result.getData().getData();
                    if (uri == null) return;
                    importProjectArchive(uri);
                }
        );

        // Storage tab (OpenEditz): files chosen to upload.
        storageAreaScreen.filePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                    storageAreaScreen.uploadPicked(result.getData());
                }
        );

        homeAreaScreen.fileCreatorLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                    Uri uri = result.getData().getData();
                    MainAreaScreen.ProjectData project = homeAreaScreen.currentExportingProject;
                    if (uri == null || project == null) return;
                    homeAreaScreen.currentExportingProject = null;

                    runArchiveJob(getString(R.string.alert_processing_compression), I18n.t("Compressing project..."),
                            (listener, cancel) -> ProgressCompressionHelper.exportProject(
                                    this, new File(project.getProjectPath()), uri, listener, cancel),
                            () -> LoggingManager.LogToToast(this, this.getString(R.string.project_exported)));
                }
        );

        // Opened in the app from Files, Mail, a chat... ("Open in DoubleClips"): import the project ZIP it carries.
        if (savedInstanceState == null) handleIncomingArchive(getIntent());
        if (savedInstanceState == null) openProjectFromNotification(getIntent());
        if (savedInstanceState == null) openTemplateFromNotification(getIntent());
        com.vanvatcorporation.doubleclips.helper.AppNotifications.askPermissionOnce(this);   // the moment the app opens (Android 13+; asked once)
    }

    /** A tapped "finish your project" reminder: straight into that project's editor (if it still exists). */
    private void openProjectFromNotification(Intent intent) {
        if (intent == null) return;
        String path = intent.getStringExtra(com.vanvatcorporation.doubleclips.helper.AppNotifications.EXTRA_OPEN_PROJECT);
        if (path == null) return;
        intent.removeExtra(com.vanvatcorporation.doubleclips.helper.AppNotifications.EXTRA_OPEN_PROJECT);   // not again on rotation
        if (!new java.io.File(path).isDirectory()) return;
        try {
            com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.ProjectData data =
                    com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.ProjectData.loadProperties(this, path);
            if (data != null) com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.enterEditing(this, data);
        } catch (RuntimeException e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
        }
    }

    /** A tapped "picked for you" push: fetch that template and open it in the preview pager. */
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    private void openTemplateFromNotification(Intent intent) {
        if (intent == null) return;
        String id = intent.getStringExtra(com.vanvatcorporation.doubleclips.helper.AppNotifications.EXTRA_OPEN_TEMPLATE);
        if (id == null || id.isEmpty()) return;
        intent.removeExtra(com.vanvatcorporation.doubleclips.helper.AppNotifications.EXTRA_OPEN_TEMPLATE);   // not again on rotation
        com.vanvatcorporation.doubleclips.helper.TemplateApi.fetchOne(this, id,
                new com.vanvatcorporation.doubleclips.helper.TemplateApi.ApiCallback<com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen.TemplateData>() {
                    @Override public void onSuccess(com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen.TemplateData item) {
                        Intent open = new Intent(MainActivity.this, com.vanvatcorporation.doubleclips.activities.TemplatePreviewActivity.class);
                        open.putExtra("TemplateDataList", new com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen.TemplateData[]{item});
                        open.putExtra("TemplateFeedSource", com.vanvatcorporation.doubleclips.helper.TemplateFeedSource.feed());
                        open.putExtra("TemplateNextCursor", (String) null);
                        startActivity(open);
                    }
                    @Override public void onError(String message) { /* deleted or offline: the app simply opens as usual */ }
                });
    }

    /** Imports a project ZIP (from the file picker, or opened / shared from another app) through the normal import. */
    public void importProjectArchive(Uri uri) {
        final int[] imported = {0};
        runArchiveJob(getString(R.string.alert_processing_decompression), I18n.t("Extracting project..."),
                (listener, cancel) -> imported[0] = ProgressCompressionHelper.importProject(
                        this, uri, new File(Constants.DEFAULT_PROJECT_DIRECTORY(this)), listener, cancel).size(),
                () -> {
                    homeAreaScreen.reloadingProject();
                    LoggingManager.LogToToast(this, imported[0] == 1 ? I18n.t("Project imported") : I18n.f("%d projects imported", imported[0]));
                });
    }

    /**
     * "Open in DoubleClips": a project ZIP opened (VIEW) or shared (SEND) from Files, Mail, a chat app... is imported like one
     * chosen in the app. The intent is cleared afterwards so a rotation or a return to the app doesn't import it again.
     */
    private void handleIncomingArchive(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (uri == null) return;
        intent.setAction(Intent.ACTION_MAIN);
        intent.setData(null);
        intent.removeExtra(Intent.EXTRA_STREAM);
        importProjectArchive(uri);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (homeAreaScreen != null) handleIncomingArchive(intent);
        openProjectFromNotification(intent);
        openTemplateFromNotification(intent);
    }

    /** What an export or import does; runs on a worker thread. */
    public interface ArchiveJob {
        void run(ProjectZip.Listener progress, ProjectZip.Cancellation cancel) throws Exception;
    }

    /**
     * Runs an export / import behind the progress dialog: progress and Cancel are wired up, the dialog is always
     * closed (also after a failure, which used to leave it stuck on screen), and the outcome is reported.
     */
    public void runArchiveJob(String title, String description, ArchiveJob job, Runnable onSuccess) {
        CompressionPopup popup = new CompressionPopup(this, title, description);
        ProjectZip.Cancellation cancel = new ProjectZip.Cancellation();
        popup.setOnCancel(cancel::cancel);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                job.run(popup::update, cancel);
                runOnUiThread(() -> {
                    popup.dismissSafely();
                    onSuccess.run();
                });
            } catch (ProjectZip.CancelledException e) {
                runOnUiThread(() -> {
                    popup.dismissSafely();
                    LoggingManager.LogToToast(this, this.getString(R.string.cancelled));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    popup.dismissSafely();
                    new android.app.AlertDialog.Builder(this)
                            .setTitle(title.replace("…", ""))
                            .setMessage(I18n.f("It didn't finish: %s", ProgressCompressionHelper.describe(e)))
                            .setPositiveButton(R.string.ok, null)
                            .show();
                    LoggingManager.LogExceptionToNoteOverlay(this, e);
                });
            } finally {
                executor.shutdown();
            }
        });
    }


    @Override
    protected void onResume() {
        super.onResume();
        AdsHandler.displayThanksForShowingAds(this);
        com.vanvatcorporation.doubleclips.helper.PushRegistration.sync(this);   // push token <-> account / language / switch
//        AdsHandler.loadBothAds(this, this);
    }


    /** The projects of the app (what an asset opened from the Profile can be added to). */
    public java.util.List<MainAreaScreen.ProjectData> projectsForAssets() { return homeAreaScreen == null ? new java.util.ArrayList<>() : homeAreaScreen.projectList; }

    void loadCurrentIssuesAndShow() { loadCurrentIssuesAndShow(false); }

    /**
     * The early access popup. At start-up it carries "Don't show again"; opened from the Profile tab's Feedback row
     * ({@code fromFeedback}) that button is left out. Both ways have the GitHub issues and email buttons.
     */
    public void loadCurrentIssuesAndShow(boolean fromFeedback) {
        // Show the custom dialog immediately (like iOS .onAppear), with a spinner.
        // Then fetch issues in the background and update the UI.
        runOnUiThread(() -> {
            android.app.Dialog dialog = new android.app.Dialog(this, com.google.android.material.R.style.ThemeOverlay_Material3_BottomSheetDialog);
            View dialogView = LayoutInflater.from(this).inflate(R.layout.popup_early_access, null);
            dialog.setContentView(dialogView);

            // Make it a bottom-sheet style (full width, rounded top corners)
            if (dialog.getWindow() != null) {
                dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
                dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }

            android.widget.LinearLayout issuesLoadingView = dialogView.findViewById(R.id.issuesLoadingView);
            android.widget.TextView issuesText = dialogView.findViewById(R.id.issuesText);

            // Wire up buttons
            dialogView.findViewById(R.id.earlyAccessOkButton).setOnClickListener(v -> dialog.dismiss());
            dialogView.findViewById(R.id.earlyAccessDontShowButton).setOnClickListener(v -> {
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                        .putBoolean("early_access_issues_notification", false).apply();
                dialog.dismiss();
            });
            if (fromFeedback) dialogView.findViewById(R.id.earlyAccessDontShowButton).setVisibility(View.GONE);
            dialogView.findViewById(R.id.earlyAccessGithubButton).setOnClickListener(v ->
                    com.vanvatcorporation.doubleclips.utils.FeedbackLinks.openIssues(this));
            dialogView.findViewById(R.id.earlyAccessEmailButton).setOnClickListener(v ->
                    com.vanvatcorporation.doubleclips.utils.FeedbackLinks.sendEmail(this));

            dialog.show();

            // Fetch issues in background, then update the issues box
            Executors.newSingleThreadExecutor().execute(() -> {
                StringBuilder issueBuilder = new StringBuilder();
                try {
                    URL url = new URL("https://app.vanvatcorp.com/doubleclips/api/fetch-issues");
                    HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
                    connection.setRequestMethod("GET");

                    BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                    reader.close();

                    String[] issues = new Gson().newBuilder().create().fromJson(response.toString(), String[].class);
                    if (issues == null || issues.length == 0) {
                        issueBuilder.append(I18n.t("None"));
                    } else {
                        for (String issue : issues) {
                            issueBuilder.append("• ").append(issue).append("\n");
                        }
                    }
                } catch (Exception e) {
                    issueBuilder.append(I18n.t("Failed to get issues from server."));
                }

                final String result = issueBuilder.toString().trim();
                runOnUiThread(() -> {
                    issuesLoadingView.setVisibility(View.GONE);
                    issuesText.setText(result);
                    issuesText.setVisibility(View.VISIBLE);
                });
            });
        });
    }




    public static String getPath(Context context, Uri uri) {
        String[] projection = {MediaStore.Video.Media.DATA};
        Cursor cursor = context.getContentResolver().query(uri, projection, null, null, null);
        if (cursor != null) {
            int column_index = cursor.getColumnIndexOrThrow(projection[0]);
            cursor.moveToFirst();
            String path = cursor.getString(column_index);
            cursor.close();
            return path;
        }
        return uri.getPath();
    }


    public static class MigrationHelper {
        public static void migrate(MainAreaScreen.ProjectData data) {
            // List some critical changes need to be apply e.g a null field that wasn't exist until
            // the newer version come out, and loading it in the new version crashes the app
            if (data.version == null)
                data.version = BuildConfig.VERSION_NAME;
            switch (data.version) {
                case "1.0.0":
                    // Migrate for the lower project
                    // For example newer version may create the folder
                    // but older version don't, therefore missing folder leading to ffmpeg failure
                    // IOHelper.writeToFileAsRaw(MainActivity.this, "/file-or-folder/to/create/for/migration");
                    break;
            }
        }
    }

}

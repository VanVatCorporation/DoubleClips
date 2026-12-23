package com.vanvatcorporation.doubleclips.helper;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;

import com.vanvatcorporation.doubleclips.MediaLinks;
import com.vanvatcorporation.doubleclips.ProjectZip;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.popups.CompressionPopup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * "Edit template" on the preview: downloads the author's shared project ({@link com.vanvatcorporation.doubleclips.TemplateProjectZip}),
 * makes it a project of the viewer's own through the normal import, and opens the editor on it.
 */
public final class TemplateProjectOpener {

    private TemplateProjectOpener() { }

    public static void open(Activity activity, TemplateAreaScreen.TemplateData data) {
        CompressionPopup popup = new CompressionPopup(activity, activity.getString(R.string.edit_template), activity.getString(R.string.edit_template_downloading));
        ProjectZip.Cancellation cancel = new ProjectZip.Cancellation();
        popup.setOnCancel(cancel::cancel);
        new Thread(() -> {
            try {
                MainAreaScreen.ProjectData project = load(activity, data.getTemplateProjectLink(), popup::update, cancel);
                activity.runOnUiThread(() -> {
                    popup.dismissSafely();
                    if (activity.isFinishing() || activity.isDestroyed()) return;       // it is in the project list
                    TemplateApi.postUse(activity, data.getTemplateId());                // editing it counts as using it
                    MainAreaScreen.enterEditing(activity, project);
                    activity.finish();
                });
            } catch (ProjectZip.CancelledException e) {
                activity.runOnUiThread(popup::dismissSafely);
            } catch (IOException | RuntimeException e) {
                activity.runOnUiThread(() -> {
                    popup.dismissSafely();
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    new AlertDialog.Builder(activity).setTitle(R.string.edit_template_failed)
                            .setMessage(ProgressCompressionHelper.describe(e)).setPositiveButton(R.string.ok, null).show();
                });
            }
        }, "template-project").start();
    }

    /** Blocking. An existing project is never overwritten: the new one gets a free name. */
    private static MainAreaScreen.ProjectData load(Activity activity, String link, ProjectZip.Listener listener,
                                                   ProjectZip.Cancellation cancel) throws IOException {
        File zip = new File(activity.getCacheDir(), "template-project-" + System.currentTimeMillis() + ".zip");
        try {
            download(activity, link, zip, (f, name) -> listener.onProgress(f < 0 ? f : f * 0.8, name), cancel);
            List<File> imported = ProgressCompressionHelper.importProject(activity, Uri.fromFile(zip),
                    new File(Constants.DEFAULT_PROJECT_DIRECTORY(activity)), (f, name) -> listener.onProgress(f < 0 ? f : 0.8 + f * 0.2, name), cancel);
            MainAreaScreen.ProjectData found = null;
            for (File folder : imported) {
                // A list of linked files only means something on the device that made it: never follow someone else's.
                //noinspection ResultOfMethodCallIgnored
                new File(folder, MediaLinks.FILE_NAME).delete();
                MainAreaScreen.ProjectData project = null;
                if (found == null && new File(folder, Constants.DEFAULT_TIMELINE_FILENAME).isFile()) {
                    try {
                        project = MainAreaScreen.ProjectData.loadProperties(activity, folder.getPath());
                    } catch (RuntimeException e) {
                        // properties nobody can read
                    }
                }
                if (project != null && !project.isCreator()) found = project;
                else ProjectZip.deleteRecursively(folder);
            }
            if (found == null) throw new IOException(activity.getString(R.string.edit_template_no_project));
            return found;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
        }
    }

    private static void download(Activity activity, String link, File target, ProjectZip.Listener listener, ProjectZip.Cancellation cancel) throws IOException {
        String label = activity.getString(R.string.edit_template_downloading);
        listener.onProgress(0, label);
        OkHttpClient client = new OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build();
        try (Response response = client.newCall(new Request.Builder().url(link).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException(activity.getString(R.string.edit_template_http_error, response.code()));
            }
            long total = response.body().contentLength();
            byte[] buffer = new byte[128 * 1024];
            long done = 0, shown = 0;
            try (InputStream in = response.body().byteStream(); OutputStream out = new FileOutputStream(target)) {
                int n;
                while ((n = in.read(buffer)) > 0) {
                    if (cancel.isCancelled()) throw new ProjectZip.CancelledException();
                    out.write(buffer, 0, n);
                    done += n;
                    if (done - shown >= 512 * 1024) {
                        shown = done;
                        listener.onProgress(total > 0 ? (double) done / total : -1, label);
                    }
                }
            }
        }
    }
}

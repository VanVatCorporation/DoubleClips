package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.MediaLinks;
import com.vanvatcorporation.doubleclips.R;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Link media": opened when a project loads and some media it points at (see {@link MediaLinks}) is gone or has changed. Lists the lost
 * entries (name, where the file was last seen, duration) with an "x/y media linked" counter. Pick an entry and "Link media" to choose the
 * new file; with "Link media when selecting a folder" ticked, choose a folder instead and every lost entry whose file name is in it (or
 * below it) is linked at once. Cancel keeps the project open; the dialog comes back the next time it loads.
 */
public final class LinkMediaDialog {

    /** What the editor provides: the system pickers (their results come back through {@link #filePicked} / {@link #folderPicked}). */
    public interface Host {
        void pickMediaFile();

        void pickMediaFolder();
    }

    private final Activity activity;
    private final String projectPath;
    private final Host host;
    private final Runnable onChanged;
    private final List<MediaLinks.Link> lost;
    private final boolean[] linked;
    private int selected;
    private AlertDialog dialog;
    private LinearLayout rows;
    private TextView counter;
    private CheckBox folderMode;
    private boolean changed;

    private LinkMediaDialog(Activity activity, String projectPath, Host host, Runnable onChanged, List<MediaLinks.Link> lost) {
        this.activity = activity;
        this.projectPath = projectPath;
        this.host = host;
        this.onChanged = onChanged;
        this.lost = lost;
        this.linked = new boolean[lost.size()];
    }

    /** Opens the dialog when the project has lost media; returns it (to forward the picker results to), or null when nothing is lost. */
    public static LinkMediaDialog showIfNeeded(Activity activity, String projectPath, Host host, Runnable onChanged) {
        List<MediaLinks.Link> lost = MediaLinks.of(projectPath).lostLinks();
        if (lost.isEmpty()) return null;
        LinkMediaDialog d = new LinkMediaDialog(activity, projectPath, host, onChanged, lost);
        d.show();
        return d;
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private void show() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), 0);

        counter = new TextView(activity);
        counter.setPadding(0, 0, 0, dp(8));
        root.addView(counter);

        root.addView(row(activity.getString(R.string.link_media_col_name), activity.getString(R.string.link_media_col_path),
                activity.getString(R.string.link_media_col_duration), true, false, null));

        ScrollView scroll = new ScrollView(activity);
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(220)));

        folderMode = new CheckBox(activity);
        folderMode.setText(R.string.link_media_by_folder);
        root.addView(folderMode);

        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.link_media)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.link_media, null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (changed && onChanged != null) onChanged.run();
        });
        dialog.show();
        // Not the default positive handling: the dialog stays open after choosing a file.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (allLinked()) { dialog.dismiss(); return; }
            if (folderMode.isChecked()) host.pickMediaFolder();
            else if (selected >= 0) host.pickMediaFile();
        });
        refresh();
    }

    private boolean allLinked() {
        for (boolean b : linked) if (!b) return false;
        return true;
    }

    private int linkedCount() {
        int n = 0;
        for (boolean b : linked) if (b) n++;
        return n;
    }

    private void refresh() {
        counter.setText(activity.getString(R.string.link_media_count, linkedCount(), lost.size()));
        rows.removeAllViews();
        if (selected < 0 || (selected < linked.length && linked[selected])) selected = firstUnlinked();
        for (int i = 0; i < lost.size(); i++) {
            MediaLinks.Link l = lost.get(i);
            final int index = i;
            View r = row(l.name, linked[i] ? activity.getString(R.string.link_media_linked) : parentOf(l.path), duration(l.duration),
                    false, i == selected && !linked[i], () -> {
                        if (linked[index]) return;
                        selected = index;
                        refresh();
                    });
            rows.addView(r);
        }
        if (allLinked()) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(android.R.string.ok);
    }

    private int firstUnlinked() {
        for (int i = 0; i < linked.length; i++) if (!linked[i]) return i;
        return -1;
    }

    private static String parentOf(String path) {
        File parent = new File(path).getParentFile();
        return parent == null ? path : parent.getPath();
    }

    private static String duration(double seconds) {
        if (seconds <= 0) return "";
        int total = (int) Math.round(seconds);
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    private View row(String name, String path, String duration, boolean header, boolean selectedRow, Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(8), dp(6), dp(8));
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (selectedRow) row.setBackgroundColor(0x33888888);
        row.addView(cell(name, 2f, header));
        row.addView(cell(path, 3f, header));
        row.addView(cell(duration, 1f, header));
        if (onClick != null) row.setOnClickListener(v -> onClick.run());
        if (header) {
            TextView first = (TextView) row.getChildAt(0);
            first.setAlpha(0.7f);
            ((TextView) row.getChildAt(1)).setAlpha(0.7f);
            ((TextView) row.getChildAt(2)).setAlpha(0.7f);
        }
        return row;
    }

    private TextView cell(String text, float weight, boolean header) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setTextSize(header ? 12 : 13);
        if (header) t.setTypeface(null, Typeface.BOLD);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight));
        return t;
    }

    // ---- picker results ---------------------------------------------------------------------------------

    /** The file the user picked for the selected entry. */
    public void filePicked(Uri uri) {
        if (selected < 0 || selected >= lost.size() || uri == null) return;
        String path = MediaLinks.pathFromUri(activity, uri);
        if (path == null) {
            Toast.makeText(activity, R.string.link_media_no_path, Toast.LENGTH_LONG).show();
            return;
        }
        linkTo(selected, new File(path));
        refresh();
    }

    /** The folder the user picked: every lost entry whose file name is inside it (at any depth) is linked. */
    public void folderPicked(Uri tree) {
        String dir = MediaLinks.directoryFromTreeUri(tree);
        if (dir == null) {
            Toast.makeText(activity, R.string.link_media_no_path, Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(new File(dir), 0, files);
            activity.runOnUiThread(() -> {
                int found = 0;
                for (int i = 0; i < lost.size(); i++) {
                    if (linked[i]) continue;
                    String leaf = new File(lost.get(i).path).getName();
                    for (File f : files) {
                        if (f.getName().equalsIgnoreCase(leaf)) { linkTo(i, f); found++; break; }
                    }
                }
                if (found == 0) Toast.makeText(activity, R.string.link_media_none_found, Toast.LENGTH_LONG).show();
                refresh();
            });
        }, "link-media-search").start();
    }

    private static void walk(File dir, int depth, List<File> out) {
        if (depth > 8 || out.size() > 20000) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) walk(k, depth + 1, out);
            else out.add(k);
        }
    }

    private void linkTo(int index, File file) {
        MediaLinks.Link l = lost.get(index);
        MediaLinks.of(projectPath).relink(l.name, file, probeDuration(file));
        linked[index] = true;
        changed = true;
    }

    private static double probeDuration(File file) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getPath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d) / 1000.0;
        } catch (RuntimeException e) {
            return 0;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }
}

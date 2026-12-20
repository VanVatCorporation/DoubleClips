package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.live.LanFinder;
import com.vanvatcorporation.doubleclips.live.LanLink;
import com.vanvatcorporation.doubleclips.live.LiveRoom;

import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.List;

/** "Join on this network": the projects hosted nearby, or an address, and the code the host shows. Opens the editor on a copy of the project. */
public final class LanJoinDialog {
    /** Android 17: needed to reach other devices on the local network. The name is written out because the SDK we build with lacks it. */
    private static final String LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int FIRST_SDK_THAT_ASKS = 37;

    private final Context context;
    private final AlertDialog dialog;
    private final LinearLayout hosts;
    private final EditText address, code, name;
    private final TextView hostsHint, error;
    private LanFinder finder;
    private boolean closed, busy;

    public static void show(Context context) { new LanJoinDialog(context); }

    private LanJoinDialog(Context context) {
        this.context = context;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        hostsHint = text(R.string.lan_looking);
        box.addView(hostsHint);
        hosts = new LinearLayout(context);
        hosts.setOrientation(LinearLayout.VERTICAL);
        box.addView(hosts);
        address = field(box, R.string.lan_address, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("192.168.1.20:17650");
        code = field(box, R.string.lan_code, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name = field(box, R.string.lan_your_name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setText(LiveEditing.myName(context));
        name.setImeOptions(EditorInfo.IME_ACTION_DONE);
        error = text(R.string.lan_looking);
        error.setTextColor(0xFFD93025);
        error.setVisibility(View.GONE);
        box.addView(error);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(box);
        dialog = new MaterialAlertDialogBuilder(context).setTitle(R.string.lan_join).setView(scroll)
                .setPositiveButton(R.string.lan_join_button, null).setNegativeButton(android.R.string.cancel, null).create();
        dialog.setOnDismissListener(d -> { closed = true; if (finder != null) finder.stop(); });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> join());   // set here, so that it does not close the dialog
        allowedThenFind();
    }

    private int dp(int v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    private TextView text(int res) {
        TextView t = new TextView(context);
        t.setText(res);
        t.setPadding(0, dp(8), 0, dp(4));
        return t;
    }

    private EditText field(LinearLayout box, int label, int type) {
        box.addView(text(label));
        EditText e = new EditText(context);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setContentDescription(context.getString(label));
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private boolean allowed() {
        return Build.VERSION.SDK_INT < FIRST_SDK_THAT_ASKS || context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED;
    }

    private void allowedThenFind() {
        if (!allowed()) {
            Context c = context;
            while (c instanceof ContextWrapper && !(c instanceof Activity)) c = ((ContextWrapper) c).getBaseContext();
            if (c instanceof Activity) ((Activity) c).requestPermissions(new String[]{LOCAL_NETWORK}, 0);
            waitForAnswer();
            return;
        }
        finder = new LanFinder(context, this::showHosts);
        finder.start();
        hosts.postDelayed(() -> { if (!closed && hosts.getChildCount() == 0) hostsHint.setText(R.string.lan_none_found); }, 6000);
    }

    /** The Home screen is not told the answer: look again until it is yes or the dialog is closed. */
    private void waitForAnswer() {
        hosts.postDelayed(() -> { if (closed) return; if (allowed()) allowedThenFind(); else { hostsHint.setText(R.string.lan_not_allowed); waitForAnswer(); } }, 1000);
    }

    private void showHosts(List<LanFinder.Found> all) {
        hosts.removeAllViews();
        hostsHint.setText(all.isEmpty() ? R.string.lan_looking : R.string.lan_found);
        for (LanFinder.Found f : all) {
            Button b = new com.google.android.material.button.MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setText(f.host.isEmpty() ? f.project : f.project + "\n" + f.host);
            b.setAllCaps(false);
            b.setOnClickListener(v -> { address.setText(f.address); code.requestFocus(); });
            hosts.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void fail(int res) {
        error.setText(res);
        error.setVisibility(View.VISIBLE);
    }

    private void join() {
        if (busy) return;
        final String at = LanLink.address(address.getText().toString()), typed = code.getText().toString().trim(), me = LanLink.clean(name.getText().toString(), 40);
        if (at == null) { fail(R.string.lan_bad_address); return; }
        if (typed.isEmpty()) { fail(R.string.lan_no_code); return; }
        if (!me.isEmpty()) androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().putString("lan_name", me).apply();
        setBusy(true);
        error.setVisibility(View.GONE);
        new Thread(() -> {
            LanLink link = null;
            int problem = 0;
            try { link = LanLink.join(at, typed, me.isEmpty() ? "Android" : me); }
            catch (LanLink.Refused e) { problem = e.status == 401 ? R.string.lan_wrong_code : e.status == 429 ? R.string.lan_too_many : R.string.lan_unreachable; }
            catch (IOException e) { problem = R.string.lan_unreachable; }
            final LanLink in = link;
            final int why = problem;
            hosts.post(() -> {
                if (closed) return;
                setBusy(false);
                if (in == null) { fail(why); return; }
                MainAreaScreen.ProjectData project = copyOf(in);
                if (project == null) { fail(R.string.lan_no_space); return; }
                LiveEditing.joined(project.getProjectPath(), in);
                dialog.dismiss();
                MainAreaScreen.enterEditing(context, project);
            });
        }, "lan-join").start();
    }

    private void setBusy(boolean on) {
        busy = on;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!on);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(on ? R.string.lan_joining : R.string.lan_join_button);
    }

    /** The project on this phone that is a copy of the hosted one, or a new empty one for it. */
    private MainAreaScreen.ProjectData copyOf(LanLink link) {
        File root = new File(Constants.DEFAULT_PROJECT_DIRECTORY(context));
        File[] all = root.listFiles();
        if (all != null) for (File f : all) {
            if (!f.isDirectory() || !link.id.equals(LiveRoom.linkedId(f))) continue;
            MainAreaScreen.ProjectData p = MainAreaScreen.ProjectData.loadProperties(context, f.getAbsolutePath());
            if (p != null && !p.isCreator()) return p;
        }
        String title = link.project.replaceAll("[\\\\/:*?\"<>|]", "_").replaceFirst("^\\.+", "").trim();
        if (title.getBytes(java.nio.charset.Charset.forName("UTF-8")).length > 200) title = title.substring(0, 50);   // a folder's name holds 255 bytes
        if (title.isEmpty()) title = "Live";
        File dir = new File(root, title);
        for (int n = 1; dir.exists() && n < 1000; n++) dir = new File(root, title + " (" + n + ")");
        if (!dir.mkdirs()) return null;
        new File(dir, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY).mkdirs();
        new File(dir, Constants.DEFAULT_CLIP_TEMP_DIRECTORY + "/frames").mkdirs();
        try { LiveRoom.link(dir, link); }
        catch (IOException e) { IOHelper.deleteDir(dir.getAbsolutePath()); return null; }
        MainAreaScreen.ProjectData p = new MainAreaScreen.ProjectData(dir.getAbsolutePath(), dir.getName(), new Date().getTime(), 0, 0);
        p.version = com.vanvatcorporation.doubleclips.BuildConfig.VERSION_NAME;
        p.savePropertiesAtProject(context);
        return p;
    }
}

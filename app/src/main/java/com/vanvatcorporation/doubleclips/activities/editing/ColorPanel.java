package com.vanvatcorporation.doubleclips.activities.editing;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SweepGradient;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vanvatcorporation.doubleclips.ColorGrade;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.VideoFrameReader;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.impl.RulerSliderView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The Adjust panel (toolbar: Adjust), CapCut's: Basic, HSL, Curves, Color wheel and Mask, all kept in the clip's {@link ColorGrade}. A
 * drag shows in the preview at once; letting go makes ONE undo step. The same panel as Desktop's ColorSection and iOS's ColorPanel.
 */
public final class ColorPanel {

    /** What the panel needs from the editor. */
    public interface Host {
        PanelClips clips();
        default EditingActivity.Clip selectedClip() { return clips().shown(); }
        float currentTime();
        int frameRate();
        /** Every clip of the project. */
        List<EditingActivity.Clip> projectClips();
        String projectPath();
        void requestRender();
        /** Records (and runs) one undo step. */
        void edited(String name, List<EditingActivity.Clip> clips, Runnable redo, Runnable undo);
        void pickFile(String type, Consumer<Uri> then);
        void startColorPick(EditingActivity.Clip clip, ChromaEditController.ColorPick pick);
        void cancelColorPick();
        void message(int stringRes);
    }

    private interface Set { void to(ColorGrade g, float value); }
    private interface Work<T> { T run() throws Exception; }

    private static final int ACCENT = 0xFF8B5CF6, DARK = 0xFF17171C;
    private static final int[] PAGES = {R.string.color_basic, R.string.color_hsl, R.string.color_curves, R.string.color_wheel, R.string.color_mask};
    private static final int[] HUES = {0xFFEF4444, 0xFFF97316, 0xFFEAB308, 0xFF22C55E, 0xFF06B6D4, 0xFF3B82F6, 0xFF8B5CF6, 0xFFEC4899};
    private static final int[] CURVES = {0xFFFFFFFF, 0xFFF87171, 0xFF4ADE80, 0xFF60A5FA};
    private static final Gson GSON = new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create();

    private final PanelScreen panel;
    private final Host host;
    private final Context context;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** What follows the playhead while the panel is open (keyframed sliders). */
    private final List<Runnable> followers = new ArrayList<>();
    private EditingActivity.Clip shown;
    /** The clip a drag is showing its unfinished grade on, and what it had before. */
    private EditingActivity.Clip liveClip;
    private ColorGrade liveBefore;
    private int page, hue, channel, pickedPoint = -1;
    private boolean logWheels, picking;

    public ColorPanel(PanelScreen panel, Host host) {
        this.panel = panel;
        this.host = host;
        this.context = panel.getContext();
        panel.title.setText(R.string.color_adjust);
        panel.onClose.add(this::letGo);
    }

    public static boolean supports(EditingActivity.Clip clip) {
        return clip != null && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.IMAGE);
    }

    public void open() {
        if (!supports(host.selectedClip())) {
            host.message(R.string.color_pick_clip);
            return;
        }
        host.clips().forget();
        panel.open();
        refresh();
    }

    public void onSelectionChanged() {
        if (!panel.isOpen() || host.selectedClip() == shown && !host.clips().several()) return;
        letGo();
        if (supports(host.selectedClip())) refresh(); else panel.close();
    }

    public void onPlayheadMoved() {
        if (panel.isOpen() && liveClip == null) for (Runnable r : followers) r.run();
    }

    /** Nothing is left half done: a drag's unfinished look goes back, a waiting eyedropper stops. */
    private void letGo() {
        if (picking) { picking = false; host.cancelColorPick(); }
        if (liveClip != null) {
            liveClip.colorGrade = liveBefore;
            liveClip = null;
            host.requestRender();
        }
    }

    public void refresh() {
        if (!panel.isOpen() || host.clips().busy()) return;
        EditingActivity.Clip clip = host.selectedClip();
        if (!supports(clip)) return;
        if (clip != shown) { shown = clip; pickedPoint = -1; }
        followers.clear();
        LinearLayout box = panel.content;
        box.removeAllViews();
        ColorGrade g = now(clip);
        LinearLayout pages = strip(box);
        for (int i = 0; i < PAGES.length; i++) {
            final int p = i;
            pages.addView(choice(PAGES[i], i == page, () -> { page = p; refresh(); }));
        }
        SwitchMaterial on = toggle(R.string.color_show, g.enabled && !mixed(x -> x.isNeutral() ? null : x.enabled), v -> edit(clip, v ? "Show Adjustments" : "Hide Adjustments", x -> x.enabled = v));
        on.setEnabled(host.clips().any(c -> c.colorGrade != null));
        box.addView(on);
        switch (page) {
            case 0: basic(box, clip, g); break;
            case 1: hsl(box, clip, g); break;
            case 2: curves(box, clip, g); break;
            case 3: wheels(box, clip, g); break;
            default: mask(box, clip, g); break;
        }
        footer(box, clip);
    }

    // ---- changing the clip -----------------------------------------------------------------------

    private static ColorGrade now(EditingActivity.Clip clip) { return clip.colorGrade == null ? new ColorGrade() : ColorGrade.copy(clip.colorGrade); }

    private double local(EditingActivity.Clip clip) { return Math.max(0, Math.min(clip.duration, host.currentTime() - clip.startTime)); }
    private boolean inside(EditingActivity.Clip c) { return host.currentTime() >= c.startTime && host.currentTime() <= c.startTime + c.duration; }
    private double near() { return 0.5 / Math.max(1, host.frameRate()); }

    private void live(EditingActivity.Clip clip, Consumer<ColorGrade> change) {
        if (liveClip != clip) {
            letGo();
            liveClip = clip;
            liveBefore = clip.colorGrade;
        }
        ColorGrade g = liveBefore == null ? new ColorGrade() : ColorGrade.copy(liveBefore);
        change.accept(g);
        clip.colorGrade = g;
        host.requestRender();
    }

    private void edit(EditingActivity.Clip clip, String name, Consumer<ColorGrade> change) {
        if (liveClip == clip) { clip.colorGrade = liveBefore; liveClip = null; }
        host.clips().each(() -> {
            EditingActivity.Clip c = host.selectedClip();
            ColorGrade made = now(c);
            change.accept(made);
            put(Collections.singletonList(c), name, made.isNeutral() ? null : made);
        });
        if (host.clips().several()) refresh();
    }

    private boolean mixed(Function<ColorGrade, ?> value) { return host.clips().mixed(c -> value.apply(now(c))); }

    /** The clips' number, NaN ("-") while they differ; {@code value} gives null for a grade that has none. */
    private float number(Function<ColorGrade, Float> value) { return host.clips().number(c -> value.apply(now(c))); }

    /** One undo step that gives these clips this grade. */
    private void put(List<EditingActivity.Clip> clips, String name, ColorGrade grade) {
        Map<EditingActivity.Clip, ColorGrade> before = new LinkedHashMap<>();
        for (EditingActivity.Clip c : clips) if (!ColorGrade.same(c.colorGrade, grade)) before.put(c, ColorGrade.copy(c.colorGrade));
        if (before.isEmpty()) { refresh(); host.requestRender(); return; }
        ColorGrade after = ColorGrade.copy(grade);
        host.edited(name, new ArrayList<>(before.keySet()), () -> {
            for (EditingActivity.Clip c : before.keySet()) c.colorGrade = ColorGrade.copy(after);
        }, () -> {
            for (Map.Entry<EditingActivity.Clip, ColorGrade> e : before.entrySet()) e.getKey().colorGrade = ColorGrade.copy(e.getValue());
        });
    }

    // ---- basic -----------------------------------------------------------------------------------

    private void basic(LinearLayout box, EditingActivity.Clip clip, ColorGrade g) {
        box.addView(toggle(R.string.color_auto, g.auto != null && !mixed(x -> x.auto != null), v -> {
            if (!v) edit(clip, "Remove Auto Adjust", x -> x.auto = null);
            else pictures(c -> c.colorGrade == null || c.colorGrade.auto == null, found -> edit(clip, "Auto Adjust", x -> {
                int[] px = found.get(host.selectedClip());   // worked out from each clip's own picture
                if (px != null) x.auto = ColorGrade.autoFor(now(host.selectedClip()).before("auto", px), 80);
            }));
        }));
        if (g.auto != null) box.addView(slider(clip, R.string.color_intensity, 0, 100, x -> x.auto == null ? null : x.auto[0], "Auto Adjust Amount", (x, v) -> { if (x.auto != null) x.auto[0] = v; }));

        LinearLayout match = row();
        match.addView(label(R.string.color_match), weight());
        MaterialButton pick = button(R.string.color_pick_picture);
        pick.setOnClickListener(v -> matchMenu(clip));
        match.addView(pick);
        if (g.match != null) match.addView(button(R.string.color_remove, () -> edit(clip, "Remove Color Match", x -> x.match = null)));
        box.addView(match);
        if (g.match != null) box.addView(slider(clip, R.string.color_intensity, 0, 100, x -> x.match == null ? null : x.match[0], "Color Match Amount", (x, v) -> { if (x.match != null) x.match[0] = v; }));

        box.addView(toggle(R.string.color_balance, g.balance != null && !mixed(x -> x.balance != null), v -> {
            if (!v) edit(clip, "Remove Color Correction", x -> x.balance = null);
            else pictures(c -> c.colorGrade == null || c.colorGrade.balance == null, found -> edit(clip, "Color Correction", x -> {
                int[] px = found.get(host.selectedClip());
                if (px != null) x.balance = ColorGrade.balanceFor(now(host.selectedClip()).before("balance", px), 80);
            }));
        }));
        if (g.balance != null) box.addView(slider(clip, R.string.color_intensity, 0, 100, x -> x.balance == null ? null : x.balance[0], "Color Correction Amount", (x, v) -> { if (x.balance != null) x.balance[0] = v; }));

        box.addView(toggle(R.string.color_hdr, g.hdr != null && !mixed(x -> x.hdr != null), v -> edit(clip, v ? "Convert HDR" : "Remove HDR Conversion", x -> { if (v != (x.hdr != null)) x.hdr = v ? new ColorGrade.Hdr() : null; })));
        if (g.hdr != null) {
            final boolean hdrs = mixed(x -> x.hdr == null ? null : x.hdr.from);
            LinearLayout from = strip(box);
            from.addView(choice("HLG → Rec. 709", !hdrs && "hlg".equals(g.hdr.from), () -> edit(clip, "HDR Color Space", x -> { if (x.hdr != null) x.hdr.from = "hlg"; })));
            from.addView(choice("PQ → Rec. 709", !hdrs && "pq".equals(g.hdr.from), () -> edit(clip, "HDR Color Space", x -> { if (x.hdr != null) x.hdr.from = "pq"; })));
            box.addView(slider(clip, R.string.color_opacity, 0, 100, x -> x.hdr == null ? null : (float) x.hdr.opacity, "HDR Opacity", (x, v) -> { if (x.hdr != null) x.hdr.opacity = v; }));
            box.addView(slider(clip, R.string.color_nits, 200, 4000, x -> x.hdr == null ? null : (float) x.hdr.nits, "HDR Peak Brightness", (x, v) -> { if (x.hdr != null) x.hdr.nits = v; }));
        }

        LinearLayout lut = row();
        TextView title = label(0);
        title.setText(g.lut == null ? "LUT" : "LUT: " + (mixed(x -> x.lut == null ? "" : x.lut.name) ? "-" : g.lut.name));
        lut.addView(title, weight());
        lut.addView(button(R.string.color_import_cube, () -> host.pickFile("*/*", uri -> background(() -> readCube(uri), made -> {
            if (made == null) host.message(R.string.color_bad_cube); else edit(clip, "Import LUT", x -> x.lut = made);
        }))));
        if (g.lut != null) lut.addView(button(R.string.color_remove, () -> edit(clip, "Remove LUT", x -> x.lut = null)));
        box.addView(lut);
        if (g.lut != null) {
            box.addView(slider(clip, R.string.color_intensity, 0, 100, x -> x.lut == null ? null : (float) x.lut.amount, "LUT Intensity", (x, v) -> { if (x.lut != null) x.lut.amount = v; }));
            box.addView(toggle(R.string.color_skin, g.lut.protectSkin && !mixed(x -> x.lut == null ? null : x.lut.protectSkin), v -> edit(clip, "Protect Skin Tone", x -> { if (x.lut != null) x.lut.protectSkin = v; })));
        }
        int[] names = {R.string.color_temp, R.string.color_tint, R.string.color_saturation, R.string.color_exposure, R.string.color_contrast,
                R.string.color_highlight, R.string.color_shadow, R.string.color_whites, R.string.color_blacks, R.string.color_brilliance,
                R.string.color_sharpen, R.string.color_clarity, R.string.color_particles, R.string.color_fade, R.string.color_vignette};
        for (int i = 0; i < names.length; i++) box.addView(keyed(clip, ColorGrade.SLIDERS[i], names[i], g));
    }

    private ColorGrade.Lut readCube(Uri uri) throws IOException {
        String name = "LUT";
        try (android.database.Cursor c = context.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0).replaceAll("(?i)\\.cube$", "");
        }
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            return in == null ? null : ColorGrade.readCube(name, new String(readAll(in, 40_000_000), StandardCharsets.UTF_8));
        }
    }

    private void matchMenu(EditingActivity.Clip clip) {
        List<String> names = new ArrayList<>();
        List<EditingActivity.Clip> others = new ArrayList<>();
        names.add(context.getString(R.string.color_import_picture));
        for (EditingActivity.Clip c : host.projectClips()) if (c != clip && supports(c)) {
            others.add(c);
            names.add(String.format(Locale.US, "%s  (%.1fs)", c.getClipName(), c.startTime));
        }
        Consumer<int[]> take = ref -> pictures(c -> true, found -> edit(clip, "Color Match", x -> {
            int[] own = found.get(host.selectedClip());
            if (own != null) x.match = ColorGrade.matchFor(now(host.selectedClip()).before("match", own), ref, 80);
        }));
        new AlertDialog.Builder(context).setTitle(R.string.color_match).setItems(names.toArray(new String[0]), (d, i) -> {
            if (i > 0) {
                EditingActivity.Clip c = others.get(i - 1);
                pictureAt(c, inside(c) ? local(c) : c.duration / 2, take);
            } else {
                host.pickFile("image/*", uri -> background(() -> {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    try (InputStream in = context.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
                    o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 320);
                    o.inJustDecodeBounds = false;
                    try (InputStream in = context.getContentResolver().openInputStream(uri)) { return pixels(BitmapFactory.decodeStream(in, null, o)); }
                }, px -> { if (px == null) host.message(R.string.color_no_picture); else take.accept(px); }));
            }
        }).show();
    }

    // ---- HSL -------------------------------------------------------------------------------------

    private void hsl(LinearLayout box, EditingActivity.Clip clip, ColorGrade g) {
        LinearLayout dots = strip(box);
        for (int i = 0; i < 8; i++) {
            final int h = i;
            View dot = new View(context);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(HUES[i]);
            d.setStroke(dp(3), i == hue ? primary() : 0);
            dot.setBackground(d);
            dot.setContentDescription(ColorGrade.HUES[i]);
            dot.setOnClickListener(v -> { hue = h; refresh(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(34), dp(34));
            p.setMargins(dp(4), dp(4), dp(4), dp(4));
            dots.addView(dot, p);
        }
        dots.addView(button(R.string.color_pick, () -> pick(clip, argb -> {
            float[] hsv = new float[3];
            Color.colorToHSV(argb, hsv);
            float[] places = {0, 30, 60, 120, 180, 240, 280, 320, 360};
            int best = 0;
            for (int i = 1; i < 9; i++) if (Math.abs(places[i] - hsv[0]) < Math.abs(places[best] - hsv[0])) best = i;
            hue = best % 8;
            refresh();
        })));
        int[] names = {R.string.color_hue, R.string.color_saturation, R.string.color_brightness};
        String[] undo = {"HSL Hue", "HSL Saturation", "HSL Brightness"};
        for (int i = 0; i < 3; i++) {
            final int at = hue * 3 + i;
            box.addView(slider(clip, names[i], -100, 100, x -> x.hsl == null ? 0f : x.hsl[at], undo[i], (x, v) -> {
                if (x.hsl == null) x.hsl = new float[24];
                x.hsl[at] = v;
            }));
        }
        LinearLayout r = strip(box);
        r.addView(button(R.string.color_reset_one, () -> edit(clip, "Reset HSL Color", x -> { if (x.hsl != null) for (int i = 0; i < 3; i++) x.hsl[hue * 3 + i] = 0; })));
        r.addView(button(R.string.color_reset_all, () -> edit(clip, "Reset HSL", x -> x.hsl = null)));
    }

    private void pick(EditingActivity.Clip clip, java.util.function.IntConsumer take) {
        picking = true;
        host.startColorPick(clip, new ChromaEditController.ColorPick() {
            @Override public void onPicked(int argb) { picking = false; if (host.selectedClip() == clip) take.accept(argb); }
            @Override public void onCancelled() { picking = false; }
        });
    }

    // ---- curves ----------------------------------------------------------------------------------

    static float[] points(ColorGrade g, int channel) {
        float[] p = g.curves == null || channel >= g.curves.length ? null : g.curves[channel];
        return p == null || p.length < 4 ? new float[]{0, 0, 1, 1} : p.clone();
    }

    static void setPoints(ColorGrade g, int channel, float[] p) {
        float[][] c = new float[4][];
        for (int i = 0; i < 4; i++) c[i] = g.curves != null && i < g.curves.length && g.curves[i] != null ? g.curves[i] : new float[0];
        c[channel] = Arrays.equals(p, new float[]{0, 0, 1, 1}) ? new float[0] : p;
        g.curves = c;
    }

    private void curves(LinearLayout box, EditingActivity.Clip clip, ColorGrade g) {
        int[] names = {R.string.color_luma, R.string.color_red, R.string.color_green, R.string.color_blue};
        LinearLayout channels = strip(box);
        for (int i = 0; i < 4; i++) {
            final int c = i;
            channels.addView(choice(names[i], i == channel, () -> { channel = c; pickedPoint = -1; refresh(); }));
        }
        if (mixed(x -> Arrays.toString(points(x, channel)))) box.addView(label(R.string.several_differ));
        CurveView graph = new CurveView(clip, points(g, channel));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(260), dp(260));
        p.gravity = Gravity.CENTER_HORIZONTAL;
        p.topMargin = dp(6);
        box.addView(graph, p);
        box.addView(label(R.string.color_curve_hint));
        LinearLayout r = strip(box);
        r.addView(button(R.string.color_pick, () -> pick(clip, argb -> {
            float red = Color.red(argb) / 255f, green = Color.green(argb) / 255f, blue = Color.blue(argb) / 255f;
            float tone = channel == 0 ? 0.299f * red + 0.587f * green + 0.114f * blue : channel == 1 ? red : channel == 2 ? green : blue;
            float[][] pts = {points(now(clip), channel)};
            int at = insert(pts, tone, ColorGrade.curveTable(pts[0], 256)[Math.round(tone * 255)]);
            if (at < 0) return;
            pickedPoint = at;
            edit(clip, "Add Curve Point", x -> setPoints(x, channel, pts[0]));
        })));
        MaterialButton delete = button(R.string.color_delete_point, () -> graph.delete(pickedPoint));
        delete.setEnabled(pickedPoint > 0 && pickedPoint < graph.pts[0].length / 2 - 1);
        graph.delete = delete;
        r.addView(delete);
        r.addView(button(R.string.color_reset, () -> { pickedPoint = -1; edit(clip, "Reset Curve", x -> setPoints(x, channel, new float[0])); }));
        r.addView(button(R.string.color_reset_all, () -> { pickedPoint = -1; edit(clip, "Reset Curves", x -> x.curves = null); }));
    }

    /** Adds a point; its index, or -1 when it would sit on another one. */
    static int insert(float[][] pts, float x, float y) {
        float[] p = pts[0];
        int n = p.length / 2, at = 0;
        while (at < n && p[at * 2] < x) at++;
        if (n >= 16 || at < n && p[at * 2] - x < 0.02f || at > 0 && x - p[at * 2 - 2] < 0.02f) return -1;
        float[] out = new float[p.length + 2];
        System.arraycopy(p, 0, out, 0, at * 2);
        out[at * 2] = x;
        out[at * 2 + 1] = y;
        System.arraycopy(p, at * 2, out, at * 2 + 2, p.length - at * 2);
        pts[0] = out;
        return at;
    }

    private final class CurveView extends View {
        final EditingActivity.Clip clip;
        final float[][] pts;
        View delete;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean dragging, changed;
        private long lastTap;

        CurveView(EditingActivity.Clip clip, float[] points) {
            super(context);
            this.clip = clip;
            pts = new float[][]{points};
        }

        private float px(float x) { return dp(10) + x * (getWidth() - dp(20)); }
        private float py(float y) { return dp(10) + (1 - y) * (getHeight() - dp(20)); }
        private float x(float p) { return Math.max(0, Math.min(1, (p - dp(10)) / Math.max(1, getWidth() - dp(20)))); }
        private float y(float p) { return Math.max(0, Math.min(1, 1 - (p - dp(10)) / Math.max(1, getHeight() - dp(20)))); }

        void delete(int i) {
            float[] p = pts[0];
            if (i <= 0 || i >= p.length / 2 - 1) return;
            float[] out = new float[p.length - 2];
            System.arraycopy(p, 0, out, 0, i * 2);
            System.arraycopy(p, i * 2 + 2, out, i * 2, out.length - i * 2);
            pickedPoint = -1;
            edit(clip, "Delete Curve Point", g -> setPoints(g, channel, out));
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    getParent().requestDisallowInterceptTouchEvent(true);   // the panel scrolls otherwise
                    int best = -1;
                    double near = dp(26);
                    for (int i = 0; i < pts[0].length / 2; i++) {
                        double d = Math.hypot(px(pts[0][i * 2]) - e.getX(), py(pts[0][i * 2 + 1]) - e.getY());
                        if (d < near) { near = d; best = i; }
                    }
                    boolean again = best >= 0 && best == pickedPoint && e.getEventTime() - lastTap < 350;
                    lastTap = e.getEventTime();
                    if (again) { delete(best); return true; }
                    changed = false;
                    if (best < 0) {
                        best = insert(pts, x(e.getX()), y(e.getY()));
                        changed = best >= 0;
                        lastTap = 0;
                    }
                    pickedPoint = best;
                    dragging = best >= 0;
                    if (delete != null) delete.setEnabled(best > 0 && best < pts[0].length / 2 - 1);
                    if (changed) live(clip, g -> setPoints(g, channel, pts[0].clone()));
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return true;
                    float[] p = pts[0];
                    int i = pickedPoint, n = p.length / 2;
                    float low = i == 0 ? 0 : p[i * 2 - 2] + 0.02f, high = i == n - 1 ? 1 : p[i * 2 + 2] - 0.02f;
                    float nx = Math.max(low, Math.min(high, x(e.getX()))), ny = y(e.getY());
                    if (!changed && Math.hypot(px(nx) - px(p[i * 2]), py(ny) - py(p[i * 2 + 1])) < dp(5)) return true;
                    changed = true;
                    p[i * 2] = nx;
                    p[i * 2 + 1] = ny;
                    live(clip, g -> setPoints(g, channel, pts[0].clone()));
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (dragging && changed) edit(clip, "Change Curve", g -> setPoints(g, channel, pts[0].clone()));
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    letGo();
                    refresh();
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(DARK);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(10), dp(10), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(0x4D808080);
            for (int i = 0; i <= 4; i++) {
                c.drawLine(px(i / 4f), py(0), px(i / 4f), py(1), paint);
                c.drawLine(px(0), py(i / 4f), px(1), py(i / 4f), paint);
            }
            c.drawLine(px(0), py(0), px(1), py(1), paint);
            float[] t = ColorGrade.curveTable(pts[0], 128);
            Path path = new Path();
            for (int i = 0; i < t.length; i++) if (i == 0) path.moveTo(px(0), py(t[0])); else path.lineTo(px(i / 127f), py(t[i]));
            paint.setColor(CURVES[channel]);
            paint.setStrokeWidth(dp(2));
            c.drawPath(path, paint);
            for (int i = 0; i < pts[0].length / 2; i++) {
                float x = px(pts[0][i * 2]), y = py(pts[0][i * 2 + 1]), r = dp(i == pickedPoint ? 8 : 6);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(i == pickedPoint ? ACCENT : CURVES[channel]);
                c.drawCircle(x, y, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(x, y, r, paint);
            }
        }
    }

    // ---- colour wheels ---------------------------------------------------------------------------

    private void wheels(LinearLayout box, EditingActivity.Clip clip, ColorGrade g) {
        LinearLayout kinds = strip(box);
        kinds.addView(choice(R.string.color_primary, !logWheels, () -> { logWheels = false; refresh(); }));
        kinds.addView(choice(R.string.color_log, logWheels, () -> { logWheels = true; refresh(); }));
        int[] names = logWheels ? new int[]{R.string.color_shadows, R.string.color_middle_tone, R.string.color_highlights, R.string.color_offset}
                : new int[]{R.string.color_shadows, R.string.color_middle_grey, R.string.color_tint, R.string.color_offset};
        final boolean log = logWheels;
        if (mixed(x -> { float[] a = log ? x.log : x.primary; return Arrays.toString(a == null ? new float[16] : a); })) box.addView(label(R.string.several_differ));
        float[] v = log ? g.log : g.primary;
        for (int i = 0; i < 4; i += 2) {
            LinearLayout r = row();
            for (int k = i; k < i + 2; k++) r.addView(wheel(clip, names[k], k, log, v == null ? new float[16] : v), weight());
            box.addView(r);
        }
        box.addView(slider(clip, R.string.color_intensity, 0, 100, x -> (float) x.wheels, "Color Wheel Intensity", (x, a) -> x.wheels = a));
        strip(box).addView(button(R.string.color_reset_all, () -> edit(clip, "Reset Color Wheels", x -> { if (log) x.log = null; else x.primary = null; })));
    }

    private View wheel(EditingActivity.Clip clip, int title, int index, boolean log, float[] all) {
        final float[] now = Arrays.copyOfRange(all, index * 4, index * 4 + 4);
        final Consumer<ColorGrade> set = x -> {
            float[] v = log ? x.log : x.primary;
            if (v == null) { v = new float[16]; if (log) x.log = v; else x.primary = v; }
            System.arraycopy(now, 0, v, index * 4, 4);
        };
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView name = label(title);
        name.setGravity(Gravity.CENTER);
        TextView numbers = label(0);
        numbers.setTextSize(11f);
        numbers.setGravity(Gravity.CENTER);
        Runnable tell = () -> numbers.setText(String.format(Locale.US, "%.2f  %.2f  %.2f", now[0], now[1], now[2]));
        tell.run();
        box.addView(name);
        box.addView(new WheelView(now, () -> { tell.run(); live(clip, set); }, () -> edit(clip, "Color Wheel", set)), new LinearLayout.LayoutParams(dp(132), dp(132)));
        RulerSliderView light = new RulerSliderView(context);
        light.setContentDescription(context.getString(R.string.color_brightness));
        light.setRange(-100, 100);
        light.setValue(now[3] * 100);
        light.setListener(new RulerSliderView.Listener() {
            @Override public void onStart() {}
            @Override public void onChanging(float value) { now[3] = Math.round(value) / 100f; live(clip, set); }
            @Override public void onCommit(float value) { now[3] = Math.round(value) / 100f; edit(clip, "Color Wheel Brightness", set); }
        });
        box.addView(light, new LinearLayout.LayoutParams(dp(132), dp(36)));
        box.addView(numbers);
        box.addView(button(R.string.color_reset, () -> { Arrays.fill(now, 0); edit(clip, "Reset Color Wheel", set); }));
        return box;
    }

    /** Red to the right, green and blue a third of a turn on each: how far the dot is pushed is how strong the colour is. */
    private final class WheelView extends View {
        private final float[] rgb;
        private final Runnable moving, done;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean moved;

        WheelView(float[] rgb, Runnable moving, Runnable done) {
            super(context);
            this.rgb = rgb;
            this.moving = moving;
            this.done = done;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float mid = getWidth() / 2f, radius = mid - dp(18);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    moved = true;
                    double x = (e.getX() - mid) / radius, y = (mid - e.getY()) / radius, far = Math.hypot(x, y);
                    if (far > 1) { x /= far; y /= far; }
                    if (far < 0.06) { x = 0; y = 0; }   // easy to hit the middle again
                    rgb[0] = (float) x;
                    rgb[1] = (float) (-x / 2 + y * Math.sqrt(3) / 2);
                    rgb[2] = (float) (-x / 2 - y * Math.sqrt(3) / 2);
                    invalidate();
                    moving.run();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (moved) done.run();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    letGo();
                    refresh();
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float mid = getWidth() / 2f, radius = mid - dp(6), dot = mid - dp(18);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(DARK);
            c.drawCircle(mid, mid, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(6));
            paint.setShader(new SweepGradient(mid, mid, new int[]{0xFFF43F3F, 0xFFF43FF4, 0xFF3F3FF4, 0xFF3FF4F4, 0xFF3FF43F, 0xFFF4F43F, 0xFFF43F3F}, null));
            c.drawCircle(mid, mid, radius, paint);
            paint.setShader(null);
            paint.setStrokeWidth(dp(1));
            paint.setColor(0x80808080);
            c.drawLine(mid - dp(7), mid, mid + dp(7), mid, paint);
            c.drawLine(mid, mid - dp(7), mid, mid + dp(7), paint);
            float x = mid + (2 * rgb[0] - rgb[1] - rgb[2]) / 3 * dot, y = mid - (float) ((rgb[1] - rgb[2]) / Math.sqrt(3)) * dot;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, dp(7), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(ACCENT);
            c.drawCircle(x, y, dp(7), paint);
        }
    }

    // ---- mask ------------------------------------------------------------------------------------

    private void mask(LinearLayout box, EditingActivity.Clip clip, ColorGrade g) {
        box.addView(label(R.string.color_mask_hint));
        final boolean kindsDiffer = mixed(x -> x.mask == null ? 0 : x.mask.kind());
        LinearLayout kinds = strip(box);
        kinds.addView(choice(R.string.color_none, !kindsDiffer && g.mask == null, () -> edit(clip, "Remove Adjust Mask", x -> x.mask = null)));
        int[] names = {R.string.color_linear, R.string.color_mirror, R.string.color_circle, R.string.color_rectangle};
        for (int i = 0; i < 4; i++) {
            String type = ColorGrade.Mask.TYPES[i];
            kinds.addView(choice(names[i], !kindsDiffer && g.mask != null && g.mask.kind() == i + 1, () -> edit(clip, "Adjust Mask", x -> {
                if (x.mask == null) x.mask = new ColorGrade.Mask();
                x.mask.type = type;
            })));
        }
        ColorGrade.Mask m = g.mask;
        if (m == null) return;
        box.addView(slider(clip, R.string.color_x, 0, 100, x -> x.mask == null ? null : x.mask.x * 100, "Adjust Mask Position", (x, v) -> { if (x.mask != null) x.mask.x = v / 100; }));
        box.addView(slider(clip, R.string.color_y, 0, 100, x -> x.mask == null ? null : x.mask.y * 100, "Adjust Mask Position", (x, v) -> { if (x.mask != null) x.mask.y = v / 100; }));
        if (m.kind() >= 3) box.addView(slider(clip, R.string.color_width, 1, 200, x -> x.mask == null ? null : x.mask.w * 100, "Adjust Mask Size", (x, v) -> { if (x.mask != null) x.mask.w = v / 100; }));
        if (m.kind() >= 2) box.addView(slider(clip, R.string.color_height, 1, 200, x -> x.mask == null ? null : x.mask.h * 100, "Adjust Mask Size", (x, v) -> { if (x.mask != null) x.mask.h = v / 100; }));
        box.addView(slider(clip, R.string.color_rotation, -180, 180, x -> x.mask == null ? null : (float) x.mask.rotation, "Adjust Mask Rotation", (x, v) -> { if (x.mask != null) x.mask.rotation = v; }));
        box.addView(slider(clip, R.string.color_feather, 0, 100, x -> x.mask == null ? null : (float) x.mask.feather, "Adjust Mask Feather", (x, v) -> { if (x.mask != null) x.mask.feather = v; }));
        box.addView(toggle(R.string.color_invert, m.invert && !mixed(x -> x.mask == null ? null : x.mask.invert), v -> edit(clip, "Invert Adjust Mask", x -> { if (x.mask != null) x.mask.invert = v; })));
    }

    // ---- apply to all, presets -------------------------------------------------------------------

    private void footer(LinearLayout box, EditingActivity.Clip clip) {
        View line = new View(context);
        line.setBackgroundColor(0x33808080);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        p.topMargin = dp(12);
        box.addView(line, p);
        LinearLayout r = strip(box);
        MaterialButton all = button(R.string.color_apply_all, () -> {
            List<EditingActivity.Clip> clips = new ArrayList<>();
            for (EditingActivity.Clip c : host.projectClips()) if (supports(c)) clips.add(c);
            put(clips, "Apply Adjustments To All", clip.colorGrade);
        });
        MaterialButton save = button(R.string.color_save_preset, () -> {
            EditText name = new EditText(context);
            name.setHint(R.string.color_name);
            name.setSingleLine(true);
            new AlertDialog.Builder(context).setTitle(R.string.color_save_preset).setView(name)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        String n = name.getText().toString().trim();
                        if (n.isEmpty() || clip.colorGrade == null) return;
                        try {
                            savePreset(n, clip.colorGrade.frozenAt(local(clip)));
                            refresh();
                        } catch (IOException e) {
                            host.message(R.string.color_preset_not_saved);
                        }
                    }).show();
        });
        MaterialButton presets = button(R.string.color_presets, () -> presetMenu(clip));
        MaterialButton reset = button(R.string.color_reset_adjust, () -> put(host.clips().all(), "Reset Adjustments", null));
        for (MaterialButton b : new MaterialButton[]{all, save, reset}) b.setEnabled(clip.colorGrade != null);
        reset.setEnabled(host.clips().any(c -> c.colorGrade != null));
        if (host.clips().several()) all.setVisibility(View.GONE);   // whose adjustments would it be?
        presets.setEnabled(!presetFiles().isEmpty());
        for (MaterialButton b : new MaterialButton[]{all, save, presets, reset}) r.addView(b);
    }

    private void presetMenu(EditingActivity.Clip clip) {
        List<File> files = presetFiles();
        String[] names = new String[files.size()];
        for (int i = 0; i < names.length; i++) names[i] = files.get(i).getName().replaceAll("\\.json$", "");
        new AlertDialog.Builder(context).setTitle(R.string.color_presets).setItems(names, (d, i) ->
                new AlertDialog.Builder(context).setTitle(names[i])
                        .setNegativeButton(R.string.color_delete, (q, w) -> { files.get(i).delete(); refresh(); })
                        .setPositiveButton(android.R.string.ok, (q, w) -> {
                            try (InputStream in = new FileInputStream(files.get(i))) {
                                ColorGrade g = GSON.fromJson(new String(readAll(in, 4_000_000), StandardCharsets.UTF_8), ColorGrade.class);
                                if (g == null) throw new IOException("empty");
                                put(host.clips().all(), "Preset " + names[i], g);
                            } catch (IOException | RuntimeException e) {
                                host.message(R.string.color_preset_bad);
                            }
                        }).show()).show();
    }

    private File presetFolder() { return new File(context.getFilesDir(), "color-presets"); }

    private List<File> presetFiles() {
        File[] files = presetFolder().listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return Collections.emptyList();
        Arrays.sort(files);
        return Arrays.asList(files);
    }

    private void savePreset(String name, ColorGrade grade) throws IOException {
        File dir = presetFolder();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
        try (FileOutputStream out = new FileOutputStream(new File(dir, name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_") + ".json"))) {
            out.write(GSON.toJson(grade).getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- pictures to look at ---------------------------------------------------------------------

    private <T> void background(Work<T> work, Consumer<T> then) {
        new Thread(() -> {
            T made = null;
            try {
                made = work.run();
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("ColorPanel", "Adjust", e);
            }
            final T result = made;
            ui.post(() -> then.accept(result));
        }, "adjust").start();
    }

    /** The picture of every selected clip that {@code wanted} says; one that can't be read is left out. */
    private void pictures(Predicate<EditingActivity.Clip> wanted, Consumer<Map<EditingActivity.Clip, int[]>> then) {
        List<EditingActivity.Clip> clips = host.clips().all();
        clips.removeIf(c -> !wanted.test(c));
        nextPicture(clips, 0, new java.util.IdentityHashMap<>(), then);
    }

    private void nextPicture(List<EditingActivity.Clip> clips, int at, Map<EditingActivity.Clip, int[]> found, Consumer<Map<EditingActivity.Clip, int[]>> then) {
        if (at >= clips.size()) {
            if (!found.isEmpty()) then.accept(found);
            else { host.message(R.string.color_no_picture); refresh(); }
            return;
        }
        EditingActivity.Clip c = clips.get(at);
        read(c, inside(c) || clips.size() == 1 ? local(c) : c.duration / 2, px -> {
            if (px != null) found.put(c, px);
            nextPicture(clips, at + 1, found, then);
        });
    }

    /** A small copy of what the clip's own footage shows at a clip-local time; says so when it can't be read. */
    private void pictureAt(EditingActivity.Clip clip, double at, Consumer<int[]> then) {
        read(clip, at, px -> {
            if (px != null) then.accept(px);
            else { host.message(R.string.color_no_picture); refresh(); }
        });
    }

    private void read(EditingActivity.Clip clip, double at, Consumer<int[]> then) {
        final String path = clip.getAbsolutePath(host.projectPath());
        final double source = clip.playsBackwards() ? clip.originalDuration - clip.endClipTrim - clip.timeMap().sourceOffset(at)
                : clip.startClipTrim + clip.timeMap().sourceOffset(at);
        final Context app = context.getApplicationContext();
        background(() -> {
            if (clip.type == EditingActivity.ClipType.IMAGE) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, o);
                o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 320);
                o.inJustDecodeBounds = false;
                return pixels(BitmapFactory.decodeFile(path, o));
            }
            final int[] out = new int[160 * 90];
            int got = VideoFrameReader.read(app, path, Math.max(0, (int) Math.floor(source * VideoFrameReader.FPS)), 1, 160, 90, (i, rgb) -> {
                for (int k = 0; k < out.length; k++) out[k] = 0xff000000 | (rgb[k * 3] & 255) << 16 | (rgb[k * 3 + 1] & 255) << 8 | rgb[k * 3 + 2] & 255;
                return false;
            });
            return got > 0 ? out : null;
        }, then);
    }

    private static int[] pixels(Bitmap b) {
        if (b == null) return null;
        int[] all = new int[b.getWidth() * b.getHeight()];
        b.getPixels(all, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        int n = 0;
        for (int p : all) if (p >>> 24 > 127) all[n++] = p;   // what can't be seen has no say
        return n == 0 ? null : Arrays.copyOf(all, n);
    }

    private static byte[] readAll(InputStream in, int most) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] part = new byte[16384];
        for (int n; (n = in.read(part)) > 0; ) {
            out.write(part, 0, n);
            if (out.size() > most) throw new IOException("too large");
        }
        return out.toByteArray();
    }

    // ---- views -----------------------------------------------------------------------------------

    /** A slider that can be keyframed: name, reset, ruler, number and the keyframe diamond. */
    private View keyed(EditingActivity.Clip clip, String key, int title, ColorGrade g) {
        Row r = new Row(clip, title, ColorGrade.min(key), 100, host.clips().number(c -> now(c).at(key, local(c))), "Change " + ColorGrade.title(key), (x, v) -> {
            EditingActivity.Clip c = host.selectedClip();   // each clip at its own time; a keyed one takes part only under the playhead
            if (c == clip || !x.isKeyed(key) || inside(c)) x.change(key, local(c), v, near());
        });
        if (host.clips().any(c -> now(c).get(key) != 0 || now(c).isKeyed(key))) {
            TextView reset = new TextView(context);
            reset.setText("↺");
            reset.setTextSize(18f);
            reset.setGravity(Gravity.CENTER);
            reset.setTextColor(primary());
            reset.setContentDescription(context.getString(R.string.color_reset));
            reset.setOnClickListener(v -> edit(clip, "Reset " + ColorGrade.title(key), x -> x.reset(key)));
            r.head.addView(reset, new LinearLayout.LayoutParams(dp(40), dp(28)));
        }
        ImageView diamond = new ImageView(context);
        diamond.setPadding(dp(5), dp(5), dp(5), dp(5));
        diamond.setOnClickListener(v -> {
            host.clips().toggleKeys(this::inside, c -> now(c).keyAt(key, local(c), near()) >= 0, () -> edit(clip, ColorGrade.title(key) + " Keyframe", x -> {
                double at = local(host.selectedClip());
                int i = x.keyAt(key, at, near());
                if (i >= 0) x.removeKey(key, i); else x.putKey(key, at, x.at(key, at), near());
            }));
            refresh();
        });
        r.line.addView(diamond, new LinearLayout.LayoutParams(dp(36), dp(36)));
        Runnable state = () -> {
            ClipEditSpecificAreaScreen.KeyMode mode = host.clips().keyMode(this::inside, c -> !now(c).isKeyed(key) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                    : now(c).keyAt(key, local(c), near()) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY : ClipEditSpecificAreaScreen.KeyMode.ANIMATED);
            boolean keyed = mode != ClipEditSpecificAreaScreen.KeyMode.OFF, here = host.clips().any(this::inside);
            diamond.setImageResource(mode == ClipEditSpecificAreaScreen.KeyMode.ON_KEY ? R.drawable.ic_key_on : keyed ? R.drawable.ic_key_animated : R.drawable.ic_key_off);
            diamond.setImageTintList(ColorStateList.valueOf(keyed ? context.getColor(R.color.keyframe_active) : secondary()));
            diamond.setEnabled(here);
            diamond.setAlpha(here ? 1f : 0.3f);
            if (keyed) r.show(host.clips().number(c -> now(c).at(key, local(c))));
        };
        state.run();
        followers.add(state);
        return r.view;
    }

    private View slider(EditingActivity.Clip clip, int title, float min, float max, Function<ColorGrade, Float> value, String undo, Set set) {
        return new Row(clip, title, min, max, number(value), undo, set).view;
    }

    private final class Row {
        final LinearLayout view, head, line;
        final RulerSliderView ruler;
        final EditText number;
        private final float min, max;
        /** What the box said before anyone typed. */
        private String said;

        Row(EditingActivity.Clip clip, int title, float min, float max, float value, String undo, Set set) {
            this.min = min;
            this.max = max;
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.VERTICAL);
            head = row();
            head.setPadding(0, 0, 0, 0);
            head.setMinimumHeight(dp(28));
            head.addView(label(title), weight());
            line = row();
            line.setPadding(0, 0, 0, 0);
            ruler = new RulerSliderView(context);
            ruler.setContentDescription(context.getString(title));
            ruler.setRange(min, max);
            number = new EditText(context);
            number.setBackground(null);
            number.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            number.setSingleLine(true);
            number.setTextSize(14f);
            number.setTextColor(primary());
            number.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
            number.setImeOptions(EditorInfo.IME_ACTION_DONE);
            number.setSelectAllOnFocus(true);
            show(value);
            ruler.setListener(new RulerSliderView.Listener() {
                @Override public void onStart() {}
                @Override public void onChanging(float v) {
                    number.setText(String.valueOf(Math.round(v)));
                    live(clip, x -> set.to(x, Math.round(v)));
                }
                @Override public void onCommit(float v) { said = String.valueOf(Math.round(v)); edit(clip, undo, x -> set.to(x, Math.round(v))); }
            });
            Runnable typed = () -> {
                try {
                    int v = Math.round(Math.max(min, Math.min(max, Integer.parseInt(number.getText().toString().trim()))));
                    if (!String.valueOf(v).equals(said)) { show(v); edit(clip, undo, x -> set.to(x, v)); }
                } catch (NumberFormatException ignored) { /* not a number: the value stays */ }
                number.setText(said);
            };
            number.setOnEditorActionListener((v, action, event) -> {
                if (action == EditorInfo.IME_ACTION_DONE) number.clearFocus();
                return false;
            });
            number.setOnFocusChangeListener((v, has) -> { if (!has && number.isAttachedToWindow()) typed.run(); });
            line.addView(ruler, new LinearLayout.LayoutParams(0, dp(40), 1f));
            line.addView(number, new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
            view.addView(head);
            view.addView(line);
        }

        void show(float v) {
            PanelClips.show(ruler, number, v, min, max, n -> String.valueOf(Math.round(n)));
            said = Float.isNaN(v) ? "-" : String.valueOf(Math.round(v));
        }
    }

    private SwitchMaterial toggle(int title, boolean on, Consumer<Boolean> change) {
        SwitchMaterial s = new SwitchMaterial(context);
        s.setText(title);
        s.setTextColor(primary());
        s.setChecked(on);
        s.setOnClickListener(v -> change.accept(s.isChecked()));
        return s;
    }

    private MaterialButton choice(int text, boolean on, Runnable click) { return choice(context.getString(text), on, click); }

    private MaterialButton choice(String text, boolean on, Runnable click) {
        MaterialButton b = button(0, () -> { if (!on) click.run(); });
        b.setText(text);
        if (on) {
            b.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
            b.setTextColor(0xFFFFFFFF);
        }
        b.setSelected(on);
        return b;
    }

    private MaterialButton button(int text, Runnable click) {
        MaterialButton b = button(text);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private MaterialButton button(int text) {
        MaterialButton b = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        if (text != 0) b.setText(text);
        b.setTextSize(12f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setInsetTop(dp(2));
        b.setInsetBottom(dp(2));
        b.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        p.setMarginEnd(dp(6));
        b.setLayoutParams(p);
        return b;
    }

    /** A row that scrolls sideways, added to the box. */
    private LinearLayout strip(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout r = row();
        scroll.addView(r);
        parent.addView(scroll);
        return r;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(context);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        return r;
    }

    private static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); }

    private TextView label(int text) {
        TextView t = new TextView(context);
        if (text != 0) t.setText(text);
        t.setTextSize(13f);
        t.setTextColor(primary());
        return t;
    }

    private int primary() { return themed(android.R.attr.textColorPrimary); }
    private int secondary() { return themed(android.R.attr.textColorSecondary); }

    private int themed(int attr) {
        TypedArray a = context.obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFFFFFFFF);
        a.recycle();
        return c;
    }

    private int dp(float v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }
}

package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.SpeedCurve;
import com.vanvatcorporation.doubleclips.SpeedCurveKeys;
import com.vanvatcorporation.doubleclips.VelocityEffect;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.Locale;
import java.util.Objects;

/**
 * The Speed curve panel (toolbar: Speed), CapCut's Speed > Curve: the presets, the curve with points to drag and,
 * for video, the velocity effects that come and go with the curve. The curve is the clip's Speed keyframes (see {@link SpeedCurve});
 * every change is one undo step.
 */
public final class SpeedPanel {

    /** What the panel needs from the editor. */
    public interface Host {
        PanelClips clips();
        default EditingActivity.Clip selectedClip() { return clips().shown(); }
        float currentTime();
        int frameRate();
        /** Runs {@code change} on the clip as one undo step that also covers its keyframes, length, optical flow and velocity effect. */
        void edit(String name, EditingActivity.Clip clip, Runnable change);
        void message(int stringRes);
    }

    private static final int ACCENT = 0xFF8B5CF6, DARK = 0xFF17171C;

    private final PanelScreen panel;
    private final Host host;
    private final Context context;
    private EditingActivity.Clip shown;
    private int picked = -1;
    private Graph graph;

    public SpeedPanel(PanelScreen panel, Host host) {
        this.panel = panel;
        this.host = host;
        this.context = panel.getContext();
        panel.title.setText(R.string.speed_curve);
    }

    public static boolean supports(EditingActivity.Clip clip) {
        return clip != null && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.AUDIO) && clip.originalDuration > 0;
    }

    public void open() {
        if (!supports(host.selectedClip())) {
            host.message(R.string.speed_pick_clip);
            return;
        }
        host.clips().forget();
        panel.open();
        refresh();
    }

    public void onSelectionChanged() {
        if (!panel.isOpen()) return;
        if (supports(host.selectedClip())) refresh(); else panel.close();
    }

    public void onPlayheadMoved() {
        if (panel.isOpen() && graph != null) graph.invalidate();
    }

    /** Builds the panel again for the selected clip as it is now. */
    public void refresh() {
        if (!panel.isOpen() || host.clips().busy()) return;
        final EditingActivity.Clip clip = host.selectedClip();
        if (!supports(clip)) return;
        if (clip != shown) { shown = clip; picked = -1; }
        LinearLayout content = panel.content;
        content.removeAllViews();
        final SpeedCurve now = SpeedCurveKeys.read(clip);
        final boolean curves = host.clips().mixed(c -> { SpeedCurve s = SpeedCurveKeys.read(c); return s == null ? "none" : s.presetId(); });
        final boolean velocities = host.clips().mixed(c -> c.type != EditingActivity.ClipType.VIDEO ? null : String.valueOf(c.velocityEffect));
        String active = curves ? "-" : now == null ? "none" : now.presetId();

        LinearLayout tiles = strip(content);
        tiles.addView(tile(context.getString(R.string.speed_none), new CurvePicture(context, null), "none".equals(active), () -> {
            if (now != null || curves) commit(clip, "Remove Speed Curve", null);
        }));
        for (String id : SpeedCurve.presetIds()) {
            tiles.addView(tile(context.getString(presetName(id)), new CurvePicture(context, SpeedCurve.preset(id)), id.equals(active), () -> {
                if (!"custom".equals(id) || now == null || curves) commit(clip, "Speed Curve " + SpeedCurve.title(id), SpeedCurve.preset(id));
            }));
        }

        graph = null;
        if (now != null) {
            if (host.clips().several()) content.addView(text(context.getString(R.string.several_speed_curve), 12, false));
            LinearLayout info = row();
            TextView duration = text("", 12, false), value = text("", 12, false);
            info.addView(duration, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(value);
            content.addView(info);
            MaterialButton add = button(R.string.speed_add_point), remove = button(R.string.speed_delete_point), reset = button(R.string.speed_reset);
            graph = new Graph(context, clip, now, duration, value, remove);
            content.addView(graph, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)));
            LinearLayout buttons = row();
            for (MaterialButton b : new MaterialButton[]{add, remove, reset}) {
                buttons.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            content.addView(buttons);
            final Graph g = graph;
            add.setOnClickListener(v -> g.addAtPlayhead());
            remove.setOnClickListener(v -> g.removePicked());
            reset.setOnClickListener(v -> commit(clip, "Reset Speed Curve", SpeedCurve.preset("custom")));
        }

        EditingActivity.Clip video = null;
        for (EditingActivity.Clip c : host.clips().all()) if (video == null && c.type == EditingActivity.ClipType.VIDEO) video = c;
        if (video == null) return;
        final String velocity = video.velocityEffect;

        content.addView(text(context.getString(R.string.velocity_effects), 15, true));
        LinearLayout looks = strip(content);
        looks.addView(tile(context.getString(R.string.speed_none), new CurvePicture(context, null), !velocities && !VelocityEffect.known(velocity), () -> setVelocity(null)));
        for (String id : VelocityEffect.IDS) {
            looks.addView(tile(context.getString(velocityName(id)), new VelocitySample(context, id), !velocities && id.equals(velocity), () -> setVelocity(id)));
        }
        if (clip.timeMap().isIdentity()) content.addView(text(context.getString(R.string.velocity_needs_curve), 12, false));
    }

    // ---- edits -----------------------------------------------------------------------------------

    private void commit(EditingActivity.Clip clip, String name, SpeedCurve curve) {
        if (!name.contains("Point") && !name.startsWith("Edit")) picked = -1;
        host.clips().each(() -> {
            EditingActivity.Clip c = host.selectedClip();
            host.edit(name, c, () -> SpeedCurveKeys.write(c, curve, host.frameRate()));
        });
        refresh();
    }

    private void setVelocity(String id) {
        host.clips().each(() -> {
            EditingActivity.Clip c = host.selectedClip();
            if (c.type != EditingActivity.ClipType.VIDEO || Objects.equals(c.velocityEffect, id)) return;
            host.edit("Velocity Effect " + VelocityEffect.title(id), c, () -> c.velocityEffect = id);
        });
        refresh();
    }

    // ---- the curve -------------------------------------------------------------------------------

    private final class Graph extends View {
        private final EditingActivity.Clip clip;
        private final SpeedCurve curve;
        private final double footage;
        private final TextView duration, value;
        private final View remove;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int dragging = -1;
        private boolean moved;
        private long lastTap;
        private float downX, downY;

        Graph(Context c, EditingActivity.Clip clip, SpeedCurve curve, TextView duration, TextView value, View remove) {
            super(c);
            this.clip = clip;
            this.curve = curve;
            this.duration = duration;
            this.value = value;
            this.remove = remove;
            this.footage = SpeedCurveKeys.footage(clip);
            if (picked >= curve.count()) picked = -1;
            describe();
        }

        void addAtPlayhead() { add((float) curve.footageAt(host.currentTime() - clip.startTime, footage)); }

        private void add(float x) {
            int at = curve.add(x);
            if (at < 0) return;
            picked = at;
            commit(clip, "Add Speed Point", curve);
        }

        void removePicked() {
            if (!curve.remove(picked)) return;
            picked = -1;
            commit(clip, "Delete Speed Point", curve);
        }

        private float pad() { return dp(14); }
        private float px(double x) { return (float) (pad() + x * (getWidth() - 2 * pad())); }
        private float py(double h) { return (float) (getHeight() - pad() - h * (getHeight() - 2 * pad())); }
        private float toX(float p) { return Math.max(0, Math.min(1, (p - pad()) / Math.max(1, getWidth() - 2 * pad()))); }

        private void describe() {
            duration.setText(context.getString(R.string.speed_duration, footage, curve.playedSeconds(footage)));
            value.setText(picked >= 0 ? String.format(Locale.US, "%.1fx", curve.y(picked)) : "");
            remove.setEnabled(picked > 0 && picked < curve.count() - 1);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = e.getX();
                    downY = e.getY();
                    dragging = -1;
                    double near = dp(28);
                    for (int i = 0; i < curve.count(); i++) {
                        double d = Math.hypot(px(curve.x(i)) - e.getX(), py(SpeedCurve.toGraph(curve.y(i))) - e.getY());
                        if (d < near) { near = d; dragging = i; }
                    }
                    picked = dragging;
                    moved = false;
                    if (dragging >= 0) getParent().requestDisallowInterceptTouchEvent(true);   // the panel scrolls otherwise
                    describe();
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (dragging < 0) return true;
                    if (!moved && Math.hypot(e.getX() - downX, e.getY() - downY) < dp(4)) return true;
                    moved = true;
                    float speed = SpeedCurve.fromGraph((getHeight() - pad() - e.getY()) / (getHeight() - 2 * pad()));
                    if (Math.abs(SpeedCurve.toGraph(speed) - 0.5f) < 0.02f) speed = 1f;   // easy to hit 1x
                    curve.move(dragging, toX(e.getX()), speed);
                    describe();
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    boolean change = moved && dragging >= 0;
                    boolean onPoint = dragging >= 0;
                    dragging = -1;
                    if (change) {
                        commit(clip, "Edit Speed Curve", curve);
                    } else {
                        long now = e.getEventTime();
                        if (now - lastTap < 350) {
                            lastTap = 0;
                            if (onPoint) removePicked(); else add(toX(e.getX()));
                        } else {
                            lastTap = now;
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    dragging = -1;
                    if (moved) refresh();   // take the half-made change back
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            paint.setPathEffect(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(DARK);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(10), dp(10), paint);
            paint.setTextSize(dp(10));
            for (float s : new float[]{0.1f, 1f, 10f}) {
                float y = py(SpeedCurve.toGraph(s));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(0x59808080);
                paint.setPathEffect(s == 1f ? new DashPathEffect(new float[]{dp(4), dp(4)}, 0) : null);
                c.drawLine(pad(), y, getWidth() - pad(), y, paint);
                paint.setPathEffect(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFB0B0B0);
                c.drawText((s < 1 ? "0.1" : String.valueOf((int) s)) + "x", pad() + dp(3), s == 10f ? y + dp(12) : y - dp(4), paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            double local = host.currentTime() - clip.startTime;
            if (dragging < 0 && local >= 0 && local <= clip.duration) {
                paint.setColor(0xFFFFFFFF);
                float x = px(curve.footageAt(local, footage));
                c.drawLine(x, dp(4), x, getHeight() - dp(4), paint);
            }
            paint.setColor(ACCENT);
            paint.setStrokeWidth(dp(2));
            float[] line = curve.line(24);
            Path path = new Path();
            for (int i = 0; i < line.length; i += 2) {
                if (i == 0) path.moveTo(px(line[i]), py(line[i + 1])); else path.lineTo(px(line[i]), py(line[i + 1]));
            }
            c.drawPath(path, paint);
            for (int i = 0; i < curve.count(); i++) {
                float x = px(curve.x(i)), y = py(SpeedCurve.toGraph(curve.y(i))), r = dp(i == picked ? 8 : 6);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(i == picked ? ACCENT : 0xFFFFFFFF);
                c.drawCircle(x, y, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(i == picked ? 0xFFFFFFFF : ACCENT);
                c.drawCircle(x, y, r, paint);
            }
        }
    }

    // ---- small pictures --------------------------------------------------------------------------

    private static final class CurvePicture extends View {
        private final float[] line;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CurvePicture(Context c, SpeedCurve curve) {
            super(c);
            line = curve == null ? null : curve.line(12);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(DARK);
            c.drawRoundRect(0, 0, w, h, 6 * d, 6 * d, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * d);
            if (line == null) {
                paint.setColor(0xFF9A9A9A);
                float r = h * 0.22f, q = r * 0.707f;
                c.drawCircle(w / 2, h / 2, r, paint);
                c.drawLine(w / 2 - q, h / 2 + q, w / 2 + q, h / 2 - q, paint);
                return;
            }
            paint.setColor(ACCENT);
            Path p = new Path();
            for (int i = 0; i < line.length; i += 2) {
                float x = w * (0.1f + 0.8f * line[i]), y = h * (0.88f - 0.76f * line[i + 1]);
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            c.drawPath(p, paint);
        }
    }

    /** A little landscape with the look at its strongest, playing over a speed ramp while the finger is on it. */
    private static final class VelocitySample extends View {
        private static final int[][] COLORS = {{0xFF3B82F6, 0xFFFDBA74}, {0xFF166534, 0xFF052E16}};
        private final String id;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        VelocitySample(Context c, String id) {
            super(c);
            this.id = id;
            setLayerType(LAYER_TYPE_SOFTWARE, null);   // for the blur
        }

        /** 1x, up to 5x around 0.8 s, and back. */
        private static double ramp(double t) { double d = (t - 0.8) / 0.28; return 1 + 4 * Math.exp(-d * d); }

        @Override
        protected void onDraw(Canvas c) {
            double t = (System.currentTimeMillis() % 1600) / 1000.0;
            com.vanvatcorporation.doubleclips.ClipAnimationFrame f = VelocityEffect.frame(id, VelocitySample::ramp, t);
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
            m.setSaturation(f.saturation());
            double a = Math.toRadians(f.hueDegrees()), cos = Math.cos(a), sin = Math.sin(a);
            m.postConcat(new android.graphics.ColorMatrix(new float[]{
                    (float) (0.213 + cos * 0.787 - sin * 0.213), (float) (0.715 - cos * 0.715 - sin * 0.715), (float) (0.072 - cos * 0.072 + sin * 0.928), 0, 0,
                    (float) (0.213 - cos * 0.213 + sin * 0.143), (float) (0.715 + cos * 0.285 + sin * 0.140), (float) (0.072 - cos * 0.072 - sin * 0.283), 0, 0,
                    (float) (0.213 - cos * 0.213 - sin * 0.787), (float) (0.715 - cos * 0.715 + sin * 0.715), (float) (0.072 + cos * 0.928 + sin * 0.072), 0, 0,
                    0, 0, 0, 1, 0}));
            float e = f.exposure() * (1 - f.whiteMix()), white = 255 * f.whiteMix();
            m.postConcat(new android.graphics.ColorMatrix(new float[]{e, 0, 0, 0, white, 0, e, 0, 0, white, 0, 0, e, 0, white, 0, 0, 0, 1, 0}));
            paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(m));
            float blur = f.blurWidthFraction() * 160 * d + f.motionBlurWidthFraction() * 60 * d
                    + f.get(com.vanvatcorporation.doubleclips.ClipAnimation.Channel.ZOOM_BLUR) * 12 * d;
            paint.setMaskFilter(blur > 0.5f ? new android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL) : null);
            float k = f.get(com.vanvatcorporation.doubleclips.ClipAnimation.Channel.PAN_SCALE);
            c.save();
            c.clipRect(0, 0, w, h);
            c.translate(w * (0.5f + f.get(com.vanvatcorporation.doubleclips.ClipAnimation.Channel.PAN_X)), h * (0.5f + f.get(com.vanvatcorporation.doubleclips.ClipAnimation.Channel.PAN_Y)));
            c.scale(k, k);
            c.translate(-w / 2, -h / 2);
            for (int i = 0; i < 2; i++) {
                float top = i == 0 ? 0 : h * 0.62f, bottom = i == 0 ? h * 0.62f : h;
                paint.setShader(new android.graphics.LinearGradient(0, top, 0, bottom, COLORS[i][0], COLORS[i][1], android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(-w * 0.1f, i == 0 ? -h * 0.1f : top, w * 1.1f, i == 0 ? bottom : h * 1.1f, paint);
            }
            paint.setShader(null);
            paint.setColor(0xFFFEF08A);
            c.drawCircle(w * 0.72f, h * 0.33f, h * 0.14f, paint);
            paint.setColor(0xFFF87171);
            c.drawRect(w * 0.2f, h * 0.36f, w * 0.38f, h * 0.78f, paint);
            c.restore();
            if (isShown()) postInvalidateDelayed(40);
        }
    }

    // ---- views -----------------------------------------------------------------------------------

    private static int presetName(String id) {
        switch (id) {
            case "montage": return R.string.speed_montage;
            case "hero": return R.string.speed_hero;
            case "bullet": return R.string.speed_bullet;
            case "jumpcut": return R.string.speed_jump_cut;
            case "flashin": return R.string.speed_flash_in;
            case "flashout": return R.string.speed_flash_out;
            default: return R.string.speed_custom;
        }
    }

    private static int velocityName(String id) {
        switch (id) {
            case "flash": return R.string.velocity_flash;
            case "blurshake": return R.string.velocity_blur_shake;
            case "fadeblur": return R.string.velocity_fade_blur;
            case "retrozoom": return R.string.velocity_retro_zoom;
            default: return R.string.velocity_rainbow;
        }
    }

    /** A row of tiles that scrolls sideways, added to the content. */
    private LinearLayout strip(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tiles = row();
        scroll.addView(tiles);
        parent.addView(scroll);
        return tiles;
    }

    private View tile(String title, View picture, boolean on, Runnable click) {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(4), dp(4), dp(4), dp(4));
        v.addView(picture, new LinearLayout.LayoutParams(dp(84), dp(50)));
        TextView t = text(title, 12, false);
        t.setGravity(Gravity.CENTER);
        v.addView(t);
        GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(dp(10));
        border.setStroke(dp(2), on ? ACCENT : 0);
        v.setBackground(border);
        v.setContentDescription(title);
        v.setOnClickListener(x -> click.run());
        return v;
    }

    private MaterialButton button(int text) {
        MaterialButton b = new MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setTextSize(12f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(context);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        return r;
    }

    private TextView text(String s, float size, boolean bold) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(size);
        if (bold) {
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
            t.setPadding(0, dp(14), 0, dp(4));
        }
        TypedArray a = context.obtainStyledAttributes(new int[]{bold ? android.R.attr.textColorPrimary : android.R.attr.textColorSecondary});
        t.setTextColor(a.getColor(0, 0xFFFFFFFF));
        a.recycle();
        return t;
    }

    private int dp(float v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }
}

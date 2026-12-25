package com.vanvatcorporation.doubleclips.activities.editing;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.CropBox;
import com.vanvatcorporation.doubleclips.FrameFill;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.Locale;
import java.util.TreeSet;

/**
 * Crop / Zoom / Pan of ONE clip, full screen (the CyberLink PowerDirector window): the clip's picture with a box that is the part the
 * clip shows. Drag the box to pan, a corner or a side to resize it, the round knob above it to turn it, pinch to zoom; it snaps like the
 * preview's handles. With "Maintain aspect ratio" the box keeps its shape; without it any shape can be cut out, and the clip shows that
 * part undistorted inside its frame on the canvas, which never changes. KEYFRAMABLE: the time bar has the keyframes of the crop (all its
 * numbers together); once there is one,
 * every edit at a time writes a keyframe there. The caller takes a snapshot before and restores it on Cancel, or records one undo
 * step on OK.
 */
public final class ClipCropWindow {
    /** What the window needs from the editor. */
    public interface Host {
        /** The crop changed: draw the preview again. */
        void changed();
        /** Closed: {@code ok} true = keep (the caller records the undo step), false = put everything back. */
        void closed(boolean ok);
        int frameRate();
        /** The setting "Snap to guides". */
        boolean snaps();
        /** The editor's keyframe easing for a new key. */
        EditingActivity.EasingType easing();
    }

    private static final ValueType[] TYPES = {ValueType.CropZoom, ValueType.CropRatio, ValueType.CropRot, ValueType.CropPanX, ValueType.CropPanY};

    private final Context context;
    private final EditingActivity.Clip clip;
    private final String projectPath;
    private final Host host;

    private float localTime;
    private boolean busy;
    private int token;
    private BoxView box;
    private SeekBar timeBar;
    private KeyBar keyBar;
    private TextView timeLabel;
    private EditText xField, yField, zoomField, rotField;
    private CheckBox keep;
    private Button addKey, removeKey;

    public ClipCropWindow(Context context, EditingActivity.Clip clip, String projectPath, float globalTime, Host host) {
        this.context = context;
        this.clip = clip;
        this.projectPath = projectPath;
        this.host = host;
        float t = globalTime - clip.startTime;
        this.localTime = t >= 0 && t <= clip.duration ? t : 0f;
    }

    // ---- values -------------------------------------------------------------------------------------------------------

    private float globalTime() { return clip.startTime + localTime; }

    private float value(ValueType t) { return clip.keyframes.getValueAtTime(clip, globalTime(), t); }

    private boolean animated() {
        for (ValueType t : TYPES) if (clip.keyframes.isAnimated(t)) return true;
        return false;
    }

    private boolean keyHere() {
        for (ValueType t : TYPES) if (clip.keyframes.keyframeIndex(localTime, t) >= 0) return true;
        return false;
    }

    private TreeSet<Float> keyTimes() {
        TreeSet<Float> times = new TreeSet<>();
        for (EditingActivity.Keyframe k : clip.keyframes.keyframes) {
            for (ValueType t : TYPES) if (k.animates(t)) { times.add(k.getLocalTime()); break; }
        }
        return times;
    }

    /** The crop at the shown time, on a picture drawn {@code w} x {@code h}. */
    private CropBox crop(double w, double h) {
        return CropBox.of(w, h, FrameFill.of(clip), value(ValueType.CropZoom), value(ValueType.CropRatio), value(ValueType.CropRot),
                value(ValueType.CropPanX), value(ValueType.CropPanY));
    }

    private CropBox crop() { return crop(FrameFill.pictureAspect(clip), 1); }

    /** Writes the box at the shown time: a keyframe there when the crop is keyframed, else the clip's own values. */
    private void write(CropBox b) {
        float[] v = {(float) b.zoom(), (float) b.ratio(), (float) b.rot, (float) b.panX(), (float) b.panY()};
        if (animated()) setKeys(v); else setStatic(v);
        host.changed();
    }

    /** {@code v}: one number for each of {@link #TYPES}. */
    private void setKeys(float[] v) {
        for (int i = 0; i < TYPES.length; i++) clip.keyframes.setKey(TYPES[i], localTime, v[i], clip, host.frameRate(), host.easing());
    }

    private void setStatic(float[] v) {
        for (int i = 0; i < TYPES.length; i++) clip.videoProperties.setValue(v[i], TYPES[i]);
    }

    private float[] shownNumbers() {
        float[] v = new float[TYPES.length];
        for (int i = 0; i < v.length; i++) v[i] = value(TYPES[i]);
        return v;
    }

    /** The box at another zoom, with its shape, turn and pan. */
    private void zoomTo(double zoom) {
        write(zoomed(crop(), zoom).panned(value(ValueType.CropPanX), value(ValueType.CropPanY)));
        refresh(false);
    }

    private static CropBox zoomed(CropBox b, double zoom) { return b.scaled(b.zoom() / Math.max(0.05, Math.min(CropBox.MAX_ZOOM, zoom))); }

    // ---- window -------------------------------------------------------------------------------------------------------

    public void show() {
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final boolean[] ok = {false};

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0B0B);

        // top bar
        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(8), dp(8), dp(8));
        Button cancel = textButton(context.getString(android.R.string.cancel));
        TextView title = new TextView(context);
        title.setText(R.string.crop_zoom_pan);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setGravity(Gravity.CENTER);
        Button done = textButton(context.getString(android.R.string.ok));
        top.addView(cancel);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(done);
        root.addView(top);

        box = new BoxView(context);
        root.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // time bar + keys
        timeBar = new SeekBar(context);
        timeBar.setMax(1000);
        timeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                if (!fromUser || busy) return;
                localTime = clip.duration * p / 1000f;
                refresh(true);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        keyBar = new KeyBar(context);
        timeLabel = new TextView(context);
        timeLabel.setTextColor(Color.LTGRAY);
        timeLabel.setTextSize(12);
        Button prev = textButton("\u25C0\u25C7"), next = textButton("\u25C7\u25B6");
        addKey = textButton("\u25C7+");
        removeKey = textButton("\u25C7\u2212");
        prev.setContentDescription(context.getString(R.string.crop_key_prev));
        next.setContentDescription(context.getString(R.string.crop_key_next));
        addKey.setContentDescription(context.getString(R.string.crop_key_add));
        removeKey.setContentDescription(context.getString(R.string.crop_key_remove));
        prev.setOnClickListener(v -> { Float k = keyTimes().lower(localTime - 0.0005f); if (k != null) goTo(k); });
        next.setOnClickListener(v -> { Float k = keyTimes().higher(localTime + 0.0005f); if (k != null) goTo(k); });
        addKey.setOnClickListener(v -> {
            setKeys(shownNumbers());
            host.changed();
            refresh(false);
        });
        removeKey.setOnClickListener(v -> {
            float[] shown = shownNumbers();
            for (ValueType t : TYPES) clip.keyframes.removeKey(t, localTime);
            if (!animated()) setStatic(shown);   // the last key went: the crop stays as it was there
            host.changed();
            refresh(false);
        });
        LinearLayout keys = new LinearLayout(context);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.addView(prev);
        keys.addView(next);
        keys.addView(addKey);
        keys.addView(removeKey);
        keys.addView(timeLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeLabel.setGravity(Gravity.END);

        // numbers
        xField = numberField();
        yField = numberField();
        zoomField = numberField();
        rotField = numberField();
        keep = new CheckBox(context);
        keep.setText(R.string.crop_keep_ratio);
        keep.setTextColor(Color.WHITE);
        keep.setTextSize(12);
        keep.setChecked(value(ValueType.CropRatio) == 1f);   // a crop that already has a shape of its own opens free
        Button reset = textButton(context.getString(R.string.crop_reset));
        reset.setOnClickListener(v -> {
            keep.setChecked(true);
            write(CropBox.of(FrameFill.pictureAspect(clip), 1, FrameFill.of(clip), 1, 1, 0, 0, 0));
            refresh(false);
        });
        LinearLayout numbers = new LinearLayout(context);
        numbers.setGravity(Gravity.CENTER_VERTICAL);
        numbers.addView(label(context.getString(R.string.crop_pan_x)));
        numbers.addView(xField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        numbers.addView(label(context.getString(R.string.crop_pan_y)));
        numbers.addView(yField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        numbers.addView(label(context.getString(R.string.crop_zoom)));
        numbers.addView(zoomField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout shape = new LinearLayout(context);
        shape.setGravity(Gravity.CENTER_VERTICAL);
        shape.addView(label(context.getString(R.string.crop_rotation)));
        shape.addView(rotField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        shape.addView(keep, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        shape.addView(reset);
        for (EditText f : new EditText[]{xField, yField, zoomField, rotField}) {
            f.setOnEditorActionListener((v, a, e) -> { applyFields(); return false; });
            f.setOnFocusChangeListener((v, focused) -> { if (!focused) applyFields(); });
        }

        LinearLayout bottom = new LinearLayout(context);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), dp(4), dp(12), dp(10));
        bottom.addView(timeBar);
        bottom.addView(keyBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)));
        bottom.addView(keys);
        bottom.addView(numbers);
        bottom.addView(shape);
        root.addView(bottom);

        cancel.setOnClickListener(v -> dialog.dismiss());
        done.setOnClickListener(v -> { ok[0] = true; dialog.dismiss(); });
        dialog.setOnDismissListener(d -> host.closed(ok[0]));
        dialog.setContentView(root);
        dialog.show();
        refresh(true);
    }

    private void goTo(float t) {
        localTime = Math.max(0f, Math.min(clip.duration, t));
        refresh(true);
    }

    private String[] shownFields() {
        return new String[]{String.format(Locale.US, "%.0f", value(ValueType.CropPanX) * 100f), String.format(Locale.US, "%.0f", value(ValueType.CropPanY) * 100f),
                String.format(Locale.US, "%.2f", crop().zoom()), String.format(Locale.US, "%.1f", value(ValueType.CropRot))};
    }

    /** Takes over the numbers that were typed: one that still reads as it was shown is left alone (it was rounded for showing). */
    private void applyFields() {
        if (busy) return;
        String[] shown = shownFields();
        boolean x = !xField.getText().toString().equals(shown[0]), y = !yField.getText().toString().equals(shown[1]),
                z = !zoomField.getText().toString().equals(shown[2]), t = !rotField.getText().toString().equals(shown[3]);
        if (!x && !y && !z && !t) return;
        CropBox b = crop();
        if (t) b = b.turned(parse(rotField, (float) b.rot), false);
        if (z) b = zoomed(b, parse(zoomField, (float) b.zoom()));
        float px = value(ValueType.CropPanX), py = value(ValueType.CropPanY);
        write(b.panned(x ? parse(xField, px * 100f) / 100f : px, y ? parse(yField, py * 100f) / 100f : py));
        refresh(false);
    }

    private static float parse(EditText f, float fallback) {
        try { return Float.parseFloat(f.getText().toString().trim().replace(',', '.').replace("%", "").replace("x", "")); } catch (RuntimeException e) { return fallback; }
    }

    /** Re-reads everything for the shown time; {@code newFrame}: the time moved, so the picture is fetched again. */
    private void refresh(boolean newFrame) {
        busy = true;
        try {
            CropBox b = crop();
            String[] shown = shownFields();
            xField.setText(shown[0]);
            yField.setText(shown[1]);
            zoomField.setText(shown[2]);
            rotField.setText(shown[3]);
            xField.setEnabled(b.roomX() > 1e-5);
            yField.setEnabled(b.roomY() > 1e-5);
            timeBar.setProgress(clip.duration <= 0 ? 0 : Math.round(localTime / clip.duration * 1000f));
            timeLabel.setText(String.format(Locale.US, "%.2fs / %.2fs", localTime, clip.duration));
            removeKey.setEnabled(keyHere());
            addKey.setEnabled(!keyHere());
        } finally {
            busy = false;
        }
        keyBar.invalidate();
        box.invalidate();
        host.changed();
        if (newFrame) grabFrame();
    }

    // ---- the picture ---------------------------------------------------------------------------------------------------------

    private float sourceSeconds() {
        if (clip.type != EditingActivity.ClipType.VIDEO) return 0f;
        if (clip.playsBackwards()) return Math.max(0f, (clip.originalDuration - clip.endClipTrim) - (float) clip.timeMap().sourceOffset(localTime));
        return clip.startClipTrim + (float) clip.timeMap().sourceOffset(localTime);
    }

    private void grabFrame() {
        final int mine = ++token;
        final float seconds = sourceSeconds();
        final String path = clip.getAbsolutePath(projectPath);
        final boolean video = clip.type == EditingActivity.ClipType.VIDEO;
        new Thread(() -> {
            Bitmap frame = null;
            try {
                if (video) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        r.setDataSource(path);
                        frame = r.getFrameAtTime((long) (seconds * 1_000_000L), MediaMetadataRetriever.OPTION_CLOSEST);
                    } finally {
                        r.release();
                    }
                } else {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    frame = BitmapFactory.decodeFile(path, o);
                }
            } catch (Exception ignored) {
                // no picture: the box is drawn on a plain background
            }
            final Bitmap result = frame;
            box.post(() -> { if (mine == token && result != null) box.setPicture(result); });
        }, "crop-frame").start();
    }

    // ---- views -------------------------------------------------------------------------------------------------------------------

    private static final int NONE = 0, MOVE = 1, RESIZE = 2, TURN = 3;
    private static final int[][] CORNERS = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}, SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    /** The knob above the box, room around the picture for it, how near a line catches, how far a finger may miss, the shortest side with a knob. */
    private static final float KNOB_DP = 34f, MARGIN_DP = 48f, SNAP_DP = 8f, TOUCH_DP = 26f, SIDE_MIN_DP = 56f;

    /** The picture with the crop box on it; moves / resizes / turns the box and reports to {@link #write}. */
    private final class BoxView extends View {
        private Bitmap picture;
        private final Paint dim = new Paint(), line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(Paint.ANTI_ALIAS_FLAG), handle = new Paint(Paint.ANTI_ALIAS_FLAG),
                rim = new Paint(Paint.ANTI_ALIAS_FLAG), guide = new Paint();
        private final RectF image = new RectF(), pill = new RectF();
        private final Path outside = new Path();
        private int mode = NONE;
        private int[] grabbed;                  // RESIZE: which corner or side
        private CropBox pressed;                // the box when the drag began: every move starts from it again
        private double pressX, pressY, grabX, grabY, guideX = Double.NaN, guideY = Double.NaN;
        private final ScaleGestureDetector pinch;
        private boolean pinching;

        BoxView(Context c) {
            super(c);
            dim.setColor(0x99000000);
            line.setColor(Color.WHITE);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(1.5f));
            line.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(6f), dp(4f)}, 0));
            grid.setColor(0x73FFFFFF);
            grid.setStrokeWidth(dp(1));
            handle.setColor(Color.WHITE);
            handle.setStrokeWidth(dp(1.2f));
            rim.setColor(0x66000000);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(dp(1));
            guide.setColor(0xFFFF3D9A);
            guide.setStrokeWidth(dp(1));
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    zoomTo(crop().zoom() * d.getScaleFactor());
                    return true;
                }
            });
        }

        void setPicture(Bitmap b) { picture = b; invalidate(); }

        private void layoutImage() {
            float cw = getWidth(), ch = getHeight(), margin = dp(MARGIN_DP);
            float aspect = picture != null ? picture.getWidth() / (float) picture.getHeight() : (float) FrameFill.pictureAspect(clip);
            float w = Math.max(dp(20f), cw - 2 * margin), h = w / aspect;
            if (h > ch - 2 * margin) { h = Math.max(dp(20f), ch - 2 * margin); w = h * aspect; }
            image.set((cw - w) / 2f, (ch - h) / 2f, (cw + w) / 2f, (ch + h) / 2f);
        }

        /** In the picture's pixels on the screen: add the corner of {@link #image}. */
        private CropBox shownBox() {
            layoutImage();
            return crop(image.width(), image.height());
        }

        private double[] knob(CropBox b) {
            double[] top = b.point(0, -1);
            double a = Math.toRadians(b.rot), d = dp(KNOB_DP);
            return new double[]{top[0] + Math.sin(a) * d, top[1] - Math.cos(a) * d};
        }

        @Override protected void onDraw(Canvas c) {
            CropBox b = shownBox();
            if (picture != null) c.drawBitmap(picture, null, image, null);
            c.save();
            c.translate(image.left, image.top);
            outside.rewind();
            outside.setFillType(Path.FillType.EVEN_ODD);
            outside.addRect(0, 0, image.width(), image.height(), Path.Direction.CW);
            for (int i = 0; i < 4; i++) {
                double[] p = b.point(CORNERS[i][0], CORNERS[i][1]);
                if (i == 0) outside.moveTo((float) p[0], (float) p[1]); else outside.lineTo((float) p[0], (float) p[1]);
            }
            outside.close();
            c.drawPath(outside, dim);

            c.save();                                                   // in the box's own axes: its middle is 0, 0
            c.translate((float) b.cx, (float) b.cy);
            c.rotate((float) b.rot);
            float w = (float) b.w, h = (float) b.h;
            for (int i = -1; i <= 1; i += 2) {
                c.drawLine(i * w / 6f, -h / 2f, i * w / 6f, h / 2f, grid);
                c.drawLine(-w / 2f, i * h / 6f, w / 2f, i * h / 6f, grid);
            }
            c.drawRect(-w / 2f, -h / 2f, w / 2f, h / 2f, line);
            c.drawLine(0, -h / 2f, 0, -h / 2f - dp(KNOB_DP), handle);
            c.restore();

            if (!Double.isNaN(guideX)) c.drawLine((float) guideX, 0, (float) guideX, image.height(), guide);
            if (!Double.isNaN(guideY)) c.drawLine(0, (float) guideY, image.width(), (float) guideY, guide);
            for (int[] k : CORNERS) dot(c, b.point(k[0], k[1]), dp(6f));
            dot(c, knob(b), dp(7f));
            for (int[] k : SIDES) {
                if (!hasKnob(b, k)) continue;
                double[] p = b.point(k[0], k[1]);
                c.save();
                c.translate((float) p[0], (float) p[1]);
                c.rotate((float) b.rot + (k[0] == 0 ? 0 : 90));
                pill.set(-dp(9f), -dp(3.5f), dp(9f), dp(3.5f));
                c.drawRoundRect(pill, dp(3.5f), dp(3.5f), handle);
                c.drawRoundRect(pill, dp(3.5f), dp(3.5f), rim);
                c.restore();
            }
            c.restore();
        }

        private void dot(Canvas c, double[] at, float radius) {
            c.drawCircle((float) at[0], (float) at[1], radius, handle);
            c.drawCircle((float) at[0], (float) at[1], radius, rim);
        }

        private boolean hasKnob(CropBox b, int[] side) { return (side[0] == 0 ? b.w : b.h) >= dp(SIDE_MIN_DP); }

        /** The nearest handle a finger at (x, y) means; inside a small box its middle still moves it. */
        private void grab(CropBox b, double x, double y) {
            boolean inside = b.contains(x, y);
            double best = inside ? Math.min(dp(TOUCH_DP), Math.min(b.w, b.h) / 4) : dp(TOUCH_DP);
            mode = inside ? MOVE : NONE;
            double[] k = knob(b);
            double d = Math.hypot(x - k[0], y - k[1]);
            if (d <= best) { best = d; mode = TURN; }
            for (int[][] set : new int[][][]{CORNERS, SIDES}) for (int[] at : set) {
                if (set == SIDES && !hasKnob(b, at)) continue;
                double[] p = b.point(at[0], at[1]);
                d = Math.hypot(x - p[0], y - p[1]);
                if (d < best) {
                    best = d;
                    mode = RESIZE;
                    grabbed = at;
                    grabX = p[0] - x;
                    grabY = p[1] - y;
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            if (e.getPointerCount() > 1 || pinch.isInProgress()) { pinching = true; letGo(); return true; }
            if (pinching) { if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) pinching = false; return true; }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = shownBox();
                    pressX = e.getX() - image.left;
                    pressY = e.getY() - image.top;
                    grab(pressed, pressX, pressY);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (mode == NONE) return true;
                    double x = e.getX() - image.left, y = e.getY() - image.top, snap = host.snaps() ? dp(SNAP_DP) : 0;
                    CropBox b;
                    if (mode == MOVE) b = pressed.moved(x - pressX, y - pressY, snap);
                    else if (mode == RESIZE) b = pressed.resized(grabbed[0], grabbed[1], x + grabX, y + grabY, keep.isChecked(), snap);
                    else b = pressed.turned(pressed.rot + Math.toDegrees(Math.atan2(y - pressed.cy, x - pressed.cx) - Math.atan2(pressY - pressed.cy, pressX - pressed.cx)), snap > 0);
                    guideX = b.guideX;
                    guideY = b.guideY;
                    write(b);
                    refresh(false);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    letGo();
                    return true;
                default:
                    return true;
            }
        }

        private void letGo() {
            mode = NONE;
            guideX = guideY = Double.NaN;
            invalidate();
        }
    }

    /** The row of keyframe diamonds under the time bar. */
    private final class KeyBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        KeyBar(Context c) { super(c); }

        private float x(float t) {
            float w = getWidth() - dp(32);
            return dp(16) + (clip.duration <= 0 ? 0 : t / clip.duration * w);
        }

        @Override protected void onDraw(Canvas c) {
            float h = dp(6), y = getHeight() / 2f;
            for (float k : keyTimes()) {
                boolean here = Math.abs(k - localTime) < 0.0006f;
                p.setColor(here ? 0xFF2F9BFF : 0xFFE0B43C);
                Path d = new Path();
                float cx = x(k);
                d.moveTo(cx, y - h); d.lineTo(cx + h, y); d.lineTo(cx, y + h); d.lineTo(cx - h, y); d.close();
                c.drawPath(d, p);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            for (float k : keyTimes()) if (Math.abs(x(k) - e.getX()) <= dp(18)) { goTo(k); break; }
            return true;
        }
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------------------

    private float dp(float v) { return v * context.getResources().getDisplayMetrics().density; }

    private int dp(int v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    private Button textButton(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private TextView label(String text) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextColor(Color.LTGRAY);
        t.setTextSize(12);
        t.setPadding(dp(6), 0, dp(2), 0);
        return t;
    }

    private EditText numberField() {
        EditText f = new EditText(context);
        f.setSingleLine(true);
        f.setTextColor(Color.WHITE);
        f.setTextSize(14);
        f.setGravity(Gravity.CENTER);
        f.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return f;
    }
}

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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.FrameFill;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.Locale;
import java.util.TreeSet;

/**
 * Crop / Zoom / Pan of ONE clip, full screen (the CyberLink PowerDirector window): the clip's picture with a box that is the part the
 * clip shows. Drag the box to pan, drag a corner or pinch to zoom; the box keeps the clip's frame shape, so the clip's frame on the
 * canvas never changes. KEYFRAMABLE: the time bar has the keyframes of the crop (zoom, pan X, pan Y together); once there is one,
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
        /** The editor's keyframe easing for a new key. */
        EditingActivity.EasingType easing();
    }

    private static final float MAX_ZOOM = 8f;
    private static final ValueType[] TYPES = {ValueType.CropZoom, ValueType.CropPanX, ValueType.CropPanY};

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
    private EditText xField, yField, zoomField;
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

    /** The picture is cut to a template's frame: it can be moved inside the frame even without a zoom. */
    private float[] fill() { return FrameFill.of(clip); }

    private float roomX(float z) { return FrameFill.room(z * fill()[0]); }

    private float roomY(float z) { return FrameFill.room(z * fill()[1]); }

    /** The pan (-1 ... 1) that puts the box's middle there. */
    private static float pan(float middle, float start, float length, float room) {
        return room <= 0 ? 0 : ((middle - start) / length - 0.5f) / room;
    }

    private void write(float zoom, float panX, float panY) {
        float z = Math.max(1f, Math.min(MAX_ZOOM, zoom));
        float px = Math.max(-1f, Math.min(1f, panX)), py = Math.max(-1f, Math.min(1f, panY));
        if (roomX(z) <= 0f) px = 0f;
        if (roomY(z) <= 0f) py = 0f;
        if (animated()) {
            clip.keyframes.setKey(ValueType.CropZoom, localTime, z, clip, host.frameRate(), host.easing());
            clip.keyframes.setKey(ValueType.CropPanX, localTime, px, clip, host.frameRate(), host.easing());
            clip.keyframes.setKey(ValueType.CropPanY, localTime, py, clip, host.frameRate(), host.easing());
        } else {
            clip.videoProperties.valueCropZoom = z;
            clip.videoProperties.valueCropPanX = px;
            clip.videoProperties.valueCropPanY = py;
        }
        host.changed();
    }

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
            float z = value(ValueType.CropZoom), px = value(ValueType.CropPanX), py = value(ValueType.CropPanY);
            clip.keyframes.setKey(ValueType.CropZoom, localTime, z, clip, host.frameRate(), host.easing());
            clip.keyframes.setKey(ValueType.CropPanX, localTime, px, clip, host.frameRate(), host.easing());
            clip.keyframes.setKey(ValueType.CropPanY, localTime, py, clip, host.frameRate(), host.easing());
            host.changed();
            refresh(false);
        });
        removeKey.setOnClickListener(v -> {
            float z = value(ValueType.CropZoom), px = value(ValueType.CropPanX), py = value(ValueType.CropPanY);
            for (ValueType t : TYPES) clip.keyframes.removeKey(t, localTime);
            if (!animated()) {   // the last key went: the crop stays as it was there
                clip.videoProperties.valueCropZoom = z;
                clip.videoProperties.valueCropPanX = px;
                clip.videoProperties.valueCropPanY = py;
            }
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
        Button reset = textButton(context.getString(R.string.crop_reset));
        reset.setOnClickListener(v -> { write(1f, 0f, 0f); refresh(false); });
        LinearLayout numbers = new LinearLayout(context);
        numbers.setGravity(Gravity.CENTER_VERTICAL);
        numbers.addView(label(context.getString(R.string.crop_pan_x)));
        numbers.addView(xField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        numbers.addView(label(context.getString(R.string.crop_pan_y)));
        numbers.addView(yField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        numbers.addView(label(context.getString(R.string.crop_zoom)));
        numbers.addView(zoomField, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        numbers.addView(reset);
        for (EditText f : new EditText[]{xField, yField, zoomField}) {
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

    private void applyFields() {
        if (busy) return;
        float z = parse(zoomField, value(ValueType.CropZoom));
        float px = parse(xField, value(ValueType.CropPanX) * 100f) / 100f;
        float py = parse(yField, value(ValueType.CropPanY) * 100f) / 100f;
        write(z, px, py);
        refresh(false);
    }

    private static float parse(EditText f, float fallback) {
        try { return Float.parseFloat(f.getText().toString().trim().replace(',', '.').replace("%", "").replace("x", "")); } catch (RuntimeException e) { return fallback; }
    }

    /** Re-reads everything for the shown time; {@code newFrame}: the time moved, so the picture is fetched again. */
    private void refresh(boolean newFrame) {
        busy = true;
        try {
            float z = value(ValueType.CropZoom);
            zoomField.setText(String.format(Locale.US, "%.2f", z));
            xField.setText(String.format(Locale.US, "%.0f", value(ValueType.CropPanX) * 100f));
            yField.setText(String.format(Locale.US, "%.0f", value(ValueType.CropPanY) * 100f));
            xField.setEnabled(roomX(Math.max(1f, z)) > 0);
            yField.setEnabled(roomY(Math.max(1f, z)) > 0);
            timeBar.setProgress(clip.duration <= 0 ? 0 : Math.round(localTime / clip.duration * 1000f));
            timeLabel.setText(String.format(Locale.US, "%.2fs / %.2fs", localTime, clip.duration));
            removeKey.setEnabled(keyHere());
            addKey.setEnabled(!keyHere());
        } finally {
            busy = false;
        }
        keyBar.invalidate();
        box.setCrop(value(ValueType.CropZoom), value(ValueType.CropPanX), value(ValueType.CropPanY));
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

    /** The picture with the crop box on it; moves / resizes the box and reports to {@link #write}. */
    private final class BoxView extends View {
        private Bitmap picture;
        private float zoom = 1f, panX, panY;
        private final Paint dim = new Paint(), line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), handle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF image = new RectF();
        private int mode;   // 0 none, 1 move, 2 resize
        private float grabDx, grabDy, anchorX, anchorY, sx, sy;
        private final ScaleGestureDetector pinch;
        private boolean pinching;

        BoxView(Context c) {
            super(c);
            dim.setColor(0x99000000);
            line.setColor(Color.WHITE);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(1.5f));
            grid.setColor(0x73FFFFFF);
            grid.setStrokeWidth(dp(1));
            handle.setColor(Color.WHITE);
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    write(zoom * d.getScaleFactor(), panX, panY);
                    refresh(false);
                    return true;
                }
            });
        }

        void setPicture(Bitmap b) { picture = b; invalidate(); }

        void setCrop(float z, float px, float py) { zoom = Math.max(1f, z); panX = px; panY = py; invalidate(); }

        private void layoutImage() {
            float cw = getWidth(), ch = getHeight();
            float aspect = picture != null ? picture.getWidth() / (float) picture.getHeight() : cw / Math.max(1f, ch);
            float w = cw - dp(24), h = w / aspect;
            if (h > ch - dp(24)) { h = ch - dp(24); w = h * aspect; }
            image.set((cw - w) / 2f, (ch - h) / 2f, (cw + w) / 2f, (ch + h) / 2f);
        }

        private RectF boxRect() {
            float w = image.width() / (zoom * fill()[0]), h = image.height() / (zoom * fill()[1]);
            float cx = image.left + image.width() * (0.5f + panX * roomX(zoom));
            float cy = image.top + image.height() * (0.5f + panY * roomY(zoom));
            return new RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        }

        @Override protected void onDraw(Canvas c) {
            layoutImage();
            if (picture != null) c.drawBitmap(picture, null, image, null);
            RectF b = boxRect();
            Path outside = new Path();
            outside.addRect(image, Path.Direction.CW);
            outside.addRect(b, Path.Direction.CCW);
            c.drawPath(outside, dim);
            c.drawRect(b, line);
            for (int i = 1; i <= 2; i++) {
                c.drawLine(b.left + b.width() * i / 3f, b.top, b.left + b.width() * i / 3f, b.bottom, grid);
                c.drawLine(b.left, b.top + b.height() * i / 3f, b.right, b.top + b.height() * i / 3f, grid);
            }
            float s = dp(6);
            for (float[] p : corners(b)) c.drawCircle(p[0], p[1], s, handle);
        }

        private float[][] corners(RectF b) {
            return new float[][]{{b.left, b.top}, {b.right, b.top}, {b.left, b.bottom}, {b.right, b.bottom}};
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            if (e.getPointerCount() > 1 || pinch.isInProgress()) { pinching = true; mode = 0; return true; }
            if (pinching) { if (e.getActionMasked() == MotionEvent.ACTION_UP) pinching = false; return true; }
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    RectF b = boxRect();
                    float[][] cs = corners(b);
                    mode = 0;
                    for (int i = 0; i < 4; i++) {
                        if (Math.hypot(x - cs[i][0], y - cs[i][1]) <= dp(28)) {
                            mode = 2;
                            float[] opp = cs[3 - i];
                            anchorX = opp[0]; anchorY = opp[1];
                            sx = i % 2 == 0 ? -1f : 1f;
                            sy = i < 2 ? -1f : 1f;
                            break;
                        }
                    }
                    if (mode == 0 && b.contains(x, y)) { mode = 1; grabDx = x - b.centerX(); grabDy = y - b.centerY(); }
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (mode == 0) return true;
                    if (mode == 1) {
                        if (roomX(zoom) <= 0 && roomY(zoom) <= 0) return true;
                        float w = image.width() / (zoom * fill()[0]), h = image.height() / (zoom * fill()[1]);
                        float cx = Math.max(image.left + w / 2f, Math.min(image.right - w / 2f, x - grabDx));
                        float cy = Math.max(image.top + h / 2f, Math.min(image.bottom - h / 2f, y - grabDy));
                        write(zoom, pan(cx, image.left, image.width(), roomX(zoom)), pan(cy, image.top, image.height(), roomY(zoom)));
                    } else {
                        float full = image.width() / fill()[0];                       // the box's width without a zoom
                        float w = Math.max(full / MAX_ZOOM, Math.min(full, Math.abs(x - anchorX)));
                        float nz = Math.max(1f, Math.min(MAX_ZOOM, full / w));
                        float nw = full / nz, nh = image.height() / (nz * fill()[1]);
                        float cx = Math.max(image.left + nw / 2f, Math.min(image.right - nw / 2f, anchorX + sx * nw / 2f));
                        float cy = Math.max(image.top + nh / 2f, Math.min(image.bottom - nh / 2f, anchorY + sy * nh / 2f));
                        write(nz, pan(cx, image.left, image.width(), roomX(nz)), pan(cy, image.top, image.height(), roomY(nz)));
                    }
                    refresh(false);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mode = 0;
                    return true;
                default:
                    return true;
            }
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

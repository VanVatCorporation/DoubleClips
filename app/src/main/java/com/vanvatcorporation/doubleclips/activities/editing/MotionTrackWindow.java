package com.vanvatcorporation.doubleclips.activities.editing;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.MotionTrackApply;
import com.vanvatcorporation.doubleclips.MotionTracker;
import com.vanvatcorporation.doubleclips.MotionTracking;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TextRasterizer;
import com.vanvatcorporation.doubleclips.VideoFrameReader;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Motion tracking, full screen (the CyberLink PowerDirector window, built like {@link ClipCropWindow}): the picture of the video clip
 * to follow, with a yellow box to put around the object and the following clip drawn as a dashed frame tied to it. "Track" follows the
 * object from the shown moment on; where it went wrong the box is put right and tracked again from there. Dragging the dashed frame
 * places the clip relative to the object. The caller takes a snapshot before and restores it on Cancel, or records one undo step on OK.
 */
public final class MotionTrackWindow {
    /** What the window needs from the editor. */
    public interface Host {
        /** The clip's keyframes changed: draw the preview again. */
        void changed();
        /** Closed: {@code ok} true = keep (the caller records the undo step), false = put everything back. */
        void closed(boolean ok);
    }

    private static final int YELLOW = 0xFFFFE600;
    /** The tracker looks at frames of about this size (longest side). */
    private static final int TRACK_SIZE = 480;
    /** The object is given up when it was not found for this many frames in a row. */
    private static final int GIVE_UP_FRAMES = 20;

    private final Context context;
    private final EditingActivity.Clip clip;
    private final List<EditingActivity.Clip> targets;
    private final MotionTrackApply.Stage stage;
    private final String projectPath;
    private final Host host;
    private final int[] textSize;

    private EditingActivity.Clip target;
    /** The part of the timeline both clips are on. */
    private float from, to;
    private float time;   // timeline seconds
    /** The box shown: centre and size in fractions of the picture. */
    private final double[] box = {0.5, 0.5, 0.25, 0.25};
    /** The box was put there by hand and is not (yet) part of the track. */
    private boolean boxMoved;
    private MotionTracking.Smooth track;

    private volatile boolean stopTracking;
    private boolean tracking, closed, busy;
    private int token;

    private PictureView picture;
    private SeekBar timeBar;
    private RangeBar rangeBar;
    private TextView timeLabel, hint;
    private Button targetButton, trackButton, onObject, clear;
    private CheckBox enabled, distance, size, showBox;

    /** @param targets the clips it can follow ({@link MotionTrackApply#targets}, not empty), the first is the default */
    public MotionTrackWindow(Context context, EditingActivity.Clip clip, List<EditingActivity.Clip> targets, EditingActivity.Clip start,
                             MotionTrackApply.Stage stage, String projectPath, float globalTime, Host host) {
        this.context = context;
        this.clip = clip;
        this.targets = targets;
        this.stage = stage;
        this.projectPath = projectPath;
        this.host = host;
        this.textSize = clip.type == EditingActivity.ClipType.TEXT ? TextRasterizer.measure(clip) : null;
        this.time = globalTime;
        takeTarget(start != null ? start : targets.get(0));
    }

    private void takeTarget(EditingActivity.Clip t) {
        target = t;
        float[] meet = MotionTrackApply.overlap(clip, t);
        from = meet == null ? clip.startTime : meet[0];
        to = meet == null ? clip.startTime + clip.duration : meet[1];
        if (time < from || time >= to) time = from;
    }

    private MotionTracking data() { return clip.motionTracking; }

    /** The track, when it was made in the clip shown. */
    private boolean tracked() { return data() != null && data().hasTrack() && target.getClipName().equals(data().target); }

    private void apply() {
        MotionTrackApply.apply(clip, target, stage, textSize);
        host.changed();
    }

    // ---- window ------------------------------------------------------------------------------------------------------------------

    public void show() {
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final boolean[] ok = {false};

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0B0B);

        LinearLayout top = row();
        top.setPadding(dp(8), dp(8), dp(8), dp(8));
        Button cancel = textButton(context.getString(android.R.string.cancel));
        TextView title = new TextView(context);
        title.setText(R.string.motion_tracking);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setGravity(Gravity.CENTER);
        Button done = textButton(context.getString(android.R.string.ok));
        top.addView(cancel);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(done);
        root.addView(top);

        targetButton = textButton("");
        targetButton.setSingleLine(true);
        targetButton.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        targetButton.setOnClickListener(v -> pickTarget());
        if (targets.size() > 1) root.addView(targetButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        picture = new PictureView(context);

        hint = new TextView(context);
        hint.setTextColor(Color.LTGRAY);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        hint.setMinLines(2);

        timeBar = new SeekBar(context);
        timeBar.setMax(1000);
        timeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                if (!fromUser || busy || tracking) return;
                time = Math.min(from + (to - from) * p / 1000f, lastMoment());
                boxMoved = false;
                refresh(true);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        rangeBar = new RangeBar(context);

        trackButton = textButton("");
        trackButton.setOnClickListener(v -> { if (tracking) stopTracking = true; else startTracking(); });
        onObject = textButton(context.getString(R.string.tracking_place_on_object));
        onObject.setOnClickListener(v -> placeOnObject());
        clear = textButton(context.getString(R.string.tracking_clear));
        clear.setOnClickListener(v -> clearTrack());
        timeLabel = new TextView(context);
        timeLabel.setTextColor(Color.LTGRAY);
        timeLabel.setTextSize(12);
        timeLabel.setGravity(Gravity.END);
        LinearLayout buttons = row();
        buttons.addView(trackButton);
        buttons.addView(onObject);
        buttons.addView(clear);
        buttons.addView(timeLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        enabled = option(R.string.tracking_apply);
        distance = option(R.string.tracking_distance);
        size = option(R.string.tracking_size);
        showBox = option(R.string.tracking_show_box);
        showBox.setOnClickListener(v -> { data().showBox = showBox.isChecked(); refresh(false); });
        enabled.setOnClickListener(v -> { data().enabled = enabled.isChecked(); apply(); refresh(false); });
        distance.setOnClickListener(v -> { data().followDistance = distance.isChecked(); apply(); refresh(false); });
        size.setOnClickListener(v -> { data().followSize = size.isChecked(); apply(); refresh(false); });

        LinearLayout bottom = new LinearLayout(context);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), dp(4), dp(12), dp(10));
        bottom.addView(hint);
        bottom.addView(timeBar);
        bottom.addView(rangeBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)));
        bottom.addView(buttons);
        bottom.addView(enabled);
        bottom.addView(distance);
        bottom.addView(size);
        bottom.addView(showBox);
        ScrollView controls = new ScrollView(context);
        controls.addView(bottom);
        LinearLayout content = new LinearLayout(context) {
            @Override protected void onConfigurationChanged(Configuration c) { arrange(this, controls, c); }
        };
        content.addView(picture);
        content.addView(controls);
        arrange(content, controls, context.getResources().getConfiguration());
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        cancel.setOnClickListener(v -> dialog.dismiss());
        done.setOnClickListener(v -> { ok[0] = true; dialog.dismiss(); });
        dialog.setOnDismissListener(d -> {
            closed = true;
            stopTracking = true;
            token++;
            if (ok[0] && data() != null && !data().hasTrack()) clip.motionTracking = null;   // nothing was tracked
            host.closed(ok[0]);
        });
        dialog.setContentView(root);
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.show();
        hint.setText(R.string.tracking_step_box);
        refresh(true);
    }

    /** The controls are under the picture, or beside it when the screen is wide and low. */
    private void arrange(LinearLayout content, View controls, Configuration c) {
        boolean wide = c.orientation == Configuration.ORIENTATION_LANDSCAPE;
        content.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        int match = ViewGroup.LayoutParams.MATCH_PARENT;
        picture.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, match, 1f) : new LinearLayout.LayoutParams(match, 0, 1f));
        controls.setLayoutParams(wide ? new LinearLayout.LayoutParams(dp(340), match) : new LinearLayout.LayoutParams(match, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** The clips' end is not on them any more: stay a hair before it. */
    private float lastMoment() { return Math.max(from, to - 1f / stage.frameRate); }

    private void pickTarget() {
        if (tracking) return;
        String[] names = new String[targets.size()];
        for (int i = 0; i < names.length; i++) {
            EditingActivity.Clip c = targets.get(i);
            names[i] = String.format(Locale.US, "%s  (%.1fs)", c.getClipName(), c.startTime);
        }
        new AlertDialog.Builder(context).setTitle(R.string.tracking_follow_in).setItems(names, (d, which) -> {
            takeTarget(targets.get(which));
            boxMoved = false;
            picture.setPicture(null);
            hint.setText(R.string.tracking_step_box);
            refresh(true);
        }).show();
    }

    /** Re-reads everything for the shown time; {@code newFrame}: the time moved, so the picture is fetched again. */
    private void refresh(boolean newFrame) {
        boolean has = tracked();
        track = has ? new MotionTracking.Smooth(data()) : null;
        if (has && !boxMoved && !tracking) {
            double[] at = track.at(MotionTrackApply.sourceTime(target, time));
            System.arraycopy(at, 0, box, 0, 4);
        }
        busy = true;
        try {
            timeBar.setProgress(to <= from ? 0 : Math.round((time - from) / (to - from) * 1000f));
            timeLabel.setText(String.format(Locale.US, "%.2fs / %.2fs", time - from, to - from));
            targetButton.setText(context.getString(R.string.tracking_target, target.getClipName()));
            trackButton.setText(tracking ? R.string.tracking_stop : has ? R.string.tracking_track_again : R.string.tracking_track);
            timeBar.setEnabled(!tracking);
            targetButton.setEnabled(!tracking);
            clear.setEnabled(has && !tracking);
            onObject.setEnabled(has && !tracking && data().enabled);
            for (CheckBox c : new CheckBox[]{enabled, distance, size, showBox}) c.setEnabled(has && !tracking);
            enabled.setChecked(!has || data().enabled);
            distance.setChecked(data() == null || data().followDistance);
            size.setChecked(data() != null && data().followSize);
            showBox.setChecked(data() != null && data().showBox);
            if (has && !data().enabled) { distance.setEnabled(false); size.setEnabled(false); showBox.setEnabled(false); }
        } finally {
            busy = false;
        }
        rangeBar.invalidate();
        picture.invalidate();
        if (newFrame) grabFrame();
    }

    private void clearTrack() {
        MotionTracking m = data();
        if (m == null) return;
        MotionTrackApply.restoreBase(clip, m, stage.frameRate);
        clip.motionTracking = null;
        boxMoved = true;   // the box stays where it is shown
        host.changed();
        hint.setText(R.string.tracking_step_box);
        refresh(false);
    }

    /** Puts the middle of the following clip on the middle of the box. */
    private void placeOnObject() {
        if (!tracked()) return;
        double[] m = MotionTrackApply.pictureToCanvas(target, time, stage);
        double[] q = MotionTrackApply.quad(clip, time, stage, textSize);
        double[] at = track.at(MotionTrackApply.sourceTime(target, time));
        double x = m[0] * at[0] + m[1] * at[1] + m[2], y = m[3] * at[0] + m[4] * at[1] + m[5];
        adjust(x - (q[0] + q[4]) / 2, y - (q[1] + q[5]) / 2);
    }

    private void adjust(double dx, double dy) {
        MotionTrackApply.adjust(clip, target, stage, textSize, time, dx, dy, 1, 1);
        host.changed();
        refresh(false);
    }

    // ---- tracking ------------------------------------------------------------------------------------------------------------------

    private void startTracking() {
        final Bitmap shown = picture.bitmap;
        if (shown == null) { hint.setText(R.string.tracking_no_picture); return; }
        double k = TRACK_SIZE / (double) Math.max(shown.getWidth(), shown.getHeight());
        final int w = Math.max(16, (int) Math.round(shown.getWidth() * Math.min(1, k) / 2) * 2);
        final int h = Math.max(16, (int) Math.round(shown.getHeight() * Math.min(1, k) / 2) * 2);
        final double[] start = box.clone();
        final boolean backwards = target.playsBackwards();
        final int fps = VideoFrameReader.FPS;
        final float startSource = MotionTrackApply.sourceTime(target, time), endSource = MotionTrackApply.sourceTime(target, to);
        final int first = Math.max(0, Math.round(startSource * fps));
        final int last = backwards ? Math.max(0, (int) Math.floor(endSource * fps)) : (int) Math.ceil(endSource * fps);
        final String path = target.getAbsolutePath(projectPath);
        final Context app = context.getApplicationContext();
        final int mine = ++token;
        final float startTime = time;
        stopTracking = false;
        tracking = true;
        boxMoved = false;
        hint.setText(R.string.tracking_working);
        refresh(false);

        new Thread(() -> {
            final List<float[]> found = new ArrayList<>();
            final MotionTracker tracker = new MotionTracker(w, h);
            final int[] missing = {0};
            final long[] drawn = {0};
            final boolean[] lost = {false};
            final VideoFrameReader.Sink sink = (index, rgb) -> {
                if (stopTracking) return false;
                float seconds = index / (float) fps;
                float[] sample;
                if (found.isEmpty()) {
                    tracker.start(rgb, start[0] * w, start[1] * h, start[2] * w, start[3] * h);
                    sample = new float[]{seconds, (float) start[0], (float) start[1], (float) start[2], (float) start[3], 1f};
                } else {
                    MotionTracker.Result r = tracker.next(rgb);
                    if (!r.found()) {
                        if (++missing[0] < GIVE_UP_FRAMES) return true;   // hidden for a moment: bridged when it is back
                        lost[0] = true;
                        return false;
                    }
                    missing[0] = 0;
                    sample = new float[]{seconds, (float) (r.cx / w), (float) (r.cy / h), (float) (r.w / w), (float) (r.h / h), r.confidence};
                }
                found.add(sample);
                long now = System.currentTimeMillis();
                if (now - drawn[0] > 80) {
                    drawn[0] = now;
                    showProgress(mine, picture(rgb, w, h), sample);
                }
                return true;
            };
            boolean failed = false;
            try {
                if (!backwards) {
                    VideoFrameReader.read(app, path, first, last - first + 1, w, h, sink);
                } else {   // a reversed clip shows the file from its end: short runs, each gone through from its last frame
                    final int run = 45;
                    for (int end = first; end >= last && !stopTracking && !lost[0]; end -= run) {
                        final int begin = Math.max(last, end - run + 1);
                        final List<byte[]> frames = new ArrayList<>();
                        VideoFrameReader.read(app, path, begin, end - begin + 1, w, h, (index, rgb) -> {
                            frames.add(rgb.clone());
                            return !stopTracking;
                        });
                        for (int i = frames.size() - 1; i >= 0; i--) if (!sink.frame(begin + i, frames.get(i))) break;
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("MotionTrack", "tracking failed", e);
                failed = true;
            }
            final boolean bad = failed || found.size() < 2;
            picture.post(() -> {
                if (closed || mine != token) return;
                finishTracking(found, bad, lost[0], startSource, endSource, startTime);
            });
        }, "motion-track").start();
    }

    private void showProgress(int mine, Bitmap frame, float[] sample) {
        picture.post(() -> {
            if (closed || mine != token || !tracking) return;
            time = Math.max(from, Math.min(lastMoment(), MotionTrackApply.timelineTime(target, sample[0])));
            for (int i = 0; i < 4; i++) box[i] = sample[i + 1];
            picture.setPicture(frame);
            busy = true;
            timeBar.setProgress(Math.round((time - from) / (to - from) * 1000f));
            busy = false;
            timeLabel.setText(String.format(Locale.US, "%.2fs / %.2fs", time - from, to - from));
        });
    }

    private void finishTracking(List<float[]> found, boolean failed, boolean lost, float startSource, float endSource, float startTime) {
        tracking = false;
        if (failed) {
            time = startTime;
            boxMoved = !tracked();
            hint.setText(stopTracking ? R.string.tracking_step_box : R.string.tracking_failed);
            refresh(true);
            return;
        }
        MotionTracking m = data();
        if (m == null || !target.getClipName().equals(m.target)) {
            MotionTracking fresh = new MotionTracking();
            if (m != null) {   // it followed something in another clip
                MotionTrackApply.restoreBase(clip, m, stage.frameRate);
                fresh.followDistance = m.followDistance;
                fresh.followSize = m.followSize;
                fresh.showBox = m.showBox;
            }
            MotionTrackApply.rememberBase(clip, fresh);
            fresh.target = target.getClipName();
            fresh.anchorTime = found.get(0)[0];
            clip.motionTracking = m = fresh;
        }
        m.enabled = true;
        // What was tracked from here on before is replaced, also past where this run ended.
        m.replace(Math.min(startSource, endSource) - 0.5f / VideoFrameReader.FPS, Math.max(startSource, endSource) + 1f / VideoFrameReader.FPS, found);
        time = Math.max(from, Math.min(lastMoment(), MotionTrackApply.timelineTime(target, found.get(found.size() - 1)[0])));
        if (lost) hint.setText(context.getString(R.string.tracking_lost, String.format(Locale.US, "%.2f", time - from)));
        else hint.setText(R.string.tracking_done);
        apply();
        refresh(true);
    }

    // ---- the picture -----------------------------------------------------------------------------------------------------------------

    private static Bitmap picture(byte[] rgb, int w, int h) {
        int[] argb = new int[w * h];
        for (int i = 0, p = 0; i < argb.length; i++, p += 3) {
            argb[i] = 0xFF000000 | (rgb[p] & 255) << 16 | (rgb[p + 1] & 255) << 8 | (rgb[p + 2] & 255);
        }
        return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
    }

    private void grabFrame() {
        final int mine = ++token;
        final float seconds = MotionTrackApply.sourceTime(target, time);
        final String path = target.getAbsolutePath(projectPath);
        new Thread(() -> {
            if (mine != token) return;   // the bar was dragged on meanwhile
            Bitmap frame = null;
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(path);
                    frame = r.getFrameAtTime((long) (seconds * 1_000_000L), MediaMetadataRetriever.OPTION_CLOSEST);
                } finally {
                    r.release();
                }
            } catch (Exception ignored) {
                // no picture: the box is drawn on a plain background
            }
            final Bitmap result = frame;
            picture.post(() -> { if (mine == token && !closed && result != null) picture.setPicture(result); });
        }, "track-frame").start();
    }

    // ---- views ----------------------------------------------------------------------------------------------------------------------------

    /** The picture with the box on it and the following clip's frame. */
    private final class PictureView extends View {
        private Bitmap bitmap;
        private final RectF image = new RectF();
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), handle = new Paint(Paint.ANTI_ALIAS_FLAG),
                clipLine = new Paint(Paint.ANTI_ALIAS_FLAG), tie = new Paint(Paint.ANTI_ALIAS_FLAG), scaling = new Paint(Paint.FILTER_BITMAP_FLAG);
        /** 0 nothing, 1 the box, 2 one of its handles, 3 the following clip. */
        private int mode;
        private float lastX, lastY;
        private int edgeX, edgeY;   // which side the handle moves: -1, 0, 1

        PictureView(Context c) {
            super(c);
            line.setColor(YELLOW);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(2f));
            handle.setColor(YELLOW);
            clipLine.setColor(Color.WHITE);
            clipLine.setStyle(Paint.Style.STROKE);
            clipLine.setStrokeWidth(dp(1.5f));
            clipLine.setPathEffect(new DashPathEffect(new float[]{dp(6f), dp(4f)}, 0));
            tie.set(clipLine);
            tie.setStrokeWidth(dp(1f));
        }

        void setPicture(Bitmap b) { bitmap = b; invalidate(); }

        private void layoutImage() {
            float cw = getWidth(), ch = getHeight();
            float aspect = bitmap != null ? bitmap.getWidth() / (float) bitmap.getHeight()
                    : target.width > 0 && target.height > 0 ? target.width / (float) target.height : cw / Math.max(1f, ch);
            float w = cw - dp(24), h = w / aspect;
            if (h > ch - dp(24)) { h = ch - dp(24); w = h * aspect; }
            image.set((cw - w) / 2f, (ch - h) / 2f, (cw + w) / 2f, (ch + h) / 2f);
        }

        private RectF boxRect() {
            float cx = image.left + (float) box[0] * image.width(), cy = image.top + (float) box[1] * image.height();
            float w = (float) box[2] * image.width() / 2f, h = (float) box[3] * image.height() / 2f;
            return new RectF(cx - w, cy - h, cx + w, cy + h);
        }

        /** The following clip's corners on this view, or null when the target can't be seen through (scale 0). */
        private float[] clipQuad() {
            double[] m = MotionTrackApply.pictureToCanvas(target, time, stage), q = MotionTrackApply.quad(clip, time, stage, textSize);
            double det = m[0] * m[4] - m[1] * m[3];
            if (Math.abs(det) < 1e-6) return null;
            float[] out = new float[8];
            for (int i = 0; i < 4; i++) {
                double x = q[i * 2] - m[2], y = q[i * 2 + 1] - m[5];
                out[i * 2] = image.left + (float) ((x * m[4] - y * m[1]) / det) * image.width();
                out[i * 2 + 1] = image.top + (float) ((y * m[0] - x * m[3]) / det) * image.height();
            }
            return out;
        }

        @Override protected void onDraw(Canvas c) {
            layoutImage();
            if (bitmap != null) c.drawBitmap(bitmap, null, image, scaling);
            RectF b = boxRect();
            if (!tracking) {
                float[] q = clipQuad();
                if (q != null) {
                    Path p = new Path();
                    p.moveTo(q[0], q[1]);
                    for (int i = 1; i < 4; i++) p.lineTo(q[i * 2], q[i * 2 + 1]);
                    p.close();
                    c.drawPath(p, clipLine);
                    c.drawLine(b.centerX(), b.centerY(), (q[0] + q[4]) / 2, (q[1] + q[5]) / 2, tie);
                }
            }
            c.drawRect(b, line);
            float s = dp(5f);
            c.drawLine(b.centerX() - 2 * s, b.centerY(), b.centerX() + 2 * s, b.centerY(), line);
            c.drawLine(b.centerX(), b.centerY() - 2 * s, b.centerX(), b.centerY() + 2 * s, line);
            if (tracking) return;
            for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
                if (x == 0 && y == 0) continue;
                c.drawCircle(b.centerX() + x * b.width() / 2, b.centerY() + y * b.height() / 2, s, handle);
            }
        }

        private boolean inClip(float x, float y) {
            float[] q = clipQuad();
            if (q == null) return false;
            int sign = 0;
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                float cross = (q[j * 2] - q[i * 2]) * (y - q[i * 2 + 1]) - (q[j * 2 + 1] - q[i * 2 + 1]) * (x - q[i * 2]);
                int here = cross >= 0 ? 1 : -1;
                if (sign == 0) sign = here; else if (sign != here) return false;
            }
            return true;
        }

        private boolean clipSmallerThanBox(RectF b) {
            float[] q = clipQuad();
            if (q == null) return false;
            double area = Math.hypot(q[2] - q[0], q[3] - q[1]) * Math.hypot(q[6] - q[0], q[7] - q[1]);
            return area < b.width() * b.height();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (tracking) return true;
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    layoutImage();
                    RectF b = boxRect();
                    mode = 0;
                    double nearest = dp(22f);
                    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                        if (i == 0 && j == 0) continue;
                        double d = Math.hypot(x - b.centerX() - i * b.width() / 2, y - b.centerY() - j * b.height() / 2);
                        // on a small box the handles must not cover its middle
                        if (d < nearest && !(b.contains(x, y) && d > Math.min(b.width(), b.height()) / 3)) { nearest = d; mode = 2; edgeX = i; edgeY = j; }
                    }
                    if (mode == 0) {
                        boolean onBox = b.contains(x, y), onClip = tracked() && data().enabled && !boxMoved && inClip(x, y);
                        mode = onClip && (!onBox || clipSmallerThanBox(b)) ? 3 : onBox ? 1 : 0;
                    }
                    lastX = x;
                    lastY = y;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (mode == 0 || image.width() <= 0 || (x == lastX && y == lastY)) return true;
                    double du = (x - lastX) / image.width(), dv = (y - lastY) / image.height();
                    lastX = x;
                    lastY = y;
                    if (mode == 3) {
                        double[] m = MotionTrackApply.pictureToCanvas(target, time, stage);
                        adjust(m[0] * du + m[1] * dv, m[3] * du + m[4] * dv);
                        return true;
                    }
                    if (mode == 1) {
                        box[0] = clamp(box[0] + du, 0, 1);
                        box[1] = clamp(box[1] + dv, 0, 1);
                    } else {
                        resize(0, edgeX, (x - image.left) / image.width());
                        resize(1, edgeY, (y - image.top) / image.height());
                    }
                    if (!boxMoved) hint.setText(R.string.tracking_step_track);
                    boxMoved = true;
                    invalidate();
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

        /** One side of the box goes to {@code to}, the other stays. */
        private void resize(int axis, int side, double to) {
            if (side == 0) return;
            double fixed = box[axis] - side * box[axis + 2] / 2, length = clamp((clamp(to, 0, 1) - fixed) * side, 0.02, 1);
            box[axis + 2] = length;
            box[axis] = fixed + side * length / 2;
        }
    }

    /** Under the time bar: which part of the clip is tracked (red where the object was hard to find). */
    private final class RangeBar extends View {
        private final Paint p = new Paint();

        RangeBar(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            float left = dp(16), w = getWidth() - 2 * left, h = getHeight() / 3f;
            p.setColor(0xFF33383B);
            c.drawRect(left, h, left + w, 2 * h, p);
            if (!tracked() || to <= from) return;
            MotionTracking m = data();
            for (int i = 0; i + 1 < m.count(); i++) {
                if (m.time(i + 1) - m.time(i) > 3f / VideoFrameReader.FPS) continue;   // not found in between
                float a = MotionTrackApply.timelineTime(target, m.time(i)), b = MotionTrackApply.timelineTime(target, m.time(i + 1));
                float lo = Math.max(from, Math.min(a, b)), hi = Math.min(to, Math.max(a, b));
                if (hi <= lo) continue;
                p.setColor(m.samples[i * MotionTracking.STRIDE + 5] < 0.6f ? 0xFFE0563C : 0xFF4FC3B0);
                c.drawRect(left + (lo - from) / (to - from) * w, h, left + (hi - from) / (to - from) * w + 1, 2 * h, p);
            }
        }
    }

    // ---- helpers --------------------------------------------------------------------------------------------------------------------------------

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    private float dp(float v) { return v * context.getResources().getDisplayMetrics().density; }

    private int dp(int v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(context);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private Button textButton(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private CheckBox option(int text) {
        CheckBox c = new CheckBox(context);
        c.setText(text);
        c.setTextColor(Color.WHITE);
        c.setTextSize(14);
        return c;
    }
}

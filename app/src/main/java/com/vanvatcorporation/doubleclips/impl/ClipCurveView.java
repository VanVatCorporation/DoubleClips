package com.vanvatcorporation.doubleclips.impl;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.vanvatcorporation.doubleclips.ClipCurve;
import com.vanvatcorporation.doubleclips.ClipCurve.Channel;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The clip's own curves drawn on the clip (see {@link ClipCurve}): an opacity line across the picture, a volume line across the waveform.
 * They show on every clip that has something to show (a keyframed curve, or a level other than the default); on the selected clip
 * the points can be edited in place:
 * <ul>
 * <li>drag a point: move it in time and level (it lets go of 100 % when it comes close); a tap on it moves the playhead there;</li>
 * <li>double-tap the line: add a point there; double-tap a point: delete it (the ImageGroupView forwards the double taps).</li>
 * </ul>
 * A touch that is not on a point is left alone (returns false), so the clip still scrolls, selects and long-press-drags as before.
 * Every gesture is ONE undo step, committed when the finger lifts.
 */
public class ClipCurveView extends View {

    /** What the view needs from the editor. */
    public interface Host {
        /** A snapshot of the clip's keyframes and static properties, taken before an edit. */
        Object begin(Clip clip);
        /** One finished gesture: records an undo step when the clip differs from {@code before}, and refreshes what shows keyframes. */
        void commit(String name, Clip clip, Object before);
        int frameRate();
        /** Puts the playhead at this timeline time. */
        void seek(float globalTime);
    }

    private Clip clip;
    private Host host;
    private boolean active;

    private final float density;
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unity = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int touchSlop;

    private static final class Strand {
        Channel ch;
        float top, bottom;
        List<Keyframe> keys = new ArrayList<>();

        float y(float value) {
            float t = (ch.clamp(value) - ch.min) / (ch.max - ch.min);
            return bottom - t * (bottom - top);
        }

        float valueAtY(float y) {
            float t = (bottom - y) / Math.max(1f, bottom - top);
            return ch.clamp(ch.min + t * (ch.max - ch.min));
        }
    }

    private final List<Strand> strands = new ArrayList<>();

    // The drag in progress.
    private Strand dragStrand;
    private Keyframe dragKey;
    private Object dragBefore;
    private float downX, downY, startTime, startValue;
    private boolean moved;
    private String chip;
    private float chipX, chipY;

    public ClipCurveView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        halo.setStyle(Paint.Style.STROKE);
        halo.setColor(0x73000000);
        halo.setStrokeWidth(3.4f * density);
        halo.setStrokeCap(Paint.Cap.ROUND);
        halo.setStrokeJoin(Paint.Join.ROUND);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(1.6f * density);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        unity.setStyle(Paint.Style.STROKE);
        unity.setColor(0x59FFFFFF);
        unity.setStrokeWidth(1f * density);
        unity.setPathEffect(new DashPathEffect(new float[]{3f * density, 4f * density}, 0));
        dotFill.setStyle(Paint.Style.FILL);
        dotFill.setColor(0xFFFFFFFF);
        dotRing.setStyle(Paint.Style.STROKE);
        dotRing.setColor(0xD9141418);
        dotRing.setStrokeWidth(1.5f * density);
        chipBg.setColor(0xE6141418);
        chipText.setColor(0xFFFFFFFF);
        chipText.setTextSize(11f * density);
        chipText.setFakeBoldText(true);
        setWillNotDraw(false);
    }

    public void bind(Clip clip, Host host) {
        this.clip = clip;
        this.host = host;
        invalidate();
    }

    public boolean isActive() { return active; }

    public void setActive(boolean on) {
        if (on == active) return;
        active = on;
        invalidate();
    }

    /** The data changed (a keyframe edit, undo, the property sheet): draw it again. */
    public void refresh() { invalidate(); }

    // ── Layout ───────────────────────────────────────────────────────────────────

    private void buildStrands() { buildStrands(false); }

    /** @param includeAll true: every curve of the clip, even a flat default one (a double tap can start one). */
    private void buildStrands(boolean includeAll) {
        strands.clear();
        if (clip == null || getWidth() <= 1 || getHeight() <= 1 || clip.duration <= 0f) return;
        float h = getHeight();
        List<Channel> channels = ClipCurve.channelsOf(clip);
        boolean videoWithSound = clip.type == ClipType.VIDEO && channels.contains(Channel.VOLUME);
        for (Channel ch : channels) {
            if (!includeAll && !active && !worthShowing(ch)) continue;
            Strand s = new Strand();
            s.ch = ch;
            if (clip.type == ClipType.AUDIO) {
                s.top = 12f * density;
                s.bottom = h - 8f * density;
            } else if (videoWithSound) {
                float mid = Math.round(h * 0.5f);
                if (ch == Channel.VOLUME) { s.top = mid + 3f * density; s.bottom = h - 4f * density; }
                else { s.top = 9f * density; s.bottom = mid - 3f * density; }
            } else {
                s.top = 9f * density;
                s.bottom = h - 9f * density;
            }
            if (s.bottom - s.top < 8f * density) continue;
            s.keys = ClipCurve.points(clip, ch);
            strands.add(s);
        }
    }

    /** Is there anything worth drawing on a clip nobody is editing: a keyframed curve, or a level other than the default. */
    private boolean worthShowing(Channel ch) {
        return ClipCurve.animated(clip, ch) || Math.abs(ClipCurve.plain(clip, ch) - 1f) > 0.005f;
    }

    private float pxPerSecond() {
        return getWidth() / Math.max(0.001f, clip.duration);
    }

    private TreeSet<Float> sampleXs(Strand s) {
        TreeSet<Float> set = new TreeSet<>();
        float w = getWidth();
        set.add(0f);
        set.add(w);
        if (!s.keys.isEmpty()) {
            float pps = pxPerSecond();
            for (Keyframe k : s.keys) set.add(Math.max(0f, Math.min(w, k.getLocalTime() * pps)));
            float step = Math.max(4f * density, w / 300f);
            for (float x = step; x < w; x += step) set.add(x);
        }
        return set;
    }

    // ── Drawing ──────────────────────────────────────────────────────────────────

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        buildStrands();
        if (strands.isEmpty()) return;
        float pps = pxPerSecond();
        for (Strand s : strands) {
            if (active && s.ch == Channel.VOLUME) canvas.drawLine(0, s.y(1f), getWidth(), s.y(1f), unity);
            Path p = new Path();
            boolean first = true;
            for (float x : sampleXs(s)) {
                float y = s.y(ClipCurve.valueAt(clip, s.ch, x / pps));
                if (first) { p.moveTo(x, y); first = false; } else p.lineTo(x, y);
            }
            canvas.drawPath(p, halo);
            canvas.drawPath(p, line);
            float r = (active ? 6f : 2.8f) * density;
            for (Keyframe k : s.keys) {
                float cx = k.getLocalTime() * pps, cy = s.y(ClipCurve.pointValue(clip, s.ch, k));
                canvas.drawCircle(cx, cy, r, dotFill);
                canvas.drawCircle(cx, cy, r, dotRing);
            }
        }
        if (chip != null && moved) {
            float tw = chipText.measureText(chip);
            float padX = 8f * density, ch = 20f * density;
            float left = Math.max(0f, Math.min(getWidth() - tw - 2 * padX, chipX - tw / 2f - padX));
            float top = Math.max(0f, chipY - ch - 14f * density);
            canvas.drawRoundRect(new RectF(left, top, left + tw + 2 * padX, top + ch), 7f * density, 7f * density, chipBg);
            canvas.drawText(chip, left + padX, top + ch * 0.72f, chipText);
        }
    }

    /** "Opacity" / "Volume" in the app's language (the same strings as the property sheet). */
    private String labelOf(Channel ch) {
        return getContext().getString(ch == Channel.VOLUME ? com.vanvatcorporation.doubleclips.R.string.volume
                                                           : com.vanvatcorporation.doubleclips.R.string.opacity);
    }

    // ── Gestures ─────────────────────────────────────────────────────────────────

    private Strand strandOfPoint(float x, float y, Keyframe[] found) {
        float pps = pxPerSecond();
        float reach = 22f * density;
        float best = reach * reach;
        Strand bestStrand = null;
        for (Strand s : strands) {
            for (Keyframe k : s.keys) {
                float dx = x - k.getLocalTime() * pps, dy = y - s.y(ClipCurve.pointValue(clip, s.ch, k));
                float d2 = dx * dx + dy * dy;
                if (d2 <= best) { best = d2; bestStrand = s; found[0] = k; }
            }
        }
        return bestStrand;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!active || clip == null || host == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                buildStrands();
                Keyframe[] found = new Keyframe[1];
                Strand s = strandOfPoint(e.getX(), e.getY(), found);
                if (s == null) return false;          // not on a point: the clip handles it
                dragStrand = s;
                dragKey = found[0];
                dragBefore = host.begin(clip);
                downX = e.getX();
                downY = e.getY();
                startTime = dragKey.getLocalTime();
                startValue = ClipCurve.pointValue(clip, s.ch, dragKey);
                moved = false;
                chip = null;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragKey == null) return false;
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!moved && Math.hypot(dx, dy) < touchSlop) return true;
                moved = true;
                ClipCurve.movePoint(clip, dragStrand.ch, dragKey, startTime + dx / pxPerSecond());
                float y = dragStrand.y(startValue) + dy;
                float value = dragStrand.valueAtY(y);
                if (Math.abs(y - dragStrand.y(1f)) < 6f * density) value = 1f;   // easy to put back to "as recorded"
                ClipCurve.setPointValue(clip, dragStrand.ch, dragKey, value);
                chip = String.format(Locale.US, "%.2fs  %s %d%%", dragKey.getLocalTime(), labelOf(dragStrand.ch), Math.round(value * 100));
                chipX = dragKey.getLocalTime() * pxPerSecond();
                chipY = dragStrand.y(value);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragKey == null) return false;
                Keyframe key = dragKey;
                Strand s = dragStrand;
                Object before = dragBefore;
                boolean wasMoved = moved;
                dragKey = null;
                dragStrand = null;
                dragBefore = null;
                moved = false;
                chip = null;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (wasMoved) {
                    clip.keyframes.reassignKeyframes(host.frameRate());   // the points land on whole frames
                    host.commit("Move " + s.ch.label + " point", clip, before);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    host.seek(clip.startTime + key.getLocalTime());
                }
                invalidate();
                return true;
            }
            default:
                return dragKey != null;
        }
    }

    /**
     * A double tap at this spot of the clip: on a point it deletes the point, on the line it adds one. Returns true when it did something.
     * Called by the ImageGroupView, whatever the selection did to the clip meanwhile, so it does not look at {@link #isActive()}.
     */
    public boolean onDoubleTap(float x, float y) {
        if (clip == null || host == null) return false;
        buildStrands(true);
        Keyframe[] found = new Keyframe[1];
        Strand onPoint = strandOfPoint(x, y, found);
        if (onPoint != null) {
            Object before = host.begin(clip);
            ClipCurve.removePoint(clip, onPoint.ch, found[0]);
            host.commit("Delete " + onPoint.ch.label + " point", clip, before);
            invalidate();
            return true;
        }
        float pps = pxPerSecond();
        float reach = 18f * density;
        for (Strand s : strands) {
            float lineY = s.y(ClipCurve.valueAt(clip, s.ch, x / pps));
            if (Math.abs(y - lineY) > reach) continue;
            Object before = host.begin(clip);
            if (ClipCurve.addPoint(clip, s.ch, x / pps, host.frameRate()) == null) return false;
            host.commit("Add " + s.ch.label + " point", clip, before);
            invalidate();
            return true;
        }
        return false;
    }
}

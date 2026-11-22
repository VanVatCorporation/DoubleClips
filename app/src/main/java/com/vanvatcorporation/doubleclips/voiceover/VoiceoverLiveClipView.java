package com.vanvatcorporation.doubleclips.voiceover;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

/**
 * The temporary clip shown on the timeline while a voiceover is being recorded: a box that grows with the take and draws
 * its live waveform (desktop VoiceoverLiveClip). A view only - nothing of it is in the project until the recording ends and
 * the real audio clip replaces it. Only the part inside the canvas clip (what is on screen) is drawn, so a long take at a
 * high zoom costs nothing extra. It never takes a touch from the timeline.
 */
public final class VoiceoverLiveClipView extends View {

    private static final double BLOCK_SECONDS = 0.02;       // one min/max pair per 20 ms (VoiceRecorder)

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint();
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Rect visible = new Rect();
    private final String name;

    private float[] peaks = new float[0];
    private int blocks;
    private float pps = 100f;

    public VoiceoverLiveClipView(Context context, String name) {
        super(context);
        this.name = name;
        float d = context.getResources().getDisplayMetrics().density;
        fill.setColor(0x617A3CC8);                           // #7a3cc8 at 38 %
        stroke.setColor(0xFFB38CFF);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.5f * d);
        wave.setColor(0xE6FFFFFF);
        wave.setStrokeWidth(1f);
        label.setColor(0xFFFFFFFF);
        label.setTextSize(10f * d);
        label.setFakeBoldText(true);
        setClickable(false);
        setFocusable(false);
    }

    /** @param peaks min/max pairs, one per 20 ms, from the start of the take (the first {@code blocks} are valid) */
    public void update(float pixelsPerSecond, double seconds, float[] peaks, int blocks) {
        this.pps = pixelsPerSecond;
        this.peaks = peaks;
        this.blocks = blocks;
        int width = (int) Math.max(2, Math.round(seconds * pixelsPerSecond));
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && lp.width != width) {
            lp.width = width;
            setLayoutParams(lp);
        }
        invalidate();
    }

    /** Never steals a touch from the timeline. */
    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        return false;
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        box.set(0, 0, w, h);
        canvas.drawRoundRect(box, 6, 6, fill);
        canvas.drawRoundRect(box, 6, 6, stroke);
        canvas.drawText(name, 6 * getResources().getDisplayMetrics().density, label.getTextSize() + 2, label);

        if (!canvas.getClipBounds(visible)) return;
        int x0 = Math.max(0, visible.left), x1 = Math.min((int) w, visible.right);
        float mid = h / 2f, amp = h * 0.42f;
        for (int x = x0; x < x1; x++) {
            double t0 = x / (double) pps, t1 = (x + 1) / (double) pps;
            int b0 = (int) (t0 / BLOCK_SECONDS), b1 = Math.max(b0 + 1, (int) Math.ceil(t1 / BLOCK_SECONDS));
            float lo = 0, hi = 0;
            for (int b = b0; b < b1 && b < blocks; b++) {
                lo = Math.min(lo, peaks[2 * b]);
                hi = Math.max(hi, peaks[2 * b + 1]);
            }
            float top = mid - hi * amp, bottom = mid - lo * amp;
            if (bottom - top < 1) {
                top = mid - 0.5f;
                bottom = mid + 0.5f;
            }
            canvas.drawLine(x + 0.5f, top, x + 0.5f, bottom, wave);
        }
    }
}

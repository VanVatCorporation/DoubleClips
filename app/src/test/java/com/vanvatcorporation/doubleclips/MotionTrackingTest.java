package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Motion tracking: the clip stays on the object, its own movement comes back, and long tracks export. */
public class MotionTrackingTest {
    private static final MotionTrackApply.Stage STAGE = new MotionTrackApply.Stage(1920, 1080, false, 30);

    private static Clip video(float start, float duration) { return new Clip("v.mp4", start, duration, 0, ClipType.VIDEO, false, 1280, 720); }

    private static Clip image(float start, float duration) {
        Clip c = new Clip("i.png", start, duration, 1, ClipType.IMAGE, false, 200, 100);
        c.videoProperties.valuePosX = 700;
        c.videoProperties.valuePosY = 300;
        return c;
    }

    private static double[] pathAt(double s) {
        return new double[]{0.5 + 0.3 * Math.sin(1.3 * s), 0.5 + 0.2 * Math.cos(2.1 * s), 0.1 * (1 + 0.1 * s), 0.2 * (1 + 0.1 * s)};
    }

    private static MotionTracking track(Clip clip, float anchor, float seconds) {
        MotionTracking m = new MotionTracking();
        MotionTrackApply.rememberBase(clip, m);
        m.target = "v.mp4";
        m.anchorTime = anchor;
        List<float[]> s = new ArrayList<>();
        for (int i = 0; i <= seconds * 30; i++) {
            double[] p = pathAt(i / 30.0);
            s.add(new float[]{i / 30f, (float) p[0], (float) p[1], (float) p[2], (float) p[3], 1f});
        }
        m.replace(0, seconds, s);
        clip.motionTracking = m;
        return m;
    }

    private static double[] objectOnCanvas(Clip v, float t) {
        double[] m = MotionTrackApply.pictureToCanvas(v, t, STAGE), p = pathAt(MotionTrackApply.sourceTime(v, t));
        return new double[]{m[0] * p[0] + m[1] * p[1] + m[2], m[3] * p[0] + m[4] * p[1] + m[5]};
    }

    private static double[] middle(Clip c, float t) {
        double[] q = MotionTrackApply.quad(c, t, STAGE, null);
        return new double[]{(q[0] + q[4]) / 2, (q[1] + q[5]) / 2};
    }

    private static float at(Clip c, float t, ValueType v) { return c.keyframes.getValueAtTime(c, t, v); }

    private void staysAtTheSameGap(Clip v, Clip c, float anchorSource) {
        MotionTracking m = track(c, anchorSource, v.originalDuration);
        m.followDistance = false;
        double[] own = middle(c, c.startTime);
        MotionTrackApply.apply(c, v, STAGE, null);
        float[] meet = MotionTrackApply.overlap(v, c);
        double[] first = objectOnCanvas(v, MotionTrackApply.timelineTime(v, anchorSource));
        for (float t = meet[0] + 0.1f; t < meet[1] - 0.1f; t += 0.017f) {
            double[] o = objectOnCanvas(v, t), p = middle(c, t);
            assertEquals("x at " + t, own[0] - first[0], p[0] - o[0], 5);
            assertEquals("y at " + t, own[1] - first[1], p[1] - o[1], 5);
        }
    }

    @Test public void followsThroughTrimSpeedAndTransform() {
        Clip v = video(1f, 4f);
        v.originalDuration = 10f;
        v.startClipTrim = 1f;
        v.endClipTrim = 3f;
        v.videoProperties.valueSpeed = 1.5f;
        v.videoProperties.valuePosX = 200;
        v.videoProperties.valueScaleX = 1.3f;
        v.videoProperties.valueScaleY = 0.9f;
        v.videoProperties.valueRot = 25;
        staysAtTheSameGap(v, image(1.5f, 6f), 2f);
    }

    @Test public void followsReversedMirroredCroppedVideo() {
        Clip v = video(0f, 5f);
        v.isReverse = true;
        v.videoProperties.flipH = true;
        v.videoProperties.valueCropZoom = 1.6f;
        v.videoProperties.valueCropPanX = 0.5f;
        staysAtTheSameGap(v, image(0f, 5f), 4f);
    }

    /** The picture's middle, corner and mirrored corner land where the shaders put them. */
    @Test public void cropAndMirrorMapThePicture() {
        Clip v = video(0f, 5f);
        v.videoProperties.valueCropZoom = 2f;
        v.videoProperties.valueCropPanX = 1f;   // the right half of the picture fills the frame
        double[] m = MotionTrackApply.pictureToCanvas(v, 0f, STAGE);
        assertEquals(0, m[0] * 0.5 + m[2], 1e-3);
        assertEquals(1280, m[0] + m[2], 1e-3);
        v.videoProperties.flipH = true;
        m = MotionTrackApply.pictureToCanvas(v, 0f, STAGE);
        assertEquals(1280, m[0] * 0.5 + m[2], 1e-3);
    }

    @Test public void growsWithTheObject() {
        Clip v = video(0f, 5f), c = image(0f, 5f);
        track(c, 0f, 5f).followSize = true;
        MotionTrackApply.apply(c, v, STAGE, null);
        assertEquals(1f, at(c, 0f, ValueType.ScaleX), 0.02f);
        assertEquals(1.4f, at(c, 4f, ValueType.ScaleX), 0.03f);
        double[] o0 = objectOnCanvas(v, 0f), o4 = objectOnCanvas(v, 4f), own = {800, 350}, p = middle(c, 4f);
        assertEquals(o4[0] + (own[0] - o0[0]) * 1.4, p[0], 8);
        assertEquals(o4[1] + (own[1] - o0[1]) * 1.4, p[1], 8);
    }

    @Test public void ownMovementAndOtherKeyframesSurvive() {
        Clip v = video(0f, 5f), c = image(0f, 5f);
        c.keyframes.setKey(ValueType.PosX, 0f, 100, c, 30, EasingType.EASE_IN_OUT_SINE);
        c.keyframes.setKey(ValueType.PosX, 3f, 900, c, 30, EasingType.LINEAR);
        c.keyframes.setKey(ValueType.Opacity, 1f, 0.2f, c, 30, EasingType.LINEAR);
        c.keyframes.setKey(ValueType.Opacity, 3f, 1f, c, 30, EasingType.LINEAR);
        float[] x = new float[50];
        for (int i = 0; i < 50; i++) x[i] = at(c, i * 0.1f, ValueType.PosX);
        MotionTracking m = track(c, 0f, 5f);
        m.followDistance = false;
        MotionTrackApply.apply(c, v, STAGE, null);
        double[] o0 = objectOnCanvas(v, 0f);
        for (int i = 1; i < 49; i++) {
            assertEquals(x[i] + objectOnCanvas(v, i * 0.1f)[0] - o0[0], at(c, i * 0.1f, ValueType.PosX), 5);
        }
        assertEquals(0.6f, at(c, 2f, ValueType.Opacity), 1e-3);
        m.enabled = false;
        MotionTrackApply.apply(c, v, STAGE, null);
        for (int i = 0; i < 50; i++) assertEquals(x[i], at(c, i * 0.1f, ValueType.PosX), 0.01f);
        assertEquals(0.6f, at(c, 2f, ValueType.Opacity), 1e-3);
        assertEquals(3, c.keyframes.keyframes.size());   // 0 s, 1 s, and 3 s which holds both
    }

    @Test public void applyingAgainChangesNothingAndMovingShiftsTheWholeTrack() {
        Clip v = video(0f, 5f), c = image(0f, 5f);
        track(c, 0f, 5f);
        MotionTrackApply.apply(c, v, STAGE, null);
        int n = c.keyframes.keyframes.size();
        double[] before = middle(c, 2.5f), start = middle(c, 0f);
        MotionTrackApply.apply(c, v, STAGE, null);
        assertEquals(n, c.keyframes.keyframes.size());
        assertTrue("few keyframes: " + n, n < 75);
        MotionTrackApply.adjust(c, v, STAGE, null, 2.5f, 40, -25, 1, 1);
        assertEquals(before[0] + 40, middle(c, 2.5f)[0], 1.5);
        assertEquals(before[1] - 25, middle(c, 2.5f)[1], 1.5);
        assertTrue(middle(c, 0f)[0] > start[0] + 25);
    }

    @Test public void splitGoesOnWhereTheCutWas() {
        Clip v = video(0f, 5f), c = image(0f, 5f);
        track(c, 0f, 5f);
        MotionTrackApply.apply(c, v, STAGE, null);
        double[] want = middle(c, 3.4f);
        Clip second = new Clip(c);
        second.startTime = 2f;
        second.duration = 3f;
        KeyframeCut.shift(second, -2f, 30);
        KeyframeCut.foldStart(second, 30);
        assertEquals(want[0], middle(second, 3.4f)[0], 1.5);
        assertEquals(want[1], middle(second, 3.4f)[1], 1.5);
        assertEquals(want[0], middle(c, 3.4f)[0], 0);
        MotionTrackApply.apply(second, v, STAGE, null);
        assertEquals(want[0], middle(second, 3.4f)[0], 3);
    }

    @Test public void trackingAgainReplacesOnlyThatPart() {
        MotionTracking m = track(image(0f, 5f), 0f, 5f);
        List<float[]> fresh = new ArrayList<>();
        for (int i = 90; i <= 120; i++) fresh.add(new float[]{i / 30f, 0.9f, 0.9f, 0.1f, 0.1f, 1f});
        m.replace(3f - 1 / 60f, 5f, fresh);
        assertEquals(121, m.count());
        assertEquals(0.9f, m.samples[90 * MotionTracking.STRIDE + 1], 0);
        assertNotEquals(0.9f, m.samples[89 * MotionTracking.STRIDE + 1], 0.01f);
    }

    @Test public void savedAndLoaded() {
        Clip c = image(0f, 5f);
        MotionTracking m = track(c, 0f, 1f);
        c.keyframes.setKey(ValueType.PosX, 0f, 100, c, 30, EasingType.EASE_IN_OUT_SINE);
        MotionTrackApply.rememberBase(c, m);
        String json = ProjectGson.forLoad().toJson(c);
        Clip back = ProjectGson.forLoad().fromJson(json, Clip.class);
        assertTrue(MotionTracking.same(m, back.motionTracking));
    }

    /** Hundreds of keyframes: the FFmpeg expression says the same as the preview, and isn't nested too deep for FFmpeg. */
    @Test public void longTrackExportsWithFFmpeg() {
        Clip c = image(0f, 20f);
        for (int i = 0; i < 400; i++) {
            Keyframe k = new Keyframe(i / 20f, new EditingActivity.VideoProperties(), i == 200 ? EasingType.EASE_IN_QUAD : EasingType.LINEAR);
            k.value.valuePosX = (float) (500 + 300 * Math.sin(i / 9.0));
            c.keyframes.keyframes.add(k);
        }
        String expr = FFmpegEdit.getKeyframeFFmpegExpr(c.keyframes.keyframes, c, 0, ValueType.PosX);
        for (float t = 0; t < 20.5f; t += 0.013f) {
            assertEquals(at(c, t, ValueType.PosX), FFmpegExprEval.eval(expr, FFmpegExprEval.vars("t", t)), 0.05);
        }
        int depth = 0, deepest = 0;
        for (char ch : expr.toCharArray()) { if (ch == '(') deepest = Math.max(deepest, ++depth); else if (ch == ')') depth--; }
        assertTrue("depth " + deepest, deepest < 40);
    }
}

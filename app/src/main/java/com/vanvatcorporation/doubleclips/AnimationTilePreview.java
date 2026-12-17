package com.vanvatcorporation.doubleclips;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.List;

/**
 * The picture on an In / Out animation tile: a sample card drawn with the animation's own channels at a progress (move, scale,
 * rotate, fade, saturation, brightness, contrast, exposure). Blur, warp and edge channels are not drawn, so those animations show
 * their motion only; the tile is a hint, the preview shows the real animation.
 */
public final class AnimationTilePreview {
    public static final int SIDE = 192;
    private static final int LOOP_FRAMES = 20;

    private AnimationTilePreview() { }

    public static Bitmap still(ClipAnimation animation) { return frame(animation, 0.5f); }

    /** Runs once, then the card rests for a moment. */
    public static List<Bitmap> loop(ClipAnimation animation) {
        List<Bitmap> frames = new ArrayList<>();
        int run = LOOP_FRAMES * 3 / 4;
        for (int i = 0; i < LOOP_FRAMES; i++) frames.add(frame(animation, i < run ? i / (float) (run - 1) : 1f));
        return frames;
    }

    public static Bitmap frame(ClipAnimation animation, float progress) {
        ClipAnimationFrame f = animation == null ? ClipAnimationFrame.NEUTRAL : animation.evaluate(progress);
        Bitmap bmp = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(0xFF26262B);
        float cardW = SIDE * 0.5f, cardH = SIDE * 0.5f;
        float cx = SIDE / 2f + f.offsetX() * SIDE, cy = SIDE / 2f + f.offsetY() * SIDE;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, -cardH / 2f, 0, cardH / 2f, 0xFFF2733F, 0xFF4A6FE8, Shader.TileMode.CLAMP));
        float sat = f.saturation(), con = f.contrast(), br = f.brightness() * 0.1f * 255f, ex = f.exposure();
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(sat);
        float k = con * ex;
        float off = ((0.5f * (1f - con)) * 255f + br) * ex;
        cm.postConcat(new ColorMatrix(new float[]{k, 0, 0, 0, off, 0, k, 0, 0, off, 0, 0, k, 0, off, 0, 0, 0, 1, 0}));
        paint.setColorFilter(new ColorMatrixColorFilter(cm));
        paint.setAlpha(Math.round(255f * Math.max(0f, Math.min(1f, f.opacity()))));
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(f.rotationDegrees());
        float s = Math.max(f.scale(), 0.001f);
        canvas.scale(s, s);
        canvas.drawRoundRect(new RectF(-cardW / 2f, -cardH / 2f, cardW / 2f, cardH / 2f), 10, 10, paint);
        Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG);
        sun.setColor(Color.rgb(255, 240, 150));
        sun.setColorFilter(paint.getColorFilter());
        sun.setAlpha(paint.getAlpha());
        canvas.drawCircle(cardW * 0.2f, -cardH * 0.2f, cardW * 0.12f, sun);
        canvas.restore();
        return bmp;
    }
}

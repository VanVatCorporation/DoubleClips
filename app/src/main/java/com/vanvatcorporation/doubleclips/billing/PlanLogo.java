package com.vanvatcorporation.doubleclips.billing;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;

import com.vanvatcorporation.doubleclips.R;

/**
 * A plan's name as its logo, the same in every Van Vat product: the feather V, whose feather reaches over the first letter, then the name in
 * the metal of the plan. Free is iron grey, Personal bronze, Pro silver, Business gold.
 */
public final class PlanLogo extends View {
    private static final String FEATHER = "M235.03 360.74C235.01 360.39 234.47 359.9 234.46 359.38C234.29 352.36 239.75 338.11 242.1 331.12C260.33 277.03 289.36 226.19 323.82 180.82C333.78 167.72 344.27 154.96 354.94 142.44C359.72 136.84 365.68 131.12 369.6 125.51C331.91 157.64 301.35 198.73 275.59 240.75C270.22 249.51 265.42 258.75 260.74 267.91C259.11 271.1 254.08 282.92 252.4 284.8C252.05 285.19 251.26 285.12 251.05 285.36C250.9 285.09 250.15 284.97 249.92 284.46C247.81 279.78 247.48 272.99 246.87 267.91C243.17 236.75 253.46 205.74 268.58 178.87C271.1 174.38 278.03 161.79 281.95 159.13C282.23 158.95 282.68 159.2 282.94 158.99C284.46 168.38 283.06 178.36 285.48 187.97C287.54 179.5 288.12 169.77 290.87 161.03C297.07 141.39 309.48 126.07 325.09 112.97C329.72 109.08 334.24 105.2 339.54 102.97C338.93 110.55 336.56 118.2 336.81 126C341.53 116.57 344.63 105.62 351.99 97.26C356.59 92.04 361.93 87.36 367.91 83.76C385.54 73.12 426.88 60.55 447.02 63.48C446.87 63.77 447.15 64.43 446.88 64.92C444.91 68.43 441.58 71.33 439.3 74.68C436.34 79.03 433.97 83.96 431.82 88.75C420.97 112.92 422.86 128.23 397.87 144.22C391.16 148.52 383 151.74 376.81 155.76C383.22 155.52 389.7 154.22 395.76 151.97C399.21 150.68 403.54 147.51 407.2 147.24C407.52 147.22 407.77 147.69 408.09 147.63C404.92 157.8 398.79 168.15 392.95 177.21C378.11 200.25 361.03 216.92 335.7 228.08C330.09 230.55 324.12 232.29 318.45 234.48C327.22 235.42 337.15 234.17 345.76 231.38C349.42 230.19 353.06 227.77 356.8 227C357.3 226.9 357.93 227.32 358.22 227.28C348.68 248.16 320.48 272.71 300.31 283.53C295.15 286.31 289.95 288.76 284.42 290.73C280.58 292.1 276.3 293 272.69 294.91C271.22 295.69 270.09 296.83 269.21 298.22C263.66 306.97 259.57 320.68 256.24 330.62C251.9 343.58 249.43 355.84 235.03 360.74Z";
    private static final float UNITS = 136, LEFT = 180, TOP = 105;      // the drawing: units in one text size, its corner
    private static final float[] STOPS = {0, .25f, .5f, .75f, 1};
    private static final int[] FEATHER_LIGHT = {0xFFB455B8, 0xFF797DC6, 0xFF5BBBD7, 0xFF407BCE, 0xFF3353BD};
    private static final int[] FEATHER_DARK = {0xFFF0ABFC, 0xFFC4B5FD, 0xFFA5F3FC, 0xFF7DD3FC, 0xFFDBEAFE};
    private static Path feather, stem;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), stemPaint = new Paint(Paint.ANTI_ALIAS_FLAG), featherPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String name = "";
    private float em = 1;

    public PlanLogo(Context c) { this(c, null); }

    public PlanLogo(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        if (feather == null) {
            Path f = PathParser.createPathFromPathData(FEATHER);
            Matrix m = new Matrix();
            m.setValues(new float[]{.86004f, -.00027f, 62.96f, .00027f, .86004f, 52.285f, 0, 0, 1});
            f.transform(m);
            stem = PathParser.createPathFromPathData("M184 201 L223 201 L268 306 Q262 332 250 357 Z");
            feather = f;
        }
    }

    /** {@code key}: the plan; {@code plan}: what the server calls it. */
    public void set(String key, String plan, float sp) {
        name = shortName(plan);
        em = sp * getResources().getDisplayMetrics().scaledDensity;
        text.setTextSize(em);
        boolean dark = dark(getContext());
        int color = tone(getContext(), key);
        text.setColor(color);
        text.setShader(null);
        stemPaint.setColor(color);
        stemPaint.setShader(null);
        featherPaint.setShader(new LinearGradient(446.6f, 86.8f, 199.8f, 294, dark ? FEATHER_DARK : FEATHER_LIGHT, STOPS, Shader.TileMode.CLAMP));
        float width = text.measureText(name);
        if ("pro".equals(key)) text.setShader(shine(width, dark ? new int[]{0xFFB9C6D6, 0xFFFFFFFF, 0xFFB9C6D6} : new int[]{0xFF475A73, 0xFF5F7390, 0xFF475A73}));
        if ("business".equals(key)) {
            text.setShader(shine(width, dark ? new int[]{0xFFE0AB1E, 0xFFF2C94C, 0xFFFFFBE6, 0xFFF2C94C, 0xFFE0AB1E} : new int[]{0xFF855C00, 0xFFA27103, 0xFFC28E0C, 0xFFA27103, 0xFF855C00}));
            stemPaint.setShader(new LinearGradient(184, 201, 290, 330, new int[]{color, dark ? 0xFFFFF3BF : 0xFFD9A520, color}, new float[]{.1f, .45f, .85f}, Shader.TileMode.CLAMP));
        }
        setContentDescription(fullName(key, plan));
        requestLayout();
        invalidate();
    }

    private static Shader shine(float width, int[] colors) { return new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.CLAMP); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize((int) Math.ceil(em * 1.29f + Math.max(text.measureText(name), em * .68f)), w), resolveSize((int) Math.ceil(em * 2.15f), h));
    }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(em / UNITS, em / UNITS);
        c.translate(-LEFT, -TOP);
        c.drawPath(stem, stemPaint);
        c.drawPath(feather, featherPaint);
        c.restore();
        c.translate(em * 1.29f, em * 1.89f);        // from here on, so that the shine starts at the first letter
        c.drawText(name, 0, 0, text);
    }

    // ── names and colours ───────────────────────────────────────────────────

    private static String shortName(String plan) { return plan == null ? "" : plan.startsWith("VanVat ") ? plan.substring(7) : plan; }

    /** For plain text, "VanVat Pro". A plan this app doesn't know keeps the name it has. */
    public static String fullName(String key, String plan) {
        return PlanRules.rank(key) > 0 || "free".equals(key) ? "VanVat " + shortName(plan) : plan == null ? "" : plan;
    }

    static boolean dark(Context c) { return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }

    /** Readable as text on the app's surfaces. */
    public static int tone(Context c, String key) {
        return c.getColor("personal".equals(key) ? R.color.plan_personal : "pro".equals(key) ? R.color.plan_pro : "business".equals(key) ? R.color.plan_business : R.color.plan_free);
    }

    /** What is written on a button in the {@link #tone}. */
    public static int onTone(Context c) { return dark(c) ? 0xFF1B1B1D : 0xFFFFFFFF; }

    /** The surface with a breath of the plan's colour. */
    public static int tint(Context c, String key, int surface, float amount) {
        return ColorUtils.blendARGB(surface, "business".equals(key) ? 0xFFF0C33C : tone(c, key), amount);
    }

    /** One line about who the plan is for; 0 = nothing to say. */
    public static int about(String key) {
        return "personal".equals(key) ? R.string.plans_about_personal : "pro".equals(key) ? R.string.plans_about_pro : "business".equals(key) ? R.string.plans_about_business : 0;
    }
}

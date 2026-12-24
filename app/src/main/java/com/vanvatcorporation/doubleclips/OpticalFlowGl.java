package com.vanvatcorporation.doubleclips;

import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Optical flow and motion blur on the GPU (OpenGL ES 3.0): the picture BETWEEN two decoded frames of a clip (a slowed-down
 * clip's in-between frames), made by finding how things move from the first frame to the second and pulling both frames
 * along that motion, and the streak of motion blur along the same motion. The same three shaders and the same passes as
 * Desktop's OpticalFlowGl, ported from GLSL 330 to GLSL ES 3.00.
 *
 * <p>Fragment passes only. Per pair of frames, once: a Gaussian pyramid of both frames (not glGenerateMipmap: the plain 2 x 2
 * averages of mipmaps let patterns finer than two pixels through as noise at the coarse levels, and the motion search then
 * locks onto the wrong bar of a keyboard, a grille, fabric: patches of doubled, shifted stripes). Per output picture:
 * <ol>
 * <li>the motion, coarse to fine: the coarsest level is a block match (the big jumps), every finer level starts from the
 *     median of the coarser one and is improved by Lucas-Kanade steps with a median of the motion after each. It is found at
 *     the new frame's own pixels, so there are no holes;</li>
 * <li>compose: frame A pulled forward and frame B pulled back by that motion, mixed, with a plain cross-fade where the match
 *     is bad or no better than no motion; or</li>
 * <li>streak: the picture smeared along the motion ("Speed" passes, the last one mixes the sharp picture back in: Blend).</li>
 * </ol>
 * The two frames come in as mipmapped RGBA8 textures (see {@link #createFrameTexture}, {@link #blitFrame}) in the layout the
 * image shader samples (row 0 = top of the picture), and the result is such a texture too, so everything after it (mask,
 * chroma key, transform) treats it as any picture.
 *
 * <p>GL thread only. {@link #ready()} is false when this GPU or context can't do it (no ES 3.0, no half float render
 * targets, a shader that doesn't build): the caller then draws the plain frame.
 */
final class OpticalFlowGl {

    // The coarsest level's block match: search radius (candidates are start + step * (i, j), i and j from -radius to radius),
    // step in that level's pixels, block half size, block sampling stride; and the cost per pixel a candidate moves away from
    // "no motion". Tuned on Desktop (against real footage with repeating texture and against pictures with known motion).
    private static final int[] COARSE = {4, 1, 7, 2};
    private static final float COARSE_BIAS = 0.01f;
    // Lucas-Kanade steps (each followed by a median of the motion) at the coarsest level, the ones in between and the finest.
    private static final int LK_COARSE = 4, LK_MID = 2, LK_FINE = 2;
    private static final int LK_WIN = 2;
    private static final float LK_LAMBDA = 0.05f, LK_MAX_STEP = 1.0f;
    // Compose: the match cost relative to the block's contrast, and the jump of the motion between neighbours (flow pixels),
    // from "use the warped picture" (Lo) to "use the cross-fade" (Hi); and how much worse the two pulled pictures may agree
    // than the two frames do with no motion (ratio), measured on taps this many pixels apart.
    private static final float COST_LO = 0.4f, COST_HI = 1.0f, JUMP_LO = 3.0f, JUMP_HI = 8.0f;
    private static final float RATIO_LO = 0.8f, RATIO_HI = 1.2f, TAP_GAP = 2.0f;

    /** The blur is applied at most this many times to a picture however many the user types (the model keeps the number). */
    static final int MAX_BLUR_PASSES = 24;
    private static final int MAX_BLUR_TAPS = 48;
    /** The scene cut check looks at both frames shrunk to this size. */
    private static final int CUT_W = 128, CUT_H = 72;

    static final String FULLSCREEN_VERTEX =
            "#version 300 es\n" +
            "out vec2 vUV;\n" +
            "void main() {\n" +
            "    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n" +
            "    vUV = p;\n" +
            "    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n" +
            "}\n";

    static final String FRAGMENT_HEADER =
            "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp int;\n" +
            "precision highp sampler2D;\n";

    /** The coarsest level's block match, and the start (the median of the coarser level) of the finer ones (opticalflow_search.frag). */
    private static final String SEARCH_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform sampler2D uPrev;\n" +
            "uniform int uLod;\n" +
            "uniform int uHasPrev;\n" +
            "uniform float uAlpha;\n" +
            "uniform int uRadius;\n" +
            "uniform float uStep;\n" +
            "uniform int uWin;\n" +
            "uniform int uStride;\n" +
            "uniform float uBias;\n" +
            "uniform int uMedian;\n" +
            "out vec4 outFlow;\n" +
            "const int MAX_SAMPLES = 64;\n" +
            "float diff[MAX_SAMPLES];\n" +
            "float luma(vec3 c) {\n" +
            "    return dot(c, vec3(0.299, 0.587, 0.114));\n" +
            "}\n" +
            "void main() {\n" +
            "    vec2 size = vec2(textureSize(uA, uLod));\n" +
            "    vec2 p = gl_FragCoord.xy;\n" +
            "    vec2 start = vec2(0.0);\n" +
            "    if (uHasPrev == 1) {\n" +
            "        vec2 prevSize = vec2(textureSize(uPrev, 0));\n" +
            "        vec2 scale = size / prevSize;\n" +
            "        if (uMedian == 1) {\n" +
            "            vec2 px = 1.0 / prevSize;\n" +
            "            vec2 q = p / size;\n" +
            "            vec2 vx[9];\n" +
            "            int n9 = 0;\n" +
            "            for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {\n" +
            "                vec2 v = texture(uPrev, q + vec2(float(i), float(j)) * px).xy;\n" +
            "                vx[n9] = v; n9++;\n" +
            "            }\n" +
            "            float xs[9], ys[9];\n" +
            "            for (int k = 0; k < 9; k++) { xs[k] = vx[k].x; ys[k] = vx[k].y; }\n" +
            "            for (int a = 0; a < 5; a++) {\n" +
            "                for (int b = a + 1; b < 9; b++) {\n" +
            "                    if (xs[b] < xs[a]) { float t = xs[a]; xs[a] = xs[b]; xs[b] = t; }\n" +
            "                    if (ys[b] < ys[a]) { float t = ys[a]; ys[a] = ys[b]; ys[b] = t; }\n" +
            "                }\n" +
            "            }\n" +
            "            start = vec2(xs[4], ys[4]) * scale;\n" +
            "        } else {\n" +
            "            start = texture(uPrev, p / size).xy * scale;\n" +
            "        }\n" +
            "    }\n" +
            "    float lod = float(uLod);\n" +
            "    float best = 1e9;\n" +
            "    vec2 bestD = start;\n" +
            "    for (int j = -uRadius; j <= uRadius; j++) {\n" +
            "        for (int i = -uRadius; i <= uRadius; i++) {\n" +
            "            vec2 off = uStep * vec2(float(i), float(j));\n" +
            "            vec2 d = start + off;\n" +
            "            vec2 pa = p - uAlpha * d;\n" +
            "            vec2 pb = p + (1.0 - uAlpha) * d;\n" +
            "            int n = 0;\n" +
            "            for (int y = -uWin; y <= uWin; y += uStride) {\n" +
            "                for (int x = -uWin; x <= uWin; x += uStride) {\n" +
            "                    vec2 o = vec2(float(x), float(y));\n" +
            "                    float a = luma(textureLod(uA, (pa + o) / size, lod).rgb);\n" +
            "                    float b = luma(textureLod(uB, (pb + o) / size, lod).rgb);\n" +
            "                    if (n < MAX_SAMPLES) {\n" +
            "                        diff[n] = a - b;\n" +
            "                        n++;\n" +
            "                    }\n" +
            "                }\n" +
            "            }\n" +
            "            float mean = 0.0;\n" +
            "            for (int k = 0; k < n; k++) mean += diff[k];\n" +
            "            mean /= float(n);\n" +
            "            float sad = 0.0;\n" +
            "            for (int k = 0; k < n; k++) sad += abs(diff[k] - mean);\n" +
            "            float cost = sad / float(n) + uBias * length(off);\n" +
            "            if (cost < best) {\n" +
            "                best = cost;\n" +
            "                bestD = d;\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "    vec2 pa0 = p - uAlpha * bestD;\n" +
            "    float sumA = 0.0;\n" +
            "    int m = 0;\n" +
            "    for (int y = -uWin; y <= uWin; y += uStride) {\n" +
            "        for (int x = -uWin; x <= uWin; x += uStride) {\n" +
            "            if (m < MAX_SAMPLES) {\n" +
            "                diff[m] = luma(textureLod(uA, (pa0 + vec2(float(x), float(y))) / size, lod).rgb);\n" +
            "                sumA += diff[m];\n" +
            "                m++;\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "    float meanA = sumA / float(m);\n" +
            "    float contrast = 0.0;\n" +
            "    for (int k = 0; k < m; k++) contrast += abs(diff[k] - meanA);\n" +
            "    outFlow = vec4(bestD, best, contrast / float(m));\n" +
            "}\n";

    /** One half-size step of the Gaussian pyramid, X or Y (opticalflow_down.frag). */
    private static final String DOWN_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uSrc;\n" +
            "uniform int uHorizontal;\n" +
            "out vec4 outColor;\n" +
            "void main() {\n" +
            "    ivec2 c = ivec2(gl_FragCoord.xy);\n" +
            "    ivec2 sz = textureSize(uSrc, 0);\n" +
            "    const float w[6] = float[6](1.0, 5.0, 10.0, 10.0, 5.0, 1.0);\n" +
            "    vec4 sum = vec4(0.0);\n" +
            "    for (int i = 0; i < 6; i++) {\n" +
            "        ivec2 q = uHorizontal == 1 ? ivec2(2 * c.x - 2 + i, c.y) : ivec2(c.x, 2 * c.y - 2 + i);\n" +
            "        sum += w[i] * texelFetch(uSrc, clamp(q, ivec2(0), sz - 1), 0);\n" +
            "    }\n" +
            "    outColor = sum / 32.0;\n" +
            "}\n";

    /** One Lucas-Kanade step (opticalflow_lk.frag). */
    private static final String LK_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform sampler2D uFlow;\n" +
            "uniform float uAlpha;\n" +
            "uniform int uWin;\n" +
            "uniform float uLambda;\n" +
            "uniform float uMaxStep;\n" +
            "out vec4 outFlow;\n" +
            "vec2 gSize;\n" +
            "float L(sampler2D t, vec2 pos) {\n" +
            "    return dot(textureLod(t, pos / gSize, 0.0).rgb, vec3(0.299, 0.587, 0.114));\n" +
            "}\n" +
            "void main() {\n" +
            "    gSize = vec2(textureSize(uA, 0));\n" +
            "    vec2 p = gl_FragCoord.xy;\n" +
            "    vec2 d = texelFetch(uFlow, ivec2(gl_FragCoord.xy), 0).xy;\n" +
            "    float h00 = 0.0, h01 = 0.0, h11 = 0.0, b0 = 0.0, b1 = 0.0, sad = 0.0, sumA = 0.0, energy = 0.0;\n" +
            "    int n = 0;\n" +
            "    for (int y = -uWin; y <= uWin; y++) {\n" +
            "        for (int x = -uWin; x <= uWin; x++) {\n" +
            "            vec2 o = vec2(float(x), float(y));\n" +
            "            vec2 pa = p - uAlpha * d + o;\n" +
            "            vec2 pb = p + (1.0 - uAlpha) * d + o;\n" +
            "            float a = L(uA, pa);\n" +
            "            float b = L(uB, pb);\n" +
            "            vec2 ga = 0.5 * vec2(L(uA, pa + vec2(1.0, 0.0)) - L(uA, pa - vec2(1.0, 0.0)), L(uA, pa + vec2(0.0, 1.0)) - L(uA, pa - vec2(0.0, 1.0)));\n" +
            "            vec2 gb = 0.5 * vec2(L(uB, pb + vec2(1.0, 0.0)) - L(uB, pb - vec2(1.0, 0.0)), L(uB, pb + vec2(0.0, 1.0)) - L(uB, pb - vec2(0.0, 1.0)));\n" +
            "            vec2 g = (1.0 - uAlpha) * gb + uAlpha * ga;\n" +
            "            float r = b - a;\n" +
            "            float w = 1.0 / sqrt(r * r + 0.0004);\n" +
            "            h00 += w * g.x * g.x;\n" +
            "            h01 += w * g.x * g.y;\n" +
            "            h11 += w * g.y * g.y;\n" +
            "            b0 += w * g.x * r;\n" +
            "            b1 += w * g.y * r;\n" +
            "            sad += abs(r);\n" +
            "            sumA += a;\n" +
            "            energy += w * dot(g, g);\n" +
            "            n++;\n" +
            "        }\n" +
            "    }\n" +
            "    float lam = uLambda * (energy / float(n)) + 1e-5 * float(n);\n" +
            "    h00 += lam;\n" +
            "    h11 += lam;\n" +
            "    float det = h00 * h11 - h01 * h01;\n" +
            "    vec2 delta = vec2(0.0);\n" +
            "    if (abs(det) > 1e-12) delta = -vec2(h11 * b0 - h01 * b1, -h01 * b0 + h00 * b1) / det;\n" +
            "    float len = length(delta);\n" +
            "    if (len > uMaxStep) delta *= uMaxStep / len;\n" +
            "    float meanA = sumA / float(n);\n" +
            "    float contrast = 0.0;\n" +
            "    for (int y = -uWin; y <= uWin; y++) {\n" +
            "        for (int x = -uWin; x <= uWin; x++) {\n" +
            "            contrast += abs(L(uA, p - uAlpha * d + vec2(float(x), float(y))) - meanA);\n" +
            "        }\n" +
            "    }\n" +
            "    outFlow = vec4(d + delta, sad / float(n), contrast / float(n));\n" +
            "}\n";

    /** The median of the motion of 3 x 3 pixels (opticalflow_median.frag). */
    private static final String MEDIAN_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uFlow;\n" +
            "out vec4 outFlow;\n" +
            "void main() {\n" +
            "    ivec2 c = ivec2(gl_FragCoord.xy);\n" +
            "    ivec2 sz = textureSize(uFlow, 0);\n" +
            "    float xs[9], ys[9];\n" +
            "    int n = 0;\n" +
            "    vec2 zw = texelFetch(uFlow, c, 0).zw;\n" +
            "    for (int j = -1; j <= 1; j++) {\n" +
            "        for (int i = -1; i <= 1; i++) {\n" +
            "            vec2 v = texelFetch(uFlow, clamp(c + ivec2(i, j), ivec2(0), sz - 1), 0).xy;\n" +
            "            xs[n] = v.x;\n" +
            "            ys[n] = v.y;\n" +
            "            n++;\n" +
            "        }\n" +
            "    }\n" +
            "    for (int a = 0; a < 5; a++) {\n" +
            "        for (int b = a + 1; b < 9; b++) {\n" +
            "            if (xs[b] < xs[a]) { float t = xs[a]; xs[a] = xs[b]; xs[b] = t; }\n" +
            "            if (ys[b] < ys[a]) { float t = ys[a]; ys[a] = ys[b]; ys[b] = t; }\n" +
            "        }\n" +
            "    }\n" +
            "    outFlow = vec4(xs[4], ys[4], zw);\n" +
            "}\n";

    /** The new frame: A pulled forward, B pulled back, mixed; a cross-fade where the match is bad (opticalflow_compose.frag). */
    private static final String COMPOSE_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform sampler2D uFlow;\n" +
            "uniform float uAlpha;\n" +
            "uniform float uCostLo;\n" +
            "uniform float uCostHi;\n" +
            "uniform float uIncLo;\n" +
            "uniform float uIncHi;\n" +
            "uniform float uRatioLo;\n" +
            "uniform float uRatioHi;\n" +
            "uniform float uTapGap;\n" +
            "uniform float uPlain;\n" +   // 1 = frame blending: always the plain mix
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "float luma(vec3 c) {\n" +
            "    return dot(c, vec3(0.299, 0.587, 0.114));\n" +
            "}\n" +
            "void main() {\n" +
            "    vec4 f = texture(uFlow, vUV);\n" +
            "    vec2 duv = f.xy / vec2(textureSize(uFlow, 0));\n" +
            "    vec4 a = textureLod(uA, vUV - uAlpha * duv, 0.0);\n" +
            "    vec4 b = textureLod(uB, vUV + (1.0 - uAlpha) * duv, 0.0);\n" +
            "    vec4 warped = mix(a, b, uAlpha);\n" +
            "    vec4 plain = mix(textureLod(uA, vUV, 0.0), textureLod(uB, vUV, 0.0), uAlpha);\n" +
            "    vec2 px = 1.0 / vec2(textureSize(uFlow, 0));\n" +
            "    float jump = max(max(length(texture(uFlow, vUV + vec2(px.x, 0.0)).xy - f.xy), length(texture(uFlow, vUV - vec2(px.x, 0.0)).xy - f.xy)),\n" +
            "                     max(length(texture(uFlow, vUV + vec2(0.0, px.y)).xy - f.xy), length(texture(uFlow, vUV - vec2(0.0, px.y)).xy - f.xy)));\n" +
            "    float bad = max(smoothstep(uCostLo, uCostHi, f.z / (f.w + 0.015)), smoothstep(uIncLo, uIncHi, jump));\n" +
            "    vec2 tx = uTapGap / vec2(textureSize(uA, 0));\n" +
            "    float resWarped = 0.0, resPlain = 0.0;\n" +
            "    for (int j = -1; j <= 1; j++) {\n" +
            "        for (int i = -1; i <= 1; i++) {\n" +
            "            vec2 o = vec2(float(i), float(j)) * tx;\n" +
            "            resWarped += abs(luma(textureLod(uA, vUV + o - uAlpha * duv, 0.0).rgb) - luma(textureLod(uB, vUV + o + (1.0 - uAlpha) * duv, 0.0).rgb));\n" +
            "            resPlain += abs(luma(textureLod(uA, vUV + o, 0.0).rgb) - luma(textureLod(uB, vUV + o, 0.0).rgb));\n" +
            "        }\n" +
            "    }\n" +
            "    bad = max(bad, smoothstep(uRatioLo, uRatioHi, resWarped / (resPlain + 0.04)));\n" +
            "    outColor = mix(warped, plain, max(bad, uPlain));\n" +
            "}\n";

    /** Motion blur, one pass: the picture smeared along the motion (motionblur_streak.frag). */
    private static final String STREAK_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uSrc;\n" +
            "uniform sampler2D uSharp;\n" +
            "uniform sampler2D uFlow;\n" +
            "uniform float uLength;\n" +
            "uniform int uDirection;\n" +
            "uniform float uBlend;\n" +
            "uniform float uCostLo;\n" +
            "uniform float uCostHi;\n" +
            "uniform int uMaxTaps;\n" +
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "void main() {\n" +
            "    vec4 f = texture(uFlow, vUV);\n" +
            "    vec2 size = vec2(textureSize(uSrc, 0));\n" +
            "    vec2 duv = f.xy / vec2(textureSize(uFlow, 0));\n" +
            "    float trust = 1.0 - smoothstep(uCostLo, uCostHi, f.z / (f.w + 0.015));\n" +
            "    vec2 s = duv * uLength * trust;\n" +
            "    float lengthPx = length(s * size);\n" +
            "    float t0 = -0.5, t1 = 0.5;\n" +
            "    if (uDirection == 1) { t0 = 0.0; t1 = 1.0; }\n" +
            "    else if (uDirection == 2) { t0 = -1.0; t1 = 0.0; }\n" +
            "    int taps = clamp(int(ceil(lengthPx)) + 1, 1, uMaxTaps);\n" +
            "    vec4 sum = vec4(0.0);\n" +
            "    for (int i = 0; i < taps; i++) {\n" +
            "        float t = mix(t0, t1, (float(i) + 0.5) / float(taps));\n" +
            "        sum += textureLod(uSrc, vUV - t * s, 0.0);\n" +
            "    }\n" +
            "    vec4 smeared = sum / float(taps);\n" +
            "    outColor = mix(smeared, textureLod(uSharp, vUV, 0.0), uBlend);\n" +
            "}\n";

    /** A frame shrunk to a small mosaic (for the scene cut check): a read of a coarse mip level. */
    private static final String MOSAIC_FRAGMENT = FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform float uLod;\n" +
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "void main() { outColor = textureLod(uA, vUV, uLod); }\n";

    /** The video frame (an external OES texture) copied into a plain texture: the SAME quad as the clip shader (see blitFrame). */
    private static final String BLIT_VERTEX =
            "attribute vec4 aPosition;\n" +
            "attribute vec2 aTexCoord;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "varying vec2 vTexCoord;\n" +
            "void main() {\n" +
            "    gl_Position = aPosition;\n" +
            "    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;\n" +
            "}\n";
    private static final String BLIT_FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTexCoord;\n" +
            "uniform samplerExternalOES uTexture;\n" +
            "void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }\n";

    // Same table as TransformShader.QUAD_VERTICES (x, y, u, v): drawn into a texture with an identity matrix it gives the
    // picture in the layout ImageTransformShader samples (v = 0 is the top row).
    private static final float[] BLIT_QUAD = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f,
    };

    /** Motion blur for one picture: {@code length} and {@code blend} 0 ... 1, {@code direction} 0 both / 1 forward / 2 backward. */
    static final class Blur {
        final float length, blend;
        final int direction, passes;

        Blur(float length, float blend, int direction, int passes) {
            this.length = length;
            this.blend = blend;
            this.direction = direction;
            this.passes = Math.max(1, Math.min(MAX_BLUR_PASSES, passes));
        }

        long signature() {
            return 1 + (long) (length * 1000) + 1001L * (long) (blend * 1000) + 1_002_001L * direction + 3_000_000_000L * passes;
        }
    }

    /** What one clip keeps for its optical flow: the pyramid and where the made picture goes. */
    static final class State {
        final int width, height, finest, levels;
        final int outTex, outFbo;
        final int[][] flowTex, flowFbo;   // per level (index 0 = the finest) two textures the passes swap between
        /** The Gaussian pyramids of frames A and B by mip level (index 0 is set per render: the frame itself), and the X-only half step of each. */
        final int[] pyrA, pyrB, pyrTmp, pyrFboA, pyrFboB, pyrFboTmp;
        /** Which pair the pyramids are of. */
        long pyrPair = Long.MIN_VALUE;
        /** The texture that holds the finished motion of the finest level. */
        int finalTex;
        /** The pair seen last for the scene cut check, and whether it is a cut. */
        long cutPair = Long.MIN_VALUE;
        boolean cut;
        /** What the out texture holds: the pair, and what of it (-1 = nothing yet, 2+ = a mix at that alpha) and its blur. */
        long contentPair = Long.MIN_VALUE;
        long contentKind = -1;
        long contentBlur = 0;
        /** The sharp made frame (a mix), and the two textures the blur passes swap between: made when a blur first needs them. */
        int baseTex, baseFbo, pingTex, pingFbo, pongTex, pongFbo;
        /** Made when the clip first asks for a glitch morph. */
        GlitchMorphGl.State glitch;

        private State(int width, int height, int finest, int levels, int outTex, int outFbo, int[][] flowTex, int[][] flowFbo,
                      int[] pyrA, int[] pyrB, int[] pyrTmp, int[] pyrFboA, int[] pyrFboB, int[] pyrFboTmp) {
            this.width = width;
            this.height = height;
            this.finest = finest;
            this.levels = levels;
            this.outTex = outTex;
            this.outFbo = outFbo;
            this.flowTex = flowTex;
            this.flowFbo = flowFbo;
            this.pyrA = pyrA;
            this.pyrB = pyrB;
            this.pyrTmp = pyrTmp;
            this.pyrFboA = pyrFboA;
            this.pyrFboB = pyrFboB;
            this.pyrFboTmp = pyrFboTmp;
            this.finalTex = flowTex[0][0];
        }
    }

    private final int flowSide;
    private final GlitchMorphGl glitchMorph = new GlitchMorphGl();
    private boolean glitchBroken = false;
    private boolean built = false, failed = false;
    private String failure = "";
    private int searchProgram, composeProgram, streakProgram, mosaicProgram, blitProgram, downProgram, lkProgram, medianProgram, vao, blitVao, blitVbo;
    private int uSA, uSB, uSPrev, uSLod, uSHasPrev, uSAlpha, uSRadius, uSStep, uSWin, uSStride, uSBias, uSMedian;
    private int uDSrc, uDHorizontal;
    private int uLA, uLB, uLFlow, uLAlpha, uLWin, uLLambda, uLMaxStep;
    private int uNFlow;
    private int uCA, uCB, uCFlow, uCAlpha, uCCostLo, uCCostHi, uCIncLo, uCIncHi, uCRatioLo, uCRatioHi, uCTapGap, uCPlain;
    private int uMSrc, uMSharp, uMFlow, uMLength, uMDirection, uMBlend, uMCostLo, uMCostHi, uMMaxTaps;
    private int uQA, uQLod;
    private int uBTexture, uBTexMatrix;
    private int mosaicTexA, mosaicFboA, mosaicTexB, mosaicFboB;
    private final ByteBuffer mosaicA = ByteBuffer.allocateDirect(CUT_W * CUT_H * 4).order(ByteOrder.nativeOrder());
    private final ByteBuffer mosaicB = ByteBuffer.allocateDirect(CUT_W * CUT_H * 4).order(ByteOrder.nativeOrder());
    private final float[] identity = new float[16];

    /** @param flowSide the long side, in pixels, of the finest level of the motion pyramid (see {@link OpticalFlowMath}) */
    OpticalFlowGl(int flowSide) {
        this.flowSide = Math.max(16, flowSide);
        android.opengl.Matrix.setIdentityM(identity, 0);
    }

    /** Why it is unavailable (for the export log); empty while it is fine. */
    String failure() {
        return failure;
    }

    /** Builds the shaders on first use; false (for good) if this GPU or context can't do it. */
    boolean ready() {
        if (built) return true;
        if (failed) return false;
        try {
            String version = GLES20.glGetString(GLES20.GL_VERSION);
            if (version == null || !version.contains("OpenGL ES 3")) {
                throw new RuntimeException("needs OpenGL ES 3.0 (this context is " + version + ")");
            }
            searchProgram = buildProgram(FULLSCREEN_VERTEX, SEARCH_FRAGMENT);
            composeProgram = buildProgram(FULLSCREEN_VERTEX, COMPOSE_FRAGMENT);
            streakProgram = buildProgram(FULLSCREEN_VERTEX, STREAK_FRAGMENT);
            mosaicProgram = buildProgram(FULLSCREEN_VERTEX, MOSAIC_FRAGMENT);
            blitProgram = buildProgram(BLIT_VERTEX, BLIT_FRAGMENT);
            downProgram = buildProgram(FULLSCREEN_VERTEX, DOWN_FRAGMENT);
            lkProgram = buildProgram(FULLSCREEN_VERTEX, LK_FRAGMENT);
            medianProgram = buildProgram(FULLSCREEN_VERTEX, MEDIAN_FRAGMENT);
            uSA = loc(searchProgram, "uA");
            uSB = loc(searchProgram, "uB");
            uSPrev = loc(searchProgram, "uPrev");
            uSLod = loc(searchProgram, "uLod");
            uSHasPrev = loc(searchProgram, "uHasPrev");
            uSAlpha = loc(searchProgram, "uAlpha");
            uSRadius = loc(searchProgram, "uRadius");
            uSStep = loc(searchProgram, "uStep");
            uSWin = loc(searchProgram, "uWin");
            uSStride = loc(searchProgram, "uStride");
            uSBias = loc(searchProgram, "uBias");
            uSMedian = loc(searchProgram, "uMedian");
            uDSrc = loc(downProgram, "uSrc");
            uDHorizontal = loc(downProgram, "uHorizontal");
            uLA = loc(lkProgram, "uA");
            uLB = loc(lkProgram, "uB");
            uLFlow = loc(lkProgram, "uFlow");
            uLAlpha = loc(lkProgram, "uAlpha");
            uLWin = loc(lkProgram, "uWin");
            uLLambda = loc(lkProgram, "uLambda");
            uLMaxStep = loc(lkProgram, "uMaxStep");
            uNFlow = loc(medianProgram, "uFlow");
            uCA = loc(composeProgram, "uA");
            uCB = loc(composeProgram, "uB");
            uCFlow = loc(composeProgram, "uFlow");
            uCAlpha = loc(composeProgram, "uAlpha");
            uCCostLo = loc(composeProgram, "uCostLo");
            uCCostHi = loc(composeProgram, "uCostHi");
            uCIncLo = loc(composeProgram, "uIncLo");
            uCIncHi = loc(composeProgram, "uIncHi");
            uCRatioLo = loc(composeProgram, "uRatioLo");
            uCRatioHi = loc(composeProgram, "uRatioHi");
            uCTapGap = loc(composeProgram, "uTapGap");
            uCPlain = loc(composeProgram, "uPlain");
            uMSrc = loc(streakProgram, "uSrc");
            uMSharp = loc(streakProgram, "uSharp");
            uMFlow = loc(streakProgram, "uFlow");
            uMLength = loc(streakProgram, "uLength");
            uMDirection = loc(streakProgram, "uDirection");
            uMBlend = loc(streakProgram, "uBlend");
            uMCostLo = loc(streakProgram, "uCostLo");
            uMCostHi = loc(streakProgram, "uCostHi");
            uMMaxTaps = loc(streakProgram, "uMaxTaps");
            uQA = loc(mosaicProgram, "uA");
            uQLod = loc(mosaicProgram, "uLod");
            uBTexture = loc(blitProgram, "uTexture");
            uBTexMatrix = loc(blitProgram, "uTexMatrix");

            int[] ids = new int[1];
            GLES30.glGenVertexArrays(1, ids, 0);
            vao = ids[0];
            // The blit's quad lives in a buffer of its own, so it needs no client side arrays (not allowed next to a vertex
            // array object); the clip shaders' own attribute state is put back after every use.
            int[] buffers = new int[1];
            GLES20.glGenBuffers(1, buffers, 0);
            blitVbo = buffers[0];
            GLES30.glGenVertexArrays(1, ids, 0);
            blitVao = ids[0];
            FloatBuffer quad = ByteBuffer.allocateDirect(BLIT_QUAD.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(BLIT_QUAD).position(0);
            int previousVao = getInt(GLES30.GL_VERTEX_ARRAY_BINDING), previousBuffer = getInt(GLES20.GL_ARRAY_BUFFER_BINDING);
            GLES30.glBindVertexArray(blitVao);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, blitVbo);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, BLIT_QUAD.length * 4, quad, GLES20.GL_STATIC_DRAW);
            int aPosition = GLES20.glGetAttribLocation(blitProgram, "aPosition");
            int aTexCoord = GLES20.glGetAttribLocation(blitProgram, "aTexCoord");
            GLES20.glEnableVertexAttribArray(aPosition);
            GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 16, 0);
            GLES20.glEnableVertexAttribArray(aTexCoord);
            GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 16, 8);
            GLES30.glBindVertexArray(previousVao);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, previousBuffer);

            // Half float colour attachments are optional in ES 3.0: try one now, so "can't" is known before a clip needs it.
            int probe = flowTexture(8, 8);
            try {
                fboFor(probe);
            } finally {
                GLES20.glDeleteTextures(1, new int[]{probe}, 0);
            }
            built = true;
            return true;
        } catch (RuntimeException e) {
            failed = true;
            failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return false;
        }
    }

    private static int loc(int program, String name) {
        return GLES20.glGetUniformLocation(program, name);
    }

    // ---- frames -------------------------------------------------------------------------------------

    /** A mipmapped RGBA8 texture for one decoded frame (all levels allocated, so glGenerateMipmap works on any size). */
    static int createFrameTexture(int w, int h) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        int levels = 1 + (int) Math.floor(Math.log(Math.max(w, h)) / Math.log(2));
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, levels, GLES30.GL_RGBA8, w, h);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return tex[0];
    }

    /** A framebuffer with {@code texture} (level 0) as its colour target. */
    static int createFramebuffer(int texture) {
        return fboFor(texture);
    }

    /**
     * Copies the video frame in {@code oesTexture} (seen through the surface's texture matrix, which carries the rotation and
     * crop) into {@code targetFbo}'s texture, then builds its mip levels. The result is the picture in the layout the image
     * shader samples. Puts the GL state it changes back.
     */
    void blitFrame(int oesTexture, float[] texMatrix, int targetFbo, int targetTexture, int width, int height) {
        Saved saved = save();
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
            GLES20.glViewport(0, 0, width, height);
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES20.glUseProgram(blitProgram);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
            GLES20.glUniform1i(uBTexture, 0);
            GLES20.glUniformMatrix4fv(uBTexMatrix, 1, false, texMatrix, 0);
            GLES30.glBindVertexArray(blitVao);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetTexture);
            GLES30.glGenerateMipmap(GLES20.GL_TEXTURE_2D);   // the pyramid samples the frames at coarser sizes
        } finally {
            restore(saved);
        }
    }

    // ---- per clip --------------------------------------------------------------------------------------

    /** The textures and targets for a clip of this picture size. */
    State createState(int width, int height) {
        int[] plan = OpticalFlowMath.plan(width, height, flowSide);
        int finest = plan[0], levels = plan[1];
        int top = finest + levels - 1;                    // the coarsest mip level the flow works at
        int[] pyrA = new int[top + 1], pyrB = new int[top + 1], pyrTmp = new int[top + 1];
        int[] pyrFboA = new int[top + 1], pyrFboB = new int[top + 1], pyrFboTmp = new int[top + 1];
        for (int lod = 1; lod <= top; lod++) {
            int lw = OpticalFlowMath.mipSize(width, lod), lh = OpticalFlowMath.mipSize(height, lod);
            pyrA[lod] = plainTexture(lw, lh);
            pyrB[lod] = plainTexture(lw, lh);
            pyrFboA[lod] = fboFor(pyrA[lod]);
            pyrFboB[lod] = fboFor(pyrB[lod]);
            pyrTmp[lod] = plainTexture(lw, OpticalFlowMath.mipSize(height, lod - 1));   // halved in X only
            pyrFboTmp[lod] = fboFor(pyrTmp[lod]);
        }
        int[][] flowTex = new int[levels][2], flowFbo = new int[levels][2];
        for (int k = 0; k < levels; k++) {
            int lw = OpticalFlowMath.mipSize(width, finest + k), lh = OpticalFlowMath.mipSize(height, finest + k);
            for (int i = 0; i < 2; i++) {
                flowTex[k][i] = flowTexture(lw, lh);
                flowFbo[k][i] = fboFor(flowTex[k][i]);
            }
        }
        int outTex = plainTexture(width, height);
        int outFbo = fboFor(outTex);
        return new State(width, height, finest, levels, outTex, outFbo, flowTex, flowFbo,
                pyrA, pyrB, pyrTmp, pyrFboA, pyrFboB, pyrFboTmp);
    }

    void destroyState(State s) {
        if (s == null) return;
        glitchMorph.destroyState(s.glitch);
        deleteTex(s.outTex);
        deleteFbo(s.outFbo);
        deleteTex(s.baseTex);
        deleteFbo(s.baseFbo);
        deleteTex(s.pingTex);
        deleteFbo(s.pingFbo);
        deleteTex(s.pongTex);
        deleteFbo(s.pongFbo);
        for (int lod = 1; lod < s.pyrA.length; lod++) {
            deleteTex(s.pyrA[lod]);
            deleteTex(s.pyrB[lod]);
            deleteTex(s.pyrTmp[lod]);
            deleteFbo(s.pyrFboA[lod]);
            deleteFbo(s.pyrFboB[lod]);
            deleteFbo(s.pyrFboTmp[lod]);
        }
        for (int k = 0; k < s.levels; k++) {
            for (int i = 0; i < 2; i++) {
                deleteTex(s.flowTex[k][i]);
                deleteFbo(s.flowFbo[k][i]);
            }
        }
    }

    /** Frees what the engine itself holds (programs, the small scene cut targets). */
    void close() {
        if (!built) return;
        glitchMorph.close();
        GLES20.glDeleteProgram(searchProgram);
        GLES20.glDeleteProgram(composeProgram);
        GLES20.glDeleteProgram(streakProgram);
        GLES20.glDeleteProgram(mosaicProgram);
        GLES20.glDeleteProgram(blitProgram);
        GLES20.glDeleteProgram(downProgram);
        GLES20.glDeleteProgram(lkProgram);
        GLES20.glDeleteProgram(medianProgram);
        GLES30.glDeleteVertexArrays(1, new int[]{vao}, 0);
        GLES30.glDeleteVertexArrays(1, new int[]{blitVao}, 0);
        GLES20.glDeleteBuffers(1, new int[]{blitVbo}, 0);
        deleteTex(mosaicTexA);
        deleteFbo(mosaicFboA);
        deleteTex(mosaicTexB);
        deleteFbo(mosaicFboB);
        built = false;
    }

    /**
     * The picture {@code alpha} of the way from frame A ({@code texA}, 0) to frame B ({@code texB}, 1), as a texture the image
     * shader can draw; {@code pairId} says which two frames these are (the same id = the same pair, so a repeated call with
     * the same alpha costs nothing). With {@code interpolate} false the picture is frame B itself and only the motion between
     * the two is used (a clip with motion blur but no optical flow). {@code blur} (or null) then smears the picture along that
     * motion. {@code glitch} 0 or more: the in-between picture is a glitch morph with that search ({@link GlitchMorphGl}),
     * -1 = not. Returns {@code texA} or {@code texB} themselves when the answer is just one of the frames. Puts the GL state it
     * changes back.
     */
    int render(State s, long pairId, int texA, int texB, double alpha, boolean interpolate, boolean blendOnly, int glitch, Blur blur) {
        OpticalFlowMath.Mode mode = interpolate ? OpticalFlowMath.modeFor(alpha) : OpticalFlowMath.Mode.SECOND;
        boolean needsMotion = blur != null || mode == OpticalFlowMath.Mode.MIX && glitch < 0;
        if (needsMotion && s.cutPair != pairId) {
            s.cutPair = pairId;
            s.cut = isSceneCut(texA, texB, s.width, s.height);
        }
        // A scene cut has no in-between picture and no motion to smear: the nearer frame is held (ffmpeg's scene change
        // detection does the same). A glitch morph melts one shot into the other: that is what it is for (scd=none).
        if (needsMotion && s.cut) {
            blur = null;
            if (glitch < 0 && mode == OpticalFlowMath.Mode.MIX) mode = alpha < 0.5 ? OpticalFlowMath.Mode.FIRST : OpticalFlowMath.Mode.SECOND;
        }
        if (blur == null && mode != OpticalFlowMath.Mode.MIX) {
            return mode == OpticalFlowMath.Mode.FIRST ? texA : texB;
        }
        long kind = mode == OpticalFlowMath.Mode.FIRST ? 0 : mode == OpticalFlowMath.Mode.SECOND ? 1 : 2 + (long) (alpha * 10000.0);
        long blurSignature = (blur == null ? 0 : blur.signature()) * 64 + (blendOnly ? 1 : glitch >= 0 ? 2 + glitch : 0);
        if (s.contentPair == pairId && s.contentKind == kind && s.contentBlur == blurSignature) return s.outTex; // same picture again

        Saved saved = save();
        try {
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES30.glBindVertexArray(vao);
            boolean needsFlow = !blendOnly && glitch < 0 || blur != null;   // blending needs no motion, a glitch morph finds its own
            // the motion is looked for at the moment of the picture: A for the first frame, B for the second, between for a mix
            // level 0 of the pyramid is the frame itself (the finest flow level can be the full picture on small clips)
            s.pyrA[0] = texA;
            s.pyrB[0] = texB;
            if ((needsFlow || glitch >= 0) && s.pyrPair != pairId) {
                buildPyramid(s, texA, texB);
                s.pyrPair = pairId;
            }
            if (needsFlow) runPyramid(s, mode == OpticalFlowMath.Mode.FIRST ? 0f : mode == OpticalFlowMath.Mode.SECOND ? 1f : (float) alpha);
            if (blur == null) {
                between(s, pairId, blendOnly, glitch, texA, texB, (float) alpha, s.outFbo);
            } else {
                int base;
                if (mode == OpticalFlowMath.Mode.MIX) {
                    ensureBase(s);
                    between(s, pairId, blendOnly, glitch, texA, texB, (float) alpha, s.baseFbo);
                    base = s.baseTex;
                } else {
                    base = mode == OpticalFlowMath.Mode.FIRST ? texA : texB;
                }
                smear(s, base, blur);
            }
        } finally {
            restore(saved);
        }
        s.contentPair = pairId;
        s.contentKind = kind;
        s.contentBlur = blurSignature;
        return s.outTex;
    }

    // ---- the passes ------------------------------------------------------------------------------

    /** The Gaussian pyramid of both frames (once per pair): each level is the one before blurred and halved, X then Y. */
    private void buildPyramid(State s, int texA, int texB) {
        GLES20.glUseProgram(downProgram);
        GLES20.glUniform1i(uDSrc, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        for (int lod = 1; lod < s.pyrA.length; lod++) {
            int lw = OpticalFlowMath.mipSize(s.width, lod), lh = OpticalFlowMath.mipSize(s.height, lod);
            int sh = OpticalFlowMath.mipSize(s.height, lod - 1);
            for (int frame = 0; frame < 2; frame++) {
                int[] tex = frame == 0 ? s.pyrA : s.pyrB;
                int[] fbo = frame == 0 ? s.pyrFboA : s.pyrFboB;
                int level0 = frame == 0 ? texA : texB;
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.pyrFboTmp[lod]);
                GLES20.glViewport(0, 0, lw, sh);
                GLES20.glUniform1i(uDHorizontal, 1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lod == 1 ? level0 : tex[lod - 1]);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[lod]);
                GLES20.glViewport(0, 0, lw, lh);
                GLES20.glUniform1i(uDHorizontal, 0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.pyrTmp[lod]);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            }
        }
    }

    /**
     * The motion between the two frames at the moment {@code alpha}, coarse to fine, left in {@code s.finalTex}. The coarsest
     * level is a block match; every finer level starts from the (median of the) coarser one and is improved by Lucas-Kanade
     * steps, each followed by a median of the motion.
     */
    private void runPyramid(State s, float alpha) {
        int previous = 0; // the texture of the coarser level; 0 = none
        for (int k = s.levels - 1; k >= 0; k--) {
            int lod = s.finest + k;
            int lw = OpticalFlowMath.mipSize(s.width, lod), lh = OpticalFlowMath.mipSize(s.height, lod);
            // the start: the coarsest level searches, the others take over the coarser motion (radius 0 = just that one candidate)
            if (k == s.levels - 1) startPass(s, lod, 0, alpha, COARSE[0], COARSE[1], COARSE[2], COARSE[3], COARSE_BIAS, s.flowFbo[k][0], lw, lh);
            else startPass(s, lod, previous, alpha, 0, 1f, 1, 1, 0f, s.flowFbo[k][0], lw, lh);
            int steps = k == s.levels - 1 ? LK_COARSE : (k == 0 ? LK_FINE : LK_MID);
            int cur = 0;   // which of the level's two textures holds the motion now
            for (int i = 0; i < steps; i++) {
                lkPass(s, lod, alpha, s.flowTex[k][cur], s.flowFbo[k][1 - cur], lw, lh);
                cur = 1 - cur;
                medianPass(s.flowTex[k][cur], s.flowFbo[k][1 - cur], lw, lh);
                cur = 1 - cur;
            }
            previous = s.flowTex[k][cur];
        }
        s.finalTex = previous;
    }

    private void startPass(State s, int lod, int previousTexture, float alpha, int radius, float step, int win, int stride,
                           float bias, int targetFbo, int lw, int lh) {
        GLES20.glUseProgram(searchProgram);
        GLES20.glUniform1i(uSA, 0);
        GLES20.glUniform1i(uSB, 1);
        GLES20.glUniform1i(uSPrev, 2);
        GLES20.glUniform1f(uSAlpha, alpha);
        GLES20.glUniform1f(uSBias, bias);
        GLES20.glUniform1i(uSMedian, 1);
        GLES20.glUniform1i(uSLod, 0);                      // the levels are textures of their own size, not mip levels
        GLES20.glUniform1i(uSRadius, radius);
        GLES20.glUniform1f(uSStep, step);
        GLES20.glUniform1i(uSWin, win);
        GLES20.glUniform1i(uSStride, stride);
        GLES20.glUniform1i(uSHasPrev, previousTexture != 0 ? 1 : 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
        GLES20.glViewport(0, 0, lw, lh);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.pyrA[lod]);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.pyrB[lod]);
        // Unit 2 holds the coarser level, or nothing: never a texture that is also the target of this very pass (a texture
        // read and written at once is undefined, even when the shader's branch doesn't sample it).
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexture);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    private void lkPass(State s, int lod, float alpha, int sourceTex, int targetFbo, int lw, int lh) {
        GLES20.glUseProgram(lkProgram);
        GLES20.glUniform1i(uLA, 0);
        GLES20.glUniform1i(uLB, 1);
        GLES20.glUniform1i(uLFlow, 2);
        GLES20.glUniform1f(uLAlpha, alpha);
        GLES20.glUniform1i(uLWin, LK_WIN);
        GLES20.glUniform1f(uLLambda, LK_LAMBDA);
        GLES20.glUniform1f(uLMaxStep, LK_MAX_STEP);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
        GLES20.glViewport(0, 0, lw, lh);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.pyrA[lod]);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.pyrB[lod]);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    private void medianPass(int sourceTex, int targetFbo, int lw, int lh) {
        GLES20.glUseProgram(medianProgram);
        GLES20.glUniform1i(uNFlow, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
        GLES20.glViewport(0, 0, lw, lh);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    /** The picture between the two frames, by the clip's method. */
    private void between(State s, long pairId, boolean blendOnly, int glitch, int texA, int texB, float alpha, int targetFbo) {
        if (glitch < 0) {
            compose(s, blendOnly, texA, texB, alpha, targetFbo);
            return;
        }
        if (!glitchBroken) {
            try {
                if (s.glitch == null) s.glitch = glitchMorph.createState(s.width, s.height);
                int lod = Math.min(OpticalFlowMath.glitchLevel(s.width, s.height), s.pyrA.length - 1);
                glitchMorph.compose(s.glitch, pairId, glitch, texA, texB, s.pyrA[lod], s.pyrB[lod], alpha, s.width, s.height, targetFbo);
                return;
            } catch (RuntimeException e) {
                glitchBroken = true;   // a GPU that can't do it: the two frames are mixed from now on
                android.util.Log.w("OpticalFlowGl", "Glitch morph is off: " + e);
            }
        }
        compose(s, true, texA, texB, alpha, targetFbo);
    }

    private void compose(State s, boolean plain, int texA, int texB, float alpha, int targetFbo) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
        GLES20.glViewport(0, 0, s.width, s.height);
        GLES20.glUseProgram(composeProgram);
        GLES20.glUniform1i(uCA, 0);
        GLES20.glUniform1i(uCB, 1);
        GLES20.glUniform1i(uCFlow, 2);
        GLES20.glUniform1f(uCAlpha, alpha);
        GLES20.glUniform1f(uCCostLo, COST_LO);
        GLES20.glUniform1f(uCCostHi, COST_HI);
        GLES20.glUniform1f(uCIncLo, JUMP_LO);
        GLES20.glUniform1f(uCIncHi, JUMP_HI);
        GLES20.glUniform1f(uCRatioLo, RATIO_LO);
        GLES20.glUniform1f(uCRatioHi, RATIO_HI);
        GLES20.glUniform1f(uCTapGap, TAP_GAP);
        GLES20.glUniform1f(uCPlain, plain ? 1f : 0f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texA);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texB);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.finalTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    /**
     * The blur passes: {@code base} (the sharp picture) smeared {@code blur.passes} times along the motion in the finest flow
     * level, each pass reading the one before; the last one mixes the sharp picture back in by Blend and writes the out texture.
     */
    private void smear(State s, int base, Blur blur) {
        ensureBlurTargets(s);
        GLES20.glUseProgram(streakProgram);
        GLES20.glUniform1i(uMSrc, 0);
        GLES20.glUniform1i(uMSharp, 1);
        GLES20.glUniform1i(uMFlow, 2);
        GLES20.glUniform1f(uMLength, blur.length);
        GLES20.glUniform1i(uMDirection, blur.direction);
        GLES20.glUniform1f(uMCostLo, COST_LO);
        GLES20.glUniform1f(uMCostHi, COST_HI);
        GLES20.glUniform1i(uMMaxTaps, MAX_BLUR_TAPS);
        GLES20.glViewport(0, 0, s.width, s.height);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, base);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, s.finalTex);

        int source = base;
        for (int i = 0; i < blur.passes; i++) {
            boolean last = i == blur.passes - 1;
            int targetFbo = last ? s.outFbo : (i % 2 == 0 ? s.pingFbo : s.pongFbo);
            int targetTex = i % 2 == 0 ? s.pingTex : s.pongTex;
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
            GLES20.glUniform1f(uMBlend, last ? blur.blend : 0f);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            source = targetTex;
        }
    }

    // ---- scene cuts -----------------------------------------------------------------------------------

    /**
     * True when the two frames are different shots (see {@link OpticalFlowMath#isSceneCut}): both are shrunk to a small mosaic
     * on the GPU and read back (two tiny reads, once per pair of frames).
     */
    private boolean isSceneCut(int texA, int texB, int width, int height) {
        if (mosaicTexA == 0) {
            mosaicTexA = plainTexture(CUT_W, CUT_H);
            mosaicFboA = fboFor(mosaicTexA);
            mosaicTexB = plainTexture(CUT_W, CUT_H);
            mosaicFboB = fboFor(mosaicTexB);
        }
        Saved saved = save();
        try {
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES30.glBindVertexArray(vao);
            GLES20.glUseProgram(mosaicProgram);
            GLES20.glUniform1i(uQA, 0);
            GLES20.glUniform1f(uQLod, Math.max(0f, (float) (Math.log(Math.max(width, height) / (double) CUT_W) / Math.log(2))));
            GLES20.glViewport(0, 0, CUT_W, CUT_H);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            mosaicInto(texA, mosaicFboA, mosaicA);
            mosaicInto(texB, mosaicFboB, mosaicB);
        } finally {
            restore(saved);
        }
        return OpticalFlowMath.isSceneCut(mosaicA, mosaicB, CUT_W, CUT_H);
    }

    private void mosaicInto(int texture, int fbo, ByteBuffer into) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        into.clear();
        GLES20.glReadPixels(0, 0, CUT_W, CUT_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, into);
    }

    // ---- GL objects -------------------------------------------------------------------------------------

    private static void ensureBase(State s) {
        if (s.baseTex != 0) return;
        s.baseTex = plainTexture(s.width, s.height);
        s.baseFbo = fboFor(s.baseTex);
    }

    private static void ensureBlurTargets(State s) {
        if (s.pingTex == 0) {
            s.pingTex = plainTexture(s.width, s.height);
            s.pingFbo = fboFor(s.pingTex);
            s.pongTex = plainTexture(s.width, s.height);
            s.pongFbo = fboFor(s.pongTex);
        }
    }

    private static int plainTexture(int w, int h) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, w, h);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return tex[0];
    }

    /** Half float RGBA: x, y of the motion in the level's pixels, the match cost, the block's contrast. */
    private static int flowTexture(int w, int h) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, GLES30.GL_RGBA16F, w, h);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return tex[0];
    }

    static int fboFor(int texture) {
        int previous = getInt(GLES20.GL_FRAMEBUFFER_BINDING);
        int[] fbo = new int[1];
        GLES20.glGenFramebuffers(1, fbo, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0);
        int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, previous);
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            GLES20.glDeleteFramebuffers(1, fbo, 0);
            throw new RuntimeException("framebuffer incomplete: 0x" + Integer.toHexString(status)
                    + " (this GPU can't render to half float textures?)");
        }
        return fbo[0];
    }

    static void deleteTex(int tex) {
        if (tex != 0) GLES20.glDeleteTextures(1, new int[]{tex}, 0);
    }

    static void deleteFbo(int fbo) {
        if (fbo != 0) GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
    }

    static int buildProgram(String vertexSrc, String fragmentSrc) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        int[] status = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(prog);
            GLES20.glDeleteProgram(prog);
            throw new RuntimeException("shader link failed: " + log);
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return prog;
    }

    private static int compileShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new RuntimeException("shader compile failed: " + log);
        }
        return shader;
    }

    // ---- the caller's GL state, put back after every use ------------------------------------------------

    private static final class Saved {
        int framebuffer, program, vao, arrayBuffer, activeTexture;
        final int[] viewport = new int[4];
        boolean blend, scissor;
    }

    static int getInt(int pname) {
        int[] v = new int[1];
        GLES20.glGetIntegerv(pname, v, 0);
        return v[0];
    }

    private static Saved save() {
        Saved s = new Saved();
        s.framebuffer = getInt(GLES20.GL_FRAMEBUFFER_BINDING);
        s.program = getInt(GLES20.GL_CURRENT_PROGRAM);
        s.vao = getInt(GLES30.GL_VERTEX_ARRAY_BINDING);
        s.arrayBuffer = getInt(GLES20.GL_ARRAY_BUFFER_BINDING);
        s.activeTexture = getInt(GLES20.GL_ACTIVE_TEXTURE);
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, s.viewport, 0);
        s.blend = GLES20.glIsEnabled(GLES20.GL_BLEND);
        s.scissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST);
        return s;
    }

    private static void restore(Saved s) {
        GLES30.glBindVertexArray(s.vao);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, s.arrayBuffer);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.framebuffer);
        GLES20.glViewport(s.viewport[0], s.viewport[1], s.viewport[2], s.viewport[3]);
        if (s.blend) GLES20.glEnable(GLES20.GL_BLEND); else GLES20.glDisable(GLES20.GL_BLEND);
        if (s.scissor) GLES20.glEnable(GLES20.GL_SCISSOR_TEST); else GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glUseProgram(s.program);
        GLES20.glActiveTexture(s.activeTexture);
    }
}

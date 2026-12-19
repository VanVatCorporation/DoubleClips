package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.ClipAnimation.Channel;

/**
 * The "shape" stage: reveals (wipe, iris, blinds...), 3D turns, twirl, wave, split, slices, zoom blur, colour shift, ghost,
 * light beam, grain and so on, driven by the channels of the same names. It works on the finished clip as it sits on the
 * canvas, after the other post effects and before the Gaussian blur.
 *
 * One vec4 array of numbers ({@link #pack}) and one GLSL function ({@link #GLSL}: {@code vec4 shapeAt(vec2 uv)}), used by the
 * Android and the desktop renderer alike; iOS has the same maths as a Core Image kernel (ShapeFx.swift). Keep all in step.
 * The host shader provides {@code vec4 pictureAt(vec2 uv)}: the premultiplied picture in canvas space (v up).
 *
 * Plain Java (no Android classes) so the desktop port can use it as-is.
 */
public final class ShapeFx {

    /** Number of vec4s in {@code uShape}. */
    public static final int VECTORS = 16;

    private ShapeFx() { }

    /** True when some shape channel is away from neutral (the overwhelming majority of frames: false, and nothing is paid). */
    public static boolean isActive(ClipAnimationFrame f) {
        if (f.isNeutral()) return false;
        for (Channel c : Channel.SHAPE_AMOUNTS) {
            if (Math.abs(f.get(c) - c.neutral) > 1e-4) return true;
        }
        return false;
    }

    /**
     * The numbers of one frame for the shader's {@code uShape}, or null when there is nothing to do.
     * @param box    the picture's box on the canvas (minU, minV, maxU, maxV), v up; it may poke out of the canvas
     * @param opaque the picture is a whole frame (an effect): what a shape uncovers is black instead of transparent
     */
    public static float[] pack(ClipAnimationFrame f, float minU, float minV, float maxU, float maxV,
                               int canvasWidth, int canvasHeight, boolean opaque) {
        if (!isActive(f)) return null;
        return new float[]{
                minU, minV, maxU, maxV,
                canvasWidth, canvasHeight, opaque ? 1f : 0f, f.get(Channel.GRAIN_SEED),
                rad(f, Channel.TURN_X), rad(f, Channel.TURN_Y), f.get(Channel.TURN_ANCHOR_X), f.get(Channel.TURN_ANCHOR_Y),
                f.get(Channel.STRETCH_X), f.get(Channel.STRETCH_Y), f.get(Channel.SQUEEZE_Y), f.get(Channel.SQUEEZE_ANCHOR_Y),
                rad(f, Channel.TWIRL), f.get(Channel.WAVE), f.get(Channel.WAVE_COUNT), f.get(Channel.WAVE_PHASE),
                f.get(Channel.ZOOM_BLUR), f.get(Channel.RGB_SHIFT), f.get(Channel.INVERT), f.get(Channel.GRAIN),
                f.get(Channel.GHOST), f.get(Channel.GHOST_SCALE), f.get(Channel.GHOST_X), f.get(Channel.EDGES),
                f.get(Channel.SLICE_SHIFT), f.get(Channel.SLICE_COUNT), rad(f, Channel.SLICE_ANGLE), f.get(Channel.MIRROR_X),
                f.get(Channel.SPLIT), rad(f, Channel.SPLIT_ANGLE), f.get(Channel.MIRROR_Y), f.get(Channel.SLICE_STAGGER),
                f.get(Channel.BEAM), f.get(Channel.BEAM_POS), rad(f, Channel.BEAM_ANGLE), f.get(Channel.BEAM_WIDTH),
                f.get(Channel.REVEAL_WIPE), f.get(Channel.REVEAL_OPEN), f.get(Channel.REVEAL_CIRCLE), f.get(Channel.REVEAL_RECT),
                f.get(Channel.REVEAL_DIAMOND), f.get(Channel.REVEAL_BLINDS), f.get(Channel.REVEAL_CLOCK), f.get(Channel.REVEAL_NOISE),
                f.get(Channel.REVEAL_TILES), rad(f, Channel.REVEAL_ANGLE), f.get(Channel.REVEAL_SOFTNESS), f.get(Channel.REVEAL_COUNT),
                f.get(Channel.PAN_X), f.get(Channel.PAN_Y), f.get(Channel.PAN_SCALE), rad(f, Channel.PAN_TURN),
                rad(f, Channel.SPIN_BLUR), f.get(Channel.BULGE), f.get(Channel.RIPPLE), f.edgeFill() ? 1f : 0f,
                f.get(Channel.REVEAL_STAR), f.get(Channel.REVEAL_HEART), f.get(Channel.REVEAL_DOTS), 0f,
        };
    }

    private static float rad(ClipAnimationFrame f, Channel c) { return (float) Math.toRadians(f.get(c)); }

    /** GLSL for both ES 1.00 and 3.30: no version-specific words, constant loop bounds. */
    public static final String GLSL =
            "uniform vec4 uShape[" + VECTORS + "];\n" +
            "float shHash(vec2 p) {\n" +
            "    vec3 q = fract(vec3(p.x, p.y, p.x) * 0.1031);\n" +
            "    q += dot(q, vec3(q.y, q.z, q.x) + 33.33);\n" +
            "    return fract((q.x + q.y) * q.z);\n" +
            "}\n" +
            "float shNoise(vec2 p) {\n" +
            "    vec2 i = floor(p), f = fract(p);\n" +
            "    f = f * f * (3.0 - 2.0 * f);\n" +
            "    return mix(mix(shHash(i), shHash(i + vec2(1.0, 0.0)), f.x),\n" +
            "               mix(shHash(i + vec2(0.0, 1.0)), shHash(i + vec2(1.0, 1.0)), f.x), f.y);\n" +
            "}\n" +
            // Where along a direction a point of the picture lies, 0..1 across the whole box (l = 0..1 box coordinates).
            "float shAlong(vec2 l, float angle) {\n" +
            "    vec2 d = vec2(cos(angle), sin(angle));\n" +
            "    return dot(l - 0.5, d) / max(abs(d.x) + abs(d.y), 0.001) + 0.5;\n" +
            "}\n" +
            // How visible a point at order d (0 = first, 1 = last) is when the reveal is at t.
            "float shCover(float t, float d, float soft) {\n" +
            "    if (t >= 0.9995) return 1.0;\n" +
            "    return clamp((t * (1.0 + soft) - d) / soft, 0.0, 1.0);\n" +
            "}\n" +
            "float shReveal(vec2 l, vec2 size) {\n" +
            "    float soft = max(uShape[12].z, 0.002);\n" +
            "    float angle = uShape[12].y, count = max(uShape[12].w, 1.0);\n" +
            "    vec2 c = l - 0.5;\n" +
            "    vec2 ratio = size / max(size.x, size.y);\n" +
            "    float m = 1.0;\n" +
            "    if (uShape[10].x < 0.9995) m *= shCover(uShape[10].x, shAlong(l, angle), soft);\n" +
            "    if (uShape[10].y < 0.9995) m *= shCover(uShape[10].y, abs(shAlong(l, angle) - 0.5) * 2.0, soft);\n" +
            "    if (uShape[10].z < 0.9995) m *= shCover(uShape[10].z, length(c * ratio) / (0.5 * length(ratio)), soft);\n" +
            "    if (uShape[10].w < 0.9995) m *= shCover(uShape[10].w, max(abs(c.x), abs(c.y)) * 2.0, soft);\n" +
            "    if (uShape[11].x < 0.9995) m *= shCover(uShape[11].x, abs(c.x) + abs(c.y), soft);\n" +
            "    if (uShape[11].y < 0.9995) m *= shCover(uShape[11].y, fract(shAlong(l, angle) * count * 0.9999), soft);\n" +
            "    if (uShape[11].z < 0.9995) m *= shCover(uShape[11].z, fract(atan(c.x * ratio.x, c.y * ratio.y) / 6.2831853 + 1.0), soft);\n" +
            "    if (uShape[11].w < 0.9995) {\n" +
            "        vec2 g = l * ratio * count;\n" +
            "        float n = shNoise(g) * 0.65 + shNoise(g * 2.7 + 11.0) * 0.35;\n" +
            "        m *= shCover(uShape[11].w, smoothstep(0.15, 0.85, n), soft);\n" +
            "    }\n" +
            "    if (uShape[12].x < 0.9995) m *= shCover(uShape[12].x, shHash(floor(l * ratio * count * 0.9999) + 3.0), soft);\n" +
            "    if (uShape[15].x < 0.9995) {\n" +
            "        vec2 h = c * ratio;\n" +
            "        float a = abs(fract(atan(h.x, h.y) / 6.2831853 * 5.0 + 0.5) - 0.5) * 1.2566371;\n" +
            "        m *= shCover(uShape[15].x, length(h) * (cos(a) + 2.4045 * sin(a)) / (1.111 * length(ratio)), soft);\n" +
            "    }\n" +
            "    if (uShape[15].y < 0.9995) {\n" +
            "        vec2 h = vec2(abs(c.x * ratio.x), c.y * ratio.y);\n" +
            "        m *= shCover(uShape[15].y, length(vec2(h.x, h.y - 0.75 * h.x)) / length(vec2(ratio.x, ratio.y + 0.75 * ratio.x) * 0.5), soft);\n" +
            "    }\n" +
            "    if (uShape[15].z < 0.9995) {\n" +
            "        vec2 g = fract(l * ratio * count) - 0.5;\n" +
            "        m *= shCover(uShape[15].z, length(g) * 0.7071 + shAlong(l, angle) * 0.5, soft);\n" +
            "    }\n" +
            "    return m;\n" +
            "}\n" +
            // The picture at a point of its own box (pixels from the centre), after mirror and the vertical squeeze; edges stretch.
            "vec4 shPicture(vec2 q, vec2 centre, vec2 halfSize) {\n" +
            "    if (abs(uShape[13].x) + abs(uShape[13].y) + abs(uShape[13].w) + abs(uShape[13].z - 1.0) > 0.0001) {\n" +
            "        vec2 w = halfSize * 2.0;\n" +
            "        q = vec2(q.x * cos(uShape[13].w) - q.y * sin(uShape[13].w), q.x * sin(uShape[13].w) + q.y * cos(uShape[13].w)) / max(uShape[13].z, 0.05);\n" +
            "        q -= vec2(uShape[13].x, -uShape[13].y) * w;\n" +
            "        q = w - abs(mod(q + halfSize, 2.0 * w) - w) - halfSize;\n" +
            "    }\n" +
            "    if (uShape[7].w > 0.5) q.x = -abs(q.x);\n" +
            "    if (uShape[8].z > 0.5) q.y = abs(q.y);\n" +
            "    float sq = max(uShape[3].z, 0.02);\n" +
            "    if (abs(sq - 1.0) > 0.0005) {\n" +
            "        float a = (1.0 - 2.0 * uShape[3].w) * halfSize.y;\n" + // anchor 0 = top edge, 1 = bottom edge
            "        q.y = a + (q.y - a) / sq;\n" +
            "    }\n" +
            "    vec2 canvas = uShape[1].xy;\n" +
            "    vec2 lo = max(centre - halfSize, vec2(0.0)) + 0.5, hi = min(centre + halfSize, canvas) - 0.5;\n" +
            "    vec2 at = clamp(centre + q, min(lo, hi), max(lo, hi));\n" +
            "    return pictureAt(at / canvas);\n" +
            "}\n" +
            "vec4 shapeAt(vec2 uv) {\n" +
            "    vec2 canvas = uShape[1].xy;\n" +
            "    vec4 nothing = vec4(0.0, 0.0, 0.0, uShape[1].z);\n" +
            "    vec2 lo = uShape[0].xy * canvas, hi = uShape[0].zw * canvas;\n" +
            "    vec2 centre = (lo + hi) * 0.5, halfSize = max((hi - lo) * 0.5, vec2(0.5));\n" +
            "    vec2 p = uv * canvas - centre;\n" +
            // 3D turn about the anchor, with perspective: the ray through this pixel meets the turned picture at p.
            "    vec2 turn = uShape[2].xy;\n" +
            "    if (abs(turn.x) + abs(turn.y) > 0.0005) {\n" +
            "        vec2 hinge = (vec2(uShape[2].z, 1.0 - uShape[2].w) * 2.0 - 1.0) * halfSize;\n" +
            "        float dist = 3.0 * max(halfSize.x, halfSize.y);\n" +
            "        vec3 ex = vec3(cos(turn.y), 0.0, sin(turn.y));\n" +
            "        vec3 ey = vec3(sin(turn.x) * sin(turn.y), cos(turn.x), -sin(turn.x) * cos(turn.y));\n" +
            "        vec3 n = cross(ex, ey);\n" +
            "        vec3 h = vec3(hinge, 0.0);\n" +
            "        vec3 eye = vec3(0.0, 0.0, -dist);\n" +
            "        vec3 ray = vec3(p, dist);\n" +
            "        float facing = dot(n, ray);\n" +
            "        if (abs(facing) < 0.001) return nothing;\n" +
            "        float k = dot(n, h - eye) / facing;\n" +
            "        if (k <= 0.0) return nothing;\n" +
            "        vec3 hit = eye + ray * k - h;\n" +
            "        p = vec2(dot(hit, ex), dot(hit, ey)) + hinge;\n" +
            "    }\n" +
            // Split: the two halves move apart along a direction.
            "    if (abs(uShape[8].x) > 0.0005) {\n" +
            "        vec2 d = vec2(cos(uShape[8].y), sin(uShape[8].y));\n" +
            "        float gap = uShape[8].x * dot(halfSize, abs(d));\n" +
            "        float c = dot(p, d);\n" +
            "        if (abs(c) < gap) return nothing;\n" +
            "        p -= (c < 0.0 ? -gap : gap) * d;\n" +
            "    }\n" +
            // Slices: bands across the picture slide in turns one way and the other.
            "    if (abs(uShape[7].x) > 0.0005) {\n" +
            "        vec2 d = vec2(cos(uShape[7].z), sin(uShape[7].z));\n" +
            "        vec2 across = vec2(-d.y, d.x);\n" +
            "        float reach = dot(halfSize, abs(across));\n" +
            "        float band = floor((dot(p, across) / (2.0 * reach) + 0.5) * floor(uShape[7].y + 0.5));\n" +
            "        float side = mod(band, 2.0) < 0.5 ? 1.0 : -1.0, by = uShape[7].x;\n" +
            "        if (abs(uShape[8].w) > 0.001) {\n" +
            "            float last = max(floor(uShape[7].y + 0.5) - 1.0, 1.0), s = abs(uShape[8].w);\n" +
            "            float turn01 = clamp(uShape[8].w > 0.0 ? band / last : 1.0 - band / last, 0.0, 1.0) * s;\n" +
            "            float k = min(abs(by), 1.0);\n" +
            "            side = 1.0;\n" +
            "            by = by > 0.0 ? clamp(k * (1.0 + s) - turn01, 0.0, 1.0) : clamp((1.0 - k) * (1.0 + s) - turn01, 0.0, 1.0) - 1.0;\n" +
            "        }\n" +
            "        p -= d * side * by * 2.0 * dot(halfSize, abs(d));\n" +
            "    }\n" +
            "    p /= max(uShape[3].xy, vec2(0.01));\n" +
            "    vec2 inside = clamp(halfSize - abs(p) + 0.5, vec2(0.0), vec2(1.0));\n" +
            "    float cover = uShape[14].w > 0.5 ? 1.0 : inside.x * inside.y;\n" + // edge fill: no gaps beside shifted slices
            "    if (cover <= 0.0) return nothing;\n" +
            "    vec2 l = p / (2.0 * halfSize) + 0.5;\n" +
            "    cover *= shReveal(l, halfSize * 2.0);\n" +
            "    if (cover <= 0.0) return nothing;\n" +
            // Distortions: the edges stretch, so no gap opens.
            "    vec2 q = p;\n" +
            "    float reach = length(halfSize), far01 = min(length(q) / reach, 1.0);\n" +
            "    if (abs(uShape[14].y) > 0.0005) q *= 1.0 - uShape[14].y * (1.0 - far01) * (uShape[14].y > 0.0 ? 0.95 : 1.0);\n" +
            "    if (abs(uShape[14].z) > 0.00005 && far01 > 0.0001) q += normalize(q) * uShape[14].z * canvas.x * sin(6.2831853 * (far01 * uShape[4].z - uShape[4].w));\n" +
            "    if (abs(uShape[4].x) > 0.0005) {\n" +
            "        float far = max(1.0 - length(q) / length(halfSize), 0.0);\n" +
            "        float a = uShape[4].x * far * far;\n" +
            "        q = vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a));\n" +
            "    }\n" +
            "    if (abs(uShape[4].y) > 0.00005) q.x += uShape[4].y * canvas.x * sin(6.2831853 * (l.y * uShape[4].z + uShape[4].w));\n" +
            // Samples: zoom blur toward the centre, red and blue shifted apart.
            "    float shift = uShape[5].y * canvas.x;\n" +
            "    bool split = abs(shift) > 0.05;\n" +
            "    float taps = uShape[5].x > 0.001 || uShape[14].x > 0.001 ? 14.0 : 1.0;\n" +
            "    vec4 sum = vec4(0.0);\n" +
            "    for (int i = 0; i < 14; i++) {\n" +
            "        if (float(i) >= taps) break;\n" +
            "        vec2 at = q * (1.0 - uShape[5].x * float(i) / 14.0);\n" +
            "        if (uShape[14].x > 0.001) {\n" +
            "            float a = uShape[14].x * (float(i) / 13.0 - 0.5);\n" +
            "            at = vec2(at.x * cos(a) - at.y * sin(a), at.x * sin(a) + at.y * cos(a));\n" +
            "        }\n" +
            "        vec4 c = shPicture(at, centre, halfSize);\n" +
            "        if (split) {\n" +
            "            vec4 r = shPicture(at - vec2(shift, 0.0), centre, halfSize), b = shPicture(at + vec2(shift, 0.0), centre, halfSize);\n" +
            "            c = vec4(r.r, c.g, b.b, max(c.a, max(r.a, b.a)));\n" +
            "        }\n" +
            "        sum += c;\n" +
            "    }\n" +
            "    vec4 c = sum / taps;\n" +
            "    if (uShape[6].x > 0.001) {\n" +
            "        vec4 g = shPicture((q - vec2(uShape[6].z * canvas.x, 0.0)) / max(uShape[6].y, 0.05), centre, halfSize) * uShape[6].x;\n" +
            "        c = g + c * (1.0 - g.a);\n" +
            "    }\n" +
            "    if (uShape[6].w > 0.001) {\n" +
            "        float e = max(canvas.x / 480.0, 1.0);\n" +
            "        vec3 gx = shPicture(q + vec2(e, 0.0), centre, halfSize).rgb - shPicture(q - vec2(e, 0.0), centre, halfSize).rgb;\n" +
            "        vec3 gy = shPicture(q + vec2(0.0, e), centre, halfSize).rgb - shPicture(q - vec2(0.0, e), centre, halfSize).rgb;\n" +
            "        float line = clamp((length(gx) + length(gy)) * 2.2, 0.0, 1.0);\n" +
            "        c.rgb = mix(c.rgb, min(c.rgb * 1.5 + vec3(0.1, 0.25, 0.45) * c.a, vec3(c.a)) * line, uShape[6].w);\n" +
            "    }\n" +
            "    c.rgb = mix(c.rgb, vec3(c.a) - c.rgb, uShape[5].z);\n" +
            "    if (uShape[5].w > 0.001) {\n" +
            "        float cell = max(canvas.x / 320.0, 1.0);\n" +
            "        float n = shHash(floor((p + halfSize) / cell) + floor(uShape[1].w) * 17.0);\n" +
            "        c.rgb = mix(c.rgb, vec3(n) * c.a, uShape[5].w);\n" +
            "    }\n" +
            "    if (uShape[9].x > 0.001) {\n" +
            "        float d = (shAlong(l, uShape[9].z) - uShape[9].y) / max(uShape[9].w, 0.01);\n" +
            "        c.rgb = min(c.rgb + (c.rgb * 0.7 + 0.3 * c.a) * uShape[9].x * exp(-d * d), vec3(c.a));\n" +
            "    }\n" +
            "    c *= cover;\n" +
            "    return uShape[1].z > 0.5 ? vec4(c.rgb, 1.0) : c;\n" +
            "}\n";
}

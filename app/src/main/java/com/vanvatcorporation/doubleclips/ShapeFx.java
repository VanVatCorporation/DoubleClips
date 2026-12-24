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

    /** Number of vec4s in {@code uShape}; the second half's values start at MORE. */
    public static final int MORE = 22 + 2 * ClipAnimation.MAX_ART_SHAPES, VECTORS = MORE + 17;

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
        float[] out = java.util.Arrays.copyOf(new float[]{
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
                f.get(Channel.REVEAL_STAR), f.get(Channel.REVEAL_HEART), f.get(Channel.REVEAL_DOTS), f.get(Channel.RIM),
                f.get(Channel.REVEAL_HEX), f.get(Channel.REVEAL_SPOKES), f.get(Channel.TILE_FLIP), f.get(Channel.GLOW_HUE) / 360f,
                f.get(Channel.RAYS), f.get(Channel.RAYS_COUNT), rad(f, Channel.RAYS_TURN), f.get(Channel.GLOW_SATURATION),
                f.get(Channel.RING), f.get(Channel.RING_SIZE), f.get(Channel.RING_WIDTH), f.get(Channel.SPARKS),
                f.get(Channel.SPARKS_COUNT), f.get(Channel.SPARKS_TIME), f.get(Channel.SCAN), f.get(Channel.SCAN_COUNT),
                f.get(Channel.DUO), f.get(Channel.DUO_HUE) / 360f, f.get(Channel.DUO_HUE2) / 360f, f.art() == null ? 0f : f.get(Channel.ART),
                f.get(Channel.ART_X), f.get(Channel.ART_Y), f.get(Channel.ART_SCALE), rad(f, Channel.ART_TURN),
        }, VECTORS * 4);
        // The artwork: two vectors a shape (place and size; colour and kind + turn), a negative kind ends the list.
        float[] art = f.art();
        int used = art == null ? 0 : art.length;
        if (used > 0) System.arraycopy(art, 0, out, 22 * 4, used);
        if (used < 8 * ClipAnimation.MAX_ART_SHAPES) out[22 * 4 + used + 7] = -1f;
        packMore(f, out);
        return out;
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
            "vec3 shTint(float hue, float sat) {\n" +
            "    vec3 k = abs(fract(vec3(hue) + vec3(0.0, 0.6666667, 0.3333333)) * 6.0 - 3.0) - 1.0;\n" +
            "    return mix(vec3(1.0), clamp(k, 0.0, 1.0), sat);\n" +
            "}\n" +
            "float shHex(vec2 g) {\n" +
            "    vec2 s = vec2(1.0, 1.7320508);\n" +
            "    vec2 a = floor(g / s) + 0.5, b = floor(g / s - 0.5) + 1.0;\n" +
            "    vec2 da = g - a * s, db = g - b * s;\n" +
            "    return dot(da, da) < dot(db, db) ? shHash(a * 2.0 + 5.0) : shHash(b * 2.0 + 41.0);\n" +
            "}\n" +
            "float shSparks(vec2 g, float time) {\n" +
            "    float sum = 0.0;\n" +
            "    for (int i = 0; i < 3; i++) {\n" +
            "        float k = float(i);\n" +
            "        vec2 at = g * (1.0 + 0.6 * k) + vec2(k * 7.3, -time * (1.0 + 0.5 * k));\n" +
            "        vec2 id = floor(at), f = fract(at) - 0.5;\n" +
            "        float r = shHash(id + k * 19.0);\n" +
            "        vec2 off = (vec2(shHash(id + 3.7), shHash(id + 8.1)) - 0.5) * 0.6;\n" +
            "        float blink = 0.5 + 0.5 * sin(6.2831853 * (time * 0.7 + r));\n" +
            "        sum += step(0.55, r) * blink * smoothstep(0.16, 0.0, length(f - off));\n" +
            "    }\n" +
            "    return sum;\n" +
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
            "    if (uShape[16].x < 0.9995) m *= shCover(uShape[16].x, shHex(l * ratio * count) * 0.7 + shAlong(l, angle) * 0.3, soft);\n" +
            "    if (uShape[16].y < 0.9995) m *= shCover(uShape[16].y, fract(atan(c.x * ratio.x, c.y * ratio.y) / 6.2831853 * floor(count + 0.5) + 1.0), soft);\n" +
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
            "vec4 shScene(vec2 uv) {\n" +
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
            "    if (uShape[16].z > 0.0005) {\n" +
            "        vec2 span = 2.0 * halfSize;\n" +
            "        vec2 n = max(floor(max(uShape[12].w, 1.0) * span / max(span.x, span.y) + 0.5), vec2(1.0));\n" +
            "        vec2 g = (p / span + 0.5) * n;\n" +
            "        vec2 id = clamp(floor(g), vec2(0.0), n - 1.0);\n" +
            "        float order = shAlong((id + 0.5) / n, uShape[12].y);\n" +
            "        float turned = clamp(uShape[16].z * 1.6 - (1.0 - order) * 0.6, 0.0, 1.0);\n" +
            "        float w = cos(turned * 1.5707963);\n" +
            "        float fx = (g.x - id.x - 0.5) / max(w, 0.001);\n" +
            "        if (w < 0.01 || abs(fx) > 0.5) return nothing;\n" +
            "        p.x = ((id.x + 0.5 + fx) / n.x - 0.5) * span.x;\n" +
            "    }\n" +
            "    vec2 inside = clamp(halfSize - abs(p) + 0.5, vec2(0.0), vec2(1.0));\n" +
            "    float cover = uShape[14].w > 0.5 ? 1.0 : inside.x * inside.y;\n" + // edge fill: no gaps beside shifted slices
            "    if (cover <= 0.0) return nothing;\n" +
            "    vec2 l = p / (2.0 * halfSize) + 0.5;\n" +
            "    float boxed = cover, shown = shReveal(l, halfSize * 2.0);\n" +
            "    cover *= shown;\n" +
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
            "    if (uShape[20].x > 0.001) {\n" +
            "        float y = dot(c.rgb, vec3(0.299, 0.587, 0.114)) / max(c.a, 0.001);\n" +
            "        vec3 two = mix(shTint(uShape[20].y, 0.85) * 0.25, mix(shTint(uShape[20].z, 0.7), vec3(1.0), y * 0.5), y);\n" +
            "        c.rgb = mix(c.rgb, two * c.a, uShape[20].x);\n" +
            "    }\n" +
            "    if (uShape[19].z > 0.001) c.rgb *= 1.0 - uShape[19].z * (0.5 + 0.5 * cos(6.2831853 * l.y * uShape[19].w));\n" +
            "    vec2 fromMid = (l - 0.5) * 2.0 * halfSize / max(halfSize.x, halfSize.y);\n" +
            "    float light = 0.0;\n" +
            "    if (uShape[17].x > 0.001) {\n" +
            "        float a = atan(fromMid.x, fromMid.y) / 6.2831853 * floor(uShape[17].y + 0.5);\n" +
            "        float turnBy = uShape[17].z / 6.2831853 * floor(uShape[17].y + 0.5);\n" +
            "        float spoke = pow(0.5 + 0.5 * cos(6.2831853 * (a - turnBy)), 6.0);\n" +
            "        light += uShape[17].x * spoke * exp(-1.6 * length(fromMid));\n" +
            "    }\n" +
            "    if (uShape[18].x > 0.001) {\n" +
            "        float d = (length(fromMid) - uShape[18].y) / max(uShape[18].z, 0.005);\n" +
            "        light += uShape[18].x * exp(-d * d);\n" +
            "    }\n" +
            "    if (uShape[18].w > 0.001) light += uShape[18].w * shSparks(fromMid * uShape[19].x * 0.5, uShape[19].y);\n" +
            "    vec3 tint = shTint(uShape[16].w, uShape[17].w);\n" +
            "    if (light > 0.0) c.rgb = min(c.rgb + mix(tint, vec3(1.0), clamp(light - 1.0, 0.0, 1.0)) * light * c.a, vec3(c.a));\n" +
            "    c *= cover;\n" +
            "    if (uShape[15].w > 0.001 && shown < 0.999) {\n" +
            "        float edge = min((1.0 - abs(2.0 * shown - 1.0)) * uShape[15].w, 1.0) * boxed;\n" +
            "        c = vec4(tint * edge, edge) + c * (1.0 - edge);\n" +
            "    }\n" +
            "    return uShape[1].z > 0.5 ? vec4(c.rgb, 1.0) : c;\n" +
            "}\n" +
            More.GLSL +
            "float shArtMask(vec2 q, float kind, float px) {\n" +
            "    float d;\n" +
            "    if (kind < 0.5) d = length(q) - 1.0;\n" +
            "    else if (kind < 1.5) d = max(abs(q.x), abs(q.y)) - 1.0;\n" +
            "    else if (kind < 2.5) d = max(-q.y - 1.0, abs(q.x) - (1.0 - q.y) * 0.5);\n" +
            "    else if (kind < 3.5) {\n" +
            "        float a = abs(fract(atan(q.x, q.y) / 6.2831853 * 5.0 + 0.5) - 0.5) * 1.2566371;\n" +
            "        d = length(q) * (cos(a) + 2.4045 * sin(a)) - 1.0;\n" +
            "    }\n" +
            "    else if (kind < 4.5) d = abs(length(q) - 0.8) - 0.2;\n" +
            "    else d = abs(q.x) + abs(q.y) - 1.0;\n" +
            "    return clamp(0.5 - d * px, 0.0, 1.0);\n" +
            "}\n" +
            "vec4 shapeAt(vec2 uv) {\n" +
            "    vec4 c = shMore(uv);\n" +
            "    if (uShape[20].w < 0.001) return c;\n" +
            "    vec2 canvas = uShape[1].xy, lo = uShape[0].xy * canvas, hi = uShape[0].zw * canvas;\n" +
            "    float unit = max(min(hi.x - lo.x, hi.y - lo.y) * 0.5, 1.0);\n" +
            "    vec4 place = uShape[21];\n" +
            "    float size = max(place.z, 0.001);\n" +
            "    vec2 g = (uv * canvas - (lo + hi) * 0.5 - vec2(place.x, -place.y) * (hi - lo)) / (unit * size);\n" +
            "    g = vec2(g.x * cos(place.w) - g.y * sin(place.w), g.x * sin(place.w) + g.y * cos(place.w));\n" +
            "    for (int i = 0; i < 12; i++) {\n" +
            "        vec4 box = uShape[22 + i * 2], ink = uShape[23 + i * 2];\n" +
            "        if (ink.w < 0.0) break;\n" +
            "        float kind = floor(ink.w), a = fract(ink.w) * 6.2831853;\n" +
            "        vec2 q = g - vec2(box.x, -box.y);\n" +
            "        q = vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a)) / box.zw;\n" +
            "        float m = shArtMask(q, kind, min(box.z, box.w) * size * unit) * uShape[20].w;\n" +
            "        c = vec4(ink.rgb * m, m) + c * (1.0 - m);\n" +
            "    }\n" +
            "    return c;\n" +
            "}\n";

    // ---- the second half -----------------------------------------------------------------------------------------------------

    /** Fills the second half's vectors; all zero (so {@code shMore} passes the picture through) when none of its channels is on. */
    private static void packMore(ClipAnimationFrame f, float[] out) {
        boolean on = false;
        for (Channel c : Channel.MORE_AMOUNTS) on |= Math.abs(f.get(c) - c.neutral) > 1e-4;
        if (!on) return;
        float[] more = {
                1f, f.get(Channel.SHATTER), f.get(Channel.SHATTER_COUNT), rad(f, Channel.SHATTER_TURN),
                f.get(Channel.GRID), f.get(Channel.GRID_GAP), f.get(Channel.GRID_SLIDE), f.get(Channel.SMEAR),
                rad(f, Channel.BOX_TURN_X), rad(f, Channel.BOX_TURN_Y), f.get(Channel.BOX_SHADE), rad(f, Channel.SMEAR_ANGLE),
                f.get(Channel.CURL), rad(f, Channel.CURL_ANGLE), f.get(Channel.CURL_SIZE), f.get(Channel.TUNNEL),
                rad(f, Channel.TUNNEL_TURN), rad(f, Channel.NEST), f.get(Channel.NEST_COUNT), f.get(Channel.STACK),
                f.get(Channel.STACK_COUNT), f.get(Channel.STACK_X), f.get(Channel.STACK_Y), f.get(Channel.STACK_SCALE),
                rad(f, Channel.STACK_TURN), f.get(Channel.FRAME), f.get(Channel.ROUND), f.get(Channel.FRAME_FOOT),
                f.get(Channel.FRAME_HUE) / 360f, f.get(Channel.FRAME_SATURATION), f.get(Channel.FRAME_LIGHT), f.get(Channel.BACKDROP),
                f.get(Channel.BACKDROP_MONO), f.get(Channel.BACKDROP_BLUR), f.get(Channel.BACKDROP_DIM), f.get(Channel.FX_TIME),
                f.get(Channel.REVEAL_TORN), f.get(Channel.REVEAL_BRUSH), f.get(Channel.REVEAL_STAIRS), f.get(Channel.REVEAL_PANELS),
                f.get(Channel.FOCUS), f.get(Channel.FOCUS_X), f.get(Channel.FOCUS_Y), f.get(Channel.FOCUS_SIZE),
                f.get(Channel.FOCUS_SHAPE), f.get(Channel.FOCUS_LINE), f.get(Channel.BOLT), rad(f, Channel.BOLT_ANGLE),
                f.get(Channel.FLAME), f.get(Channel.SMOKE), f.get(Channel.CONFETTI), f.get(Channel.CONFETTI_COUNT),
                f.get(Channel.PANELS_HUE) / 360f, f.get(Channel.PANELS_HUE2) / 360f, f.get(Channel.PANELS_WIDTH), f.get(Channel.FOCUS_SOFT),
                f.get(Channel.FX_SEED), rad(f, Channel.BOX_TURN_Z), f.get(Channel.BOX_SCALE), f.get(Channel.SHATTER_FADE),
                f.get(Channel.SWARM), f.get(Channel.SWARM_SCALE), f.get(Channel.SWARM_GAP), f.get(Channel.SHATTER_TOSS),
                f.get(Channel.SHATTER_SIDE), 0f, 0f, 0f,
        };
        System.arraycopy(more, 0, out, MORE * 4, more.length);
    }

    /** iOS has the same body as the kernel {@code moreFx} (ShapeFx.swift). */
    private static final class More {
        static final String GLSL =
            "vec4 shMore(vec2 uv) {\n" +
            "    if (uShape[46].x < 0.5) return shScene(uv);\n" +
            "    vec2 canvas = uShape[1].xy, boxLo = uShape[0].xy * canvas, boxHi = uShape[0].zw * canvas, here = uv * canvas;\n" +
            "    float turnR = uShape[12].y, softR = max(uShape[12].z, 0.002), countR = max(uShape[12].w, 1.0), hueR = uShape[16].w, satR = uShape[17].w;\n" +
            "    vec2 halfBox = max((boxHi - boxLo) * 0.5, vec2(0.5)), middle = (boxLo + boxHi) * 0.5;\n" +
            "    vec2 span = halfBox * 2.0, p = here - middle, start = p;\n" +
            "    float unit = min(halfBox.x, halfBox.y), wide = max(halfBox.x, halfBox.y);\n" +
            "    float cover = 1.0, shade = 1.0, back = 0.0, glint = 0.0;\n" +
            "    if (abs(uShape[60].y) + abs(uShape[60].z - 1.0) > 0.0005) p = vec2(p.x * cos(uShape[60].y) - p.y * sin(uShape[60].y), p.x * sin(uShape[60].y) + p.y * cos(uShape[60].y)) / max(uShape[60].z, 0.05);\n" +
            "    if (abs(uShape[48].x) + abs(uShape[48].y) > 0.0005) {\n" +
            "        float deep = (halfBox.x * abs(uShape[48].y) + halfBox.y * abs(uShape[48].x)) / (abs(uShape[48].x) + abs(uShape[48].y));\n" +
            "        vec3 ex = vec3(cos(uShape[48].y), 0.0, sin(uShape[48].y));\n" +
            "        vec3 ey = vec3(sin(uShape[48].x) * sin(uShape[48].y), cos(uShape[48].x), -sin(uShape[48].x) * cos(uShape[48].y));\n" +
            "        vec3 ez = cross(ex, ey);\n" +
            "        vec3 eye = vec3(0.0, 0.0, -3.0 * wide - deep), look = vec3(p, 3.0 * wide);\n" +
            "        vec3 o = vec3(dot(eye, ex), dot(eye, ey), dot(eye, ez));\n" +
            "        vec3 r = vec3(dot(look, ex), dot(look, ey), dot(look, ez)) + vec3(0.00131, 0.00117, 0.00123);\n" +
            "        vec3 size = vec3(halfBox, deep);\n" +
            "        vec3 a = (-size - o) / r, b = (size - o) / r;\n" +
            "        vec3 near = min(a, b), far = max(a, b);\n" +
            "        float hit = max(near.x, max(near.y, near.z));\n" +
            "        if (hit > min(far.x, min(far.y, far.z))) cover = 0.0;\n" +
            "        vec3 q = o + r * hit;\n" +
            "        vec3 face = normalize(r);\n" +
            "        float facing = abs(face.z);\n" +
            "        if (near.x >= near.y && near.x >= near.z) { p = vec2((q.x > 0.0 ? q.z : -q.z) / deep * halfBox.x, q.y); facing = abs(face.x); }\n" +
            "        else if (near.y >= near.z) { p = vec2(q.x, (q.y > 0.0 ? q.z : -q.z) / deep * halfBox.y); facing = abs(face.y); }\n" +
            "        else p = vec2(q.z > 0.0 ? -q.x : q.x, q.y);\n" +
            "        shade *= 1.0 - uShape[48].z * (1.0 - facing);\n" +
            "    }\n" +
            "    if (uShape[46].y > 0.0005) {\n" +
            "        float cell = 2.0 * mix(wide, unit, uShape[62].x) / max(uShape[46].z, 1.0), apart = 1.0 + uShape[46].y * 2.5;\n" +
            "        vec2 g = p / cell, id0 = floor(g / apart), found = vec2(0.0);\n" +
            "        float hits = 0.0, wide2 = uShape[61].w > 0.0005 ? 5.0 : 3.0;\n" +
            "        for (int i = 0; i < 25; i++) {\n" +
            "            float n = float(i);\n" +
            "            if (n >= wide2 * wide2) break;\n" +
            "            vec2 id = id0 + vec2(mod(n, wide2), floor(n / wide2)) - floor(wide2 * 0.5);\n" +
            "            vec2 rnd = vec2(shHash(id + 11.3), shHash(id + 47.9));\n" +
            "            vec2 seed = id + 0.5 + (rnd - 0.5) * 0.7;\n" +
            "            vec2 v = g - seed * apart - (vec2(rnd.y, rnd.x) - 0.5) * uShape[46].y;\n" +
            "            if (uShape[61].w > 0.0005) v -= clamp((vec2(shHash(id + 83.1), shHash(id + 29.3)) - 0.5) * 2.0 * uShape[61].w * uShape[46].y, vec2(-1.4), vec2(1.4));\n" +
            "            float a = (rnd.x - 0.5) * 2.0 * uShape[46].w * uShape[46].y, tip = cos((rnd.y - 0.5) * 2.0 * uShape[46].w * uShape[46].y);\n" +
            "            v = vec2(v.x * cos(a) - v.y * sin(a), v.x * sin(a) + v.y * cos(a));\n" +
            "            v.x /= max(abs(tip), 0.08);\n" +
            "            if (dot(v, v) > 1.9) continue;\n" +
            "            vec2 at = seed + v;\n" +
            "            float own = dot(v, v), other = 9.0;\n" +
            "            for (int j = 0; j < 9; j++) {\n" +
            "                float m = float(j);\n" +
            "                vec2 id2 = floor(at) + vec2(mod(m, 3.0) - 1.0, floor(m / 3.0) - 1.0);\n" +
            "                vec2 rnd2 = vec2(shHash(id2 + 11.3), shHash(id2 + 47.9));\n" +
            "                vec2 e = at - id2 - 0.5 - (rnd2 - 0.5) * 0.7;\n" +
            "                vec2 same = abs(id2 - id);\n" +
            "                if (same.x + same.y > 0.5) other = min(other, dot(e, e));\n" +
            "            }\n" +
            "            if (own <= other) {\n" +
            "                found = at;\n" +
            "                hits = 1.0;\n" +
            "                glint = smoothstep(0.09, 0.0, sqrt(other) - sqrt(own)) * min(uShape[46].y * 6.0, 1.0) * 0.55;\n" +
            "                shade *= 0.75 + 0.25 * abs(tip);\n" +
            "                if (uShape[60].w > 0.0005) {\n" +
            "                    float last = shHash(id + 71.7);\n" +
            "                    cover = 1.0 - smoothstep(last, last + 0.15, uShape[60].w * 1.15);\n" +
            "                }\n" +
            "                break;\n" +
            "            }\n" +
            "        }\n" +
            "        if (hits < 0.5) cover = 0.0;\n" +
            "        p = found * cell;\n" +
            "    }\n" +
            "    if (abs(uShape[47].x - 1.0) + abs(uShape[47].z) > 0.0005) {\n" +
            "        if (abs(p.x) > halfBox.x || abs(p.y) > halfBox.y) cover = 0.0;\n" +
            "        p *= max(uShape[47].x, 0.05);\n" +
            "        vec2 step2 = span * (1.0 + uShape[47].y);\n" +
            "        float row = floor(p.y / step2.y + 0.5);\n" +
            "        p.x -= uShape[47].z * step2.x * (mod(row, 2.0) < 0.5 ? 1.0 : -1.0);\n" +
            "        p -= step2 * floor(p / step2 + 0.5);\n" +
            "    }\n" +
            "    if (uShape[49].w > 0.0005 && uShape[49].w < 0.9995) {\n" +
            "        for (int i = 0; i < 6; i++) {\n" +
            "            vec2 q = vec2(p.x * cos(uShape[50].x) - p.y * sin(uShape[50].x), p.x * sin(uShape[50].x) + p.y * cos(uShape[50].x)) / uShape[49].w, u = abs(q) / halfBox;\n" +
            "            if (max(u.x, u.y) >= 1.0) break;\n" +
            "            p = clamp(q, 0.5 - halfBox, halfBox - 0.5);\n" +
            "        }\n" +
            "    }\n" +
            "    if (uShape[49].x > 0.0005) {\n" +
            "        vec2 d = vec2(cos(uShape[49].y), sin(uShape[49].y));\n" +
            "        float reach = dot(halfBox, abs(d)), r = max(uShape[49].z * wide, 1.0);\n" +
            "        float x = dot(p, d) - reach + uShape[49].x * (2.0 * reach + r);\n" +
            "        if (x > r) cover = 0.0;\n" +
            "        else {\n" +
            "            float bend = x > 0.0 ? asin(clamp(x / r, 0.0, 1.0)) : 0.0;\n" +
            "            float over = x > 0.0 ? (3.1415927 - bend) * r : 3.1415927 * r - x;\n" +
            "            vec2 behind = p + d * (over - x);\n" +
            "            if (abs(behind.x) <= halfBox.x && abs(behind.y) <= halfBox.y) {\n" +
            "                p = behind;\n" +
            "                back = 1.0;\n" +
            "                shade *= x > 0.0 ? 0.72 + 0.28 * cos(bend) : 1.0;\n" +
            "            } else {\n" +
            "                p += d * (bend * r - max(x, 0.0));\n" +
            "                shade *= x > 0.0 ? 0.55 + 0.45 * cos(bend) : 1.0 - 0.3 * smoothstep(-1.2 * r, 0.0, x);\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "    if (uShape[47].w > 0.0005) {\n" +
            "        vec2 d = vec2(cos(uShape[48].w), sin(uShape[48].w));\n" +
            "        float past = dot(p, d) - dot(halfBox, abs(d)) * (1.0 - 2.0 * uShape[47].w);\n" +
            "        if (past > 0.0) p -= d * past;\n" +
            "    }\n" +
            "    vec4 c = vec4(0.0);\n" +
            "    float copies = uShape[50].w > 0.0005 ? floor(uShape[51].x + 0.5) : 0.0;\n" +
            "    for (int i = 0; i < 9; i++) {\n" +
            "        float k = float(i) * uShape[50].w;\n" +
            "        if (float(i) > copies || c.a > 0.995 || cover <= 0.0) break;\n" +
            "        vec2 q = p - vec2(uShape[51].y, -uShape[51].z) * span * k;\n" +
            "        float a = uShape[52].x * k;\n" +
            "        q = vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a)) / pow(max(uShape[51].w, 0.05), k);\n" +
            "        float alone = 1.0;\n" +
            "        if (abs(uShape[50].y) > 0.0005) {\n" +
            "            float rings = max(floor(uShape[50].z + 0.5), 1.0);\n" +
            "            vec2 whole = q;\n" +
            "            alone = 0.0;\n" +
            "            for (int j = 0; j < 8; j++) {\n" +
            "                float n = float(j);\n" +
            "                if (n >= rings) break;\n" +
            "                float t = uShape[50].y * (mod(n, 2.0) < 0.5 ? 1.0 : -1.0);\n" +
            "                vec2 w = vec2(whole.x * cos(t) - whole.y * sin(t), whole.x * sin(t) + whole.y * cos(t));\n" +
            "                vec2 u = abs(w) / halfBox;\n" +
            "                float m = max(u.x, u.y) * rings;\n" +
            "                if (m >= n && m <= n + 1.0) { q = w; alone = 1.0; break; }\n" +
            "            }\n" +
            "        }\n" +
            "        float r = uShape[52].z * unit;\n" +
            "        vec2 e = abs(q) - halfBox + r;\n" +
            "        float edge = length(max(e, vec2(0.0))) + min(max(e.x, e.y), 0.0) - r;\n" +
            "        float in01 = clamp(0.5 - edge, 0.0, 1.0) * alone;\n" +
            "        if (in01 <= 0.0) continue;\n" +
            "        vec2 l = q / span + 0.5;\n" +
            "        float along = shAlong(l, turnR), across = shAlong(l, turnR + 1.5707963), shown = 1.0;\n" +
            "        vec4 ink = vec4(0.0);\n" +
            "        if (uShape[55].x < 0.9995) {\n" +
            "            float g = across * countR;\n" +
            "            float rough = (shNoise(vec2(g, 3.0)) + 0.5 * shNoise(vec2(g * 3.7, 9.0)) + 0.25 * shNoise(vec2(g * 11.0, 5.0))) / 1.75 - 0.5;\n" +
            "            float x = uShape[55].x * 1.3 - 0.15 - along - rough * 0.22;\n" +
            "            float fibre = 0.012 + 0.035 * shNoise(vec2(g * 5.0, 21.0));\n" +
            "            shown *= smoothstep(-0.003, 0.003, x);\n" +
            "            ink = vec4(vec3(0.97, 0.96, 0.93), smoothstep(fibre + 0.004, fibre, x));\n" +
            "        }\n" +
            "        if (uShape[55].y < 0.9995) {\n" +
            "            float band = floor(clamp(across, 0.0, 0.9999) * countR), h = shHash(vec2(band * 1.37 + 0.6, 7.3));\n" +
            "            float d = mod(band, 2.0) < 0.5 ? along : 1.0 - along;\n" +
            "            float rough = shNoise(vec2(across * countR * 9.0, d * 5.0)) * 0.7 + shNoise(vec2(across * countR * 31.0, d * 9.0)) * 0.3;\n" +
            "            shown *= smoothstep(0.0, 0.03, uShape[55].y * (1.3 + 0.35 * h) - 0.35 * h - d - rough * 0.25);\n" +
            "        }\n" +
            "        if (uShape[55].z < 0.9995) {\n" +
            "            float band = floor(clamp(across, 0.0, 0.9999) * countR);\n" +
            "            shown *= smoothstep(-softR, 0.0, uShape[55].z * (1.6 + softR) - softR - 0.6 * band / max(countR - 1.0, 1.0) - along);\n" +
            "        }\n" +
            "        if (uShape[55].w < 0.9995) {\n" +
            "            float lead = uShape[55].w * (1.0 + uShape[59].z), ahead = (along - lead + uShape[59].z) / max(uShape[59].z, 0.001);\n" +
            "            if (ahead >= 1.0) shown = 0.0;\n" +
            "            else if (ahead > 0.0) ink = vec4(shTint(mix(uShape[59].x, uShape[59].y, floor(ahead * 3.0) * 0.5), 0.72), 1.0);\n" +
            "        }\n" +
            "        if (shown <= 0.0) continue;\n" +
            "        vec4 s = shScene(clamp(middle + q, vec2(0.5), canvas - 0.5) / canvas);\n" +
            "        if (uShape[52].y > 0.0005) {\n" +
            "            float w = uShape[52].y * unit;\n" +
            "            float b = max(max(abs(q.x) - halfBox.x + w, q.y - halfBox.y + w), -q.y - halfBox.y + w + uShape[52].w * unit);\n" +
            "            float m = clamp(b + 0.5, 0.0, 1.0);\n" +
            "            s = mix(s, vec4(shTint(uShape[53].x, uShape[53].y) * uShape[53].z, 1.0), m);\n" +
            "        }\n" +
            "        s.rgb = mix(s.rgb, ink.rgb, ink.a);\n" +
            "        s.a = mix(s.a, 1.0, ink.a);\n" +
            "        s.rgb *= 1.0 - 0.09 * float(i);\n" +
            "        s *= in01 * shown;\n" +
            "        c += s * (1.0 - c.a);\n" +
            "    }\n" +
            "    c.rgb = mix(c.rgb, vec3(0.93, 0.92, 0.9) * c.a, back * 0.82) * shade;\n" +
            "    c.rgb = min(c.rgb + glint * c.a, vec3(c.a));\n" +
            "    c *= cover;\n" +
            "    if (uShape[61].x > 0.0005) {\n" +
            "        vec4 field = vec4(0.0);\n" +
            "        for (int i = 0; i < 2; i++) {\n" +
            "            float n = float(i), big = uShape[61].y * (1.0 - 0.6 * n), high = span.y * big * (1.0 + uShape[61].z);\n" +
            "            float y = here.y / high + n * 0.37 - uShape[54].w * 10.0, row = mod(floor(y), 10.0);\n" +
            "            float size = big * (1.0 - 0.45 * shHash(vec2(row + 0.7, n * 13.0 + 1.0)));\n" +
            "            float wideCell = span.x * size * 1.25, x = here.x / wideCell + shHash(vec2(row + 0.5, n * 17.0 + 3.0)) * 7.0;\n" +
            "            float pick = shHash(vec2(floor(x) + n * 31.0, row * 1.7 + n * 5.0 + 2.0));\n" +
            "            vec2 q = vec2((fract(x) - 0.5) * wideCell, (fract(y) - 0.5) * high) / size;\n" +
            "            if (pick < 0.3 + 0.35 * n || abs(q.x) > halfBox.x || abs(q.y) > halfBox.y) continue;\n" +
            "            vec4 s = shScene(clamp(middle + q, vec2(0.5), canvas - 0.5) / canvas) * (1.0 - 0.7 * n) * (0.35 + 0.65 * (pick - 0.3) / 0.7);\n" +
            "            field += s * (1.0 - field.a);\n" +
            "        }\n" +
            "        c = mix(c, field, min(uShape[61].x, 1.0));\n" +
            "    }\n" +
            "    vec2 l0 = start / span + 0.5, m0 = start / unit;\n" +
            "    vec3 tint2 = shTint(hueR, satR);\n" +
            "    if (uShape[56].x > 0.0005) {\n" +
            "        vec2 v = (start - vec2(uShape[56].y, -uShape[56].z) * span) / unit;\n" +
            "        float d = length(v) - uShape[56].w;\n" +
            "        if (uShape[57].x > 1.5) d = abs(dot(v, vec2(cos(turnR), sin(turnR)))) - uShape[56].w;\n" +
            "        else if (uShape[57].x > 0.5) d = max(abs(v.x), abs(v.y)) - uShape[56].w;\n" +
            "        float grey = dot(c.rgb, vec3(0.299, 0.587, 0.114)) * 0.8;\n" +
            "        c.rgb = mix(c.rgb, vec3(grey), uShape[56].x * smoothstep(-uShape[59].w, uShape[59].w, d));\n" +
            "        float line = uShape[57].y * uShape[56].x * smoothstep(0.022, 0.01, abs(d));\n" +
            "        c.rgb = mix(c.rgb, mix(tint2, vec3(1.0), 0.6) * c.a, min(line, 1.0));\n" +
            "    }\n" +
            "    if (uShape[57].z > 0.0005) {\n" +
            "        vec2 d = vec2(cos(uShape[57].w), sin(uShape[57].w));\n" +
            "        float light = 0.0;\n" +
            "        for (int i = 0; i < 2; i++) {\n" +
            "            float n = float(i), a = dot(m0, d), b = dot(m0, vec2(-d.y, d.x));\n" +
            "            float seed = floor(uShape[60].x) * 13.7 + n * 41.0;\n" +
            "            float path = (shNoise(vec2(a * 1.7 + seed, 2.0)) - 0.5) * 1.3 + (shNoise(vec2(a * 7.0 + seed, 8.0)) - 0.5) * 0.35\n" +
            "                + (shNoise(vec2(a * 23.0 + seed, 5.0)) - 0.5) * 0.09 + (shHash(vec2(seed, 3.0)) - 0.5) * 0.9 * n;\n" +
            "            light += (1.0 - 0.45 * n) * min(0.016 / (abs(b - path) + 0.004), 3.5);\n" +
            "        }\n" +
            "        light *= uShape[57].z;\n" +
            "        c.rgb = min(c.rgb + mix(tint2, vec3(1.0), clamp(light - 0.8, 0.0, 1.0)) * light * c.a, vec3(c.a));\n" +
            "    }\n" +
            "    if (uShape[58].x + uShape[58].y > 0.0005) {\n" +
            "        float inBox = max(abs(start.x) - halfBox.x, abs(start.y) - halfBox.y) < 0.5 ? 1.0 : 0.0;\n" +
            "        if (uShape[58].y > 0.0005) {\n" +
            "            vec2 g = m0 * 1.5 + vec2(uShape[54].w * 0.25, -uShape[54].w * 0.6);\n" +
            "            float n = shNoise(g) * 0.5 + shNoise(g * 2.1 + 7.0) * 0.3 + shNoise(g * 4.3 + 19.0) * 0.2;\n" +
            "            float a = smoothstep(1.05 - uShape[58].y * 1.1, 1.4 - uShape[58].y * 1.1, n) * inBox;\n" +
            "            c = vec4(vec3(0.62 + 0.34 * n) * a, a) + c * (1.0 - a);\n" +
            "        }\n" +
            "        if (uShape[58].x > 0.0005) {\n" +
            "            vec2 g = vec2(m0.x * 2.6, m0.y * 1.7 - uShape[54].w * 2.2);\n" +
            "            float n = shNoise(g) * 0.55 + shNoise(g * 2.3 + 5.0) * 0.3 + shNoise(g * 4.9 + 13.0) * 0.15;\n" +
            "            float heat = clamp((uShape[58].x * 1.9 - 0.35 - l0.y) * 1.5 + (n - 0.5) * 2.0, 0.0, 1.0) * smoothstep(0.0, 0.08, uShape[58].x);\n" +
            "            float a = smoothstep(0.04, 0.4, heat) * inBox;\n" +
            "            heat *= clamp(0.3 + n * 1.25, 0.0, 1.0);\n" +
            "            c = vec4(min(vec3(heat * 2.4, heat * heat * 1.05, heat * heat * heat * 0.32), vec3(1.0)) * a, a) + c * (1.0 - a);\n" +
            "        }\n" +
            "    }\n" +
            "    if (uShape[58].z > 0.0005) {\n" +
            "        for (int i = 0; i < 3; i++) {\n" +
            "            float n = float(i);\n" +
            "            vec2 g = m0 * uShape[58].w * 0.5 * (1.0 + 0.35 * n) + vec2(n * 5.3 + 0.3 * sin(uShape[54].w * 1.7 + n * 2.0 + m0.y * 2.0), uShape[54].w * (1.6 + 0.5 * n));\n" +
            "            vec2 id = floor(g), f = fract(g) - 0.5;\n" +
            "            float h = shHash(id + n * 23.0), a = uShape[54].w * (h - 0.5) * 9.0 + h * 6.2831853;\n" +
            "            f -= (vec2(shHash(id + 5.1), shHash(id + 9.7)) - 0.5) * 0.4;\n" +
            "            f = vec2(f.x * cos(a) - f.y * sin(a), f.x * sin(a) + f.y * cos(a));\n" +
            "            float turned = 0.25 + 0.75 * abs(cos(uShape[54].w * 3.0 + h * 20.0));\n" +
            "            float m = step(0.45, h) * step(abs(f.x), 0.17) * step(abs(f.y), 0.09 * turned) * min(uShape[58].z, 1.0);\n" +
            "            if (max(abs(start.x) - halfBox.x, abs(start.y) - halfBox.y) > 0.5) m = 0.0;\n" +
            "            c = vec4(shTint(shHash(id + 31.0), 0.7) * (0.65 + 0.35 * turned) * m, m) + c * (1.0 - m);\n" +
            "        }\n" +
            "    }\n" +
            "    if (uShape[53].w > 0.0005 && c.a < 0.999) {\n" +
            "        vec2 lo = max(boxLo, vec2(0.0)), hi = min(boxHi, canvas), at = lo + (here / canvas) * max(hi - lo, vec2(1.0));\n" +
            "        vec4 b = vec4(0.0);\n" +
            "        for (int i = 0; i < 16; i++) {\n" +
            "            float n = float(i), a = n * 2.3999632, r = sqrt((n + 0.5) / 16.0) * uShape[54].y * canvas.x;\n" +
            "            vec2 x = clamp(at + vec2(cos(a), sin(a)) * r, lo + 0.5, max(hi - 0.5, lo + 0.5));\n" +
            "            b += pictureAt(x / canvas);\n" +
            "        }\n" +
            "        b /= 16.0;\n" +
            "        b.rgb = mix(b.rgb, vec3(dot(b.rgb, vec3(0.299, 0.587, 0.114))), uShape[54].x) * (1.0 - uShape[54].z);\n" +
            "        c += b * min(uShape[53].w, 1.0) * (1.0 - c.a);\n" +
            "    }\n" +
            "    return uShape[1].z > 0.5 ? vec4(c.rgb, 1.0) : c;\n" +
            "}\n";
    }
}

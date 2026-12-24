package com.vanvatcorporation.doubleclips;

import android.opengl.GLES20;
import android.opengl.GLES30;

/**
 * "Glitch morph" on the GPU: the picture between two frames the way ffmpeg's {@code minterpolate} makes it with
 * {@code mb_size=16:search_param=400:vsbmc=0:scd=none} and {@code me_mode=bidir} or {@code bilat}, the set-up of Antonio Roberts' "Motion
 * Interpolation for Glitch Aesthetics". Where {@link OpticalFlowGl} hides what it can't follow behind a cross-fade, this drags
 * whole blocks to whatever looks alike, also over a scene cut, so one picture melts into the next.
 *
 * <ol>
 * <li>Once per pair of frames: the brightness of both at a fixed size ({@link OpticalFlowMath#GLITCH_SIDE}, so the preview and
 *     every export size get the same blocks), and a block search in both directions ({@code glitch_search.frag}).</li>
 * <li>Per picture: every block of both frames is drawn as a soft patch on its way to its match ({@code glitch_blocks}), added up,
 *     and divided by the weight ({@code glitch_resolve.frag}).</li>
 * </ol>
 *
 * With {@link #MIRROR} the blocks are those of the picture between the two and stay where they are: one search, for a place in A and
 * the one as far on the other side in B that look alike. {@link #ADAPTIVE} then takes weight from the edges of the patches that don't
 * suit the blocks they lie on ({@code glitch_fit.frag}).
 *
 * The same passes and shaders as Desktop's GlitchMorphGl, in GLSL ES 3.00.
 * Belongs to an {@link OpticalFlowGl}, which owns the frames; same GL thread.
 */
final class GlitchMorphGl {

    /** The brightness of a frame at the search's size; with uBox above 1 the average of uBox x uBox pixels (glitch_luma.frag). */
    private static final String LUMA_FRAGMENT = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uSrc;\n" +
            "uniform int uBox;\n" +
            "uniform float uStep;\n" +
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "float brightness(float right) {\n" +
            "    return dot(textureLod(uSrc, vUV + vec2(right * uStep, 0.0), 0.0).rgb, vec3(0.299, 0.587, 0.114));\n" +
            "}\n" +
            "float average(ivec2 from) {\n" +
            "    ivec2 end = textureSize(uSrc, 0) - 1;\n" +
            "    float sum = 0.0;\n" +
            "    for (int y = 0; y < 4; y++) sum += dot(texelFetch(uSrc, min(from + ivec2(y & 1, 2 * y), end), 0), vec4(1.0));\n" +
            "    return sum / 16.0;\n" +
            "}\n" +
            "void main() {\n" +
            "    if (uBox == 1) {\n" +
            "        outColor = vec4(brightness(0.0), brightness(2.0), brightness(4.0), brightness(6.0));\n" +
            "        return;\n" +
            "    }\n" +
            "    if (uBox == 0) {\n" +
            "        ivec2 from = ivec2(gl_FragCoord.xy);\n" +
            "        outColor = vec4(average(from), average(from + ivec2(8, 0)), average(from + ivec2(0, 8)), average(from + ivec2(8, 8)));\n" +
            "        return;\n" +
            "    }\n" +
            "    ivec2 at = ivec2(gl_FragCoord.xy) * uBox;\n" +
            "    float sum = 0.0;\n" +
            "    for (int y = 0; y < uBox; y++) for (int x = 0; x < uBox; x++) sum += texelFetch(uSrc, at + ivec2(x, y), 0).r;\n" +
            "    outColor = vec4(vec3(sum / float(uBox * uBox)), 1.0);\n" +
            "}\n";

    /** The block search of ffmpeg's minterpolate, one output pixel per 16 x 16 block. Commented in Desktop's (glitch_search.frag). */
    private static final String SEARCH_FRAGMENT = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uCur;\n" +
            "uniform sampler2D uRef;\n" +
            "uniform sampler2D uSmallCur;\n" +
            "uniform sampler2D uSmallRef;\n" +
            "uniform ivec2 uBlocks;\n" +
            "uniform int uRow;\n" +
            "uniform int uMethod;\n" +
            "uniform int uReach;\n" +
            "uniform int uMirror;\n" +
            "#ifdef NEIGHBOURS\n" +
            "uniform sampler2D uBefore;\n" +
            "uniform sampler2D uBefore2;\n" +
            "uniform sampler2D uBefore3;\n" +
            "uniform sampler2D uCurBox;\n" +
            "uniform sampler2D uRefBox;\n" +
            "layout(location = 0) out vec4 outMotion;\n" +
            "layout(location = 1) out vec4 outWave;\n" +
            "#else\n" +
            "out vec4 outMotion;\n" +
            "#endif\n" +
            "const int BLOCK = 16;\n" +
            "const int SMALL = 8;\n" +
            "const int PRICE = 64 * 85;\n" +
            "const int LEVEL = 73;\n" +
            "const int WORST = 2147483647;\n" +
            "const ivec2 SQUARE[8] = ivec2[8](ivec2(0, -1), ivec2(0, 1), ivec2(-1, 0), ivec2(1, 0), ivec2(-1, -1), ivec2(-1, 1), ivec2(1, -1), ivec2(1, 1));\n" +
            "const ivec2 DIAMOND[4] = ivec2[4](ivec2(-1, 0), ivec2(0, -1), ivec2(1, 0), ivec2(0, 1));\n" +
            "const ivec2 WIDE[8] = ivec2[8](ivec2(-2, 0), ivec2(-1, -1), ivec2(0, -2), ivec2(1, -1), ivec2(2, 0), ivec2(1, 1), ivec2(0, 2), ivec2(-1, 1));\n" +
            "const ivec2 HEXAGON[6] = ivec2[6](ivec2(-2, 0), ivec2(-1, -2), ivec2(-1, 2), ivec2(1, -2), ivec2(1, 2), ivec2(2, 0));\n" +
            "const ivec2 RING[15] = ivec2[15](ivec2(-4, -1), ivec2(-4, 0), ivec2(-4, 1), ivec2(-4, 2), ivec2(4, -2), ivec2(4, -1), ivec2(4, 0),\n" +
            "        ivec2(4, 1), ivec2(4, 2), ivec2(-2, 3), ivec2(0, 4), ivec2(2, 3), ivec2(-2, -3), ivec2(0, -4), ivec2(2, -3));\n" +
            "const int WALK = 512;\n" +
            "ivec2 home, last, lo, hi;\n" +
            "ivec2 best;\n" +
            "ivec2 guess = ivec2(0);\n" +
            "int bestCost;\n" +
            "#ifdef NEIGHBOURS\n" +
            "vec4 curBox[4];\n" +
            "#endif\n" +
            "void look(ivec2 at) {\n" +
            "    if (at.x < lo.x || at.y < lo.y || at.x > hi.x || at.y > hi.y) return;\n" +
            "    ivec2 away = abs(at - home - guess);\n" +
            "    int cost = PRICE * (away.x + away.y);\n" +
            "    ivec2 c = clamp(home, ivec2(BLOCK / 2), last - BLOCK / 2) - BLOCK / 2;\n" +
            "    ivec2 r = clamp(at, ivec2(BLOCK / 2), last - BLOCK / 2) - BLOCK / 2;\n" +
            "    if (uMirror == 1) {\n" +
            "        ivec2 room = min(c, last - BLOCK - c), move = clamp(at - c - BLOCK / 2, -room, room);\n" +
            "        r = c - move;\n" +
            "        c += move;\n" +
            "    }\n" +
            "#ifdef NEIGHBOURS\n" +
            "    if (cost >= bestCost) return;\n" +
            "    if (uMirror == 1) for (int k = 0; k < 4; k++) curBox[k] = texelFetch(uCurBox, c + ivec2(k & 1, k >> 1) * 16, 0);\n" +
            "    vec4 apart = vec4(dot(abs(texelFetch(uRefBox, r, 0) - curBox[0]), vec4(255.0)),\n" +
            "            dot(abs(texelFetch(uRefBox, r + ivec2(16, 0), 0) - curBox[1]), vec4(255.0)),\n" +
            "            dot(abs(texelFetch(uRefBox, r + ivec2(0, 16), 0) - curBox[2]), vec4(255.0)),\n" +
            "            dot(abs(texelFetch(uRefBox, r + ivec2(16, 16), 0) - curBox[3]), vec4(255.0)));\n" +
            "    if (cost + max(0, int(dot(apart, vec4(1.0))) - 17) * 64 * LEVEL >= bestCost) return;\n" +
            "#endif\n" +
            "    for (int y = 0; y < BLOCK; y++) {\n" +
            "        if ((y & 3) == 0 && cost >= bestCost) return;\n" +
            "        float row = 0.0;\n" +
            "        for (int x = 0; x < BLOCK / 4; x++) {\n" +
            "            ivec2 o = ivec2(8 * x + (y & 1), 2 * y);\n" +
            "            row += dot(abs(texelFetch(uRef, r + o, 0) - texelFetch(uCur, c + o, 0)), vec4(1.0));\n" +
            "        }\n" +
            "        cost += int(row * 255.0 + 0.5) * 4 * LEVEL;\n" +
            "    }\n" +
            "    if (cost < bestCost) {\n" +
            "        bestCost = cost;\n" +
            "        best = at;\n" +
            "    }\n" +
            "}\n" +
            "void threeStep(int stride) {\n" +
            "    for (int s = stride; s > 0; s >>= 1) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 8; i++) look(from + SQUARE[i] * s);\n" +
            "    }\n" +
            "}\n" +
            "void logarithmic(int stride) {\n" +
            "    int s = stride;\n" +
            "    for (int guard = 0; guard < 96 && s > 0; guard++) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 4; i++) look(from + DIAMOND[i] * s);\n" +
            "        if (from == best) s >>= 1;\n" +
            "    }\n" +
            "}\n" +
            "void newThreeStep(int stride) {\n" +
            "    ivec2 from = best;\n" +
            "    for (int i = 0; i < 8; i++) look(from + SQUARE[i] * stride);\n" +
            "    for (int i = 0; i < 8; i++) look(from + SQUARE[i]);\n" +
            "    if (from == best) return;\n" +
            "    ivec2 moved = abs(from - best);\n" +
            "    if (moved.x <= 1 && moved.y <= 1) {\n" +
            "        from = best;\n" +
            "        for (int i = 0; i < 8; i++) look(from + SQUARE[i]);\n" +
            "        return;\n" +
            "    }\n" +
            "    threeStep(stride >> 1);\n" +
            "}\n" +
            "void fourStep() {\n" +
            "    int s = 2;\n" +
            "    for (int guard = 0; guard < WALK && s > 0; guard++) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 8; i++) look(from + SQUARE[i] * s);\n" +
            "        if (from == best) s >>= 1;\n" +
            "    }\n" +
            "}\n" +
            "void cross1(int times) {\n" +
            "    for (int guard = 0; guard < times; guard++) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 4; i++) look(from + DIAMOND[i]);\n" +
            "        if (from == best) return;\n" +
            "    }\n" +
            "}\n" +
            "void diamond() {\n" +
            "    for (int guard = 0; guard < WALK; guard++) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 8; i++) look(from + WIDE[i]);\n" +
            "        if (from == best) break;\n" +
            "    }\n" +
            "    cross1(1);\n" +
            "}\n" +
            "void hexagon() {\n" +
            "    for (int guard = 0; guard < WALK; guard++) {\n" +
            "        ivec2 from = best;\n" +
            "        for (int i = 0; i < 6; i++) look(from + HEXAGON[i]);\n" +
            "        if (from == best) break;\n" +
            "    }\n" +
            "    cross1(1);\n" +
            "}\n" +
            "void everywhere() {\n" +
            "    ivec2 sHome = home / SMALL, sLast = last / SMALL;\n" +
            "    ivec2 sLo = lo / SMALL, sHi = hi / SMALL;\n" +
            "    ivec2 c = clamp(sHome, ivec2(1), sLast - 1) - 1;\n" +
            "    float cur[16];\n" +
            "    for (int k = 0; k < 16; k++) cur[k] = texelFetch(uSmallCur, c + ivec2(k & 3, k >> 2), 0).r;\n" +
            "    int small = WORST;\n" +
            "    ivec2 found = sHome;\n" +
            "    for (int y = sLo.y; y <= sHi.y; y++) {\n" +
            "        for (int x = sLo.x; x <= sHi.x; x++) {\n" +
            "            ivec2 at = ivec2(x, y);\n" +
            "            ivec2 away = abs(at - sHome);\n" +
            "            int cost = PRICE * SMALL * (away.x + away.y);\n" +
            "            ivec2 r = clamp(at, ivec2(1), sLast - 1) - 1, move = ivec2(0);\n" +
            "            if (uMirror == 1) {\n" +
            "                ivec2 room = min(c, sLast - 2 - c);\n" +
            "                move = clamp(at - c - 1, -room, room);\n" +
            "                r = c - move;\n" +
            "            }\n" +
            "            for (int k = 0; k < 16; k++) {\n" +
            "                if ((k & 3) == 0 && cost >= small) break;\n" +
            "                float here = uMirror == 1 ? texelFetch(uSmallCur, c + move + ivec2(k & 3, k >> 2), 0).r : cur[k];\n" +
            "                cost += int(abs(texelFetch(uSmallRef, r + ivec2(k & 3, k >> 2), 0).r - here) * 255.0 + 0.5) * SMALL * SMALL * LEVEL;\n" +
            "            }\n" +
            "            if (cost < small) {\n" +
            "                small = cost;\n" +
            "                found = at;\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "    int stay = bestCost;\n" +
            "    bestCost = WORST;\n" +
            "    look(found * SMALL);\n" +
            "    threeStep(SMALL / 2);\n" +
            "    if (stay <= bestCost) best = home;\n" +
            "}\n" +
            "#ifdef NEIGHBOURS\n" +
            "int middle(int a, int b, int c) { return max(min(a, b), min(max(a, b), c)); }\n" +
            "void unevenRings() {\n" +
            "    ivec2 from = best;\n" +
            "    for (int d = 1; d <= uReach; d += 2) {\n" +
            "        look(from - ivec2(d, 0));\n" +
            "        look(from + ivec2(d, 0));\n" +
            "        if (d <= uReach / 2) {\n" +
            "            look(from - ivec2(0, d));\n" +
            "            look(from + ivec2(0, d));\n" +
            "        }\n" +
            "    }\n" +
            "    ivec2 end = min(best + 2, hi);\n" +
            "    for (int y = max(lo.y, best.y - 2); y <= end.y; y++)\n" +
            "        for (int x = max(lo.x, best.x - 2); x <= end.x; x++) look(ivec2(x, y));\n" +
            "    from = best;\n" +
            "    ivec2 off = abs(from - home - guess);\n" +
            "    for (int d = 1; d <= uReach / 4; d++) {\n" +
            "        if (PRICE * (4 * d - off.x - off.y) >= bestCost) break;\n" +
            "        for (int i = 0; i < 15; i++) look(from + RING[i] * d);\n" +
            "    }\n" +
            "    hexagon();\n" +
            "}\n" +
            "void predictive() {\n" +
            "    ivec2 at = ivec2(gl_FragCoord.xy);\n" +
            "    bool isLeft = home.x > 0, isTop = home.y > 0, isRight = isTop && home.x < last.x;\n" +
            "    bool isCorner = uMethod == 8 && isLeft && isTop && !isRight;\n" +
            "    ivec2 left = isLeft ? ivec2(texelFetch(uBefore, at + ivec2(-1, 0), 0).xy) : ivec2(0);\n" +
            "    ivec2 top = isTop ? ivec2(texelFetch(uBefore2, at + ivec2(0, -1), 0).xy) : ivec2(0);\n" +
            "    ivec2 right = isRight ? ivec2(texelFetch(uBefore, at + ivec2(1, -1), 0).xy)\n" +
            "            : isCorner ? ivec2(texelFetch(uBefore3, at + ivec2(-1, -1), 0).xy) : ivec2(0);\n" +
            "    int known = int(isLeft) + int(isTop) + int(isRight);\n" +
            "    guess = known == 1 ? left + top + right : ivec2(middle(left.x, top.x, right.x), middle(left.y, top.y, right.y));\n" +
            "    ivec2 c = clamp(home, ivec2(BLOCK / 2), last - BLOCK / 2) - BLOCK / 2;\n" +
            "    for (int k = 0; k < 4; k++) curBox[k] = texelFetch(uCurBox, c + ivec2(k & 1, k >> 1) * 16, 0);\n" +
            "    look(home + guess);\n" +
            "    look(home);\n" +
            "    if (isLeft) look(home + left);\n" +
            "    if (isTop) look(home + top);\n" +
            "    if (isRight || isCorner) look(home + right);\n" +
            "    if (uMethod == 8) unevenRings();\n" +
            "    else cross1(WALK);\n" +
            "}\n" +
            "#endif\n" +
            "void main() {\n" +
            "    home = ivec2(int(gl_FragCoord.x), int(gl_FragCoord.y) - uRow) * BLOCK;\n" +
            "    last = (uBlocks - 1) * BLOCK;\n" +
            "    lo = max(ivec2(0), home - uReach);\n" +
            "    hi = min(last, home + uReach);\n" +
            "    best = home;\n" +
            "    bestCost = WORST;\n" +
            "#ifdef NEIGHBOURS\n" +
            "    predictive();\n" +
            "    outWave = vec4(vec2(best - home), 0.0, 1.0);\n" +
            "#else\n" +
            "    look(home);\n" +
            "    if (bestCost > 0) {\n" +
            "        int stride = (uReach + 1) / 2;\n" +
            "        if (uMethod == 0) everywhere();\n" +
            "        else if (uMethod == 2) logarithmic(stride);\n" +
            "        else if (uMethod == 3) newThreeStep(stride);\n" +
            "        else if (uMethod == 4) fourStep();\n" +
            "        else if (uMethod == 5) diamond();\n" +
            "        else if (uMethod == 6) hexagon();\n" +
            "        else threeStep(stride);\n" +
            "    }\n" +
            "#endif\n" +
            "    outMotion = vec4(vec2(best - home), 0.0, 1.0);\n" +
            "}\n";

    /** One point per block of a diagonal, for the search that follows the neighbours (glitch_wave.vert). */
    private static final String WAVE_VERTEX = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform ivec2 uBlocks;\n" +
            "uniform int uWave;\n" +
            "uniform int uFirst;\n" +
            "void main() {\n" +
            "    int y = uFirst + gl_VertexID;\n" +
            "    int x = uWave - 2 * y;\n" +
            "    gl_Position = vec4((vec2(x, y) + 0.5) / vec2(uBlocks) * 2.0 - 1.0, 0.0, 1.0);\n" +
            "    gl_PointSize = 1.0;\n" +
            "}\n";

    /** How well the motion of a block suits the 8 around it (mc_mode=aobmc), 3 x 3 output pixels per block. Commented in Desktop's (glitch_fit.frag). */
    private static final String FIT_FRAGMENT = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform sampler2D uMotion;\n" +
            "uniform ivec2 uBlocks;\n" +
            "out vec4 outColor;\n" +
            "const int BLOCK = 16;\n" +
            "const int PRICE = 64 * 85;\n" +
            "const int LEVEL = 73;\n" +
            "int apart(ivec2 block, ivec2 motion) {\n" +
            "    ivec2 home = block * BLOCK, room = min(home, (uBlocks - 1) * BLOCK - home), move = clamp(motion, -room, room);\n" +
            "    int sum = 0;\n" +
            "    for (int y = 0; y < BLOCK; y++) {\n" +
            "        float row = 0.0;\n" +
            "        for (int x = 0; x < 4; x++) {\n" +
            "            ivec2 o = ivec2((x & 1) + (x >> 1) * 8, y);\n" +
            "            row += dot(abs(texelFetch(uA, home + move + o, 0) - texelFetch(uB, home - move + o, 0)), vec4(1.0));\n" +
            "        }\n" +
            "        sum += int(row * 255.0 + 0.5);\n" +
            "    }\n" +
            "    return sum * LEVEL + PRICE * (abs(motion.x) + abs(motion.y));\n" +
            "}\n" +
            "void main() {\n" +
            "    ivec2 at = ivec2(gl_FragCoord.xy), block = at / 3, other = block + at - block * 3 - 1;\n" +
            "    outColor = vec4(1.0);\n" +
            "    if (other == block || other.x < 0 || other.y < 0 || other.x >= uBlocks.x || other.y >= uBlocks.y) return;\n" +
            "    int mine = apart(other, ivec2(texelFetch(uMotion, block, 0).xy));\n" +
            "    int own = apart(other, ivec2(texelFetch(uMotion, other, 0).xy));\n" +
            "    if (own >= mine) return;\n" +
            "    int share = 0;\n" +
            "    for (int i = 0; i < 10; i++) {\n" +
            "        own *= 2;\n" +
            "        share *= 2;\n" +
            "        if (own >= mine) {\n" +
            "            own -= mine;\n" +
            "            share++;\n" +
            "        }\n" +
            "    }\n" +
            "    outColor = vec4(float(share) / 1024.0);\n" +
            "}\n";

    /** One 32 x 32 patch per block and direction, moved to where the block is at the new frame's moment (glitch_blocks.vert). */
    private static final String BLOCKS_VERTEX = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uMotion;\n" +
            "uniform ivec2 uBlocks;\n" +
            "uniform float uAlpha;\n" +
            "uniform int uMirror;\n" +
            "flat out ivec2 vFit;\n" +
            "flat out vec2 vMove;\n" +
            "out vec2 vCorner;\n" +
            "out vec2 vUV;\n" +
            "const float BLOCK = 16.0;\n" +
            "void main() {\n" +
            "    int count = uBlocks.x * uBlocks.y;\n" +
            "    int forward = gl_InstanceID / count;\n" +
            "    int i = gl_InstanceID - forward * count;\n" +
            "    ivec2 b = ivec2(i % uBlocks.x, i / uBlocks.x);\n" +
            "    vec2 move = texelFetch(uMotion, b + ivec2(0, forward * uBlocks.y), 0).xy;\n" +
            "    float part = forward == 1 ? uAlpha : 1.0 - uAlpha;\n" +
            "    if (uMirror == 1) {\n" +
            "        move *= 2.0;\n" +
            "        part = 0.0;\n" +
            "        forward = 0;\n" +
            "    }\n" +
            "    vec2 size = vec2(uBlocks) * BLOCK;\n" +
            "    vFit = b * 3;\n" +
            "    vCorner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));\n" +
            "    vUV = (vec2(b) * BLOCK - BLOCK * 0.5 + trunc(move * part) + vCorner * BLOCK * 2.0) / size;\n" +
            "    vMove = (forward == 1 ? -move : move) / size;\n" +
            "    gl_Position = vec4(vUV * 2.0 - 1.0, 0.0, 1.0);\n" +
            "}\n";

    /** A patch of both frames, fading out towards its edges (glitch_blocks.frag). */
    private static final String BLOCKS_FRAGMENT = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform float uAlpha;\n" +
            "uniform sampler2D uFit;\n" +
            "uniform int uAdaptive;\n" +
            "flat in ivec2 vFit;\n" +
            "flat in vec2 vMove;\n" +
            "in vec2 vCorner;\n" +
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "void main() {\n" +
            "    vec2 fade = 1.0 - abs(2.0 * vCorner - 1.0);\n" +
            "    float weight = fade.x * fade.y;\n" +
            "    if (uAdaptive == 1) weight *= texelFetch(uFit, vFit + (clamp(ivec2(vCorner * 4.0), 0, 3) + 1) / 2, 0).r;\n" +
            "    vec3 a = textureLod(uA, vUV + uAlpha * vMove, 0.0).rgb;\n" +
            "    vec3 b = textureLod(uB, vUV - (1.0 - uAlpha) * vMove, 0.0).rgb;\n" +
            "    outColor = vec4(mix(a, b, uAlpha) * weight, weight);\n" +
            "}\n";

    /** The added up patches divided by their weight; the plain mix where there is none (glitch_resolve.frag). */
    private static final String RESOLVE_FRAGMENT = OpticalFlowGl.FRAGMENT_HEADER +
            "uniform sampler2D uSum;\n" +
            "uniform sampler2D uA;\n" +
            "uniform sampler2D uB;\n" +
            "uniform float uAlpha;\n" +
            "in vec2 vUV;\n" +
            "out vec4 outColor;\n" +
            "void main() {\n" +
            "    vec4 sum = texelFetch(uSum, ivec2(gl_FragCoord.xy), 0);\n" +
            "    vec4 plain = mix(textureLod(uA, vUV, 0.0), textureLod(uB, vUV, 0.0), uAlpha);\n" +
            "    outColor = vec4(sum.a > 0.0005 ? sum.rgb / sum.a : plain.rgb, plain.a);\n" +
            "}\n";

    /** What one clip layer keeps: made when it first needs a glitch morph. */
    static final class State {
        final int blocksX, blocksY;
        final int[] luma = new int[2], lumaFbo = new int[2], small = new int[2], smallFbo = new int[2];
        int motion, motionFbo, sum, sumFbo;
        /** The last four diagonals of a search that follows the neighbours, each FBO with the motion too; made when it is first used. */
        int[] waves, waveFbos;
        /** The averages such a search rules places out with; as of {@code boxPair}. */
        int[] box, boxFbo;
        long boxPair = Long.MIN_VALUE;
        /** glitch_fit.frag's, made when it is first used; is it of the motion there is now? */
        int fit, fitFbo;
        boolean isFitted;
        /** The pair, and the search (with {@link #MIRROR}), the motion is of. */
        long pair = Long.MIN_VALUE;
        int method = -1;

        private State(int blocksX, int blocksY) {
            this.blocksX = blocksX;
            this.blocksY = blocksY;
        }
    }

    /** The ordinal of {@code ClipOpticalFlow.Search.EPZS}: from here on a block starts from what its neighbours found. */
    private static final int FOLLOWS = 7;

    /** Added to the ordinal of the search: ffmpeg's {@code me_mode=bilat}, and {@code mc_mode=aobmc} (which only changes that one). */
    static final int MIRROR = 16, ADAPTIVE = 32;

    private int lumaProgram, searchProgram, waveProgram, fitProgram, blocksProgram, resolveProgram;
    private int uLSrc, uLBox, uLStep;
    private int uSCur, uSRef, uSSmallCur, uSSmallRef, uSBlocks, uSRow, uSMethod, uSReach, uSMirror;
    private int uWCur, uWRef, uWBefore, uWBefore2, uWBefore3, uWCurBox, uWRefBox, uWBlocks, uWRow, uWMethod, uWReach, uWMirror, uWWave, uWFirst;
    private int uFA, uFB, uFMotion, uFBlocks;
    private int uBMotion, uBBlocks, uBAlpha, uBA, uBB, uBMirror, uBFit, uBAdaptive;
    private int uRSum, uRA, uRB, uRAlpha;

    private void build() {
        if (resolveProgram != 0) return;
        String full = OpticalFlowGl.FULLSCREEN_VERTEX;
        lumaProgram = OpticalFlowGl.buildProgram(full, LUMA_FRAGMENT);
        String search = SEARCH_FRAGMENT;
        searchProgram = OpticalFlowGl.buildProgram(full, search);
        waveProgram = OpticalFlowGl.buildProgram(WAVE_VERTEX,
                search.replaceFirst("\n", "\n#define NEIGHBOURS\n"));      // after the #version line
        blocksProgram = OpticalFlowGl.buildProgram(BLOCKS_VERTEX, BLOCKS_FRAGMENT);
        resolveProgram = OpticalFlowGl.buildProgram(full, RESOLVE_FRAGMENT);
        fitProgram = OpticalFlowGl.buildProgram(full, FIT_FRAGMENT);
        uLSrc = GLES20.glGetUniformLocation(lumaProgram, "uSrc");
        uLBox = GLES20.glGetUniformLocation(lumaProgram, "uBox");
        uLStep = GLES20.glGetUniformLocation(lumaProgram, "uStep");
        uSCur = GLES20.glGetUniformLocation(searchProgram, "uCur");
        uSRef = GLES20.glGetUniformLocation(searchProgram, "uRef");
        uSSmallCur = GLES20.glGetUniformLocation(searchProgram, "uSmallCur");
        uSSmallRef = GLES20.glGetUniformLocation(searchProgram, "uSmallRef");
        uSBlocks = GLES20.glGetUniformLocation(searchProgram, "uBlocks");
        uSRow = GLES20.glGetUniformLocation(searchProgram, "uRow");
        uSMethod = GLES20.glGetUniformLocation(searchProgram, "uMethod");
        uSReach = GLES20.glGetUniformLocation(searchProgram, "uReach");
        uSMirror = GLES20.glGetUniformLocation(searchProgram, "uMirror");
        uWCur = GLES20.glGetUniformLocation(waveProgram, "uCur");
        uWRef = GLES20.glGetUniformLocation(waveProgram, "uRef");
        uWBefore = GLES20.glGetUniformLocation(waveProgram, "uBefore");
        uWBefore2 = GLES20.glGetUniformLocation(waveProgram, "uBefore2");
        uWBefore3 = GLES20.glGetUniformLocation(waveProgram, "uBefore3");
        uWCurBox = GLES20.glGetUniformLocation(waveProgram, "uCurBox");
        uWRefBox = GLES20.glGetUniformLocation(waveProgram, "uRefBox");
        uWMethod = GLES20.glGetUniformLocation(waveProgram, "uMethod");
        uWBlocks = GLES20.glGetUniformLocation(waveProgram, "uBlocks");
        uWRow = GLES20.glGetUniformLocation(waveProgram, "uRow");
        uWReach = GLES20.glGetUniformLocation(waveProgram, "uReach");
        uWMirror = GLES20.glGetUniformLocation(waveProgram, "uMirror");
        uWWave = GLES20.glGetUniformLocation(waveProgram, "uWave");
        uWFirst = GLES20.glGetUniformLocation(waveProgram, "uFirst");
        uFA = GLES20.glGetUniformLocation(fitProgram, "uA");
        uFB = GLES20.glGetUniformLocation(fitProgram, "uB");
        uFMotion = GLES20.glGetUniformLocation(fitProgram, "uMotion");
        uFBlocks = GLES20.glGetUniformLocation(fitProgram, "uBlocks");
        uBMotion = GLES20.glGetUniformLocation(blocksProgram, "uMotion");
        uBBlocks = GLES20.glGetUniformLocation(blocksProgram, "uBlocks");
        uBAlpha = GLES20.glGetUniformLocation(blocksProgram, "uAlpha");
        uBA = GLES20.glGetUniformLocation(blocksProgram, "uA");
        uBB = GLES20.glGetUniformLocation(blocksProgram, "uB");
        uBMirror = GLES20.glGetUniformLocation(blocksProgram, "uMirror");
        uBFit = GLES20.glGetUniformLocation(blocksProgram, "uFit");
        uBAdaptive = GLES20.glGetUniformLocation(blocksProgram, "uAdaptive");
        uRSum = GLES20.glGetUniformLocation(resolveProgram, "uSum");
        uRA = GLES20.glGetUniformLocation(resolveProgram, "uA");
        uRB = GLES20.glGetUniformLocation(resolveProgram, "uB");
        uRAlpha = GLES20.glGetUniformLocation(resolveProgram, "uAlpha");
    }

    State createState(int width, int height) {
        int[] blocks = OpticalFlowMath.glitchBlocks(width, height);
        State s = new State(blocks[0], blocks[1]);
        int w = blocks[0] * OpticalFlowMath.GLITCH_BLOCK, h = blocks[1] * OpticalFlowMath.GLITCH_BLOCK;
        for (int i = 0; i < 2; i++) {
            s.luma[i] = texture(GLES30.GL_RGBA8, w, h);
            s.lumaFbo[i] = OpticalFlowGl.fboFor(s.luma[i]);
            s.small[i] = texture(GLES30.GL_R8, w / 8, h / 8);
            s.smallFbo[i] = OpticalFlowGl.fboFor(s.small[i]);
        }
        s.motion = texture(GLES30.GL_RGBA16F, blocks[0], blocks[1] * 2);
        s.motionFbo = OpticalFlowGl.fboFor(s.motion);
        s.sum = texture(GLES30.GL_RGBA16F, width, height);
        s.sumFbo = OpticalFlowGl.fboFor(s.sum);
        return s;
    }

    void destroyState(State s) {
        if (s == null) return;
        for (int i = 0; i < 2; i++) {
            OpticalFlowGl.deleteTex(s.luma[i]);
            OpticalFlowGl.deleteFbo(s.lumaFbo[i]);
            OpticalFlowGl.deleteTex(s.small[i]);
            OpticalFlowGl.deleteFbo(s.smallFbo[i]);
        }
        for (int i = 0; s.waves != null && i < s.waves.length; i++) {
            OpticalFlowGl.deleteTex(s.waves[i]);
            OpticalFlowGl.deleteFbo(s.waveFbos[i]);
        }
        for (int i = 0; s.box != null && i < s.box.length; i++) {
            OpticalFlowGl.deleteTex(s.box[i]);
            OpticalFlowGl.deleteFbo(s.boxFbo[i]);
        }
        if (s.fit != 0) {
            OpticalFlowGl.deleteTex(s.fit);
            OpticalFlowGl.deleteFbo(s.fitFbo);
        }
        OpticalFlowGl.deleteTex(s.motion);
        OpticalFlowGl.deleteFbo(s.motionFbo);
        OpticalFlowGl.deleteTex(s.sum);
        OpticalFlowGl.deleteFbo(s.sumFbo);
    }

    /**
     * Draws the picture {@code alpha} of the way from {@code texA} to {@code texB} into {@code targetFbo}. {@code sourceA / B}: the
     * same frames at the size nearest above the search's (a level of the caller's pyramid). {@code method}: the ordinal of
     * {@code ClipOpticalFlow.Search}, plus {@link #MIRROR} and {@link #ADAPTIVE}. The caller has its empty vertex array bound and blending off; both are so again after (scissor off too).
     */
    void compose(State s, long pairId, int look, int texA, int texB, int sourceA, int sourceB, float alpha,
                 int width, int height, int targetFbo) {
        build();
        boolean isMirror = (look & MIRROR) != 0, isAdaptive = isMirror && (look & ADAPTIVE) != 0;
        int method = look & ~ADAPTIVE;
        if (s.pair != pairId || s.method != method) {
            search(s, method, pairId, sourceA, sourceB, s.pair != pairId);
            s.pair = pairId;
            s.method = method;
            s.isFitted = false;
        }
        if (isAdaptive && !s.isFitted) {
            fit(s);
            s.isFitted = true;
        }

        int[] blend = {OpticalFlowGl.getInt(GLES20.GL_BLEND_SRC_RGB), OpticalFlowGl.getInt(GLES20.GL_BLEND_DST_RGB), OpticalFlowGl.getInt(GLES20.GL_BLEND_SRC_ALPHA),
                OpticalFlowGl.getInt(GLES20.GL_BLEND_DST_ALPHA), OpticalFlowGl.getInt(GLES20.GL_BLEND_EQUATION_RGB), OpticalFlowGl.getInt(GLES20.GL_BLEND_EQUATION_ALPHA)};
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.sumFbo);
        GLES20.glViewport(0, 0, width, height);
        GLES30.glClearBufferfv(GLES30.GL_COLOR, 0, new float[4], 0);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendEquation(GLES20.GL_FUNC_ADD);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
        GLES20.glUseProgram(blocksProgram);
        GLES20.glUniform1i(uBMotion, 0);
        GLES20.glUniform1i(uBA, 1);
        GLES20.glUniform1i(uBB, 2);
        GLES20.glUniform2i(uBBlocks, s.blocksX, s.blocksY);
        GLES20.glUniform1f(uBAlpha, alpha);
        bind(0, s.motion);
        bind(1, texA);
        bind(2, texB);
        GLES20.glUniform1i(uBMirror, isMirror ? 1 : 0);
        GLES20.glUniform1i(uBFit, 3);
        GLES20.glUniform1i(uBAdaptive, isAdaptive ? 1 : 0);
        bind(3, isAdaptive ? s.fit : s.motion);
        GLES30.glDrawArraysInstanced(GLES20.GL_TRIANGLE_STRIP, 0, 4, s.blocksX * s.blocksY * (isMirror ? 1 : 2));
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBlendFuncSeparate(blend[0], blend[1], blend[2], blend[3]);
        GLES20.glBlendEquationSeparate(blend[4], blend[5]);

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targetFbo);
        GLES20.glUseProgram(resolveProgram);
        GLES20.glUniform1i(uRSum, 0);
        GLES20.glUniform1i(uRA, 1);
        GLES20.glUniform1i(uRB, 2);
        GLES20.glUniform1f(uRAlpha, alpha);
        bind(0, s.sum);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    /** How well the motion of each block suits the ones next to it. */
    private void fit(State s) {
        if (s.fit == 0) {
            s.fit = texture(GLES30.GL_RGBA16F, s.blocksX * 3, s.blocksY * 3);
            s.fitFbo = OpticalFlowGl.fboFor(s.fit);
        }
        GLES20.glUseProgram(fitProgram);
        GLES20.glUniform1i(uFA, 0);
        GLES20.glUniform1i(uFB, 1);
        GLES20.glUniform1i(uFMotion, 2);
        GLES20.glUniform2i(uFBlocks, s.blocksX, s.blocksY);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.fitFbo);
        GLES20.glViewport(0, 0, s.blocksX * 3, s.blocksY * 3);
        bind(0, s.luma[0]);
        bind(1, s.luma[1]);
        bind(2, s.motion);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
    }

    /** Where every block of either frame is found in the other one; with {@link #MIRROR} one motion per block of the picture between. */
    private void search(State s, int look, long pairId, int sourceA, int sourceB, boolean newFrames) {
        int w = s.blocksX * OpticalFlowMath.GLITCH_BLOCK, h = s.blocksY * OpticalFlowMath.GLITCH_BLOCK;
        if (newFrames) {
            GLES20.glUseProgram(lumaProgram);
            GLES20.glUniform1i(uLSrc, 0);
            GLES20.glUniform1f(uLStep, 1f / w);
            for (int i = 0; i < 2; i++) {
                GLES20.glUniform1i(uLBox, 1);
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.lumaFbo[i]);
                GLES20.glViewport(0, 0, w, h);
                bind(0, i == 0 ? sourceA : sourceB);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
                GLES20.glUniform1i(uLBox, 8);
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.smallFbo[i]);
                GLES20.glViewport(0, 0, w / 8, h / 8);
                bind(0, s.luma[i]);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            }
        }
        boolean isMirror = (look & MIRROR) != 0;
        int method = look & ~MIRROR;
        if (method >= FOLLOWS) {
            searchInWaves(s, method, isMirror, pairId);
            return;
        }
        GLES20.glUseProgram(searchProgram);
        GLES20.glUniform1i(uSCur, 0);
        GLES20.glUniform1i(uSRef, 1);
        GLES20.glUniform1i(uSSmallCur, 2);
        GLES20.glUniform1i(uSSmallRef, 3);
        GLES20.glUniform2i(uSBlocks, s.blocksX, s.blocksY);
        GLES20.glUniform1i(uSMethod, method);
        GLES20.glUniform1i(uSReach, OpticalFlowMath.GLITCH_REACH);
        GLES20.glUniform1i(uSMirror, isMirror ? 1 : 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.motionFbo);
        int[] box = new int[4];
        GLES20.glGetIntegerv(GLES20.GL_SCISSOR_BOX, box, 0);
        for (int forward = 0; forward < (isMirror ? 1 : 2); forward++) {          // 0: B's blocks in A, 1: A's blocks in B
            int cur = isMirror ? 0 : 1 - forward;
            GLES20.glUniform1i(uSRow, forward * s.blocksY);
            GLES20.glViewport(0, forward * s.blocksY, s.blocksX, s.blocksY);
            bind(0, s.luma[cur]);
            bind(1, s.luma[1 - cur]);
            bind(2, s.small[cur]);
            bind(3, s.small[1 - cur]);
            // In strips, handed over one by one: a phone's GPU may give up on (or freeze the screen for) one draw that takes long.
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
            int strip = method == 0 ? 4 : 24;
            for (int y = 0; y < s.blocksY; y += strip) {
                GLES20.glScissor(0, forward * s.blocksY + y, s.blocksX, Math.min(strip, s.blocksY - y));
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
                GLES20.glFlush();
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        }
        GLES20.glScissor(box[0], box[1], box[2], box[3]);
    }

    /** The searches in which a block starts from what its neighbours found: one diagonal of blocks after the other, both directions at once. */
    private void searchInWaves(State s, int method, boolean isMirror, long pairId) {
        if (s.waves == null) {
            s.waves = new int[4];
            s.waveFbos = new int[4];
            for (int i = 0; i < 4; i++) {
                s.waves[i] = texture(GLES30.GL_RGBA16F, s.blocksX, s.blocksY * 2);
                s.waveFbos[i] = OpticalFlowGl.fboFor(s.motion);
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.waveFbos[i]);
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1, GLES20.GL_TEXTURE_2D, s.waves[i], 0);
                GLES30.glDrawBuffers(2, new int[]{GLES20.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1}, 0);
            }
            s.box = new int[2];
            s.boxFbo = new int[2];
            for (int i = 0; i < 2; i++) {
                s.box[i] = texture(GLES30.GL_RGBA8, s.blocksX * OpticalFlowMath.GLITCH_BLOCK, s.blocksY * OpticalFlowMath.GLITCH_BLOCK);
                s.boxFbo[i] = OpticalFlowGl.fboFor(s.box[i]);
            }
        }
        if (s.boxPair != pairId) {
            GLES20.glUseProgram(lumaProgram);
            GLES20.glUniform1i(uLSrc, 0);
            GLES20.glUniform1i(uLBox, 0);
            GLES20.glViewport(0, 0, s.blocksX * OpticalFlowMath.GLITCH_BLOCK, s.blocksY * OpticalFlowMath.GLITCH_BLOCK);
            for (int i = 0; i < 2; i++) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.boxFbo[i]);
                bind(0, s.luma[i]);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            }
            s.boxPair = pairId;
        }
        GLES20.glUseProgram(waveProgram);
        GLES20.glUniform1i(uWCur, 0);
        GLES20.glUniform1i(uWRef, 1);
        GLES20.glUniform1i(uWBefore, 2);
        GLES20.glUniform1i(uWBefore2, 3);
        GLES20.glUniform1i(uWBefore3, 4);
        GLES20.glUniform1i(uWCurBox, 5);
        GLES20.glUniform1i(uWRefBox, 6);
        GLES20.glUniform1i(uWMethod, method);
        GLES20.glUniform2i(uWBlocks, s.blocksX, s.blocksY);
        GLES20.glUniform1i(uWReach, OpticalFlowMath.GLITCH_REACH);
        GLES20.glUniform1i(uWMirror, isMirror ? 1 : 0);
        int waves = OpticalFlowMath.glitchWaves(s.blocksX, s.blocksY);
        for (int wave = 0; wave < waves; wave++) {
            int[] rows = OpticalFlowMath.glitchWaveRows(wave, s.blocksX, s.blocksY);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, s.waveFbos[wave % 4]);
            GLES20.glUniform1i(uWWave, wave);
            GLES20.glUniform1i(uWFirst, rows[0]);
            bind(2, s.waves[(wave + 3) % 4]);
            bind(3, s.waves[(wave + 2) % 4]);
            bind(4, s.waves[(wave + 1) % 4]);
            for (int forward = 0; forward < (isMirror ? 1 : 2); forward++) {
                int cur = isMirror ? 0 : 1 - forward;
                GLES20.glUniform1i(uWRow, forward * s.blocksY);
                GLES20.glViewport(0, forward * s.blocksY, s.blocksX, s.blocksY);
                bind(0, s.luma[cur]);
                bind(1, s.luma[1 - cur]);
                bind(5, s.box[cur]);
                bind(6, s.box[1 - cur]);
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, rows[1]);
            }
            if (wave % (method > FOLLOWS ? 2 : 16) == 0) GLES20.glFlush();     // handed over in parts, like the strips of the other searches
        }
    }

    private static void bind(int unit, int texture) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
    }

    private static int texture(int internalFormat, int w, int h) {
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, internalFormat, w, h);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return tex[0];
    }

    void close() {
        if (lumaProgram != 0) GLES20.glDeleteProgram(lumaProgram);
        if (searchProgram != 0) GLES20.glDeleteProgram(searchProgram);
        if (waveProgram != 0) GLES20.glDeleteProgram(waveProgram);
        if (fitProgram != 0) GLES20.glDeleteProgram(fitProgram);
        if (blocksProgram != 0) GLES20.glDeleteProgram(blocksProgram);
        if (resolveProgram != 0) GLES20.glDeleteProgram(resolveProgram);
        lumaProgram = searchProgram = waveProgram = fitProgram = blocksProgram = resolveProgram = 0;
    }
}

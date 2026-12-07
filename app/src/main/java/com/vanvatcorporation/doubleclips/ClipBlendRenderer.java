package com.vanvatcorporation.doubleclips;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Clip blend modes on the GPU (GLES 2.0), shared by the preview ({@link PreviewEngine}) and the export
 * ({@link OpenGLEditNative}). Same maths and the same mode ids as Desktop's GlCompositor (BLEND_FRAGMENT_SHADER) and iOS's
 * compositor: see {@link ClipBlendMode}.
 * <p>
 * Use: {@link #beginLayer} binds a transparent full-frame layer (premultiplied alpha: the clip keeps its true opacity);
 * the caller draws the finished clip into it the way it would onto the frame (blur / post passes included, they finish on
 * {@link #layerFramebuffer()}); {@link #composite} then copies what the frame holds into a backdrop texture and writes
 * {@code (1 - a) * backdrop + a * blend(backdrop, clip)} over the whole frame. One instance per GL context.
 */
public final class ClipBlendRenderer {

    private static final String VERTEX =
            "attribute vec2 aPos;\n" +
            "varying vec2 vUV;\n" +
            "void main() {\n" +
            "    gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "    vUV = aPos * 0.5 + 0.5;\n" +
            "}\n";

    // 0 normal, 1 multiply, 2 screen, 3 overlay, 4 darken, 5 lighten, 6 colorDodge, 7 colorBurn, 8 softLight,
    // 9 hardLight, 10 difference, 11 exclusion, 12 add, 13 hue, 14 saturation, 15 color, 16 luminosity.
    private static final String FRAGMENT =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "precision highp float;\n" +
            "#else\n" +
            "precision mediump float;\n" +
            "#endif\n" +
            "varying vec2 vUV;\n" +
            "uniform sampler2D uLayer;\n" +
            "uniform sampler2D uBackdrop;\n" +
            "uniform int uMode;\n" +
            "float lum(vec3 c) { return dot(c, vec3(0.3, 0.59, 0.11)); }\n" +
            "float sat(vec3 c) { return max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b); }\n" +
            "vec3 clipColor(vec3 c) {\n" +
            "    float l = lum(c);\n" +
            "    float n = min(min(c.r, c.g), c.b);\n" +
            "    float x = max(max(c.r, c.g), c.b);\n" +
            "    if (n < 0.0) c = l + (c - l) * l / (l - n);\n" +
            "    if (x > 1.0) c = l + (c - l) * (1.0 - l) / (x - l);\n" +
            "    return c;\n" +
            "}\n" +
            "vec3 setLum(vec3 c, float l) { return clipColor(c + (l - lum(c))); }\n" +
            "vec3 setSat(vec3 c, float s) {\n" +
            "    float mx = max(max(c.r, c.g), c.b);\n" +
            "    float mn = min(min(c.r, c.g), c.b);\n" +
            "    return mx > mn ? (c - mn) * s / (mx - mn) : vec3(0.0);\n" +
            "}\n" +
            "float hardLight(float cb, float cs) {\n" +
            "    return cs <= 0.5 ? cb * 2.0 * cs : cb + (2.0 * cs - 1.0) - cb * (2.0 * cs - 1.0);\n" +
            "}\n" +
            "float channel(int mode, float cb, float cs) {\n" +
            "    if (mode == 1) return cb * cs;\n" +
            "    if (mode == 2) return cb + cs - cb * cs;\n" +
            "    if (mode == 3) return hardLight(cs, cb);\n" +
            "    if (mode == 4) return min(cb, cs);\n" +
            "    if (mode == 5) return max(cb, cs);\n" +
            "    if (mode == 6) return cb == 0.0 ? 0.0 : (cs >= 1.0 ? 1.0 : min(1.0, cb / (1.0 - cs)));\n" +
            "    if (mode == 7) return cb >= 1.0 ? 1.0 : (cs <= 0.0 ? 0.0 : 1.0 - min(1.0, (1.0 - cb) / cs));\n" +
            "    if (mode == 8) {\n" +
            "        if (cs <= 0.5) return cb - (1.0 - 2.0 * cs) * cb * (1.0 - cb);\n" +
            "        float d = cb <= 0.25 ? ((16.0 * cb - 12.0) * cb + 4.0) * cb : sqrt(cb);\n" +
            "        return cb + (2.0 * cs - 1.0) * (d - cb);\n" +
            "    }\n" +
            "    if (mode == 9) return hardLight(cb, cs);\n" +
            "    if (mode == 10) return abs(cb - cs);\n" +
            "    if (mode == 11) return cb + cs - 2.0 * cb * cs;\n" +
            "    return cs;\n" +
            "}\n" +
            "void main() {\n" +
            "    vec4 layer = texture2D(uLayer, vUV);\n" +          // premultiplied
            "    vec3 cb = texture2D(uBackdrop, vUV).rgb;\n" +
            "    float a = layer.a;\n" +
            "    if (a <= 0.0) { gl_FragColor = vec4(cb, 1.0); return; }\n" +
            "    vec3 cs = clamp(layer.rgb / a, 0.0, 1.0);\n" +
            "    vec3 result;\n" +
            "    if (uMode == 12) {\n" +
            "        result = min(cb + layer.rgb, vec3(1.0));\n" +
            "    } else {\n" +
            "        vec3 b;\n" +
            "        if (uMode == 13) b = setLum(setSat(cs, sat(cb)), lum(cb));\n" +
            "        else if (uMode == 14) b = setLum(setSat(cb, sat(cs)), lum(cb));\n" +
            "        else if (uMode == 15) b = setLum(cs, lum(cb));\n" +
            "        else if (uMode == 16) b = setLum(cb, lum(cs));\n" +
            "        else if (uMode == 0) b = cs;\n" +
            "        else b = vec3(channel(uMode, cb.r, cs.r), channel(uMode, cb.g, cs.g), channel(uMode, cb.b, cs.b));\n" +
            "        result = (1.0 - a) * cb + a * b;\n" +
            "    }\n" +
            "    gl_FragColor = vec4(result, 1.0);\n" +
            "}\n";

    private int program, aPos, uLayer, uBackdrop, uMode;
    private FloatBuffer quad;
    private int width, height;
    private int layerFbo, layerTex, backdropTex;

    /**
     * Binds the clip's layer (sized {@code w x h}, transparent) and sets the blend function that keeps true alpha in it.
     * Returns the layer's framebuffer: the caller's "screen" until {@link #composite}.
     */
    public int beginLayer(int w, int h) {
        ensure(w, h);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, layerFbo);
        GLES20.glViewport(0, 0, w, h);
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        return layerFbo;
    }

    public int layerFramebuffer() {
        return layerFbo;
    }

    public int layerTexture() {
        return layerTex;
    }

    /** The layer drawn since {@link #beginLayer} goes onto {@code frameFbo} by {@code mode}. */
    public void composite(int frameFbo, int mode) {
        compositeTexture(frameFbo, layerTex, mode, width, height);
    }

    /**
     * Any premultiplied full-frame layer texture (a clip-with-its-own-effect layer, a transition's result) goes onto
     * {@code frameFbo} by {@code mode}. Leaves the frame bound with the normal "over" blending on.
     */
    public void compositeTexture(int frameFbo, int texture, int mode, int w, int h) {
        ensure(w, h);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frameFbo);
        GLES20.glViewport(0, 0, width, height);
        // What the frame holds now is the backdrop (RGB: a window / encoder surface may have no alpha to copy).
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTex);
        GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);

        GLES20.glDisable(GLES20.GL_BLEND);                  // the shader writes the finished, opaque pixel
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glUniform1i(uLayer, 0);
        GLES20.glUniform1i(uBackdrop, 1);
        GLES20.glUniform1i(uMode, mode);
        quad.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);         // unit 0 active: the clip shaders assume it
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void ensure(int w, int h) {
        if (program == 0) {
            program = link(VERTEX, FRAGMENT);
            aPos = GLES20.glGetAttribLocation(program, "aPos");
            uLayer = GLES20.glGetUniformLocation(program, "uLayer");
            uBackdrop = GLES20.glGetUniformLocation(program, "uBackdrop");
            uMode = GLES20.glGetUniformLocation(program, "uMode");
            float[] v = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
            quad = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(v).position(0);
        }
        if (w == width && h == height && layerFbo != 0) return;
        releaseTargets();
        width = w;
        height = h;
        int[] ids = new int[2];
        GLES20.glGenTextures(2, ids, 0);
        layerTex = ids[0];
        backdropTex = ids[1];
        texture(layerTex, GLES20.GL_RGBA, w, h);
        texture(backdropTex, GLES20.GL_RGB, w, h);
        int[] fb = new int[1];
        GLES20.glGenFramebuffers(1, fb, 0);
        layerFbo = fb[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, layerFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, layerTex, 0);
    }

    private static void texture(int id, int format, int w, int h) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private static int link(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs), f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new RuntimeException("Blend shader link failed: " + log);
        }
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
        return p;
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("Blend shader compile failed: " + log);
        }
        return s;
    }

    private void releaseTargets() {
        if (layerFbo != 0) GLES20.glDeleteFramebuffers(1, new int[]{layerFbo}, 0);
        if (layerTex != 0 || backdropTex != 0) GLES20.glDeleteTextures(2, new int[]{layerTex, backdropTex}, 0);
        layerFbo = layerTex = backdropTex = 0;
    }

    /** GL thread, with the context current. */
    public void release() {
        releaseTargets();
        if (program != 0) GLES20.glDeleteProgram(program);
        program = 0;
        width = height = 0;
    }
}

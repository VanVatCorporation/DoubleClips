package com.vanvatcorporation.doubleclips.assets;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.vanvatcorporation.drivekit.AssetKind;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * The small picture sent with a post (desktop and iOS: AssetPreviewMaker): a JPEG of at most 200 KB that stands for the asset in the
 * Assets tab. The image itself, a frame of a video, or a sample line in a font. Audio, effects and packs have no picture (the tab then
 * shows the kind's icon). Every method does file work: call it off the main thread. They return null instead of throwing.
 */
public final class AssetPreviewMaker {
    private AssetPreviewMaker() { }

    /** The server refuses a larger preview. */
    public static final int MAX_BYTES = 200_000;
    private static final int EDGE = 640;

    /** The picture for a file of this kind, or null when the kind has none or the file can't give one. */
    public static byte[] jpegFor(File file, AssetKind kind) {
        try {
            switch (kind) {
                case IMAGE: return encode(decodeFile(file));
                case VIDEO: return encode(videoFrame(file));
                case FONT: return encode(fontSample(file));
                case PACKAGE: return encode(packageCard(new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8)));
                case PRESET: return encode(presetCard(com.vanvatcorporation.doubleclips.ClipPresetLibrary.read(file)));
                default: return null;
            }
        } catch (RuntimeException | OutOfMemoryError | IOException | com.vanvatcorporation.doubleclips.ClipPreset.PresetException e) {
            return null;
        }
    }

    /** The preview picture (JPEG, under the post limit) of a package draft, or null. */
    public static byte[] jpegForPackage(String json) {
        try {
            return encode(packageCard(json));
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    /** A picture the user chose for it (any image the phone can read), shrunk to fit. */
    public static byte[] jpegFromPicture(Context context, Uri picture) {
        try (InputStream in = context.getContentResolver().openInputStream(picture)) {
            if (in == null) return null;
            // read once into memory (a picture, not a video): the bounds pass and the decode pass both need the bytes
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) bytes.write(buffer, 0, n);
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight);
            return encode(BitmapFactory.decodeByteArray(data, 0, data.length, options));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    // ---- sources -----------------------------------------------------------------------------------------

    private static int sampleFor(int w, int h) {
        int sample = 1;
        while (Math.max(w, h) / (sample * 2) >= EDGE) sample *= 2;
        return sample;
    }

    private static Bitmap decodeFile(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight);
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    /** A frame about a second in (the very first frame is often black), or the first frame of a clip shorter than that. */
    private static Bitmap videoFrame(File video) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(video.getAbsolutePath());
            Bitmap frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            return frame != null ? frame : retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException ignored) { /* nothing more to free */ }
        }
    }

    /** "Aa Bb / 0123456789 ABC xyz" in the font, on a plain card. */
    private static Bitmap fontSample(File fontFile) {
        Typeface face;
        try {
            face = Typeface.createFromFile(fontFile);
        } catch (RuntimeException e) {
            return null;
        }
        Bitmap img = Bitmap.createBitmap(EDGE, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(img);
        canvas.drawColor(Color.rgb(247, 247, 247));
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(face);
        paint.setColor(Color.BLACK);
        paint.setTextSize(120f);
        canvas.drawText("Aa Bb", 36, 170, paint);
        paint.setColor(Color.DKGRAY);
        paint.setTextSize(44f);
        canvas.drawText("0123456789 ABC xyz", 36, 290, paint);
        return img;
    }

    /** A package has no picture of its own: a card with its name and what it holds (the same idea as the font sample line). */
    static Bitmap packageCard(String json) {
        try {
            String name = com.vanvatcorporation.doubleclips.CreatorProject.meta(json, "name");
            String author = com.vanvatcorporation.doubleclips.CreatorProject.meta(json, "author");
            java.util.List<com.vanvatcorporation.doubleclips.CreatorProject.Item> items = com.vanvatcorporation.doubleclips.CreatorProject.items(json);
            String[] sections = com.vanvatcorporation.doubleclips.CreatorProject.SECTIONS;
            int[] counts = new int[sections.length];
            for (com.vanvatcorporation.doubleclips.CreatorProject.Item it : items) for (int i = 0; i < counts.length; i++) if (sections[i].equals(it.section)) counts[i]++;
            Bitmap img = Bitmap.createBitmap(EDGE, 360, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(img);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new android.graphics.LinearGradient(0, 0, EDGE, 360, Color.rgb(38, 32, 92), Color.rgb(168, 62, 140), android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, EDGE, 360, paint);
            paint.setShader(null);
            paint.setColor(Color.argb(40, 255, 255, 255));
            canvas.drawRoundRect(36, 36, 124, 124, 24, 24, paint);
            paint.setColor(Color.WHITE);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(54f);
            canvas.drawText("{ }", 54, 100, paint);
            paint.setTextSize(40f);
            canvas.drawText(fit(paint, name.isEmpty() ? "Package" : name, EDGE - 72), 36, 188, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(24f);
            paint.setColor(Color.argb(210, 255, 255, 255));
            String[] labels = {"animation", "effect", "transition", "text animation"};
            StringBuilder what = new StringBuilder();
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] == 0) continue;
                if (what.length() > 0) what.append("  \u00b7  ");
                what.append(counts[i]).append(' ').append(labels[i]).append(counts[i] == 1 ? "" : "s");
            }
            canvas.drawText(fit(paint, what.toString(), EDGE - 72), 36, 232, paint);
            paint.setTextSize(20f);
            paint.setColor(Color.argb(170, 255, 255, 255));
            StringBuilder names = new StringBuilder();
            for (com.vanvatcorporation.doubleclips.CreatorProject.Item it : items) {
                if (it.name.isEmpty()) continue;
                if (names.length() > 0) names.append(", ");
                names.append(it.name);
                if (names.length() > 90) break;
            }
            canvas.drawText(fit(paint, names.toString(), EDGE - 72), 36, 276, paint);
            if (!author.isEmpty()) canvas.drawText(fit(paint, "by " + author, EDGE - 72), 36, 312, paint);
            return img;
        } catch (Exception e) {
            return null;
        }
    }

    /** A clip preset's card: the words of its text in their colour (else its name), and what it holds. */
    private static Bitmap presetCard(com.vanvatcorporation.doubleclips.ClipPreset preset) {
        boolean dark = preset.hasDarkWords();      // dark words: a light card
        Bitmap img = Bitmap.createBitmap(EDGE, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(img);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new android.graphics.LinearGradient(0, 0, EDGE, 360, dark ? Color.rgb(244, 246, 250) : Color.rgb(20, 28, 48), dark ? Color.rgb(176, 214, 222) : Color.rgb(30, 112, 128), android.graphics.Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, EDGE, 360, paint);
        paint.setShader(null);
        String words = preset.words().split("\n")[0], title = words.isEmpty() ? preset.name : words;
        paint.setColor(preset.wordsColor().isEmpty() ? Color.WHITE : Color.parseColor(preset.wordsColor().substring(0, 7)));
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(64f);
        float width = paint.measureText(title);
        if (width > EDGE - 72) paint.setTextSize(Math.max(28f, 64f * (EDGE - 72) / width));
        title = fit(paint, title, EDGE - 72);
        canvas.drawText(title, (EDGE - paint.measureText(title)) / 2, 190, paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(24f);
        paint.setColor(dark ? Color.argb(170, 0, 0, 0) : Color.argb(200, 255, 255, 255));
        int n = preset.clips().size();
        canvas.drawText(I18n.t("Clip preset") + "  \u00b7  " + I18n.f(n == 1 ? "%d clip" : "%d clips", n) + String.format(java.util.Locale.ROOT, "  \u00b7  %.1fs", preset.seconds()), 36, 316, paint);
        return img;
    }

    private static String fit(Paint paint, String text, int width) {
        if (paint.measureText(text) <= width) return text;
        String t = text;
        while (t.length() > 1 && paint.measureText(t + "\u2026") > width) t = t.substring(0, t.length() - 1);
        return t + "\u2026";
    }

    // ---- JPEG under the cap ------------------------------------------------------------------------------

    /** Shrunk to 640 px on the long side, then JPEG: the quality steps down, then the picture gets smaller, until it fits 200 KB. */
    private static byte[] encode(Bitmap source) {
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
        Bitmap img = scaled(source, Math.min(1.0, (double) EDGE / Math.max(source.getWidth(), source.getHeight())));
        for (int round = 0; round < 4; round++) {
            for (int quality : new int[]{82, 65, 50, 35}) {
                byte[] out = jpeg(img, quality);
                if (out != null && out.length <= MAX_BYTES) return out;
            }
            img = scaled(img, 0.75);
        }
        return null;
    }

    /** An opaque copy at this scale (JPEG has no transparency: a transparent PNG gets a white background). */
    private static Bitmap scaled(Bitmap src, double scale) {
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        canvas.drawBitmap(src, new android.graphics.Rect(0, 0, src.getWidth(), src.getHeight()), new android.graphics.Rect(0, 0, w, h), paint);
        return out;
    }

    private static byte[] jpeg(Bitmap img, int quality) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        return img.compress(Bitmap.CompressFormat.JPEG, quality, bytes) ? bytes.toByteArray() : null;
    }
}

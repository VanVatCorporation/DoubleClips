package com.vanvatcorporation.doubleclips.helper;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import com.vanvatcorporation.doubleclips.R;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * The round picture of a person, by username: the first letter on a colour of their own at once, then their picture when they have
 * one. Rows are recycled while a picture loads, so it is only shown when the view still wants that person.
 */
public final class CreatorAvatars {
    private CreatorAvatars() { }

    private static final int SIZE = 256;
    private static final int[] COLORS = {0xFF5B8DEF, 0xFF9B6BDF, 0xFFE0679B, 0xFFE3794F, 0xFFC79A2B, 0xFF4FA564, 0xFF2FA3A8, 0xFF6C7A89};
    private static final OkHttpClient HTTP = new OkHttpClient();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    /** People without a picture: not asked again until the app restarts. */
    private static final Set<String> NONE = Collections.synchronizedSet(new HashSet<>());

    public static void load(ImageView view, String username) {
        final String key = CreatorApi.key(username);
        view.setTag(R.id.creator_avatar_of, key);
        Bitmap cached = CACHE.get(key);
        if (cached != null) { view.setImageBitmap(cached); return; }
        view.setImageDrawable(new Letter(username));
        if (key.isEmpty() || NONE.contains(key)) return;
        POOL.execute(() -> {
            Bitmap again = CACHE.get(key);           // several rows of the same person ask together
            final Bitmap bitmap = again != null ? again : NONE.contains(key) ? null : fetch(username, key);
            if (bitmap == null) return;
            CACHE.put(key, bitmap);
            MAIN.post(() -> { if (key.equals(view.getTag(R.id.creator_avatar_of))) view.setImageBitmap(bitmap); });
        });
    }

    private static Bitmap fetch(String username, String key) {
        try (Response r = HTTP.newCall(new Request.Builder().url(CreatorApi.avatarUrl(username)).build()).execute()) {
            if (r.code() == 404) NONE.add(key);
            if (!r.isSuccessful() || r.body() == null) return null;
            byte[] bytes = r.body().bytes();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= SIZE) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The first letter, centred, on a colour that is always the same for the same person. */
    private static final class Letter extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String letter;
        private final int color;

        Letter(String username) {
            String name = username == null ? "" : username.trim();
            letter = name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
            color = COLORS[Math.floorMod(CreatorApi.key(username).hashCode(), COLORS.length)];
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            canvas.save();
            canvas.clipRect(b);
            canvas.drawColor(color);
            paint.setColor(Color.WHITE);
            paint.setTextSize(b.height() * 0.45f);
            canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() - (paint.ascent() + paint.descent()) / 2f, paint);
            canvas.restore();
        }

        // a size, so centerCrop has something to scale and round views can draw it
        @Override public int getIntrinsicWidth() { return SIZE; }
        @Override public int getIntrinsicHeight() { return SIZE; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}

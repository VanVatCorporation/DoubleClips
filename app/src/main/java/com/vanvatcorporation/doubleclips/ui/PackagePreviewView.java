package com.vanvatcorporation.doubleclips.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.ClipAnimationLoader;
import com.vanvatcorporation.doubleclips.PackageDraftPreview;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.StyleTileRenderer;

/**
 * The small looping preview in the package editor (desktop: PackagePreviewPane, iOS: PackagePreviewView). The selected item plays on
 * stand-in clips drawn by the same shaders as the editor and the export ({@link StyleTileRenderer}); it is only a draft in the
 * registries ({@link PackageDraftPreview}), so nothing is installed and no picker lists it.
 */
public final class PackagePreviewView extends LinearLayout {

    private static final int W = 640, H = 360, FPS = 24, STEPS = 1000;

    private final ImageView picture;
    private final TextView message;
    private final ImageButton play;
    private final SeekBar seek;
    private final StyleTileRenderer renderer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private StyleTileRenderer.Scene scene;
    private boolean playing = true, running, busy, again, closed;
    private float position;
    private long last;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            if (scene != null && playing) {
                if (last != 0) position = (position + Math.min(now - last, 100) / 1000f / scene.seconds()) % 1f;
                seek.setProgress(Math.round(position * STEPS));
                draw();
            }
            last = now;
            handler.postDelayed(this, 1000L / FPS);
        }
    };

    public PackagePreviewView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        renderer = new StyleTileRenderer(context, W, H);
        float density = getResources().getDisplayMetrics().density;
        FrameLayout screen = new FrameLayout(context);
        screen.setBackgroundColor(0xFF121214);
        picture = new ImageView(context);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        screen.addView(picture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        message = new TextView(context);
        message.setTextColor(0xFFC8C8CE);
        message.setGravity(Gravity.CENTER);
        message.setText(R.string.creator_preview_empty);
        screen.addView(message, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        addView(screen, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(180 * density)));

        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        play = new ImageButton(context);
        play.setBackground(null);
        play.setOnClickListener(v -> setPlaying(!playing));
        int touch = Math.round(48 * density);
        bar.addView(play, new LayoutParams(touch, touch));
        seek = new SeekBar(context);
        seek.setMax(STEPS);
        seek.setContentDescription(context.getString(R.string.creator_preview_position));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                position = Math.min(progress / (float) STEPS, 0.9999f);
                draw();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { setPlaying(false); }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        bar.addView(seek, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        addView(bar);
        setPlaying(true);
    }

    private void setPlaying(boolean on) {
        playing = on;
        play.setImageResource(on ? R.drawable.baseline_pause_circle_24 : R.drawable.baseline_play_circle_24);
        play.setContentDescription(getContext().getString(on ? R.string.creator_preview_pause : R.string.creator_preview_play));
    }

    /** Follows the screen: no frames are drawn while it is not shown. */
    public void setRunning(boolean on) {
        if (running == on) return;
        running = on;
        last = 0;
        handler.removeCallbacks(tick);
        if (on) handler.post(tick);
    }

    /** Nothing is selected. */
    public void clear() {
        scene = null;
        picture.setImageBitmap(null);
        message.setText(R.string.creator_preview_empty);
    }

    /** Shows this text as an item of the draft. Throws the parser's message and keeps the last good picture when it can't be read. */
    public void show(String draft, String section, String itemText) throws ClipAnimationLoader.FormatException {
        ClipAnimationAssets.loadAll(getContext());      // no-op after the first call; a text animation may name a built-in one
        scene = renderer.draftScene(PackageDraftPreview.load(draft, section, itemText), getContext().getString(R.string.creator_preview_text));
        draw();
    }

    private void draw() {
        if (closed || scene == null) return;
        if (busy) { again = true; return; }
        busy = true;
        final StyleTileRenderer.Scene shown = scene;
        renderer.draftFrame(shown, position * shown.seconds(), bitmap -> {
            busy = false;
            if (closed) return;
            if (scene != null) {
                if (bitmap != null) { picture.setImageBitmap(bitmap); message.setText(""); }
                else message.setText(R.string.creator_preview_unavailable);
            }
            if (again) { again = false; draw(); }
        });
    }

    public void close() {
        closed = true;
        setRunning(false);
        renderer.close();
    }
}

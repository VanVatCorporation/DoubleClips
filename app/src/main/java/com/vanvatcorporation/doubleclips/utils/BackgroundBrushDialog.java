package com.vanvatcorporation.doubleclips.utils;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.helper.IOHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Remove Background's brush: the clip's own picture (the frame at the playhead, for a video) and the user paints over it: RED where
 * the picture must go, GREEN where it must stay. The strokes are saved as a PNG next to the cut-out
 * ({@link BackgroundRemover#strokesFile}) and laid over the whole clip by the finish step ({@link MaskEdge}), so for a video they
 * hold for every frame: ideal for a still camera and a subject that doesn't move across the painted spots.
 */
public final class BackgroundBrushDialog {
    private BackgroundBrushDialog() {}

    public interface Done {
        /** {@code changed}: the strokes were saved or removed, so the cut-out must be finished again. */
        void onDone(boolean changed);
    }

    private static final int SAVE_EDGE = 1024;
    private static final int SHOW_EDGE = 1600;

    private static final class Stroke {
        final boolean erase;
        final float size; // fraction of the picture's width
        final List<float[]> points = new ArrayList<>(); // fractions of width / height
        Stroke(boolean erase, float size) { this.erase = erase; this.size = size; }
    }

    public static void show(Activity activity, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, double timeInSource, Done done) {
        final Dialog dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        final BrushView view = new BrushView(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#202020"));
        int pad = (int) (12 * activity.getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        RadioGroup tool = new RadioGroup(activity);
        tool.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton erase = new RadioButton(activity);
        erase.setId(View.generateViewId());
        erase.setText(R.string.brush_erase);
        erase.setTextColor(Color.WHITE);
        RadioButton keep = new RadioButton(activity);
        keep.setId(View.generateViewId());
        keep.setText(R.string.brush_keep);
        keep.setTextColor(Color.WHITE);
        tool.addView(erase);
        tool.addView(keep);
        erase.setChecked(true);
        tool.setOnCheckedChangeListener((group, id) -> view.erase = id == erase.getId());
        root.addView(tool);

        LinearLayout sizeRow = new LinearLayout(activity);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView sizeLabel = new TextView(activity);
        sizeLabel.setText(R.string.brush_size);
        sizeLabel.setTextColor(Color.WHITE);
        SeekBar size = new SeekBar(activity);
        size.setMax(24);
        size.setProgress(5);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { view.sizeFraction = (progress + 1) / 100f; }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        sizeRow.addView(sizeLabel);
        sizeRow.addView(size, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        CheckBox cut = new CheckBox(activity);
        cut.setText(R.string.brush_show_cutout);
        cut.setTextColor(Color.WHITE);
        cut.setOnCheckedChangeListener((b, checked) -> view.setShowCut(checked));
        sizeRow.addView(cut);
        root.addView(sizeRow);

        root.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = new TextView(activity);
        hint.setText(R.string.brush_hint);
        hint.setTextColor(Color.LTGRAY);
        hint.setTextSize(12);
        root.addView(hint);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        Button undo = new Button(activity);
        undo.setText(R.string.brush_undo);
        undo.setOnClickListener(v -> view.undo());
        Button clear = new Button(activity);
        clear.setText(R.string.brush_clear);
        clear.setOnClickListener(v -> view.clearAll());
        Button cancel = new Button(activity);
        cancel.setText(android.R.string.cancel);
        cancel.setOnClickListener(v -> dialog.dismiss());
        Button apply = new Button(activity);
        apply.setText(R.string.brush_apply);
        apply.setOnClickListener(v -> {
            boolean changed = view.save(clip, data);
            dialog.dismiss();
            done.onDone(changed);
        });
        buttons.addView(undo);
        buttons.addView(clear);
        buttons.addView(cancel);
        buttons.addView(apply);
        root.addView(buttons);

        dialog.setContentView(root);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        view.load(activity, clip, data, timeInSource);
    }

    private static final class BrushView extends View {
        boolean erase = true;
        float sizeFraction = 0.06f;
        private Bitmap picture, cutPicture, base;
        private boolean showCut;
        private final List<Stroke> strokes = new ArrayList<>();
        private Stroke current;
        private final Paint pictureP = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkerA = new Paint(), checkerB = new Paint();
        private final RectF dest = new RectF();
        private EditingActivity.Clip clip;
        private MainAreaScreen.ProjectData data;
        private double timeInSource;

        BrushView(Context context) {
            super(context);
            strokeP.setStyle(Paint.Style.STROKE);
            strokeP.setStrokeCap(Paint.Cap.ROUND);
            strokeP.setStrokeJoin(Paint.Join.ROUND);
            checkerA.setColor(Color.parseColor("#555555"));
            checkerB.setColor(Color.parseColor("#777777"));
        }

        void load(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, double timeInSource) {
            this.clip = clip;
            this.data = data;
            this.timeInSource = timeInSource;
            new Thread(() -> {
                try {
                    Bitmap frame = readFrame(context, clip.getAbsolutePath(data), clip.type == EditingActivity.ClipType.VIDEO);
                    File saved = BackgroundRemover.strokesFile(clip, data);
                    Bitmap before = saved.isFile() ? BitmapFactory.decodeFile(saved.getAbsolutePath()) : null;
                    post(() -> {
                        picture = frame;
                        base = before;
                        invalidate();
                    });
                } catch (Exception ignored) {
                    // the dialog stays empty; Cancel closes it
                }
            }, "brush-picture").start();
        }

        /** The picture (a video's frame at the playhead) no larger than {@link #SHOW_EDGE}. */
        private Bitmap readFrame(Context context, String path, boolean video) throws Exception {
            String file = path;
            if (video) {
                file = new File(context.getCacheDir(), "brush_frame_" + System.nanoTime() + ".png").getAbsolutePath();
                VideoMaskGenerator.frameAt(path, timeInSource, file);
            }
            Bitmap bitmap = BitmapFactory.decodeFile(file);
            if (video) new File(file).delete();
            if (bitmap == null) throw new Exception("unreadable");
            float scale = Math.min(1f, SHOW_EDGE / (float) Math.max(bitmap.getWidth(), bitmap.getHeight()));
            return scale < 1f ? Bitmap.createScaledBitmap(bitmap, Math.round(bitmap.getWidth() * scale), Math.round(bitmap.getHeight() * scale), true) : bitmap;
        }

        void setShowCut(boolean show) {
            showCut = show;
            if (show && cutPicture == null && picture != null) {
                new Thread(() -> {
                    try {
                        Bitmap result = Bitmap.createBitmap(picture.getWidth(), picture.getHeight(), Bitmap.Config.ARGB_8888);
                        if (clip.type == EditingActivity.ClipType.VIDEO) {
                            File mask = new File(VideoMaskGenerator.maskPath(clip, data));
                            if (!mask.isFile()) return;
                            File frame = new File(getContext().getCacheDir(), "brush_mask_" + System.nanoTime() + ".png");
                            VideoMaskGenerator.frameAt(mask.getAbsolutePath(), timeInSource, frame.getAbsolutePath());
                            Bitmap gray = BitmapFactory.decodeFile(frame.getAbsolutePath());
                            frame.delete();
                            if (gray == null) return;
                            Bitmap fitted = Bitmap.createScaledBitmap(gray, picture.getWidth(), picture.getHeight(), true);
                            int w = picture.getWidth(), h = picture.getHeight();
                            int[] px = new int[w * h], mk = new int[w * h];
                            picture.getPixels(px, 0, w, 0, 0, w, h);
                            fitted.getPixels(mk, 0, w, 0, 0, w, h);
                            for (int i = 0; i < px.length; i++) px[i] = (px[i] & 0xFFFFFF) | ((mk[i] & 0xFF) << 24);
                            result.setPixels(px, 0, w, 0, 0, w, h);
                        } else {
                            File cutFile = new File(clip.getCutoutPath(data.getProjectPath()));
                            if (!cutFile.isFile()) return;
                            Bitmap cutBitmap = BitmapFactory.decodeFile(cutFile.getAbsolutePath());
                            if (cutBitmap == null) return;
                            result = Bitmap.createScaledBitmap(cutBitmap, picture.getWidth(), picture.getHeight(), true);
                        }
                        final Bitmap ready = result;
                        post(() -> {
                            cutPicture = ready;
                            invalidate();
                        });
                    } catch (Exception ignored) {
                        // the preview is a convenience
                    }
                }, "brush-cut").start();
            }
            invalidate();
        }

        void undo() {
            if (!strokes.isEmpty()) strokes.remove(strokes.size() - 1);
            invalidate();
        }

        void clearAll() {
            strokes.clear();
            base = null;
            invalidate();
        }

        private void fit() {
            if (picture == null) return;
            float scale = Math.min(getWidth() / (float) picture.getWidth(), getHeight() / (float) picture.getHeight());
            float w = picture.getWidth() * scale, h = picture.getHeight() * scale;
            dest.set((getWidth() - w) / 2f, (getHeight() - h) / 2f, (getWidth() + w) / 2f, (getHeight() + h) / 2f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (picture == null) return;
            fit();
            if (showCut && cutPicture != null) {
                float tile = 24f;
                for (float y = dest.top; y < dest.bottom; y += tile) {
                    for (float x = dest.left; x < dest.right; x += tile) {
                        boolean even = (((int) ((x - dest.left) / tile)) + ((int) ((y - dest.top) / tile))) % 2 == 0;
                        canvas.drawRect(x, y, Math.min(dest.right, x + tile), Math.min(dest.bottom, y + tile), even ? checkerA : checkerB);
                    }
                }
                canvas.drawBitmap(cutPicture, null, dest, pictureP);
            } else {
                canvas.drawBitmap(picture, null, dest, pictureP);
            }
            if (base != null) {
                Paint half = new Paint(Paint.FILTER_BITMAP_FLAG);
                half.setAlpha(140);
                canvas.drawBitmap(base, null, dest, half);
            }
            for (Stroke s : strokes) {
                strokeP.setColor(s.erase ? Color.argb(140, 255, 0, 0) : Color.argb(140, 0, 220, 0));
                strokeP.setStrokeWidth(Math.max(1f, s.size * dest.width()));
                float[] last = null;
                for (float[] p : s.points) {
                    float px = dest.left + p[0] * dest.width(), py = dest.top + p[1] * dest.height();
                    if (last == null) canvas.drawPoint(px, py, strokeP);
                    else canvas.drawLine(dest.left + last[0] * dest.width(), dest.top + last[1] * dest.height(), px, py, strokeP);
                    last = p;
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (picture == null) return false;
            fit();
            float fx = Math.max(0f, Math.min(1f, (e.getX() - dest.left) / dest.width()));
            float fy = Math.max(0f, Math.min(1f, (e.getY() - dest.top) / dest.height()));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    current = new Stroke(erase, sizeFraction);
                    current.points.add(new float[]{fx, fy});
                    strokes.add(current);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (current != null) current.points.add(new float[]{fx, fy});
                    break;
                default:
                    current = null;
            }
            invalidate();
            return true;
        }

        /** Saves the strokes (the old ones and the new); false when nothing changed. */
        boolean save(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
            if (picture == null) return false;
            File file = BackgroundRemover.strokesFile(clip, data);
            if (strokes.isEmpty() && base == null) return file.isFile() && file.delete();
            if (strokes.isEmpty() && base != null && file.isFile()) return false; // nothing new
            float scale = Math.min(1f, SAVE_EDGE / (float) Math.max(picture.getWidth(), picture.getHeight()));
            int w = Math.max(1, Math.round(picture.getWidth() * scale)), h = Math.max(1, Math.round(picture.getHeight() * scale));
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            if (base != null) canvas.drawBitmap(base, null, new RectF(0, 0, w, h), pictureP);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            for (Stroke s : strokes) {
                paint.setColor(s.erase ? Color.RED : Color.GREEN);
                paint.setStrokeWidth(Math.max(1f, s.size * w));
                float[] last = null;
                for (float[] p : s.points) {
                    float px = p[0] * w, py = p[1] * h;
                    if (last == null) canvas.drawPoint(px, py, paint);
                    else canvas.drawLine(last[0] * w, last[1] * h, px, py, paint);
                    last = p;
                }
            }
            IOHelper.saveBitmap(getContext(), out, file.getAbsolutePath());
            out.recycle();
            return true;
        }
    }
}

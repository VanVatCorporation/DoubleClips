package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TemplateGroupEditor;
import com.vanvatcorporation.doubleclips.TemplateGrouping;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Custom group" of a template that is about to be posted (iOS: TemplateCustomGroupView), full screen: every replaceable clip is a
 * tile, numbered like its slot and coloured like its group. Tap tiles to select them, then group them, add them to a group or take
 * them out. The rules are in {@link TemplateGroupEditor}. Done hands the grouping over; Cancel and Back change nothing.
 */
final class TemplateCustomGroupDialog extends Dialog {

    interface OnDone {
        /** @param groups the grouping the author made; null = it is the automatic one again */
        void onDone(String[] groups);
    }

    private static final int THUMB_PX = 320;

    private final float d;
    private final List<TemplateGrouping.Item> items;
    private final List<String> media;
    private final TemplateGroupEditor editor;
    private final OnDone onDone;

    private final Bitmap[] thumbs;
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    private LinearLayout chips;
    private View chipsScroll;
    private TextView selected;
    private Button clearButton, resetButton, groupButton, addButton, ungroupButton;
    private final TileAdapter adapter = new TileAdapter();

    /** @param initial the grouping of an earlier visit, null = automatic */
    TemplateCustomGroupDialog(Activity activity, List<TemplateGrouping.Item> items, List<String> media, String[] initial, OnDone onDone) {
        super(activity, android.R.style.Theme_Material_NoActionBar);
        this.items = items;
        this.media = media;
        this.onDone = onDone;
        this.editor = new TemplateGroupEditor(items, initial);
        this.thumbs = new Bitmap[items.size()];
        this.d = activity.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return Math.round(v * d); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);
        root.setFitsSystemWindows(true);

        // top bar
        FrameLayout top = new FrameLayout(getContext());
        top.setBackgroundColor(0xFF1E1E1E);
        Button cancel = textButton(R.string.cancel);
        cancel.setOnClickListener(v -> dismiss());
        top.addView(cancel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        TextView title = text(17, Color.WHITE);
        title.setText(R.string.custom_group);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        Button done = textButton(R.string.done);
        done.setTypeface(null, Typeface.BOLD);
        done.setOnClickListener(v -> {
            onDone.onDone(editor.isAutomatic() ? null : editor.labels());
            dismiss();
        });
        top.addView(done, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        TextView hint = text(13, 0xFFAAAAAA);
        hint.setText(R.string.custom_group_hint);
        hint.setPadding(dp(16), dp(12), dp(16), dp(8));
        root.addView(hint);

        HorizontalScrollView scroll = new HorizontalScrollView(getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(getContext());
        chips.setPadding(dp(16), 0, dp(8), dp(8));
        scroll.addView(chips);
        chipsScroll = scroll;
        root.addView(scroll);

        GridView grid = new GridView(getContext());
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(96));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(10));
        grid.setVerticalSpacing(dp(10));
        grid.setPadding(dp(16), dp(4), dp(16), dp(16));
        grid.setClipToPadding(false);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> { editor.toggle(position); render(); });
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // actions
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xFF1E1E1E);
        bar.setPadding(dp(16), dp(4), dp(16), dp(12));
        LinearLayout about = new LinearLayout(getContext());
        about.setGravity(Gravity.CENTER_VERTICAL);
        selected = text(12, 0xFFAAAAAA);
        about.addView(selected, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        clearButton = textButton(R.string.custom_group_clear);
        clearButton.setOnClickListener(v -> { editor.clearSelection(); render(); });
        about.addView(clearButton);
        resetButton = textButton(R.string.custom_group_reset);
        resetButton.setOnClickListener(v -> { editor.reset(); render(); });
        about.addView(resetButton);
        bar.addView(about);
        LinearLayout actions = new LinearLayout(getContext());
        groupButton = action(actions, R.string.custom_group_group, true);
        groupButton.setOnClickListener(v -> { editor.group(); render(); });
        addButton = action(actions, R.string.custom_group_add, false);
        addButton.setOnClickListener(this::chooseGroup);
        ungroupButton = action(actions, R.string.custom_group_ungroup, false);
        ungroupButton.setOnClickListener(v -> { editor.ungroup(); render(); });
        bar.addView(actions);
        root.addView(bar);

        setContentView(root);
        if (getWindow() != null) getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        setOnDismissListener(x -> io.shutdownNow());
        loadThumbs();
        render();
    }

    private TextView text(float size, int color) {
        TextView t = new TextView(getContext());
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button textButton(int label) {
        Button b = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{0xFF666666, 0xFF4DA3FF}));
        return b;
    }

    private Button action(LinearLayout row, int label, boolean filled) {
        Button b = new Button(getContext());
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(ColorStateList.valueOf(filled ? 0xFF007AFF : 0xFF333333));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(6));
        row.addView(b, lp);
        return b;
    }

    private static int color(int index) {
        return TemplateUseActivity.GROUP_COLORS[index % TemplateUseActivity.GROUP_COLORS.length];
    }

    private GradientDrawable dot(int color, int strokeDp) {
        GradientDrawable o = new GradientDrawable();
        o.setShape(GradientDrawable.OVAL);
        o.setColor(color);
        if (strokeDp > 0) o.setStroke(dp(strokeDp), Color.WHITE);
        o.setSize(dp(12), dp(12));
        return o;
    }

    private String title(TemplateGroupEditor.Group group) {
        return getContext().getString(R.string.custom_group_chip, group.colorIndex + 1, group.members.size());
    }

    private void chooseGroup(View anchor) {
        PopupMenu menu = new PopupMenu(getContext(), anchor);
        List<TemplateGroupEditor.Group> groups = editor.groups();
        for (TemplateGroupEditor.Group g : groups) menu.getMenu().add(0, g.colorIndex, g.colorIndex, title(g));
        menu.setOnMenuItemClickListener(item -> {
            editor.addTo(groups.get(item.getItemId()));
            render();
            return true;
        });
        menu.show();
    }

    private void render() {
        List<TemplateGroupEditor.Group> groups = editor.groups();
        chips.removeAllViews();
        for (TemplateGroupEditor.Group g : groups) {
            TextView chip = text(12, Color.WHITE);
            chip.setText(title(g));
            chip.setTypeface(null, Typeface.BOLD);
            chip.setCompoundDrawablesRelativeWithIntrinsicBounds(dot(color(g.colorIndex), 0), null, null, null);
            chip.setCompoundDrawablePadding(dp(6));
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(12), 0, dp(12), 0);
            GradientDrawable back = new GradientDrawable();
            back.setColor(0xFF2A2A2A);
            back.setCornerRadius(dp(18));
            chip.setBackground(back);
            chip.setOnClickListener(v -> { editor.select(g); render(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            lp.setMarginEnd(dp(8));
            chips.addView(chip, lp);
        }
        chipsScroll.setVisibility(groups.isEmpty() ? View.GONE : View.VISIBLE);

        int count = editor.selectedCount();
        selected.setText(count == 0 ? getContext().getString(R.string.custom_group_nothing) : getContext().getString(R.string.custom_group_selected, count));
        clearButton.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        resetButton.setEnabled(!editor.isAutomatic());
        enable(groupButton, editor.canGroup());
        enable(addButton, editor.canAddToGroup());
        enable(ungroupButton, editor.canUngroup());
        adapter.notifyDataSetChanged();
    }

    private static void enable(View button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.4f);
    }

    // ---- thumbnails ----------------------------------------------------------------------------------

    private void loadThumbs() {
        for (int i = 0; i < items.size(); i++) {
            if (media == null || i >= media.size()) break;
            final int index = i;
            io.execute(() -> {
                Bitmap made = thumbnail(media.get(index), items.get(index));
                if (made != null) main.post(() -> {
                    thumbs[index] = made;
                    adapter.notifyDataSetChanged();
                });
            });
        }
    }

    /** The photo, or the video where the template's clip starts in it; null when it can't be read. */
    private static Bitmap thumbnail(String path, TemplateGrouping.Item item) {
        if (item.isImage) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            o.inSampleSize = 1;
            while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= THUMB_PX) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeFile(path, o);
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            Bitmap frame = retriever.getFrameAtTime((long) (item.mediaTime * 1_000_000), MediaMetadataRetriever.OPTION_CLOSEST);
            if (frame == null) return null;
            float scale = THUMB_PX / (float) Math.min(frame.getWidth(), frame.getHeight());
            return scale >= 1 ? frame : Bitmap.createScaledBitmap(frame,
                    Math.max(1, Math.round(frame.getWidth() * scale)), Math.max(1, Math.round(frame.getHeight() * scale)), true);
        } catch (RuntimeException unreadable) {
            return null;
        } finally {
            try { retriever.release(); } catch (Exception ignored) { /* nothing to free */ }
        }
    }

    // ---- tiles ---------------------------------------------------------------------------------------

    private final class TileAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Tile tile = convertView instanceof Tile ? (Tile) convertView : new Tile();
            tile.bind(position);
            return tile;
        }
    }

    /** A square: the picture, the clip's number and length, a tick, and its group's colour around it. */
    private final class Tile extends FrameLayout {
        private final ImageView image = new ImageView(TemplateCustomGroupDialog.this.getContext());
        private final View shade = new View(TemplateCustomGroupDialog.this.getContext());
        private final TextView number = pill(), length = pill(), tick = text(13, Color.WHITE);
        private final View dot = new View(TemplateCustomGroupDialog.this.getContext());

        Tile() {
            super(TemplateCustomGroupDialog.this.getContext());
            setBackgroundColor(0xFF2A2A2A);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10)); }
            });
            setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            addView(shade, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            add(number, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            add(length, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            tick.setGravity(Gravity.CENTER);
            add(tick, dp(22), Gravity.TOP | Gravity.END);
            add(dot, dp(13), Gravity.TOP | Gravity.START);
        }

        private TextView pill() {
            TextView t = text(11, Color.WHITE);
            t.setTypeface(null, Typeface.BOLD);
            t.setPadding(dp(6), dp(1), dp(6), dp(1));
            GradientDrawable back = new GradientDrawable();
            back.setColor(0x99000000);
            back.setCornerRadius(dp(9));
            t.setBackground(back);
            return t;
        }

        private void add(View view, int size, int gravity) {
            LayoutParams lp = new LayoutParams(size, size, gravity);
            lp.setMargins(dp(7), dp(7), dp(7), dp(7));
            addView(view, lp);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) { super.onMeasure(widthSpec, widthSpec); }     // square

        void bind(int index) {
            TemplateGrouping.Item item = items.get(index);
            boolean on = editor.isSelected(index);
            int group = editor.colorIndexOf(index);
            image.setImageBitmap(thumbs[index]);
            shade.setBackgroundColor(on ? 0x73000000 : 0);
            number.setText(String.valueOf(item.number));
            length.setText(String.format(Locale.US, "%.1fs", item.duration));

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(on ? 0xFF007AFF : 0x55000000);
            circle.setStroke(dp(1.5f), Color.WHITE);
            tick.setBackground(circle);
            tick.setText(on ? "\u2713" : "");

            dot.setVisibility(group >= 0 ? VISIBLE : GONE);
            GradientDrawable ring = null;
            if (group >= 0) {
                dot.setBackground(dot(color(group), 1));
                ring = new GradientDrawable();
                ring.setCornerRadius(dp(10));
                ring.setStroke(dp(3), color(group));
            }
            setForeground(ring);
            setContentDescription(getContext().getString(R.string.custom_group_clip, item.number));
            setSelected(on);
        }

        private GradientDrawable dot(int color, int strokeDp) { return TemplateCustomGroupDialog.this.dot(color, strokeDp); }
    }
}

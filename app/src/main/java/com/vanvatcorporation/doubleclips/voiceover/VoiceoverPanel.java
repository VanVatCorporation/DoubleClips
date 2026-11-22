package com.vanvatcorporation.doubleclips.voiceover;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;

import java.util.List;
import java.util.Locale;

/**
 * The Voiceover panel (same contract as the desktop panel): record button, timer, status, level meter, and the settings
 * (input device, volume, echo reduction, mute project, enhance voice) which are remembered between sessions.
 * <p>
 * On a phone it is a card docked to the bottom of the editor (added to the activity's content view, not a dialog), so the
 * timeline above it stays visible and touchable while a take runs. The settings are folded away behind the "settings"
 * row to keep the timeline in view; they are there with their defaults (echo reduction off, mute project ON, enhance off).
 * It disappears when closed and is not part of any saved layout.
 */
public final class VoiceoverPanel {

    public enum State { IDLE, RECORDING, PROCESSING }

    public interface Callbacks {
        void onRecordClicked();
        void onVolumeChanged(double volumePercent);
        void onClosed();
    }

    private static final String PREFS = "voiceover";

    private final Context context;
    private final Callbacks callbacks;
    private final SharedPreferences prefs;
    private final float d;

    private LinearLayout root;
    private RecordButton recordButton;
    private TextView timerView, statusView, deviceStatusView, volumeValue;
    private Meter meter;
    private Spinner deviceSpinner;
    private SeekBar volumeBar;
    private Switch echoSwitch, muteSwitch, enhanceSwitch;
    private View settings;
    private List<VoiceRecorder.Device> devices;
    private State state = State.IDLE;
    private double level;

    public VoiceoverPanel(Context context, Callbacks callbacks) {
        this.context = context;
        this.callbacks = callbacks;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.d = context.getResources().getDisplayMetrics().density;
    }

    // ---- settings the controller reads ------------------------------------------------------------

    public VoiceRecorder.Device selectedDevice() {
        if (devices == null || deviceSpinner == null) return null;
        int i = deviceSpinner.getSelectedItemPosition();
        return i >= 0 && i < devices.size() ? devices.get(i) : null;
    }

    public double volumeLinear() {
        return (volumeBar == null ? prefs.getInt("volume", 100) : volumeBar.getProgress()) / 100.0;
    }

    public boolean echoReduction() {
        return echoSwitch != null ? echoSwitch.isChecked() : prefs.getBoolean("echo", false);
    }

    public boolean muteProject() {
        return muteSwitch != null ? muteSwitch.isChecked() : prefs.getBoolean("mute", true);
    }

    public boolean enhanceVoice() {
        return enhanceSwitch != null ? enhanceSwitch.isChecked() : prefs.getBoolean("enhance", false);
    }

    public State state() {
        return state;
    }

    public boolean isShown() {
        return root != null && root.getParent() != null;
    }

    // ---- show / hide -----------------------------------------------------------------------------

    /** Adds the panel at the bottom of {@code host} (a FrameLayout such as the activity's content view). */
    public void show(ViewGroup host) {
        if (isShown()) return;
        if (root == null) build();
        reloadDevices();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        host.addView(root, lp);
    }

    public void dismiss() {
        if (root != null && root.getParent() instanceof ViewGroup) ((ViewGroup) root.getParent()).removeView(root);
    }

    // ---- live state ------------------------------------------------------------------------------

    public void setState(State s, String status) {
        state = s;
        if (recordButton == null) return;
        recordButton.setRecording(s == State.RECORDING);
        recordButton.setEnabled(s != State.PROCESSING);
        recordButton.setAlpha(s == State.PROCESSING ? 0.4f : 1f);
        recordButton.setContentDescription(context.getString(s == State.RECORDING ? R.string.voiceover_end_recording : R.string.voiceover_start_recording));
        boolean locked = s != State.IDLE;
        deviceSpinner.setEnabled(!locked);                     // locked while recording
        if (s == State.IDLE) {
            level = 0;
            meter.setLevel(0);
        }
        setStatus(status);
    }

    public void setStatus(String text) {
        if (statusView != null) statusView.setText(text);
    }

    /** {@code mm:ss:cc}. */
    public void setTimer(double seconds) {
        if (timerView == null) return;
        long cs = Math.round(Math.max(0, seconds) * 100);
        timerView.setText(String.format(Locale.US, "%02d:%02d:%02d", cs / 6000, (cs / 100) % 60, cs % 100));
    }

    /** Level = min(1, sqrt(rms) * 1.6), fast attack, release 0.85 * old + 0.15 * new. */
    public void setLevel(double rms) {
        double target = Math.min(1, Math.sqrt(rms) * 1.6);
        level = target > level ? target : 0.85 * level + 0.15 * target;
        if (meter != null) meter.setLevel(level);
    }

    private void reloadDevices() {
        devices = VoiceRecorder.listInputs(context, context.getString(R.string.voiceover_system_default));
        ArrayAdapter<VoiceRecorder.Device> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, devices);
        deviceSpinner.setAdapter(adapter);
        String saved = prefs.getString("device", null);
        int pick = 0;
        for (int i = 0; saved != null && i < devices.size(); i++) if (saved.equals(devices.get(i).name)) pick = i;
        deviceSpinner.setSelection(pick);
        deviceStatusView.setText(devices.size() > 1 ? R.string.voiceover_mic_connected : R.string.voiceover_no_mic);
    }

    // ---- building the view -----------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * d);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private void build() {
        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2181818);
        bg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        root.setBackground(bg);
        root.setElevation(dp(24));
        root.setClickable(true);                                // touches on the card do not fall through to the timeline

        // title row
        LinearLayout title = new LinearLayout(context);
        title.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(context.getString(R.string.voiceover), 16, Color.WHITE);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        title.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = text("\u2715", 18, 0xFFCCCCCC);
        close.setPadding(dp(12), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> {
            dismiss();
            callbacks.onClosed();
        });
        title.addView(close);
        root.addView(title);

        // record row: button, timer + status
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(4));
        recordButton = new RecordButton(context);
        recordButton.setOnClickListener(v -> callbacks.onRecordClicked());
        row.addView(recordButton, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, 0, 0);
        timerView = text("00:00:00", 28, Color.WHITE);
        timerView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        statusView = text(context.getString(R.string.voiceover_not_started), 12, 0xFFBBBBBB);
        col.addView(timerView);
        col.addView(statusView);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        meter = new Meter(context);
        root.addView(meter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));

        // settings toggle
        final TextView toggle = text("\u25BE " + context.getString(R.string.voiceover_settings), 13, 0xFF9AD0FF);
        toggle.setPadding(0, dp(10), 0, dp(4));
        root.addView(toggle);

        ScrollView scroll = new ScrollView(context);
        LinearLayout s = new LinearLayout(context);
        s.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(s);
        settings = scroll;
        settings.setVisibility(View.GONE);
        root.addView(settings, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230)));
        toggle.setOnClickListener(v -> {
            boolean open = settings.getVisibility() != View.VISIBLE;
            settings.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setText((open ? "\u25B4 " : "\u25BE ") + context.getString(R.string.voiceover_settings));
        });

        // input device
        s.addView(text(context.getString(R.string.voiceover_input_device), 12, 0xFFBBBBBB));
        deviceSpinner = new Spinner(context);
        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (devices != null && position >= 0 && position < devices.size())
                    prefs.edit().putString("device", devices.get(position).name).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        s.addView(deviceSpinner);
        deviceStatusView = text("", 11, 0xFF8BC34A);
        s.addView(deviceStatusView);

        // volume 0..100
        s.addView(text(context.getString(R.string.voiceover_volume), 12, 0xFFBBBBBB));
        LinearLayout vol = new LinearLayout(context);
        vol.setGravity(Gravity.CENTER_VERTICAL);
        volumeBar = new SeekBar(context);
        volumeBar.setMax(100);
        volumeBar.setProgress(prefs.getInt("volume", 100));
        volumeValue = text(String.valueOf(volumeBar.getProgress()), 13, Color.WHITE);
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                volumeValue.setText(String.valueOf(progress));
                prefs.edit().putInt("volume", progress).apply();
                callbacks.onVolumeChanged(progress);            // also changes the gain of a take in progress
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        vol.addView(volumeBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        volumeValue.setMinWidth(dp(34));
        volumeValue.setGravity(Gravity.END);
        vol.addView(volumeValue);
        s.addView(vol);

        echoSwitch = addSwitch(s, R.string.voiceover_echo_reduction, R.string.voiceover_echo_hint, "echo", false);
        muteSwitch = addSwitch(s, R.string.voiceover_mute_project, R.string.voiceover_mute_hint, "mute", true);
        enhanceSwitch = addSwitch(s, R.string.voiceover_enhance, R.string.voiceover_enhance_hint, "enhance", false);

        setState(State.IDLE, context.getString(R.string.voiceover_not_started));
    }

    private Switch addSwitch(LinearLayout parent, int label, int hint, String key, boolean def) {
        Switch sw = new Switch(context);
        sw.setText(label);
        sw.setTextColor(Color.WHITE);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean(key, on).apply());
        sw.setPadding(0, dp(8), 0, 0);
        parent.addView(sw);
        TextView h = text(context.getString(hint), 11, 0xFF999999);
        parent.addView(h);
        return sw;
    }

    // ---- custom views ----------------------------------------------------------------------------

    /** Red circle when idle, red square while recording. */
    private static final class RecordButton extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean recording;

        RecordButton(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3 * d);
            ring.setColor(0xFFFFFFFF);
            fill.setColor(0xFFE53935);
            setClickable(true);
        }

        void setRecording(boolean r) {
            recording = r;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = Math.min(w, h) / 2 - ring.getStrokeWidth();
            canvas.drawCircle(cx, cy, r, ring);
            if (recording) {
                float s = r * 0.55f;
                canvas.drawRect(cx - s, cy - s, cx + s, cy + s, fill);
            } else {
                canvas.drawCircle(cx, cy, r * 0.72f, fill);
            }
        }
    }

    /** 28 bars: green, yellow above 65 %, red above 85 %. */
    private static final class Meter extends View {
        private final Paint paint = new Paint();
        private double level;

        Meter(Context c) {
            super(c);
        }

        void setLevel(double l) {
            level = l;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            int bars = 28;
            float gap = 3f, bw = (getWidth() - gap * (bars - 1)) / bars, h = getHeight();
            for (int i = 0; i < bars; i++) {
                double at = (i + 1) / (double) bars;
                boolean on = level >= at - 1.0 / bars * 0.5;
                int color = at > 0.85 ? 0xFFE53935 : at > 0.65 ? 0xFFFDD835 : 0xFF43A047;
                paint.setColor(on ? color : 0xFF333333);
                float x = i * (bw + gap);
                canvas.drawRect(x, 0, x + bw, h, paint);
            }
        }
    }
}

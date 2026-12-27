package com.vanvatcorporation.doubleclips.voiceover;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Microphone capture with {@link AudioRecord}: 16-bit mono, 44.1 kHz when the device offers it (else 48, 22.05 or 16 kHz),
 * read in 20 ms blocks on its own thread into one growing {@code float[]} (a take is just samples, ready for
 * {@link EchoCanceller} / {@link VoiceEnhancer}). It also keeps a peak envelope (one min/max pair per 20 ms) for the live
 * waveform and reports each block's level for the meter. Same API as the desktop VoiceRecorder.
 * <p>
 * With {@code systemEchoReduction} the source is VOICE_COMMUNICATION and the platform's AcousticEchoCanceler /
 * NoiseSuppressor / AutomaticGainControl are attached where available; {@link #systemEchoCancelled()} then says whether
 * the system canceler is on (so the app's own {@link EchoCanceller} must not cancel a second time).
 */
public final class VoiceRecorder {

    /** One capture device. {@code info == null} is the system default. */
    public static final class Device {
        public final AudioDeviceInfo info;
        public final String name;

        Device(AudioDeviceInfo info, String name) {
            this.info = info;
            this.name = name;
        }

        @Override public String toString() {
            return name;
        }
    }

    public interface Listener {
        /** From the capture thread, every ~20 ms: the block's RMS and peak (0..1, after the input gain). */
        void onLevel(double rms, double peak);
    }

    private static final int[] RATES = {44100, 48000, 22050, 16000};

    /** The input devices; the system default comes first (its label is supplied by the caller, it is a string resource). */
    public static List<Device> listInputs(Context context, String defaultLabel) {
        List<Device> out = new ArrayList<>();
        out.add(new Device(null, defaultLabel));
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                    CharSequence n = d.getProductName();
                    String label = (n == null || n.length() == 0 ? I18n.t("Microphone") : n.toString()) + " (" + typeName(d.getType()) + ")";
                    out.add(new Device(d, label));
                }
            } catch (RuntimeException ignored) {
                // no list: the system default still works
            }
        }
        return out;
    }

    private static String typeName(int type) {
        if (Build.VERSION.SDK_INT >= 23) {
            switch (type) {
                case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "built-in";
                case AudioDeviceInfo.TYPE_WIRED_HEADSET: return I18n.t("wired headset");
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_HEADSET: return "USB";
                case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth";
                default: return "input";
            }
        }
        return "input";
    }

    // ---- state ----------------------------------------------------------------------------------

    private AudioRecord record;
    private int rate = 44100;
    private Thread thread;
    private volatile boolean running;
    private volatile double gain = 1.0;
    private Listener listener;
    private boolean systemAec;
    private AcousticEchoCanceler aec;
    private NoiseSuppressor ns;
    private AutomaticGainControl agc;

    private final Object lock = new Object();
    private float[] samples = new float[44100 * 60];
    private int count;
    private float[] peaks = new float[2 * 3000];                 // min,max per 20 ms
    private int blocks;
    private volatile boolean anySignal;
    private volatile Throwable failure;

    /**
     * Opens the device and starts capturing. Throws when it cannot be opened (no permission, in use, none).
     * The RECORD_AUDIO permission must have been granted already.
     */
    @android.annotation.SuppressLint("MissingPermission")   // the caller asks; without it this throws, see above
    public void start(Context context, Device device, boolean systemEchoReduction, Listener listener) {
        if (running) throw new IllegalStateException("already recording");
        int source = systemEchoReduction ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.MIC;
        if (!systemEchoReduction && Build.VERSION.SDK_INT >= 24) {
            try {
                AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if ("true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))
                    source = MediaRecorder.AudioSource.UNPROCESSED;
            } catch (RuntimeException ignored) {
            }
        }

        AudioRecord r = null;
        int chosen = 0;
        for (int candidate : RATES) {
            int min = AudioRecord.getMinBufferSize(candidate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            int buffer = Math.max(min, candidate / 5 * 2);
            try {
                AudioRecord attempt = new AudioRecord(source, candidate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer);
                if (attempt.getState() == AudioRecord.STATE_INITIALIZED) {
                    r = attempt;
                    chosen = candidate;
                    break;
                }
                attempt.release();
            } catch (RuntimeException e) {
                // SecurityException (no permission) or IllegalArgumentException (rate): try the next rate / report below
                if (e instanceof SecurityException) throw e;
            }
        }
        if (r == null) throw new IllegalStateException("No microphone input is available.");

        if (device != null && device.info != null && Build.VERSION.SDK_INT >= 23) {
            try {
                r.setPreferredDevice(device.info);
            } catch (RuntimeException ignored) {
            }
        }
        systemAec = false;
        if (systemEchoReduction) {
            int session = r.getAudioSessionId();
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(session);
                    if (aec != null) {
                        aec.setEnabled(true);
                        systemAec = aec.getEnabled();
                    }
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(session);
                    if (ns != null) ns.setEnabled(true);
                }
                if (AutomaticGainControl.isAvailable()) {
                    agc = AutomaticGainControl.create(session);
                    if (agc != null) agc.setEnabled(true);
                }
            } catch (RuntimeException ignored) {
                // an effect that cannot attach just is not there
            }
        }

        this.record = r;
        this.rate = chosen;
        this.listener = listener;
        synchronized (lock) {
            count = 0;
            blocks = 0;
        }
        anySignal = false;
        failure = null;
        running = true;
        try {
            r.startRecording();
        } catch (RuntimeException e) {
            running = false;
            releaseEffects();
            r.release();
            record = null;
            throw e;
        }
        thread = new Thread(this::run, "VoiceRecorder");
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        AudioRecord r = record;
        int frames = rate / 50;                                   // 20 ms
        short[] buf = new short[frames];
        float[] block = new float[frames];
        try {
            while (running) {
                int n = r.read(buf, 0, buf.length);
                if (n < 0) throw new IllegalStateException("AudioRecord.read returned " + n);
                if (n == 0) continue;
                double g = gain;
                double sum = 0, peak = 0, lo = 0, hi = 0;
                for (int i = 0; i < n; i++) {
                    short s = buf[i];
                    float v = (float) Math.max(-1.0, Math.min(1.0, s / 32768.0 * g));
                    block[i] = v;
                    sum += v * (double) v;
                    double a = Math.abs(v);
                    if (a > peak) peak = a;
                    if (v < lo) lo = v;
                    if (v > hi) hi = v;
                    if (s != 0) anySignal = true;
                }
                synchronized (lock) {
                    if (count + n > samples.length) samples = Arrays.copyOf(samples, samples.length * 2);
                    System.arraycopy(block, 0, samples, count, n);
                    count += n;
                    if (2 * (blocks + 1) > peaks.length) peaks = Arrays.copyOf(peaks, peaks.length * 2);
                    peaks[2 * blocks] = (float) lo;
                    peaks[2 * blocks + 1] = (float) hi;
                    blocks++;
                }
                Listener ls = listener;
                if (ls != null) ls.onLevel(Math.sqrt(sum / n), peak);
            }
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    /** The input volume as a linear factor (0..1), changeable while recording. */
    public void setGain(double linear) {
        gain = Math.max(0, linear);
    }

    public boolean isRunning() {
        return running;
    }

    public Throwable failure() {
        return failure;
    }

    public int sampleRate() {
        return rate;
    }

    /** True when the platform's echo canceler is attached: the app's own {@link EchoCanceller} then must be skipped. */
    public boolean systemEchoCancelled() {
        return systemAec;
    }

    /** Seconds captured so far. */
    public double seconds() {
        synchronized (lock) {
            return count / (double) rate;
        }
    }

    /** True while nothing but digital silence has come in (microphone permission refused, device muted). */
    public boolean isSilentSoFar() {
        return !anySignal;
    }

    /** Copies the min/max pairs of blocks [from, now) into {@code out[0]} (grown as needed); returns how many blocks. */
    public int copyPeaks(int from, float[][] out) {
        synchronized (lock) {
            int n = Math.max(0, blocks - from);
            if (out[0] == null || out[0].length < 2 * n) out[0] = new float[2 * n];
            if (n > 0) System.arraycopy(peaks, 2 * from, out[0], 0, 2 * n);
            return n;
        }
    }

    private void releaseEffects() {
        try { if (aec != null) aec.release(); } catch (RuntimeException ignored) { }
        try { if (ns != null) ns.release(); } catch (RuntimeException ignored) { }
        try { if (agc != null) agc.release(); } catch (RuntimeException ignored) { }
        aec = null;
        ns = null;
        agc = null;
    }

    /** Stops capturing, releases the device and returns the take (mono, {@link #sampleRate()} Hz). */
    public float[] stop() {
        running = false;
        Thread t = thread;
        if (t != null) {
            try {
                t.join(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        AudioRecord r = record;
        if (r != null) {
            try {
                r.stop();
            } catch (RuntimeException ignored) {
            }
            r.release();
        }
        releaseEffects();
        record = null;
        thread = null;
        synchronized (lock) {
            return Arrays.copyOf(samples, count);
        }
    }

    /** Throws the take away without a result (the editor is closing). */
    public void abort() {
        stop();
    }
}

package com.vanvatcorporation.doubleclips.helper;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Notices when the screen stops answering while the editor is open and writes down what it was busy with (freezes.txt beside the app's
 * other logs, and logcat). After {@link #SHORT_MS} the main thread's stack, after {@link #LONG_MS} every thread's: a hang that never ends
 * is usually two threads waiting for each other. Runs only while the editor is on screen; nothing leaves the phone.
 */
public final class FreezeWatch {
    static final long SHORT_MS = 2000, LONG_MS = 4500;     // the system offers to close an app after about 5 s
    private static final long STEP_MS = 250;

    private final Context context;
    private volatile Thread watcher;

    public FreezeWatch(Context context) { this.context = context; }     // an activity being made has no app yet

    public void start() {
        if (watcher != null) return;
        Thread t = new Thread(() -> {
            Handler main = new Handler(Looper.getMainLooper());
            try {
                while (watcher == Thread.currentThread()) look(main);
            } catch (InterruptedException stopped) {
                // the editor left the screen
            }
        }, "freeze-watch");
        t.setDaemon(true);
        watcher = t;
        t.start();
    }

    public void stop() {
        Thread t = watcher;
        watcher = null;
        if (t != null) t.interrupt();
    }

    private void look(Handler main) throws InterruptedException {
        AtomicBoolean answered = new AtomicBoolean();
        main.post(() -> answered.set(true));
        long waited = 0, last = System.nanoTime();
        boolean toldShort = false, toldLong = false;
        while (true) {
            Thread.sleep(STEP_MS);
            long now = System.nanoTime();
            waited += Math.min(2 * STEP_MS, (now - last) / 1_000_000);   // the phone slept: this thread did too, that is no freeze
            last = now;
            if (answered.get()) break;
            if (!toldShort && waited >= SHORT_MS) {
                toldShort = true;
                report("The editor hasn't answered for " + waited + " ms. It is busy with:\n" + stack(Looper.getMainLooper().getThread().getStackTrace()));
            }
            if (!toldLong && waited >= LONG_MS) {
                toldLong = true;
                StringBuilder all = new StringBuilder("Still no answer after " + waited + " ms. All threads:\n");
                for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet())
                    all.append('"').append(e.getKey().getName()).append("\" ").append(e.getKey().getState()).append('\n').append(stack(e.getValue()));
                report(all.toString());
            }
        }
        if (toldShort) report("The editor answers again, after about " + waited + " ms.");
    }

    private void report(String text) {
        android.util.Log.w("FreezeWatch", text);
        LoggingManager.LogToExternalDisk(context, "freezes.txt", new java.util.Date() + "\n" + text + "\n");
    }

    private static String stack(StackTraceElement[] frames) {
        StringBuilder out = new StringBuilder();
        for (StackTraceElement f : frames) out.append("    at ").append(f).append('\n');
        return out.toString();
    }
}

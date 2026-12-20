package com.vanvatcorporation.doubleclips.live;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds the projects hosted on this network right now (Bonjour service {@code _doubleclips._tcp}). Everything is on the main thread. */
public final class LanFinder {
    public static final class Found {
        public final String service, project, host, address;
        Found(String service, String project, String host, String address) { this.service = service; this.project = project; this.host = host; this.address = address; }
    }

    public interface Listener { void found(List<Found> all); }

    private static final String TYPE = "_doubleclips._tcp";
    private static final int MOST = 100;

    private final NsdManager nsd;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Found> found = new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> waiting = new ArrayDeque<>();
    private boolean resolving, stopped, started;

    public LanFinder(Context context, Listener listener) {
        nsd = (NsdManager) context.getApplicationContext().getSystemService(Context.NSD_SERVICE);
        this.listener = listener;
    }

    private final NsdManager.DiscoveryListener ears = new NsdManager.DiscoveryListener() {
        @Override public void onServiceFound(NsdServiceInfo s) { main.post(() -> { if (!stopped && waiting.size() < MOST) { waiting.add(s); resolve(); } }); }
        @Override public void onServiceLost(NsdServiceInfo s) { main.post(() -> { if (found.remove(s.getServiceName()) != null) tell(); }); }
        @Override public void onDiscoveryStarted(String type) { main.post(() -> { started = true; if (stopped) stopNow(); }); }
        @Override public void onDiscoveryStopped(String type) { }
        @Override public void onStartDiscoveryFailed(String type, int error) { }
        @Override public void onStopDiscoveryFailed(String type, int error) { }
    };

    public void start() {
        if (nsd == null) return;
        try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, ears); }
        catch (RuntimeException ignored) { /* typing the address still works */ }
    }

    public void stop() {
        stopped = true;
        if (started) stopNow();
    }

    private void stopNow() {
        started = false;
        try { nsd.stopServiceDiscovery(ears); } catch (RuntimeException ignored) { /* not running */ }
    }

    /** Older Android versions look up one service at a time only. */
    private void resolve() {
        if (resolving || stopped || waiting.isEmpty()) return;
        resolving = true;
        final NsdServiceInfo next = waiting.poll();
        try {
            nsd.resolveService(next, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo s, int error) { main.post(this::next); }
                @Override public void onServiceResolved(NsdServiceInfo s) { main.post(() -> { add(s); next(); }); }
                private void next() { resolving = false; resolve(); }
            });
        } catch (RuntimeException e) { resolving = false; }
    }

    private void add(NsdServiceInfo s) {
        InetAddress at = s.getHost();
        if (stopped || at == null || s.getPort() <= 0 || found.size() >= MOST) return;
        String host = at instanceof Inet6Address ? "[" + at.getHostAddress() + "]" : at.getHostAddress();
        Map<String, byte[]> txt = s.getAttributes();
        String project = text(txt, "project");
        found.put(s.getServiceName(), new Found(s.getServiceName(), project.isEmpty() ? LanLink.clean(s.getServiceName(), 100) : project, text(txt, "host"), host + ":" + s.getPort()));
        tell();
    }

    private static String text(Map<String, byte[]> txt, String key) {
        byte[] b = txt == null ? null : txt.get(key);
        return b == null ? "" : LanLink.clean(new String(b, Charset.forName("UTF-8")), 100);
    }

    private void tell() { if (!stopped) listener.found(new ArrayList<>(found.values())); }
}

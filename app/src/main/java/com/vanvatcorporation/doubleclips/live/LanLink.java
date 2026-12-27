package com.vanvatcorporation.doubleclips.live;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Pattern;

/**
 * The way into a project somebody hosts on the local network from DoubleClips on a computer (Desktop's LanHost): joining with the code,
 * the media files, and the live room (a WebSocket). Calls block, except {@link #open}.
 * <p>
 * It speaks HTTP over plain sockets on purpose: the host has no certificate, and allowing cleartext HTTP for "any address on the local
 * network" is something Android can only allow for the whole app. This way the app's other connections stay HTTPS only.
 * Plain Java + Gson, no Android types.
 */
public final class LanLink {
    public static final int DEFAULT_PORT = 17650;
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int CONNECT_MILLIS = 8000, STALL_MILLIS = 60_000, MAX_REPLY = 16 * 1024 * 1024, MAX_MESSAGE = 80 * 1024 * 1024;

    /** The host said no. 401 wrong code / not hosting any more, 403 watching only, 404 no such file, 429 too many tries, 507 disk full. */
    public static final class Refused extends IOException {
        public final int status;
        Refused(int status) { super(I18n.f("The host answered %s", status)); this.status = status; }
    }

    private final String address, token;
    public final String id, project, host;
    public final boolean canEdit;

    private LanLink(String address, JsonObject o) {
        this.address = address;
        token = o.get("token").getAsString();
        id = o.get("id").getAsString();
        project = clean(o.get("project").getAsString(), 100);
        host = clean(o.get("host").getAsString(), 40);
        canEdit = o.get("canEdit").getAsBoolean();
        if (!token.matches("[\\x21-\\x7e]{1,500}") || !id.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("not a host");
    }

    /** Text from another device, for the screen: one line, no control or direction characters. */
    public static String clean(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}\\p{Cf}\\u2028\\u2029]+", " ").trim();
        return t.length() <= max ? t : t.substring(0, t.offsetByCodePoints(0, t.codePointCount(0, max) - 1)).trim() + "\u2026";
    }

    private static final Pattern ADDRESS = Pattern.compile("(\\[[0-9A-Fa-f:.%a-z]+]|[A-Za-z0-9._-]+)(:\\d{1,5})?");

    /** "192.168.1.20", "192.168.1.20:17650", "anna-mac.local", "[fe80::1]:17650" as host:port; null when it is none of these. */
    public static String address(String typed) {
        String t = typed == null ? "" : typed.trim().replaceFirst("(?i)^(http|ws)://", "").replaceFirst("/+$", "");
        if (!ADDRESS.matcher(t).matches()) return null;
        int colon = t.lastIndexOf(':');
        boolean hasPort = colon >= 0 && colon > t.lastIndexOf(']');
        if (!hasPort) return t + ":" + DEFAULT_PORT;
        int port = Integer.parseInt(t.substring(colon + 1));
        return port < 1 || port > 65535 ? null : t;
    }

    /** Asks the host to let us in. {@code address} comes from {@link #address}. */
    public static LanLink join(String address, String code, String name) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        o.addProperty("name", name);
        byte[] body = o.toString().getBytes(UTF_8);
        try (Reply r = call(address, "POST", "/v1/join", null, "Content-Type: application/json\r\n", body.length, out -> out.write(body), 15_000)) {
            if (r.status != 200) throw new Refused(r.status);
            return new LanLink(address, JsonParser.parseString(r.text()).getAsJsonObject());
        } catch (RuntimeException e) { throw new IOException(I18n.t("Something else answers at that address")); }
    }

    // ---- files ---------------------------------------------------------------------------------------------

    /** The names of the media files the host has. */
    Set<String> media() throws IOException {
        Set<String> out = new HashSet<>();
        try (Reply r = call(address, "GET", "/v1/list/media", token, "", 0, null, 30_000)) {
            if (r.status != 200) throw new Refused(r.status);
            JsonArray a = JsonParser.parseString(r.text()).getAsJsonArray();
            for (JsonElement e : a) out.add(e.getAsJsonObject().get("name").getAsString());
        } catch (RuntimeException e) { throw new IOException("The host's list is not readable"); }
        return out;
    }

    /** Downloads the file of a media entry {file, sha256, size} to {@code dest}, after checking its content against the entry's hash. */
    void download(JsonObject entry, File dest) throws IOException {
        String file = string(entry, "file"), wanted = string(entry, "sha256");
        if (file == null || wanted == null || file.contains("/") || file.contains("\\")) throw new IOException("No usable entry");
        File tmp = new File(dest.getPath() + ".incoming");
        if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
        boolean whole = false;
        try (Reply r = call(address, "GET", "/v1/file/media/" + encode(file), token, "", 0, null, STALL_MILLIS)) {
            if (r.status != 200) throw new Refused(r.status);
            MessageDigest sha = sha256();
            try (OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                long left = r.length;
                while (left > 0) {
                    int n = r.in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new EOFException(I18n.t("The connection to the host was lost"));
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    left -= n;
                }
            }
            if (!hex(sha.digest()).equalsIgnoreCase(wanted)) throw new IOException(I18n.t("The file did not match its checksum"));
            if (!dest.exists() && !tmp.renameTo(dest)) throw new IOException("Could not write " + dest.getName());
            whole = true;
        } finally { if (!whole || tmp.exists()) tmp.delete(); }
    }

    /** Puts one media file on the host (unless it has its content already) and returns its entry {file, sha256, size}. */
    JsonObject upload(File f) throws IOException {
        MessageDigest sha = sha256();
        final long size = f.length();
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) sha.update(buf, 0, n);
        }
        String hash = hex(sha.digest());
        String name = f.getName().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        String remote = hash.substring(0, 16) + "-" + (name.isEmpty() ? "file" : name);
        if (!media().contains(remote)) {
            int wait = (int) Math.min(Integer.MAX_VALUE, 120_000 + size / 200);
            try (Reply r = call(address, "PUT", "/v1/file/media/" + encode(remote), token, "", size, out -> {
                try (InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[1 << 16];
                    long left = size;
                    for (int n; left > 0 && (n = in.read(buf, 0, (int) Math.min(buf.length, left))) > 0; left -= n) out.write(buf, 0, n);
                    if (left > 0) throw new IOException(I18n.t("The file changed while it was sent"));
                }
            }, wait)) { if (r.status != 200) throw new Refused(r.status); }
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("file", remote);
        entry.addProperty("sha256", hash);
        entry.addProperty("size", size);
        return entry;
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String hex(byte[] d) {
        StringBuilder b = new StringBuilder(d.length * 2);
        for (byte x : d) b.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return b.toString();
    }

    private static String encode(String s) {
        StringBuilder b = new StringBuilder();
        for (byte x : s.getBytes(UTF_8)) {
            char c = (char) (x & 255);
            if (c < 128 && (Character.isLetterOrDigit(c) || "-_.~".indexOf(c) >= 0)) b.append(c);
            else b.append(String.format(Locale.ROOT, "%%%02X", (int) c));
        }
        return b.toString();
    }

    // ---- HTTP ------------------------------------------------------------------------------------------------

    private interface Body { void write(OutputStream out) throws IOException; }

    private static final class Reply implements java.io.Closeable {
        final Socket socket;
        final InputStream in;
        final int status;
        final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        final long length;

        Reply(Socket s) throws IOException {
            socket = s;
            in = new BufferedInputStream(s.getInputStream(), 1 << 16);
            String first = line(in);
            if (!first.matches("HTTP/1\\.[01] \\d{3}.*")) throw new IOException(I18n.t("Something else answers at that address"));
            status = Integer.parseInt(first.substring(9, 12));
            for (String l; !(l = line(in)).isEmpty(); ) {
                int colon = l.indexOf(':');
                if (colon > 0) headers.put(l.substring(0, colon).trim(), l.substring(colon + 1).trim());
                if (headers.size() > 100) throw new IOException("Too many headers");
            }
            long n = 0;
            try { if (headers.containsKey("Content-Length")) n = Long.parseLong(headers.get("Content-Length")); } catch (NumberFormatException e) { throw new IOException("Bad length"); }
            length = n;
        }

        String text() throws IOException {
            if (length > MAX_REPLY) throw new IOException("Too long");
            byte[] b = new byte[(int) length];
            full(in, b);
            return new String(b, UTF_8);
        }

        @Override public void close() { quietly(socket); }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new EOFException(I18n.t("The connection to the host was lost"));
            if (b.size() > 16_384) throw new IOException("Line too long");
            if (c != '\r') b.write(c);
        }
        return new String(b.toByteArray(), UTF_8);
    }

    private static void full(InputStream in, byte[] into) throws IOException {
        for (int at = 0, n; at < into.length; at += n) if ((n = in.read(into, at, into.length - at)) < 0) throw new EOFException(I18n.t("The connection to the host was lost"));
    }

    private static void quietly(Socket s) { try { s.close(); } catch (IOException ignored) { } }

    private static Socket dial(String address, int timeout) throws IOException {
        int colon = address.lastIndexOf(':');
        String name = address.substring(0, colon);
        if (name.startsWith("[")) name = name.substring(1, name.length() - 1);
        Socket s = new Socket(java.net.Proxy.NO_PROXY);
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(timeout);
            s.connect(new InetSocketAddress(name, Integer.parseInt(address.substring(colon + 1))), CONNECT_MILLIS);
            return s;
        } catch (IOException | RuntimeException e) { quietly(s); throw e instanceof IOException ? (IOException) e : new IOException(e); }
    }

    private static Reply call(String address, String method, String path, String token, String headers, long length, Body body, int timeout) throws IOException {
        Socket s = dial(address, timeout);
        boolean ok = false;
        try {
            OutputStream out = new java.io.BufferedOutputStream(s.getOutputStream(), 1 << 16);
            out.write((method + " " + path + " HTTP/1.1\r\nHost: " + address + "\r\n" + (headers.startsWith("Connection: ") ? "" : "Connection: close\r\n")
                    + (token == null ? "" : "Authorization: Bearer " + token + "\r\n") + headers
                    + (body == null ? "" : "Content-Length: " + length + "\r\n") + "\r\n").getBytes(UTF_8));
            IOException cut = null;
            try { if (body != null) body.write(out); out.flush(); }
            catch (java.net.SocketException e) { cut = e; }   // a host that refuses a file answers before it took all of it
            Reply r;
            try { r = new Reply(s); } catch (IOException e) { throw cut != null ? cut : e; }
            ok = true;
            return r;
        } finally { if (!ok) quietly(s); }
    }

    // ---- the live room -----------------------------------------------------------------------------------------

    interface Ears {
        /** On the connection's own thread. */
        void text(String message);
        /** The connection ended, once. {@code status}: the HTTP status when the host refused it, else 0. */
        void gone(int status);
    }

    /** A connection to the live room. Sending never blocks. */
    static final class Line {
        private final Socket socket;
        private final OutputStream out;
        private final SecureRandom random = new SecureRandom();
        private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> daemon(r, "live-send"));
        private volatile boolean closed;

        private Line(Socket s) throws IOException { socket = s; out = s.getOutputStream(); }

        void send(String text) { later(() -> frame(1, text.getBytes(UTF_8))); }

        private void later(final Work w) {
            try { writer.execute(() -> { try { w.run(); } catch (IOException e) { quietly(socket); } }); }   // the reader notices
            catch (RejectedExecutionException ignored) { }
        }

        /** Sends what is waiting, says goodbye and hangs up. */
        void close() {
            closed = true;
            later(() -> { frame(8, new byte[]{3, (byte) 0xE8}); socket.close(); });
            writer.shutdown();
        }

        void abort() { closed = true; writer.shutdownNow(); Thread t = daemon(() -> quietly(socket), "live-close"); t.start(); }

        private void frame(int op, byte[] data) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream(data.length + 14);
            b.write(0x80 | op);
            if (data.length < 126) b.write(0x80 | data.length);
            else if (data.length < 65536) { b.write(0x80 | 126); b.write(data.length >> 8); b.write(data.length); }
            else { b.write(0x80 | 127); for (int i = 56; i >= 0; i -= 8) b.write((int) ((long) data.length >> i)); }
            byte[] mask = new byte[4];
            random.nextBytes(mask);
            b.write(mask, 0, 4);
            byte[] hidden = new byte[data.length];
            for (int i = 0; i < data.length; i++) hidden[i] = (byte) (data[i] ^ mask[i & 3]);
            b.write(hidden, 0, hidden.length);
            out.write(b.toByteArray());
            out.flush();
        }

        private void listen(InputStream in, Ears ears) {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            try {
                while (true) {
                    int a = byteOf(in), b = byteOf(in), op = a & 15;
                    long n = b & 127;
                    if ((b & 128) != 0) return;                       // a host never masks
                    if (n >= 126) { int bytes = n == 126 ? 2 : 8; n = 0; while (bytes-- > 0) n = n << 8 | byteOf(in); }
                    if (n < 0 || n + message.size() > MAX_MESSAGE) return;
                    byte[] data = new byte[(int) n];
                    full(in, data);
                    if (op == 8) return;
                    if (op == 9) { later(() -> frame(10, data)); continue; }
                    if (op == 10) continue;
                    if (op > 1) return;
                    message.write(data, 0, data.length);
                    if ((a & 128) == 0) continue;
                    ears.text(new String(message.toByteArray(), UTF_8));
                    message.reset();
                }
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) { /* gone */ }
        }

        private static int byteOf(InputStream in) throws IOException {
            int b = in.read();
            if (b < 0) throw new EOFException();
            return b;
        }
    }

    private interface Work { void run() throws IOException; }

    private static Thread daemon(Runnable r, String name) { Thread t = new Thread(r, name); t.setDaemon(true); return t; }

    interface Opened { void line(Line line); }

    /** Connects to the live room in the background; {@code opened} and then {@code ears} are called on its thread. */
    void open(final Opened opened, final Ears ears) {
        daemon(() -> {
            int status = 0;
            Line line = null;
            Reply r = null;
            try {
                byte[] nonce = new byte[16];
                new SecureRandom().nextBytes(nonce);
                String key = base64(nonce);
                r = call(address, "GET", "/v1/live", token, "Connection: Upgrade\r\nUpgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: " + key + "\r\n", 0, null, STALL_MILLIS);
                String accept = base64(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(UTF_8)));
                if (r.status != 101) status = r.status;
                else if (accept.equals(r.headers.get("Sec-WebSocket-Accept"))) {
                    line = new Line(r.socket);
                    opened.line(line);
                    line.listen(r.in, ears);
                }
            } catch (IOException | RuntimeException | java.security.NoSuchAlgorithmException ignored) { /* gone */ }
            if (r != null) r.close();
            if (line != null) line.writer.shutdown();
            ears.gone(status);
        }, "live-room").start();
    }

    /** java.util.Base64 needs Android 8. */
    private static String base64(byte[] b) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length; i += 3) {
            int v = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 255 : 0);
            s.append(abc.charAt(v >> 18)).append(abc.charAt(v >> 12 & 63)).append(i + 1 < b.length ? abc.charAt(v >> 6 & 63) : '=').append(i + 2 < b.length ? abc.charAt(v & 63) : '=');
        }
        return s.toString();
    }
}

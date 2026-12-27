package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Client of the text translation service (api.vanvatcorp.com/services/translate): the account's compute quota and the limits
 * ({@link #me()}), the languages, and {@link #translate} for a handful of short texts. Same auth as the other clients:
 * {@code Authorization: Bearer <account jwt>}. Every call blocks: run it on a worker thread.
 */
public final class TranslateClient {
    public static final String DEFAULT_BASE = "https://api.vanvatcorp.com/services/translate";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final String base;
    private final Supplier<String> token;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    /** The server sends a fresh JWT (X-Refreshed-Token) when the current one is close to expiring. Optional. */
    public volatile Consumer<String> onTokenRefreshed;
    /** Called (blocking) on {@code 403 tos_required}; returns true once the user accepted, then the call is repeated once. */
    public volatile BooleanSupplier onTosRequired;

    public TranslateClient(Supplier<String> token) { this(DEFAULT_BASE, token); }

    public TranslateClient(String baseUrl, Supplier<String> token) {
        this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token;
    }

    public boolean hasSession() {
        String t = token.get();
        return t != null && !t.isEmpty();
    }

    /** GET /me: today's compute (credits), whether the engine is up, the limits of one request and the price. */
    public static final class Me {
        public double creditsUsed, creditsLimit;
        public boolean ready;
        public int maxItems = 20, maxCharsPerItem = 500, maxCharsPerRequest = 1500;
        public double creditsPerOutputToken, estimatedTokensPerChar = 0.6;

        public double remaining() { return Math.max(0, creditsLimit - creditsUsed); }

        /** The estimate the server reserves for this many characters (it settles with the real size afterwards). */
        public double estimate(long chars) { return chars * estimatedTokensPerChar * creditsPerOutputToken; }
    }

    /** What one request produced: the translations in the order sent, and what they cost. */
    public static final class Result {
        public final List<String> items = new ArrayList<>();
        public double chargedCredits;
    }

    public Me me() throws IOException {
        JsonObject o = parse(exec(request("/me").get()));
        Me m = new Me();
        JsonObject compute = DriveJson.obj(o, "compute");
        if (compute != null) {
            m.creditsUsed = DriveJson.dbl(compute, "used", 0);
            m.creditsLimit = DriveJson.dbl(compute, "limit", 0);
        }
        m.ready = DriveJson.bool(o, "ready");
        JsonObject limits = DriveJson.obj(o, "limits");
        if (limits != null) {
            m.maxItems = (int) DriveJson.lng(limits, "maxItems", m.maxItems);
            m.maxCharsPerItem = (int) DriveJson.lng(limits, "maxCharsPerItem", m.maxCharsPerItem);
            m.maxCharsPerRequest = (int) DriveJson.lng(limits, "maxCharsPerRequest", m.maxCharsPerRequest);
        }
        JsonObject pricing = DriveJson.obj(o, "pricing");
        if (pricing != null) {
            m.creditsPerOutputToken = DriveJson.dbl(pricing, "creditsPerOutputToken", 0);
            m.estimatedTokensPerChar = DriveJson.dbl(pricing, "estimatedTokensPerChar", m.estimatedTokensPerChar);
        }
        return m;
    }

    public List<SttClient.Language> languages() throws IOException {
        return SttClient.languagesOf(parse(exec(request("/languages").get())));
    }

    /**
     * Translates the texts (within the limits of {@link Me}: items, characters per item and per request). {@code source} is required:
     * the model cannot detect it. A refusal for lack of quota is an {@link SttClient.SttError} with {@code quota_exceeded}.
     */
    public Result translate(String source, String target, List<String> texts) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("source", source);
        body.addProperty("target", target);
        JsonArray arr = new JsonArray();
        for (String t : texts) arr.add(t == null ? "" : t);
        body.add("texts", arr);
        JsonObject o = parse(exec(request("/text").post(RequestBody.create(body.toString(), JSON))));
        Result r = new Result();
        JsonElement items = o.get("items");
        if (items != null && items.isJsonArray()) {
            for (JsonElement e : items.getAsJsonArray()) {
                String t = e.isJsonObject() ? DriveJson.str(e.getAsJsonObject(), "text") : null;
                r.items.add(t == null ? "" : t);
            }
        }
        JsonObject usage = DriveJson.obj(o, "usage");
        if (usage != null) r.chargedCredits = DriveJson.dbl(usage, "chargedCredits", 0);
        if (r.items.size() != texts.size()) throw new DriveException(200, "bad_answer", I18n.t("The server's answer is not what was expected."));
        return r;
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    private Request.Builder request(String path) throws DriveException {
        String t = token.get();
        if (t == null || t.isEmpty()) throw new DriveException(401, "no_session", I18n.t("You are not signed in."));
        return new Request.Builder().url(base + path).header("Authorization", "Bearer " + t);
    }

    private String exec(Request.Builder rb) throws IOException {
        Request req = rb.build();
        int[] status = new int[1];
        String body = once(req, status);
        if (status[0] == 403 && "tos_required".equals(codeOf(body))) {
            BooleanSupplier accept = onTosRequired;
            if (accept != null && accept.getAsBoolean()) body = once(req, status);   // refused before it did anything: safe to repeat
        }
        if (status[0] >= 200 && status[0] < 300) return body;

        String message = status[0] == 401 ? I18n.t("Your session expired. Please sign in again.")
                : status[0] == 429 ? I18n.t("You do not have enough compute quota left for this.")
                : I18n.f("The translation service answered HTTP %d.", status[0]);
        JsonObject o = tryObject(body);
        String code = null;
        if (o != null) {
            String m = DriveJson.str(o, "message");
            if (m != null && !m.isEmpty()) message = m;
            code = DriveJson.str(o, "code");
        }
        throw new SttClient.SttError(status[0], code, message, o);
    }

    private String once(Request req, int[] status) throws IOException {
        try (Response r = http.newCall(req).execute()) {
            String body = r.body() == null ? "" : r.body().string();
            String fresh = r.header("X-Refreshed-Token");
            Consumer<String> onFresh = onTokenRefreshed;
            if (fresh != null && !fresh.isEmpty() && onFresh != null) onFresh.accept(fresh);
            status[0] = r.code();
            return body;
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            throw new DriveException(I18n.f("Network error: %s", e.getMessage()), e);
        }
    }

    private static String codeOf(String body) {
        JsonObject o = tryObject(body);
        return o == null ? null : DriveJson.str(o, "code");
    }

    private static JsonObject tryObject(String body) {
        try {
            JsonElement e = JsonParser.parseString(body);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JsonObject parse(String body) throws IOException {
        JsonObject o = tryObject(body);
        if (o == null) throw new IOException(I18n.t("The translation service sent an answer that is not JSON."));
        return o;
    }
}

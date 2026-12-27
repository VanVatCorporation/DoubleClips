package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Client of the speech-to-text service (api.vanvatcorp.com/services/speech-to-text): the account's compute quota and prices
 * ({@link #me()}), the languages, and the audio jobs (send audio, poll the segments, cancel). Same auth as the Drive client:
 * {@code Authorization: Bearer <account jwt>}. Every call blocks: run it on a worker thread.
 */
public final class SttClient {
    public static final String DEFAULT_BASE = "https://api.vanvatcorp.com/services/speech-to-text";

    private final String base;
    private final Supplier<String> token;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.MINUTES)
            .build();

    /** The server sends a fresh JWT (X-Refreshed-Token) when the current one is close to expiring. Optional. */
    public volatile Consumer<String> onTokenRefreshed;
    /** Called on any 401, so the app can treat the session as gone. Optional. */
    public volatile Runnable onUnauthorized;
    /**
     * Called (on the calling thread, which blocks) when the service answers {@code 403 tos_required}: the account has not accepted the
     * current Terms of Service. It returns true once the user accepted; the call is then repeated once. Null = no handling.
     */
    public volatile BooleanSupplier onTosRequired;

    public SttClient(Supplier<String> token) { this(DEFAULT_BASE, token); }

    public SttClient(String baseUrl, Supplier<String> token) {
        this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token;
    }

    public boolean hasSession() {
        String t = token.get();
        return t != null && !t.isEmpty();
    }

    // ── models ──────────────────────────────────────────────────────────────

    /** GET /me: the account's compute quota (in credits), the engine state, the limits and the prices. */
    public static final class Me {
        public String planName = "";
        public double creditsUsed, creditsLimit;
        public boolean ready, translateReady;
        public long maxUploadBytes;
        public int maxAudioSeconds;
        public double creditsPerAudioMinute, minBilledSeconds, autoDetectSurchargeCredits, wordTimestampsMultiplier = 1;
        public double translateCreditsPerAudioMinute;

        public double remaining() { return Math.max(0, creditsLimit - creditsUsed); }
    }

    public static final class Language {
        public final String code, name;
        public Language(String code, String name) { this.code = code; this.name = name; }
        @Override public String toString() { return name; }
    }

    public static final class Segment {
        public final int id;
        public final double start, end;
        public final String text;
        /** When each word is said, or null when word timestamps weren't asked for. */
        public final java.util.List<Word> words;
        Segment(int id, double start, double end, String text, java.util.List<Word> words) {
            this.id = id;
            this.start = start;
            this.end = end;
            this.text = text;
            this.words = words;
        }
    }

    /** One spoken word, in seconds of the audio that was sent. */
    public static final class Word {
        public final double start, end;
        public final String text;
        Word(double start, double end, String text) { this.start = start; this.end = end; this.text = text; }
    }

    /** One translated segment: {@code id} is the id of the {@link Segment} it translates. */
    public static final class TranslatedItem {
        public final int id;
        public final String text;
        TranslatedItem(int id, String text) { this.id = id; this.text = text; }
    }

    /**
     * The translation part of a job that asked for {@code translateTo}. {@code state}: pending | running | done | skipped | failed |
     * canceled. {@code skipReason} (when skipped): same_language | unknown_source | no_speech. A failed translation never fails the
     * job: the transcript stays. {@code items} holds only the NEW ones since the {@code translationSince} that was asked.
     */
    public static final class Translation {
        public String target = "", state = "", skipReason, errorCode, errorMessage;
        public int done, total, count;
        public final List<TranslatedItem> items = new ArrayList<>();

        public boolean isSkipped() { return "skipped".equals(state); }
        public boolean isFailed() { return "failed".equals(state); }
    }

    /** One job as the server shows it. {@code segments} holds only the NEW ones since the {@code since} that was asked. */
    public static final class Job {
        public String id = "", status = "", phase = "";
        public int position;
        public double progress, audioSeconds, costCredits, chargedCredits;
        public String errorCode, errorMessage;
        public String language;
        public final List<Segment> segments = new ArrayList<>();
        /** Null unless the job was sent with a translateTo. */
        public Translation translation;

        public boolean isOver() { return "done".equals(status) || "failed".equals(status) || "canceled".equals(status); }
        public boolean isFailed() { return "failed".equals(status); }
    }

    /** A refusal of the service; for a quota refusal ({@code quota_exceeded}, HTTP 429) it carries the numbers. */
    public static final class SttError extends DriveException {
        public final double neededCredits, remainingCredits, dailyLimitCredits;
        public final boolean fitsOnAnotherDay;

        SttError(int status, String code, String message, JsonObject body) {
            super(status, code, message);
            this.neededCredits = DriveJson.dbl(body, "neededCredits", 0);
            this.remainingCredits = DriveJson.dbl(body, "remainingCredits", 0);
            this.dailyLimitCredits = DriveJson.dbl(body, "dailyLimitCredits", 0);
            this.fitsOnAnotherDay = DriveJson.bool(body, "fitsOnAnotherDay");
        }
    }

    // ── calls ───────────────────────────────────────────────────────────────

    public Me me() throws IOException {
        JsonObject o = parse(exec(request("/me", null).get()));
        Me m = new Me();
        JsonObject plan = DriveJson.obj(o, "plan");
        m.planName = plan == null ? "" : orEmpty(DriveJson.str(plan, "name"));
        JsonObject compute = DriveJson.obj(o, "compute");
        if (compute != null) {
            m.creditsUsed = DriveJson.dbl(compute, "used", 0);
            m.creditsLimit = DriveJson.dbl(compute, "limit", 0);
        }
        m.ready = DriveJson.bool(o, "ready");
        JsonObject limits = DriveJson.obj(o, "limits");
        if (limits != null) {
            m.maxUploadBytes = DriveJson.lng(limits, "maxUploadBytes", 0);
            m.maxAudioSeconds = (int) DriveJson.lng(limits, "maxAudioSeconds", 0);
        }
        JsonObject pricing = DriveJson.obj(o, "pricing");
        if (pricing != null) {
            m.creditsPerAudioMinute = DriveJson.dbl(pricing, "creditsPerAudioMinute", 0);
            m.minBilledSeconds = DriveJson.dbl(pricing, "minBilledSeconds", 0);
            m.autoDetectSurchargeCredits = DriveJson.dbl(pricing, "autoDetectSurchargeCredits", 0);
            m.wordTimestampsMultiplier = DriveJson.dbl(pricing, "wordTimestampsMultiplier", 1);
        }
        JsonObject translate = DriveJson.obj(o, "translate");
        if (translate != null) {
            m.translateReady = DriveJson.bool(translate, "ready");
            m.translateCreditsPerAudioMinute = DriveJson.dbl(translate, "estimatedCreditsPerAudioMinute", 0);
        }
        return m;
    }

    public List<Language> languages() throws IOException {
        return languagesOf(parse(exec(request("/languages", null).get())));
    }

    static List<Language> languagesOf(JsonObject o) {
        List<Language> list = new ArrayList<>();
        JsonElement arr = o.get("languages");
        if (arr != null && arr.isJsonArray()) {
            for (JsonElement e : arr.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject l = e.getAsJsonObject();
                String code = DriveJson.str(l, "code");
                String name = DriveJson.str(l, "name");
                if (code != null && !code.isEmpty()) list.add(new Language(code, name == null || name.isEmpty() ? code : name));
            }
        }
        return list;
    }

    /**
     * Sends the audio and starts a job. The price is the server's own measurement of the audio; a refusal for lack of quota is an
     * {@link SttError} with {@code quota_exceeded}.
     *
     * @param language    an ISO code, or null for auto-detect
     * @param translateTo an ISO code, or null for no translation
     */
    public Job submit(File audio, String language, boolean wordTimestamps, String translateTo) throws IOException {
        MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("language", language == null || language.isEmpty() ? "auto" : language)
                .addFormDataPart("wordTimestamps", wordTimestamps ? "true" : "false");
        if (translateTo != null && !translateTo.isEmpty()) body.addFormDataPart("translateTo", translateTo);
        body.addFormDataPart("file", "audio.m4a", RequestBody.create(audio, MediaType.parse("audio/mp4")));
        return job(parse(exec(request("/jobs", null).post(body.build()))));
    }

    /**
     * The job now. {@code since} = how many segments the caller already has and {@code translationSince} = how many translated ones:
     * only the newer ones come back. A 404 ({@code not_found}) means the job expired or the server restarted.
     */
    public Job job(String id, int since, int translationSince) throws IOException {
        return job(parse(exec(request("/jobs/" + enc(id), new String[]{
                "since", String.valueOf(Math.max(0, since)), "translationSince", String.valueOf(Math.max(0, translationSince))}).get())));
    }

    /** Cancel a running job (the unprocessed part is refunded), or forget a finished one. */
    public Job cancel(String id) throws IOException {
        JsonObject o = parse(exec(request("/jobs/" + enc(id), null).delete()));
        return o.has("job") ? job(o) : new Job();
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return s; }
    }

    private static String orEmpty(String s) { return s == null ? "" : s; }

    private Request.Builder request(String path, String[] query) throws DriveException {
        String t = token.get();
        if (t == null || t.isEmpty()) throw new DriveException(401, "no_session", I18n.t("You are not signed in."));
        HttpUrl.Builder url = HttpUrl.parse(base + path).newBuilder();
        if (query != null) for (int i = 0; i + 1 < query.length; i += 2) url.addQueryParameter(query[i], query[i + 1]);
        return new Request.Builder().url(url.build()).header("Authorization", "Bearer " + t);
    }

    /** Sends the request; on 403 tos_required asks the app to get the terms accepted and repeats it once (refused before it did anything). */
    private String exec(Request.Builder rb) throws IOException {
        Request req = rb.build();
        Result res = once(req);
        if (res.status == 403 && "tos_required".equals(codeOf(res.body))) {
            BooleanSupplier accept = onTosRequired;
            if (accept != null && accept.getAsBoolean()) res = once(req);
        }
        if (res.status >= 200 && res.status < 300) return res.body;

        String message = res.status == 401 ? I18n.t("Your session expired. Please sign in again.")
                : res.status == 429 ? I18n.t("You do not have enough compute quota left for this.")
                : I18n.f("The speech-to-text service answered HTTP %d.", res.status);
        JsonObject o = tryObject(res.body);
        String code = null;
        if (o != null) {
            String m = DriveJson.str(o, "message");
            if (m != null && !m.isEmpty()) message = m;
            code = DriveJson.str(o, "code");
        }
        if (res.status == 401) {
            Runnable r = onUnauthorized;
            if (r != null) r.run();
        }
        throw new SttError(res.status, code, message, o);
    }

    private static final class Result {
        final int status;
        final String body;
        Result(int status, String body) { this.status = status; this.body = body; }
    }

    private Result once(Request req) throws IOException {
        try (Response r = http.newCall(req).execute()) {
            String body = r.body() == null ? "" : r.body().string();
            String fresh = r.header("X-Refreshed-Token");
            Consumer<String> onFresh = onTokenRefreshed;
            if (fresh != null && !fresh.isEmpty() && onFresh != null) onFresh.accept(fresh);
            return new Result(r.code(), body);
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
        if (o == null) throw new IOException(I18n.t("The service sent an answer that is not JSON."));
        return o;
    }

    private static Job job(JsonObject envelope) {
        JsonObject j = DriveJson.obj(envelope, "job");
        Job job = new Job();
        if (j == null) return job;
        job.id = orEmpty(DriveJson.str(j, "id"));
        job.status = orEmpty(DriveJson.str(j, "status"));
        job.phase = orEmpty(DriveJson.str(j, "phase"));
        job.position = (int) DriveJson.lng(j, "position", 0);
        job.progress = DriveJson.dbl(j, "progress", 0);
        job.audioSeconds = DriveJson.dbl(j, "audioSeconds", 0);
        job.costCredits = DriveJson.dbl(j, "costCredits", 0);
        job.chargedCredits = DriveJson.dbl(j, "chargedCredits", 0);
        JsonObject err = DriveJson.obj(j, "error");
        if (err != null) {
            job.errorCode = DriveJson.str(err, "code");
            job.errorMessage = DriveJson.str(err, "message");
        }
        JsonObject tr = DriveJson.obj(j, "translation");
        if (tr != null) {
            Translation t = new Translation();
            t.target = orEmpty(DriveJson.str(tr, "target"));
            t.state = orEmpty(DriveJson.str(tr, "state"));
            t.skipReason = DriveJson.str(tr, "skipReason");
            t.done = (int) DriveJson.lng(tr, "done", 0);
            t.total = (int) DriveJson.lng(tr, "total", 0);
            t.count = (int) DriveJson.lng(tr, "count", 0);
            JsonObject te = DriveJson.obj(tr, "error");
            if (te != null) {
                t.errorCode = DriveJson.str(te, "code");
                t.errorMessage = DriveJson.str(te, "message");
            }
            JsonElement items = tr.get("items");
            if (items != null && items.isJsonArray()) {
                for (JsonElement e : items.getAsJsonArray()) {
                    if (!e.isJsonObject()) continue;
                    JsonObject it = e.getAsJsonObject();
                    t.items.add(new TranslatedItem((int) DriveJson.lng(it, "id", -1), orEmpty(DriveJson.str(it, "text"))));
                }
            }
            job.translation = t;
        }
        JsonObject result = DriveJson.obj(j, "result");
        if (result != null) {
            job.language = DriveJson.str(result, "language");
            JsonElement segs = result.get("segments");
            if (segs != null && segs.isJsonArray()) {
                for (JsonElement e : segs.getAsJsonArray()) {
                    if (!e.isJsonObject()) continue;
                    JsonObject s = e.getAsJsonObject();
                    java.util.List<Word> words = null;
                    JsonElement said = s.get("words");
                    if (said != null && said.isJsonArray()) {
                        words = new java.util.ArrayList<>();
                        for (JsonElement w : said.getAsJsonArray()) {
                            if (!w.isJsonObject()) continue;
                            JsonObject o = w.getAsJsonObject();
                            words.add(new Word(DriveJson.dbl(o, "start", 0), DriveJson.dbl(o, "end", 0), orEmpty(DriveJson.str(o, "text"))));
                        }
                    }
                    job.segments.add(new Segment((int) DriveJson.lng(s, "id", job.segments.size()),
                            DriveJson.dbl(s, "start", 0), DriveJson.dbl(s, "end", 0), orEmpty(DriveJson.str(s, "text")), words));
                }
            }
        }
        return job;
    }
}

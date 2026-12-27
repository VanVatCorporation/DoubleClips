package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The Terms of Service of OpenEditz (key {@code doubleclips.tos}, plus the master privacy policy): {@link #status} says whether the
 * signed-in user has to accept something, the rest is the {@link LegalSource} the popup uses. The routes are the backend's
 * {@code /api/v2/legal} on app.vanvatcorp.com, signed with the same account JWT as the Drive API ({@code Authorization: Bearer}).
 * Blocking: use a worker thread.
 */
public final class LegalClient implements LegalSource {
    public static final String DEFAULT_ROOT = "https://app.vanvatcorp.com";
    /** OpenEditz's pages live under this path: /double-clips/terms and /double-clips/privacy. */
    private static final String PAGE_BASE = "/double-clips/";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final String root;
    private final Supplier<String> token;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
    private final Gson gson = new Gson();

    /** The server sends a fresh JWT (X-Refreshed-Token) when the current one is close to expiring. Optional. */
    public volatile java.util.function.Consumer<String> onTokenRefreshed;

    public LegalClient(Supplier<String> token) { this(DEFAULT_ROOT, token); }

    public LegalClient(String root, Supplier<String> token) {
        this.root = root.endsWith("/") ? root.substring(0, root.length() - 1) : root;
        this.token = token;
    }

    /** What the signed-in user still has to accept for OpenEditz, or null when there is no valid session (401). */
    public Models.LegalStatus status(String lang) throws DriveException {
        String t = token.get();
        if (t == null || t.isEmpty()) return null;
        String q = lang == null || lang.isEmpty() ? "" : "?lang=" + lang.replaceAll("[^A-Za-z-]", "");
        try {
            String res = exec(request("/status" + q, true).get());
            return gson.fromJson(obj(res).get("status"), Models.LegalStatus.class);
        } catch (DriveException e) {
            if (e.status == 401) return null;
            throw e;
        }
    }

    @Override public Models.LegalDocument legalDocument(String key, String lang) throws DriveException {
        String q = lang == null || lang.isEmpty() ? "" : "?lang=" + lang.replaceAll("[^A-Za-z-]", "");
        String res = exec(request("/documents/" + key + q, false).get());
        return gson.fromJson(obj(res).get("document"), Models.LegalDocument.class);
    }

    @Override public Models.LegalStatus acceptLegal(Map<String, String> versions, String lang) throws DriveException {
        Map<String, Object> body = new HashMap<>();
        body.put("versions", versions);
        body.put("lang", lang);
        String res = exec(request("/accept", true).header("X-Client", "android").post(RequestBody.create(gson.toJson(body), JSON)));
        return gson.fromJson(obj(res).get("status"), Models.LegalStatus.class);
    }

    @Override public String legalPageUrl(String slug, String lang) {
        return root + PAGE_BASE + slug + (lang == null || lang.isEmpty() ? "" : "?lang=" + lang);
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    private Request.Builder request(String path, boolean authed) throws DriveException {
        Request.Builder b = new Request.Builder().url(root + "/api/v2/legal" + path);
        if (authed) {
            String t = token.get();
            if (t == null || t.isEmpty()) throw new DriveException(401, "no_session", I18n.t("You are not signed in."));
            b.header("Authorization", "Bearer " + t);
        }
        return b;
    }

    private String exec(Request.Builder rb) throws DriveException {
        try (Response r = http.newCall(rb.build()).execute()) {
            String body = r.body() == null ? "" : r.body().string();
            String fresh = r.header("X-Refreshed-Token");
            java.util.function.Consumer<String> onFresh = onTokenRefreshed;
            if (fresh != null && !fresh.isEmpty() && onFresh != null) onFresh.accept(fresh);
            if (!r.isSuccessful()) throw error(r.code(), body);
            return body;
        } catch (DriveException e) {
            throw e;
        } catch (IOException e) {
            throw new DriveException(I18n.f("Network error: %s", e.getMessage()), e);
        }
    }

    private static DriveException error(int status, String body) {
        String message = I18n.f("Request failed (%d)", status);
        String code = null;
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            JsonElement m = o.get("message"), c = o.get("code");
            if (m != null && !m.isJsonNull()) message = m.getAsString();
            if (c != null && !c.isJsonNull()) code = c.getAsString();
        } catch (Exception ignored) { /* not JSON */ }
        return new DriveException(status, code, message);
    }

    private static JsonObject obj(String body) { return JsonParser.parseString(body).getAsJsonObject(); }
}

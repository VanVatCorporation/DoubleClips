package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** {@link PayClient} over HTTP, with the same bearer token as the Drive API. */
public final class HttpPayClient implements PayClient {
    private static final String BASE = "https://pay.vanvatcorp.com/api/v2/pay";
    private final OkHttpClient http = new OkHttpClient();
    private final DriveClient.Auth auth;

    public HttpPayClient(DriveClient.Auth auth) { this.auth = auth; }

    @Override public PlanList storePlans() throws DriveException {
        PlanList l = call(new Request.Builder().url(BASE + "/store/plans"), PlanList.class);
        if (l.plans == null) throw new DriveException(200, null, I18n.t("Unexpected server answer"));
        return l;
    }

    @Override public StoreState storeMe() throws DriveException { return state(new Request.Builder().url(BASE + "/store/me")); }

    @Override public StoreState verifyGoogle(String productId, String purchaseToken) throws DriveException {
        JsonObject o = new JsonObject();
        o.addProperty("productId", productId);
        o.addProperty("purchaseToken", purchaseToken);
        return state(new Request.Builder().url(BASE + "/store/google/verify")
                .post(RequestBody.create(o.toString(), MediaType.parse("application/json"))));
    }

    private StoreState state(Request.Builder b) throws DriveException {
        StoreState s = call(b, StoreState.class);
        if (s.state == null) throw new DriveException(200, null, I18n.t("Unexpected server answer"));
        return s;
    }

    private <T> T call(Request.Builder b, Class<T> type) throws DriveException {
        String token = auth.token();
        if (token != null) b.header("Authorization", "Bearer " + token);
        try (Response r = http.newCall(b.build()).execute()) {
            String body = r.body() == null ? "" : r.body().string();
            String fresh = r.header("X-Refreshed-Token");
            if (fresh != null && !fresh.isEmpty()) auth.onRefreshed(fresh);
            if (!r.isSuccessful()) {
                if (r.code() == 401) auth.onUnauthorized();
                String code = null;
                try { code = JsonParser.parseString(body).getAsJsonObject().get("error").getAsString(); } catch (Exception ignored) { }
                throw new DriveException(r.code(), code, I18n.f("Request failed (%s)", r.code()));
            }
            T result = new Gson().fromJson(body, type);
            if (result == null) throw new DriveException(r.code(), null, I18n.t("Unexpected server answer"));
            return result;
        } catch (DriveException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DriveException(I18n.f("Network error: %s", e.getMessage()), e);
        }
    }
}

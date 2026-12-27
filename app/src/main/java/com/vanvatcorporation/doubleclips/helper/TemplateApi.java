package com.vanvatcorporation.doubleclips.helper;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen.TemplateData;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.RetrofitClient;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.User;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The Templates backend (app.vanvatcorp.com/doubleclips/api, backend v2), the only place the app talks to it.
 * Contract: docs/doubleclips-template-api-v2.md.
 *
 * ONE state cache: every like / bookmark / count the app learns (from a page, a toggle or a view) lands in {@link #STATES},
 * and every screen reads it back through {@link #overlay}. That is what keeps the grid, the preview pager and the Profile
 * lists showing the same numbers, and the listeners below repaint a screen that is underneath another one.
 *
 * All callbacks run on the main thread.
 */
public final class TemplateApi {
    private TemplateApi() { }

    public static final String BASE = "https://app.vanvatcorp.com/doubleclips/api";
    public static final int PAGE_SIZE = 20;

    private static final OkHttpClient CLIENT = new OkHttpClient();
    static final Gson GSON = new Gson();
    static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface ApiCallback<T> {
        void onSuccess(T value);
        void onError(String message);
    }

    public interface StateListener {
        /** A template's like / bookmark / counters changed somewhere in the app. */
        void onTemplateStateChanged(String templateId);
    }

    /** One page of the server's list envelope. */
    public static class Page {
        public String returnResult;
        public TemplateData[] items;
        public String nextCursor;
        public boolean hasMore;
        public boolean personalized;
        public String algorithm;
    }

    // ---- who is asking ---------------------------------------------------------------------------------------------

    /** The signed-in username, or null. (Self-asserted for now: the server has no token for the native apps yet.) */
    public static String viewer(Context context) {
        try {
            User user = AuthRepository.getInstance(context).getCurrentUser();
            return user == null ? null : user.getUsername();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A random id kept on this install: lets the server dedupe views and avoid repeats for a signed-out user. */
    public static String deviceId(Context context) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("template_api", Context.MODE_PRIVATE);
        String id = prefs.getString("deviceId", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("deviceId", id).apply();
        }
        return id;
    }

    // ---- the shared state ------------------------------------------------------------------------------------------

    /** What the server last said about one template, for this viewer. */
    public static final class State {
        public boolean isLiked, isBookmarked;
        public int viewCount, useCount, heartCount, bookmarkCount, commentCount, shareCount;

        public void applyTo(TemplateData data) {
            data.isLiked = isLiked;
            data.isBookmarked = isBookmarked;
            data.setStats(viewCount, useCount, heartCount, bookmarkCount, commentCount, shareCount);
        }
    }

    private static final Map<String, State> STATES = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<StateListener> LISTENERS = new CopyOnWriteArrayList<>();
    /** The account the cached flags belong to; a different one (sign in / out) must not inherit them. */
    private static volatile String stateOwner = null;

    static void ownerCheck(Context context) {
        String now = viewer(context);
        String owner = now == null ? "" : now.toLowerCase();
        if (stateOwner == null || !stateOwner.equals(owner)) {
            STATES.clear();
            CreatorApi.forget();
            stateOwner = owner;
        }
    }

    public static void addStateListener(StateListener l) { LISTENERS.addIfAbsent(l); }
    public static void removeStateListener(StateListener l) { LISTENERS.remove(l); }

    private static void notifyChanged(String templateId) {
        MAIN.post(() -> { for (StateListener l : LISTENERS) l.onTemplateStateChanged(templateId); });
    }

    private static String key(String id) { return id == null ? "" : id.toLowerCase(); }

    /** Brings a template object up to date with the newest thing the app knows about it. */
    public static void overlay(Context context, TemplateData data) {
        ownerCheck(context);
        State s = STATES.get(key(data.getTemplateId()));
        if (s != null) s.applyTo(data);
    }

    /** Anything the server sends about a template is the newest truth: remember it. */
    private static void remember(TemplateData d) {
        State s = new State();
        s.isLiked = d.isLiked;
        s.isBookmarked = d.isBookmarked;
        s.viewCount = d.getViewCount();
        s.useCount = d.getUseCount();
        s.heartCount = d.getHeartCount();
        s.bookmarkCount = d.getBookmarkCount();
        s.commentCount = d.getCommentCount();
        s.shareCount = d.getShareCount();
        STATES.put(key(d.getTemplateId()), s);
        CreatorApi.learn(d.getTemplateAuthor(), d.isFollowingAuthor);
    }

    // ---- lists ----------------------------------------------------------------------------------------------------

    public static void fetchPage(Context context, TemplateFeedSource source, String cursor, int limit, ApiCallback<Page> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        String path;
        switch (source.kind) {
            case LIKED: path = "/templates/liked"; break;
            case BOOKMARKED: path = "/templates/bookmarked"; break;
            case SEARCH:
            case AUTHOR:
            case MINE: path = "/templates"; break;
            case FEED:
            default: path = "/templates/feed"; break;
        }
        HttpUrl.Builder url = HttpUrl.get(BASE + path).newBuilder().addQueryParameter("limit", String.valueOf(limit));
        if (cursor != null && !cursor.isEmpty()) url.addQueryParameter("cursor", cursor);
        if (source.kind == TemplateFeedSource.Kind.SEARCH) url.addQueryParameter("q", source.query);
        String viewer = viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);   // query, not a header: OkHttp rejects non-ASCII header values
        if (source.kind == TemplateFeedSource.Kind.MINE) {
            // "My templates" = the templates whose author is this account (the same endpoint as browse, filtered by author).
            if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }
            url.addQueryParameter("author", viewer);
            url.addQueryParameter("sort", "new");
        }

        if (source.kind == TemplateFeedSource.Kind.AUTHOR) url.addQueryParameter("author", source.query).addQueryParameter("sort", "new");

        send(app, new Request.Builder().url(url.build()).get(), body -> {
            Page page = GSON.fromJson(body, Page.class);
            if (page == null || page.items == null) page = emptyPage();
            for (TemplateData d : page.items) remember(d);
            return page;
        }, callback);
    }

    private static Page emptyPage() {
        Page p = new Page();
        p.items = new TemplateData[0];
        return p;
    }

    // ---- like / bookmark ------------------------------------------------------------------------------------------

    private static final Map<String, Integer> LATEST = new ConcurrentHashMap<>();

    private static synchronized int nextTicket(String key) {
        Integer c = LATEST.get(key);
        int n = c == null ? 1 : c + 1;
        LATEST.put(key, n);
        return n;
    }

    /** Sets (not flips) the like: a retry or a double tap cannot undo itself. Needs a signed-in user. */
    public static void setLike(Context context, String templateId, boolean liked, ApiCallback<State> callback) {
        setInteraction(context, "/toggle-like", "liked", "isLiked", templateId, liked, callback);
    }

    public static void setBookmark(Context context, String templateId, boolean bookmarked, ApiCallback<State> callback) {
        setInteraction(context, "/toggle-bookmark", "bookmarked", "isBookmarked", templateId, bookmarked, callback);
    }

    private static void setInteraction(Context context, String path, String flagName, String answerFlag,
                                       String templateId, boolean value, ApiCallback<State> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        String viewer = viewer(app);
        if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }

        // Only the newest tap per template + kind reports back, so a slow older answer cannot overwrite a newer one.
        final String latestKey = path + "|" + key(templateId);
        final int ticket = nextTicket(latestKey);

        JsonObject json = new JsonObject();
        json.addProperty("username", viewer);
        json.addProperty("templateId", templateId);
        json.addProperty(flagName, value);

        send(app, new Request.Builder().url(BASE + path).post(RequestBody.create(json.toString(), JSON)), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            State s = copyOf(STATES.get(key(templateId)));
            if (o.has(answerFlag)) {
                if ("isLiked".equals(answerFlag)) s.isLiked = o.get("isLiked").getAsBoolean();
                else s.isBookmarked = o.get("isBookmarked").getAsBoolean();
            }
            readCounts(o, s);
            STATES.put(key(templateId), s);
            notifyChanged(templateId);
            return s;
        }, new ApiCallback<State>() {
            @Override public void onSuccess(State v) {
                Integer current = LATEST.get(latestKey);
                if (current != null && current == ticket) callback.onSuccess(v);
            }
            @Override public void onError(String message) {
                Integer current = LATEST.get(latestKey);
                if (current != null && current == ticket) callback.onError(message);
            }
        });
    }

    // ---- view / use -----------------------------------------------------------------------------------------------

    /** The template came on screen. The server counts it once per viewer per 30 minutes. */
    public static void postView(Context context, String templateId) {
        postCounter(context, "/increment-view", templateId, "newViewCount", (s, n) -> s.viewCount = n);
    }

    /** The template was actually used (exported). */
    public static void postUse(Context context, String templateId) {
        postCounter(context, "/increment-use", templateId, "newUseCount", (s, n) -> s.useCount = n);
    }

    /** The link was sent to an app or copied. {@code id} = a template, or {@link #assetKey} of an asset. Listeners hear the new number. */
    public static void postShare(Context context, String id) {
        postCounter(context, "/templates/" + id + "/share", id, "newShareCount", (s, n) -> s.shareCount = n);
    }

    /** What the server calls an asset where templates and assets are counted together (comments, shares). */
    public static String assetKey(String assetId) { return "asset-" + assetId; }

    /** The share count learnt since the app started, or {@code otherwise} when there is none. */
    public static int shareCountOf(String id, int otherwise) {
        State s = STATES.get(key(id));
        return s == null ? otherwise : s.shareCount;
    }

    /** Sends a report about a template; the reasons are those of the assets. Needs a signed-in user. */
    public static void report(Context context, String templateId, String reason, String note, ApiCallback<Boolean> callback) {
        JsonObject json = new JsonObject();
        json.addProperty("reason", reason);
        json.addProperty("note", note);
        send(context.getApplicationContext(), new Request.Builder().url(BASE + "/templates/" + templateId + "/report")
                .post(RequestBody.create(json.toString(), JSON)), body -> Boolean.TRUE, callback);
    }

    private interface CountSetter { void set(State s, int n); }

    private static void postCounter(Context context, String path, String templateId, String answerField, CountSetter setter) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        JsonObject json = new JsonObject();
        json.addProperty("templateId", templateId);
        String viewer = viewer(app);
        if (viewer != null) json.addProperty("username", viewer);

        send(app, new Request.Builder().url(BASE + path).post(RequestBody.create(json.toString(), JSON)), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            if (o.has(answerField)) {
                State s = copyOf(STATES.get(key(templateId)));
                setter.set(s, o.get(answerField).getAsInt());
                STATES.put(key(templateId), s);
                notifyChanged(templateId);
            }
            return Boolean.TRUE;
        }, new ApiCallback<Boolean>() {   // fire and forget: a lost counter must never bother the user
            @Override public void onSuccess(Boolean v) { }
            @Override public void onError(String message) { }
        });
    }

    // ---- one template (a tapped notification) --------------------------------------------------------------------

    /** One template by id, for a notification that points at it. */
    public static void fetchOne(Context context, String templateId, ApiCallback<TemplateData> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        HttpUrl.Builder url = HttpUrl.get(BASE + "/templates/").newBuilder().addPathSegment(templateId);
        String viewer = viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        send(app, new Request.Builder().url(url.build()).get(), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            TemplateData d = GSON.fromJson(o.get("item"), TemplateData.class);
            if (d == null) throw new IllegalStateException("no item");
            remember(d);
            return d;
        }, callback);
    }

    // ---- push registration ------------------------------------------------------------------------------------------

    /** Tells the server this install can receive pushes (FCM token), for the signed-in account, in the app's language. */
    public static void registerPush(Context context, String token, String language, int tzOffsetMinutes, ApiCallback<Boolean> callback) {
        final Context app = context.getApplicationContext();
        String viewer = viewer(app);
        // The server only accepts this with the account's login token (Bearer), so nobody can attach a phone to someone else's account.
        String jwt = RetrofitClient.getInstance(app).getAuthToken();
        if (viewer == null || jwt == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }
        JsonObject json = new JsonObject();
        json.addProperty("username", viewer);
        json.addProperty("token", token);
        json.addProperty("platform", "fcm");
        json.addProperty("language", language);
        json.addProperty("tz", tzOffsetMinutes);
        send(app, new Request.Builder().url(BASE + "/templates/push/register")
                        .post(RequestBody.create(json.toString(), JSON)),
                body -> Boolean.TRUE, callback);
    }

    public static void unregisterPush(Context context, String token, ApiCallback<Boolean> callback) {
        final Context app = context.getApplicationContext();
        JsonObject json = new JsonObject();
        json.addProperty("token", token);
        send(app, new Request.Builder().url(BASE + "/templates/push/unregister").post(RequestBody.create(json.toString(), JSON)),
                body -> Boolean.TRUE, callback);
    }

    // ---- comments ----------------------------------------------------------------------------------------------------

    public static final int COMMENT_MAX_CHARS = 5000;
    private static final String HOST = "https://app.vanvatcorp.com";

    public static final class CommentMedia {
        /** "image", "video" or "audio". */
        public String type;
        public String name;
        public String url;
    }

    public static final class Comment {
        public String commentId, username, text, replyToCommentId;
        public long createdMs;
        public int likeCount;
        public boolean isLiked;
        public final java.util.List<CommentMedia> media = new java.util.ArrayList<>();
    }

    public static final class CommentPage {
        public final java.util.List<Comment> comments = new java.util.ArrayList<>();
        public boolean hasMore;
        /** false = the author turned comments off. */
        public boolean commentsEnabled = true;
    }

    public static final class DeleteResult {
        public final java.util.List<String> deletedIds = new java.util.ArrayList<>();
        public int commentCount;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    /** Adds the account's login token (when there is one): the server then knows which account is asking. */
    private static Request.Builder authed(Context app, Request.Builder builder) {
        String jwt = RetrofitClient.getInstance(app).getAuthToken();
        return jwt == null ? builder : builder.header("Authorization", "Bearer " + jwt);
    }

    private static void setCommentCount(String templateId, int count) {
        State s = copyOf(STATES.get(key(templateId)));
        s.commentCount = count;
        STATES.put(key(templateId), s);
        notifyChanged(templateId);
    }

    /** One page of a template's comments, newest first (replies are in the same list: group them with replyToCommentId). */
    public static void fetchComments(Context context, String templateId, int page, ApiCallback<CommentPage> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        HttpUrl.Builder url = HttpUrl.get(BASE + "/fetch-comments/").newBuilder().addPathSegment(templateId)
                .addQueryParameter("page", String.valueOf(page)).addQueryParameter("limit", "30");
        String viewer = viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        send(app, new Request.Builder().url(url.build()).get(), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            CommentPage result = new CommentPage();
            result.hasMore = o.has("hasMore") && o.get("hasMore").getAsBoolean();
            if (o.has("commentsEnabled") && !o.get("commentsEnabled").isJsonNull()) result.commentsEnabled = o.get("commentsEnabled").getAsBoolean();
            JsonArray array = o.has("comments") && o.get("comments").isJsonArray() ? o.getAsJsonArray("comments") : new JsonArray();
            for (JsonElement element : array) {
                JsonObject c = element.getAsJsonObject();
                Comment x = new Comment();
                x.commentId = str(c, "commentId");
                x.username = str(c, "username");
                x.text = str(c, "commentText");
                x.replyToCommentId = str(c, "replyToCommentId");
                x.createdMs = c.has("created_at") && !c.get("created_at").isJsonNull() ? c.get("created_at").getAsLong() : 0;
                x.likeCount = c.has("likeCount") && !c.get("likeCount").isJsonNull() ? c.get("likeCount").getAsInt() : 0;
                x.isLiked = c.has("isLiked") && !c.get("isLiked").isJsonNull() && c.get("isLiked").getAsBoolean();
                if (c.has("media") && c.get("media").isJsonArray()) {
                    for (JsonElement m : c.getAsJsonArray("media")) {
                        JsonObject mo = m.getAsJsonObject();
                        CommentMedia media = new CommentMedia();
                        media.type = str(mo, "mediaType");
                        media.name = str(mo, "mediaFilename");
                        String link = str(mo, "mediaUrl");
                        media.url = link == null ? null : (link.startsWith("http") ? link : HOST + link);
                        x.media.add(media);
                    }
                }
                if (x.commentId != null) result.comments.add(x);
            }
            return result;
        }, callback);
    }

    /** Posts a text comment (or a reply). Answers the template's new comment count. */
    public static void postComment(Context context, String templateId, String text, String replyToCommentId, ApiCallback<Integer> callback) {
        postComment(context, templateId, text, replyToCommentId, null, callback);
    }

    /** What the server takes as a comment attachment: type -> max bytes (images 5 MB, video 50 MB, audio 10 MB). */
    public static final int COMMENT_MAX_FILES = 5;

    /** The server's kind ("image", "video", "audio") for a MIME type it accepts, else null. */
    public static String commentMediaKind(String mime) {
        if (mime == null) return null;
        switch (mime.toLowerCase(java.util.Locale.ROOT)) {
            case "image/jpeg": case "image/png": case "image/gif": case "image/webp": return "image";
            case "video/mp4": case "video/webm": case "video/quicktime": return "video";
            case "audio/mpeg": case "audio/mp3": case "audio/wav": case "audio/ogg": return "audio";
            default: return null;
        }
    }

    private static long commentMaxBytes(String kind) {
        return "video".equals(kind) ? 50L << 20 : "audio".equals(kind) ? 10L << 20 : 5L << 20;
    }

    /** null = fine, else the reason (a string the UI can show) why this picked file cannot be attached. */
    public static String checkCommentFile(Context context, android.net.Uri uri) {
        String mime = context.getContentResolver().getType(uri);
        String kind = commentMediaKind(mime);
        if (kind == null) return context.getString(com.vanvatcorporation.doubleclips.R.string.comment_attach_bad_type);
        long size = commentFileSize(context, uri);
        if (size > commentMaxBytes(kind)) return context.getString(com.vanvatcorporation.doubleclips.R.string.comment_attach_too_large);
        return null;
    }

    private static long commentFileSize(Context context, android.net.Uri uri) {
        try (android.database.Cursor c = context.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) { }
        return 0;
    }

    private static String commentFileName(Context context, android.net.Uri uri, String mime) {
        try (android.database.Cursor c = context.getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) { }
        return "attachment." + (mime.contains("/") ? mime.substring(mime.indexOf('/') + 1) : "bin");
    }

    /** A request body that streams a picked file (no copy in memory: videos can be 50 MB). */
    private static RequestBody streamBody(Context app, android.net.Uri uri, String mime, long size) {
        return new RequestBody() {
            @Override public MediaType contentType() { return MediaType.parse(mime); }
            @Override public long contentLength() { return size > 0 ? size : -1; }
            @Override public void writeTo(okio.BufferedSink sink) throws IOException {
                try (java.io.InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException(I18n.t("Cannot read the file"));
                    byte[] buffer = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buffer)) > 0) sink.write(buffer, 0, n);
                }
            }
        };
    }

    /** Posts a comment (or a reply) with up to 5 attachments (files picked on the phone). Answers the template's new comment count. */
    public static void postComment(Context context, String templateId, String text, String replyToCommentId, java.util.List<android.net.Uri> files, ApiCallback<Integer> callback) {
        final Context app = context.getApplicationContext();
        String viewer = viewer(app);
        if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }
        MultipartBody.Builder form = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("templateId", templateId)
                .addFormDataPart("username", viewer)
                .addFormDataPart("commentText", text);
        if (replyToCommentId != null) form.addFormDataPart("replyToCommentId", replyToCommentId);
        if (files != null) {
            for (android.net.Uri uri : files) {
                String mime = app.getContentResolver().getType(uri);
                if (commentMediaKind(mime) == null) { MAIN.post(() -> callback.onError(app.getString(com.vanvatcorporation.doubleclips.R.string.comment_attach_bad_type))); return; }
                form.addFormDataPart("mediaFiles", commentFileName(app, uri, mime), streamBody(app, uri, mime, commentFileSize(app, uri)));
            }
        }
        send(app, new Request.Builder().url(BASE + "/post-comment").post(form.build()), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            int count = o.has("commentCount") ? o.get("commentCount").getAsInt() : -1;
            if (count >= 0) setCommentCount(templateId, count);
            return count;
        }, callback);
    }

    /** Sets (not flips) the viewer's like on a comment. The answer carries the comment's new isLiked / likeCount. */
    public static void setCommentLike(Context context, String commentId, boolean liked, ApiCallback<Comment> callback) {
        final Context app = context.getApplicationContext();
        String viewer = viewer(app);
        if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }
        JsonObject json = new JsonObject();
        json.addProperty("username", viewer);
        json.addProperty("commentId", commentId);
        json.addProperty("liked", liked);
        send(app, new Request.Builder().url(BASE + "/toggle-comment-like").post(RequestBody.create(json.toString(), JSON)), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            Comment c = new Comment();
            c.commentId = commentId;
            c.isLiked = o.has("isLiked") && o.get("isLiked").getAsBoolean();
            c.likeCount = o.has("likeCount") ? o.get("likeCount").getAsInt() : 0;
            return c;
        }, callback);
    }

    /** Deletes the viewer's own comment; its replies go with it. */
    public static void deleteComment(Context context, String templateId, String commentId, ApiCallback<DeleteResult> callback) {
        final Context app = context.getApplicationContext();
        String viewer = viewer(app);
        if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }
        JsonObject json = new JsonObject();
        json.addProperty("username", viewer);
        json.addProperty("commentId", commentId);
        send(app, new Request.Builder().url(BASE + "/delete-comment").post(RequestBody.create(json.toString(), JSON)), body -> {
            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
            DeleteResult r = new DeleteResult();
            if (o.has("deletedIds") && o.get("deletedIds").isJsonArray()) for (JsonElement e : o.getAsJsonArray("deletedIds")) r.deletedIds.add(e.getAsString());
            r.commentCount = o.has("commentCount") ? o.get("commentCount").getAsInt() : -1;
            if (r.commentCount >= 0) setCommentCount(templateId, r.commentCount);
            return r;
        }, callback);
    }

    // ---- search: hot searches, suggestions, the search log -----------------------------------------------------------

    /** The hot searches ("Trending"), best first. Rows are strings or {query, count?, hot?}; see {@link TemplateSearchParse}. */
    public static void fetchTrending(Context context, int limit, ApiCallback<java.util.List<TrendingSearch>> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        HttpUrl.Builder url = HttpUrl.get(BASE + "/templates/search/trending").newBuilder()
                .addQueryParameter("limit", String.valueOf(limit));
        String viewer = viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        send(app, new Request.Builder().url(url.build()).get(),
                body -> TemplateSearchParse.trending(GSON.fromJson(body, Object.class)), callback);
    }

    /** Suggested searches for what was typed; an empty prefix asks for "you may like" (personal, by the viewer). */
    public static void fetchSuggestions(Context context, String prefix, int limit, ApiCallback<java.util.List<String>> callback) {
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        HttpUrl.Builder url = HttpUrl.get(BASE + "/templates/search/suggest").newBuilder()
                .addQueryParameter("q", prefix == null ? "" : prefix)
                .addQueryParameter("limit", String.valueOf(limit));
        String viewer = viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        send(app, new Request.Builder().url(url.build()).get(),
                body -> TemplateSearchParse.suggestions(GSON.fromJson(body, Object.class)), callback);
    }

    /** Tells the server a search was submitted, so it can rank "Trending". Best effort: nobody waits for it. */
    public static void logSearch(Context context, String query) {
        if (query == null || query.trim().isEmpty()) return;
        final Context app = context.getApplicationContext();
        ownerCheck(app);
        JsonObject json = new JsonObject();
        json.addProperty("query", query.trim());
        String viewer = viewer(app);
        if (viewer != null) json.addProperty("username", viewer);
        send(app, new Request.Builder().url(BASE + "/templates/search/log").post(RequestBody.create(json.toString(), JSON)),
                body -> Boolean.TRUE, new ApiCallback<Boolean>() {
                    @Override public void onSuccess(Boolean v) { }
                    @Override public void onError(String message) { }
                });
    }

    // ---- "My statistics" -----------------------------------------------------------------------------------------------

    /**
     * Profile -> Statistics: totals, other people's activity per local day for the last {@code days} days and the same number of
     * days before them, and the account's templates with their counters. The server counts; nothing pages through the list.
     * Needs an account (I18n.t("Login required") otherwise). @param days 7..90
     */
    public static void fetchAuthorStats(Context context, int days, ApiCallback<AuthorStats> callback) {
        final Context app = context.getApplicationContext();
        String viewer = viewer(app);
        if (viewer == null) { MAIN.post(() -> callback.onError(I18n.t("Login required"))); return; }

        // The days are the user's LOCAL days: tell the server how far this phone is from UTC (minutes east, Vietnam = 420).
        int tzMinutes = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
        HttpUrl.Builder url = HttpUrl.get(BASE + "/templates/stats").newBuilder()
                .addQueryParameter("days", String.valueOf(days))
                .addQueryParameter("tz", String.valueOf(tzMinutes))
                .addQueryParameter("viewer", viewer);      // query, not a header: OkHttp rejects non-ASCII header values
        send(app, new Request.Builder().url(url.build()).get(), body -> {
            AuthorStats stats = GSON.fromJson(body, AuthorStats.class);
            if (stats == null) throw new IOException("empty");
            return stats;
        }, callback);
    }

    // ---- plumbing -------------------------------------------------------------------------------------------------

    interface Parser<T> { T parse(String body) throws Exception; }

    private static State copyOf(State from) {
        State s = new State();
        if (from != null) {
            s.isLiked = from.isLiked; s.isBookmarked = from.isBookmarked;
            s.viewCount = from.viewCount; s.useCount = from.useCount; s.heartCount = from.heartCount;
            s.bookmarkCount = from.bookmarkCount; s.commentCount = from.commentCount; s.shareCount = from.shareCount;
        }
        return s;
    }

    private static void readCounts(JsonObject o, State s) {
        if (o.has("viewCount")) s.viewCount = o.get("viewCount").getAsInt();
        if (o.has("useCount")) s.useCount = o.get("useCount").getAsInt();
        if (o.has("heartCount")) s.heartCount = o.get("heartCount").getAsInt();
        if (o.has("bookmarkCount")) s.bookmarkCount = o.get("bookmarkCount").getAsInt();
        if (o.has("commentCount")) s.commentCount = o.get("commentCount").getAsInt();
        if (o.has("shareCount")) s.shareCount = o.get("shareCount").getAsInt();
    }

    static <T> void send(Context app, Request.Builder request, Parser<T> parser, ApiCallback<T> callback) {
        request.header("X-Device-Id", deviceId(app));
        authed(app, request);      // every call: the server only believes the login token, never a username in the request
        CLIENT.newCall(request.build()).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException e) {
                MAIN.post(() -> callback.onError(I18n.t("No connection")));
            }

            @Override public void onResponse(Call call, Response response) {
                try (Response r = response) {
                    String body = r.body() == null ? "" : r.body().string();
                    if (!r.isSuccessful()) {
                        String message = I18n.f("Error %s", r.code());
                        try {
                            JsonObject o = new JsonParser().parse(body).getAsJsonObject();
                            if (o.has("returnResult")) message = o.get("returnResult").getAsString();
                        } catch (RuntimeException ignored) { /* not JSON */ }
                        final String m = message;
                        MAIN.post(() -> callback.onError(m));
                        return;
                    }
                    final T value = parser.parse(body);
                    MAIN.post(() -> callback.onSuccess(value));
                } catch (Exception e) {
                    MAIN.post(() -> callback.onError(I18n.t("Bad response")));
                }
            }
        });
    }
}

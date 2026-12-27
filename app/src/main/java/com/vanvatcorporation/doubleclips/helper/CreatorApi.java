package com.vanvatcorporation.doubleclips.helper;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.RequestBody;

/**
 * The people behind the templates, assets and comments: their page (name, bio, links, numbers), who follows whom, and following
 * (desktop and iOS: CreatorApi). Contract: docs/doubleclips-template-api-v2.md, "Creators".
 *
 * Who the signed-in account follows is kept in ONE place ({@link #isFollowing}), so a tap on the plus of a template, the button of
 * a page and the rows of a list always agree. An older server says nothing about following: the answer is then null and no
 * follow button is shown. All callbacks run on the main thread.
 */
public final class CreatorApi {
    private CreatorApi() { }

    public static final int MAX_NAME = 40, MAX_BIO = 300, MAX_LINKS = 5;

    /** A creator's page, as everybody sees it. Everything the person did not write is null / empty. */
    public static final class Creator {
        public String username, displayName, bio;
        public List<String> links = new ArrayList<>();
        public int followerCount, followingCount, templateCount;
        public long likeCount, useCount;
        public boolean isFollowing, isMe;

        /** The name they chose, else the username. */
        public String title() { return displayName == null || displayName.trim().isEmpty() ? username : displayName; }
        public List<String> links() { return links == null ? Collections.<String>emptyList() : links; }
    }

    /** One page of followers / following. */
    public static final class People {
        public List<Creator> items = new ArrayList<>();
        public String nextCursor;
        public boolean hasMore;
    }

    public interface FollowListener { void onFollowChanged(String username); }

    // ---- who I follow ----------------------------------------------------------------------------------------------

    private static final Map<String, Boolean> FOLLOWS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> TICKETS = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<FollowListener> LISTENERS = new CopyOnWriteArrayList<>();

    static String key(String username) { return username == null ? "" : username.trim().toLowerCase(Locale.ROOT); }

    public static boolean same(String a, String b) { return !key(a).isEmpty() && key(a).equals(key(b)); }

    /** null = not known (an older server). */
    public static Boolean isFollowing(String username) { return FOLLOWS.get(key(username)); }

    /** True when a follow button makes sense: the server knows about following and it is someone else. */
    public static boolean canFollow(Context context, String username) {
        return isFollowing(username) != null && !same(username, TemplateApi.viewer(context));
    }

    /** What a server answer said about following somebody. */
    static void learn(String username, Boolean following) {
        if (following != null && !key(username).isEmpty()) FOLLOWS.put(key(username), following);
    }

    /** Another account (or none) is signed in: its follows are not the last one's. */
    static void forget() { FOLLOWS.clear(); }

    public static void addListener(FollowListener l) { LISTENERS.addIfAbsent(l); }
    public static void removeListener(FollowListener l) { LISTENERS.remove(l); }

    private static void set(String username, boolean following) {
        FOLLOWS.put(key(username), following);
        for (FollowListener l : LISTENERS) l.onFollowChanged(username);
    }

    /**
     * Follow / unfollow: every button answers at once, the request carries the wanted state (a retry cannot undo itself), and a
     * refusal puts the buttons back. Call it on the main thread. @param callback gets the creator's new number of followers
     */
    public static void setFollowing(Context context, String username, boolean want, TemplateApi.ApiCallback<Integer> callback) {
        final Context app = context.getApplicationContext();
        TemplateApi.ownerCheck(app);
        if (TemplateApi.viewer(app) == null) { callback.onError(I18n.t("Login required")); return; }
        final Boolean before = isFollowing(username);
        final Integer last = TICKETS.get(key(username));
        final int ticket = last == null ? 1 : last + 1;
        TICKETS.put(key(username), ticket);
        set(username, want);

        JsonObject json = new JsonObject();
        json.addProperty("following", want);
        Request.Builder request = new Request.Builder().url(url(username, "follow").build()).post(RequestBody.create(json.toString(), TemplateApi.JSON));
        TemplateApi.send(app, request, body -> TemplateApi.GSON.fromJson(body, JsonObject.class).get("followerCount").getAsInt(),
                new TemplateApi.ApiCallback<Integer>() {
                    @Override public void onSuccess(Integer followers) {
                        if (Integer.valueOf(ticket).equals(TICKETS.get(key(username)))) callback.onSuccess(followers);
                    }
                    @Override public void onError(String message) {
                        if (!Integer.valueOf(ticket).equals(TICKETS.get(key(username)))) return;   // a newer tap decides
                        set(username, before != null && before);
                        callback.onError(message);
                    }
                });
    }

    // ---- pages -----------------------------------------------------------------------------------------------------

    private static HttpUrl.Builder url(String username, String tail) {
        HttpUrl.Builder b = HttpUrl.get(TemplateApi.BASE + "/templates/creators").newBuilder().addPathSegment(username);
        return tail == null ? b : b.addPathSegment(tail);
    }

    /** The picture. The address works for any username; it answers 404 when the person has none (see {@link CreatorAvatars}). */
    public static String avatarUrl(String username) { return url(username, "avatar").build().toString(); }

    public static void fetch(Context context, String username, TemplateApi.ApiCallback<Creator> callback) {
        final Context app = context.getApplicationContext();
        TemplateApi.ownerCheck(app);
        HttpUrl.Builder url = url(username, null);
        String viewer = TemplateApi.viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        TemplateApi.send(app, new Request.Builder().url(url.build()).get(), body -> {
            Creator c = TemplateApi.GSON.fromJson(TemplateApi.GSON.fromJson(body, JsonObject.class).get("creator"), Creator.class);
            if (c == null || c.username == null) throw new IllegalStateException("no creator");
            learn(c.username, c.isFollowing);
            return c;
        }, callback);
    }

    /** The people who follow {@code username} ({@code followers}), or whom they follow; newest first. */
    public static void fetchPeople(Context context, String username, boolean followers, String cursor, TemplateApi.ApiCallback<People> callback) {
        final Context app = context.getApplicationContext();
        TemplateApi.ownerCheck(app);
        HttpUrl.Builder url = url(username, followers ? "followers" : "following").addQueryParameter("limit", "30");
        if (cursor != null) url.addQueryParameter("cursor", cursor);
        String viewer = TemplateApi.viewer(app);
        if (viewer != null) url.addQueryParameter("viewer", viewer);
        TemplateApi.send(app, new Request.Builder().url(url.build()).get(), body -> {
            People p = TemplateApi.GSON.fromJson(body, People.class);
            if (p == null || p.items == null) p = new People();
            for (Creator c : p.items) learn(c.username, c.isFollowing);
            return p;
        }, callback);
    }

    /** Saves my page (all three parts are replaced). */
    public static void saveMine(Context context, String displayName, String bio, List<String> links, TemplateApi.ApiCallback<Boolean> callback) {
        JsonObject json = new JsonObject();
        json.addProperty("displayName", displayName);
        json.addProperty("bio", bio);
        JsonArray array = new JsonArray();
        for (String l : links) array.add(l);
        json.add("links", array);
        TemplateApi.send(context.getApplicationContext(), new Request.Builder().url(TemplateApi.BASE + "/templates/creators/me")
                .post(RequestBody.create(json.toString(), TemplateApi.JSON)), body -> Boolean.TRUE, callback);
    }
}

package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A pack: a curated list of community assets by one person. The list cards carry the counts and up to 4 cover pictures; the
 * detail also carries {@link #items} (the assets shown right now). My own packs carry {@link #assetIds} and a {@link #state}.
 */
public final class CommunityPack {
    /** Listed and searchable / only by its link / only its owner. */
    public static final String PUBLIC = "public", UNLISTED = "unlisted", PRIVATE = "private";

    public final String id;
    public final String title;
    public final String description;
    public final List<String> tags;
    public final String ownerName;
    /** How many of its assets are shown right now. */
    public final int itemCount;
    public final List<String> covers;
    public final long downloads;
    public final int heartCount, bookmarkCount, commentCount;
    public final boolean commentsEnabled;
    public final long createdAt;
    /** The assets (detail only; empty on cards). */
    public final List<CommunityAsset> items;
    /** Every asset id in the pack, in order (my packs only; empty otherwise). */
    public final List<String> assetIds;
    /** "public" or "review" (my packs only; null otherwise). */
    public final String state;
    /** {@link #PUBLIC}, {@link #UNLISTED} or {@link #PRIVATE}. */
    public final String visibility;
    /** The web page that opens it; null for a private one. */
    public final String shareUrl;
    /** I made it (known only when it was opened signed in). */
    public final boolean mine;

    private CommunityPack(DriveClient drive, JsonObject o) {
        id = DriveJson.str(o, "id");
        String t = DriveJson.str(o, "title");
        title = t == null || t.trim().isEmpty() ? I18n.t("Untitled") : t.trim();
        description = DriveJson.str(o, "description");
        tags = Collections.unmodifiableList(DriveJson.strings(o, "tags"));
        ownerName = DriveJson.str(o, "ownerName");
        itemCount = (int) DriveJson.lng(o, "itemCount", 0);
        List<String> c = new ArrayList<>();
        for (String u : DriveJson.strings(o, "covers")) c.add(drive.absoluteUrl(u));
        covers = Collections.unmodifiableList(c);
        downloads = DriveJson.lng(o, "downloads", 0);
        heartCount = (int) DriveJson.lng(o, "heartCount", 0);
        bookmarkCount = (int) DriveJson.lng(o, "bookmarkCount", 0);
        commentCount = (int) DriveJson.lng(o, "commentCount", 0);
        JsonElement ce = o.get("commentsEnabled");
        commentsEnabled = !(ce != null && ce.isJsonPrimitive() && !ce.getAsBoolean());
        createdAt = Models.parseDate(DriveJson.str(o, "createdAt"));
        List<CommunityAsset> list = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : (JsonArray) array) {
                if (!e.isJsonObject()) continue;
                try {
                    list.add(CommunityAsset.fromJson(drive, e.getAsJsonObject()));
                } catch (DriveException bad) {
                    // one unreadable asset must not hide the others
                }
            }
        }
        items = Collections.unmodifiableList(list);
        assetIds = Collections.unmodifiableList(DriveJson.strings(o, "assetIds"));
        state = DriveJson.str(o, "state");
        String v = DriveJson.str(o, "visibility");
        visibility = PRIVATE.equals(v) || UNLISTED.equals(v) ? v : PUBLIC;
        shareUrl = DriveJson.str(o, "shareUrl");
        JsonElement own = o.get("mine");
        mine = own != null && own.isJsonPrimitive() && own.getAsBoolean();
    }

    static CommunityPack fromJson(DriveClient drive, JsonObject o) throws DriveException {
        CommunityPack p = new CommunityPack(drive, o);
        if (p.id == null || p.id.isEmpty()) throw new DriveException(0, "bad_answer", I18n.t("The server's answer has no pack id."));
        return p;
    }

    /** Whether an asset of this kind can be in a collection. */
    public static boolean holds(AssetKind kind) {
        return kind == AssetKind.VIDEO || kind == AssetKind.IMAGE || kind == AssetKind.AUDIO || kind == AssetKind.FOLDER;
    }

    private static final java.util.regex.Pattern LINK = java.util.regex.Pattern.compile(
            "^(?:https?://)?openeditz\\.vanvatcorp\\.com/collections/([0-9a-fA-F-]{36})/?(?:[?#].*)?$");

    /** The id in a collection's link, or null when the text is not such a link. */
    public static String idFromLink(String text) {
        java.util.regex.Matcher m = LINK.matcher(text == null ? "" : text.trim());
        return m.matches() ? m.group(1).toLowerCase(java.util.Locale.ROOT) : null;
    }

    @Override public boolean equals(Object other) { return other instanceof CommunityPack && ((CommunityPack) other).id.equals(id); }
    @Override public int hashCode() { return id.hashCode(); }
    @Override public String toString() { return title; }
}

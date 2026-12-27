package com.vanvatcorporation.drivekit;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Assets API (docs/vanvat-drive-assets-api.md; desktop and iOS: AssetsClient): community assets on top of Van Vat Drive.
 * Browsing is public (no login). Downloading and reporting need the account; a download is charged to the DOWNLOADER's
 * daily allowance, never the poster's. Every call blocks: run it on a worker thread.
 */
public final class AssetsClient {
    public static final String SORT_NEW = "new";
    public static final String SORT_POPULAR = "popular";
    public static final int PAGE_SIZE = 24;

    /** The reasons the server accepts for a report. */
    public static final String[] REPORT_REASONS = { "spam", "copyright", "inappropriate", "malware", "other" };

    /** One page of the catalog; {@code next} is the cursor for the page after it, or null at the end. */
    public static final class Page {
        public final List<CommunityAsset> items;
        public final String next;
        Page(List<CommunityAsset> items, String next) { this.items = items; this.next = next; }
    }

    /** One hot search, as the server ranks it. */
    public static final class HotSearch {
        public final String text;
        /** How many searches it had lately; null = the server sent no count (a title that tops the list up). */
        public final Integer count;
        /** Gets the little flame. */
        public final boolean hot;
        HotSearch(String text, Integer count, boolean hot) { this.text = text; this.count = count; this.hot = hot; }
    }

    private final DriveClient drive;
    private final File cacheRoot;

    /** @param cacheRoot where downloaded assets are kept (Cache/Assets/{id}/{file name} inside it) */
    public AssetsClient(DriveClient drive, File cacheRoot) {
        this.drive = drive;
        this.cacheRoot = cacheRoot;
    }

    public DriveClient drive() { return drive; }

    // ---- browse (public) ---------------------------------------------------------------------------------

    /** What is shown now: {@code kind} null = every kind, {@code query} matches title, tags and description. */
    public Page list(AssetKind kind, String query, String sort, String cursor) throws IOException {
        return list(kind, query, sort, cursor, null);
    }

    /** One person's assets, newest first. A server from before the filter answers with everyone's: check {@code ownerName}. */
    public Page listBy(String owner, String cursor) throws IOException {
        return list(null, null, SORT_NEW, cursor, owner);
    }

    private Page list(AssetKind kind, String query, String sort, String cursor, String owner) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        if (owner != null) q.put("owner", owner);
        if (kind != null) q.put("kind", kind.apiName);
        String text = query == null ? "" : query.trim();
        if (!text.isEmpty()) q.put("q", text);
        q.put("sort", SORT_POPULAR.equals(sort) ? SORT_POPULAR : SORT_NEW);
        if (cursor != null && !cursor.isEmpty()) q.put("cursor", cursor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        JsonObject o = drive.json("GET", "/public/assets", q, null, false);

        List<CommunityAsset> items = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : (JsonArray) array) {
                if (!e.isJsonObject()) continue;
                try {
                    items.add(CommunityAsset.fromJson(drive, e.getAsJsonObject()));
                } catch (DriveException bad) {
                    // one unreadable row must not hide the other 23
                }
            }
        }
        String next = DriveJson.str(o, "nextCursor");
        return new Page(Collections.unmodifiableList(items), next == null || next.isEmpty() ? null : next);
    }

    // ---- search hints (public) ---------------------------------------------------------------------------

    /**
     * The hot searches, best first (last 72 h; the same for everyone). When fewer than {@code limit} terms qualify the server
     * tops the list up with titles of the most downloaded assets (no count, no flame). The routes need a migration on the server:
     * until it ran they answer 500 and the caller keeps the phone's own hints.
     */
    public List<HotSearch> trending(int limit) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("limit", String.valueOf(limit));
        JsonObject o = drive.json("GET", "/public/assets/search/trending", q, null, false);
        List<HotSearch> out = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : array.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject row = e.getAsJsonObject();
                String text = DriveJson.str(row, "query");
                if (text == null || text.trim().isEmpty()) continue;
                Integer count = row.has("count") && !row.get("count").isJsonNull() ? Integer.valueOf((int) DriveJson.lng(row, "count", 0)) : null;
                out.add(new HotSearch(text.trim(), count, DriveJson.bool(row, "hot")));
            }
        }
        return out;
    }

    /**
     * Autocomplete for what is typed: earlier searches, then titles of assets that are shown, then their tags. An empty
     * {@code typed} asks for "You may like": popular shown assets' titles, in an order that is stable for the day.
     */
    public List<String> suggest(String typed, int limit) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("q", typed == null ? "" : typed.trim());
        q.put("limit", String.valueOf(limit));
        JsonObject o = drive.json("GET", "/public/assets/search/suggest", q, null, false);
        List<String> out = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : array.getAsJsonArray()) {
                try {
                    String text = e.getAsString();
                    if (text != null && !text.trim().isEmpty()) out.add(text.trim());
                } catch (RuntimeException ignored) { /* not a string: skip */ }
            }
        }
        return out;
    }

    /**
     * Tells the server a search was submitted so "Trending" can rank it. Signed in only (one person can't push a term up); best
     * effort: the caller ignores a failure.
     */
    public void logSearch(String query) throws IOException {
        drive.json("POST", "/assets/search/log", null, "{\"query\":" + DriveJson.quote(query) + "}", true);
    }

    // ---- get (signed in) ---------------------------------------------------------------------------------

    /** Where a downloaded asset is kept: Assets/{id}/{file name} inside the cache folder. */
    public File cacheFileOf(CommunityAsset asset) {
        String name = asset.fileName != null && !asset.fileName.trim().isEmpty() ? asset.fileName : asset.title;
        File dir = new File(new File(cacheRoot, "Assets"), safeSegment(asset.id));
        return new File(dir, DriveClient.safeName(name));
    }

    /**
     * Downloads the file (signed in; counted against the downloader's daily allowance: 429 when it is used up) and returns it.
     * A copy already in the cache is reused, so getting the same asset twice costs nothing the second time.
     */
    public File download(CommunityAsset asset, DriveClient.Progress progress, AtomicBoolean cancel) throws IOException {
        File dest = cacheFileOf(asset);
        if (dest.isFile() && dest.length() > 0 && (asset.size <= 0 || dest.length() == asset.size)) return dest;
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new DriveException(I18n.t("Couldn't create the download folder."), null);
        drive.downloadPath("/assets/" + asset.id + "/content", dest, progress, cancel);
        return dest;
    }

    // ---- folder assets -----------------------------------------------------------------------------------

    /** One entry of a folder asset: a path relative to the posted folder ("Intro/a.mp4", "/" separated), a folder or a file. */
    public static final class FolderEntry {
        public final String id;
        public final String path;
        public final boolean isFolder;
        public final long size;
        FolderEntry(String id, String path, boolean isFolder, long size) { this.id = id; this.path = path; this.isFolder = isFolder; this.size = size; }
    }

    public static final class FolderTree {
        public final String root;
        public final List<FolderEntry> items;
        public final int fileCount;
        public final long totalSize;
        public final boolean truncated;
        FolderTree(String root, List<FolderEntry> items, int fileCount, long totalSize, boolean truncated) {
            this.root = root; this.items = items; this.fileCount = fileCount; this.totalSize = totalSize; this.truncated = truncated;
        }
    }

    /** One asset, for a link that points at it (public). */
    public CommunityAsset open(String id) throws IOException {
        JsonObject o = drive.json("GET", "/public/assets/" + id, new LinkedHashMap<>(), null, false);
        if (!o.has("asset") || !o.get("asset").isJsonObject()) throw new DriveException(0, "bad_answer", I18n.t("The server's answer has no asset."));
        return CommunityAsset.fromJson(drive, o.getAsJsonObject("asset"));
    }

    /** What is inside a folder asset (public). */
    public FolderTree tree(CommunityAsset asset) throws IOException {
        JsonObject o = drive.json("GET", "/public/assets/" + asset.id + "/tree", new LinkedHashMap<>(), null, false);
        List<FolderEntry> items = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : (JsonArray) array) {
                if (!e.isJsonObject()) continue;
                JsonObject row = e.getAsJsonObject();
                String id = DriveJson.str(row, "id");
                String path = DriveJson.str(row, "path");
                if (id == null || path == null) continue;
                items.add(new FolderEntry(id, path, DriveJson.bool(row, "isFolder"), DriveJson.lng(row, "size", 0)));
            }
        }
        String root = DriveJson.str(o, "root");
        return new FolderTree(root == null || root.isEmpty() ? asset.title : root, Collections.unmodifiableList(items),
                (int) DriveJson.lng(o, "fileCount", 0), DriveJson.lng(o, "totalSize", 0), DriveJson.bool(o, "truncated"));
    }

    /**
     * One file of a folder asset (signed in; charged to my daily allowance). {@code countAsDownload} on the first file only, so adding
     * a folder counts as one download.
     */
    public File downloadEntry(CommunityAsset asset, FolderEntry entry, boolean countAsDownload, DriveClient.Progress progress, AtomicBoolean cancel) throws IOException {
        String leaf = entry.path.substring(entry.path.lastIndexOf('/') + 1);
        File dir = new File(new File(new File(new File(cacheRoot, "Assets"), safeSegment(asset.id)), "entries"), safeSegment(entry.id));
        File dest = new File(dir, DriveClient.safeName(leaf));
        if (dest.isFile() && dest.length() > 0 && (entry.size <= 0 || dest.length() == entry.size)) return dest;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new DriveException(I18n.t("Couldn't create the download folder."), null);
        drive.downloadPath("/assets/" + asset.id + "/entries/" + entry.id + "/content" + (countAsDownload ? "?count=1" : ""), dest, progress, cancel);
        return dest;
    }

    // ---- hearts and bookmarks (signed in) ---------------------------------------------------------------

    /** The answer of a heart / bookmark: whether it is on now, and how many people have it. */
    public static final class Toggle {
        public final boolean active;
        public final int count;
        Toggle(boolean active, int count) { this.active = active; this.count = count; }
    }

    /** Hearts the asset ({@code on} true), takes the heart back (false), or flips it (null). */
    public Toggle heart(CommunityAsset asset, Boolean on) throws IOException { return toggle("heart", "heartCount", asset, on); }

    /** Bookmarks the asset ({@code on} true), removes the bookmark (false), or flips it (null). */
    public Toggle bookmark(CommunityAsset asset, Boolean on) throws IOException { return toggle("bookmark", "bookmarkCount", asset, on); }

    private Toggle toggle(String what, String countKey, CommunityAsset asset, Boolean on) throws IOException {
        String body = on == null ? "{}" : "{\"on\":" + on + "}";
        JsonObject o = drive.json("POST", "/assets/" + asset.id + "/" + what, null, body, true);
        JsonElement active = o.get("active");
        return new Toggle(active != null && active.isJsonPrimitive() && active.getAsBoolean(), (int) DriveJson.lng(o, countKey, 0));
    }

    /** My heart / bookmark flags for these assets: id -> {hearted, bookmarked}. An id the server does not know is absent. */
    public Map<String, boolean[]> states(List<String> assetIds) throws IOException {
        StringBuilder body = new StringBuilder("{\"ids\":[");
        for (int i = 0; i < assetIds.size(); i++) body.append(i == 0 ? "" : ",").append(DriveJson.quote(assetIds.get(i)));
        body.append("]}");
        JsonObject o = drive.json("POST", "/assets/states", null, body.toString(), true);
        Map<String, boolean[]> out = new LinkedHashMap<>();
        JsonElement states = o.get("states");
        if (states != null && states.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : states.getAsJsonObject().entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject s = e.getValue().getAsJsonObject();
                out.put(e.getKey(), new boolean[]{ flag(s, "hearted"), flag(s, "bookmarked") });
            }
        }
        return out;
    }

    private static boolean flag(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    /** The assets I hearted, newest heart first. {@code cursor} is {@link Page#next} of the page before (null = the first page). */
    public Page hearted(String cursor) throws IOException { return collection("/assets/hearted", cursor); }

    /** The assets I bookmarked, newest first. */
    public Page bookmarked(String cursor) throws IOException { return collection("/assets/bookmarked", cursor); }

    private Page collection(String path, String cursor) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        if (cursor != null && !cursor.isEmpty()) q.put("offset", cursor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        JsonObject o = drive.json("GET", path, q, null, true);
        List<CommunityAsset> items = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : array.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                try {
                    items.add(CommunityAsset.fromJson(drive, e.getAsJsonObject()));
                } catch (DriveException bad) {
                    // one unreadable row must not hide the others
                }
            }
        }
        JsonElement next = o.get("nextOffset");
        String nextCursor = next != null && next.isJsonPrimitive() ? next.getAsString() : null;
        return new Page(Collections.unmodifiableList(items), nextCursor);
    }

    // ---- report (signed in) ------------------------------------------------------------------------------

    /** Reports an asset (idempotent; not for your own). 3 different reporters hide it until it is reviewed. */
    public void report(CommunityAsset asset, String reason, String note) throws IOException {
        StringBuilder body = new StringBuilder("{\"reason\":").append(DriveJson.quote(reason));
        if (note != null && !note.trim().isEmpty()) body.append(",\"note\":").append(DriveJson.quote(note.trim()));
        body.append('}');
        drive.json("POST", "/assets/" + asset.id + "/report", null, body.toString(), true);
    }

    // ---- mine (signed in) --------------------------------------------------------------------------------

    /** Everything I posted, with the state of the link behind each (newest first, as the server sends it). */
    public List<MyAsset> mine() throws IOException {
        JsonObject o = drive.json("GET", "/assets/mine", null, null, true);
        List<MyAsset> items = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : array.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                try {
                    items.add(MyAsset.fromJson(drive, e.getAsJsonObject()));
                } catch (DriveException bad) {
                    // one unreadable row must not hide the others
                }
            }
        }
        return items;
    }

    /**
     * Posts one of my files (inside OpenEditz). The server shares it as "anyone with the link" (view only) when no link covers it
     * yet. 409 {@code already_posted} / {@code asset_limit} (200 per person); the file extension must fit the kind.
     */
    public MyAsset publish(Models.Node node, AssetKind kind, String title, String description, List<String> tags) throws IOException {
        return publish(node, kind, title, description, tags, true);
    }

    /** As above; {@code commentsEnabled} false posts it with comments turned off. */
    public MyAsset publish(Models.Node node, AssetKind kind, String title, String description, List<String> tags, boolean commentsEnabled) throws IOException {
        StringBuilder body = new StringBuilder("{\"nodeId\":").append(DriveJson.quote(node.id))
                .append(",\"kind\":").append(DriveJson.quote(kind.apiName))
                .append(",\"title\":").append(DriveJson.quote(title))
                .append(",\"description\":").append(DriveJson.quote(description == null ? "" : description))
                .append(",\"tags\":").append(tagsJson(tags))
                .append(",\"commentsEnabled\":").append(commentsEnabled)
                .append(",\"rights\":true}");
        return mineShape(drive.json("POST", "/assets", null, body.toString(), true));
    }

    /** Edits the title, description and tags. */
    public MyAsset update(MyAsset asset, String title, String description, List<String> tags) throws IOException {
        return update(asset, title, description, tags, asset.commentsEnabled);
    }

    /** Edits the title, description, tags and whether people may comment. */
    public MyAsset update(MyAsset asset, String title, String description, List<String> tags, boolean commentsEnabled) throws IOException {
        String body = "{\"commentsEnabled\":" + commentsEnabled + ",\"title\":" + DriveJson.quote(title)
                + ",\"description\":" + DriveJson.quote(description == null ? "" : description)
                + ",\"tags\":" + tagsJson(tags) + "}";
        return mineShape(drive.json("PATCH", "/assets/" + asset.id, null, body, true));
    }

    /** The small picture that stands for the asset in the tab: a JPEG of at most 200 KB. */
    public void uploadPreview(String assetId, byte[] jpeg) throws IOException {
        drive.putBinary("/assets/" + assetId + "/preview", jpeg, "image/jpeg");
    }

    /** Takes it off the tab; the file stays in Drive. {@code revokeLink} also removes the file's own link. */
    public void remove(MyAsset asset, boolean revokeLink) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        if (revokeLink) q.put("revokeLink", "1");
        drive.json("DELETE", "/assets/" + asset.id, q, null, true);
    }

    /** "Restricted": revokes the file's own link. 409 {@code inherited_link} when a folder's link still covers it (the message names the folder). */
    public MyAsset restrict(MyAsset asset) throws IOException {
        return mineShape(drive.json("POST", "/assets/" + asset.id + "/restrict", null, null, true));
    }

    /** Back to "anyone with the link" (creates the link if needed). */
    public MyAsset share(MyAsset asset) throws IOException {
        return mineShape(drive.json("POST", "/assets/" + asset.id + "/share", null, null, true));
    }

    private MyAsset mineShape(JsonObject answer) throws DriveException {
        JsonObject o = DriveJson.obj(answer, "asset");
        if (o == null) throw new DriveException(0, "bad_answer", I18n.t("The server's answer is not what was expected."));
        return MyAsset.fromJson(drive, o);
    }

    private static String tagsJson(List<String> tags) {
        StringBuilder b = new StringBuilder("[");
        if (tags != null) {
            boolean first = true;
            for (String tag : tags) {
                if (tag == null || tag.trim().isEmpty()) continue;
                if (!first) b.append(',');
                b.append(DriveJson.quote(tag.trim()));
                first = false;
            }
        }
        return b.append(']').toString();
    }

    /** "beat, smooth, 4k" (commas or line breaks) to a clean list. */
    public static List<String> splitTags(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[,\\n]")) {
            String t = part.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    private static String safeSegment(String id) {
        return id == null ? "asset" : id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    // ---- packs -------------------------------------------------------------------------------------------

    /** One page of packs. */
    public static final class PackPage {
        public final List<CommunityPack> items;
        public final String next;
        PackPage(List<CommunityPack> items, String next) { this.items = items; this.next = next; }
    }

    private List<CommunityPack> packList(JsonObject o) {
        List<CommunityPack> items = new ArrayList<>();
        JsonElement array = o.get("items");
        if (array != null && array.isJsonArray()) {
            for (JsonElement e : array.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                try {
                    items.add(CommunityPack.fromJson(drive, e.getAsJsonObject()));
                } catch (DriveException bad) {
                    // one unreadable row must not hide the others
                }
            }
        }
        return Collections.unmodifiableList(items);
    }

    /** The public packs, newest or most added. {@code cursor} is {@link PackPage#next} of the page before. */
    public PackPage packs(String query, String sort, String cursor) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        String text = query == null ? "" : query.trim();
        if (!text.isEmpty()) q.put("q", text);
        q.put("sort", SORT_POPULAR.equals(sort) ? SORT_POPULAR : SORT_NEW);
        if (cursor != null && !cursor.isEmpty()) q.put("cursor", cursor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        JsonObject o = drive.json("GET", "/public/packs", q, null, false);
        String next = DriveJson.str(o, "nextCursor");
        return new PackPage(packList(o), next == null || next.isEmpty() ? null : next);
    }

    /** One pack with its assets (404 {@code not_found} when it is gone or hidden). */
    public CommunityPack pack(String id) throws IOException {
        JsonObject o = drive.json("GET", "/public/packs/" + id, null, null, false);
        JsonElement p = o.get("pack");
        if (p == null || !p.isJsonObject()) throw new DriveException(0, "bad_answer", I18n.t("The server's answer has no pack."));
        return CommunityPack.fromJson(drive, p.getAsJsonObject());
    }

    /**
     * One pack as I may see it: signed in, my own private and empty ones open too, with every asset id and {@link CommunityPack#mine}.
     * Signed out (or an expired login) it is the public page of the pack.
     */
    public CommunityPack openPack(String id, boolean signedIn) throws IOException {
        if (!signedIn) return pack(id);
        JsonObject o;
        try {
            o = drive.json("GET", "/packs/" + id, null, null, true);
        } catch (DriveException e) {
            if (e.status == 401 || e.status == 405) return pack(id);
            throw e;
        }
        JsonElement p = o.get("pack");
        if (p == null || !p.isJsonObject()) throw new DriveException(0, "bad_answer", I18n.t("The server's answer has no pack."));
        JsonObject card = p.getAsJsonObject();
        if (o.has("mine")) card.add("mine", o.get("mine"));
        if (o.has("assetIds") && o.get("assetIds").isJsonArray()) card.add("assetIds", o.get("assetIds"));
        return CommunityPack.fromJson(drive, card);
    }

    /** "Save to collection": puts one asset in / takes it out of one of my packs at once. Returns how many it holds now. */
    public int setInPack(String packId, String assetId, boolean in) throws IOException {
        JsonObject o = in ? drive.json("POST", "/packs/" + packId + "/items", null, "{\"assetId\":" + DriveJson.quote(assetId) + "}", true)
                : drive.json("DELETE", "/packs/" + packId + "/items/" + assetId, null, null, true);
        return (int) DriveJson.lng(o, "count", 0);
    }

    /** Changes only who can see the pack. */
    public void setPackVisibility(String id, String visibility) throws IOException {
        drive.json("PATCH", "/packs/" + id, null, "{\"visibility\":" + DriveJson.quote(visibility) + "}", true);
    }

    /** The packs I made, newest first. */
    public List<CommunityPack> minePacks() throws IOException {
        return packList(drive.json("GET", "/packs/mine", null, null, true));
    }

    private static String packBody(String title, String description, List<String> tags, List<String> assetIds, boolean commentsEnabled,
                                   String visibility) {
        StringBuilder b = new StringBuilder("{\"title\":").append(DriveJson.quote(title))
                .append(",\"description\":").append(DriveJson.quote(description == null ? "" : description))
                .append(",\"tags\":").append(tagsJson(tags))
                .append(",\"commentsEnabled\":").append(commentsEnabled)
                .append(",\"visibility\":").append(DriveJson.quote(visibility))
                .append(",\"assetIds\":[");
        for (int i = 0; i < assetIds.size(); i++) b.append(i == 0 ? "" : ",").append(DriveJson.quote(assetIds.get(i)));
        return b.append("]}").toString();
    }

    /** Makes a pack of up to 30 assets (videos, images, audio, folders). 409 {@code pack_limit} at 50 packs. Returns its id. */
    public String createPack(String title, String description, List<String> tags, List<String> assetIds, boolean commentsEnabled,
                             String visibility) throws IOException {
        JsonObject o = drive.json("POST", "/packs", null, packBody(title, description, tags, assetIds, commentsEnabled, visibility), true);
        return DriveJson.str(o, "packId");
    }

    /** Replaces the pack's text, settings and assets. */
    public void updatePack(String id, String title, String description, List<String> tags, List<String> assetIds, boolean commentsEnabled,
                             String visibility) throws IOException {
        drive.json("PATCH", "/packs/" + id, null, packBody(title, description, tags, assetIds, commentsEnabled, visibility), true);
    }

    public void deletePack(String id) throws IOException {
        drive.json("DELETE", "/packs/" + id, null, null, true);
    }

    /** Hearts the pack ({@code on} true), takes it back (false) or flips it (null). */
    public Toggle heartPack(String id, Boolean on) throws IOException { return packToggle("heart", "heartCount", id, on); }

    public Toggle bookmarkPack(String id, Boolean on) throws IOException { return packToggle("bookmark", "bookmarkCount", id, on); }

    private Toggle packToggle(String what, String countKey, String id, Boolean on) throws IOException {
        String body = on == null ? "{}" : "{\"on\":" + on + "}";
        JsonObject o = drive.json("POST", "/packs/" + id + "/" + what, null, body, true);
        JsonElement active = o.get("active");
        return new Toggle(active != null && active.isJsonPrimitive() && active.getAsBoolean(), (int) DriveJson.lng(o, countKey, 0));
    }

    public PackPage heartedPacks(String cursor) throws IOException { return packCollection("/packs/hearted", cursor); }

    public PackPage bookmarkedPacks(String cursor) throws IOException { return packCollection("/packs/bookmarked", cursor); }

    private PackPage packCollection(String path, String cursor) throws IOException {
        Map<String, String> q = new LinkedHashMap<>();
        if (cursor != null && !cursor.isEmpty()) q.put("offset", cursor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        JsonObject o = drive.json("GET", path, q, null, true);
        JsonElement next = o.get("nextOffset");
        return new PackPage(packList(o), next != null && next.isJsonPrimitive() ? next.getAsString() : null);
    }

    /** My heart / bookmark flags of packs: the same call as for assets (ids never clash). */
    public Map<String, boolean[]> packStates(List<String> packIds) throws IOException { return states(packIds); }

    /** Reports a pack (idempotent; not your own). */
    public void reportPack(String id, String reason, String note) throws IOException {
        StringBuilder body = new StringBuilder("{\"reason\":").append(DriveJson.quote(reason));
        if (note != null && !note.trim().isEmpty()) body.append(",\"note\":").append(DriveJson.quote(note.trim()));
        body.append('}');
        drive.json("POST", "/packs/" + id + "/report", null, body.toString(), true);
    }

    /** Counts one "added to a project" (not for your own pack). Best effort: the caller ignores a failure. */
    public void packAdded(String id) throws IOException {
        drive.json("POST", "/packs/" + id + "/download", null, "{}", true);
    }
}

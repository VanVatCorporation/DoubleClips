package com.vanvatcorporation.doubleclips;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A script posted as an asset (kind "script", Advanced editing, experimental). Version 1: a set of formulas for ONE clip.
 *
 *   { "schema": 1, "format": "openeditz-script", "name": "Wobble", "author": "...", "description": "...",
 *     "formulas": { "PosY": "20 * sin(time * 6)", "Opacity": "clamp(progress * 4, 0, 1)" } }
 *
 * Data only: nothing here runs until the user applies it to a clip, after the warnings, and then only as formulas (Expression).
 * Plain Java, identical on Desktop and Android; iOS has the same rules in ScriptAsset.swift.
 */
public final class ScriptAsset {
    public static final String FORMAT = "openeditz-script";
    public static final int MAX_CHARS = 20_000;
    public static final int MAX_FORMULAS = 8;

    public final String name;
    public final String author;
    public final String description;
    /** property key -> formula, in file order. */
    public final Map<String, String> formulas;

    private ScriptAsset(String name, String author, String description, Map<String, String> formulas) {
        this.name = name; this.author = author; this.description = description; this.formulas = formulas;
    }

    /** A script file that can't be used; the message is for the user. */
    public static final class BadScript extends Exception {
        public BadScript(String message) { super(message); }
    }

    public static ScriptAsset parse(String json) throws BadScript {
        if (json == null || json.length() > MAX_CHARS) throw new BadScript("This script file is too big.");
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) throw new BadScript("This is not a script file.");
            o = e.getAsJsonObject();
        } catch (RuntimeException ex) {
            throw new BadScript("This is not a script file.");
        }
        if (!FORMAT.equals(str(o, "format"))) throw new BadScript("This is not an OpenEditz script file.");
        JsonElement schema = o.get("schema");
        if (schema == null || !schema.isJsonPrimitive() || schema.getAsInt() != 1) throw new BadScript("This script needs a newer version of the app.");
        JsonElement f = o.get("formulas");
        if (f == null || !f.isJsonObject() || f.getAsJsonObject().size() == 0) throw new BadScript("This script has no formulas.");
        if (f.getAsJsonObject().size() > MAX_FORMULAS) throw new BadScript("This script has too many formulas.");
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> en : f.getAsJsonObject().entrySet()) {
            String key = en.getKey();
            if (!Formulas.isKey(key)) throw new BadScript("This script drives a property this version doesn't know: " + key + ".");
            if (!en.getValue().isJsonPrimitive() || !en.getValue().getAsJsonPrimitive().isString()) throw new BadScript("The formula for " + key + " is not text.");
            String src = en.getValue().getAsString().trim();
            if (src.isEmpty()) throw new BadScript("The formula for " + key + " is empty.");
            String problem = Formulas.checkSource(key, src, 1f, 1f);
            if (problem != null) throw new BadScript(key + ": " + problem);
            map.put(key, src);
        }
        String name = clean(str(o, "name"), 80);
        return new ScriptAsset(name.isEmpty() ? "Script" : name, clean(str(o, "author"), 80), clean(str(o, "description"), 500), map);
    }

    /** Writes the formulas of a clip as a script file (null when it has none). */
    public static String toJson(String name, String author, String description, Map<String, String> formulas) {
        if (formulas == null || formulas.isEmpty()) return null;
        JsonObject o = new JsonObject();
        o.addProperty("schema", 1);
        o.addProperty("format", FORMAT);
        o.addProperty("name", name == null || name.trim().isEmpty() ? "Script" : name.trim());
        if (author != null && !author.trim().isEmpty()) o.addProperty("author", author.trim());
        if (description != null && !description.trim().isEmpty()) o.addProperty("description", description.trim());
        JsonObject f = new JsonObject();
        for (String k : Formulas.KEYS) if (formulas.containsKey(k)) f.addProperty(k, formulas.get(k));
        o.add("formulas", f);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : "";
    }

    private static String clean(String s, int max) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) { char c = s.charAt(i); if (!Character.isISOControl(c) || c == '\n') b.append(c); }
        return b.toString().trim();
    }
}

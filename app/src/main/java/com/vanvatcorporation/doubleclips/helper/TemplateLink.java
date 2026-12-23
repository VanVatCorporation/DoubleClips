package com.vanvatcorporation.doubleclips.helper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A link to one template or one asset: {@code openeditz://template/<id>}, {@code openeditz://asset/<id>} (what the web's "Open in OpenEditz"
 * button opens) or the address of its page on the web. The same on Desktop (AppLinks) and iOS (TemplateLinks). Anybody can make such a link: it only ever names one of the two.
 */
public final class TemplateLink {
    private static final Pattern LINK = Pattern.compile(
            "(?:openeditz://template/|https://app\\.vanvatcorp\\.com/double-clips/templates/|https://openeditz\\.vanvatcorp\\.com/templates/)([A-Za-z0-9_-]{1,64})/?(?:[?#].*)?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern ASSET = Pattern.compile(
            "(?:openeditz://asset/|https://app\\.vanvatcorp\\.com/double-clips/assets/)([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})/?(?:[?#].*)?",
            Pattern.CASE_INSENSITIVE);

    private TemplateLink() { }

    /** The page everybody can open: what the Share button sends. */
    public static String pageOf(String templateId) { return "https://app.vanvatcorp.com/double-clips/templates/" + templateId; }

    public static String pageOfAsset(String assetId) { return "https://app.vanvatcorp.com/double-clips/assets/" + assetId; }

    /** The asset's id, or null when it isn't a link to an asset. */
    public static String assetIdOf(String link) {
        if (link == null) return null;
        Matcher m = ASSET.matcher(link.trim());
        return m.matches() ? m.group(1).toLowerCase(java.util.Locale.ROOT) : null;
    }

    /** The template's id, or null when it isn't a link to a template. */
    public static String idOf(String link) {
        if (link == null) return null;
        Matcher m = LINK.matcher(link.trim());
        return m.matches() ? m.group(1) : null;
    }
}

package com.vanvatcorporation.doubleclips.helper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A link to one template: {@code openeditz://template/<id>} (what the web's "Open in OpenEditz" button opens) or the address of its page
 * on the web. The same on Desktop (AppLinks) and iOS (TemplateLinks). Anybody can make such a link: it only ever names a template.
 */
public final class TemplateLink {
    private static final Pattern LINK = Pattern.compile(
            "(?:openeditz://template/|https://app\\.vanvatcorp\\.com/double-clips/templates/|https://openeditz\\.vanvatcorp\\.com/templates/)([A-Za-z0-9_-]{1,64})/?(?:[?#].*)?",
            Pattern.CASE_INSENSITIVE);

    private TemplateLink() { }

    /** The template's id, or null when it isn't a link to a template. */
    public static String idOf(String link) {
        if (link == null) return null;
        Matcher m = LINK.matcher(link.trim());
        return m.matches() ? m.group(1) : null;
    }
}

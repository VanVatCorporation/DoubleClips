package com.vanvatcorporation.doubleclips.helper;

import static org.junit.Assert.*;

import org.junit.Test;

public class TemplateLinkTest {
    @Test public void linksToATemplate() {
        assertEquals("Ab-12_c", TemplateLink.idOf("openeditz://template/Ab-12_c"));
        assertEquals("Ab-12", TemplateLink.idOf("OPENEDITZ://template/Ab-12/"));
        assertEquals("x1", TemplateLink.idOf("https://app.vanvatcorp.com/double-clips/templates/x1?ref=a#comments"));
        assertEquals("x1", TemplateLink.idOf("https://openeditz.vanvatcorp.com/templates/x1"));
    }

    @Test public void linksToAnAsset() {
        String id = "00000000-0000-4000-8000-0000000000c1";
        assertEquals(id, TemplateLink.assetIdOf("openeditz://asset/" + id));
        assertEquals(id, TemplateLink.assetIdOf(TemplateLink.pageOfAsset(id.toUpperCase()) + "/?ref=a"));
        assertEquals("x1", TemplateLink.idOf(TemplateLink.pageOf("x1")));
        assertNull(TemplateLink.idOf("openeditz://asset/" + id));
        for (String bad : new String[]{null, "openeditz://asset/x1", "openeditz://template/" + id, "openeditz://asset/" + id + "/..", "https://evil.com/double-clips/assets/" + id})
            assertNull(bad, TemplateLink.assetIdOf(bad));
    }

    @Test public void anythingElseIsNot() {
        for (String bad : new String[]{null, "", "openeditz://template/", "openeditz://template/a/b", "openeditz://template/../x", "openeditz://asset/x1", "openeditz://template/a b",
                "http://app.vanvatcorp.com/double-clips/templates/x1", "https://app.vanvatcorp.com.evil.com/double-clips/templates/x1", "https://evil.com/?u=openeditz://template/x1"})
            assertNull(bad, TemplateLink.idOf(bad));
    }
}

package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** The "names" a style file may carry for other languages. */
public class StyleNamesTest {
    private final Locale before = Locale.getDefault(Locale.Category.FORMAT);

    @Before
    public void vietnamese() {
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("vi"));
    }

    @After
    public void restore() {
        Locale.setDefault(Locale.Category.FORMAT, before);
    }

    private static Map<String, String> read(Object names) throws Exception {
        return StyleNames.read(Collections.singletonMap("names", names), "names", "$", 64);
    }

    @Test
    public void picksTheAppsLanguage() throws Exception {
        Map<String, Object> names = new HashMap<>();
        names.put("vi", " Mờ ");
        names.put("pt-br", "Desfoque");
        assertEquals("Mờ", StyleNames.pick(read(names), "Blur"));
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("pt-BR"));
        assertEquals("Desfoque", StyleNames.pick(read(names), "Blur"));
        Locale.setDefault(Locale.Category.FORMAT, Locale.ENGLISH);
        assertEquals("Blur", StyleNames.pick(read(names), "Blur"));
        assertEquals("Blur", StyleNames.pick(StyleNames.read(new HashMap<>(), "names", "$", 64), "Blur"));
    }

    @Test
    public void wrongNamesAreRefused() {
        for (Object wrong : new Object[]{"Mờ", Collections.singletonMap("Vietnamese", "Mờ"), Collections.singletonMap("vi", "  "),
                Collections.singletonMap("vi", 3.0), Collections.singletonMap("vi", new String(new char[65]).replace('\0', 'a'))}) {
            assertThrows(String.valueOf(wrong), ClipAnimationLoader.FormatException.class, () -> read(wrong));
        }
    }
}

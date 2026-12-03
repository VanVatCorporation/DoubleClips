package com.vanvatcorporation.drivekit;

import java.util.Map;

/**
 * Where the terms popup ({@link TermsGate}) gets the text of the documents from and sends the acceptance to. One for each product
 * that has its own terms: {@link DriveClient} (Van Vat Drive) and {@link LegalClient} (OpenEditz).
 */
public interface LegalSource {
    /** Public. The language falls back on the server: lang -> English. */
    Models.LegalDocument legalDocument(String key, String lang) throws DriveException;

    /** Records that the user accepted exactly the versions they were shown. 409 version_changed = new terms were published meanwhile. */
    Models.LegalStatus acceptLegal(Map<String, String> versions, String lang) throws DriveException;

    /** The full page on the web: slug is "terms" or "privacy". */
    String legalPageUrl(String slug, String lang);
}

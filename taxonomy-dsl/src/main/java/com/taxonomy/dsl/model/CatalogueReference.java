package com.taxonomy.dsl.model;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Read-only reference to a source catalogue entry; native tool GUIDs have their own namespace. */
public record CatalogueReference(String uuid, String titleEn, String titleDe, String source, String reference, String edition, String termJson) {
    public static final String TERM = "x-catalogue-term";
    public CatalogueReference(String uuid, String titleEn, String titleDe, String source, String reference, String edition) {
        this(uuid, titleEn, titleDe, source, reference, edition, null);
    }
    public static CatalogueReference withTerm(CatalogueReference reference, String json) {
        if (json == null) return reference;
        return reference == null ? new CatalogueReference(null, null, null, null, null, null, json)
                : new CatalogueReference(reference.uuid, reference.titleEn, reference.titleDe,
                        reference.source, reference.reference, reference.edition, json);
    }
    public CatalogueReference(String uuid, String titleEn, String titleDe) {
        this(uuid, titleEn, titleDe, null, null, null);
    }
    private static final Pattern COMPACT_UUID = Pattern.compile(
            "([0-9A-Fa-f]{8})([0-9A-Fa-f]{4})([0-9A-Fa-f]{4})([0-9A-Fa-f]{4})([0-9A-Fa-f]{12})");
    public static final String UUID_PROPERTY = "x-catalogue-uuid";
    public static final String TITLE_EN = "x-catalogue-title-en";
    public static final String TITLE_DE = "x-catalogue-title-de";

    public static final String SOURCE = "x-catalogue-source";
    public static final String REFERENCE = "x-catalogue-reference";
    public static final String EDITION = "x-catalogue-edition";

    public static CatalogueReference from(String rawUuid, String titleEn, String titleDe) {
        return from(rawUuid, titleEn, titleDe, null, null, null);
    }

    public static CatalogueReference from(String rawUuid, String titleEn, String titleDe,
                                          String source, String reference, String edition) {
        String uuid = null;
        if (rawUuid != null) {
            String text = rawUuid.strip();
            if (text.startsWith("{") && text.endsWith("}")) text = text.substring(1, text.length() - 1);
            if (text.length() == 32) text = COMPACT_UUID.matcher(text).replaceFirst("$1-$2-$3-$4-$5");
            try {
                String normalized = UUID.fromString(text).toString();
                if (normalized.equalsIgnoreCase(text) && !normalized.equals("00000000-0000-0000-0000-000000000000"))
                    uuid = normalized;
            } catch (IllegalArgumentException ignored) {
                // Legacy imports may have a non-UUID external key.
            }
        }
        boolean cited = source != null && !source.isBlank() || reference != null && !reference.isBlank();
        if (uuid == null && (titleDe == null || titleDe.isBlank()) && !cited) return null;
        return new CatalogueReference(uuid, titleEn, titleDe, source, reference, cited ? edition : null);
    }

    public void writeTo(Map<String, String> properties) {
        if (uuid != null) properties.put(UUID_PROPERTY, uuid);
        writeOriginTo(properties);
        if (termJson != null) properties.put(TERM, termJson);
        if (titleDe != null && !titleDe.isBlank() && titleEn != null && !titleEn.isBlank()) {
            properties.put(TITLE_EN, titleEn);
            properties.put(TITLE_DE, titleDe);
        }
    }

    public void writeOriginTo(Map<String, String> properties) {
        if (source != null && !source.isBlank()) properties.put(SOURCE, source);
        if (reference != null && !reference.isBlank()) properties.put(REFERENCE, reference);
        if (edition != null && !edition.isBlank()) properties.put(EDITION, edition);
    }

    public static String displayTitle(ArchitectureElement element, String language) {
        var properties = element.getExtensions();
        if ("de".equals(language) && element.getTitle() != null && element.getTitle().equals(properties.get(TITLE_EN)))
            return properties.getOrDefault(TITLE_DE, element.getTitle());
        return element.getTitle();
    }
}

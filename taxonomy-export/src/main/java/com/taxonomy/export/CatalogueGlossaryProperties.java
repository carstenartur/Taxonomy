package com.taxonomy.export;

import com.taxonomy.dto.CatalogueTerm;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Lossless shape properties shared by editable formats. Aliases are JSON arrays so delimiters are ordinary text. */
public final class CatalogueGlossaryProperties {
    private static final java.util.regex.Pattern SPACE = java.util.regex.Pattern.compile("[\\n\\r\\t ]+");
    private static final JsonMapper JSON = new JsonMapper();
    private CatalogueGlossaryProperties() { }

    public static Map<String, String> from(CatalogueTerm term) {
        if (term == null) return Map.of();
        var values = new LinkedHashMap<String, String>();
        add(values, "taxonomy.catalogueNameEn", term.nameEn());
        add(values, "taxonomy.catalogueNameDe", term.nameDe());
        add(values, "taxonomy.catalogueDescriptionEn", term.descriptionEn());
        add(values, "taxonomy.catalogueDescriptionDe", term.descriptionDe());
        if (!term.aliasesEn().isEmpty()) values.put("taxonomy.catalogueAliasesEn", CatalogueTermJson.aliases(term.aliasesEn()));
        if (!term.aliasesDe().isEmpty()) values.put("taxonomy.catalogueAliasesDe", CatalogueTermJson.aliases(term.aliasesDe()));
        return values;
    }

    // Native Archi collapses paragraph breaks on re-export of single-line string properties.
    // Keep an exact companion only when the ordinary, editable property can lose whitespace.
    public static Map<String, String> forArchiMate(CatalogueTerm term) {
        Map<String, String> properties = from(term);
        var result = new LinkedHashMap<>(properties);
        properties.forEach((key, value) -> {
            if (!singleLine(value).equals(value))
                result.put(key + ".utf8Base64", Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)));
        });
        return result;
    }

    public static CatalogueTerm readArchiMate(Function<String, String> property) {
        return read(key -> {
            String visible = property.apply(key);
            String encoded = property.apply(key + ".utf8Base64");
            if (visible == null || encoded == null) return visible;
            try {
                String exact = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
                // An actual edit in Archi takes precedence over the original companion.
                return visible.equals(singleLine(exact)) ? exact : visible;
            } catch (IllegalArgumentException malformedCompanion) {
                return visible;
            }
        });
    }

    private static String singleLine(String value) {
        return SPACE.matcher(value).replaceAll(" ").strip();
    }

    private static void add(Map<String, String> values, String key, String value) {
        if (value != null && !value.isBlank()) values.put(key, value);
    }

    public static CatalogueTerm read(Function<String, String> property) {
        String nameEn = property.apply("taxonomy.catalogueNameEn"), nameDe = property.apply("taxonomy.catalogueNameDe");
        String descEn = property.apply("taxonomy.catalogueDescriptionEn"), descDe = property.apply("taxonomy.catalogueDescriptionDe");
        var en = aliases(property.apply("taxonomy.catalogueAliasesEn"));
        var de = aliases(property.apply("taxonomy.catalogueAliasesDe"));
        if (nameEn == null && nameDe == null && descEn == null && descDe == null && en.isEmpty() && de.isEmpty()) return null;
        return new CatalogueTerm(nameEn, nameDe, descEn, descDe, en, de);
    }

    private static List<String> aliases(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        com.fasterxml.jackson.databind.JsonNode array;
        try { array = JSON.readTree(raw); }
        catch (JsonProcessingException ex) { throw new IllegalArgumentException("Invalid catalogue aliases", ex); }
        if (!array.isArray()) throw new IllegalArgumentException("Expected an array of catalogue aliases");
        var names = new ArrayList<String>();
        for (var name : array) {
            if (!name.isTextual()) throw new IllegalArgumentException("Expected a catalogue alias string");
            names.add(name.textValue());
        }
        return List.copyOf(names);
    }

    static List<String> lines(CatalogueTerm term, DiagramLanguage lang) {
        if (term == null) return List.of();
        List<String> lines = new ArrayList<>();
        String description = term.description(lang.german());
        if (description != null) lines.add(lang.text("Catalogue description: ", "Katalogbeschreibung: ") + description);
        var names = term.aliases(lang.german());
        if (!names.isEmpty()) lines.add(lang.text("Search terms: ", "Suchbegriffe: ") + String.join(" · ", names));
        return List.copyOf(lines);
    }
}

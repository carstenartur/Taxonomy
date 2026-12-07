package com.taxonomy.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taxonomy.dto.CatalogueTerm;

/** Round-trip the optional term extension on editable architecture models. */
public final class CatalogueTermJson {
    private static final ObjectMapper JSON = new ObjectMapper();
    private CatalogueTermJson() {}

    public static CatalogueTerm read(String value) {
        if (value == null || value.isBlank()) return null;
        try { return JSON.readValue(value, CatalogueTerm.class); }
        catch (JsonProcessingException malformedExtension) { return null; }
    }

    public static String aliases(java.util.List<String> aliases) {
        try { return JSON.writeValueAsString(aliases); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Cannot encode catalogue aliases", invalid); }
    }

    public static String write(CatalogueTerm term) {
        if (term == null) return null;
        try { return JSON.writeValueAsString(term); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Cannot encode catalogue term", invalid); }
    }
}

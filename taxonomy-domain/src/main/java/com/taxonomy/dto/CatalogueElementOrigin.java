package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Bibliographic fields of one catalogue row. A revision identifies the retained dataset, not a standard's edition. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CatalogueElementOrigin(String source, String reference, String edition) {
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public static CatalogueElementOrigin of(@JsonProperty("source") String source,
                                            @JsonProperty("reference") String reference,
                                            @JsonProperty("edition") String edition) {
        if (source == null || source.isBlank()) source = null;
        if (reference == null || reference.isBlank()) reference = null;
        return source == null && reference == null ? null : new CatalogueElementOrigin(source, reference, edition);
    }

    public static String revision(AnalysisModelBinding binding) {
        return binding == null || binding.analysisCatalogueRevision() == null ? null
                : "revision:" + binding.analysisCatalogueRevision();
    }
}

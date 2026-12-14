package com.taxonomy.visio;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Authorized, allowlisted authority and human decision values supplied by the application. */
public record VisioExportMetadata(Map<String, VisioProperty> document,
                                  Map<String, Map<String, VisioProperty>> elements,
                                  Map<String, Map<String, VisioProperty>> relationships,
                                  List<VisioLoss> losses,
                                  boolean german,
                                  FunctionalDesign functionalDesign,
                                  List<RequirementDuty> duties) {
    public VisioExportMetadata(Map<String, VisioProperty> document,
                               Map<String, Map<String, VisioProperty>> elements,
                               Map<String, Map<String, VisioProperty>> relationships,
                               List<VisioLoss> losses, boolean german) {
        this(document, elements, relationships, losses, german, null, List.of());
    }

    public VisioExportMetadata(Map<String, VisioProperty> document,
                               Map<String, Map<String, VisioProperty>> elements,
                               Map<String, Map<String, VisioProperty>> relationships,
                               List<VisioLoss> losses) {
        this(document, elements, relationships, losses, false);
    }

    public VisioExportMetadata {
        document = Map.copyOf(document);
        elements = freeze(elements);
        relationships = freeze(relationships);
        losses = List.copyOf(losses);
        duties = List.copyOf(duties);
        var source = document.get("taxonomy.requirementText");
        if (functionalDesign != null && (source == null || !functionalDesign.matches(source.value()))
                || !duties.isEmpty() && (functionalDesign == null || duties.stream().anyMatch(d -> !d.span().matches(source.value())))) {
            throw new IllegalArgumentException("Functional handoff does not match the saved Visio requirement");
        }
    }

    public static VisioExportMetadata unbound() {
        return new VisioExportMetadata(Map.of(), Map.of(), Map.of(), List.of(
                new VisioLoss("document", "", "snapshotAuthority", "OMITTED",
                        "This diagram was not supplied by the authorized immutable snapshot endpoint.")));
    }

    public VisioExportMetadata withLanguage(java.util.Locale locale) {
        return new VisioExportMetadata(document, elements, relationships, losses,
                java.util.Locale.GERMAN.getLanguage().equals(locale.getLanguage()), functionalDesign, duties);
    }

    private static Map<String, Map<String, VisioProperty>> freeze(Map<String, Map<String, VisioProperty>> values) {
        return values.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> Map.copyOf(e.getValue())));
    }
}

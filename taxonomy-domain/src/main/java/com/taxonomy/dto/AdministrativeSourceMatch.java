package com.taxonomy.dto;

import java.util.List;

/** External vocabulary evidence. Its identifiers are never C3 node codes or requirement statements. */
public record AdministrativeSourceMatch(Source source, List<String> matchedTerms) {
    public static final String BUNDLED_REVISION = "bundled-1";

    public enum Level { MUNICIPAL, STATE, FEDERAL, EU }
    public enum Kind { SERVICE, PROCESS, DATA_FIELD, CLASSIFICATION, COMPONENT, VOCABULARY, REFERENCE_ARCHITECTURE }
    public enum Role { REGULATION, IMPLEMENTING_RULES, EXECUTION, POSSIBLE_EXECUTION, PUBLICATION, REFERENCE }
    public record Responsibility(Level level, Role role) {}
    public record Crosswalk(String relation, String status, String mappingRevision, String code, String uuid, String targetTitle,
            String workbookSha256, String rationale) {}
    public record Source(String scheme, String externalId, String title, Kind kind, String publisher,
            String jurisdiction, List<Responsibility> responsibilities, String sourceUri, String version,
            String releaseStatus, boolean availableForMatching, List<String> replacements, String sourceSha256,
            java.util.Map<String,String> attributes, List<Crosswalk> crosswalks) {
        public Source {
            responsibilities = List.copyOf(responsibilities);
            replacements = List.copyOf(replacements);
            attributes = attributes == null ? java.util.Map.of() : java.util.Map.copyOf(attributes);
            crosswalks = crosswalks == null ? List.of() : List.copyOf(crosswalks);
        }
    }

    public AdministrativeSourceMatch {
        matchedTerms = List.copyOf(matchedTerms);
    }

    public static String checkRevision(String revision) {
        if (revision != null && !(BUNDLED_REVISION.equals(revision) || revision.matches("[a-f0-9]{40}")))
            throw new IllegalArgumentException("Unknown public administration catalogue revision format");
        return revision;
    }
}

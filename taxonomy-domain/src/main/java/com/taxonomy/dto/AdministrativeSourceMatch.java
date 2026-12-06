package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** External vocabulary evidence. Its identifiers are never C3 node codes or requirement statements. */
public record AdministrativeSourceMatch(Source source, List<String> matchedTerms) {
    public static final String BUNDLED_REVISION = "bundled-2";
    public static final String FIRST_BUNDLED_REVISION = "bundled-1";

    public enum Level { MUNICIPAL, STATE, FEDERAL, EU }
    public enum Kind { SERVICE, PROCESS, DATA_FIELD, CLASSIFICATION, COMPONENT, VOCABULARY, REFERENCE_ARCHITECTURE }
    public enum Role { REGULATION, IMPLEMENTING_RULES, EXECUTION, POSSIBLE_EXECUTION, PUBLICATION, REFERENCE }
    public record Responsibility(Level level, Role role) {}
    public record Crosswalk(String relation, String status, String mappingRevision, String code, String uuid, String targetTitle,
            String workbookSha256, String rationale) {}
    /** ArchiMate exchange identifiers and property values retain the publisher's spelling and direction. */
    public record ModelNode(String id, String type, String name) {}
    public record ModelEdge(String id, String type, String source, String target,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, String> qualifiers) {
        public ModelEdge {
            qualifiers = qualifiers == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(qualifiers));
        }

        public ModelEdge(String id, String type, String source, String target) {
            this(id, type, source, target, Map.of());
        }
    }

    public record ModelExcerpt(List<ModelNode> nodes, List<ModelEdge> edges, List<String> searchTerms) {
        public ModelExcerpt {
            nodes = List.copyOf(nodes);
            edges = List.copyOf(edges);
            searchTerms = List.copyOf(searchTerms);
            var nodeIds = new HashSet<String>();
            var edgeIds = new HashSet<String>();
            for (var node : nodes) {
                if (node.id().isBlank() || node.type().isBlank() || !nodeIds.add(node.id()))
                    throw new IllegalArgumentException("Invalid or duplicate external model element: " + node.id());
            }
            for (var edge : edges) {
                if (edge.id().isBlank() || edge.type().isBlank() || !edgeIds.add(edge.id())
                        || !nodeIds.contains(edge.source()) || !nodeIds.contains(edge.target()))
                    throw new IllegalArgumentException("Invalid external model relationship: " + edge.id());
            }
        }
    }

    /** Prepared model excerpt and localized retrieval vocabulary, read from a pinned edition. */
    public record ModelView(String scheme, String externalId, String title, String version, String publisher,
            String jurisdiction, String sourceUri, String sourceSha256, List<String> terms,
            List<ModelNode> nodes, List<ModelEdge> edges) {
        public ModelView {
            terms = List.copyOf(terms);
            nodes = List.copyOf(nodes);
            edges = List.copyOf(edges);
        }
    }

    public record Source(String scheme, String externalId, String title, Kind kind, String publisher,
            String jurisdiction, List<Responsibility> responsibilities, String sourceUri, String version,
            String releaseStatus, boolean availableForMatching, List<String> replacements, String sourceSha256,
            Map<String,String> attributes, List<Crosswalk> crosswalks,
            @JsonInclude(JsonInclude.Include.NON_NULL) ModelExcerpt model) {
        public Source(String scheme, String externalId, String title, Kind kind, String publisher,
                String jurisdiction, List<Responsibility> responsibilities, String sourceUri, String version,
                String releaseStatus, boolean availableForMatching, List<String> replacements, String sourceSha256,
                Map<String,String> attributes, List<Crosswalk> crosswalks) {
            this(scheme, externalId, title, kind, publisher, jurisdiction, responsibilities, sourceUri, version,
                    releaseStatus, availableForMatching, replacements, sourceSha256, attributes, crosswalks, null);
        }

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

    public static boolean isBundledRevision(String revision) {
        return BUNDLED_REVISION.equals(revision) || FIRST_BUNDLED_REVISION.equals(revision);
    }

    public static String checkRevision(String revision) {
        if (revision != null && !(isBundledRevision(revision) || revision.matches("[a-f0-9]{40}")))
            throw new IllegalArgumentException("Unknown public administration catalogue revision format");
        return revision;
    }
}

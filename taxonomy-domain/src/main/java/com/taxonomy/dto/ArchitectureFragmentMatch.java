package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Versioned review context. A match never establishes a requirement claim or a model connector. */
public record ArchitectureFragmentMatch(String id, String version, Status status, List<Role> roles,
        List<Binding> candidates, List<CatalogueAnalysisPreview.Relationship> recordedRelationships) {
    public static final String VERSION = "c3-fragments-v2";
    private static final Set<String> V1_IDS = Set.of("APPLICATION_DECISION", "EVIDENCE_ASSIGNMENT", "WAITLIST_OFFER");
    public static final Set<String> CURRENT_IDS = Set.of("APPLICATION_DECISION", "EVIDENCE_ASSIGNMENT", "WAITLIST_OFFER", "RESOURCE_BOOKING");
    public enum Status { SUGGESTED, INCOMPLETE, EXCLUDED, PROFILE_SUPPRESSED }
    public enum Finding { PRESENT, MISSING, NEGATED, UNRESOLVED }
    public record Role(String id, boolean required, Finding finding, SourceSpan evidence) {
        public Role {
            Objects.requireNonNull(id);
            Objects.requireNonNull(finding);
            if ((finding == Finding.MISSING) != (evidence == null))
                throw new IllegalArgumentException("A fragment role needs its original wording");
        }
    }
    public record Binding(String code, String uuid, String role) {
        public Binding {
            Objects.requireNonNull(code);
            Objects.requireNonNull(role);
            UUID.fromString(uuid);
        }
    }
    public ArchitectureFragmentMatch {
        Objects.requireNonNull(status);
        boolean known = VERSION.equals(version) && CURRENT_IDS.contains(id)
                || "c3-administrative-fragments-v1".equals(version) && V1_IDS.contains(id);
        if (!known)
            throw new IllegalArgumentException("Unknown architecture fragment definition");
        roles = List.copyOf(roles);
        candidates = List.copyOf(candidates);
        recordedRelationships = List.copyOf(recordedRelationships);
        var supported = roles.stream().filter(r -> r.finding() == Finding.PRESENT).map(Role::id).toList();
        if (candidates.stream().anyMatch(c -> !supported.contains(c.role())))
            throw new IllegalArgumentException("Unsubstantiated fragment candidate role");
        var codes = candidates.stream().map(Binding::code).toList();
        if (recordedRelationships.stream().anyMatch(r -> !codes.contains(r.sourceCode()) || !codes.contains(r.targetCode())))
            throw new IllegalArgumentException("Fragment relationship outside catalogue bindings");
    }
}

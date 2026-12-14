package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Versioned review context. A match never establishes a requirement claim or a model connector. */
public record ArchitectureFragmentMatch(String id, String version, Status status, List<Role> roles,
        List<Binding> candidates, List<CatalogueAnalysisPreview.Relationship> recordedRelationships,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Reference> references,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<LocalizedText> checks,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<LocalizedText> questions,
        @JsonInclude(JsonInclude.Include.NON_NULL) OrganizationFragmentUse localImplementation) {
    public ArchitectureFragmentMatch(String id, String version, Status status, List<Role> roles,
            List<Binding> candidates, List<CatalogueAnalysisPreview.Relationship> recordedRelationships,
            List<Reference> references, List<LocalizedText> checks, List<LocalizedText> questions) {
        this(id, version, status, roles, candidates, recordedRelationships, references, checks, questions, null);
    }

    public ArchitectureFragmentMatch(String id, String version, Status status, List<Role> roles,
            List<Binding> candidates, List<CatalogueAnalysisPreview.Relationship> recordedRelationships) {
        this(id, version, status, roles, candidates, recordedRelationships, List.of(), List.of(), List.of());
    }
    public static final String VERSION = "c3-fragments-v7";
    public static final String SERVICE_EDITION = "c3-fragments-v6";
    private static final Set<String> V6_SERVICE_ROLES = Set.of("dataStorage", "nameResolution", "commonTime");
    private static final Set<String> SHARED_SERVICES = Set.of("dataStorage", "nameResolution");
    private static final Set<String> ACCESS_SERVICES = Set.of("certificateValidation", "trustServices", "startupPrerequisites");

    public boolean supportsTechnicalProposals() {
        return VERSION.equals(version) || SERVICE_EDITION.equals(version);
    }

    private static boolean invalidService(String id, String version, Role role) {
        String key = role.id();
        if (!V6_SERVICE_ROLES.contains(key) && !ACCESS_SERVICES.contains(key)) return false;
        if (role.required() || role.reviewRole() != null || role.finding() != Finding.PRESENT) return true;
        if (SERVICE_EDITION.equals(version)) return !id.equals("CONTINUITY_ACCESS") || !V6_SERVICE_ROLES.contains(key);
        return !VERSION.equals(version) || !(id.equals("CONTINUITY_ACCESS")
                || id.equals("PROTECTED_COLLABORATION") && SHARED_SERVICES.contains(key));
    }
    private static final Set<String> V1_IDS = Set.of("APPLICATION_DECISION", "EVIDENCE_ASSIGNMENT", "WAITLIST_OFFER");
    private static final Set<String> V2_IDS = Set.of("APPLICATION_DECISION", "EVIDENCE_ASSIGNMENT", "WAITLIST_OFFER", "RESOURCE_BOOKING");
    private static final Set<String> V3_SOURCE_IDS = Set.of("ARCHIVE_TRANSFER", "PROCUREMENT_AWARD", "DATA_CATALOGUE", "ATTRIBUTE_ACCESS_DECISION");
    private static final Set<String> V4_SOURCE_IDS = java.util.stream.Stream.concat(V3_SOURCE_IDS.stream(),
            java.util.stream.Stream.of("BACKGROUND_JOB")).collect(java.util.stream.Collectors.toUnmodifiableSet());
    public static final Set<String> SOURCE_IDS = java.util.stream.Stream.concat(V4_SOURCE_IDS.stream(),
            java.util.stream.Stream.of("CONTINUITY_ACCESS", "PROTECTED_COLLABORATION", "SERVICE_RECOVERY"))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    public static final Set<String> CURRENT_IDS = java.util.stream.Stream.concat(V2_IDS.stream(), SOURCE_IDS.stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Paraphrased statement from an external publication, independently identified from requirement evidence. */
    public record Reference(String role, String title, String edition, String locator, String url,
            String statementDe, String statementEn) {
        public Reference {
            if (java.util.stream.Stream.of(role, title, edition, locator, url, statementDe, statementEn)
                    .anyMatch(text -> text == null || text.isBlank()))
                throw new IllegalArgumentException("Incomplete architecture fragment publication citation");
            var uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException("Invalid architecture fragment publication URL");
        }
    }

    public record LocalizedText(String de, String en) {
        public LocalizedText {
            if (de == null || de.isBlank() || en == null || en.isBlank())
                throw new IllegalArgumentException("A review item needs both language versions");
        }
    }
    public enum Status { SUGGESTED, INCOMPLETE, EXCLUDED, PROFILE_SUPPRESSED }
    public enum Finding { PRESENT, MISSING, NEGATED, UNRESOLVED }
    public record Role(String id, boolean required, Finding finding, SourceSpan evidence,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String reviewRole) {
        public Role(String id, boolean required, Finding finding, SourceSpan evidence) {
            this(id, required, finding, evidence, null);
        }
        public Role {
            Objects.requireNonNull(id);
            Objects.requireNonNull(finding);
            if (reviewRole != null && (reviewRole.isBlank() || evidence == null || finding != Finding.PRESENT))
                throw new IllegalArgumentException("A workflow step requires explicit source wording");
            if ((finding == Finding.MISSING) != (evidence == null))
                throw new IllegalArgumentException("A fragment role needs its original wording");
        }
    }
    public record Binding(String code, String uuid, String role,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) String catalogueState) {
        public Binding(String code, String uuid, String role) {
            this(code, uuid, role, null);
        }
        public Binding {
            Objects.requireNonNull(code);
            Objects.requireNonNull(role);
            UUID.fromString(uuid);
        }
    }
    /** Keep source workflow clauses in a partial export without leaking excluded catalogue endpoints. */
    ArchitectureFragmentMatch selectWorkflow(Set<String> selectedCodes) {
        var kept = candidates.stream().filter(b -> selectedCodes.contains(b.code())).toList();
        var edges = recordedRelationships.stream().filter(e -> selectedCodes.contains(e.sourceCode())
                && selectedCodes.contains(e.targetCode())).toList();
        boolean hasBinding = !kept.isEmpty();
        return new ArchitectureFragmentMatch(id, version, !hasBinding && status == Status.SUGGESTED ? Status.INCOMPLETE : status,
                roles, kept, edges, hasBinding ? references : List.of(), hasBinding ? checks : List.of(),
                hasBinding ? questions : List.of(), hasBinding ? localImplementation : null);
    }

    public void requireSource(String original) {
        if (roles.stream().anyMatch(r -> r.evidence() != null && !r.evidence().matches(original)))
            throw new IllegalArgumentException("Fragment wording differs from the original requirement");
    }

    public ArchitectureFragmentMatch {
        Objects.requireNonNull(status);
        boolean continuityEdition = VERSION.equals(version) || SERVICE_EDITION.equals(version) || "c3-fragments-v5".equals(version);
        boolean known = continuityEdition && CURRENT_IDS.contains(id)
                || "c3-fragments-v4".equals(version) && (V2_IDS.contains(id) || V4_SOURCE_IDS.contains(id))
                || "c3-fragments-v3".equals(version) && (V2_IDS.contains(id) || V3_SOURCE_IDS.contains(id))
                || "c3-fragments-v2".equals(version) && V2_IDS.contains(id)
                || "c3-administrative-fragments-v1".equals(version) && V1_IDS.contains(id);
        if (!known)
            throw new IllegalArgumentException("Unknown architecture fragment definition");
        roles = List.copyOf(roles);
        candidates = List.copyOf(candidates);
        recordedRelationships = List.copyOf(recordedRelationships);
        references = references == null ? List.of() : List.copyOf(references);
        checks = checks == null ? List.of() : List.copyOf(checks);
        questions = questions == null ? List.of() : List.copyOf(questions);
        boolean workflowEdition = continuityEdition || "c3-fragments-v4".equals(version);
        if (roles.stream().anyMatch(r -> invalidService(id, version, r))
                || candidates.stream().anyMatch(b -> "trustServices".equals(b.role()) || "startupPrerequisites".equals(b.role())))
            throw new IllegalArgumentException("Invalid operational service role for fragment edition");
        if (localImplementation != null && (!workflowEdition || status != Status.SUGGESTED || candidates.isEmpty()))
            throw new IllegalArgumentException("A local implementation requires a supported fragment with admitted candidates");
        boolean sourceEdition = workflowEdition || "c3-fragments-v3".equals(version);
        if (!workflowEdition && roles.stream().anyMatch(r -> r.reviewRole() != null))
            throw new IllegalArgumentException("Historical roles do not carry source workflow steps");
        if (!sourceEdition && candidates.stream().anyMatch(b -> b.catalogueState() != null))
            throw new IllegalArgumentException("Historical fragment bindings do not carry a catalogue state");
        if (!references.isEmpty() || !checks.isEmpty() || !questions.isEmpty()) {
            if (!sourceEdition || !SOURCE_IDS.contains(id) || (status != Status.SUGGESTED && status != Status.INCOMPLETE)
                    || references.isEmpty() || checks.isEmpty() || questions.isEmpty() || candidates.isEmpty())
                throw new IllegalArgumentException("Reference guidance requires a source-scoped fragment");
            var roleIds = roles.stream().map(Role::id).toList();
            if (references.stream().anyMatch(reference -> !roleIds.contains(reference.role())))
                throw new IllegalArgumentException("Reference assigned to an unknown fragment role");
        }
        var roleIds = roles.stream().map(Role::id).toList();
        if (roles.stream().anyMatch(r -> r.reviewRole() != null && !roleIds.contains(r.reviewRole())))
            throw new IllegalArgumentException("Workflow step without a catalogue review role");
        var supported = roles.stream().filter(r -> r.finding() == Finding.PRESENT).map(Role::id).toList();
        if (candidates.stream().anyMatch(c -> !supported.contains(c.role())))
            throw new IllegalArgumentException("Unsubstantiated fragment candidate role");
        var codes = candidates.stream().map(Binding::code).toList();
        if (recordedRelationships.stream().anyMatch(r -> !codes.contains(r.sourceCode()) || !codes.contains(r.targetCode())))
            throw new IllegalArgumentException("Fragment relationship outside catalogue bindings");
    }
}

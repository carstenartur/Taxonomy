package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An advisory, closed graph from a published block in the admitted model.
 * The quote explains retrieval, never installation, acceptance or satisfaction of a policy.
 */
public record OrganizationBlockMatch(String blockId, String version, String title, String digest,
        String repositoryId, String modelSha256, String targetOrgId, String ruleOrgId, String policy,
        SourceSpan evidence, List<Element> elements, List<Relation> relations,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        InstancePlan instancePlan) {
    public static final int MAX_BLOCKS = 3;
    public static final int MAX_ELEMENTS = 8;
    public static final int MAX_RELATIONS = 12;
    public static final int MAX_TITLE = 256;
    public static final int MAX_EVIDENCE = 512;

    /** Historical suggestions contain catalogue relevance only and cannot be installed as an instance plan. */
    public OrganizationBlockMatch(String blockId, String version, String title, String digest,
            String repositoryId, String modelSha256, String targetOrgId, String ruleOrgId, String policy,
            SourceSpan evidence, List<Element> elements, List<Relation> relations) {
        this(blockId, version, title, digest, repositoryId, modelSha256, targetOrgId, ruleOrgId, policy,
                evidence, elements, relations, null);
    }

    /** Original component identities remain independent of the catalogue entries used to retrieve the block. */
    public record Member(String id, String code, String catalogueUuid, String type, String title, boolean interfaceElement) {
        public Member {
            identifier(id); requireText(code, 256); requireText(type, 128); requireText(title, MAX_TITLE);
            catalogueUuid = CatalogueSourceUuids.normalize(catalogueUuid);
            if (catalogueUuid == null) throw new IllegalArgumentException("An instance member needs its exact catalogue UUID");
        }
    }

    /** A rejection constrains only these original, directed endpoints, never every instance of a capability. */
    public record InstanceRelation(String sourceId, String type, String targetId, String status) {
        public InstanceRelation {
            identifier(sourceId); identifier(targetId);
            com.taxonomy.model.RelationType.valueOf(type);
            if (sourceId.equals(targetId) || !Set.of("proposed", "rejected").contains(status))
                throw new IllegalArgumentException("Invalid instance relationship");
        }
        public String key() { return sourceId + " " + type + " " + targetId; }
    }

    /** Frozen source coordinates; adoption must reopen and verify this model, not a current block with the same name. */
    public record InstancePlan(String workspaceScopeKey, String branch, String commit, Long semanticRevision,
                               List<Member> members, List<InstanceRelation> relations) {
        public InstancePlan {
            requireText(workspaceScopeKey, 255); requireText(branch, 255);
            if (commit == null || !commit.matches("[0-9a-f]{40}") || semanticRevision != null && semanticRevision < 0)
                throw new IllegalArgumentException("An instance plan needs an exact source version");
            members = List.copyOf(members); relations = List.copyOf(relations);
            var ids = members.stream().map(Member::id).collect(Collectors.toSet());
            if (members.isEmpty() || members.size() > MAX_ELEMENTS || members.size() != ids.size()
                    || relations.size() > MAX_RELATIONS || relations.stream().map(InstanceRelation::key).distinct().count() != relations.size()
                    || relations.stream().anyMatch(edge -> !ids.contains(edge.sourceId()) || !ids.contains(edge.targetId())))
                throw new IllegalArgumentException("An instance plan must be a bounded, closed graph with distinct member identities");
        }
    }

    private static void identifier(String value) {
        if (value == null || value.length() > 128 || !value.matches("[A-Za-z0-9][A-Za-z0-9_.-]*"))
            throw new IllegalArgumentException("Invalid instance member identity");
    }

    public record Element(String code, String type, String title, boolean interfaceElement) {
        public Element {
            requireText(code, 256);
            requireText(type, 128);
            requireText(title, MAX_TITLE);
        }
    }

    public record Relation(String sourceCode, String type, String targetCode) {
        public Relation {
            requireText(sourceCode, 256);
            requireText(targetCode, 256);
            if (sourceCode.equals(targetCode)) throw new IllegalArgumentException("Invalid published block relationship");
            com.taxonomy.model.RelationType.valueOf(type);
        }
        public boolean rejectedBy(Set<CandidateCohort.RejectedRelation> rejected) {
            return rejected.contains(new CandidateCohort.RejectedRelation(sourceCode, targetCode, type));
        }
    }

    public OrganizationBlockMatch {
        requireText(blockId, 80);
        requireText(version, 64);
        requireText(title, MAX_TITLE);
        requireText(repositoryId, 255);
        requireText(targetOrgId, 256);
        requireText(ruleOrgId, 256);
        if (!Set.of("PREFER", "REQUIRE").contains(policy) || digest == null || !digest.matches("[0-9a-f]{64}")
                || modelSha256 == null || !modelSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid published block identity or policy");
        requireText(evidence.exactText(), MAX_EVIDENCE);
        elements = List.copyOf(elements);
        relations = List.copyOf(relations);
        Set<String> codes = elements.stream().map(Element::code).collect(Collectors.toSet());
        if (elements.isEmpty() || elements.size() > MAX_ELEMENTS || elements.size() != codes.size()
                || relations.size() > MAX_RELATIONS || relations.size() != Set.copyOf(relations).size()
                || relations.stream().anyMatch(edge -> !codes.contains(edge.sourceCode()) || !codes.contains(edge.targetCode())))
            throw new IllegalArgumentException("A published suggestion must be a bounded, closed graph");
        if (instancePlan != null && !codes.equals(instancePlan.members().stream().map(Member::code).collect(Collectors.toSet())))
            throw new IllegalArgumentException("Instance members must retain the suggestion's catalogue references");
    }

    private static void requireText(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max)
            throw new IllegalArgumentException("Invalid organization block metadata");
    }

    public void requireModel(AnalysisModelBinding model) {
        if (!belongsTo(model)) throw new IllegalArgumentException("Organization block outside the admitted architecture");
    }

    boolean belongsTo(AnalysisModelBinding model) {
        return model != null && model.scope().includesRelations() && model.scope().architectureFragments()
                && repositoryId.equals(model.repositoryId()) && modelSha256.equals(model.modelSha256())
                && targetOrgId.equals(model.briefFields().get("targetOrganizationId"))
                && (instancePlan == null || instancePlan.workspaceScopeKey().equals(model.workspaceScopeKey())
                        && instancePlan.branch().equals(model.branch()) && instancePlan.commit().equals(model.commit())
                        && Objects.equals(instancePlan.semanticRevision(), model.semanticRevision())
                        && instancePlan.relations().stream().noneMatch(edge -> model.excludedRelationTypes().contains(edge.type())))
                && relations.stream().noneMatch(edge -> model.excludedRelationTypes().contains(edge.type()));
    }

    static List<OrganizationBlockMatch> checked(List<OrganizationBlockMatch> matches) {
        var result = matches == null ? List.<OrganizationBlockMatch>of() : List.copyOf(matches);
        if (result.size() > MAX_BLOCKS || result.stream().map(OrganizationBlockMatch::digest).distinct().count() != result.size())
            throw new IllegalArgumentException("Invalid published block selection");
        return result;
    }
}

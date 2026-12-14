package com.taxonomy.dto;

import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An advisory, closed graph from a published block in the admitted model.
 * The quote explains retrieval, never installation, acceptance or satisfaction of a policy.
 */
public record OrganizationBlockMatch(String blockId, String version, String title, String digest,
        String repositoryId, String modelSha256, String targetOrgId, String ruleOrgId, String policy,
        SourceSpan evidence, List<Element> elements, List<Relation> relations) {
    public static final int MAX_BLOCKS = 3;
    public static final int MAX_ELEMENTS = 8;
    public static final int MAX_RELATIONS = 12;
    public static final int MAX_TITLE = 256;
    public static final int MAX_EVIDENCE = 512;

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
                && relations.stream().noneMatch(edge -> model.excludedRelationTypes().contains(edge.type()));
    }

    static List<OrganizationBlockMatch> checked(List<OrganizationBlockMatch> matches) {
        var result = matches == null ? List.<OrganizationBlockMatch>of() : List.copyOf(matches);
        if (result.size() > MAX_BLOCKS || result.stream().map(OrganizationBlockMatch::digest).distinct().count() != result.size())
            throw new IllegalArgumentException("Invalid published block selection");
        return result;
    }
}

package com.taxonomy.reporting.api.document;

import com.taxonomy.diagram.*;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * Immutable evidence shared by both frozen Word artifacts. The graph content digest includes saved
 * node labels as frozen evidence; report, diagram and scene presentation titles are excluded.
 * This is a content digest, not a name-insensitive identity digest.
 */
public record ArchitectureReportDocument(
        String title,
        String languageTag,
        String requirement,
        String scope,
        String recommendation,
        List<String> unresolvedGaps,
        DiagramModel diagram,
        DiagramScene scene,
        List<ElementRow> elements,
        List<RelationRow> relations,
        List<LegendEntry> legend,
        DecisionTreeOverview decisionTree,
        SnapshotEvidence evidence,
        Map<String, String> nodeReasons,
        Map<String, Map<String, String>> relationReasons,
        Map<String, List<RequirementNodeAssessment>> nodeAssessments,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        AnalysisCoverage analysisCoverage,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        List<SiblingAssessmentReview> siblingAssessmentReviews,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        com.taxonomy.dto.RequirementEvidenceRegister requirementEvidence,
        @JsonInclude(JsonInclude.Include.NON_NULL) com.taxonomy.dto.FunctionalDesign functionalDesign) {
    /** Joinable IDs for clients that navigate the archived diagram and the original text passages. */
    public record GlossaryReferences(List<String> relationshipIds, List<String> passageIds) {}

    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public Map<String,GlossaryReferences> getCatalogueGlossary() {
        if (diagram == null) return Map.of();
        var usage = new LinkedHashMap<String,List<String>>();
        for (var node : diagram.nodes()) {
            if (!node.container() && node.catalogueTerm() != null) usage.put(node.id(), new ArrayList<>());
        }
        if (usage.isEmpty()) return Map.of();
        for (var edge : diagram.edges()) {
            var source = usage.get(edge.sourceId());
            var target = usage.get(edge.targetId());
            if (source != null) source.add(edge.id());
            if (target != null && target != source) target.add(edge.id());
        }
        var mapped = com.taxonomy.dto.GlossaryPassages.forText(requirementEvidence, requirement);
        var refs = new LinkedHashMap<String,GlossaryReferences>();
        usage.forEach((code, edges) -> refs.put(code, new GlossaryReferences(List.copyOf(edges),
                mapped.getOrDefault(code, List.of()).stream().map(i -> requirementEvidence.passages().get(i).id()).toList())));
        return Collections.unmodifiableMap(refs);
    }

    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons, Map<String, List<RequirementNodeAssessment>> nodeAssessments,
            AnalysisCoverage analysisCoverage, List<SiblingAssessmentReview> siblingAssessmentReviews,
            com.taxonomy.dto.RequirementEvidenceRegister requirementEvidence) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene, elements,
                relations, legend, decisionTree, evidence, nodeReasons, relationReasons, nodeAssessments,
                analysisCoverage, siblingAssessmentReviews, requirementEvidence, null);
    }

    public ArchitectureReportDocument withFunctionalDesign(com.taxonomy.dto.FunctionalDesign value) {
        if (evidence.guidance() != null && !Objects.equals(value, functionalDesign))
            throw new IllegalArgumentException("Cannot replace the design in an assessed snapshot");
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation, unresolvedGaps,
                diagram, scene, elements, relations, legend, decisionTree, evidence, nodeReasons, relationReasons,
                nodeAssessments, analysisCoverage, siblingAssessmentReviews, requirementEvidence, value);
    }

    public ArchitectureReportDocument(
            String title,
            String languageTag,
            String requirement,
            String scope,
            String recommendation,
            List<String> unresolvedGaps,
            DiagramModel diagram,
            DiagramScene scene,
            List<ElementRow> elements,
            List<RelationRow> relations,
            List<LegendEntry> legend,
            DecisionTreeOverview decisionTree,
            SnapshotEvidence evidence,
            Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons,
            Map<String, List<RequirementNodeAssessment>> nodeAssessments,
            AnalysisCoverage analysisCoverage,
            List<SiblingAssessmentReview> siblingAssessmentReviews) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene, elements,
                relations, legend, decisionTree, evidence, nodeReasons, relationReasons, nodeAssessments,
                analysisCoverage, siblingAssessmentReviews, null);
    }

    public ArchitectureReportDocument withRequirementEvidence(com.taxonomy.dto.RequirementEvidenceRegister value) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene, elements,
                relations, legend, decisionTree, evidence, nodeReasons, relationReasons, nodeAssessments,
                analysisCoverage, siblingAssessmentReviews, value, functionalDesign);
    }


    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons, Map<String, List<RequirementNodeAssessment>> nodeAssessments,
            AnalysisCoverage analysisCoverage) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene,
                elements, relations, legend, decisionTree, evidence, nodeReasons, relationReasons, nodeAssessments,
                analysisCoverage, List.of());
    }

    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons, Map<String, List<RequirementNodeAssessment>> nodeAssessments) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene,
                elements, relations, legend, decisionTree, evidence, nodeReasons, relationReasons, nodeAssessments, null);
    }

    /** Older callers retain their captured graph without inventing missing explanation evidence. */
    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene,
                elements, relations, legend, decisionTree, evidence, Map.of(), Map.of());
    }

    /** Source-compatible constructor for reports created before separate relation mapping evidence. */
    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence, Map<String, String> nodeReasons) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene,
                elements, relations, legend, decisionTree, evidence, nodeReasons, Map.of());
    }

    public ArchitectureReportDocument(String title, String languageTag, String requirement, String scope,
            String recommendation, List<String> unresolvedGaps, DiagramModel diagram, DiagramScene scene,
            List<ElementRow> elements, List<RelationRow> relations, List<LegendEntry> legend,
            DecisionTreeOverview decisionTree, SnapshotEvidence evidence, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons) {
        this(title, languageTag, requirement, scope, recommendation, unresolvedGaps, diagram, scene,
                elements, relations, legend, decisionTree, evidence, nodeReasons, relationReasons, Map.of());
    }

    public ArchitectureReportDocument withSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation,
                unresolvedGaps, diagram, scene, elements, relations, legend, decisionTree, evidence,
                nodeReasons, relationReasons, nodeAssessments, analysisCoverage, reviews, requirementEvidence, functionalDesign);
    }

    public ArchitectureReportDocument withAnalysisCoverage(AnalysisCoverage value) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation,
                unresolvedGaps, diagram, scene, elements, relations, legend, decisionTree, evidence,
                nodeReasons, relationReasons, nodeAssessments, value, siblingAssessmentReviews, requirementEvidence, functionalDesign);
    }

    public ArchitectureReportDocument withNodeAssessments(Map<String, List<RequirementNodeAssessment>> assessments) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation,
                unresolvedGaps, diagram, scene, elements, relations, legend, decisionTree, evidence,
                nodeReasons, relationReasons, assessments, analysisCoverage, siblingAssessmentReviews, requirementEvidence, functionalDesign);
    }

    public ArchitectureReportDocument withNodeReasons(Map<String, String> reasons) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation,
                unresolvedGaps, diagram, scene, elements, relations, legend, decisionTree, evidence, reasons, relationReasons,
                nodeAssessments, analysisCoverage, siblingAssessmentReviews, requirementEvidence, functionalDesign);
    }

    public ArchitectureReportDocument withRelationReasons(Map<String, Map<String, String>> reasons) {
        return new ArchitectureReportDocument(title, languageTag, requirement, scope, recommendation,
                unresolvedGaps, diagram, scene, elements, relations, legend, decisionTree, evidence, nodeReasons, reasons,
                nodeAssessments, analysisCoverage, siblingAssessmentReviews, requirementEvidence, functionalDesign);
    }
    public record ElementRow(
            String id,
            String title,
            String type,
            Double relevance,
            boolean anchor,
            String parentId,
            boolean container,
            Integer depth,
            @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueUuid,
            @JsonInclude(JsonInclude.Include.NON_NULL) CatalogueElementOrigin catalogueOrigin) {
        public ElementRow(String id, String title, String type, Double relevance, boolean anchor,
                          String parentId, boolean container, Integer depth) {
            this(id, title, type, relevance, anchor, parentId, container, depth, null, null);
        }
        public ElementRow(String id, String title, String type, double relevance, boolean anchor,
                          String parentId, boolean container) {
            this(id, title, type, relevance, anchor, parentId, container, null);
        }
    }

    public record RelationRow(
            String id,
            String sourceId,
            String targetId,
            String type,
            String category,
            double relevance,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            Boolean relevanceUnrecorded) {
        public RelationRow {
            relevanceUnrecorded = Boolean.TRUE.equals(relevanceUnrecorded) ? Boolean.TRUE : null;
        }
        public boolean relevanceRecorded() { return relevanceUnrecorded == null; }
        public RelationRow(String id, String sourceId, String targetId, String type, String category, double relevance) {
            this(id, sourceId, targetId, type, category, relevance, false);
        }
    }

    public record LegendEntry(String symbol, String meaning) {}

    public record SnapshotEvidence(
            Long projectId,
            Long requirementId,
            Long requirementVersionId,
            Integer requirementVersionNumber,
            String snapshotId,
            String repositoryId,
            String workspaceId,
            String branch,
            String commit,
            String provider,
            String model,
            String taxonomyFingerprint,
            String graphSha256,
            @JsonInclude(JsonInclude.Include.NON_NULL) com.taxonomy.dto.ArchitectureGuidance guidance) {
        public SnapshotEvidence(Long projectId, Long requirementId, Long requirementVersionId,
                Integer requirementVersionNumber, String snapshotId, String repositoryId, String workspaceId,
                String branch, String commit, String provider, String model, String taxonomyFingerprint, String graphSha256) {
            this(projectId, requirementId, requirementVersionId, requirementVersionNumber, snapshotId,
                    repositoryId, workspaceId, branch, commit, provider, model, taxonomyFingerprint, graphSha256, null);
        }
    }

    public ArchitectureReportDocument {
        ArchitectureEvidence.validateEvidence(diagram, scene, functionalDesign != null);
        diagram =
                new DiagramModel(
                        diagram.title(),
                        List.copyOf(diagram.nodes()),
                        List.copyOf(diagram.edges()),
                        diagram.layout());
        if (functionalDesign != null && !functionalDesign.matches(requirement))
            throw new IllegalArgumentException("Functional design belongs to another requirement revision");
        unresolvedGaps = List.copyOf(unresolvedGaps);
        elements = List.copyOf(elements);
        relations = List.copyOf(relations);
        legend = List.copyOf(legend);
        nodeReasons = nodeReasons == null ? Map.of() : Map.copyOf(nodeReasons);
        var selectedReasons = new LinkedHashMap<String, Map<String, String>>();
        if (relationReasons != null) {
            for (var edge : diagram.edges()) {
                var fields = relationReasons.get(edge.id());
                if (fields == null) continue;
                var copied = new LinkedHashMap<String, String>();
                for (String field : List.of("presenceReason", "decisionComment")) {
                    String value = fields.get(field);
                    if (value != null && !value.isBlank()) copied.put(field, value);
                }
                if (!copied.isEmpty()) selectedReasons.put(edge.id(), Map.copyOf(copied));
            }
        }
        relationReasons = Map.copyOf(selectedReasons);
        nodeAssessments = RequirementNodeAssessment.immutableMap(nodeAssessments);
        siblingAssessmentReviews = siblingAssessmentReviews == null ? List.of() : List.copyOf(siblingAssessmentReviews);
        if (evidence == null || !graphSha256(diagram).equals(evidence.graphSha256()))
            throw new IllegalArgumentException(
                    "Frozen graph digest disagrees with source evidence");
    }

    public static String graphSha256(DiagramModel graph) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            field(out, "taxonomy-frozen-graph-v1");
            for (var n :
                    graph.nodes().stream().sorted(Comparator.comparing(DiagramNode::id)).toList()) {
                field(out, "node");
                field(out, n.id());
                field(out, n.label());
                field(out, n.type());
                out.writeDouble(n.relevance());
                out.writeBoolean(n.anchor());
                out.writeInt(n.layer());
                out.writeInt(n.depth());
                out.writeBoolean(n.selectedForImpact());
                field(out, n.parentId());
                out.writeBoolean(n.container());
                if (n.catalogueUuid() != null) {
                    field(out, "catalogue-uuid-v1");
                    field(out, n.catalogueUuid());
                }
                if (n.catalogueOrigin() != null) {
                    field(out, "catalogue-origin-v1");
                    field(out, n.catalogueOrigin().source());
                    field(out, n.catalogueOrigin().reference());
                    field(out, n.catalogueOrigin().edition());
                }
                if (n.catalogueTerm() != null) {
                    field(out, "catalogue-term-v1");
                    var term = n.catalogueTerm();
                    for (boolean german : List.of(false, true)) {
                        field(out, term.name(german));
                        field(out, term.description(german));
                        out.writeInt(term.aliases(german).size());
                        for (String alias : term.aliases(german)) field(out, alias);
                    }
                }
                if (n.fragmentProposal() != null) {
                    field(out, "fragment-proposal-v1");
                    field(out, n.fragmentProposal().includedBecause());
                    field(out, n.fragmentProposal().presenceReason());
                }
                var assignment = n.responsibility();
                if (assignment != null) {
                    field(out, "organizational-responsibility-v1");
                    field(out, assignment.unitId());
                    field(out, assignment.name());
                    field(out, assignment.sourceId());
                }
                if (n.missingMeasurements() != null) {
                    field(out, "missing-measurements-v1");
                    out.writeBoolean(n.missingMeasurements().relevance());
                    out.writeBoolean(n.missingMeasurements().depth());
                }
            }
            for (var e :
                    graph.edges().stream().sorted(Comparator.comparing(DiagramEdge::id)).toList()) {
                field(out, "edge");
                field(out, e.id());
                field(out, e.sourceId());
                field(out, e.targetId());
                field(out, e.relationType());
                out.writeDouble(e.relevance());
                field(out, e.relationCategory());
                // Preserve historical digests when provenance was absent; newly recorded evidence participates fully.
                if (e.metadata() != null) {
                    field(out, "relationship-provenance-v1");
                    provenance(out, e.metadata());
                    if (!e.relevanceRecorded()) field(out, "unrecorded-relationship-relevance-v1");
                }
            }
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not fingerprint architecture graph", exception);
        }
    }

    private static void provenance(DataOutputStream out, DiagramRelationMetadata m) throws IOException {
        field(out, m.relationId() == null ? null : m.relationId().toString());
        field(out, m.origin() == null ? null : m.origin().name());
        out.writeBoolean(m.confidence() != null);
        if (m.confidence() != null) out.writeDouble(m.confidence());
        field(out, m.includedBecause()); field(out, m.derivationReason()); field(out, m.presenceReason());
        field(out, m.seedType() == null ? null : m.seedType().name());
        // Evidence collection order is presentation only; fingerprint every field in canonical byte order.
        var evidence = new ArrayList<byte[]>();
        for (var item : m.requirementEvidence()) {
            var bytes = new ByteArrayOutputStream();
            evidence(new DataOutputStream(bytes), item);
            evidence.add(bytes.toByteArray());
        }
        evidence.sort(Arrays::compareUnsigned);
        out.writeInt(evidence.size());
        for (byte[] item : evidence) { out.writeInt(item.length); out.write(item); }
        if (m.fragmentProposal() != null) fragment(out, m.fragmentProposal());
    }

    /** Fingerprint the original role spans and complete, still unconfirmed catalogue hypothesis. */
    private static void fragment(DataOutputStream out, com.taxonomy.dto.FragmentProposal proposal) throws IOException {
        field(out, "fragment-dependency-v1");
        field(out, proposal.fragmentId()); field(out, proposal.version()); field(out, proposal.role());
        span(out, proposal.evidence());
        var h = proposal.hypothesis();
        out.writeBoolean(h != null);
        if (h == null) return;
        field(out, proposal.targetRole()); span(out, proposal.targetEvidence());
        field(out, h.id()); field(out, h.sourceCode()); field(out, h.sourceUuid());
        field(out, h.targetCode()); field(out, h.targetUuid()); field(out, h.relationType());
        field(out, h.rationale()); field(out, h.preparationId()); field(out, h.catalogueRevision());
        field(out, h.modelFingerprint()); field(out, h.policyFingerprint());
        out.writeInt(h.evidence().size());
        for (var item : h.evidence()) {
            field(out, item.code()); field(out, item.field()); field(out, item.quote());
        }
        out.writeInt(h.conditions().size());
        for (String condition : h.conditions()) field(out, condition);
        out.writeBoolean(h.english() != null);
        if (h.english() != null) {
            field(out, h.english().rationale());
            for (String condition : h.english().conditions()) field(out, condition);
        }
        out.writeInt(h.publications().size());
        for (var source : h.publications()) {
            field(out, source.id()); field(out, source.title()); field(out, source.edition());
            field(out, source.url()); field(out, source.sha256()); field(out, source.locator());
        }
    }

    private static void span(DataOutputStream out, com.taxonomy.reformulation.Statement.SourceSpan span) throws IOException {
        out.writeInt(span.start()); out.writeInt(span.end()); field(out, span.exactText());
    }

    private static void evidence(DataOutputStream out, com.taxonomy.dto.RelationSearchModel.Edge edge) throws IOException {
        var c = edge.contribution();
        evidenceNode(out, c.source()); field(out, c.text()); field(out, c.quote()); field(out, c.condition());
        evidenceNode(out, edge.target()); field(out, edge.type()); field(out, edge.direction().name());
        var d = edge.evidence();
        out.writeBoolean(d != null);
        if (d != null) {
            field(out, d.targetId()); field(out, d.outcome() == null ? null : d.outcome().name());
            field(out, d.contribution()); field(out, d.quote()); field(out, d.necessity() == null ? null : d.necessity().name());
            field(out, d.condition()); field(out, d.alternativeGroup()); field(out, d.rationale()); field(out, d.question());
        }
    }

    private static void evidenceNode(DataOutputStream out, com.taxonomy.dto.RelationSearchModel.Node node) throws IOException {
        field(out, node.id()); field(out, node.root()); field(out, node.name()); field(out, node.description());
        out.writeBoolean(node.container());
    }

    private static void field(DataOutputStream out, String value) throws IOException {
        if (value == null) {
            out.writeInt(-1);
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }
}

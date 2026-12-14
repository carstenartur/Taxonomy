package com.taxonomy.portfolio.workbench;

import com.taxonomy.portfolio.service.SnapshotExportLabel;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.portfolio.model.PortfolioTypes.ActionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** REST contracts for the read-only, server-authoritative architecture workbench. */
public final class ArchitectureWorkbenchDtos {

    private ArchitectureWorkbenchDtos() {
    }

    public record PreferredFragment(String fragmentId, String fragmentVersion, com.taxonomy.dto.OrganizationFragmentUse implementation) {}

    /** A component's stated function and its exact passage in the frozen requirement. */
    public record NodeContribution(String text, String quote, String condition, String actor) {}

    public record NodeEvidence(NodeOrigin origin, String rationale, List<NodeContribution> contributions) {}

    public record ElementMetadata(
            String nodeCode,
            String nodeTitle,
            String taxonomyRoot,
            double directScore,
            double relevance,
            double confidence,
            String mappingOrigin,
            String hierarchyPath,
            String presenceReason,
            boolean selectedForImpact,
            ReviewStatus reviewStatus,
            ActionStatus actionStatus,
            String actionEvidence,
            String decisionBy,
            Instant decisionAt,
            String decisionComment) {
    }

    public record RelationMetadata(
            String sourceCode,
            String targetCode,
            String relationType,
            String relationOrigin,
            String relationCategory,
            double relevance,
            double confidence,
            String presenceReason,
            ReviewStatus reviewStatus,
            String decisionBy,
            Instant decisionAt,
            String decisionComment) {

        public String signature() {
            return sourceCode + "|" + targetCode + "|" + relationType;
        }
    }

    public record Projection(
            Long projectId,
            String projectKey,
            String projectTitle,
            Long requirementId,
            String requirementKey,
            String requirementTitle,
            String requirementText,
            String snapshotId,
            AnalysisStatus snapshotStatus,
            Instant snapshotCreatedAt,
            String provider,
            String modelName,
            String workspaceId,
            String branchName,
            String commitSha,
            DiagramModel diagram,
            DiagramScene scene,
            Map<String, ElementMetadata> elements,
            Map<String, RelationMetadata> relations,
            List<String> warnings,
            SnapshotProvenance exportProvenance,
            String policyTitleKey,
            String persistedViewTitle,
            Map<String, String> nodeReasons,
            @JsonIgnore AnalysisDiagramSource assessmentSource,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
            Map<String, NodeEvidence> nodeEvidence,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            FunctionalDesign functionalDesign) {

        public Projection(Long projectId, String projectKey, String projectTitle,
                Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                String provider, String modelName, String workspaceId, String branchName, String commitSha,
                DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                Map<String, RelationMetadata> relations, List<String> warnings, SnapshotProvenance exportProvenance,
                String policyTitleKey, String persistedViewTitle, Map<String, String> nodeReasons,
                AnalysisDiagramSource assessmentSource, Map<String, NodeEvidence> nodeEvidence) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, exportProvenance, policyTitleKey, persistedViewTitle,
                    nodeReasons, assessmentSource, nodeEvidence, null);
        }

        public Projection(Long projectId, String projectKey, String projectTitle,
                Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                String provider, String modelName, String workspaceId, String branchName, String commitSha,
                DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                Map<String, RelationMetadata> relations, List<String> warnings, SnapshotProvenance exportProvenance,
                String policyTitleKey, String persistedViewTitle, Map<String, String> nodeReasons,
                AnalysisDiagramSource assessmentSource) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, exportProvenance, policyTitleKey, persistedViewTitle,
                    nodeReasons, assessmentSource, Map.of());
        }

        /** Older views have no separately retained assessment source. */
        public Projection(Long projectId, String projectKey, String projectTitle,
                Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                String provider, String modelName, String workspaceId, String branchName, String commitSha,
                DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                Map<String, RelationMetadata> relations, List<String> warnings, SnapshotProvenance exportProvenance,
                String policyTitleKey, String persistedViewTitle, Map<String, String> nodeReasons) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, exportProvenance, policyTitleKey, persistedViewTitle, nodeReasons, null);
        }

        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        public Map<String, List<PreferredFragment>> getLocalImplementations() {
            return localImplementations(diagram);
        }

        Map<String, List<PreferredFragment>> localImplementations(DiagramModel selected) {
            return SnapshotFragmentImplementations.select(selected, assessmentSource, requirementText,
                    exportProvenance == null ? null : exportProvenance.repositoryId());
        }

        /** Only translate the generated coverage suffix. The author's title belongs to the saved graph. */
        String displayTitle(String title, java.util.Locale locale) {
            if (assessmentSource == null || locale == null || !"de".equals(locale.getLanguage())) return title;
            var coverage = assessmentSource.coverage();
            if (title != null && coverage != null && coverage.hasOpenEvaluations()) {
                String generated = com.taxonomy.export.DiagramProjectionService.coverageTitleSuffix(coverage, false);
                if (title.endsWith(generated)) title = title.substring(0, title.length() - generated.length())
                        + com.taxonomy.export.DiagramProjectionService.coverageTitleSuffix(coverage, true);
            }
            return title;
        }

        DiagramScene displayScene(java.util.Locale locale) {
            if (scene == null || assessmentSource == null || locale == null || !"de".equals(locale.getLanguage())) return scene;
            String title = displayTitle(scene.title(), locale);
            var titles = assessmentSource.germanTitles();
            if (titles.isEmpty() && java.util.Objects.equals(title, scene.title())) return scene;
            var nodes = titles.isEmpty() ? scene.nodes() : scene.nodes().stream()
                    .map(node -> titles.containsKey(node.id()) ? node.withLabel(titles.get(node.id())) : node).toList();
            return new DiagramScene(title, scene.width(), scene.height(), scene.direction(), nodes, scene.edges());
        }

        List<String> assessmentSummary(java.util.Locale locale, DiagramModel graph) {
            return assessmentSource == null ? List.of() : assessmentSource.summary(locale, graph.nodes().size(), graph.edges().size());
        }

        public SnapshotExportLabel exportLabel() {
            return SnapshotExportLabel.forReplay(exportProvenance != null && exportProvenance.recordedReplay());
        }

        /** Source-compatible constructor for projections without separate recorded node explanations. */
        public Projection(Long projectId, String projectKey, String projectTitle,
                Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                String provider, String modelName, String workspaceId, String branchName, String commitSha,
                DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                Map<String, RelationMetadata> relations, List<String> warnings, SnapshotProvenance exportProvenance,
                String policyTitleKey, String persistedViewTitle) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, exportProvenance, policyTitleKey, persistedViewTitle, Map.of());
        }

        /** Source-compatible constructor for projections without persisted title provenance. */
        public Projection(
            Long projectId,
            String projectKey,
            String projectTitle,
            Long requirementId,
            String requirementKey,
            String requirementTitle,
            String requirementText,
            String snapshotId,
            AnalysisStatus snapshotStatus,
            Instant snapshotCreatedAt,
            String provider,
            String modelName,
            String workspaceId,
            String branchName,
            String commitSha,
            DiagramModel diagram,
            DiagramScene scene,
            Map<String, ElementMetadata> elements,
            Map<String, RelationMetadata> relations,
            List<String> warnings,
            SnapshotProvenance exportProvenance,
            String policyTitleKey) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText, snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha, diagram, scene, elements, relations, warnings, exportProvenance, policyTitleKey, null);
        }

        public Projection {
            nodeEvidence = nodeEvidence == null ? Map.of() : Map.copyOf(nodeEvidence);
            elements = elements == null ? Map.of() : Map.copyOf(elements);
            relations = relations == null ? Map.of() : Map.copyOf(relations);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            var captured = new java.util.LinkedHashMap<String, String>();
            if (nodeReasons != null) captured.putAll(nodeReasons);
            // Projections constructed by older callers still retain their recorded mapping evidence.
            elements.forEach((code, element) -> {
                if (element.presenceReason() != null && !element.presenceReason().isBlank())
                    captured.merge(code, element.presenceReason(), (original, reason) ->
                            original.equals(reason) || original.contains(reason) ? original : original + "\n\n" + reason);
            });
            nodeReasons = Map.copyOf(captured);
        }

        /** Mapping/review explanations remain separate from the immutable graph and its digest. */
        public Map<String, Map<String, String>> relationReasons() {
            if (diagram == null || diagram.edges() == null || relations.isEmpty()) return Map.of();
            var captured = new java.util.LinkedHashMap<String, Map<String, String>>();
            for (var edge : diagram.edges()) {
                var relation = relations.get(edge.sourceId() + "|" + edge.targetId() + "|" + edge.relationType());
                if (relation == null) continue;
                var fields = new java.util.LinkedHashMap<String, String>();
                if (relation.presenceReason() != null && !relation.presenceReason().isBlank())
                    fields.put("presenceReason", relation.presenceReason());
                if (relation.decisionComment() != null && !relation.decisionComment().isBlank())
                    fields.put("decisionComment", relation.decisionComment());
                if (!fields.isEmpty()) captured.put(edge.id(), Map.copyOf(fields));
            }
            return Map.copyOf(captured);
        }

        public Projection(Long projectId, String projectKey, String projectTitle,
                          Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                          String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                          String provider, String modelName, String workspaceId, String branchName, String commitSha,
                          DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                          Map<String, RelationMetadata> relations, List<String> warnings, SnapshotProvenance exportProvenance) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, exportProvenance, null);
        }

        public Projection(Long projectId, String projectKey, String projectTitle,
                          Long requirementId, String requirementKey, String requirementTitle, String requirementText,
                          String snapshotId, AnalysisStatus snapshotStatus, Instant snapshotCreatedAt,
                          String provider, String modelName, String workspaceId, String branchName, String commitSha,
                          DiagramModel diagram, DiagramScene scene, Map<String, ElementMetadata> elements,
                          Map<String, RelationMetadata> relations, List<String> warnings) {
            this(projectId, projectKey, projectTitle, requirementId, requirementKey, requirementTitle, requirementText,
                    snapshotId, snapshotStatus, snapshotCreatedAt, provider, modelName, workspaceId, branchName, commitSha,
                    diagram, scene, elements, relations, warnings, null);
        }
    }

    public record SnapshotProvenance(Long requirementVersionId, String taxonomyFingerprint,
                                     String repositoryId, String requirementVersionCreatedBy, Instant requirementVersionCreatedAt,
                                     boolean recordedReplay, AnalysisLanguage analysisLanguage,
                                     Integer requirementVersionNumber, String snapshotCreatedBy) {
        public SnapshotProvenance(Long requirementVersionId, String taxonomyFingerprint, String repositoryId,
                                  String requirementVersionCreatedBy, Instant requirementVersionCreatedAt, boolean recordedReplay,
                                  AnalysisLanguage analysisLanguage) {
            this(requirementVersionId, taxonomyFingerprint, repositoryId, requirementVersionCreatedBy,
                    requirementVersionCreatedAt, recordedReplay, analysisLanguage, null, null);
        }
        public SnapshotProvenance(Long requirementVersionId, String taxonomyFingerprint, String repositoryId,
                                  String requirementVersionCreatedBy, Instant requirementVersionCreatedAt, boolean recordedReplay) {
            this(requirementVersionId, taxonomyFingerprint, repositoryId, requirementVersionCreatedBy,
                    requirementVersionCreatedAt, recordedReplay, null);
        }

        public SnapshotProvenance(Long requirementVersionId, String taxonomyFingerprint, String repositoryId,
                                  String requirementVersionCreatedBy, Instant requirementVersionCreatedAt) {
            this(requirementVersionId, taxonomyFingerprint, repositoryId, requirementVersionCreatedBy,
                    requirementVersionCreatedAt, false);
        }

        public SnapshotProvenance(Long requirementVersionId, String taxonomyFingerprint, String repositoryId) {
            this(requirementVersionId, taxonomyFingerprint, repositoryId, null, null);
        }
    }
}

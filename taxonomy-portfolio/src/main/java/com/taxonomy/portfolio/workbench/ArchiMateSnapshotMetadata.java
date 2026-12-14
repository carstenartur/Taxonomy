package com.taxonomy.portfolio.workbench;

import com.taxonomy.archimate.ArchiMateExportMetadata;
import com.taxonomy.archimate.ArchiMateLoss;
import com.taxonomy.archimate.ArchiMateProperty;
import com.taxonomy.archimate.ArchiMateView;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.export.ArchiMateFunctionalViews;
import com.taxonomy.export.ArchitecturePdfRenderer.DocumentSource;
import com.taxonomy.portfolio.service.SnapshotExportLabel;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.stream.Collectors;

/** Allowlisted immutable requirement, scoped contributions and review data for an inspectable handoff. */
final class ArchiMateSnapshotMetadata {
    private ArchiMateSnapshotMetadata() { }

    static ArchiMateExportMetadata from(Projection projection, DiagramModel graph, String graphSha256) {
        return from(projection, graph, graphSha256, null);
    }

    static ArchiMateExportMetadata from(Projection projection, DiagramModel graph, String graphSha256, Locale requestedLanguage) {
        Map<String, ArchiMateProperty> properties = new LinkedHashMap<>();
        List<ArchiMateLoss> losses = new ArrayList<>();
        var design = projection.functionalDesign();
        boolean bound = design != null && design.matches(projection.requirementText());
        // Keep legacy catalogue-only exchanges independent of the exporting JVM's locale.
        boolean legacy = requestedLanguage == null && !bound && projection.assessmentSource() == null
                && (projection.exportProvenance() == null || projection.exportProvenance().analysisLanguage() == null);
        var language = legacy ? Locale.ENGLISH : ArchitectureWorkbenchService.diagramLocale(projection, requestedLanguage);
        boolean de = "de".equals(language.getLanguage());
        if (de || bound) put(properties, "displayLanguage", de ? "de" : "en");
        var summary = projection.assessmentSummary(language, graph);
        if (!summary.isEmpty()) {
            put(properties, "analysisSummary", String.join("\n", summary));
            put(properties, "analysisSummaryLanguage", "de".equals(language.getLanguage()) ? "de" : "en");
        }
        String id = projection.snapshotId();
        put(properties, "snapshotId", id);
        put(properties, "snapshotStatus", projection.snapshotStatus());
        if (projection.exportLabel() == SnapshotExportLabel.DEMO) {
            put(properties, "analysisProvider", projection.provider());
        }
        put(properties, "snapshotCreatedAt", projection.snapshotCreatedAt());
        put(properties, "projectId", projection.projectId());
        if (bound) {
            put(properties, "projectKey", projection.projectKey());
            put(properties, "projectTitle", projection.projectTitle());
            put(properties, "requirementKey", projection.requirementKey());
            put(properties, "requirementTitle", projection.requirementTitle());
        }
        put(properties, "requirementId", projection.requirementId());
        put(properties, "workspaceId", projection.workspaceId());
        put(properties, "branch", projection.branchName());
        put(properties, "authoritativeCommit", projection.commitSha());
        put(properties, "canonicalGraphSha256", graphSha256);
        if (projection.requirementText() != null) {
            put(properties, "requirementText", projection.requirementText());
            put(properties, "requirementSha256", sha256(projection.requirementText()));
        } else {
            losses.add(new ArchiMateLoss("model", id, "requirementText", "OMITTED",
                    "The original requirement is not retained in this frozen projection; no current text was substituted."));
        }
        if (projection.exportProvenance() != null) {
            put(properties, "requirementVersionId", projection.exportProvenance().requirementVersionId());
            put(properties, "taxonomyFingerprint", projection.exportProvenance().taxonomyFingerprint());
            put(properties, "repositoryId", projection.exportProvenance().repositoryId());
        }
        for (String field : List.of("requirementVersionId", "taxonomyFingerprint", "repositoryId", "selectionProfileFingerprint")) {
            if (!properties.containsKey("taxonomy." + field)) {
                losses.add(new ArchiMateLoss("model", id, field, "OMITTED",
                        "Not retained in the authorized persisted snapshot projection; no current-state value was substituted."));
            }
        }
        for (String field : List.of("providerPayload", "prompt", "sourceEvidence", "warnings")) {
            losses.add(new ArchiMateLoss("model", id, field, "OMITTED",
                    field.equals("sourceEvidence")
                            ? "Raw model-level provider/source evidence is omitted; recorded scoped relationship evidence is retained where present."
                            : "Outside the authorized model exchange subset; use the canonical evidence report when separately authorized."));
        }
        Map<String, Map<String, ArchiMateProperty>> elements = new LinkedHashMap<>();
        var implementations = projection.localImplementations(graph);
        for (var node : graph.nodes()) {
            if (node.container()) continue;
            Map<String, ArchiMateProperty> values = new LinkedHashMap<>();
            if (de) {
                String title = CatalogueTerm.displayLabel(node.label(), node.catalogueTerm(), true);
                if (projection.assessmentSource() != null)
                    title = projection.assessmentSource().germanTitles().getOrDefault(node.id(), title);
                if (title != null && !title.isBlank() && !title.equals(node.label())) put(values, "displayLabelDe", title);
            }
            put(values, "preferredFragmentImplementations", SnapshotFragmentImplementations.property(implementations.get(node.id())));
            var metadata = projection.elements().get(node.id());
            if (metadata != null) {
                if (node.relevanceRecorded()) {
                    values.put("taxonomy.directScore", ArchiMateProperty.number(metadata.directScore()));
                    values.put("taxonomy.confidence", ArchiMateProperty.number(metadata.confidence()));
                }
                put(values, "taxonomyRoot", metadata.taxonomyRoot());
                put(values, "mappingOrigin", metadata.mappingOrigin());
                put(values, "hierarchyPath", metadata.hierarchyPath());
                put(values, "reviewStatus", metadata.reviewStatus());
                put(values, "actionStatus", metadata.actionStatus());
                put(values, "actionEvidence", metadata.actionEvidence());
                put(values, "decisionBy", metadata.decisionBy());
                put(values, "decisionAt", metadata.decisionAt());
                put(values, "decisionRationale", metadata.decisionComment());
                put(values, "presenceReason", metadata.presenceReason());
            } else {
                losses.add(new ArchiMateLoss("element", node.id(), "reviewMetadata", "OMITTED",
                        "No persisted mapping metadata is available for this selected element."));
            }
            elements.put(node.id(), values);
        }
        Map<String, Map<String, ArchiMateProperty>> relations = new LinkedHashMap<>();
        for (var edge : graph.edges()) {
            var metadata = projection.relations().get(edge.sourceId() + "|" + edge.targetId() + "|" + edge.relationType());
            if (metadata == null) continue;
            Map<String, ArchiMateProperty> values = new LinkedHashMap<>();
            if (edge.relevanceRecorded()) values.put("taxonomy.confidence", ArchiMateProperty.number(metadata.confidence()));
            else if (edge.metadata().confidence() != null) values.put("taxonomy.confidence", ArchiMateProperty.number(edge.metadata().confidence()));
            put(values, "relationOrigin", metadata.relationOrigin());
            put(values, "reviewStatus", metadata.reviewStatus());
            put(values, "decisionBy", metadata.decisionBy());
            put(values, "decisionAt", metadata.decisionAt());
            put(values, "decisionRationale", metadata.decisionComment());
            relations.put(edge.id(), values);
            if (edge.metadata() == null || edge.metadata().presenceReason() == null) {
                losses.add(new ArchiMateLoss("relationship", edge.id(), "presenceReason", "OMITTED",
                        "No recorded neutral relationship presence reason is exported; reviewed human rationale is retained."));
            }
        }
        List<ArchiMateView> review = List.of();
        if (bound) {
            var assessment = projection.assessmentSource();
            var register = DocumentSource.select(assessment == null ? null : assessment.requirementEvidence(),
                    projection.requirementText(), graph.nodes().stream().filter(n -> !n.container())
                            .map(DiagramNode::id).collect(Collectors.toSet()));
            review = ArchiMateFunctionalViews.from(design, projection.requirementText(), register, de);
            put(properties, "reviewViewProfile", "taxonomy-functional-notes-v1");
            put(properties, "functionalDesignSourceSha256", design.sourceSha256());
            put(properties, "functionalDesignStatus", design.status());
        } else if (design != null) {
            losses.add(new ArchiMateLoss("model", id, "functionalDesign", "OMITTED",
                    "The saved design does not match the authorized requirement revision."));
        }
        return new ArchiMateExportMetadata("snapshot-" + id, properties, elements, relations, losses, review);
    }

    private static void put(Map<String, ArchiMateProperty> properties, String name, Object value) {
        if (value != null) properties.put("taxonomy." + name, ArchiMateProperty.text(value.toString()));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}

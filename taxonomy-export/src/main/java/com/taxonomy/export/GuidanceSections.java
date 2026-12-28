package com.taxonomy.export;

import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dto.ArchitectureGuidance;
import com.taxonomy.dto.ArchitectureReport;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.export.FunctionalDesignSections.Section;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Formats recorded findings only. No profile lookup or evaluation occurs during export. */
public final class GuidanceSections {
    private GuidanceSections() {}

    public static ArchitectureGuidance retained(ArchitectureReport report) {
        var view = report.getArchitectureView();
        return view != null && view.getGuidance() != null && report.getBusinessText() != null
                && report.getBusinessText().equals(view.getOriginalRequirementText())
                ? ArchitectureGuidance.validated(view, report.getFunctionalDesign()) : null;
    }

    /** A view-wide result must not be presented as a check of a filtered diagram or a different text. */
    public static final class Binding {
        private record Link(String from, String relation, String to, Long id, com.taxonomy.dto.RelationOrigin origin,
                List<com.taxonomy.dto.RelationSearchModel.Edge> evidence, com.taxonomy.dto.FragmentProposal proposal) {}
        private final String original;
        private final Set<String> nodes;
        private final List<Link> edges;
        private final ArchitectureGuidance guidance;

        private Binding(RequirementArchitectureView view, ArchitectureGuidance guidance) {
            original = view.getOriginalRequirementText();
            nodes = view.getIncludedElements().stream().map(n -> n.getNodeCode()).collect(Collectors.toUnmodifiableSet());
            edges = view.getIncludedRelationships().stream()
                    .map(e -> new Link(e.getSourceCode(), e.getRelationType(), e.getTargetCode(),
                            e.getRelationId(), e.getOrigin(), e.getRequirementEvidence(), e.getFragmentProposal())).toList();
            this.guidance = guidance;
        }

        static Binding capture(RequirementArchitectureView view, FunctionalDesign design) {
            if (view == null || view.getGuidance() == null || view.getOriginalRequirementText() == null) return null;
            var saved = ArchitectureGuidance.validated(view, design);
            return saved == null ? null : new Binding(view, saved);
        }

        ArchitectureGuidance select(String text, DiagramScene scene) {
            if (!original.equals(text) || scene == null || nodes.size() != scene.nodes().size()
                    || edges.size() != scene.edges().size()
                    || !nodes.equals(scene.nodes().stream().map(n -> n.id()).collect(Collectors.toSet()))) return null;
            var remaining = edges.stream().collect(Collectors.groupingBy(e -> e, Collectors.counting()));
            for (var edge : scene.edges()) {
                var metadata = edge.metadata();
                if (metadata == null) return null;
                var key = new Link(edge.sourceId(), edge.relationType(), edge.targetId(), metadata.relationId(),
                        metadata.origin(), metadata.requirementEvidence(), metadata.fragmentProposal());
                long count = remaining.getOrDefault(key, 0L);
                if (count == 0) return null;
                remaining.put(key, count - 1);
            }
            return guidance;
        }
    }

    public static List<Section> from(ArchitectureGuidance saved, boolean de, boolean brief) {
        return sections(saved, de, brief, false);
    }

    /** Keep every finding and every source in print, with one entry per viewpoint. */
    public static List<Section> forWord(ArchitectureGuidance saved, boolean de, boolean brief) {
        return sections(saved, de, brief, true);
    }

    private static List<Section> sections(ArchitectureGuidance saved, boolean de, boolean brief, boolean print) {
        if (saved == null) return List.of();
        var result = new ArrayList<Section>();
        var summary = new ArrayList<String>();
        summary.add(saved.profileId() + " · " + saved.edition() + " · " + (de ? "Prüfversion " : "Evaluator ") + saved.evaluatorVersion());
        summary.add(de ? "Die Strukturprüfung erteilt keine Freigabe und bescheinigt keine Konformität."
                : "Structural checks do not grant approval or certify conformance.");
        for (String code : List.of("OBSERVED", "GAPS", "INCONCLUSIVE", "MANUAL")) {
            var byScope = saved.findings().stream().filter(f -> code.equals(f.status()))
                    .collect(Collectors.groupingBy(ArchitectureGuidance.Finding::scope, java.util.LinkedHashMap::new,
                            Collectors.mapping(ArchitectureGuidance.Finding::viewId, Collectors.toList())));
            byScope.forEach((source, ids) -> summary.add(scope(source, de) + " · " + status(code, de)
                    + " (" + ids.size() + ") · " + String.join(", ", ids)));
        }
        summary.add((de ? "Profil" : "Profile") + " SHA-256 · " + saved.profileSha256());
        summary.add((de ? "Prüfgrundlage" : "Input") + " SHA-256 · " + saved.inputSha256());
        summary.add((de ? "Katalog · " : "Catalogue · ") + Objects.toString(saved.catalogueFingerprint(),
                de ? "Stand unbekannt" : "Revision unknown"));
        result.add(new Section(de ? "Gespeicherte Sichtenprüfung" : "Recorded viewpoint assessment", summary));
        if (brief) return List.copyOf(result);
        var findings = new ArrayList<String>();
        for (var f : saved.findings()) {
            if (print) {
                var item = new StringBuilder(f.viewId()).append(" · ").append(f.title())
                        .append(" (§ ").append(f.section()).append(de ? ", S. " : ", p. ").append(f.page()).append(")");
                // Scope and result are indexed above. Disambiguate repeated IDs across projections.
                if (saved.findings().stream().anyMatch(other -> other.viewId().equals(f.viewId())
                        && !other.scope().equals(f.scope()))) item.append(" · ").append(scope(f.scope(), de));
                appendItems(item, de ? "Beleg" : "Witness", f.witnesses());
                appendItems(item, de ? "Nicht beobachtet" : "Not observed", f.missing());
                appendItems(item, de ? "Ohne Zuordnung" : "Unmapped", f.unmapped());
                findings.add(item.toString());
                continue;
            }
            findings.add(f.viewId() + " · " + f.title() + " · " + scope(f.scope(), de) + " · " + status(f.status(), de)
                    + " · § " + f.section() + (de ? ", S. " : ", p. ") + f.page());
            for (var item : f.witnesses()) findings.add(f.viewId() + (de ? " · Beleg · " : " · Witness · ") + item);
            for (var item : f.missing()) findings.add(f.viewId() + (de ? " · Nicht beobachtet · " : " · Not observed · ") + item);
            for (var item : f.unmapped()) findings.add(f.viewId() + (de ? " · Ohne Zuordnung · " : " · Unmapped · ") + item);
        }
        if (!findings.isEmpty()) result.add(new Section(de ? "Prüfung je Sicht" : "Findings by viewpoint", findings));
        if (!saved.traces().isEmpty()) result.add(new Section(de ? "Herkunft der Beziehungen" : "Relationship provenance",
                print ? groupedTraces(saved) : saved.traces().stream().map(t -> t.source() + " → " + t.relation() + " → " + t.target()
                        + " · " + t.origin() + " · " + t.status() + " · " + t.basis()).toList()));
        if (!saved.suggestedFragments().isEmpty()) result.add(new Section(de ? "Bausteinvorschläge" : "Suggested building blocks",
                saved.suggestedFragments()));
        if (!saved.references().isEmpty()) result.add(new Section(de ? "Fundstellen" : "Citations",
                saved.references().stream().map(r -> r.owner() + " · " + r.publication() + " § " + r.section()
                        + (de ? ", S. " : ", p. ") + r.pages() + " · " + r.status()
                        + (r.hint().isEmpty() ? "" : " · " + r.hint())).toList()));
        if (!saved.publications().isEmpty()) result.add(new Section(de ? "Quellen der Sichtenprüfung" : "Viewpoint references",
                saved.publications().stream().map(p -> p.id() + " · " + p.title() + " · " + p.edition() + " · " + p.url() + " · "
                        + (p.sha256() == null ? (de ? "Prüfsumme offen" : "Checksum not recorded") : "SHA-256 " + p.sha256())).toList()));
        return List.copyOf(result);
    }

    private static void appendItems(StringBuilder row, String label, List<String> values) {
        if (!values.isEmpty()) row.append(" · ").append(label).append(" — ").append(String.join(", ", values));
    }

    private static List<String> groupedTraces(ArchitectureGuidance saved) {
        record Evidence(String type, String origin, String status, String basis) {}
        var groups = new java.util.LinkedHashMap<Evidence, List<String>>();
        for (var trace : saved.traces()) {
            var key = new Evidence(trace.relation(), trace.origin(), trace.status(), trace.basis());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(trace.source() + " → " + trace.target());
        }
        var result = new ArrayList<String>();
        groups.forEach((key, links) -> result.add(key.type() + " · " + key.origin() + " · " + key.status()
                + " · " + key.basis() + " — " + String.join(", ", links)));
        return result;
    }

    private static String scope(String scope, boolean de) {
        return switch (scope) {
            case "FUNCTIONAL_DESIGN" -> de ? "Fachentwurf" : "Functional design";
            case "ANALYSIS" -> de ? "Analyse" : "Analysis";
            default -> scope;
        };
    }

    private static String status(String status, boolean de) {
        return switch (status) {
            case "OBSERVED" -> de ? "Struktur beobachtet" : "Structure observed";
            case "GAPS" -> de ? "Lücken" : "Gaps";
            case "INCONCLUSIVE" -> de ? "Nicht entscheidbar" : "Inconclusive";
            case "MANUAL" -> de ? "Manuell prüfen" : "Manual review";
            default -> status;
        };
    }
}

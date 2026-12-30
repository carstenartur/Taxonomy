package com.taxonomy.export;

import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.CatalogueSourceUuids;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.OrganizationFragmentUse;
import com.taxonomy.dto.RequirementEvidenceRegister;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Source information for diagrams projected directly from a server-side assessment. */
public record AnalysisDiagramSource(String provider, String status, String branch, String commit, AnalysisCoverage coverage,
                                    Map<String, String> germanTitles, RelationSearchReport relationSearch,
                                    RequirementEvidenceRegister requirementEvidence,
                                    @com.fasterxml.jackson.annotation.JsonIgnore Map<String, OrganizationFragmentUse> fragmentPreferences,
                                    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                    com.taxonomy.dto.FunctionalDesign functionalDesign,
                                    @com.fasterxml.jackson.annotation.JsonIgnore GuidanceSections.Binding guidanceBinding) {
    public AnalysisDiagramSource(String provider, String status, String branch, String commit, AnalysisCoverage coverage,
                                 Map<String, String> germanTitles, RelationSearchReport relationSearch,
                                 RequirementEvidenceRegister requirementEvidence, Map<String, OrganizationFragmentUse> fragmentPreferences,
                                 com.taxonomy.dto.FunctionalDesign functionalDesign) {
        this(provider, status, branch, commit, coverage, germanTitles, relationSearch, requirementEvidence,
                fragmentPreferences, functionalDesign, null);
    }

    public com.taxonomy.dto.ArchitectureGuidance guidanceFor(String text, com.taxonomy.diagram.DiagramScene scene) {
        return guidanceBinding == null ? null : guidanceBinding.select(text, scene);
    }

    public AnalysisDiagramSource(String provider, String status, String branch, String commit, AnalysisCoverage coverage,
                                 Map<String, String> germanTitles, RelationSearchReport relationSearch,
                                 RequirementEvidenceRegister requirementEvidence, Map<String, OrganizationFragmentUse> fragmentPreferences) {
        this(provider, status, branch, commit, coverage, germanTitles, relationSearch, requirementEvidence, fragmentPreferences, null);
    }

    public AnalysisDiagramSource(String provider, String status, String branch, String commit, AnalysisCoverage coverage,
                                 Map<String, String> germanTitles, RelationSearchReport relationSearch,
                                 RequirementEvidenceRegister requirementEvidence) {
        this(provider, status, branch, commit, coverage, germanTitles, relationSearch, requirementEvidence, Map.of());
    }

    public AnalysisDiagramSource {
        fragmentPreferences = fragmentPreferences == null ? Map.of() : Map.copyOf(fragmentPreferences);
        germanTitles = germanTitles == null ? Map.of() : Map.copyOf(germanTitles);
    }

    public AnalysisDiagramSource(String provider, String status, String branch, String commit, AnalysisCoverage coverage) {
        this(provider, status, branch, commit, coverage, Map.of(), null, null);
    }
    public AnalysisDiagramSource(String provider, String status, String branch, String commit) {
        this(provider, status, branch, commit, null);
    }

    public static AnalysisDiagramSource from(AnalysisResult result) {
        var tree = result.getTree();
        return from(result, tree == null || tree.isEmpty() ? null : CatalogueSourceUuids.retainedRows(tree));
    }

    public static AnalysisDiagramSource from(AnalysisResult result, CatalogueSourceUuids.RetainedRows retained) {
        var model = result.getModelBinding();
        var view = result.getViewContext();
        String branch = model != null ? model.branch() : view != null ? view.basedOnBranch() : null;
        String commit = model != null ? model.commit() : view != null ? view.basedOnCommit() : null;
        var architecture = result.getArchitectureView();
        var coverage = result.getAnalysisCoverage();
        if (coverage == null && architecture != null) coverage = architecture.getAnalysisCoverage();
        String status = result.getStatus();
        if (status == null && architecture != null) status = architecture.getAnalysisStatus();
        if (coverage != null && coverage.hasOpenEvaluations() && (status == null || "SUCCESS".equals(status))) status = "PARTIAL";
        var titles = new LinkedHashMap<String, String>();
        if (architecture != null && architecture.getIncludedElements() != null) {
            for (var element : architecture.getIncludedElements()) {
                if (element == null || element.getNodeCode() == null || element.getTitle() == null) continue;
                var row = retained == null ? null : retained.row(element.getNodeCode(), element.getTaxonomySheet(), element.claimedCatalogueUuid());
                if (retained != null && row == null) continue;
                String translated = element.displayTitle(true);
                if (translated.equals(element.getTitle()) && row != null && element.getTitle().equals(row.getNameEn())
                        && row.getNameDe() != null && !row.getNameDe().isBlank()) translated = row.getNameDe();
                translated = DiagramPresentation.elementTitle(element, translated, true);
                if (!element.getTitle().equals(translated)) titles.put(element.getNodeCode(), translated);
            }
        }
        var search = result.getRelationSearchReport();
        if (search == null && architecture != null) search = architecture.getRelationSearchReport();
        return new AnalysisDiagramSource(result.getProvider(), status, branch, commit, coverage, titles, search, result.getRequirementEvidence(),
                model == null ? Map.of() : model.fragmentPreferences(), result.getFunctionalDesign(),
                GuidanceSections.Binding.capture(architecture, result.getFunctionalDesign()));
    }

    /** Human-readable extent of the actual drawing and its source assessment. */
    public List<String> summary(Locale locale, int elements, int relationships) {
        if ((status == null || status.isBlank()) && coverage == null) return List.of();
        Locale language = locale == null ? Locale.ENGLISH : locale;
        boolean de = Locale.GERMAN.getLanguage().equals(language.getLanguage());
        var count = NumberFormat.getIntegerInstance(language);
        var lines = new ArrayList<String>();
        if (status != null && !status.isBlank()) {
            String label = switch (status) {
                case "PARTIAL", "COMPLETED_WITH_GAPS" -> de ? "Teilergebnis" : "Partial result";
                case "SUCCESS", "COMPLETED" -> de ? "Abgeschlossen" : "Completed";
                case "ERROR", "FAILED" -> de ? "Fehlgeschlagen" : "Failed";
                case "CANCELLED" -> de ? "Abgebrochen" : "Cancelled";
                case "IN_PROGRESS", "RUNNING" -> de ? "In Bearbeitung" : "In progress";
                case "PENDING", "QUEUED" -> de ? "Ausstehend" : "Pending";
                case "PAUSED" -> de ? "Pausiert" : "Paused";
                case "STOPPED" -> de ? "Angehalten" : "Stopped";
                default -> status;
            };
            lines.add((de ? "Analysestand: " : "Analysis status: ") + label);
        }
        lines.add((de ? "Dargestellte Elemente: " : "Elements shown: ") + count.format(elements)
                + (de ? " · Beziehungen: " : " · Relationships: ") + count.format(relationships));
        if (coverage != null) {
            lines.add((de ? "Bewertete Katalogelemente: " : "Catalogue elements assessed: ") + count.format(coverage.assessedNodes())
                    + (de ? " von " : " of ") + count.format(coverage.nodes().size())
                    + (de ? " · Ohne Bewertung: " : " · Unassessed: ") + count.format(coverage.unknownNodes()));
            if (coverage.hasOpenEvaluations()) lines.add((de ? "Davon offen, blockiert oder fehlgeschlagen: "
                    : "Of these, open, blocked or failed: ") + count.format(coverage.failedOrBlockedNodes()));
        }
        if ("PARTIAL".equals(status) || "COMPLETED_WITH_GAPS".equals(status)
                || coverage != null && coverage.hasOpenEvaluations()) {
            lines.add(de ? "Welche weiteren Elemente oder Beziehungen fachlich erforderlich sind, bleibt offen."
                    : "Further elements or relationships may be required.");
        }
        return List.copyOf(lines);
    }
}

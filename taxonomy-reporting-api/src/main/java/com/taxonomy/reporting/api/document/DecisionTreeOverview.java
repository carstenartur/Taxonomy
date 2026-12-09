package com.taxonomy.reporting.api.document;

import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.reporting.api.decision.DecisionReportScope;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport.*;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.*;

/** Complete, ordered navigation evidence, independent of the leading decision path. */
public record DecisionTreeOverview(List<DecisionTreeRow> rows, List<String> warnings,
        @JsonInclude(JsonInclude.Include.NON_NULL) ReviewCounts candidateReview) {
    public DecisionTreeOverview(List<DecisionTreeRow> rows, List<String> warnings) {
        this(rows, warnings, null);
    }

    /** Counts within the exported roots. The admitted denominator is unknown for a subset or a legacy run. */
    public record ReviewCounts(Integer admitted, int reviewed, int withContributions, int contributions,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) String stopReason,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> warnings) {
        public ReviewCounts(Integer admitted, int reviewed, int withContributions, int contributions) {
            this(admitted, reviewed, withContributions, contributions, null, List.of());
        }
        public ReviewCounts {
            stopReason = stopReason == null || stopReason.isBlank() ? null : stopReason;
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
        public List<String> diagnostics(boolean german) {
            var result = new ArrayList<String>();
            if (stopReason != null) result.add((german ? "Abbruchgrund der Kandidatenprüfung: " : "Candidate review stop reason: ") + stopReason);
            for (var warning : warnings)
                result.add((german ? "Hinweis aus der Kandidatenprüfung: " : "Candidate review warning: ") + warning);
            return result;
        }

        public String summary(boolean de) {
            String total = admitted == null ? "" : (de ? " von " : " of ") + admitted;
            int counted = admitted == null ? reviewed : admitted;
            String candidates = de ? (counted == 1 ? " Kandidat geprüft" : " Kandidaten geprüft")
                    : (counted == 1 ? " candidate reviewed" : " candidates reviewed");
            String countLabel = de ? (contributions == 1 ? " Beitrag" : " Beiträge")
                    : (contributions == 1 ? " contribution" : " contributions");
            return reviewed + total + candidates + " · " + withContributions
                    + (de ? " mit Beitrag · " : " with contributions · ") + contributions + countLabel;
        }
    }

    public enum State {
        ASSESSED("Fachlich beurteilt", "Requirement assessed"),
        CONTEXT("Katalogpfad", "Catalogue path"), SUPPORTED("Beitrag belegt", "Contribution supported"),
        CONDITIONAL("Beitrag mit Bedingung", "Conditional contribution"), QUESTIONED("Offene Frage", "Open question"),
        NO_CONTRIBUTION("Geprüft ohne Beitrag", "Reviewed without contribution"), UNRESOLVED("Prüfergebnis offen", "Review unresolved"),
        RELATED("Geprüfte Beziehung", "Verified relationship"),
        STOPPED("Auswahl endet auf dieser Ebene", "Selection ends at this level"),
        CHILDREN_OPEN("Prüfung der Kinder offen", "Child assessment open"),
        WEIGHT_UNKNOWN("Effektive Relevanz offen", "Effective relevance unknown");
        private final String de;
        private final String en;
        State(String de, String en) { this.de = de; this.en = en; }
        public String label(boolean german) { return german ? de : en; }
    }

    public record Contribution(String text, String quote, String condition) {}
    /** Source-bound catalogue applicability, distinct from the model's relationship condition. */
    public record CatalogueCondition(String hypothesisId, String preparationId, int conditionIndex, String condition,
            RelationSearchModel.Applicability disposition, String quote, String rationale) {}
    public record Relation(String source, String type, String target, String quote, String condition, String necessity,
                           String rationale, String alternativeGroup,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) String contributionSource,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) String contributionCondition,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY) List<CatalogueCondition> catalogueConditions) {
        public Relation {
            catalogueConditions = catalogueConditions == null ? List.of() : List.copyOf(catalogueConditions);
        }

        String qualifier(boolean german) {
            String kind = switch (Objects.toString(necessity, "")) {
                case "REQUIRED" -> german ? "erforderlich" : "required";
                case "OPTIONAL" -> "optional";
                case "ALTERNATIVE" -> german ? "Alternative" : "alternative";
                default -> Objects.toString(necessity, "");
            };
            return alternativeGroup == null || alternativeGroup.isBlank() ? kind : kind + " · " + alternativeGroup;
        }
    }
    public record Finding(State state, Double suitability, String rationale, String question,
                          List<Contribution> contributions, List<Relation> relationships,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) List<RequirementNodeAssessment> assessments,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) List<RelationSearchModel.Unfinished> openRelationships) {
        public Finding(State state, Double suitability, String rationale, String question, List<Contribution> contributions, List<Relation> relationships) {
            this(state, suitability, rationale, question, contributions, relationships, List.of(), List.of());
        }

        public Finding withUnknownWeight(double rawSuitability) {
            return new Finding(state, rawSuitability, rationale, question, contributions, relationships, assessments, openRelationships);
        }

        public Finding withAssessments(List<RequirementNodeAssessment> values) {
            return new Finding(state, suitability, rationale, question, contributions, relationships, values, openRelationships);
        }

        public Finding withOpenRelationships(List<RelationSearchModel.Unfinished> questions) {
            return new Finding(state, suitability, rationale, question, contributions, relationships, assessments, questions);
        }

        public Finding {
            Objects.requireNonNull(state);
            openRelationships = openRelationships == null ? List.of() : List.copyOf(openRelationships);
            assessments = assessments == null ? List.of() : List.copyOf(assessments);
            contributions = contributions == null ? List.of() : List.copyOf(contributions);
            relationships = relationships == null ? List.of() : List.copyOf(relationships);
        }
        public Finding(State state) { this(state, null, null, null, List.of(), List.of()); }

        public String label(boolean german) {
            String status = suitability == null ? state.label(german)
                    : (german ? "Eignung " : "Suitability ") + com.taxonomy.dto.AnalysisPercentages.display(suitability)
                            + " · " + State.WEIGHT_UNKNOWN.label(german)
                            + (state == State.WEIGHT_UNKNOWN ? "" : " · " + state.label(german));
            return openRelationships.isEmpty() || state == State.QUESTIONED ? status
                    : status + (german ? " · Offene Beziehungsfrage" : " · Open relationship question");
        }

        public String evidenceText(boolean german) {
            var parts = new ArrayList<String>();
            if (rationale != null && !rationale.isBlank()) parts.add(rationale);
            if (question != null && !question.isBlank()) parts.add(question);
            for (var contribution : contributions) {
                parts.add(contribution.text() + " · “" + contribution.quote() + "”"
                        + conditionText(contribution.condition(), german));
            }
            for (var relation : relationships) {
                String qualifier = relation.qualifier(german);
                parts.add(relation.source() + " → " + relation.type() + " → " + relation.target()
                        + (qualifier.isEmpty() ? "" : " (" + qualifier + ")")
                        + " · “" + relation.quote() + "”" + conditionText(relation.condition(), german)
                        + (relation.contributionCondition() == null || relation.contributionCondition().isBlank() ? ""
                                : (german ? " · Bedingung des Quellbeitrags" : " · Source contribution condition")
                                        + " (" + relation.contributionSource() + "): " + relation.contributionCondition())
                        + (relation.rationale() == null || relation.rationale().isBlank() ? "" : " · " + relation.rationale()));
                for (var check : relation.catalogueConditions()) {
                    parts.add((german ? "Geprüfte Katalogbedingung" : "Verified catalogue condition")
                            + " (" + check.hypothesisId() + " / " + check.preparationId() + "): " + check.condition()
                            + " · “" + check.quote() + "” · " + check.rationale());
                }
            }
            for (var work : openRelationships) {
                String owner = work.questionOwner() == null ? "" : switch (work.questionOwner()) {
                    case ARCHITECTURE -> german ? " · Architektur" : " · Architecture";
                    case REQUIREMENT_AUTHOR -> german ? " · Anforderungsverfasser" : " · Requirement author";
                };
                String direction = work.direction() == null ? "" : work.direction() == RelationSearchModel.Direction.INCOMING
                        ? (german ? " · eingehend" : " · incoming") : (german ? " · ausgehend" : " · outgoing");
                parts.add((german ? "Offene Beziehungsfrage" : "Open relationship question") + " · " + work.sourceId()
                        + (work.type() == null || work.type().isBlank() ? "" : " · " + work.type()) + direction
                        + (work.targets().isEmpty() ? "" : " · " + String.join(", ", work.targets())) + owner + ": " + work.question()
                        + (work.reason() == null || work.reason().isBlank() ? "" : " · " + work.reason()));

            }
            for (var assessment : assessments) {
                String status = switch (assessment.evidenceStatus()) {
                    case SUPPORTED -> State.SUPPORTED.label(german);
                    case UNRESOLVED -> State.UNRESOLVED.label(german);
                    case CONFLICT -> german ? "Widerspruch" : "Conflict";
                    case NOT_APPLICABLE -> german ? "Nicht anwendbar" : "Not applicable";
                    case OUT_OF_SCOPE -> german ? "Außerhalb des Umfangs" : "Out of scope";
                };
                parts.add(status + " · " + assessment.rationale()
                        + (assessment.requirementQuote().isBlank() ? "" : " · “" + assessment.requirementQuote() + "”")
                        + conditionText(assessment.condition(), german));
                if (!assessment.question().isBlank()) parts.add(assessment.question());
            }
            return String.join("\n", parts);
        }

        private static String conditionText(String condition, boolean german) {
            return condition == null || condition.isBlank() ? "" : (german ? " · Bedingung: " : " · Condition: ") + condition;
        }
    }

    public DecisionTreeOverview {
        rows = List.copyOf(rows);
        warnings = List.copyOf(warnings);
    }

    public record DecisionTreeRow(
            int depth,
            String code,
            String title,
            Double score,
            Disposition disposition,
            Integer chapterNumber,
            String bookmark,
            @JsonInclude(JsonInclude.Include.NON_NULL) Assignment responsibility,
            @JsonInclude(JsonInclude.Include.NON_NULL) Finding finding) {
        public DecisionTreeRow(int depth, String code, String title, Double score, Disposition disposition,
                Integer chapterNumber, String bookmark, Assignment responsibility) {
            this(depth, code, title, score, disposition, chapterNumber, bookmark, responsibility, null);
        }
        public DecisionTreeRow(int depth, String code, String title, Double score, Disposition disposition,
                Integer chapterNumber, String bookmark) {
            this(depth, code, title, score, disposition, chapterNumber, bookmark, null);
        }
    }

    public DecisionTreeOverview withResponsibilities(Map<String, Assignment> assignments) {
        if (assignments.isEmpty()) return this;
        return new DecisionTreeOverview(rows.stream().map(row -> new DecisionTreeRow(row.depth(), row.code(),
                row.title(), row.score(), row.disposition(), row.chapterNumber(), row.bookmark(), assignments.get(row.code()), row.finding()))
                .toList(), warnings, candidateReview);
    }

    public Map<String, Assignment> responsibilitiesByCode() {
        var assignments = new LinkedHashMap<String, Assignment>();
        for (var row : rows) if (row.responsibility() != null) assignments.put(row.code(), row.responsibility());
        return assignments;
    }

    public static String bookmark(DecisionChapter chapter) {
        String code = chapter.parentCode().replaceAll("[^A-Za-z0-9_]", "_");
        // Chapter numbers are unique; truncation cannot collide even for non-Latin codes.
        return "decision_chapter_"
                + chapter.number()
                + "_"
                + code.substring(0, Math.min(12, code.length()));
    }

    /** Compatibility factory; new producers can supply the frozen rows directly. */
    public static DecisionTreeOverview from(List<DecisionChapter> chapters) {
        return com.taxonomy.reporting.api.decision.DecisionReportScope.legacy(chapters).decisionTree();
    }
}

package com.taxonomy.portfolio.reformulation;

import com.taxonomy.dto.AnalysisClarification;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.dto.RequirementDecisionSection;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Human questions recorded by a completed analysis. Interrupted provider work is not a domain question. */
record SnapshotClarifications(List<DecisionQuestion> questions, List<Section> sections) {
    private static final DecisionQuestion.AnswerSchema TEXT =
            new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null);

    static SnapshotClarifications from(AnalysisResult analysis, String snapshot, PortfolioJsonCodec json) {
        return catalogueQuestions(analysis, snapshot, AnalysisClarification.from(analysis), json);
    }

    private static SnapshotClarifications catalogueQuestions(AnalysisResult analysis, String snapshot,
            List<AnalysisClarification> recorded, PortfolioJsonCodec json) {
        var questions = new LinkedHashMap<String, DecisionQuestion>();
        for (var question : recorded) {
            // Preserve the historical evidence bytes used in the stable IDs of claim-specific questions.
            String context = question.assessment() == null ? question.context() : json.write(question.assessment());
            add(questions, snapshot, question.kind(), question.nodes(), question.wording(), context, question.contribution(), json);
        }
        var byNode = new LinkedHashMap<String, List<String>>();
        questions.values().forEach(question -> question.discoveries().getFirst().nodeIds().forEach(node ->
                byNode.computeIfAbsent(node, unused -> new ArrayList<>()).add(question.id())));
        var roots = new LinkedHashMap<String, String>();
        if (!byNode.isEmpty() && analysis.getTree() != null)
            analysis.getTree().forEach(root -> collectRoots(root, root.getCode(), roots));
        var sections = byNode.entrySet().stream().map(entry -> new Section(entry.getKey(),
                roots.getOrDefault(entry.getKey(), ""), entry.getKey(), "", List.of(), List.of(), entry.getValue())).toList();
        return new SnapshotClarifications(List.copyOf(questions.values()), sections);
    }

    private static final Pattern PASSAGE_QUESTION = Pattern.compile(
            "Passage ([1-9][0-9]{0,8}): (.+)", Pattern.DOTALL);

    static SnapshotClarifications forArchitecture(AnalysisResult analysis, String original, String snapshot, PortfolioJsonCodec json) {
        var catalogue = catalogueQuestions(analysis, snapshot, AnalysisClarification.forArchitecture(analysis), json);
        var design = analysis == null ? null : analysis.getFunctionalDesign();
        if (design == null || !design.matches(original)) return catalogue;
        var language = analysis.getAnalysisLanguage() == AnalysisLanguage.GERMAN
                ? Locale.GERMAN : Locale.ENGLISH;
        var passages = FunctionalDesign.passages(original, language);
        var questions = new ArrayList<>(catalogue.questions());
        var sections = new ArrayList<>(catalogue.sections());
        var prompts = new java.util.LinkedHashSet<>(design.gaps());
        for (var review : design.reviewQuestions()) {
            int index = passages.indexOf(review.source());
            if (index >= 0) prompts.add("Passage " + (index + 1) + ": " + review.question());
        }
        for (String gap : prompts) {
            var match = PASSAGE_QUESTION.matcher(gap);
            if (!match.matches()) continue;
            int index = Integer.parseInt(match.group(1)) - 1;
            if (index >= passages.size() || match.group(2).isBlank() || match.group(2).length() > 800) continue;
            var span = passages.get(index);
            var id = "design-question-" + StableIdentityHash.sha256(json.write(List.of(snapshot, span, gap)));
            var discovery = new DecisionQuestion.Discovery(snapshot, gap, "", List.of(span), List.of(), List.of());
            questions.add(new DecisionQuestion(id, new DecisionQuestion.Key(id, "FUNCTIONAL_DESIGN", id), gap,
                    List.of(discovery), List.of(), TEXT, List.of(), List.of(), "", DecisionQuestion.State.OPEN));
            sections.add(new Section(id, "", "Passage " + (index + 1), span.exactText(), List.of(), List.of(), List.of(id)));
        }
        return new SnapshotClarifications(List.copyOf(questions), List.copyOf(sections));
    }

    SnapshotClarifications withSourceQuestions(String original, String snapshot, PortfolioJsonCodec json) {
        var authored = RequirementDecisionSection.questions(original);
        if (authored.isEmpty()) return this;
        var combined = new ArrayList<>(questions);
        var combinedSections = new ArrayList<>(sections);
        for (var entry : authored) {
            // A source decision has no inferred catalogue owner. Refine the exact passage in its own section.
            String id = "source-question-" + StableIdentityHash.sha256(json.write(List.of(
                    entry.heading(), entry.question(), entry.paragraph())));
            var discovery = new DecisionQuestion.Discovery(snapshot, entry.heading(), "",
                    entry.paragraph().equals(entry.question()) ? List.of(entry.question()) : List.of(entry.paragraph(), entry.question()),
                    List.of(), List.of());
            combined.add(new DecisionQuestion(id, new DecisionQuestion.Key(id, "SOURCE_DECISION", id), entry.question().exactText(),
                    List.of(discovery), List.of(), TEXT, List.of(), List.of(), "", DecisionQuestion.State.OPEN));
            combinedSections.add(new Section(id, "", entry.heading(), entry.paragraph().exactText(), List.of(), List.of(), List.of(id)));
        }
        return new SnapshotClarifications(List.copyOf(combined), List.copyOf(combinedSections));
    }

    private static void collectRoots(TaxonomyNodeDto node, String root, Map<String, String> roots) {
        roots.put(node.getCode(), root);
        if (node.getChildren() != null) node.getChildren().forEach(child -> collectRoots(child, root, roots));
    }

    private static void add(Map<String, DecisionQuestion> questions, String snapshot, String kind, List<String> nodes,
                            String wording, String context, String contribution, PortfolioJsonCodec json) {
        if (wording == null || wording.isBlank()) return;
        String recorded = wording.strip();
        String id = "analysis-" + StableIdentityHash.sha256(json.write(List.of(snapshot, kind, nodes, recorded,
                Objects.toString(context, ""), contribution)));
        var discovery = new DecisionQuestion.Discovery(snapshot, Objects.toString(context, ""), "", List.of(), nodes, List.of());
        questions.putIfAbsent(id, new DecisionQuestion(id, new DecisionQuestion.Key(nodes.getFirst(), kind + "-" + id, nodes.getFirst()),
                recorded, List.of(discovery), List.of(), TEXT, List.of(), List.of(), "", DecisionQuestion.State.OPEN));
    }
}

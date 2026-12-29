package com.taxonomy.portfolio.reformulation;

import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Result;
import com.taxonomy.dto.RelationSearchModel.Unfinished;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.Section;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class SnapshotClarificationsTest {
    @Test void importsRecordedRequirementAssessmentQuestionsWithoutTurningSupportedClaimsIntoQuestions() {
        var result = new AnalysisResult();
        var unresolved = new com.taxonomy.dto.RequirementNodeAssessment("Existing backup jobs.",
                List.of(com.taxonomy.dto.RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(com.taxonomy.dto.RequirementNodeAssessment.RequirementKind.ORGANIZATIONAL),
                com.taxonomy.dto.RequirementNodeAssessment.ContributionType.SUPPORTS,
                com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus.UNRESOLVED,
                com.taxonomy.dto.RequirementNodeAssessment.EvidenceBasis.INFERRED,
                com.taxonomy.dto.RequirementNodeAssessment.Necessity.CONTEXT,
                com.taxonomy.dto.RequirementNodeAssessment.Scope.EXISTING_ENVIRONMENT,
                "After agreement", "The current owner is not specified.", "Who owns recovery?");
        var supported = new com.taxonomy.dto.RequirementNodeAssessment("Existing backup jobs.",
                unresolved.subjectKinds(),unresolved.requirementKinds(),unresolved.contributionType(),
                com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus.SUPPORTED,unresolved.evidenceBasis(),
                unresolved.necessity(),unresolved.scope(),"", "Backup jobs are recorded context.", "");
        result.setNodeAssessments(Map.of("BP-1503", List.of(unresolved,supported)));
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var actual = SnapshotClarifications.from(result,"snapshot",json);
        assertThat(actual.questions()).extracting(DecisionQuestion::wording).containsExactly("Who owns recovery?");
        assertThat(actual.questions().getFirst().discoveries().getFirst().nodeIds()).containsExactly("BP-1503");
        assertThat(actual.questions().getFirst().discoveries().getFirst().context()).contains("Existing backup jobs.", "After agreement");
        assertThat(actual).isEqualTo(SnapshotClarifications.from(result,"snapshot",json));
    }

    @Test void retainsLegacyRootAndRelationQuestionsWithTheirScopeAndExcludesInterruptedWork() {
        var result = new AnalysisResult();
        result.setAnalysisCoverage(new AnalysisCoverage(Map.of(
                "BP", unknown("CLARIFICATION:No owner was specified. Who approves?"),
                "AP", unknown("FAILED:Connection interrupted")), 0, 2, 2));
        var work = new Unfinished("BP-5", "USES", Direction.OUTGOING, List.of("IP-7"),
                "UNRESOLVED", "Which document?", "claim-a", "IP");
        var otherClaim = new Unfinished("BP-5", "USES", Direction.OUTGOING, List.of("IP-7"),
                "UNRESOLVED", "Which document?", "claim-b", "IP");
        var timeout = new Unfinished("CP", "USES", Direction.INCOMING, List.of("AP"),
                "CALL_BUDGET", "Budget exhausted", null, null);
        var view = new RequirementArchitectureView();
        view.setRelationSearchReport(new RelationSearchReport(1, "test", "test", List.of(),
                new Result(List.of(), List.of(work, work, otherClaim, timeout), List.of(), 1, 1, 1),
                1, 5, 1, List.of(), ""));
        result.setArchitectureView(view);
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var first = SnapshotClarifications.from(result, "snapshot-a", json);
        assertThat(first.questions()).extracting(DecisionQuestion::wording).containsExactly(
                "No owner was specified. Who approves?", "Which document?", "Which document?");
        assertThat(first.sections()).extracting(Section::id).containsExactly("BP", "BP-5", "IP-7");
        assertThat(first.sections().getLast().questionIds()).hasSize(2).doesNotHaveDuplicates();
        assertThat(SnapshotClarifications.from(result, "snapshot-a", json)).isEqualTo(first);
        assertThat(SnapshotClarifications.from(result, "snapshot-b", json).questions()).extracting(DecisionQuestion::id)
                .doesNotContainAnyElementsOf(first.questions().stream().map(DecisionQuestion::id).toList());
    }

    @Test void importsOnlyExplicitAuthoredDecisionsWithExactSourceSpansAndNoInventedCatalogueNode() {
        String question = "Welche der vorgesehenen Rollen darf diese Protokolle einsehen?";
        String context = "Die Leseberechtigung für die Protokolle zu Veröffentlichung, Änderungen und Zugriffen ist noch offen. ";
        String original = "Introduction?\n\n```md\n## Open decisions\nFake heading?\n```\n\n## Offene Entscheidung\n\n"
                + context + question + "\n\n> Zitat?\n\n```\nBeispiel?\n```\n\n[ANSWERED] Already answered?\n\n[Beantwortet] Erledigt?\n\n[Offen] Noch offen?\n\n"
                + "## Open decisions\n\n- Who reviews?\n- Who approves?\n\n## Details\n\nUnrelated?";
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var result = SnapshotClarifications.from(null, "a3", json).withSourceQuestions(original, "a3", json);
        assertThat(result.questions()).extracting(DecisionQuestion::wording).containsExactly(question, "Who reviews?", "Who approves?");
        var discovery = result.questions().getFirst().discoveries().getFirst();
        assertThat(discovery.nodeIds()).isEmpty();
        assertThat(discovery.edgeIds()).isEmpty();
        assertThat(discovery.sourceSpans()).allMatch(span -> span.matches(original));
        assertThat(discovery.sourceSpans()).extracting(com.taxonomy.reformulation.Statement.SourceSpan::exactText)
                .containsExactly(context + question, question);
        assertThat(result.sections()).hasSize(3).allMatch(section -> section.taxonomyCode().isEmpty());
    }

    @Test void keepsCatalogueRefinementInRelationEvidenceInsteadOfTheAuthorQuestionnaire() {
        var result = new AnalysisResult();
        var refinement = new Unfinished("BP-5", "USES", Direction.OUTGOING, List.of("IP"),
                "ENDPOINT_REFINEMENT", "Which catalogue counterpart performs this function?", "claim-a", "IP");
        var bindingInterface = new Unfinished("BP-5", "USES", Direction.OUTGOING, List.of("IP-7"),
                "UNRESOLVED", "Which existing interchange format must be used?", "claim-b", "IP",
                QuestionOwner.REQUIREMENT_AUTHOR);
        var designRelationship = new Unfinished("BP-5", "USES", Direction.OUTGOING, List.of("IP-8"),
                "UNRESOLVED", "Which component will call the formatter?", "claim-c", "IP", QuestionOwner.ARCHITECTURE);
        var architectureSource = new SourceAssessment(new Node("CR-1", "CR", "Service", "", false),
                List.of(), "A deployment choice.", "Which component should package the service?", QuestionOwner.ARCHITECTURE);
        var report = new RelationSearchReport(1, "test", "test", List.of(architectureSource),
                new Result(List.of(), List.of(refinement, bindingInterface, designRelationship), List.of(), 1, 1, 1),
                1, 5, 1, List.of(), "");
        result.setRelationSearchReport(report);
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        assertThat(SnapshotClarifications.from(result, "snapshot", json).questions())
                .extracting(DecisionQuestion::wording).containsExactly(bindingInterface.question());
        assertThat(result.getRelationSearchReport().result().unfinished())
                .containsExactly(refinement, bindingInterface, designRelationship);
        assertThat(result.getRelationSearchReport().sources()).containsExactly(architectureSource);
    }

    @Test void preservesRecordedOwnersThroughJsonAndOnlyOffersTheAuthorQuestion() {
        var mapper = JsonMapper.builder().build();
        String fixture = """
                {
                  "analysisCoverage":{"nodes":{
                    "CR":{"state":"UNKNOWN","descendants":"UNASSESSED",
                      "reason":"CLARIFICATION:Which platform performs the function?","questionOwner":"ARCHITECTURE"},
                    "IP":{"state":"UNKNOWN","descendants":"UNASSESSED",
                      "reason":"CLARIFICATION:Which existing interchange format is mandatory?","questionOwner":"REQUIREMENT_AUTHOR"},
                    "BP":{"state":"UNKNOWN","descendants":"UNASSESSED",
                      "reason":"CLARIFICATION:Which historical form was meant?"}},
                    "assessedNodes":0,"unknownNodes":3,"failedOrBlockedNodes":3}
                }
                """;
        var original = mapper.readValue(fixture, AnalysisResult.class);
        var copy = mapper.readValue(mapper.writeValueAsString(original), AnalysisResult.class);
        var json = new PortfolioJsonCodec(mapper);
        assertThat(SnapshotClarifications.from(copy, "snapshot", json).questions())
                .extracting(DecisionQuestion::wording)
                .containsExactlyInAnyOrder("Which existing interchange format is mandatory?", "Which historical form was meant?");
        assertThat(copy.getAnalysisCoverage().nodes()).isEqualTo(original.getAnalysisCoverage().nodes());
        assertThat(copy.getAnalysisCoverage().nodes().get("CR").reason())
                .isEqualTo("CLARIFICATION:Which platform performs the function?");
    }

    @Test void architectureReviewBindsSavedPassageAndKeepsProviderFailuresAndAuthorQuestionsSeparate() {
        String source = "Der Dienst empfängt den Auftrag.\nDie Prüfung benötigt eine Freigabe.";
        var result = new AnalysisResult();
        result.setAnalysisLanguage(com.taxonomy.dto.AnalysisLanguage.GERMAN);
        result.setFunctionalDesign(new com.taxonomy.dto.FunctionalDesign(
                com.taxonomy.identity.StableIdentityHash.sha256(source), com.taxonomy.dto.FunctionalDesign.Status.PARTIAL,
                List.of(), List.of(), List.of("Passage 2: Welche Freigabe wird benötigt?", "Passage 2: Welche Freigabe wird benötigt?",
                "Passage 91: Ungültig?", "Passage 1:  ", "Passage 1: " + "x".repeat(801),
                "Fachliche Auswertung offen für Passage 1–2"), List.of()));
        var designSource = new SourceAssessment(new Node("CR-1", "CR", "Service", "", false), List.of(),
                "Scope", "Welcher Dienst verarbeitet den Auftrag?", QuestionOwner.ARCHITECTURE);
        var authorSource = new SourceAssessment(new Node("BP-2", "BP", "Process", "", false), List.of(),
                "Scope", "Welche externe Pflicht gilt?", QuestionOwner.REQUIREMENT_AUTHOR);
        result.setRelationSearchReport(new RelationSearchReport(1, "test", "test", List.of(designSource, authorSource),
                new Result(List.of(), List.of(), List.of(), 0, 0, 0), 0, 5, 0, List.of(), ""));
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var review = SnapshotClarifications.forArchitecture(result, source, "saved", json);
        assertThat(review.questions()).extracting(DecisionQuestion::wording)
                .containsExactly(designSource.question(), "Passage 2: Welche Freigabe wird benötigt?");
        assertThat(review.questions().getFirst().discoveries().getFirst().nodeIds()).containsExactly("CR-1");
        var passage = review.questions().getLast().discoveries().getFirst();
        assertThat(passage.nodeIds()).isEmpty();
        assertThat(passage.sourceSpans().getFirst().exactText()).isEqualTo("Die Prüfung benötigt eine Freigabe.");
        assertThat(passage.sourceSpans().getFirst().matches(source)).isTrue();
        assertThat(review).isEqualTo(SnapshotClarifications.forArchitecture(result, source, "saved", json));
        assertThat(SnapshotClarifications.forArchitecture(result, "Andere Quelle", "saved", json).questions())
                .extracting(DecisionQuestion::wording).containsExactly(designSource.question());
        assertThat(SnapshotClarifications.from(result, "saved", json).questions())
                .extracting(DecisionQuestion::wording).containsExactly(authorSource.question());
    }

    private static AnalysisCoverage.NodeAssessment unknown(String reason) {
        return new AnalysisCoverage.NodeAssessment(AnalysisCoverage.State.UNKNOWN, null, null,
                AnalysisCoverage.Descendants.UNASSESSED, reason);
    }

    @Test void localReviewQuestionsBindToTheExactOccurrenceWithoutAProviderReply() {
        String source = "Read the report.\nRead the report.";
        var passages = com.taxonomy.dto.FunctionalDesign.passages(source, java.util.Locale.ENGLISH);
        var result = new AnalysisResult();
        var question = new com.taxonomy.dto.FunctionalDesign.Clarification(passages.getLast(), "Who checks the revision?");
        result.setFunctionalDesign(new com.taxonomy.dto.FunctionalDesign(
                com.taxonomy.identity.StableIdentityHash.sha256(source), com.taxonomy.dto.FunctionalDesign.Status.PARTIAL,
                List.of(), List.of(), List.of(), passages, List.of(), List.of(question)));
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var review = SnapshotClarifications.forArchitecture(result, source, "saved", json);
        assertThat(review.questions()).singleElement().satisfies(item -> {
            assertThat(item.wording()).contains(question.question());
            assertThat(item.discoveries().getFirst().sourceSpans()).containsExactly(passages.getLast());
            assertThat(item.discoveries().getFirst().nodeIds()).isEmpty();
        });
        assertThat(SnapshotClarifications.forArchitecture(result, source + " X", "saved", json).questions()).isEmpty();
    }
}

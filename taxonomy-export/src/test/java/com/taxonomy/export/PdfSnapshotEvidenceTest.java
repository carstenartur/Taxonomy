package com.taxonomy.export;

import com.taxonomy.diagram.DiagramRelationMetadata;
import com.taxonomy.diagram.DiagramSceneEdge;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PdfSnapshotEvidenceTest {
    private static final Node A = new Node("BP-1", "BP", "Prozess", "", false);
    private static final Node B = new Node("IP-2", "IP", "Bericht", "", false);
    private static final String QUOTE = "Im Original stehen „Quelle | Ziel“ und Condition: X.";
    private static final Contribution C = new Contribution(A, "Das Gremium begründet seine Empfehlung.", QUOTE, "");

    @Test
    void readerUsesEachTypedContributionAndPreservesFieldLikeWordsInTheSource() {
        var items = List.of(new GeneratedDiagnosticText.ContributionText("Beitrag A", "Passage | Original: A", "Phase 1"),
                new GeneratedDiagnosticText.ContributionText("Beitrag B", "Condition: B", "Phase 2"));
        var source = "Passage | Original: A / Condition: B";
        for (String heading : List.of(com.taxonomy.dto.RequirementElementView.CONDITIONAL_HEADING,
                "Requirement-scoped contribution proposals: ")) {
            String generated = heading + "Condition: Phase 1 | Beitrag A | Original: Passage | Original: A"
                    + " | Condition: Phase 2 | Beitrag B | Original: Condition: B";
            String raw = "Autorentext: Condition: beibehalten.\n\n" + generated;
            var german = GeneratedDiagnosticText.nodeReason(raw, source, items, true);
            assertThat(german).contains("Autorentext: Condition: beibehalten.", "Beitrag A · Bedingung: Phase 1 · Quelltext [0, 21)",
                    "Beitrag B · Bedingung: Phase 2 · Quelltext [24, 36)")
                    .doesNotContain("Condition: Phase", "Original: Passage");
            assertThat(GeneratedDiagnosticText.nodeReason(raw, source, items, false))
                    .contains("Beitrag A · Condition: Phase 1 · Source text [0, 21)", "Beitrag B · Condition: Phase 2");
        }
    }

    @Test void rendersTypedContributionsWithoutAlteringVerbatimQuotesOrAuthoredNotes() {
        String raw = RequirementElementView.projectedContributionSummary(List.of(C), false);
        var result = PdfSnapshotEvidence.node(raw, List.of(C), DiagramLanguage.GERMAN);
        assertThat(result).containsExactly(new PdfSnapshotEvidence.Item("Beitrag zur Anforderung", C.text(), false),
                new PdfSnapshotEvidence.Item("Beleg im Anforderungstext", QUOTE, true));
        assertThat(PdfSnapshotEvidence.node("Hinweis der Fachstelle.\n\n" + raw, List.of(C), DiagramLanguage.GERMAN))
                .extracting(PdfSnapshotEvidence.Item::text).containsExactly("Hinweis der Fachstelle.", C.text(), QUOTE);
        String authored = "Ein Fachprüfer schreibt: " + raw;
        assertThat(PdfSnapshotEvidence.node(authored, List.of(C), DiagramLanguage.GERMAN))
                .extracting(PdfSnapshotEvidence.Item::text).containsExactly(authored);
    }

    @Test void rendersTentativeComponentsWithExactConditionAndSource() {
        var conditional = new Contribution(A, "Separate service", QUOTE, "while the provider is offline");
        var retained = List.of(conditional);
        String description = com.taxonomy.dto.RequirementElementView.projectedContributionSummary(retained, true);
        assertThat(PdfSnapshotEvidence.node(description, retained, DiagramLanguage.GERMAN))
                .contains(new PdfSnapshotEvidence.Item("Bedingung", conditional.condition(), false),
                        new PdfSnapshotEvidence.Item("Beitrag zur Anforderung", conditional.text(), false),
                        new PdfSnapshotEvidence.Item("Beleg im Anforderungstext", conditional.quote(), true))
                .anySatisfy(item -> assertThat(item.text()).startsWith("Bedingter Vorschlag"));
    }

    @Test void incomingOpenQuestionKeepsTheConsumerAndProviderInOrderWithoutBecomingAClaim() {
        var original = "Record the dependencies.";
        var witness = new com.taxonomy.dto.RequirementEvidenceRegister.Witness(
                com.taxonomy.dto.RequirementEvidenceRegister.Kind.OPEN_RELATION, "provider", List.of("consumer"),
                "DEPENDS_ON", Direction.INCOMING, "", new com.taxonomy.dto.RequirementEvidenceRegister.Location(
                    com.taxonomy.dto.RequirementEvidenceRegister.Attribution.NO_QUOTE, null, null, null),
                com.taxonomy.dto.RequirementEvidenceRegister.State.UNRESOLVED, null, null, "", "Unresolved",
                "Does the consumer require the provider?", null, List.of());
        var base = com.taxonomy.dto.RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        var register = new com.taxonomy.dto.RequirementEvidenceRegister(base.version(), base.sourceSha256(), base.passages(),
                List.of(witness), "", base.duties());
        assertThat(PdfSnapshotEvidence.duties(register, original, DiagramLanguage.ENGLISH))
                .anySatisfy(item -> {
                    assertThat(item.label()).isEqualTo("Open relationship question");
                    assertThat(item.text()).startsWith("consumer → provider").endsWith(witness.question());
                });
    }

    @Test void distinguishesAnUnreviewedAwardClauseFromAnOpenDesignDuty() {
        String obligation = "Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.";
        String original = obligation + "\n";
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        assertThat(register.passages()).hasSize(2);
        assertThat(register.passages().getLast().span().exactText()).isEqualTo("\n");
        assertThat(register.getOverview().passages()).isEqualTo(2);
        assertThat(register.getTextPassageCoverage().passages()).isOne();
        assertThat(PdfSnapshotEvidence.duties(register, original, DiagramLanguage.GERMAN))
                .contains(new PdfSnapshotEvidence.Item("Zur Pflichtenerfassung vorgemerkte Textstelle", obligation, true),
                        new PdfSnapshotEvidence.Item("Auswertung des Ausgangstextes",
                                "Für den einzigen erfassten Textabschnitt liegt in dieser Sicht keine Auswertung vor.", false))
                .doesNotContain(new PdfSnapshotEvidence.Item("Im Entwurf offen", obligation, true));
        assertThat(PdfSnapshotEvidence.duties(register, original, DiagramLanguage.ENGLISH))
                .contains(new PdfSnapshotEvidence.Item("Passage flagged for duty identification", obligation, true))
                .doesNotContain(new PdfSnapshotEvidence.Item("Open in the design", obligation, true));
        assertThat(PdfSnapshotEvidence.duties(register, "Ein anderer Text.", DiagramLanguage.GERMAN)).isEmpty();
    }

    @Test void rendersBundledCatalogueEvidenceInTheReportLanguageAndKeepsRequirementQuotesVerbatim() {
        var hypothesis = new PreparedRelationGraph.Hypothesis("hyp", A.id(), "source", B.id(), "target", "PRODUCES",
                List.of(), List.of("Nur nach Freigabe."), "Der Prozess erstellt den Bericht.", "package", "revision",
                PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "policy",
                new PreparedRelationGraph.English("The process produces the report.", List.of("Only after approval.")),
                List.of(new PreparedRelationGraph.Publication("manual", "Handbook", "2025", "https://example.org/manual",
                        "a".repeat(64), "§ 2")));
        var evidence = new PreparedEvidence(hypothesis, List.of(new ConditionAssessment(0, Applicability.SATISFIED, QUOTE, "Review")));
        var decision = new Decision(B.id(), Outcome.VERIFIED, "Contribution", QUOTE, Necessity.REQUIRED, "", "", "Review", "")
                .withPreparedEvidence(List.of(evidence));
        var witness = new Edge(C, B, "PRODUCES", Direction.OUTGOING, decision);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null, null, null, null, null, List.of(witness));
        var edge = new DiagramSceneEdge("e1", A.id(), B.id(), "PRODUCES", 0, "impact", 0, 0, 10, 10, metadata);

        assertThat(PdfSnapshotEvidence.edge(edge, Map.of(), DiagramLanguage.ENGLISH)).contains(
                new PdfSnapshotEvidence.Item("Bundled catalogue hypothesis", "hyp · package", false),
                new PdfSnapshotEvidence.Item("External publication", "Handbook · 2025 · § 2 · https://example.org/manual", false),
                new PdfSnapshotEvidence.Item("Catalogue hypothesis rationale", hypothesis.english().rationale(), false),
                new PdfSnapshotEvidence.Item("Condition met", hypothesis.english().conditions().getFirst(), false),
                new PdfSnapshotEvidence.Item("Requirement excerpt", QUOTE, true));
        assertThat(PdfSnapshotEvidence.edge(edge, Map.of(), DiagramLanguage.GERMAN)).contains(
                new PdfSnapshotEvidence.Item("Mitgelieferte Kataloghypothese", "hyp · package", false),
                new PdfSnapshotEvidence.Item("Externe Publikation", "Handbook · 2025 · § 2 · https://example.org/manual", false),
                new PdfSnapshotEvidence.Item("Begründung der Kataloghypothese", hypothesis.rationale(), false),
                new PdfSnapshotEvidence.Item("Bedingung erfüllt", hypothesis.conditions().getFirst(), false),
                new PdfSnapshotEvidence.Item("Beleg im Anforderungstext", QUOTE, true));
    }

    @Test void printsDistinctInformationOnceAndKeepsBothEndpointRolesForAnIncomingReview() {
        var decision = new Decision(B.id(), Outcome.VERIFIED, "Der Bericht ist die Entscheidungsgrundlage.",
                QUOTE, Necessity.REQUIRED, "", "", "Erst die dokumentierte Entscheidung erteilt den Zuschlag.", "");
        var witness = new Edge(C, B, "CONSUMES", Direction.INCOMING, decision);
        String summary = RequirementRelationshipView.projectedEvidenceSummary(witness, false);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null,
                summary, summary, summary, null, List.of(witness));
        var edge = new DiagramSceneEdge("e1", B.id(), A.id(), "CONSUMES", 0, "impact", 0, 0, 10, 10, metadata);
        var result = PdfSnapshotEvidence.edge(edge, Map.of("presenceReason", summary, "decisionComment", "Kommentar im Original."), DiagramLanguage.GERMAN);
        assertThat(result).extracting(PdfSnapshotEvidence.Item::text).doesNotContain(summary, "")
                .containsOnlyOnce(QUOTE, decision.rationale(), decision.contribution(), C.text(), "Kommentar im Original.");
        assertThat(result).contains(new PdfSnapshotEvidence.Item("Beitrag von BP-1", C.text(), false),
                new PdfSnapshotEvidence.Item("Beitrag von IP-2", decision.contribution(), false));
        assertThat(PdfSnapshotEvidence.relation("CONSUMES", DiagramLanguage.GERMAN)).isEqualTo("nutzt als Eingabe");
        assertThat(PdfSnapshotEvidence.type("Information Products", DiagramLanguage.GERMAN)).isEqualTo("Informationsprodukte");
    }
}

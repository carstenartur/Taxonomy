package com.taxonomy.export;

import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramRelationMetadata;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.model.SeedType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;

class DiagramPresentationTest {
    private static final String ORIGINAL = "Original wording, including ä and →. ".repeat(80)
            + "\nCOMPLETE-REASON-END";

    @Test
    void recordedOriginsHaveExplicitEnglishAndGermanLabels() {
        var labels = Map.of(
                RelationOrigin.TAXONOMY_SEED, List.of("Catalogue seed", "Katalogbeziehung"),
                RelationOrigin.PROPAGATED_TRACE, List.of("Propagated trace", "Fortgeführte Herleitung"),
                RelationOrigin.IMPACT_DERIVED, List.of("Derived impact", "Abgeleitete Auswirkung"),
                RelationOrigin.FRAGMENT_PROPOSAL, List.of("Fragment proposal", "Bausteinvorschlag"),
                RelationOrigin.LLM_SUPPORTED, List.of("AI-proposed", "KI-Vorschlag"),
                RelationOrigin.SUGGESTED_CANDIDATE, List.of("AI-proposed", "KI-Vorschlag"));
        labels.forEach((origin, expected) -> {
            var metadata = metadata(origin, null, List.of());
            assertEquals(expected.get(0), DiagramPresentation.relationshipStatus(metadata));
            assertEquals(expected.get(0), DiagramPresentation.relationshipStatus(metadata, false));
            assertEquals(expected.get(1), DiagramPresentation.relationshipStatus(metadata, true));
        });
    }

    @Test
    void supplementaryCodeReasonCannotReplaceTheFrozenFragmentRationale() {
        var proposal = new com.taxonomy.diagram.DiagramNode.FragmentProposal("Original quote", "Check storage");
        String merged = DiagramPresentation.nodeReason("Separate assessment", proposal);
        assertThat(merged).contains("Separate assessment", "Check storage", "Original quote");
        assertThat(DiagramPresentation.nodeReason(merged, proposal)).isEqualTo(merged);
        assertThat(DiagramPresentation.nodeReason("Original quote", proposal))
                .isEqualTo("Original quote\n\nCheck storage");
    }

    @Test
    void localFragmentsSurviveSelectionWithoutInventingScoresOrAiEvidence() {
        var view = new RequirementArchitectureView();
        for (String code : List.of("UA-1001", "CR-1002")) {
            var node = new RequirementElementView();
            node.setNodeCode(code);
            node.setTaxonomySheet(code.substring(0, 2));
            node.setTitle("Service");
            node.setOrigin(NodeOrigin.FRAGMENT_PROPOSAL);
            node.setPresenceReason("Local role match");
            view.getIncludedElements().add(node);
        }
        var relation = new RequirementRelationshipView();
        relation.setSourceCode("UA-1001");
        relation.setTargetCode("CR-1002");
        relation.setRelationType("REQUIRES");
        relation.setOrigin(RelationOrigin.FRAGMENT_PROPOSAL);
        var hypothesis = new PreparedRelationGraph.Hypothesis("H-42", "UA-1001", "application-id", "CR-1002",
                "storage-id", "REQUIRES", List.of(), List.of("condition"), "rationale", "preparation",
                "revision", PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "policy");
        var proposal = new FragmentProposal("mail", "6", "app", new SourceSpan(0, 5, "email"),
                "storage", new SourceSpan(6, 13, "archive"), hypothesis);
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(() ->
                new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, .75, null, null, null, null,
                        List.of(), true, proposal));
        relation.setFragmentProposal(proposal);
        relation.setIncludedBecause("Local match");
        relation.setDerivationReason("Dependency rule");
        relation.setPresenceReason("Pending review");
        view.setIncludedRelationships(List.of(relation));

        var graph = new DiagramProjectionService().project(view, "Review", true);
        assertThat(graph.nodes()).hasSize(2).allSatisfy(node -> {
            assertThat(node.label()).isEqualTo("Bausteinvorschlag · Service");
            assertThat(DiagramPresentation.nodeLabel(node, false)).isEqualTo("Fragment proposal · Service");
            assertThat(DiagramPresentation.nodeReason(null, node.fragmentProposal())).isEqualTo("Local role match");
            assertThat(node.relevanceRecorded() || node.anchor() || node.selectedForImpact()).isFalse();
        });
        var edge = new LayeredDiagramLayoutService().layout(graph).edges().getFirst();
        assertThat(edge.relevanceRecorded()).isFalse();
        assertThat(edge.metadata().proposed()).isTrue();
        assertThat(edge.metadata().aiProposed()).isFalse();
        assertThat(edge.metadata().fragmentProposal()).isEqualTo(proposal);
        assertThat(edge.metadata().requirementEvidence()).isEmpty();
        assertThat(DiagramPresentation.relationshipDetails(edge.metadata(), true))
                .contains("Quellrolle app: email", "Zielrolle storage: archive", "Unbestätigte Hypothese: H-42");
        assertThat(DiagramPresentation.relationshipReportDetails(edge.metadata(), Map.of(), false))
                .contains("Source role app: email", "Target role storage: archive", "Unconfirmed hypothesis: H-42");
        var connector = new VisioDiagramService().convert(graph).getPages().getFirst().getConnects().getFirst();
        assertThat(connector.getProperties().get("taxonomy.reason").value()).contains("email", "archive", "H-42");
        assertThat(PdfSnapshotEvidence.edge(edge, Map.of(), DiagramLanguage.GERMAN))
                .extracting(PdfSnapshotEvidence.Item::text).containsExactly("Vorschlag aus einem Architekturbaustein",
                        "mail @ 6", "email", "archive", "H-42", "Local match", "Dependency rule", "Pending review");
        assertThat(new MermaidExportService().export(graph, MermaidLabels.german()))
                .contains("-.->", "· Bausteinvorschlag").doesNotContain("KI-Vorschlag");
        assertThat(new StructurizrExportService().export(graph))
                .contains("Taxonomy.proposed", "Fragment proposal", "FRAGMENT_PROPOSAL", "Local role match", "Dependency rule")
                .contains("taxonomy.provenance.fragmentProposal", "email", "archive", "H-42")
                .doesNotContain("AI-proposed", "taxonomy.provenance.confidence", "taxonomy.relevance");
        var xml = new ArchiMateXmlExporter().export(new ArchiMateDiagramService().convert(graph));
        var reader = new ArchiMateExchangeReader();
        assertThat(reader.toDiagram(reader.read(xml))).isEqualTo(graph);
        assertThat(new com.taxonomy.exchange.ArchiMateExchangeCodec().read(xml, "source", true)
                .relations().getFirst().extensions()).containsEntry("taxonomy:status", "proposed");
    }

    @Test
    void absentMetadataAndUnknownOriginRemainExplicitlyUnrecorded() {
        var unknown = metadata(null, null, List.of());
        assertEquals("Origin unrecorded", DiagramPresentation.relationshipStatus(null));
        for (boolean german : List.of(false, true)) {
            String status = german ? "Herkunft nicht aufgezeichnet" : "Origin unrecorded";
            String origin = german ? "Herkunft: nicht aufgezeichnet" : "Origin: unrecorded";
            assertEquals(status, DiagramPresentation.relationshipStatus(null, german));
            assertEquals(status, DiagramPresentation.relationshipStatus(unknown, german));
            assertEquals(List.of("Status: " + status), DiagramPresentation.relationshipDetails(null, german));
            assertEquals(List.of("Status: " + status, origin), DiagramPresentation.relationshipDetails(unknown, german));
        }
        assertEquals(DiagramPresentation.relationshipDetails(unknown, false),
                DiagramPresentation.relationshipDetails(unknown));
    }

    @Test
    void proposedEvidenceOverridesEvenACatalogueOriginWithoutImplyingHumanApproval() {
        for (var origin : RelationOrigin.values()) {
            var scoped = metadata(origin, null, List.of(edge(Direction.OUTGOING, null)));
            var provisional = metadata(origin, "provisional (AI-suggested, not yet confirmed)", List.of());
            for (var metadata : List.of(scoped, provisional)) {
                assertEquals("AI-proposed", DiagramPresentation.relationshipStatus(metadata));
                assertEquals("KI-Vorschlag", DiagramPresentation.relationshipStatus(metadata, true));
            }
        }
    }

    @Test
    void fullRecordedDetailsLocalizeLabelsButPreserveEveryOriginalValue() {
        var decision = new Decision("target", Outcome.VERIFIED, "decision contribution", "decision quote",
                Necessity.ALTERNATIVE, "decision condition", "alternative group", ORIGINAL, "open question");
        var metadata = new DiagramRelationMetadata(42L, RelationOrigin.IMPACT_DERIVED, .75,
                ORIGINAL, "derivation", "presence", SeedType.SOURCE_DERIVED,
                List.of(edge(Direction.OUTGOING, decision)));
        var english = List.of(
                "Status: AI-proposed", "Relation ID: 42", "Origin: IMPACT_DERIVED", "Confidence: 0.75",
                "Seed type: SOURCE_DERIVED", "Included because: " + ORIGINAL,
                "Derivation reason: derivation", "Presence reason: presence",
                "Scoped evidence: source -> target | SUPPORTS | OUTGOING",
                "Contribution: scoped contribution", "Original quote: scoped quote",
                "Contribution condition: scoped condition",
                "Outcome: VERIFIED | Necessity: ALTERNATIVE",
                "Evidence contribution: decision contribution | Quote: decision quote",
                "Condition: decision condition | Alternative group: alternative group",
                "Rationale: " + ORIGINAL + " | Question: open question");
        var german = List.of(
                "Status: KI-Vorschlag", "Beziehungskennung: 42", "Herkunft: IMPACT_DERIVED", "Konfidenz: 0.75",
                "Ausgangstyp: SOURCE_DERIVED", "Aufgenommen weil: " + ORIGINAL,
                "Herleitungsbegründung: derivation", "Begründung der Aufnahme: presence",
                "Anforderungsbezogene Evidenz: source -> target | SUPPORTS | OUTGOING",
                "Beitrag: scoped contribution", "Originalzitat: scoped quote",
                "Bedingung des Beitrags: scoped condition",
                "Ergebnis: VERIFIED | Notwendigkeit: ALTERNATIVE",
                "Evidenzbeitrag: decision contribution | Zitat: decision quote",
                "Bedingung: decision condition | Alternativgruppe: alternative group",
                "Begründung: " + ORIGINAL + " | Frage: open question");
        assertEquals(english, DiagramPresentation.relationshipDetails(metadata));
        assertEquals(english, DiagramPresentation.relationshipDetails(metadata, false));
        assertEquals(german, DiagramPresentation.relationshipDetails(metadata, true));
        assertEquals(ORIGINAL, metadata.includedBecause());
        assertEquals(ORIGINAL, decision.rationale());
        assertThrows(UnsupportedOperationException.class,
                () -> DiagramPresentation.relationshipDetails(metadata, true).add("invented evidence"));
    }

    @Test
    void repeatedEvidenceRetainsEachAssessmentsDirectionRoleAndExactWording() {
        var decision = new Decision("target", Outcome.VERIFIED, "scoped contribution", "scoped quote",
                Necessity.OPTIONAL, "", "", "Different wording ", null);
        var metadata = metadata(null, null, List.of(edge(Direction.OUTGOING, decision), edge(Direction.INCOMING, null)));
        for (boolean german : List.of(false, true)) {
            var lines = DiagramPresentation.relationshipDetails(metadata, german);
            String evidence = german ? "Nachweis" : "Evidence";
            String quote = german ? "Originalzitat" : "Original quote";
            String decisionQuote = german ? "Zitat" : "Quote";
            assertEquals(1, lines.stream().filter(line -> line.contains("scoped quote")).count());
            org.assertj.core.api.Assertions.assertThat(lines).contains(
                    evidence + " 1: source -> target | SUPPORTS | OUTGOING"
                            + (german ? " | Ergebnis: VERIFIED | Notwendigkeit: OPTIONAL" : " | Outcome: VERIFIED | Necessity: OPTIONAL"),
                    evidence + " 2: target -> source | SUPPORTS | INCOMING",
                    "1 · " + quote + ", 1 · " + decisionQuote + ", 2 · " + quote + ": scoped quote",
                    "1 · " + (german ? "Begründung" : "Rationale") + ": Different wording ");
        }
    }

    @Test
    void reportUsesOriginalStructuredEvidenceInsteadOfItsRepeatedLegacyProjection() {
        var decision = new Decision("target", Outcome.VERIFIED, "target contribution", "scoped quote",
                Necessity.REQUIRED, "target condition", "", ORIGINAL, "");
        var edge = edge(Direction.OUTGOING, decision);
        String repeated = RequirementRelationshipView.projectedEvidenceSummary(edge, false);
        var metadata = new DiagramRelationMetadata(42L, RelationOrigin.LLM_SUPPORTED, null,
                repeated, repeated, repeated, null, List.of(edge));
        var lines = DiagramPresentation.relationshipReportDetails(metadata,
                Map.of("presenceReason", repeated, "decisionComment", "Distinct saved review comment."), true);

        assertThat(lines).contains("Herkunft: Durch KI gestützt",
                "Anforderungsbezogene Evidenz: source → target · SUPPORTS · Ausgehend · Ergebnis: Verifiziert · Notwendigkeit: Erforderlich",
                "Originalzitat, Zitat: scoped quote", "Begründung: " + ORIGINAL,
                "Gespeicherter Prüfkommentar: Distinct saved review comment.");
        assertThat(lines).noneMatch(line -> line.contains("Proposed, separately checked"));
        assertThat(lines.stream().filter(line -> line.contains("scoped quote"))).hasSize(1);
        assertThat(metadata.presenceReason()).isEqualTo(repeated);
    }

    @Test
    void reportGroupsExactlyEqualLegacyReasonsButDoesNotDiscardAnAmendedReason() {
        var decision = new Decision("target", Outcome.VERIFIED, "target contribution", "scoped quote",
                Necessity.REQUIRED, "target condition", "", "Recorded rationale", "");
        var edge = edge(Direction.INCOMING, decision);
        String repeated = RequirementRelationshipView.projectedEvidenceSummary(edge, false);
        String amended = repeated + " Earlier human annotation.";
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null,
                amended, repeated, amended, null, List.of(edge));
        var lines = DiagramPresentation.relationshipReportDetails(metadata, Map.of("presenceReason", amended), false);

        assertThat(lines).contains("Included because, Presence reason, Recorded selection reason: " + amended,
                "Scoped evidence: target -> source | SUPPORTS | INCOMING | Outcome: VERIFIED | Necessity: REQUIRED",
                "Rationale: Recorded rationale");
        assertThat(lines).noneMatch(line -> line.startsWith("Derivation reason:"));
        assertThat(lines.stream().filter(line -> line.contains(amended))).hasSize(1);
    }

    @Test
    void incomingScopedEvidenceWithoutADecisionKeepsItsDirectionAndDoesNotInventDecisionFields() {
        var metadata = metadata(null, null, List.of(edge(Direction.INCOMING, null)));
        assertEquals(List.of("Status: AI-proposed", "Origin: unrecorded",
                "Scoped evidence: target -> source | SUPPORTS | INCOMING",
                "Contribution: scoped contribution", "Original quote: scoped quote",
                "Contribution condition: scoped condition"), DiagramPresentation.relationshipDetails(metadata, false));
        assertEquals(List.of("Status: KI-Vorschlag", "Herkunft: nicht aufgezeichnet",
                "Anforderungsbezogene Evidenz: target -> source | SUPPORTS | INCOMING",
                "Beitrag: scoped contribution", "Originalzitat: scoped quote",
                "Bedingung des Beitrags: scoped condition"), DiagramPresentation.relationshipDetails(metadata, true));
    }

    @Test
    void supplementalReasonsRetainFullTextAndHaveIndependentLocalizedFieldLabels() {
        String review = "  Recorded review\n" + ORIGINAL + "  ";
        var fields = Map.of("presenceReason", ORIGINAL, "decisionComment", review, "other", "not evidence");
        for (boolean german : List.of(false, true)) {
            String presenceLabel = german ? "Gespeicherte Auswahlbegründung: " : "Recorded selection reason: ";
            String reviewLabel = german ? "Gespeicherter Prüfkommentar: " : "Recorded review comment: ";
            var expected = List.of(presenceLabel + ORIGINAL, reviewLabel + review);
            assertEquals(expected, DiagramPresentation.relationshipEvidenceDetails(fields, german));
            assertEquals(List.of(presenceLabel + ORIGINAL),
                    DiagramPresentation.relationshipEvidenceDetails(Map.of("presenceReason", ORIGINAL), german));
            assertEquals(List.of(reviewLabel + review),
                    DiagramPresentation.relationshipEvidenceDetails(Map.of("decisionComment", review), german));
            assertThrows(UnsupportedOperationException.class,
                    () -> DiagramPresentation.relationshipEvidenceDetails(fields, german).clear());
        }
        assertEquals(ORIGINAL, fields.get("presenceReason"));
        assertEquals(review, fields.get("decisionComment"));
    }

    @Test
    void absentAndBlankSupplementalFieldsDoNotCreateSpuriousEvidenceLines() {
        for (boolean german : List.of(false, true)) {
            assertEquals(List.of(), DiagramPresentation.relationshipEvidenceDetails(null, german));
            assertEquals(List.of(), DiagramPresentation.relationshipEvidenceDetails(Map.of(), german));
            assertEquals(List.of(), DiagramPresentation.relationshipEvidenceDetails(Map.of("other", "ignored"), german));
            var fields = new HashMap<String, String>();
            fields.put("presenceReason", null);
            fields.put("decisionComment", null);
            assertEquals(List.of(), DiagramPresentation.relationshipEvidenceDetails(fields, german));
            for (String blank : List.of("", " ", "\t\r\n")) {
                fields.put("presenceReason", blank);
                fields.put("decisionComment", blank);
                assertEquals(List.of(), DiagramPresentation.relationshipEvidenceDetails(fields, german));
                fields.put("presenceReason", ORIGINAL);
                assertEquals(List.of((german ? "Gespeicherte Auswahlbegründung: " : "Recorded selection reason: ") + ORIGINAL),
                        DiagramPresentation.relationshipEvidenceDetails(fields, german));
                fields.put("presenceReason", blank);
                fields.put("decisionComment", ORIGINAL);
                assertEquals(List.of((german ? "Gespeicherter Prüfkommentar: " : "Recorded review comment: ") + ORIGINAL),
                        DiagramPresentation.relationshipEvidenceDetails(fields, german));
            }
        }
    }

    private static DiagramRelationMetadata metadata(RelationOrigin origin, String includedBecause, List<Edge> evidence) {
        return new DiagramRelationMetadata(null, origin, null, includedBecause, null, null, null, evidence);
    }

    private static Edge edge(Direction direction, Decision decision) {
        var source = new Node("source", "CP", "Authored source", "Description", false);
        var target = new Node("target", "BP", "Authored target", "Description", false);
        return new Edge(new Contribution(source, "scoped contribution", "scoped quote", "scoped condition"),
                target, "SUPPORTS", direction, decision);
    }
}

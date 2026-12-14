package com.taxonomy.analysis.service;

import com.taxonomy.analysis.assessment.RequirementAssessmentContract;
import com.taxonomy.dto.*;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import static org.assertj.core.api.Assertions.*;

class RequirementDutyInventoryTest {
    private static final String DUTY = "The office must deliver the record.";
    private static final String ORIGINAL = DUTY + "\nA duplicate must not increase the stock.\nAntwortzeit höchstens 200 ms.";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void recordsUnmatchedNegativeAndQuantitativeCandidatesWithOriginalOccurrences() {
        String repeated = "🙂 " + ORIGINAL + "\r\nA duplicate must not increase the stock.";
        var register = RequirementEvidenceRegister.freeze(repeated, Map.of(), null, null);
        assertThat(register.duties()).hasSize(4).allMatch(d -> d.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE
                && d.span().matches(repeated) && d.state() == RequirementDuty.State.OPEN && d.witnessIndices().isEmpty());
        assertThat(register.duties()).extracting(RequirementDuty::kind).containsExactly(RequirementDuty.Kind.FUNCTION,
                RequirementDuty.Kind.PROHIBITION, RequirementDuty.Kind.QUALITY, RequirementDuty.Kind.PROHIBITION);
        assertThat(register.duties()).extracting(RequirementDuty::id).doesNotHaveDuplicates();
        assertThat(register.getExtractionStatus()).isEqualTo("PARTIAL");
        assertThat(JSON.readValue(JSON.writeValueAsString(register), RequirementEvidenceRegister.class)).isEqualTo(register);
        var historic = new RequirementEvidenceRegister(1, register.sourceSha256(), register.passages(), List.of(), "");
        assertThat(historic.duties()).isEmpty();
        assertThat(historic.getExtractionStatus()).isEqualTo("NOT_ASSESSED");
        String implicit = "Nach fehlgeschlagener Prüfung bleibt das Gerät gesperrt.";
        var retained = RequirementEvidenceRegister.freeze(implicit, Map.of(), null, null);
        assertThat(retained.duties()).singleElement().satisfies(d -> {
            assertThat(d.span().exactText()).isEqualTo(implicit);
            assertThat(d.origin()).isEqualTo(RequirementDuty.Origin.SOURCE_CANDIDATE);
            assertThat(d.kind()).isEqualTo(RequirementDuty.Kind.CONSTRAINT);
            assertThat(d.state()).isEqualTo(RequirementDuty.State.OPEN);
        });
    }

    @Test void keepsExplicitPrerequisitesSeparateFromNegationsAndOpenQuestions() {
        String run = "Die Abnahme setzt einen erfolgreich beobachteten Nutzerablauf nach der Unterbrechung voraus.";
        String target = "Eine positive Bewertung erfordert einen vorab vereinbarten Zielwert.";
        String conditional = "Approval does not require the backup unless the main source has expired.";
        String source = run + " Eine Vorschau allein genügt nicht.\n" + target + "\n" + conditional
                + "\nErfordert dies eine schriftliche Freigabe?";
        var register = RequirementEvidenceRegister.freeze(source, Map.of(), null, null);
        assertThat(register.duties()).extracting(d -> d.span().exactText())
                .containsExactly(run, "Eine Vorschau allein genügt nicht.", target, conditional);
        assertThat(register.duties()).allMatch(d -> d.state() == RequirementDuty.State.OPEN
                && d.span().matches(source) && d.witnessIndices().isEmpty());
        assertThat(register.select(Set.of()).duties()).isEqualTo(register.duties());
    }

    @Test void markedClarificationQuestionsStayInTheSourceWithoutCreatingFallbackDuties() {
        String roleQuestion = "[OPEN] Welche Rollen dürfen die kontrollierte erneute Bearbeitung eines fehlgeschlagenen Auftrags auslösen?";
        String deadlineQuestion = "[OPEN] Must the office deliver the record within one day?";
        String original = String.join("\n", roleQuestion, deadlineQuestion, DUTY);
        var register = RequirementEvidenceRegister.freeze(original, Map.of(), null, null);
        assertThat(register.passages()).anyMatch(p -> p.span().exactText().contains(roleQuestion));
        assertThat(register.passages()).anyMatch(p -> p.span().exactText().contains(deadlineQuestion));
        assertThat(register.duties()).extracting(d -> d.span().exactText()).containsExactly(DUTY);
        var assessed = run(original, deadlineQuestion, List.of());
        assertThat(assessed.duties()).anyMatch(d -> d.origin() == RequirementDuty.Origin.MODEL
                && d.span().exactText().equals(deadlineQuestion));
        assertThat(assessed.select(Set.of()).duties()).extracting(d -> d.span().exactText()).containsExactly(DUTY);
    }

    @Test void selectingAnArchivedRegisterKeepsItsOriginalThresholdInterpretation() {
        String source = "For shipments of more than 100 items the office must check the record.";
        var current = run(source, source, List.of());
        var archived = new RequirementEvidenceRegister(3, current.sourceSha256(), current.passages(),
                current.witnesses(), current.stopReason(), current.duties());
        var prior = JSON.readValue(JSON.writeValueAsBytes(archived), RequirementEvidenceRegister.class);
        prior.requireSource(source);
        assertThat(prior.select(Set.of()).duties()).extracting(RequirementDuty::kind)
                .containsExactly(RequirementDuty.Kind.QUALITY);
        assertThat(current.select(Set.of()).duties()).extracting(RequirementDuty::kind)
                .containsExactly(RequirementDuty.Kind.CONSTRAINT);
    }

    @Test void parsesSemanticDutyAndRejectsForeignQualifiersOrUnknownFields() {
        var claim = new HashMap<String, Object>();
        claim.put("kind", "FUNCTION");
        claim.put("quote", DUTY);
        claim.put("actor", "office");
        claim.put("object", "record");
        claim.put("condition", "");
        claim.put("requiredEvidence", "Show receipt of the same record");
        var row = new HashMap<String, Object>();
        row.put("requirementQuote", DUTY);
        row.put("subjectKinds", List.of("PROCESS"));
        row.put("requirementKinds", List.of("FUNCTIONAL"));
        row.put("contributionType", "SUPPORTS");
        row.put("evidenceStatus", "SUPPORTED");
        row.put("evidenceBasis", "EXPLICIT");
        row.put("necessity", "REQUIRED");
        row.put("scope", "DELIVERY");
        row.put("condition", "");
        row.put("rationale", "This step contributes to delivering the record");
        row.put("question", "");
        row.put("duty", claim);
        var data = Map.of("assessments", List.of(row));
        var a = RequirementAssessmentContract.decode(data, ORIGINAL);
        var register = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of("A", a), null, null);
        assertThat(register.duties()).hasSize(3);
        var duty = register.duties().getFirst();
        assertThat(duty.origin()).isEqualTo(RequirementDuty.Origin.MODEL);
        assertThat(duty.state()).isEqualTo(RequirementDuty.State.OPEN);
        assertThat(duty.witnessIndices()).containsExactly(0);
        register.requireSource(ORIGINAL);
        claim.put("requiredEvidence", "Check the separate archive at B");
        var b = RequirementAssessmentContract.decode(data, ORIGINAL);
        var both = RequirementEvidenceRegister.freeze(ORIGINAL, Map.of("A", a, "B", b), null, null);
        assertThat(both.duties()).hasSize(3);
        var selected = both.select(Set.of("B"));
        selected.requireSource(ORIGINAL);
        assertThat(selected.duties().getFirst().requiredEvidence()).isEqualTo("Check the separate archive at B");
        assertThat(JSON.writeValueAsString(selected)).doesNotContain("Show receipt of the same record");
        var neither = both.select(Set.of());
        neither.requireSource(ORIGINAL);
        assertThat(neither.duties()).hasSize(3).allMatch(d -> d.origin() == RequirementDuty.Origin.SOURCE_CANDIDATE);
        assertThat(JSON.writeValueAsString(neither)).doesNotContain("Check the separate archive", "Show receipt");
        var changedCriterion = JSON.valueToTree(selected).deepCopy();
        ((tools.jackson.databind.node.ObjectNode) changedCriterion.path("duties").get(0)).put("requiredEvidence", "An invented test");
        assertThatThrownBy(() -> JSON.treeToValue(changedCriterion, RequirementEvidenceRegister.class).requireSource(ORIGINAL))
                .isInstanceOf(IllegalArgumentException.class);
        claim.put("actor", "foreign department");
        assertThatThrownBy(() -> RequirementAssessmentContract.decode(data, ORIGINAL)).isInstanceOf(IllegalArgumentException.class);
        claim.put("actor", "office");
        claim.put("promote", true);
        assertThatThrownBy(() -> RequirementAssessmentContract.decode(data, ORIGINAL)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void onlyIndependentlyConfirmedConnectedPathForTheSameDutySupportsDesignAndFilteredScopeReopensIt() {
        for (boolean guarded : List.of(false, true)) {
            var first = edge("s", "m", Handoff.Position.START, "requested", "prepared", "");
            var last = edge("m", "t", Handoff.Position.END, "prepared", "delivered", guarded ? "record" : "");
            var result = run(List.of(first, last));
            var duty = result.duties().getFirst();
            assertThat(duty.state()).isEqualTo(guarded ? RequirementDuty.State.CONDITIONAL : RequirementDuty.State.DESIGN_SUPPORTED);
            assertThat(duty.witnessIndices()).containsExactly(3, 4);
            JSON.readValue(JSON.writeValueAsString(result), RequirementEvidenceRegister.class).requireSource(ORIGINAL);
            var subset = result.select(Set.of("s", "m"));
            assertThat(subset.duties().getFirst().state()).isEqualTo(RequirementDuty.State.OPEN);
            subset.requireSource(ORIGINAL);
            var wire = JSON.valueToTree(result).deepCopy();
            ((tools.jackson.databind.node.ObjectNode) wire.path("duties").get(0)).putArray("witnessIndices").add(4).add(3);
            assertThatThrownBy(() -> JSON.treeToValue(wire, RequirementEvidenceRegister.class).requireSource(ORIGINAL))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        var mismatched = run(List.of(edge("s", "m", Handoff.Position.START, "requested", "prepared", ""),
                edge("m", "t", Handoff.Position.END, "other object state", "delivered", "")));
        assertThat(mismatched.duties().getFirst().state()).isEqualTo(RequirementDuty.State.OPEN);
    }

    @Test void aConnectedPositiveDeliveryCannotProveAnAbsentEffectOrAnOperatingLimitMisclassifiedAsAFunction() {
        for (String clause : List.of("A duplicate must not increase stock.", "Repeated release must leave stock unchanged.",
                "The office is permitted to deliver the record.",
                "Nach einer fehlgeschlagenen Prüfung bleibt das Gerät gesperrt.", "Delivery must finish within 200 ms.",
                "The office must deliver the record in 200 ms.", "The office must deliver the record in less than 200 ms.",
                "The office must deliver the record in under 200 ms.", "The office must deliver the record in < 200 ms.",
                "The office must deliver the record in 0.2 seconds.", "Das Amt muss den Vorgang in 0,2 Sekunden übermitteln.",
                "The office must deliver the record using 8 MiB.", "The office must deliver the record with 99.9% availability.")) {
            String original = clause + "\nThe office owns this record.";
            var first = edge(clause, "a", "b", Handoff.Position.START, "requested", "prepared", "");
            var last = edge(clause, "b", "c", Handoff.Position.END, "prepared", "delivered", "");
            var inventory = run(original, clause, List.of(first, last));
            assertThat(inventory.duties().getFirst().origin()).isEqualTo(RequirementDuty.Origin.MODEL);
            assertThat(inventory.duties().getFirst().state()).as(clause).isEqualTo(RequirementDuty.State.OPEN);
            inventory.requireSource(original);
        }
    }

    @Test void standaloneQuantitiesRemainOpenAndAnIdentifierAloneCanStillBeDelivered() {
        for (String clause : List.of("Antwortzeit 200ms.", "Response time 0.2 seconds.", "Payload < 12 records.")) {
            var register = RequirementEvidenceRegister.freeze(clause, Map.of(), null, null);
            assertThat(register.duties()).as(clause).singleElement().satisfies(duty -> {
                assertThat(duty.span().exactText()).isEqualTo(clause);
                assertThat(duty.kind()).isEqualTo(RequirementDuty.Kind.QUALITY);
                assertThat(duty.state()).isEqualTo(RequirementDuty.State.OPEN);
            });
        }
        String clause = "The office must deliver the ISO 27001 record.";
        var delivery = run(clause, clause, List.of(edge(clause, "a", "b", Handoff.Position.START, "requested", "ready", ""),
                edge(clause, "b", "c", Handoff.Position.END, "ready", "delivered", "")));
        assertThat(delivery.duties()).singleElement().satisfies(duty ->
                assertThat(duty.state()).isEqualTo(RequirementDuty.State.DESIGN_SUPPORTED));
    }

    @Test void importedPathWithOppositeBranchPolaritiesCannotKeepItsConditionalDutyVerdict() {
        var first = edge("s", "m", Handoff.Position.START, "requested", "ready", "record");
        var last = edge("m", "t", Handoff.Position.END, "ready", "delivered", "record");
        var register = run(List.of(first, last));
        var wire = JSON.valueToTree(register).deepCopy();
        for (int index : List.of(3, 4)) {
            var h = (tools.jackson.databind.node.ObjectNode) wire.path("witnesses").get(index).path("confirmedHandoff");
            h.putObject("branch").put("propositionQuote", "office").put("holds", index == 3).put("conditionQuote", "record");
        }
        assertThatThrownBy(() -> JSON.treeToValue(wire, RequirementEvidenceRegister.class).requireSource(ORIGINAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void aTextBoundPathCannotClaimBothOfTwoDistinctSelectedRecordOccurrences() {
        String sentence = "The office must store the record and release the record.";
        String hash = StableIdentityHash.sha256(sentence);
        var edges = List.of(edge(sentence, "s", "m", Handoff.Position.START, "new", "stored", ""),
                edge(sentence, "m", "t", Handoff.Position.END, "stored", "delivered", ""));
        var sources = edges.stream().map(e -> new SourceAssessment(e.contribution().source(), List.of(e.contribution()),
                "Catalogue transfer assessed", "")).toList();
        var report = new RelationSearchReport(1, hash, "test", sources,
                new Result(edges, List.of(), List.of(), 2, 2, 0), 2, 3, 1, List.of(), "");
        assertThat(report.getFunctionalFlows().getFirst().connectedPath()).hasSize(2);
        var claims = new java.util.ArrayList<RequirementNodeAssessment>();
        for (var offset : List.of(sentence.indexOf("record"), sentence.lastIndexOf("record"))) {
            var selected = new RequirementDuty.Selection(hash, 0, sentence.indexOf("office"), offset, null);
            claims.add(new RequirementNodeAssessment(sentence, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                    List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                    RequirementNodeAssessment.EvidenceStatus.SUPPORTED, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                    RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "Proposed", "", null,
                    new RequirementDuty.Claim(sentence, RequirementDuty.Kind.FUNCTION, "office", "record", "",
                            claims.isEmpty() ? "Show storage" : "Show release", selected)));
        }
        var register = RequirementEvidenceRegister.freeze(sentence, Map.of("s", claims), report, "");
        register.requireSource(sentence);
        assertThat(register.duties()).hasSize(2).allSatisfy(duty -> {
            assertThat(duty.state()).isEqualTo(RequirementDuty.State.OPEN);
            assertThat(duty.witnessIndices()).hasSize(1);
        });
    }

    private static RequirementEvidenceRegister run(List<Edge> edges) {
        return run(ORIGINAL, DUTY, edges);
    }

    private static RequirementEvidenceRegister run(String original, String duty, List<Edge> edges) {
        var claims = new RequirementNodeAssessment(duty, List.of(RequirementNodeAssessment.SubjectKind.PROCESS),
                List.of(RequirementNodeAssessment.RequirementKind.FUNCTIONAL), RequirementNodeAssessment.ContributionType.PROVIDES,
                RequirementNodeAssessment.EvidenceStatus.SUPPORTED, RequirementNodeAssessment.EvidenceBasis.EXPLICIT,
                RequirementNodeAssessment.Necessity.REQUIRED, RequirementNodeAssessment.Scope.DELIVERY, "", "contributes", "", null,
                new RequirementDuty.Claim(duty, RequirementDuty.Kind.FUNCTION, "office", "record", "", "Show a connected delivery"));
        var sources = edges.stream().map(e -> new SourceAssessment(e.contribution().source(), List.of(e.contribution()),
                "Actor passes the record", "")).toList();
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(original), "test", sources,
                new Result(edges, List.of(), List.of(), 0, 0, 0), 3, 3, 1, List.of(), "");
        return RequirementEvidenceRegister.freeze(original, Map.of("s", List.of(claims)), report, null);
    }

    private static Edge edge(String id, String peer, Handoff.Position position, String input, String output, String guard) {
        return edge(DUTY, id, peer, position, input, output, guard);
    }

    private static Edge edge(String duty, String id, String peer, Handoff.Position position, String input, String output, String guard) {
        var source = new Node(id, "r", id, "", false);
        var target = new Node(peer, "r", peer, "", false);
        var handoff = new Handoff(duty, "office", "record", input, output, peer, "PRODUCES",
                Direction.OUTGOING, Direction.OUTGOING, position);
        var decision = new Decision(peer, Outcome.VERIFIED, "Deliver the record", duty, Necessity.REQUIRED,
                guard, "", "Actor and condition checked", "").withHandoffConfirmation(true);
        return new Edge(new Contribution(source, "scope", duty, guard, handoff), target, "PRODUCES", Direction.OUTGOING, decision);
    }
}

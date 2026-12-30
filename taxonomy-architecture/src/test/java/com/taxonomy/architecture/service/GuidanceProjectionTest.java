package com.taxonomy.architecture.service;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.relations.CatalogueDefinitionFingerprint;
import com.taxonomy.catalog.snapshot.ArchitectureGuidanceProfiles;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.ArchitectureGuidance;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.identity.StableIdentityHash;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuidanceProjectionTest {
    private static final GuidanceProfile PROFILE = GuidanceProfile.load(ArchitectureGuidanceProfiles.DEFAULT_RESOURCE);
    private static final String ORIGINAL = "Team A sends a file and Team B receives the file.";

    private static RequirementArchitectureView input() {
        var view = new RequirementArchitectureView();
        view.setOriginalRequirementText(ORIGINAL);
        view.setAnalysisStatus("SUCCESS");
        for (String code : List.of("CR-1037", "CP-1122", "BP-1070")) {
            var node = new RequirementElementView();
            node.setNodeCode(code);
            node.setTaxonomySheet(code.substring(0, 2));
            view.getIncludedElements().add(node);
        }
        var edge = new RequirementRelationshipView();
        edge.setSourceCode("CR-1037");
        edge.setTargetCode("CP-1122");
        edge.setRelationType("FULFILLS");
        edge.setOrigin(RelationOrigin.TAXONOMY_SEED);
        view.getIncludedRelationships().add(edge);
        return view;
    }

    private static ArchitectureGuidance.Finding service(RequirementArchitectureView view) {
        return GuidanceProjection.evaluate(PROFILE, "catalogue", view, null).findings().stream()
                .filter(f -> f.viewId().equals("C1-S1")).findFirst().orElseThrow();
    }

    @Test
    void shippedProfileAndGenerationAreCheckedBeforeCapture() {
        assertEquals(CatalogueDefinitionFingerprint.of(CatalogueDefinition.standard()), PROFILE.definition());
        assertEquals(BundledCatalogue.ORIGINAL_SHA256, PROFILE.workbook());
        var journal = mock(CatalogueSourceJournal.class);
        var definitions = mock(RetainedCatalogueDefinitions.class);
        var unused = new InputReference(Use.NOT_USED, null, 0);
        var standard = new CatalogueSourceJournal.Snapshot("generation", Instant.EPOCH,
                new InputReference(Use.APPLIED, PROFILE.workbook(), 1), unused, unused);
        when(journal.current()).thenReturn(standard);
        when(journal.isCurrent(standard.id())).thenReturn(true, false);
        when(definitions.forGeneration(standard)).thenReturn(CatalogueDefinition.standard());
        var capture = new ArchitectureGuidanceService(new ArchitectureGuidanceProfiles(journal, definitions));
        var view = input();
        capture.capture(view, null, null);
        var g = ArchitectureGuidance.validated(view, null);
        assertNotNull(g);
        assertEquals(47, g.findings().size());
        assertEquals(4, g.publications().size());
        assertTrue(g.references().stream().anyMatch(r -> r.owner().equals("BP-1070") && r.pages().equals("30")));
        assertEquals(64, g.profileSha256().length());
        assertEquals(64, g.catalogueFingerprint().length());
        assertTrue(g.suggestedFragments().contains("service"));
        assertTrue(g.findings().stream().anyMatch(f -> f.viewId().equals("L2-L3") && f.status().equals("MANUAL")));
        capture.capture(view, null, null);
        assertNull(view.getGuidance());

        // The very same edition is still valid for a retained analysis, even after a live switch.
        clearInvocations(journal, definitions);
        var retained = mock(RootCatalogueSnapshot.class);
        when(retained.catalogueProvenance()).thenReturn(standard);
        capture.capture(view, null, retained);
        assertEquals(g.catalogueFingerprint(), view.getGuidance().catalogueFingerprint());
        verifyNoInteractions(journal, definitions);
    }

    @Test
    void directionAndScopeAffectTheFrozenFinding() throws Exception {
        var view = input();
        assertEquals("OBSERVED", service(view).status());
        view.setGuidance(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null));
        var mapper = JsonMapper.builder().build();
        var reopened = mapper.readValue(mapper.writeValueAsBytes(view), RequirementArchitectureView.class);
        assertEquals(view.getGuidance(), ArchitectureGuidance.validated(reopened, null));
        var link = reopened.getIncludedRelationships().getFirst();
        link.setSourceCode("CP-1122");
        link.setTargetCode("CR-1037");
        assertNull(ArchitectureGuidance.validated(reopened, null));
        assertEquals("INCONCLUSIVE", service(reopened).status());
        view.setIncludedRelationships(List.of());
        assertEquals("GAPS", service(view).status());
        view.setAnalysisStatus("PARTIAL");
        assertEquals("INCONCLUSIVE", service(view).status());
        view.setCandidateReview(true);
        assertNull(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null));
    }

    @Test
    void conflictingRowCannotBorrowTheProcessCitations() {
        var view = input();
        view.setGuidance(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null));
        var row = view.getIncludedElements().getLast();
        row.setCatalogueOrigin(new com.taxonomy.dto.CatalogueElementOrigin("other source", null, null));
        assertNull(ArchitectureGuidance.validated(view, null));
        assertTrue(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null).references().stream()
                .noneMatch(ref -> ref.owner().equals("BP-1070")));
        row.setCatalogueOrigin(null);
        row.setCatalogueUuid("00000000-0000-0000-0000-000000000001");
        assertTrue(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null).references().stream()
                .noneMatch(ref -> ref.owner().equals("BP-1070")));
    }

    @Test
    void aVerifiedAlternativeIsNotMandatory() {
        var view = input();
        var rel = view.getIncludedRelationships().getFirst();
        rel.setOrigin(RelationOrigin.LLM_SUPPORTED);
        var source = new RelationSearchModel.Node("CR-1037", "CR", "Service", "", false);
        var target = new RelationSearchModel.Node("CP-1122", "CP", "Capability", "", false);
        var c = new RelationSearchModel.Contribution(source, "sends", "file", "");
        for (var necessity : RelationSearchModel.Necessity.values()) {
            var d = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED, "file",
                    "file", necessity, "", necessity == RelationSearchModel.Necessity.ALTERNATIVE ? "one" : "",
                    "Rationale", "");
            rel.setRequirementEvidence(List.of(new RelationSearchModel.Edge(c, target, "FULFILLS",
                    RelationSearchModel.Direction.OUTGOING, d)));
            boolean required = necessity == RelationSearchModel.Necessity.REQUIRED;
            assertEquals(required ? "OBSERVED" : "INCONCLUSIVE", service(view).status());
            var trace = GuidanceProjection.evaluate(PROFILE, "catalogue", view, null).traces().getFirst();
            assertEquals(required ? "OBSERVED" : "EXCLUDED", trace.status());
        }
    }

    @Test
    void explicitControlAndScopedRoleAreProposalEvidenceOnly() {
        String text = "Team A must check the case.\nThen: Team B (Clerk) must log the case.";
        var spans = FunctionalDesign.passages(text, Locale.ENGLISH);
        var first = FunctionalDesign.Step.explicit("S1", text, spans.getFirst(), null);
        var last = FunctionalDesign.Step.explicit("S2", text, spans.getLast(), first);
        var view = input();
        view.setOriginalRequirementText(text);
        var design = new FunctionalDesign(StableIdentityHash.sha256(text), FunctionalDesign.Status.PARTIAL,
                List.of(first, last), List.of(), List.of(), spans);
        var guidance = GuidanceProjection.evaluate(PROFILE, "catalogue", view, design);
        var row = guidance.findings().getLast();
        assertEquals("FUNCTIONAL_DESIGN", row.scope());
        assertEquals("L4", row.viewId());
        assertEquals("OBSERVED", row.status());
        assertEquals(List.of("performs", "holds", "performs", "control"), guidance.traces().stream()
                .filter(t -> t.basis().equals("FUNCTIONAL_DESIGN") && t.status().equals("PROPOSED"))
                .map(ArchitectureGuidance.Trace::relation).toList());
        view.setGuidance(guidance);
        assertEquals(guidance, ArchitectureGuidance.validated(view, design));
        var disconnected = FunctionalDesign.Step.explicit("S2", text, spans.getLast(), null);
        var changed = new FunctionalDesign(design.sourceSha256(), design.status(),
                List.of(first, disconnected), List.of(), List.of(), spans);
        assertNull(ArchitectureGuidance.validated(view, changed));
    }

    @Test
    void sourceBoundTransferDoesNotCertifyControlFlow() {
        var span = FunctionalDesign.passages(ORIGINAL, Locale.ENGLISH).getFirst();
        var first = new FunctionalDesign.Step("S1", "Team A", "sender", "send", "file", "", "sent",
                "", RequirementDuty.Kind.FUNCTION, span);
        var second = new FunctionalDesign.Step("S2", "Team B", "receiver", "receive", "file", "sent", "",
                "", RequirementDuty.Kind.FUNCTION, span);
        var transfer = new FunctionalDesign.Transfer("S1", "S2", "file", "sent", span);
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PROPOSED,
                List.of(first, second), List.of(transfer), List.of(), List.of());
        var view = input();
        var journal = mock(CatalogueSourceJournal.class);
        var definitions = mock(RetainedCatalogueDefinitions.class);
        view.setGuidance(GuidanceProjection.evaluate(PROFILE, "catalogue", view, null));
        new ArchitectureGuidanceService(new ArchitectureGuidanceProfiles(journal, definitions)).finishDesign(view, null, design);
        verifyNoInteractions(journal, definitions);
        var g = view.getGuidance();
        assertNotNull(g);
        assertEquals("catalogue", g.catalogueFingerprint());
        assertEquals(g, ArchitectureGuidance.validated(view, design));
        assertNull(ArchitectureGuidance.validated(view, null));
        var designRow = g.findings().getLast();
        assertEquals("FUNCTIONAL_DESIGN", designRow.scope());
        assertEquals("L4", designRow.viewId());
        assertEquals("INCONCLUSIVE", designRow.status());
        assertTrue(designRow.missing().contains("activity control activity"));
        assertTrue(designRow.unmapped().isEmpty());
        assertTrue(g.traces().stream().anyMatch(t -> t.relation().equals("dataTransfer")));
        assertFalse(g.traces().stream().anyMatch(t -> t.relation().equals("control")));
        view.setOriginalRequirementText("Edited");
        assertNull(ArchitectureGuidance.validated(view, design));
        assertEquals(47, GuidanceProjection.evaluate(PROFILE, "catalogue", view, design).findings().size());
    }

    @Test void patternRolesDoNotBecomeObservedResponsibilitiesOrActivities() {
        var spans = FunctionalDesign.passages(ORIGINAL, Locale.ENGLISH);
        var step = new FunctionalDesign.Step("S1", "", "Reviewer", "Check file", "file", "", "", "",
                RequirementDuty.Kind.FUNCTION, spans.getFirst(), new FunctionalDesign.Derivation(FunctionalDesign.Origin.PATTERN));
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                List.of(step), List.of(), List.of(), spans);
        var guidance = GuidanceProjection.evaluate(PROFILE, "catalogue", input(), design);
        assertFalse(guidance.traces().stream().anyMatch(t -> t.basis().equals("FUNCTIONAL_DESIGN")));
        assertNotEquals("OBSERVED", guidance.findings().getLast().status());
    }
}

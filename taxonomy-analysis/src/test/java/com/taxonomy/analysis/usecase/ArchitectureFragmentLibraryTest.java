package com.taxonomy.analysis.usecase;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dto.*;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArchitectureFragmentLibraryTest {
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final String WORKBOOK = "6b19743eff1487a76ea3e5b788d90831ba1705da31790cf58f2d69a979b14130";
    private static final String RAUM = "Die kommunale Raumvergabe bearbeitet Anfragen für Veranstaltungsräume. Eine Anfrage hält den gewünschten Raum zunächst nur vorläufig frei. Erst die Bestätigung durch die Vergabestelle macht die Reservierung verbindlich. Für denselben Raum dürfen sich zwei verbindliche Reservierungen zeitlich nicht überschneiden. Wird eine verbindliche Reservierung storniert, erhält die erste vorgemerkte Person ein Angebot. Das Angebot allein erzeugt keine verbindliche Reservierung. Der Zustellweg für das Angebot ist noch offen.";
    private static final String HANNOVER = "Raumanfrage in einer Stadtteilkultureinrichtung, Landeshauptstadt Hannover. Es handelt sich um eine Anfrage. Erst nach der Prüfung und Abschluss des Mietvertrages ist die Raumanmietung verbindlich.";
    private static final WorkspaceContext WORKSPACE = new WorkspaceContext("reader", "desk", "design", "civic");
    private static final Set<String> ROOTS = Set.of("UA", "IP", "CR");
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("civic","desk","design",COMMIT,"a".repeat(64));
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final AnalysisAdmissionModelPort models = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
    private final WorkspaceResolver workspaces = mock(WorkspaceResolver.class);
    private final RetainedCataloguePreview catalogue = new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class));
    private final CataloguePreviewRelationIndex index = new CataloguePreviewRelationIndex(archives);
    private final PreviewRequirementUseCase previews = new PreviewRequirementUseCase(models,workspaces,(k,v) -> 2000,catalogue,index);
    private final CandidateAnalysisAdmission reviews = new CandidateAnalysisAdmission(catalogue,index,Optional.of(models));

    private AnalysisModelBinding admit(boolean strict, boolean correctUuid) {
        return admit(strict, correctUuid, ROOTS);
    }

    private AnalysisModelBinding admit(boolean strict, boolean correctUuid, Set<String> roots) {
        var refs = strict ? List.of(new AnalysisModelBinding.Reference("r","profile",null,null,
                Map.of("rule",AdmbwFffmlvProfile.ID,"role","binding","scope","architecture","edition","1","section","C1-S1")))
                : List.<AnalysisModelBinding.Reference>of();
        var scope = new AnalysisScope(roots, AnalysisMode.FULL, true);
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic","desk","design",COMMIT,null,
                "GIT_CHECKPOINT","a".repeat(64),REVISION,"standard-v1",roots,scope,"1",Map.of(),refs,Set.of(),null);
        when(models.capture(eq(WORKSPACE),eq(COMMIT),isNull(),any())).thenReturn(binding);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        var snapshots = List.of(root("IP","IP-1384", "453b6118-cb5d-41a4-b074-d263b1b2bbc8"),
                root("UA","UA-1505", correctUuid ? "d5f74ee0-2ee2-4e01-9f93-647a6983774d" : "00000000-0000-0000-0000-000000000001"),
                root("CR","CR-1065","9a740413-5005-459b-9100-7e7cc08fa41d"));
        when(archives.captureRevision(SOURCE,REVISION,Set.of())).thenReturn(snapshots);
        return binding;
    }

    private static RootCatalogueSnapshot root(String name, String code, String uuid) {
        var unused = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED,null,0);
        var workbook = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.APPLIED,WORKBOOK,42);
        var provenance = new CatalogueSourceJournal.Snapshot(REVISION,Instant.EPOCH,workbook,unused,unused);
        return new RootCatalogueSnapshot(2,SOURCE,name,List.of(node(name,null,null),node(code,name,uuid)),
                new CatalogueOverlayService.OverlayMetadata(false,"test","test","1",null,0),provenance);
    }
    private static RootCatalogueSnapshot.Node node(String code, String parent, String uuid) {
        TaxonomyNode node = new TaxonomyNode();
        node.setCode(code); node.setNameEn("Thing " + code); node.setParentCode(parent); node.setUuid(uuid);
        node.setTaxonomyRoot(parent == null ? code : parent); node.setLevel(parent == null ? 0 : 1);
        return RootCatalogueSnapshot.Node.capture(node,new CatalogueOverlayService.NodeMetadata("CATEGORY",List.of(),1,false,null),false);
    }
    private CatalogueAnalysisPreview preview(String text, boolean on, Set<String> roots) {
        return previews.preview(new CatalogueAnalysisPreview.Request(text,roots,COMMIT,null,on));
    }
    private ArchitectureFragmentMatch fragment(CatalogueAnalysisPreview preview, String family) {
        return preview.architectureFragments().stream().filter(f -> family.equals(f.id())).findFirst().orElseThrow();
    }

    @Test void previewCanSuggestAWorkflowWhenTheSelectedRootsOfferNoMatchingFragment() {
        String text = "Two authorized members must exchange instant messages.";
        admit(false, true);
        assertThat(preview(text, false, ROOTS).functionalPreview()).isNull();
        var design = preview(text, true, Set.of("CR")).functionalPreview();
        assertThat(design.steps()).hasSize(4).allMatch(FunctionalDesign.Step::pattern);
        assertThat(design.reviewQuestions()).singleElement()
                .satisfies(q -> assertThat(q.source().matches(text)).isTrue());
        assertThat(design.transfers()).isEmpty();
    }

    @Test void reviewAndApprovalRequireAnAdmittedDocumentAndACompleteWorkflow() {
        String text = "Die Entscheidung ist zu dokumentieren. Die Sachbearbeitung muss den Antrag prüfen "
                + "und die Leitung muss ihn anschließend freigeben.";
        admit(false, true);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(
                root("IP", "IP-1384", "453b6118-cb5d-41a4-b074-d263b1b2bbc8"),
                root("UA", "UA-1584", "0ca1d6cd-c11e-4f74-8a71-f2a3bc46c867"),
                root("CR", "CR-1065", "9a740413-5005-459b-9100-7e7cc08fa41d")));
        var draft = preview(text, true, ROOTS);
        assertThat(draft.functionalPreview().steps()).extracting(FunctionalDesign.Step::actor)
                .containsExactly("Die Sachbearbeitung", "die Leitung");
        assertThat(draft.functionalPreview().transfers()).hasSize(1);
        assertThat(draft.functionalPreview().matches(text)).isTrue();
        assertThat(preview(text.replace("anschließend", "gegebenenfalls"), true, ROOTS).functionalPreview()).isNull();
        String english = "A decision is required. The reviewer must review the application and the director must then approve it.";
        assertThat(preview(english, true, ROOTS).functionalPreview().steps()).extracting(FunctionalDesign.Step::actor)
                .containsExactly("The reviewer", "the director");
        assertThat(preview(text, false, ROOTS).functionalPreview()).isNull();
        assertThat(preview(text, true, Set.of("CR")).functionalPreview()).isNull();
        assertThat(preview(text.substring(text.indexOf("Die Sachbearbeitung")), true, ROOTS).functionalPreview()).isNull();
    }

    @Test void reviewedQuotesAreOptInAndFrozenAtCandidateAdmission() {
        var model = admit(false, true);
        var normal = reviews.capture(RAUM, model, WORKSPACE, model.scope());
        assertThat(normal.retrievalPlan().prioritizesGroundedPairs()).isTrue();
        assertThat(normal.retrievalPlan().preparedRoutePolicy()).isEqualTo(CandidateRetrievalPlan.COVERAGE_PAIRS);
        assertThat(normal.retrievalPlan().reviewsSourceQuotes()).isFalse();
        org.springframework.test.util.ReflectionTestUtils.setField(reviews, "reviewedSourceQuotes", true);
        var reviewed = reviews.capture(RAUM, model, WORKSPACE, model.scope());
        assertThat(reviewed.retrievalPlan().reviewsSourceQuotes()).isTrue();
        assertThat(reviewed.codes()).isEqualTo(normal.codes());
        assertThat(reviewed.retrievalPlan().architectureFragments()).isEqualTo(normal.retrievalPlan().architectureFragments());
        reviewed.requireSource(RAUM);
    }

    @Test void newCandidatesAreSourceBoundScopedAndFrozenAtNormalEntryPoints() {
        var model = admit(false,true);
        var base = preview(RAUM,false,ROOTS);
        assertThat(base.architectureFragments()).isEmpty();
        var result = preview(RAUM,true,ROOTS);
        var match = fragment(result,"WAITLIST_OFFER");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(ArchitectureFragmentMatch.Binding::code).containsExactly("UA-1505","IP-1384");
        assertThat(match.roles()).allMatch(r -> r.evidence() == null || r.evidence().matches(RAUM));
        assertThat(match.roles().stream().filter(r -> "acceptancePeriod".equals(r.id())).findFirst().orElseThrow().evidence()).isNull();
        assertThat(match.roles()).filteredOn(r -> r.evidence() != null).extracting(ArchitectureFragmentMatch.Role::id)
                .contains("release","offer","receipt","priority","recipient","nonBinding","openChannel");
        assertThat(result.nodes()).filteredOn(n -> "ARCHITECTURE_FRAGMENT".equals(n.retrievalProvenance())).isNotEmpty()
                .allMatch(n -> n.score() == null && n.architectureCandidate());
        var deep = reviews.capture(RAUM,model,WORKSPACE,model.scope());
        assertThat(deep.retrievalPlan().architectureFragments()).contains(match);
        assertThat(deep.codes()).contains("UA-1505","IP-1384");
        assertThatCode(() -> deep.requireSource(RAUM)).doesNotThrowAnyException();
        assertThatThrownBy(() -> deep.requireSource(HANNOVER)).isInstanceOf(IllegalArgumentException.class);
        assertThat(fragment(preview(RAUM,true,Set.of("IP")),"WAITLIST_OFFER").candidates())
                .extracting(ArchitectureFragmentMatch.Binding::code).containsExactly("IP-1384");
    }

    @Test void hannoverNeedsBothReviewAndAContractClosingAndHasNoWaitlistOrOffer() {
        admit(false,true);
        var result = preview(HANNOVER,true,ROOTS);
        assertThat(result.architectureFragments()).extracting(ArchitectureFragmentMatch::id).containsExactly("APPLICATION_DECISION");
        var application = result.architectureFragments().getFirst();
        assertThat(application.status()).isEqualTo(Status.SUGGESTED);
        assertThat(application.roles()).filteredOn(r -> r.id().equals("decision")).allMatch(r -> r.evidence().exactText().contains("Abschluss des Mietvertrages"));
        for (String variant : List.of("Antrag enthält Mietvertrag zur Prüfung.", "Antrag prüfen. Mietvertrag als Beispiel.")) {
            assertThat(fragment(preview(variant,true,ROOTS),"APPLICATION_DECISION").status()).isEqualTo(Status.INCOMPLETE);
        }
        assertThat(fragment(preview("Die Antragstellerin stellt den Antrag. Noch offen ist, ob nach Prüfung eine Entscheidung ergeht.",true,ROOTS),
                "APPLICATION_DECISION").status()).isEqualTo(Status.INCOMPLETE);
        var noDeadline = preview(RAUM.replace("Der Zustellweg für das Angebot ist noch offen.", "Es gilt keine Annahmefrist."), true, ROOTS);
        assertThat(fragment(noDeadline,"WAITLIST_OFFER").roles()).filteredOn(r -> r.id().equals("acceptancePeriod"))
                .allMatch(r -> r.finding() == ArchitectureFragmentMatch.Finding.NEGATED);
        assertThat(fragment(preview("Antrag prüfen\nNach der Prüfung entscheidet die Behörde.",true,ROOTS),
                "APPLICATION_DECISION").status()).isEqualTo(Status.SUGGESTED);
        var evidence = preview("Die Behörde muss den Nachweis abrufen und dem Vorgang zuordnen.",true,ROOTS);
        assertThat(fragment(evidence,"EVIDENCE_ASSIGNMENT").roles()).allMatch(r -> r.evidence() != null);
    }

    @Test void sentenceEvidenceKeepsOriginalOffsetsAroundPunctuationAndLineBreaks() {
        var binding = admit(false, true);
        String source = "🗂 Übersicht;\r\n  \n??Antrag!\n  Prüfung\u2028für das Bürgerbüro?\rDie Verwaltung entscheidet";
        var match = catalogue.open(SOURCE, REVISION)
                .architectureFragments(source, binding, Set.of("CR-1065"), List.of()).getFirst();
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        var spans = match.roles().stream().map(ArchitectureFragmentMatch.Role::evidence).toList();
        assertThat(spans).extracting(span -> span.exactText())
                .containsExactly("Antrag!", "  Prüfung\u2028für das Bürgerbüro?", "Die Verwaltung entscheidet");
        assertThat(spans).allSatisfy(span -> {
            assertThat(span.start()).isEqualTo(source.indexOf(span.exactText()));
            assertThat(span.matches(source)).isTrue();
        });
    }

    @Test void strictOptInPreservesTheNativePreviewAndCohortAndContainsNoPromptHints() {
        var model = admit(true,true);
        var base = preview(RAUM,false,ROOTS);
        var result = preview(RAUM,true,ROOTS);
        assertThat(result.nodes()).isEqualTo(base.nodes());
        assertThat(result.relationships()).isEqualTo(base.relationships());
        assertThat(result.architectureFragments()).isNotEmpty().allMatch(f -> f.status() == Status.PROFILE_SUPPRESSED
                && f.candidates().isEmpty() && f.roles().isEmpty() && f.recordedRelationships().isEmpty());
        var deep = reviews.capture(RAUM,model,WORKSPACE,model.scope());
        assertThat(deep.retrievalPlan().architectureFragments()).isEmpty();
        assertThat(deep).isEqualTo(reviews.capture(RAUM,model,WORKSPACE,new AnalysisScope(ROOTS,AnalysisMode.FULL)));
    }

    @Test void wrongUuidExplicitNegationAndWithdrawalCannotSupplyFragmentCandidates() {
        var model = admit(false,false);
        assertThat(fragment(preview(RAUM,true,ROOTS),"WAITLIST_OFFER").candidates())
                .extracting(ArchitectureFragmentMatch.Binding::code).containsExactly("IP-1384");
        for (String source : List.of(RAUM.replace("ein Angebot.", "kein Angebot."), RAUM.replace("Das Angebot allein", "Das Angebot entfällt. Das Angebot allein"))) {
            var result = preview(source,true,ROOTS);
            assertThat(fragment(result,"WAITLIST_OFFER").status()).isEqualTo(Status.EXCLUDED);
            assertThat(result.nodes()).filteredOn(n -> "ARCHITECTURE_FRAGMENT".equals(n.retrievalProvenance())).isEmpty();
            var deep = reviews.capture(source,model,WORKSPACE,model.scope());
            assertThat(deep.retrievalPlan().architectureFragments()).noneMatch(f -> f.status() == Status.SUGGESTED);
        }
    }

    @Test void aCodeMovedIntoAForeignRootCannotSupplyAPinnedRole() {
        var foreign = root("IP","UA-1505","d5f74ee0-2ee2-4e01-9f93-647a6983774d");
        when(archives.captureRevision(SOURCE,REVISION,Set.of())).thenReturn(List.of(foreign));
        var matches = catalogue.open(SOURCE,REVISION).architectureFragments(RAUM, null, Set.of("UA-1505"), List.of());
        assertThat(matches).filteredOn(f -> f.id().equals("WAITLIST_OFFER")).singleElement()
                .satisfies(f -> { assertThat(f.status()).isEqualTo(Status.INCOMPLETE); assertThat(f.candidates()).isEmpty(); });
    }

    @Test void laterWithdrawalInTheSameSentenceBlocksTheInitiallyPositiveLeadInBothLanguages() {
        var model = admit(false, true);
        for (String original : List.of(
                "🗂 Nach der Prüfung entscheidet das Amt über den Antrag, diese Entscheidung ist widerrufen.",
                "The clerk records the application after review and a decision, but the decision is withdrawn.")) {
            var match = fragment(preview(original, true, ROOTS), "APPLICATION_DECISION");
            assertThat(match.status()).isEqualTo(Status.EXCLUDED);
            assertThat(match.roles()).filteredOn(r -> r.id().equals("decision")).singleElement().satisfies(r -> {
                assertThat(r.finding()).isEqualTo(ArchitectureFragmentMatch.Finding.NEGATED);
                assertThat(r.evidence().matches(original)).isTrue();
            });
            assertThat(reviews.capture(original, model, WORKSPACE, model.scope()).retrievalPlan().architectureFragments())
                    .contains(match);
        }
    }

    @Test void resourceCalendarRequiresExplicitCommitmentAndProducesTheSameScopedHintsInPreviewAndAnalysis() {
        var roots = Set.of("UA", "BP");
        var model = admit(false, true, roots);
        var ua = root("UA", "UA-1168", "ebc1ded6-872d-4ac1-ab75-4dd231f1f5cd");
        var nodes = new java.util.ArrayList<>(ua.nodes());
        nodes.add(node("UA-1505", "UA", "d5f74ee0-2ee2-4e01-9f93-647a6983774d"));
        var completeUa = new RootCatalogueSnapshot(2, SOURCE, "UA", nodes, ua.overlayMetadata(), ua.catalogueProvenance());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(completeUa,
                root("IP", "IP-1384", "453b6118-cb5d-41a4-b074-d263b1b2bbc8"),
                root("BP", "BP-1160", "54e9e305-296f-46b9-8dff-ad0690ec369b")));
        for (String source : List.of("A room calendar records the confirmed booking for the room.",
                "Der Belegungskalender zeigt die verbindliche Reservierung für das Laborgerät.")) {
            var match = fragment(preview(source, true, roots), "RESOURCE_BOOKING");
            assertThat(match.version()).isEqualTo(ArchitectureFragmentMatch.VERSION);
            assertThat(match.status()).isEqualTo(Status.SUGGESTED);
            assertThat(match.candidates()).extracting(ArchitectureFragmentMatch.Binding::code)
                    .containsExactly("UA-1168", "UA-1505", "BP-1160");
            assertThat(match.recordedRelationships()).isEmpty();
            assertThat(match.roles()).allMatch(role -> role.evidence().matches(source));
            assertThat(reviews.capture(source, model, WORKSPACE, model.scope()).retrievalPlan().architectureFragments()).contains(match);
            assertThat(fragment(preview(source, true, Set.of("UA")), "RESOURCE_BOOKING").candidates())
                    .extracting(ArchitectureFragmentMatch.Binding::code).doesNotContain("BP-1160");
        }
        for (String source : List.of(
                "A room calendar records a confirmed booking, but the booking is withdrawn.",
                "The room calendar records a firm reservation. The reservation is revoked.",
                "Der Raumkalender enthält eine verbindliche Buchung. Die Buchung ist widerrufen.",
                "Der Raumkalender enthält eine verbindliche Reservierung, aber die Reservierung entfällt.")) {
            var match = fragment(preview(source, true, roots), "RESOURCE_BOOKING");
            assertThat(match.status()).isEqualTo(Status.EXCLUDED);
            assertThat(match.candidates()).isEmpty();
            assertThat(reviews.capture(source, model, WORKSPACE, model.scope()).retrievalPlan().architectureFragments())
                    .contains(match);
        }
        for (String source : List.of("The room calendar shows a booking.", "Der Belegungskalender zeigt die Reservierung für das Laborgerät.")) {
            assertThat(fragment(preview(source, true, roots), "RESOURCE_BOOKING").status()).isEqualTo(Status.INCOMPLETE);
        }
        var tentative = fragment(preview("The equipment calendar only shows tentative offers.", true, roots), "RESOURCE_BOOKING");
        assertThat(tentative.status()).isEqualTo(Status.INCOMPLETE);
        assertThat(tentative.candidates()).extracting(ArchitectureFragmentMatch.Binding::code).doesNotContain("BP-1160");
        var denied = fragment(preview("The booking calendar for the vehicle has no confirmed reservation.", true, roots), "RESOURCE_BOOKING");
        assertThat(denied.status()).isEqualTo(Status.EXCLUDED);
    }

    @Test void separatedRetrievalVerbNeedsItsAffirmativeComplement() {
        var roots = Set.of("CR");
        admit(false, true, roots);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(
                root("IP", "IP-1384", "453b6118-cb5d-41a4-b074-d263b1b2bbc8"),
                root("CR", "CR-1086", "6143f4be-fb3c-40ac-b38a-4926edc272f2")));
        String source = "Die Verwaltung ruft einen Nachweis ab und muss ihn dem Vorgang zuordnen.";
        var match = fragment(preview(source, true, roots), "EVIDENCE_ASSIGNMENT");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.roles()).filteredOn(r -> r.id().equals("retrieval")).singleElement().satisfies(r -> {
            assertThat(r.evidence().exactText()).contains("ruft einen Nachweis ab");
            assertThat(r.evidence().matches(source)).isTrue();
        });
        var denied = fragment(preview(source.replace("Nachweis ab", "Nachweis nicht ab"), true, roots), "EVIDENCE_ASSIGNMENT");
        assertThat(denied.status()).isNotEqualTo(Status.SUGGESTED);
    }

    @Test void persistedV1FragmentKeepsItsEditionAndRejectsNamesIntroducedOnlyInV2() {
        var mapper = JsonMapper.builder().build();
        String old = "{\"id\":\"EVIDENCE_ASSIGNMENT\",\"version\":\"c3-administrative-fragments-v1\","
                + "\"status\":\"INCOMPLETE\",\"roles\":[],\"candidates\":[],\"recordedRelationships\":[]}";
        assertThat(mapper.writeValueAsString(mapper.readValue(old, ArchitectureFragmentMatch.class))).isEqualTo(old);
        assertThatThrownBy(() -> mapper.readValue(old.replace("EVIDENCE_ASSIGNMENT", "RESOURCE_BOOKING"), ArchitectureFragmentMatch.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test void persistedV2KeepsItsShapeAndCannotClaimAV3SourceDefinition() {
        var mapper = JsonMapper.builder().build();
        String v2 = "{\"id\":\"RESOURCE_BOOKING\",\"version\":\"c3-fragments-v2\","
                + "\"status\":\"INCOMPLETE\",\"roles\":[],\"candidates\":[],\"recordedRelationships\":[]}";
        var historical = mapper.readValue(v2, ArchitectureFragmentMatch.class);
        assertThat(mapper.writeValueAsString(historical)).isEqualTo(v2);
        assertThatThrownBy(() -> mapper.readValue(v2.replace("RESOURCE_BOOKING", "DATA_CATALOGUE"), ArchitectureFragmentMatch.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test void historicalJsonRetainsItsBytesAndOmittedOptionsStayOff() {
        var mapper = JsonMapper.builder().build();
        String historical = "{\"taxonomyRoots\":[],\"mode\":\"FULL\"}";
        assertThat(mapper.writeValueAsString(mapper.readValue(historical,AnalysisScope.class))).isEqualTo(historical);
        var request = mapper.readValue("{\"businessText\":\"x\",\"taxonomyRoots\":[]}",CatalogueAnalysisPreview.Request.class);
        assertThat(request.architectureFragments()).isFalse();
        var old = new CandidateRetrievalPlan(CandidateRetrievalPlan.POLICY,"a".repeat(64),0,List.of(),List.of());
        assertThat(mapper.writeValueAsString(old)).doesNotContain("architectureFragments");
        assertThat(mapper.readValue(mapper.writeValueAsString(old),CandidateRetrievalPlan.class)).isEqualTo(old);
    }
}

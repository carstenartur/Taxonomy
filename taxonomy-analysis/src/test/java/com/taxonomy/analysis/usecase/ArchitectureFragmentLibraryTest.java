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
        var refs = strict ? List.of(new AnalysisModelBinding.Reference("r","profile",null,null,
                Map.of("rule",AdmbwFffmlvProfile.ID,"role","binding","scope","architecture","edition","1","section","C1-S1")))
                : List.<AnalysisModelBinding.Reference>of();
        var scope = new AnalysisScope(ROOTS, AnalysisMode.FULL, true);
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic","desk","design",COMMIT,null,
                "GIT_CHECKPOINT","a".repeat(64),REVISION,"standard-v1",ROOTS,scope,"1",Map.of(),refs,Set.of(),null);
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

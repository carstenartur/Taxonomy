package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.usecase.*;
import com.taxonomy.catalog.administration.AdministrativeCatalogueService;
import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.provenance.*;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dto.*;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.workspace.service.WorkspaceContext;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Paired protocol qualification with the shipped C3 workbook; the responder never reads the case oracle or option flags. */
class AdministrativeFragmentFactorialTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final WorkspaceContext CONTEXT = new WorkspaceContext("reader","desk","design","civic");
    private static final Set<String> ROOTS = com.taxonomy.dsl.model.CatalogueDefinition.standard().rootCodes();
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("civic","desk","design",COMMIT,"a".repeat(64));
    private static final Pattern WORD = Pattern.compile("(?U)\\b[\\p{L}]{6,}\\b");

    private static CatalogueSnapshotService archive() throws Exception {
        var workbook = CatalogueSourceBytes.capture(new ClassPathResource(BundledCatalogue.BILINGUAL_PATH)::getInputStream);
        var journal = mock(CatalogueSourceJournal.class);
        var hierarchy = CatalogueSourceBytes.capture(new ClassPathResource("data/nato-taxonomy.json")::getInputStream);
        var relations = CatalogueSourceBytes.capture(new ClassPathResource("data/relations.csv")::getInputStream);
        var hierarchyRef = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.APPLIED,hierarchy.sha256(),hierarchy.length());
        var relationsRef = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.APPLIED,relations.sha256(),relations.length());
        when(journal.retainedInput(hierarchyRef)).thenReturn(hierarchy);
        when(journal.retainedInput(relationsRef)).thenReturn(relations);
        var reference = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.APPLIED,workbook.sha256(),workbook.length());
        when(journal.findRevision(REVISION)).thenReturn(Optional.of(new CatalogueSourceJournal.Snapshot(REVISION,Instant.EPOCH,reference,hierarchyRef,relationsRef)));
        when(journal.retainedWorkbook(reference)).thenReturn(workbook);
        var overlay = new CatalogueOverlayService(JSON,new DefaultResourceLoader(),false,"unused");
        return new CatalogueSnapshotService(null,overlay,CatalogueRuntimePolicy.fullCatalogue(),journal);
    }

    /** Compare revisions with the same captured workbook and already-open application JVM. */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "measureFragmentPreview", matches = "true")
    void measureWarmFragmentPreview() throws Exception {
        var captured = archive().captureRevision(SOURCE, REVISION, Set.of());
        var archives = mock(CatalogueSnapshotService.class);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(captured);
        var access = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
        var resolver = mock(com.taxonomy.workspace.service.WorkspaceResolver.class);
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(CONTEXT);
        var roots = Set.of("BP", "UA", "IP", "CR");
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic", "desk", "design", COMMIT,
                null, "GIT_CHECKPOINT", "a".repeat(64), REVISION, "standard-v1", ROOTS,
                new AnalysisScope(roots, AnalysisMode.FULL, true), "1", Map.of(), List.of(), Set.of(), null);
        when(access.capture(eq(CONTEXT), eq(COMMIT), isNull(), any())).thenReturn(model);
        var catalogue = new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class));
        var preview = new PreviewRequirementUseCase(access, resolver, (k,v) -> 4000, catalogue,
                new CataloguePreviewRelationIndex(archives));
        var corpus = List.of(
                "The campus calendar lists a firm booking for the room.",
                "Der Geräteverleih zeigt die verbindliche Reservierung für das Gerät im Buchungskalender.",
                "A room calendar contains tentative allocations only.",
                "The clerk records the application after review and a decision, but the decision is withdrawn.",
                "Die Verwaltung ruft einen Nachweis ab und muss ihn dem Vorgang zuordnen.",
                "The timetable lists the opening hours of both exhibitions.");
        var requests = corpus.stream().map(text -> new CatalogueAnalysisPreview.Request(text, roots, COMMIT, null, true)).toList();
        var samples = new long[50 * requests.size()];
        var results = new LinkedHashMap<String, Map<String, ArchitectureFragmentMatch.Status>>();
        for (int round = 0; round < 80; round++) {
            for (int i = 0; i < requests.size(); i++) {
                long start = System.nanoTime();
                var result = preview.preview(requests.get(i));
                long elapsed = System.nanoTime() - start;
                if (round >= 30) samples[(round - 30) * requests.size() + i] = elapsed;
                if (round == 79) {
                    var findings = new LinkedHashMap<String, ArchitectureFragmentMatch.Status>();
                    result.architectureFragments().forEach(fragment -> findings.put(fragment.id(), fragment.status()));
                    results.put(requests.get(i).businessText(), findings);
                }
            }
        }
        var sorted = samples.clone();
        Arrays.sort(sorted);
        var measurements = Map.of("unit", "nanoseconds", "runs", samples.length, "samples", samples,
                "p50", sorted[(sorted.length - 1) / 2], "p95", sorted[(sorted.length * 95 + 99) / 100 - 1],
                "warmupPerRequirement", 30, "results", results);
        Path output = Path.of(System.getProperty("fragmentPreviewMeasurementFile", "target/fragment-preview-timings.json"));
        Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(measurements));
        assertThat(results).hasSize(corpus.size());
    }

    /** One reproducible corrupt evidence probe plus ordinary lexical decisions based only on the native prompt. */
    private static final class Responder {
        final List<String> prompts = new ArrayList<>();
        String corruptId;
        String complete(String prompt) {
            prompts.add(prompt);
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            var original = input.path("original").asString();
            var answers = new ArrayList<Object>();
            for (var node : input.path("nodes")) {
                String id = node.path("id").asString();
                if (corruptId == null) corruptId = id;
                String quote = id.equals(corruptId) ? "FIXTURE: absent quotation" : overlappingSentence(original,node);
                var contributions = quote.isEmpty() ? List.of() : List.of(Map.of("text",quote,"requirementQuote",quote,"condition",""));
                answers.add(Map.of("nodeId",id,"outcome",quote.isEmpty() ? "REJECT" : "EXPLICIT","contributions",contributions,
                        "rationale",quote.isEmpty() ? "No literal lexical support" : "Literal source probe","question",""));
            }
            return JSON.writeValueAsString(Map.of("selections",answers));
        }

        private String overlappingSentence(String original, JsonNode node) {
            String description = (node.path("name").asString() + " " + node.path("description").asString()).toLowerCase(Locale.ROOT);
            for (String sentence : original.split("(?<=[.!?;])\\s+")) {
                if (WORD.matcher(sentence.toLowerCase(Locale.ROOT)).results().anyMatch(m -> description.contains(m.group())))
                    return sentence;
            }
            return "";
        }
    }

    private record Row(String source, boolean catalogue, boolean fragments, int candidates, int sourceReferences,
            List<String> suggested, List<String> addedCandidates, List<String> displacedCandidates, int providerCalls, int promptsWithFragments, int acceptedWording,
            int unsupported, int refusedEvidence) {}

    @Test void strictWholeCheckpointPreservesPreviewAndDeepCandidatesUnderAllFourSelections() throws Exception {
        var archive = archive();
        var catalogue = new RetainedCataloguePreview(archive,mock(SemanticCataloguePreview.class));
        var access = mock(AnalysisAdmissionModelPort.class,CALLS_REAL_METHODS);
        var index = new CataloguePreviewRelationIndex(archive);
        var resolver = mock(com.taxonomy.workspace.service.WorkspaceResolver.class);
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(CONTEXT);
        var previewService = new PreviewRequirementUseCase(access,resolver,(k,v) -> 4000,catalogue,index);
        var admission = new CandidateAnalysisAdmission(catalogue,index,Optional.of(access));
        var administrative = new AdministrativeCatalogueService(null,JSON);
        ReflectionTestUtils.setField(previewService,"administrativeCatalogue",administrative);
        ReflectionTestUtils.setField(admission,"administrativeCatalogue",administrative);
        var rule = new AnalysisModelBinding.Reference("strict","commission",null,null,
                Map.of("rule",com.taxonomy.dsl.planning.ArchitectureBrief.ADMBW_WHOLE_CHECKPOINT,"role","binding",
                        "scope","architecture","edition","2026","section","C1-S1"));
        for (String source : List.of("HANNOVER-1283","RAUM-002")) {
            String original = original(source);
            CatalogueAnalysisPreview baselinePreview = null;
            CandidateCohort baselineDeep = null;
            for (boolean fragments : List.of(false,true)) for (boolean references : List.of(false,true)) {
                var scope = new AnalysisScope(ROOTS,AnalysisMode.FULL,fragments,references ? "bundled-1" : null);
                var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED,"civic","desk","design",COMMIT,
                        null,"GIT_CHECKPOINT","a".repeat(64),REVISION,"standard-v1",ROOTS,scope,"1",Map.of(),List.of(rule),Set.of(),null);
                when(access.capture(eq(CONTEXT),eq(COMMIT),isNull(),any())).thenReturn(model);
                var preview = previewService.preview(new CatalogueAnalysisPreview.Request(original,ROOTS,COMMIT,null,
                        fragments,scope.publicAdministrationRevision()));
                var deep = admission.capturePortfolio(original,model,CONTEXT,scope,"reader",7,3);
                deep.requireSource(original);
                if (baselinePreview == null) { baselinePreview = preview; baselineDeep = deep; }
                assertThat(preview.nodes()).isEqualTo(baselinePreview.nodes());
                assertThat(preview.relationships()).isEqualTo(baselinePreview.relationships());
                assertThat(preview.preparedFocus()).isEqualTo(baselinePreview.preparedFocus());
                assertThat(preview.architectureFragments()).allMatch(f -> f.status() == ArchitectureFragmentMatch.Status.PROFILE_SUPPRESSED
                        && f.candidates().isEmpty() && f.roles().isEmpty() && f.recordedRelationships().isEmpty());
                assertThat(preview.architectureFragments().isEmpty()).isEqualTo(!fragments);
                assertThat(deep.codes()).isEqualTo(baselineDeep.codes());
                assertThat(deep.preparedFocus()).isEqualTo(baselineDeep.preparedFocus());
                assertThat(deep.rejectedRelations()).isEqualTo(baselineDeep.rejectedRelations());
                assertThat(deep.retrievalPlan().architectureFragments()).isEmpty();
                assertThat(deep.retrievalPlan().administrativeSources()).isEqualTo(preview.administrativeSources());
                assertThat(preview.administrativeSources()).hasSize(references && source.startsWith("HANNOVER") ? 1 : 0);
                var byCode = new HashMap<String,String>();
                preview.nodes().forEach(n -> byCode.put(n.code(),n.taxonomyRoot()));
                var definition = com.taxonomy.dsl.model.CatalogueDefinition.standard();
                assertThat(preview.relationships()).allMatch(e -> com.taxonomy.dsl.admbw.AdmbwFffmlvProfile.allowsCatalogueRelation(
                        definition,byCode.get(e.sourceCode()),e.relationType(),byCode.get(e.targetCode())));
                var nativeCodes = deep.codes().stream().map(c -> new Node(c,c.split("-")[0],c,"",false)).toList();
                assertThat(JSON.writeValueAsString(CandidateDutyReview.focus(original,nativeCodes,deep.retrievalPlan())))
                        .doesNotContain("unverifiedFragmentRolesToCheckAgainstOriginal");
                System.out.println("ADMBW_WHOLE_FACTORIAL " + JSON.writeValueAsString(Map.of("source",source,
                        "catalogue",references,"fragments",fragments,"nativePreviewCandidates",preview.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate).count(),
                        "nativePreviewRelationships",preview.relationships().size(),"nativeDeepCandidates",deep.codes().size(),
                        "fragmentHints",deep.retrievalPlan().architectureFragments().size(),"administrativeSources",preview.administrativeSources().size())));
            }
        }
    }

    private static String original(String source) throws Exception {
        Path root = Path.of(System.getProperty("maven.multiModuleProjectDirectory", "..")).toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("docs/testing/municipal-acceptance/inputs"))) root = root.getParent();
        if (root == null) throw new IllegalStateException("Municipal acceptance inputs are missing");
        return Files.readString(root.resolve("docs/testing/municipal-acceptance/inputs/" + source + ".txt")).strip();
    }

    @Test void twoCasesAndFourArmsUseTheSameCandidateBudgetAndValidateIndependentProviderEvidence() throws Exception {
        var archive = archive();
        var nodes = new HashMap<String,RootCatalogueSnapshot.Node>();
        archive.captureRevision(SOURCE,REVISION,Set.of()).forEach(root -> root.nodes().forEach(node -> nodes.put(node.code(),node)));
        var access = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
        var catalogue = new RetainedCataloguePreview(archive,mock(SemanticCataloguePreview.class));
        var admission = new CandidateAnalysisAdmission(catalogue,new CataloguePreviewRelationIndex(archive),Optional.of(access));
        ReflectionTestUtils.setField(admission,"administrativeCatalogue",new AdministrativeCatalogueService(null,JSON));
        for (String source : List.of("HANNOVER-1283","RAUM-002")) {
            String original = original(source);
            var rows = new ArrayList<Row>();
            var baseline = new TreeSet<String>();
            for (boolean fragments : List.of(false,true)) for (boolean references : List.of(false,true)) {
                var scope = new AnalysisScope(ROOTS, AnalysisMode.FULL,fragments,references ? "bundled-1" : null);
                var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED,"civic","desk","design",COMMIT,
                        null,"GIT_CHECKPOINT","a".repeat(64),REVISION,"standard-v1",ROOTS,scope,null,Map.of(),List.of(),Set.of(),null);
                when(access.capture(eq(CONTEXT),eq(COMMIT),isNull(),eq(scope))).thenReturn(model);
                var cohort = admission.capturePortfolio(original,model,CONTEXT,scope,"reader",7,3);
                cohort.requireSource(original);
                var plan = cohort.retrievalPlan();
                if (!fragments && !references) baseline.addAll(cohort.codes());
                var added = new TreeSet<>(cohort.codes()); added.removeAll(baseline);
                var displaced = new TreeSet<>(baseline); displaced.removeAll(cohort.codes());
                var suggested = plan.architectureFragments().stream().filter(f -> f.status() == ArchitectureFragmentMatch.Status.SUGGESTED)
                        .map(ArchitectureFragmentMatch::id).toList();

                var responder = new Responder();
                var protocol = new RelationSearchProtocol((step, ids, prompt) -> responder.complete(prompt), "deterministic-lexical",
                        (step,ids) -> {}, 16000);
                protocol.useDutyReview(plan);
                var offered = cohort.codes().stream().map(nodes::get).map(n -> new Node(n.code(),n.taxonomyRoot(),
                        Objects.requireNonNullElse(n.nameDe(),n.nameEn()),Objects.requireNonNullElse(n.descriptionDe(),n.descriptionEn()),false)).toList();
                int accepted = 0, rejected = 0, invalid = 0;
                for (int i = 0; i < offered.size(); i += 4) {
                    var batch = protocol.contributionsRecovering(original,offered.subList(i, Math.min(i+4,offered.size())));
                    invalid += batch.failures().size();
                    assertThat(batch.failures().keySet()).allMatch(id -> id.equals(responder.corruptId));
                    for (var answer : batch.accepted()) {
                        if (answer.contributions().isEmpty()) rejected++;
                        else {
                            accepted++;
                            assertThat(answer.contributions()).allMatch(c -> original.contains(c.quote()));
                        }
                    }
                }
                int guided = (int) responder.prompts.stream().filter(p -> p.contains("unverifiedFragmentRolesToCheckAgainstOriginal")).count();
                var row = new Row(source,references,fragments,cohort.codes().size(),plan.administrativeSources().size(),suggested, List.copyOf(added), List.copyOf(displaced),
                        responder.prompts.size(),guided,accepted,rejected,invalid);
                rows.add(row);
                System.out.println("ADMINISTRATIVE_FACTORIAL " + JSON.writeValueAsString(row));
                assertThat(accepted + rejected + invalid).isEqualTo(cohort.codes().size());
                assertThat(invalid).isOne();
                assertThat(accepted).isPositive();
                if (!references) assertThat(row.sourceReferences()).isZero();
                assertThat(guided > 0).isEqualTo(fragments);
                // The oracle is kept on this side of the provider boundary.
                if (!fragments) assertThat(suggested).isEmpty();
                else if (source.startsWith("HANNOVER")) assertThat(suggested).containsExactly("APPLICATION_DECISION");
                else assertThat(suggested).contains("WAITLIST_OFFER");
            }
            for (int pair : List.of(0,2)) {
                var a = rows.get(pair); var b = rows.get(pair+1);
                assertThat(b.candidates()).isEqualTo(a.candidates());
                assertThat(b.suggested()).isEqualTo(a.suggested());
                assertThat(b.providerCalls()).isEqualTo(a.providerCalls());
                assertThat(b.acceptedWording()).isEqualTo(a.acceptedWording());
            }
        }
    }

    @Test
    void reviewedFunctionsReachTheFirstCivicCohortWhileDeferredChoicesRemainSourceOnly() throws Exception {
        var archive = archive();
        var access = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
        var semantic = mock(SemanticCataloguePreview.class);
        var catalogue = new RetainedCataloguePreview(archive, semantic);
        var admission = new CandidateAnalysisAdmission(catalogue, new CataloguePreviewRelationIndex(archive), Optional.of(access));
        var roots = Set.of("BP", "IP", "UA");
        var scope = new AnalysisScope(roots, AnalysisMode.FULL, false, null);
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, "civic", "desk", "design", COMMIT,
                null, "GIT_CHECKPOINT", "a".repeat(64), REVISION, "standard-v1", ROOTS, scope, null, Map.of(), List.of(), Set.of(), null);
        when(access.capture(eq(CONTEXT), eq(COMMIT), isNull(), eq(scope))).thenReturn(model);
        record Case(String file, List<String> leads, String deferred) {}
        for (var example : List.of(
                new Case("LEIHE-003", List.of("UA-1505"), "Der Benachrichtigungsweg ist noch offen."),
                new Case("STAT-002", List.of("BP-1535", "UA-1542", "UA-1584"), "Das Dateiformat der Veröffentlichung wird später gewählt."))) {
            String original = original(example.file());
            var cohort = admission.capturePortfolio(original, model, CONTEXT, scope, "reader", 7, 3);
            cohort.requireSource(original);
            assertThat(cohort.codes()).hasSizeLessThanOrEqualTo(16 * roots.size());
            assertThat(cohort.codes().subList(0, 12)).containsAll(example.leads());
            var deferred = cohort.retrievalPlan().queries().getLast();
            assertThat(deferred.span().exactText().strip()).isEqualTo(example.deferred());
            assertThat(deferred.codes()).isEmpty();
            verify(semantic, never()).scores(any(), any(), eq(deferred.span().exactText()));
            var saved = JSON.readValue(JSON.writeValueAsString(cohort), CandidateCohort.class);
            saved.requireSource(original);
            assertThat(saved).isEqualTo(cohort);
            var register = RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
            assertThat(register.getOutcomeTrace().sourceDecisions()).anySatisfy(choice -> {
                assertThat(choice.quote()).isEqualTo(example.deferred());
                assertThat(original.substring(choice.start(), choice.end())).isEqualTo(choice.quote());
            });
            if (example.file().equals("LEIHE-003")) {
                assertThat(cohort.codes()).doesNotContain("UA-1449");
            } else {
                assertThat(cohort.retrievalPlan().scopeNotes().get("UA-1542")).contains("does not establish an application choice");
                var processes = cohort.codes().stream().filter(code -> code.startsWith("BP-"))
                        .map(code -> new Node(code, "BP", code, "", false)).toList();
                for (String publication : List.of("darf die Quartalstabelle veröffentlicht werden",
                        "vor ihrer Veröffentlichung erneut freigegeben werden")) {
                    var targets = CandidateDutyReview.targets(original, publication, processes, cohort.retrievalPlan());
                    assertThat(targets.getFirst().id()).isEqualTo("BP-1535");
                }
            }
        }
    }
}

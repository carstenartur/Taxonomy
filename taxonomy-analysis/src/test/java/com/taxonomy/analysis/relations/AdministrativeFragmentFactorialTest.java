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

    @Test void twoCasesAndFourArmsUseTheSameCandidateBudgetAndValidateIndependentProviderEvidence() throws Exception {
        var archive = archive();
        var nodes = new HashMap<String,RootCatalogueSnapshot.Node>();
        archive.captureRevision(SOURCE,REVISION,Set.of()).forEach(root -> root.nodes().forEach(node -> nodes.put(node.code(),node)));
        var access = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
        var catalogue = new RetainedCataloguePreview(archive,mock(SemanticCataloguePreview.class));
        var admission = new CandidateAnalysisAdmission(catalogue,new CataloguePreviewRelationIndex(archive),Optional.of(access));
        ReflectionTestUtils.setField(admission,"administrativeCatalogue",new AdministrativeCatalogueService(null,JSON));
        for (String source : List.of("HANNOVER-1283","RAUM-002")) {
            Path root = Path.of(System.getProperty("maven.multiModuleProjectDirectory", ".."));
            String original = Files.readString(root.resolve("docs/testing/municipal-acceptance/inputs/" + source + ".txt")).strip();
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
}

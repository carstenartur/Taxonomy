package com.taxonomy.catalog.administration;

import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.taxonomy.dto.AdministrativeEditionArchive.Snapshot;
import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dto.AdministrativeSourceMatch.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.storage.DslGitRepositoryFactory;
import com.taxonomy.workspace.storage.GitAdministrativeEditionArchive;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

class AdministrativeCatalogueTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final WorkspaceContext context = new WorkspaceContext("architect","one","draft");
    private static final String ZERO = ObjectId.zeroId().name();
    private static byte[] fixture(String name) throws Exception {
        try (var in = AdministrativeCatalogueTest.class.getResourceAsStream("/catalogue/administration/fim-" + name + ".json")) {
            return Objects.requireNonNull(in).readAllBytes();
        }
    }

    @Test void externalComparisonHasNoInventedProjectRulesAndKeepsTypedRoles() throws Exception {
        var catalogue = new AdministrativeCatalogueService(null,mapper);
        assertThat(catalogue.search(null,"Hannover Raumanfrage",null)).isEmpty();
        assertThat(catalogue.search("bundled-1","Die Raumvergabe muss bei Absage der ersten Person der Warteliste ein Angebot senden.",null)).isEmpty();
        var match = catalogue.search("bundled-1","In Hannover: Raumanfrage in einer Stadtteilkultureinrichtung prüfen.",null);
        assertThat(match).hasSize(1);
        assertThat(match.getFirst().source().externalId()).isEqualTo("1283");
        assertThat(match.getFirst().matchedTerms()).contains("Hannover","Raumanfrage");
        assertThat(mapper.writeValueAsString(match)).doesNotContain("Warteliste","architectureCandidate");
        var welfare = catalogue.search("bundled-1","Wohngeld feststellen",null).getFirst().source();
        assertThat(welfare.responsibilities()).containsExactly(new Responsibility(Level.FEDERAL,Role.REGULATION),
                new Responsibility(Level.STATE,Role.POSSIBLE_EXECUTION),new Responsibility(Level.MUNICIPAL,Role.POSSIBLE_EXECUTION));
        assertThat(welfare.crosswalks()).isEmpty();
        assertThat(catalogue.sources("bundled-1",null)).hasSize(15);
    }

    @Test void newEditionOffersOriginalRelationsAndOldRevisionsKeepTheirOriginalInventory() throws Exception {
        var catalogue = new AdministrativeCatalogueService(null, mapper);
        var prior = mapper.readValue("{\"uploadSha256\":\"old\",\"sources\":[]}",
                com.taxonomy.dto.AdministrativeEditionArchive.Snapshot.class);
        assertThat(prior.bundledRevision()).isEqualTo("bundled-1");
        assertThat(catalogue.sources(prior.bundledRevision(), null)).noneMatch(s -> s.model() != null);
        var models = catalogue.sources("bundled-2", null).stream().filter(s -> s.model() != null).toList();
        assertThat(models).extracting(Source::scheme).contains("FITKO", "GEMMA").doesNotContain("EIRA");
        for (var model : models) {
            assertThat(model.model().edges()).isNotEmpty();
            assertThat(model.sourceSha256()).matches("[0-9a-f]{64}");
            assertThat(catalogue.search("bundled-2", model.model().searchTerms().getFirst(), null))
                    .anyMatch(match -> match.source().equals(model));
        }
        var store = new AdministrativeCatalogueStore(null, mapper);
        assertThatIllegalArgumentException().isThrownBy(() -> store.importEira(ZERO, new byte[0], context));
    }

    @JsonIgnoreProperties({"bundledRevision", "uploadFormat"})
    private interface LegacySnapshotFormat {}

    @Test void newImportOnLegacyBranchAddsCurrentPublicViewsAndPreservesPrivateRecordsAndOlderPin() throws Exception {
        try (var repositories = new DslGitRepositoryFactory(null)) {
            var legacyMapper = JsonMapper.builder().addMixIn(Snapshot.class, LegacySnapshotFormat.class).build();
            var legacyStore = new AdministrativeCatalogueStore(new GitAdministrativeEditionArchive(repositories, legacyMapper), legacyMapper);
            var field = mapper.readTree(fixture("field")).asObject();
            field.put("fim_id", "F00000009999");
            byte[] privateField = mapper.writeValueAsBytes(field);
            String oldPin = legacyStore.importFim(ZERO, privateField, context);

            var store = new AdministrativeCatalogueStore(new GitAdministrativeEditionArchive(repositories, mapper), mapper);
            var catalogue = new AdministrativeCatalogueService(store, mapper);
            String newPin = store.importFim(oldPin, fixture("process"), context);
            assertThat(store.recent(context)).containsExactly(newPin, oldPin);

            var original = catalogue.sources(oldPin, context);
            assertThat(original).hasSize(16).noneMatch(source -> source.model() != null);
            var savedField = original.stream().filter(source -> source.externalId().equals("F00000009999")).findFirst().orElseThrow();
            var current = catalogue.sources(newPin, context);
            assertThat(current).contains(savedField);
            assertThat(current.stream().filter(source -> source.model() != null).map(Source::scheme))
                    .containsExactlyInAnyOrder("FITKO", "FITKO", "GEMMA", "GEMMA");
            assertThat(store.read(newPin, context).sources()).extracting(Source::kind)
                    .containsExactlyInAnyOrder(Kind.DATA_FIELD, Kind.PROCESS);
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "taxonomy.reference.originals", matches = ".+")
    void privateEiraEditionSurvivesAFimImportAndStaysInItsWorkspace() throws Exception {
        var bytes = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(System.getProperty("taxonomy.reference.originals"), "eira.xml"));
        try (var repositories = new DslGitRepositoryFactory(null)) {
            var git = new com.taxonomy.workspace.storage.GitAdministrativeEditionArchive(repositories, mapper);
            var store = new AdministrativeCatalogueStore(git, mapper);
            var catalogue = new AdministrativeCatalogueService(store, mapper);
            String head = store.importEira(ZERO, bytes, context);
            assertThat(store.importEira(ZERO, bytes, context)).isEqualTo(head);
            var source = catalogue.search(head, "digital public service", context).stream()
                    .map(AdministrativeSourceMatch::source).filter(s -> s.scheme().equals("EIRA")).findFirst().orElseThrow();
            assertThat(source.model().edges()).hasSize(5);
            String fimHead = store.importFim(head, fixture("field"), context);
            assertThat(catalogue.sources(fimHead, context)).contains(source);
            assertThat(catalogue.sources(head, context)).contains(source);
            assertThat(catalogue.sources("bundled-2", null)).doesNotContain(source);
            var other = new WorkspaceContext("reader", "two", "draft");
            assertThatThrownBy(() -> catalogue.sources(head, other)).isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("404");
        }
    }

    @Test void editorialCrossReferenceResolvesInTheExactPublishedWorkbook() throws Exception {
        var catalogue = new AdministrativeCatalogueService(null,mapper);
        var source = catalogue.search("bundled-1","Authentifizierung via eID",null).getFirst().source();
        var target = source.crosswalks().getFirst();
        assertThat(target.status()).isEqualTo("EDITORIAL_PROPOSAL");
        try (var stream = getClass().getResourceAsStream("/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx")) {
            var bytes = CatalogueSourceBytes.read(stream);
            assertThat(bytes.sha256()).isEqualTo(target.workbookSha256());
        }
        try (var stream = getClass().getResourceAsStream("/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx");
             var workbook = new XSSFWorkbook(stream)) {
            boolean found = false;
            for (var row : workbook.getSheet("Core Services"))
                if (row.getCell(0) != null && target.code().equals(row.getCell(0).toString())) {
                    assertThat(row.getCell(1).toString()).isEqualTo(target.uuid());
                    assertThat(row.getCell(2).toString()).isEqualTo(target.targetTitle());
                    found = true;
                }
            assertThat(found).isTrue();
        }
    }

    @Test void threeOfficialInputShapesKeepSeparateKeysAndNativeVersionMetadata() throws Exception {
        var service = mapper.readTree(fixture("99107023037000")).deepCopy();
        var process = mapper.readTree(fixture("process"));
        var field = mapper.readTree(fixture("field"));
        var page = mapper.createObjectNode();
        page.putArray("items").add(service).add(process).add(field);
        var imported = FimServiceImporter.parse(mapper,mapper.writeValueAsBytes(page),"0".repeat(64));
        assertThat(imported).extracting(Source::kind).containsExactlyInAnyOrder(Kind.PROCESS,Kind.SERVICE,Kind.DATA_FIELD);
        var p = imported.stream().filter(row -> row.kind() == Kind.PROCESS).findFirst().orElseThrow();
        assertThat(p.version()).isEqualTo("01.00.00");
        assertThat(p.attributes()).containsEntry("leistungsschluessel","99001056070000");
        var f = imported.stream().filter(row -> row.kind() == Kind.DATA_FIELD).findFirst().orElseThrow();
        assertThat(f.sourceUri()).contains("fields/baukasten/F00000000008/1.3.0");
        assertThat(f.attributes()).containsEntry("datentyp","date");
        page.withArray("items").add(field);
        assertThatIllegalArgumentException().isThrownBy(() -> FimServiceImporter.parse(mapper,mapper.writeValueAsBytes(page),"0".repeat(64)));
    }

    @Test void concurrentImportsAtOneExpectedHeadHaveOneWinnerAndTheOtherCanRetry() throws Exception {
        try (var repositories = new DslGitRepositoryFactory(null); var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var store = new AdministrativeCatalogueStore(new com.taxonomy.workspace.storage.GitAdministrativeEditionArchive(repositories, mapper), mapper);
            var initial = store.importFim(ZERO,fixture("99107023037000"),context);
            var gate = new java.util.concurrent.CyclicBarrier(2);
            var files = List.of(fixture("field"),fixture("process"));
            var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (var input : files) results.add(workers.submit(() -> {
                gate.await(5,java.util.concurrent.TimeUnit.SECONDS);
                try { store.importFim(initial,input,context); return true; }
                catch (ResponseStatusException changed) {
                    assertThat(changed.getStatusCode().value()).isEqualTo(409);
                    return false;
                }
            }));
            boolean firstWon = results.getFirst().get(10,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(results.getLast().get(10,java.util.concurrent.TimeUnit.SECONDS)).isNotEqualTo(firstWon);
            var afterRetry = store.importFim(store.head(context),files.get(firstWon ? 1 : 0),context);
            assertThat(store.read(afterRetry,context).sources()).hasSize(3);
            assertThat(store.read(initial,context).sources()).hasSize(1);
        }
    }

    @Test void importIsAtomicScopedPinnedAndReplayableAcrossUpdates() throws Exception {
        try (var repositories = new DslGitRepositoryFactory(null)) {
            var store = new AdministrativeCatalogueStore(new com.taxonomy.workspace.storage.GitAdministrativeEditionArchive(repositories, mapper), mapper);
            var service = new AdministrativeCatalogueService(store,mapper);
            byte[] original = fixture("99107023037000");
            String first = store.importFim(ZERO,original,context);
            assertThat(store.importFim(ZERO,original,context)).isEqualTo(first);
            assertThatThrownBy(() -> store.importFim("f".repeat(40),original,context))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
            var next = mapper.readTree(original).deepCopy().asObject();
            next.put("freigabe_status",7);
            next.put("geaendert_datum_zeit","2026-12-01T00:00:00Z");
            next.putArray("replacements").addArray().add("99107023037001").add("Nachfolger");
            byte[] retired = mapper.writeValueAsBytes(next);
            assertThatThrownBy(() -> store.importFim(ZERO,retired,context)).isInstanceOf(ResponseStatusException.class);
            String second = store.importFim(first,retired,context);
            assertThat(store.recent(context)).containsExactly(second,first);
            assertThat(service.search(first,"Wohngeld",context)).hasSize(1);
            assertThat(service.search(second,"Wohngeld",context)).isEmpty();
            assertThat(store.read(second,context).sources().getFirst().replacements()).containsExactly("99107023037001");
            assertThatThrownBy(() -> service.search(second,"Wohngeld",new WorkspaceContext("architect","one","other")))
                    .isInstanceOf(ResponseStatusException.class);
            assertThatIllegalArgumentException().isThrownBy(() -> store.importFim(second,original,context));
            assertThatIllegalArgumentException().isThrownBy(() -> store.importFim(second,"{".getBytes(StandardCharsets.UTF_8),context));
            assertThat(store.head(context)).isEqualTo(second);
            assertThat(repositories.resolveRepository(context).getBranchNames()).isEmpty();
        }
    }
}

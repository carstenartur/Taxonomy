package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class CatalogueSearchVocabularyTest {
    private static final String WORKBOOK = "000b695bcd09a2ec7aff889cf62b2f83929861a3f147eaa3c2b60e2bf77b7f9d";
    private static final String ARCHIVE = "CR-1004";
    private static final String ARCHIVE_UUID = "0bb2601d-2c89-4079-9819-88db2a4bfeb7";
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("repo", "desk", "main", "v1");

    @Test
    void weightsCompleteCuesAndCollapsesReferenceSiblingsBeforeSelection() {
        var snapshot = root("CR", WORKBOOK, ARCHIVE, ARCHIVE_UUID, "Archiving Services");
        var index = new CataloguePreviewIndex(List.of(snapshot));
        assertThat(index.term(ARCHIVE).aliases(true)).contains("Langzeitarchivierung");
        assertThat(index.term("CR")).isNull();
        assertThat(score(index, "Langzeitarchivierung")).isCloseTo(90.0, within(0.00001));
        String localRequirement = "Das Stadtarchiv muss die beschlossenen Unterlagen für die Langzeitarchivierung "
                + "übernehmen. Die Sachbearbeitung bestätigt danach den Eingang und informiert die zuständige Stelle.";
        assertThat(index.liveQuery(localRequirement).whole(Set.of("CR"), 12, java.util.Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly(ARCHIVE);
        assertThat(score(index, "digitale Archivbestände verwalten")).isCloseTo(78.0, within(0.00001));
        assertThat(score(index, "Generate AIP")).isCloseTo(74.0, within(0.00001));
        // Three matching lookup cues in two figure boxes still resolve to one official candidate and one weight per term.
        assertThat(score(index, "validate submission information package")).isCloseTo(74.0, within(0.00001));
        var multi = index.hybrid("validate archival submission and generate AIP", Set.of("CR"), Map.of(), 1, true);
        assertThat(multi.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly(ARCHIVE);
        assertThat(multi.ancestors()).extracting(CataloguePreviewIndex.Match::code).containsExactly("CR");
        assertThat(multi.associations()).isEmpty();
        assertThat(index.scopeNotes(Set.of(ARCHIVE, "CR-missing"))).containsOnlyKeys(ARCHIVE);
        var raw = new CataloguePreviewIndex(List.of(snapshot), false);
        assertThat(raw.scopeNotes(Set.of(ARCHIVE))).isEmpty();
        assertThat(raw.query("Archivinformationspaket", Set.of()).matches()).isEmpty();
        for (String generic : List.of("quality assurance", "generate", "submit", "application", "package"))
            assertThat(index.query(generic, Set.of()).matches()).as(generic).isEmpty();
    }

    @Test
    void bindsMappingsToPublicationAndCanonicalIdentityAndRetainsTheExternalPath() {
        var source = root("CR", WORKBOOK, ARCHIVE, ARCHIVE_UUID, "Archiving Services");
        var entry = CatalogueSearchVocabulary.lookup(source, source.nodes().getLast()).orElseThrow();
        assertThat(entry.source()).contains("editorial", "25AUG2025");
        assertThat(entry.german().distinction()).contains("elektronischer Unterlagen");
        assertThat(entry.references()).hasSize(5).allSatisfy(ref -> {
            assertThat(ref.kind()).isEqualTo("EXTERNAL_REFERENCE");
            assertThat(ref.edition()).contains("CCSDS 650.0-M-3");
            assertThat(ref.parentLabel()).isEqualTo("Ingest");
            assertThat(ref.id()).contains(ref.parentId(), ref.label());
            assertThat(ref.targetCode()).isEqualTo(ARCHIVE);
            assertThat(ref.sourceUrl()).startsWith("https://ccsds.org/");
        });
        assertThat(entry.references()).extracting(CatalogueSearchVocabulary.Reference::label)
                .contains("Receive Submission", "Quality Assurance", "Generate AIP");
        for (var mismatch : List.of(
                root("CR", "b".repeat(64), ARCHIVE, ARCHIVE_UUID, "Archiving Services"),
                root("CR", WORKBOOK, ARCHIVE, "foreign", "Archiving Services"),
                root("CR", WORKBOOK, ARCHIVE, ARCHIVE_UUID, "Other service"))) {
            assertThat(CatalogueSearchVocabulary.lookup(mismatch, mismatch.nodes().getLast())).isEmpty();
            assertThat(new CataloguePreviewIndex(List.of(mismatch)).query("Archivinformationspaket", Set.of()).matches())
                    .isEmpty();
        }
    }

    @Test
    void separatesUserInterfaceFromAutomatedLocationFeedWithoutIndexingDistinctions() {
        var service = root("CI", WORKBOOK, "CI-1013", "a11dd7a1-2d57-4c9e-8c20-44618879b9ff", "Asset Tracking Services");
        var app = root("UA", WORKBOOK, "UA-1066", "c19a60d7-599e-4c67-a41a-4b5a898ad97d", "Asset Tracking Applications");
        var index = new CataloguePreviewIndex(List.of(service, app));
        assertThat(index.query("Ortungsoberfläche", Set.of()).matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("UA-1066");
        assertThat(index.query("Gerätestandorte automatisch übermitteln", Set.of()).matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("CI-1013");
        assertThat(index.query("Gerätestandorte automatisch übermitteln", Set.of("UA")).matches()).isEmpty();
        assertThat(index.query("Gerätezustand", Set.of()).matches()).isEmpty();
    }

    @Test
    void retrievesAllocationAndCommitmentWithoutClaimingADeliveryOrQueueRule() {
        var allocation = root("UA", WORKBOOK, "UA-1505", "d5f74ee0-2ee2-4e01-9f93-647a6983774d",
                "Resource Request and Allocation Applications");
        var commitment = root("BP", WORKBOOK, "BP-1160", "54e9e305-296f-46b9-8dff-ad0690ec369b",
                "Commit Resources");
        var index = new CataloguePreviewIndex(List.of(allocation, commitment));
        assertThat(index.query("Gerätevergabe", Set.of()).matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("UA-1505");
        assertThat(index.query("Kapazität verbindlich zusagen", Set.of()).matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("BP-1160");
        assertThat(index.query("Warteliste per SMS benachrichtigen", Set.of()).matches()).isEmpty();
        assertThat(index.query("invitation to a summer party", Set.of()).matches()).isEmpty();
    }

    @Test
    void civicUsageCuesAreRetrievalLeadsAndRequireTheirDiscriminatingTerms() {
        record Example(String code, String uuid, String title, String english, String german, String negative) {}
        var examples = List.of(
                new Example("BP-1535", "2312aea1-475e-49fd-85d7-7b0b9d71873e", "Information Retrieval and Dissemination",
                        "Release a report for publication.", "Der Artikel wird nach redaktioneller Freigabe veröffentlicht.",
                        "Die interne Tabelle wurde korrigiert."),
                new Example("UA-1505", "d5f74ee0-2ee2-4e01-9f93-647a6983774d",
                        "Resource Request and Allocation Applications", "Reserve an item from the tool pool.",
                        "Die Geräteausgabe bearbeitet die Verlängerung einer Ausleihe.", "Eine Verlängerung der Straßenbahnlinie ist vorgesehen."),
                new Example("UA-1542", "18fe94a4-ea52-485e-b813-71c840b6a5a6", "Spreadsheet Applications",
                        "For quality assurance, tabulate counts.", "Die Wartungsstelle erhält eine Tabelle mit Fallzahlen.",
                        "Die Vitrine zeigt einen Hinweis für weniger als fünf Besucher."),
                new Example("UA-1584", "0ca1d6cd-c11e-4f74-8a71-f2a3bc46c867", "Workflow Applications",
                        "Submit the revised drawing for reapproval.", "Die Redaktion verlangt eine Freigabe zur Veröffentlichung.",
                        "Die Veröffentlichung erscheint im Herbst."));
        for (var example : examples) {
            String taxonomy = example.code().substring(0, 2);
            var source = root(taxonomy, WORKBOOK, example.code(), example.uuid(), example.title());
            var index = new CataloguePreviewIndex(List.of(source));
            for (String query : List.of(example.english(), example.german()))
                assertThat(index.query(query, Set.of(taxonomy)).matches()).extracting(CataloguePreviewIndex.Match::code)
                        .containsExactly(example.code());
            assertThat(index.query(example.negative(), Set.of(taxonomy)).matches()).isEmpty();
        }
    }

    @Test
    void retrievesFormatTransformationAndDataPreparationFromGermanRequirements() {
        var service = root("CR", WORKBOOK, "CR-1073", "b08fa4bc-9038-4303-9f09-5e312a7738e5",
                "Data Format Transformation Services");
        var process = root("BP", WORKBOOK, "BP-1866", "30711975-f29b-4467-82c8-58e3a0e1d2c2", "Prepare Data");
        var index = new CataloguePreviewIndex(List.of(service, process));
        String requirement = "Datenformat-Transformationsdienste werden für die Datenvorbereitung benötigt. "
                + "Quelldaten für die Analyse in ein gemeinsames Format umwandeln.";
        var roots = Set.of("CR", "BP");
        assertThat(index.liveQuery(requirement).whole(roots, 12, java.util.Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactlyInAnyOrder("CR-1073", "BP-1866");
        assertThat(index.liveQuery("Die Analyse wird am Freitag vorgestellt.")
                .whole(roots, 12, java.util.Optional.empty()).matches()).isEmpty();
    }

    @Test
    void serviceIncidentRegistrationNeedsTheActionAndItsObject() {
        String code = "UA-1269";
        var source = root("UA", WORKBOOK, code, "903ddaab-2fdb-4fef-8da1-4967a25f6706", "Incident Management Applications");
        var product = root("IP", WORKBOOK, "IP-1821", "c3d157d3-13ef-421b-8dd7-11d7319cc7d3", "ITSM Incident Records");
        var index = new CataloguePreviewIndex(List.of(source, product));
        String requirement = "Gemeldete Dienstvorfälle registrieren und den gesamten Lebenszyklus jedes Vorfalls "
                + "in einer eigenen Akte verfolgen.";
        assertThat(index.liveQuery(requirement).whole(Set.of("UA"), 12, java.util.Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly(code);
        assertThat(index.liveQuery(requirement).whole(Set.of("IP"), 12, java.util.Optional.empty()).matches()).isEmpty();
        for (String unrelated : List.of("Akte mit Datumsfeld ohne Dienststörung.",
                "Der Begriff Dienstvorfall steht nur als Beispiel im Glossar.")) {
            assertThat(index.liveQuery(unrelated).whole(Set.of("UA"), 12, java.util.Optional.empty()).matches()).isEmpty();
        }
    }

    @Test
    void matchesBudgetActionsInGermanWithoutActivatingOnGenericFinancialLanguage() {
        record BudgetCase(String code, String uuid, String title, List<String> requirements, List<String> unrelated) {}
        var cases = List.of(
                new BudgetCase("BP-1105", "9f47a464-8204-42ac-8be9-4504d77c1c2a", "Budget Preparation and Approval",
                        List.of("Die Budgetvorbereitung und Genehmigung erstellt einen Entwurf für den Jahreshaushalt.",
                                "Wir erstellen einen Haushaltsentwurf und legen ihn zur Genehmigung vor."),
                        List.of("Die Registratur archiviert den bereits genehmigten Jahreshaushalt.",
                                "Ein fertiger Haushaltsentwurf wird zur Einsicht abgelegt.")),
                new BudgetCase("BP-2099", "ae6fa44d-7651-4437-970c-4471ce24adb4", "Transfer Appropriations",
                        List.of("Mittelübertragungen sind im Jahresabschluss zu erfassen.",
                                "Die Fachabteilung muss Haushaltsmittel übertragen."),
                        List.of("Der Jahresabschluss wird als PDF archiviert.",
                                "Das Glossar enthält den Begriff Mittelübertragung.")),
                new BudgetCase("BP-1861", "2b45b5ac-73bb-4b15-b273-8f11cc33ed13", "Prepare and Submit the Budget",
                        List.of("Die Dienststelle erstellt die Haushaltsvoranschläge für das kommende Jahr und reicht sie zur Genehmigung ein.",
                                "Die Kämmerei muss den Haushaltsvoranschlag einreichen."),
                        List.of("Die Dienststelle reicht die Einladung für das kommende Jahr zur Genehmigung ein.",
                                "Das Glossar erläutert den Begriff Haushaltsvoranschlag.")));
        for (var example : cases) {
            var snapshot = root("BP", WORKBOOK, example.code(), example.uuid(), example.title());
            var index = new CataloguePreviewIndex(List.of(snapshot));
            for (String requirement : example.requirements()) {
                var matches = index.liveQuery(requirement).whole(Set.of("BP"), 12, java.util.Optional.empty()).matches();
                assertThat(matches).as(requirement).extracting(CataloguePreviewIndex.Match::code).containsExactly(example.code());
            }
            for (String unrelated : example.unrelated()) {
                assertThat(index.liveQuery(unrelated).whole(Set.of("BP"), 12, java.util.Optional.empty()).matches())
                        .as(unrelated).isEmpty();
            }
        }
    }

    private static double score(CataloguePreviewIndex index, String text) {
        var matches = index.query(text, Set.of(), 1, true).matches();
        assertThat(matches).extracting(CataloguePreviewIndex.Match::code).containsExactly(ARCHIVE);
        return matches.getFirst().score();
    }

    private static RootCatalogueSnapshot root(String root, String digest, String code, String uuid, String title) {
        var unused = new InputReference(Use.NOT_USED, null, 0);
        var provenance = new Snapshot("00000000-0000-0000-0000-000000000001", Instant.EPOCH,
                new InputReference(Use.APPLIED, digest, 1), unused, unused);
        return new RootCatalogueSnapshot(2, SOURCE, root,
                List.of(node(root, null, "Navigation", null), node(code, root, title, uuid)),
                new OverlayMetadata(false, "test", "fixture", "v1", null, 0), provenance);
    }

    private static RootCatalogueSnapshot.Node node(String code, String parent, String title, String uuid) {
        var node = new TaxonomyNode();
        node.setCode(code);
        node.setUuid(uuid);
        node.setNameEn(title);
        node.setTaxonomyRoot(parent == null ? code : parent);
        node.setLevel(parent == null ? 0 : 1);
        node.setParentCode(parent);
        return RootCatalogueSnapshot.Node.capture(node, new NodeMetadata("PRODUCT", List.of(), 1, false, null), false);
    }
}

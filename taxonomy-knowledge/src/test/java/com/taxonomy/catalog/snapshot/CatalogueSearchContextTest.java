package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.snapshot.CataloguePreviewIndex.Match;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogueSearchContextTest {
    private static final Set<String> SERVICES = Set.of("UA", "CR");
    private static List<RootCatalogueSnapshot> workbook;
    private static CataloguePreviewIndex index;

    @BeforeAll
    static void indexBilingualEdition() throws Exception {
        workbook = CatalogueVocabularyBenchmark.snapshots();
        index = new CataloguePreviewIndex(workbook);
    }

    @Test
    void anAffirmativeTaskWithAnIdentifierAlsoWorksBeforeTheSemanticIndexIsReady() {
        for (String text : List.of("Arbeitszeit erfassen", "Arbeitszeit erfassen (UA-1605)."))
            assertThat(index.liveQuery(text).whole(SERVICES, 12, Optional.empty()).matches())
                    .extracting(Match::code).contains("UA-1605");
        assertThat(index.liveQuery("Keine Arbeitszeit erfassen (UA-1605).")
                .whole(SERVICES, 12, Optional.of(Map.of("UA-1605", 100d))).matches())
                .extracting(Match::code).doesNotContain("UA-1605");
    }

    @Test
    void sourceReviewCorroboratesBoundUsageAndAliasesInEitherLanguageAndKeepsExclusionsLocal() {
        var offered = List.of("CR-1007", "CR-1006", "CR-1004");
        for (String text : List.of("Die Fachstelle verlangt eine Prüfung des Zugriffs auf die Fallakte.",
                "The archive must check user permissions.", "Access control is required.")) {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).containsExactly("CR-1007");
        }
        assertThat(index.sourceReviewCandidates("Staff must preserve electronic records without access control.", offered))
                .containsExactly("CR-1004");
        assertThat(index.sourceReviewCandidates("Keine Berechtigungsprüfung. Ein elektronisches Archiv ist Pflicht.", offered))
                .containsExactly("CR-1004");
        for (String text : List.of("Access control is optional.", "Users must not use access control.",
                "Access control without a password is optional.", "Zugriffskontrolle ohne Passwort ist nicht vorgesehen.",
                "Ohne Zugriffskontrolle anmelden.", "Eine Zugriffskontrolle wäre denkbar.",
                "Eine Anmeldung zur Tagung erfolgt per Post.", "The team needs access to a printer.")) {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).isEmpty();
        }
    }

    @Test
    void retrievesIndependentCommunicationAndAccessCuesWithoutAssumingMailIsAvailable() {
        for (String request : List.of(
                "Die Mitarbeitenden müssen sich mit Passwort am Portal anmelden und über einen Gruppenchat abstimmen, "
                        + "ohne den bestehenden E-Mail-Dienst zu verwenden.",
                "Support agents log in with a password and use group chat without email.")) {
            var live = index.liveQuery(request).whole(SERVICES, 12, Optional.empty());
            assertThat(live.matches()).extracting(Match::code).contains("UA-1277", "CR-1006")
                    .doesNotContain("UA-1222", "CR-1037", "UA-1219");
            assertThat(index.query(request, SERVICES, 1, true).matches()).extracting(Match::code)
                    .containsExactlyInAnyOrder("UA-1277", "CR-1006");
            // Even the strongest possible vector match cannot reintroduce a disqualified option.
            var scores = Map.of("UA-1222", 100d, "CR-1037", 99d);
            assertThat(index.hybrid(request, SERVICES, scores, 12, true).matches()).extracting(Match::code)
                    .contains("UA-1277", "CR-1006").doesNotContain("UA-1222", "CR-1037");
        }
    }

    @Test
    void explicitNontechnicalScopeLeavesBusinessProcessesAndIndependentDigitalDutiesIntact() {
        for (String text : List.of("Die Anmeldung zur Tagung erfolgt per Post. Es wird kein IT-System eingesetzt.",
                "We receive applications by post. No IT systems are required.")) {
            assertThat(index.query(text, SERVICES, 16, true).matches()).isEmpty();
            var scores = Map.of("CR-1006", 100d, "UA-1219", 80d, "BP-1160", 70d);
            assertThat(index.hybrid(text, Set.of(), scores, 16, true).matches()).extracting(Match::code)
                    .contains("BP-1160").doesNotContain("CR-1006", "UA-1219");
            assertThat(index.liveQuery(text + " Die Sachbearbeitung braucht einen Gruppenchat.")
                    .whole(SERVICES, 12, Optional.empty()).matches()).extracting(Match::code).contains("UA-1277");
        }
    }

    @Test
    void localExclusionsDoNotCancelAnIndependentPositiveRequirement() {
        assertThat(index.liveQuery("Die Anmeldung zur Konferenz erfolgt schriftlich per Post.")
                .whole(SERVICES, 12, Optional.empty()).matches()).extracting(Match::code).doesNotContain("CR-1006");
        String text = "Die Anmeldung erfolgt per Post. Die Fachstelle braucht eine Anmeldung am System. "
                + "Im Labor ist E-Mail nicht verfügbar. Im Regelbetrieb E-Mails lesen und Behandlungsakten austauschen.";
        var live = index.liveQuery(text).whole(SERVICES, 12, Optional.empty());
        assertThat(live.matches()).extracting(Match::code).contains("CR-1006", "UA-1222", "UA-1219");
        assertThat(index.liveQuery("Eine Anmeldung ist denkbar. Im Portal wird der Entwurf abgelegt.")
                .whole(SERVICES, 12, Optional.empty()).matches()).extracting(Match::code).doesNotContain("CR-1006");
    }

    @Test
    void unavailablePrimaryDoesNotExcludeAnExplicitlyRequiredIndependentReplacement() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of(
                "Der primäre Identitätsdienst ist ausgefallen und ein unabhängiges lokales Register muss Benutzeridentitäten verwalten.",
                "The primary identity service is unavailable, and a separate local register must manage user identities.")) {
            var evidence = context.match(request);
            assertThat(evidence.supported()).as(request).contains("CR-1022");
            assertThat(evidence.excluded()).as(request).doesNotContain("CR-1022");
            assertThat(index.liveQuery(request).whole(SERVICES, 12, Optional.empty()).matches())
                    .as(request).extracting(Match::code).contains("CR-1022");
            assertThat(index.hybrid(request, SERVICES, Map.of("CR-1022", 100d), 12, true).matches())
                    .as(request).extracting(Match::code).contains("CR-1022");
        }
    }

    @Test
    void replacementDutyRetainsDependencyConditionsAndCredentialChoices() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of(
                "Der primäre Identitätsdienst ist ausgefallen. Ein unabhängiges lokales Register muss Benutzeridentitäten verwalten, ohne vom primären Anbieter abhängig zu sein.",
                "The primary identity service is unavailable. An independent local register must manage user identities without depending on the primary provider.",
                "Der primäre Identitätsdienst ist ausgefallen und ein unabhängiges lokales Register muss Benutzeridentitäten mit Passwort oder Token verwalten.",
                "The primary identity service is unavailable, and a separate local register must manage user identities with a password or token.")) {
            assertThat(context.match(request).supported()).as(request).contains("CR-1022");
            assertThat(context.match(request).excluded()).as(request).doesNotContain("CR-1022");
            assertThat(index.liveQuery(request).whole(SERVICES, 12, Optional.empty()).matches())
                    .as(request).extracting(Match::code).contains("CR-1022");
        }
    }

    @Test
    void outagesAndProhibitionsRemainExcludedWhenReplacementIsNotAnAssertedDuty() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of(
                "Der primäre Identitätsdienst ist ausgefallen.",
                "The primary identity service is unavailable.",
                "Ohne Identitätsdienst muss ein lokales Register Benutzeridentitäten verwalten.",
                "Without an identity service, a local register must manage user identities.",
                "Der primäre Identitätsdienst ist ausgefallen. Könnte ein unabhängiges lokales Register Benutzeridentitäten verwalten?",
                "The primary identity service is unavailable. Could a separate local register manage user identities?",
                "Der primäre Identitätsdienst ist ausgefallen. Ein unabhängiges lokales Register könnte Benutzeridentitäten verwalten.",
                "The primary identity service is unavailable. A separate local register might manage user identities.",
                "Der primäre Identitätsdienst ist ausgefallen und ein unabhängiges lokales Register darf keine Benutzeridentitäten verwalten.",
                "The primary identity service is unavailable, and a separate local register must not manage user identities.",
                "Der primäre Identitätsdienst ist ausgefallen. Ein lokaler Identitätsdienst darf nicht verwendet werden.",
                "The primary identity service is unavailable. A local identity service must not be used.")) {
            var evidence = context.match(request);
            assertThat(evidence.supported()).as(request).doesNotContain("CR-1022");
            assertThat(evidence.excluded()).as(request).contains("CR-1022");
            assertThat(index.hybrid(request, SERVICES, Map.of("CR-1022", 100d), 12, true).matches())
                    .as(request).extracting(Match::code).doesNotContain("CR-1022");
        }
    }

    @Test
    void standaloneUsageProhibitionCannotBecomeAPositiveCandidate() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of("A local identity service must not be used.",
                "Ein lokaler Identitätsdienst darf nicht verwendet werden.")) {
            assertThat(context.match(request).supported()).as(request).doesNotContain("CR-1022");
            assertThat(context.match(request).excluded()).as(request).contains("CR-1022");
            assertThat(index.query(request, SERVICES, 12, true).matches())
                    .as(request).extracting(Match::code).doesNotContain("CR-1022");
            assertThat(index.hybrid(request, SERVICES, Map.of("CR-1022", 100d), 12, true).matches())
                    .as(request).extracting(Match::code).doesNotContain("CR-1022");
        }
        for (String request : List.of("A local identity service must be used without depending on the primary provider.",
                "Ein lokaler Identitätsdienst muss ohne Abhängigkeit vom primären Anbieter verwendet werden.")) {
            assertThat(context.match(request).supported()).as(request).contains("CR-1022");
            assertThat(context.match(request).excluded()).as(request).doesNotContain("CR-1022");
            assertThat(index.query(request, SERVICES, 12, true).matches())
                    .as(request).extracting(Match::code).contains("CR-1022");
            assertThat(index.hybrid(request, SERVICES, Map.of("CR-1022", 100d), 12, true).matches())
                    .as(request).extracting(Match::code).contains("CR-1022");
        }
    }

    @Test
    void activeUseProhibitionsExcludeOnlyTheNamedApplicationAcrossRetrievalModes() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of(
                "Users must not use group chat.",
                "Users shall never use the group chat.",
                "Nutzer dürfen keinen Gruppenchat benutzen.",
                "Nutzer dürfen den Gruppenchat nicht verwenden.",
                "Nutzer dürfen nicht den Gruppenchat nutzen.",
                "Users must not use group chat and must use authentication.",
                "Nutzer dürfen keinen Gruppenchat nutzen und müssen die Authentifizierung verwenden.")) {
            var evidence = context.match(request);
            assertThat(evidence.supported()).as(request).doesNotContain("UA-1277");
            assertThat(evidence.excluded()).as(request).contains("UA-1277");
            assertThat(index.liveQuery(request).whole(SERVICES, 12, Optional.empty()).matches())
                    .as(request).extracting(Match::code).doesNotContain("UA-1277");
            assertThat(index.query(request, SERVICES, 12, true).matches())
                    .as(request).extracting(Match::code).doesNotContain("UA-1277");
            assertThat(index.hybrid(request, SERVICES, Map.of("UA-1277", 100d), 12, true).matches())
                    .as(request).extracting(Match::code).doesNotContain("UA-1277");
        }
    }

    @Test
    void useProhibitionPreservesSeparateDutiesAndConditionalUse() {
        var context = new CatalogueSearchContext(workbook);
        for (String request : List.of(
                "Users must not use group chat and must use authentication.",
                "Nutzer dürfen keinen Gruppenchat nutzen und müssen die Authentifizierung verwenden.")) {
            assertThat(context.match(request).supported()).as(request).contains("CR-1006");
        }
        for (String request : List.of(
                "Guests must not use group chat. Operators must use group chat without email.",
                "Gäste dürfen keinen Gruppenchat nutzen. Die Leitstelle muss den Gruppenchat ohne E-Mail nutzen.",
                "Users must not use group chat without authentication.",
                "Nutzer dürfen den Gruppenchat nicht ohne Authentifizierung verwenden.")) {
            var evidence = context.match(request);
            assertThat(evidence.supported()).as(request).contains("UA-1277");
            assertThat(evidence.excluded()).as(request).doesNotContain("UA-1277");
        }
    }

    @Test
    void distinguishesPersonnelDataFromApplicationsAndBusinessServicesInBothLanguages() {
        var pairs = Map.of(
                "BP-1500", List.of("Personalwirtschaft", "workforce administration"),
                "IP-2051", List.of("Personalstammdaten", "employee master data"),
                "UA-1605", List.of("Arbeitszeiterfassung", "employee time entry"),
                "UA-1604", List.of("Personalabrechnungssoftware", "employee payroll software"),
                "CR-1036", List.of("Personalabrechnung", "payroll processing service"),
                "CR-1065", List.of("Vorgangssteuerungsdienst", "approval routing service"),
                "CR-1198", List.of("Elektronische Aktenführung", "electronic recordkeeping"),
                "CR-1006", List.of("Zentrale Benutzeranmeldung", "central user login"),
                "CR-1007", List.of("Zugriffsprotokoll", "access audit trail"),
                "CR-1022", List.of("Benutzeridentitätsverwaltung", "user identity management"));
        var offered = List.copyOf(pairs.keySet());
        pairs.forEach((code, phrases) -> phrases.forEach(phrase -> {
            assertThat(index.sourceReviewCandidates(phrase, offered)).as(phrase).containsExactly(code);
            assertThat(index.query(phrase, Set.of(code.substring(0, 2)), 5, true).matches())
                    .as(phrase).extracting(Match::code).contains(code);
        }));
    }

    @Test
    void distinguishesBusinessDutiesCapabilitiesAndSupportingTechnologyInBothLanguages() {
        var phrases = Map.of(
                "BP-1680", List.of("Vergütungsmanagement", "employee compensation management"),
                "BR-1101", List.of("Personalsachbearbeitung", "payroll officer"),
                "CO-1038", List.of("IP-Netzzugang", "exchange data in IP packets"),
                "CP-1122", List.of("IT-Servicebereitstellung", "provide application hosting"),
                "CP-1123", List.of("Datensicherheit", "protect data from unauthorized access"),
                "CR-1198", List.of("Freigaben werden nachvollziehbar protokolliert.", "retain evidence of approvals"),
                "UA-1604", List.of("Entgeltabrechnungssoftware", "payroll software"));
        var offered = List.copyOf(phrases.keySet());
        phrases.forEach((code, texts) -> texts.forEach(text -> {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).containsExactly(code);
            assertThat(index.query(text, Set.of(code.substring(0, 2)), 5, true).matches())
                    .as(text).extracting(Match::code).contains(code);
        }));
        for (String phrase : List.of("Browser oder Terminal", "Personalabrechnung", "Access rights",
                "Dienst bereitstellen", "Postpakete zustellen", "Freigabe erteilen", "Log server events")) {
            assertThat(index.sourceReviewCandidates(phrase, offered)).as(phrase).isEmpty();
        }
    }

    @Test
    void explicitExclusionsApplyToBusinessAndTechnicalTermsEvenWithStrongVectors() {
        var excluded = Map.of(
                "BP-1680", "Kein Vergütungsmanagement.",
                "BR-1101", "Ohne Personalsachbearbeitung.",
                "CO-1038", "Kein IP-Netzzugang.",
                "CP-1122", "No IT service delivery.",
                "CP-1123", "Without information assurance.",
                "CR-1198", "Keine Freigabenachweise.",
                "UA-1604", "No payroll software.");
        excluded.forEach((code, text) -> {
            assertThat(index.hybrid(text, Set.of(), Map.of(code, 100d), 12, true).matches())
                    .as(text).extracting(Match::code).doesNotContain(code);
        });
    }

    @Test
    void unrelatedOrExcludedOperationsDoNotSupplyIdentityWorkflowOrRecordEvidence() {
        var offered = List.of("BP-1500", "IP-2051", "UA-1605", "UA-1604", "CR-1036",
                "CR-1065", "CR-1198", "CR-1006", "CR-1007", "CR-1022");
        for (String phrase : List.of("Abrechnung der Reisekosten", "Reisekostenabrechnung",
                "Anmeldung zur Tagung", "Sitzungsprotokoll erstellen", "Stoppuhr beim Sport",
                "Protokollierung", "Bearbeitung", "Dokumentation", "Freigabe", "Standortdaten",
                "No employee time entry.", "Keine elektronische Aktenführung.", "Ohne Personalabrechnung.",
                "No user identity management.", "Ohne Zugriffsprotokoll.", "No approval routing service.")) {
            assertThat(index.sourceReviewCandidates(phrase, offered)).as(phrase).isEmpty();
        }
        assertThat(index.sourceReviewCandidates("Personalstammdaten ohne Personalabrechnung.", offered))
                .containsExactly("IP-2051");
    }

    @Test
    void separatesRoleBasedAccessFromTheApprovalWorkflowAndOrdinaryEdits() {
        var offered = List.of("CR-1007", "CR-1065", "CR-1006", "CR-1198");
        for (String text : List.of("Rollen beschränken die Zugriffe auf Projektakten.",
                "Rollen begrenzen lesende Zugriffe.", "Limit access by role.")) {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).containsExactly("CR-1007");
        }
        for (String text : List.of("Nach Prüfung zur Überarbeitung zurückgeben.",
                "Die Redaktion genehmigt die Vorlage oder gibt sie zur Überarbeitung zurück.",
                "Approve or return the draft for revision.")) {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).containsExactly("CR-1065");
        }
        for (String text : List.of("Das Buch zur Überarbeitung zurückgeben.", "Die Rolle im Theater.",
                "Rollen begrenzen den Platz im Regal.", "Die Vorlage nicht zur Genehmigung vorlegen.",
                "The author revises the draft.", "Führungskräfte prüfen die Unterlagen.")) {
            assertThat(index.sourceReviewCandidates(text, offered)).as(text).isEmpty();
        }
    }

    @Test
    void explicitExclusionsBlockStrongVectorMatchesWithoutSuppressingIndependentDuties() {
        var excluded = Map.of(
                "BP-1500", "Keine Personalwirtschaft.",
                "IP-2051", "Ohne Personalstammdaten.",
                "UA-1605", "Keine Arbeitszeiterfassung.",
                "UA-1604", "Ohne Personalabrechnungssoftware.",
                "CR-1036", "No payroll processing service.",
                "CR-1065", "Ohne Vorgangssteuerungsdienst.",
                "CR-1198", "Keine elektronische Aktenführung.",
                "CR-1006", "Anmeldung im Browser zur Tagung.",
                "CR-1007", "Kein Zugriffsprotokoll.",
                "CR-1022", "No user identity management.");
        excluded.forEach((code, text) -> {
            assertThat(index.hybrid(text, Set.of(), Map.of(code, 100d), 12, true).matches())
                    .as(text).extracting(Match::code).doesNotContain(code);
        });
        var matches = index.hybrid("Personalstammdaten ohne Personalabrechnung.", Set.of(),
                Map.of("CR-1036", 100d), 12, true).matches();
        assertThat(matches).extracting(Match::code).contains("IP-2051").doesNotContain("CR-1036");
    }

    @Test
    void pinsHintsAndEmbeddingsToWorkbookAndIdentityWithoutEmbeddingTheDisqualifiers() {
        var root = workbook.stream().filter(r -> "UA".equals(r.rootCode())).findFirst().orElseThrow();
        var node = index.node("UA-1277");
        assertThat(CatalogueSearchVocabulary.lookup(root, node).orElseThrow().german().aliases()).contains("Gruppenchat");
        var reference = PreviewVectorStore.manifest(List.of(root), "test");
        assertThat(reference.documents().get(node.code())).contains("Gruppenchat", "group chat")
                .doesNotContain("kein Chat", "without chat");
        assertThat(CatalogueSearchContext.lookup(root, node.code(), "other", node.nameEn(), "UA")).isNull();
        assertThat(CatalogueSearchContext.lookup(root, node.code(), node.uuid(), "Other title", "UA")).isNull();
        var unrelated = new RootCatalogueSnapshot(2, root.source(), root.rootCode(), root.nodes(),
                root.overlayMetadata(), new Snapshot(
                root.catalogueProvenance().id(), root.catalogueProvenance().createdAt(),
                new InputReference(Use.APPLIED, "a".repeat(64), 1),
                root.catalogueProvenance().overlay(), root.catalogueProvenance().relations()));
        assertThat(CatalogueSearchVocabulary.lookup(unrelated, node)).isEmpty();
        var other = PreviewVectorStore.manifest(List.of(unrelated), "test");
        assertThat(other.documents().get(node.code())).doesNotContain("Gruppenchat");
        assertThat(other.key()).isNotEqualTo(reference.key());
    }
}

package com.taxonomy.analysis.relations;

import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.catalog.snapshot.SemanticCataloguePreview;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.Binding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.OrganizationFragmentUse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** True catalogue bindings, including types and UUIDs. No model predictions or network access. */
class ContinuityFragmentTest {
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final String HASH = "a".repeat(64);
    private static final Set<String> ROOTS = Set.of("UA", "CR", "IP", "BP");
    private static final String ACCESS = "Im Notbetrieb müssen berechtigte Nutzer eine neue Sitzung starten können. "
            + "Der Identitätsdienst fällt aus. ";
    private static final String RECOVERY = "Der Notfallplan legt die Rollen fest. Die Einsatzleitung gibt den Notbetrieb frei. "
            + "Das Team übernimmt die Aktivierung. Nach erfolgreicher Prüfung gibt die Betriebsleitung die Rückkehr zum Normalbetrieb frei.";
    private static RetainedCataloguePreview.Selection selection;

    @BeforeAll static void open() throws Exception {
        var source = new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, HASH);
        selection = new RetainedCataloguePreview(AdministrativeFragmentFactorialTest.archive(), mock(SemanticCataloguePreview.class))
                .open(source, REVISION);
    }

    private static List<ArchitectureFragmentMatch> matches(String text, Set<String> roots, AnalysisModelBinding model) {
        var prepared = selection.prepareFragments(text, model);
        var ranking = prepared.augmentForFragments(selection.lexicalCandidates(text, roots, 16), roots, 16);
        var admitted = ranking.nodes().stream().filter(Node::architectureCandidate).map(Node::code).collect(Collectors.toSet());
        var matches = prepared.architectureFragments(admitted, List.of());
        matches.forEach(match -> match.requireSource(text));
        return matches;
    }

    private static ArchitectureFragmentMatch find(String text, String id) {
        return matches(text, ROOTS, null).stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
    }

    @Test void accessRequiresEvidenceOfAnUnavailableIdentityDependencyAndAnActualSignIn() {
        for (String text : List.of(
                ACCESS.strip(),
                "During an outage, authorized users must start a new session. This works without the corporate identity provider.")) {
            var match = find(text, "CONTINUITY_ACCESS");
            assertThat(match.status()).isEqualTo(Status.SUGGESTED);
            assertThat(match.candidates()).extracting(Binding::code).containsExactly("CR-1006", "CR-1007");
            assertThat(match.roles()).filteredOn(r -> "signIn".equals(r.reviewRole()))
                    .singleElement().extracting(Role::id).isEqualTo("sessionOpening");
            assertThat(match.references()).extracting(ArchitectureFragmentMatch.Reference::locator).contains("IA-2");
            assertThat(match.recordedRelationships()).isEmpty();
        }
        for (String text : List.of(
                "Die Anmeldung zur Tagung erfolgt per Post. Es wird kein IT-System eingesetzt.",
                "Im Notbetrieb ist keine Anmeldung ohne den primären Identitätsdienst vorgesehen.",
                "The identity provider is down. No login is permitted.",
                "During an outage users cannot sign in without the primary identity provider.",
                "Kann man sich im Notbetrieb ohne Identitätsdienst anmelden?",
                "A login is required for the document archive.")) {
            assertThat(matches(text, ROOTS, null)).as(text).noneMatch(m -> m.status() == Status.SUGGESTED);
        }
    }

    @Test void quotesShortClausesInFullAndBoundsLongContextsAtWordBoundaries() {
        String clause = "Im Notbetrieb müssen berechtigte Nutzer eine neue Sitzung starten können, "
                + "ohne dabei den zentralen Identitätsdienst der zuständigen Organisation in Anspruch zu nehmen.";
        var match = find(clause, "CONTINUITY_ACCESS");
        assertThat(match.roles()).filteredOn(r -> "signIn".equals(r.id())).singleElement()
                .satisfies(r -> assertThat(r.evidence().exactText()).isEqualTo(clause));
        String context = "Voraussetzung ".repeat(30);
        var longer = find(context + clause, "CONTINUITY_ACCESS");
        assertThat(longer.roles()).filteredOn(r -> "signIn".equals(r.id())).singleElement().satisfies(r ->
                assertThat(r.evidence().exactText()).startsWith("Voraussetzung ").contains("Sitzung").hasSizeLessThan(320));
    }

    @Test void explicitOperatingServicesBindOnlyToEvidenceAndDoNotCreateWorkflowStepsOrEdges() {
        String scope = "Für jede unterstützte Funktion sind Datenhaltung, Namensauflösung und Zeit- und Vertrauensdienste erforderlich.";
        for (String text : List.of(
                ACCESS + "Weitere Einzelheiten folgen. ".repeat(6) + scope,
                "During an outage, authorized users must start a new session. This works without the corporate identity provider. "
                        + "The sign-in service requires data storage, DNS and time synchronization.")) {
            var match = find(text, "CONTINUITY_ACCESS");
            assertThat(match.status()).isEqualTo(Status.SUGGESTED);
            assertThat(match.candidates()).extracting(Binding::code)
                    .containsExactly("CR-1006", "CR-1007", "CR-1075", "CR-1080", "CR-1079");
            assertThat(match.candidates()).extracting(Binding::role)
                    .endsWith("dataStorage", "nameResolution", "commonTime");
            assertThat(match.roles()).filteredOn(r -> r.reviewRole() != null).extracting(Role::id).containsExactly("sessionOpening");
            assertThat(match.recordedRelationships()).isEmpty();
            if (text.endsWith(scope)) {
                assertThat(match.roles()).filteredOn(r -> r.id().equals("commonTime")).singleElement()
                        .satisfies(r -> assertThat(r.evidence().exactText().strip()).isEqualTo(scope));
            }
        }
        assertThat(find(ACCESS + "Für die Anmeldung ist DNS erforderlich.", "CONTINUITY_ACCESS").candidates())
                .extracting(Binding::code).containsExactly("CR-1006", "CR-1007", "CR-1080");
        assertThat(matches(ACCESS + scope, Set.of("UA"), null)).filteredOn(m -> m.id().equals("CONTINUITY_ACCESS"))
                .singleElement().satisfies(m -> {
                    assertThat(m.status()).isEqualTo(Status.INCOMPLETE);
                    assertThat(m.candidates()).isEmpty();
                });
    }

    @Test void unsupportedServicesCannotFillMissingAccessRolesOrBecomeImplicitDependencies() {
        for (String extra : List.of(
                "Ein Dokument muss ohne die primäre Dateiablage verfügbar bleiben.",
                "Keine Datenhaltung, Namensauflösung oder Zeitdienste sind erforderlich.",
                "Ob DNS erforderlich ist, bleibt noch offen.",
                "Are data storage, DNS and time services required?",
                "The system must work without data storage, DNS or NTP.",
                "DNS is required. DNS is no longer required.",
                "The archive requires DNS.",
                "The system must avoid NTP.",
                "A time limit and trust services are required.",
                "Datenhaltung und Namensauflösung stehen im Glossar.",
                "Unrelated material. ".repeat(6) + "DNS is required.")) {
            assertThat(find(ACCESS + extra, "CONTINUITY_ACCESS").candidates()).as(extra)
                    .extracting(Binding::code).containsExactly("CR-1006", "CR-1007");
        }
        assertThat(matches("Der Identitätsdienst fällt aus. DNS ist erforderlich.", ROOTS, null))
                .noneMatch(m -> m.status() == Status.SUGGESTED || !m.candidates().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DNS ist systemweit erforderlich, außer im Notbetrieb.",
            "DNS ist systemweit erforderlich, ausgenommen im Notbetrieb.",
            "Außer im Notbetrieb ist DNS systemweit erforderlich.",
            "Für alle Dienste außer dem Notbetrieb ist DNS erforderlich.",
            "DNS is required system-wide, except during the outage.",
            "For all services except the emergency workplace, DNS is mandatory.",
            "DNS is required system-wide unless the emergency workplace is active.",
            "Unless the emergency workplace is active, DNS is required system-wide."
    })
    void qualifiedServiceDeclarationsDoNotBroadenContinuityAccess(String declaration) {
        var match = find(ACCESS + declaration, "CONTINUITY_ACCESS");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(Binding::code).containsExactly("CR-1006", "CR-1007");
        assertThat(match.roles()).noneMatch(role -> "nameResolution".equals(role.id()));
        assertThat(match.recordedRelationships()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DNS ist systemweit erforderlich.",
            "DNS is required system-wide.",
            "For all services, DNS is mandatory."
    })
    void unqualifiedSystemWideServicesRemainSourceBound(String declaration) {
        var match = find(ACCESS + declaration, "CONTINUITY_ACCESS");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(Binding::code).containsExactly("CR-1006", "CR-1007", "CR-1080");
        assertThat(match.roles()).filteredOn(role -> "nameResolution".equals(role.id())).singleElement()
                .satisfies(role -> assertThat(role.evidence().exactText().strip()).isEqualTo(declaration));
        assertThat(match.recordedRelationships()).isEmpty();
    }

    @Test void collaborationRequiresAllThreeRolesAndHonorsWithdrawalsAndLocalPreferences() {
        var implementation = new OrganizationFragmentUse("town", "Town", "town", "Town", "suite", "Team suite",
                "ApplicationComponent", "civic", HASH);
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic", "desk", "design", COMMIT,
                null, "GIT_CHECKPOINT", HASH, REVISION, "standard-v1", CatalogueDefinition.standard().rootCodes(),
                new AnalysisScope(ROOTS, AnalysisMode.FULL, true), "1", Map.of("targetOrganizationId", "town"),
                List.of(), Set.of(), null, REVISION, Map.of(), Map.of("PROTECTED_COLLABORATION", implementation));
        for (String text : List.of(
                "Das Intranet bietet einen Teamchat. Nur berechtigte Nutzer dürfen gemeinsame Dokumente bearbeiten.",
                "We need an internal chat. Only authorized users may edit shared documents.")) {
            var match = matches(text, ROOTS, model).getFirst();
            assertThat(match.id()).isEqualTo("PROTECTED_COLLABORATION");
            assertThat(match.status()).isEqualTo(Status.SUGGESTED);
            assertThat(match.candidates()).extracting(Binding::code)
                    .containsExactlyInAnyOrder("UA-1277", "CR-1060", "UA-1453", "CR-1038", "CR-1007");
            assertThat(match.localImplementation()).isEqualTo(implementation);
            assertThat(match.roles()).filteredOn(r -> r.reviewRole() != null).extracting(Role::id).containsExactly("sharedEditing");
        }
        for (String text : List.of("Für Chat und gemeinsame Dokumente ist die Zugriffsprüfung noch offen.",
                "We need shared files with permissions. Chat is excluded.", "A team chat and shared documents are required.")) {
            assertThat(matches(text, ROOTS, model)).as(text).allMatch(m -> m.status() != Status.SUGGESTED && m.localImplementation() == null);
        }
    }

    @Test void sharedServicesNeedTheirOwnAffirmativeScopeAndActionsRemainTraceable() {
        String context = "Wir brauchen Teamchat und gemeinsame Dokumente mit Zugriffsprüfung. ";
        String exchange = "Berechtigte Benutzer müssen Nachrichten austauschen können.";
        String editing = "Berechtigte Benutzer müssen das gemeinsame Dokument lesen und Änderungen speichern.";
        String services = "Für alle Anwendungen sind DNS und Datenhaltung erforderlich.";
        String text = context + exchange + " " + editing + " " + services;
        var match = find(text, "PROTECTED_COLLABORATION");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(Binding::code).contains("CR-1075", "CR-1080");
        var evidence = match.roles().stream().filter(r -> r.evidence() != null)
                .collect(Collectors.toMap(Role::id, r -> r.evidence().exactText().strip()));
        assertThat(evidence).containsEntry("messaging", exchange).containsEntry("documents", editing)
                .containsEntry("nameResolution", services).containsEntry("dataStorage", services);
        match.requireSource(text);
        for (String unrelated : List.of("Für die Anmeldung ist DNS erforderlich.",
                "DNS ist systemweit erforderlich, mit Ausnahme des Notbetriebs.",
                "DNS ist für alle Anwendungen erforderlich, es sei denn, der Ersatzbetrieb ist aktiv.",
                "The archive requires data storage.", "No DNS or data storage is required system-wide.")) {
            assertThat(find(context + unrelated, "PROTECTED_COLLABORATION").candidates())
                    .as(unrelated).extracting(Binding::code).doesNotContain("CR-1075", "CR-1080");
        }
        var negative = find(context + "Berechtigte Nutzer dürfen keine Nachrichten austauschen.",
                "PROTECTED_COLLABORATION");
        assertThat(negative.roles()).filteredOn(r -> r.id().equals("messaging")).singleElement()
                .satisfies(r -> assertThat(r.evidence().exactText()).doesNotContain("keine"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DNS and data storage are required for all archive applications.",
            "DNS and data storage are required for all applications in the archive.",
            "For all applications used by the archive, DNS and data storage are mandatory.",
            "In the archive, DNS and data storage are required for all applications.",
            "DNS und Datenhaltung sind für alle archivierten Anwendungen erforderlich.",
            "DNS und Datenhaltung sind für alle Anwendungen des Archivs erforderlich.",
            "Für alle Anwendungen im Archiv sind DNS und Datenhaltung erforderlich.",
            "Im Archiv sind DNS und Datenhaltung für alle Anwendungen erforderlich."
    })
    void restrictedServiceListsDoNotApplyToCollaboration(String declaration) {
        var match = find("We need an internal chat. Only authorized users may edit shared documents. "
                + declaration, "PROTECTED_COLLABORATION");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(Binding::code).doesNotContain("CR-1075", "CR-1080");
        assertThat(match.roles()).extracting(Role::id).doesNotContain("dataStorage", "nameResolution");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DNS and data storage are required for all applications.",
            "For all applications, DNS and data storage are mandatory.",
            "DNS and data storage are required for each selected user function.",
            "DNS und Datenhaltung sind für alle Anwendungen erforderlich.",
            "Für jede unterstützte Funktion sind Datenhaltung und Namensauflösung erforderlich.",
            "Das System muss für jede gewählte Nutzerfunktion DNS, Zeit- und Vertrauensdienste "
                    + "und Datenhaltung als Abhängigkeiten ausweisen."
    })
    void globalServiceListsKeepTheWholeDeclarationAsCollaborationEvidence(String declaration) {
        var match = find("Wir brauchen Teamchat und gemeinsame Dokumente mit Zugriffsprüfung. "
                + declaration, "PROTECTED_COLLABORATION");
        assertThat(match.status()).isEqualTo(Status.SUGGESTED);
        assertThat(match.candidates()).extracting(Binding::code).contains("CR-1075", "CR-1080");
        assertThat(match.roles()).filteredOn(r -> Set.of("dataStorage", "nameResolution").contains(r.id()))
                .hasSize(2).allSatisfy(r -> assertThat(r.evidence().exactText().strip()).isEqualTo(declaration));
    }

    @Test void shortSemicolonClausesDoNotDisplaceTheActionOrExtendTheMatchingWindow() {
        String context = "Wir brauchen Teamchat und gemeinsame Dokumente. Die Rollen sind definiert. "
                + "Die Anmeldung ist verbindlich. Die Zugriffsprüfung für gemeinsame Dokumente ist erforderlich; "
                + "Gäste haben keine Rechte. Berechtigte Benutzer müssen Nachrichten austauschen; "
                + "der Kanal ist verschlüsselt. ";
        String change = "Berechtigte Benutzer müssen ein Projektdokument lesen und die Änderung speichern, ohne eine Kopie anzulegen.";
        String unrelated = "Eine andere Organisation ist zuständig. Ein weiteres System ist vorgesehen. ";
        for (var entry : Map.of(context + change, true, context.replace(';', '.') + change, false,
                context + unrelated + change, false).entrySet()) {
            var match = find(entry.getKey(), "PROTECTED_COLLABORATION");
            assertThat(match.status()).isEqualTo(Status.SUGGESTED);
            assertThat(match.roles()).filteredOn(r -> "documents".equals(r.id())).singleElement()
                    .satisfies(r -> assertThat(r.evidence().exactText().strip().equals(change))
                            .as(entry.getKey()).isEqualTo(entry.getValue()));
        }
    }

    @Test void openServiceQuestionsNeverSubstituteForAuthenticationTechnologyOrStartupOrder() {
        var match = find(ACCESS + "Vertrauensdienste und Startvoraussetzungen sind systemweit erforderlich.",
                "CONTINUITY_ACCESS");
        assertThat(match.candidates()).extracting(Binding::code).containsExactly("CR-1006", "CR-1007");
        assertThat(match.roles()).extracting(Role::id).contains("trustServices", "startupPrerequisites");
        assertThat(match.questions()).anySatisfy(q -> assertThat(q.de()).contains("Vertrauensanker"))
                .anySatisfy(q -> assertThat(q.en()).contains("startup"));
        assertThat(match.recordedRelationships()).isEmpty();
        for (String text : List.of("Für die Anmeldung sind digitale Zertifikate erforderlich.",
                "The sign-in service requires digital certificates.")) {
            assertThat(find(ACCESS + text, "CONTINUITY_ACCESS").candidates()).extracting(Binding::code).contains("CR-1021");
        }
        for (String text : List.of("Die Anmeldung muss ohne digitale Zertifikate funktionieren.",
                "Digital certificates are optional.", "The archive requires digital certificates.")) {
            assertThat(find(ACCESS + text, "CONTINUITY_ACCESS").candidates()).extracting(Binding::code).doesNotContain("CR-1021");
        }
    }

    @Test void recoveryCannotInventProcessBindingsOutsideTheSelectedBranches() {
        var recovery = find(RECOVERY, "SERVICE_RECOVERY");
        assertThat(recovery.status()).isEqualTo(Status.SUGGESTED);
        assertThat(recovery.candidates()).extracting(Binding::code).containsExactly("BP-1524", "IP-1418");
        assertThat(recovery.roles()).filteredOn(r -> r.reviewRole() != null).extracting(Role::id)
                .containsExactly("activationApproval", "verifiedReturn");
        var english = find("The incident manager approves activation of contingency mode. "
                + "After successful validation, the operations manager approves return to normal operations.", "SERVICE_RECOVERY");
        assertThat(english.candidates()).extracting(Binding::code).containsExactly("BP-1524");
        assertThat(matches(RECOVERY, Set.of("UA", "CR"), null)).filteredOn(m -> m.id().equals("SERVICE_RECOVERY"))
                .singleElement().satisfies(m -> {
                    assertThat(m.status()).isEqualTo(Status.INCOMPLETE);
                    assertThat(m.candidates()).isEmpty();
                    assertThat(m.references()).isEmpty();
                });
        assertThat(matches("Das Team plant eine Aktivierung der Benutzerkonten.", ROOTS, null)).isEmpty();
    }

    @Test void historicalWorkflowEditionsRemainReadableAndCannotClaimNewerFamilies() {
        var json = JsonMapper.builder().build();
        var access = find(ACCESS, "CONTINUITY_ACCESS");
        var v5 = json.writeValueAsString(access).replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v5");
        assertThat(json.writeValueAsString(json.readValue(v5, ArchitectureFragmentMatch.class))).isEqualTo(v5);
        var withService = find(ACCESS + "DNS ist erforderlich.", "CONTINUITY_ACCESS");
        var v6 = json.writeValueAsString(withService).replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v6");
        var restoredService = json.readValue(v6, ArchitectureFragmentMatch.class);
        assertThat(restoredService.supportsTechnicalProposals()).isTrue();
        assertThat(json.writeValueAsString(restoredService)).isEqualTo(v6);
        var collaboration = find("Das Intranet bietet einen Teamchat. Nur berechtigte Nutzer dürfen gemeinsame "
                + "Dokumente bearbeiten. DNS ist systemweit erforderlich.", "PROTECTED_COLLABORATION");
        assertThat(collaboration.roles()).anyMatch(role -> role.id().equals("nameResolution"));
        var mislabeledCollaboration = json.writeValueAsString(collaboration)
                .replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v6");
        assertThatThrownBy(() -> json.readValue(mislabeledCollaboration, ArchitectureFragmentMatch.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        var mislabeled = json.writeValueAsString(withService).replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v5");
        assertThatThrownBy(() -> json.readValue(mislabeled, ArchitectureFragmentMatch.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        var match = find(RECOVERY, "SERVICE_RECOVERY");
        var historical = json.writeValueAsString(match).replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v4");
        assertThatThrownBy(() -> json.readValue(historical, ArchitectureFragmentMatch.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        var job = find("A background worker retrieves jobs. An accepted job must survive a worker restart. "
                + "Job results must remain available.", "BACKGROUND_JOB");
        var old = json.writeValueAsString(job).replace(ArchitectureFragmentMatch.VERSION, "c3-fragments-v4");
        var restored = json.readValue(old, ArchitectureFragmentMatch.class);
        assertThat(restored.roles()).anyMatch(r -> "worker".equals(r.reviewRole()));
        assertThat(json.writeValueAsString(restored)).isEqualTo(old);
    }
}

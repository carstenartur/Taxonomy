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
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** True catalogue bindings, including types and UUIDs. No model predictions or network access. */
class ContinuityFragmentTest {
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final String HASH = "a".repeat(64);
    private static final Set<String> ROOTS = Set.of("UA", "CR", "IP", "BP");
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
                "Im Notbetrieb müssen berechtigte Nutzer eine neue Sitzung starten können. Der Identitätsdienst fällt aus.",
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

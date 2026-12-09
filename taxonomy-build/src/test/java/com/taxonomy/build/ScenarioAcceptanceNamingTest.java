package com.taxonomy.build;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ScenarioAcceptanceNamingTest {
    @Test void maintainedSurfacesUseNeutralNames() throws Exception {
        ScenarioAcceptanceNamingContract.verifyNames(root());
    }

    @Test void renamedAcceptanceStillSelectsAllTestsAndBothDocumentChecks() throws Exception {
        ScenarioAcceptanceNamingContract.verifyWiring(root());
    }

    @Test void rejectsEnglishAndGermanAudienceLabelsInMaintainedText() {
        for (String value : new String[]{"Civilian scenario", "CIVILIAN_TEST", "zivile Anwendung", "Ziviler Test"}) {
            assertTrue(ScenarioAcceptanceNamingContract.outdated("docs/en/USER_GUIDE.md", value), value);
        }
    }

    @Test void preservesOnlyTheExactOriginalCatalogueBinding() {
        String fixture = "taxonomy-app/src/test/resources/scenarios/flood-information.json";
        assertFalse(ScenarioAcceptanceNamingContract.outdated(fixture, "\"BR-1228\": \"Civilian Roles\""));
        assertTrue(ScenarioAcceptanceNamingContract.outdated(fixture, "\"title\": \"Civilian Roles\""));
        assertTrue(ScenarioAcceptanceNamingContract.outdated("docs/en/USER_GUIDE.md", "Civilian Roles"));
    }

    @Test void historicalLinkTargetsDoNotPermitNonNeutralCaptions() {
        assertFalse(ScenarioAcceptanceNamingContract.outdated("docs/testing/example.md", "[Historical evidence](../qa/civilian-acceptance-evidence.json)"));
        assertTrue(ScenarioAcceptanceNamingContract.outdated("docs/testing/example.md", "[Civilian workflow](../qa/civilian-acceptance-evidence.json)"));
    }

    @Test void referenceCataloguesPreserveSourceTitlesQuotesAndApplicabilityConditions() {
        String coverage = "taxonomy-knowledge/src/main/resources/data/catalogue-release-coverage-v1.json";
        String relationships = "taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json";
        assertFalse(ScenarioAcceptanceNamingContract.outdated(coverage, "NATO Civilian Personnel Regulations"));
        for (String text : new String[]{
                "management and employment of civilian and military human resources",
                "Der Auftrag umfasst die Gewinnung ziviler Beschäftigter.",
                "The assignment covers recruitment of civilian employees."}) {
            assertFalse(ScenarioAcceptanceNamingContract.outdated(relationships, text), text);
            assertTrue(ScenarioAcceptanceNamingContract.outdated("docs/en/USER_GUIDE.md", text), text);
            assertTrue(ScenarioAcceptanceNamingContract.outdated(
                    "taxonomy-app/src/main/resources/i18n/messages.properties", text), text);
        }
        assertTrue(ScenarioAcceptanceNamingContract.outdated(
                "taxonomy-knowledge/src/main/resources/data/product-settings.json", "Civilian application"));
    }

    private static Path root() {
        Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve(".mvn/verification-suites.json"))) root = root.getParent();
        if (root == null) throw new IllegalStateException("Taxonomy checkout not found");
        return root;
    }
}

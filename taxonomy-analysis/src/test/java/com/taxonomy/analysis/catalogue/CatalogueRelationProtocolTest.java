package com.taxonomy.analysis.catalogue;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.relations.CatalogueRelationCandidates.Pair;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dsl.model.CatalogueDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogueRelationProtocolTest {
    static final String REVISION = "04ab6889-1b6c-445c-8ee8-de2d2a097d36";
    static final String SOURCE_UUID = "4c37f47a-73e9-4b3c-bd1c-1b6874715376";
    static final String TARGET_UUID = "8124dff1-74fa-43b9-a946-77e142ff2ad8";
    static final String VALID = """
            {"decisions":[{"sourceCode":"UA-1","targetCode":"CR-1","outcome":"SUPPORTED","relationType":"USES",
            "evidence":[{"code":"UA-1","field":"descriptionEn","quote":"queries the audit log"},
                        {"code":"CR-1","field":"descriptionDe","quote":"stellt Audit-Protokolle bereit"}],
            "conditions":["Only when audit logging is enabled"],"rationale":"The client queries the log supplied by this service."}]}
            """;

    private final CatalogueRelationProtocol protocol = new CatalogueRelationProtocol(new ObjectMapper());
    private final List<RootCatalogueSnapshot> snapshots = snapshots(REVISION);
    private final List<Pair> batch = List.of(new Pair("UA-1", "CR-1", List.of("USES"), "f".repeat(64)));

    @Test
    void promptOffersBothLanguagesAndBothHierarchyPaths() {
        assertThat(protocol.prompt(snapshots, batch))
                .contains("Audit browser", "Audit-Browser", "queries the audit log", "fragt das Audit-Protokoll ab",
                        "Audit service", "Audit-Dienst", "supplies audit logs", "stellt Audit-Protokolle bereit",
                        "Client family", "Client-Familie", "Service family", "Dienstfamilie", "USES")
                .doesNotContain("tenant-secret", "branch-secret", "commit-secret");
    }

    @Test
    void parsesConditionAndLiteralBilingualEvidence() {
        var decision = protocol.parse(VALID, snapshots, batch).getFirst();
        assertThat(decision.relationType()).isEqualTo("USES");
        assertThat(decision.evidence()).containsExactly(
                new Evidence("UA-1", "descriptionEn", "queries the audit log"),
                new Evidence("CR-1", "descriptionDe", "stellt Audit-Protokolle bereit"));
        assertThat(decision.conditions()).containsExactly("Only when audit logging is enabled");
    }

    @Test
    void preservesBilingualEvidenceOfOppositionFromBothEndpoints() {
        var response = VALID.replace("\"SUPPORTED\"", "\"UNSUPPORTED\"").replace("\"USES\"", "null");
        var decision = protocol.parse(response, snapshots, batch).getFirst();
        assertThat(decision.outcome()).isEqualTo("UNSUPPORTED");
        assertThat(decision.evidence()).hasSize(2);
    }

    @Test
    void preservesDistinctConflictEvidenceFromTwoFieldsOfOneEndpoint() {
        var response = negative("SOURCE_CONFLICT", """
                {"code":"UA-1","field":"descriptionEn","quote":"queries the audit log"},
                {"code":"UA-1","field":"descriptionDe","quote":"fragt das Audit-Protokoll ab"}
                """);
        assertThat(protocol.parse(response, snapshots, batch).getFirst().evidence()).containsExactly(
                new Evidence("UA-1", "descriptionEn", "queries the audit log"),
                new Evidence("UA-1", "descriptionDe", "fragt das Audit-Protokoll ab"));
    }

    @Test
    void permitsInsufficiencyWithoutInventingEvidence() {
        var decision = protocol.parse(negative("INSUFFICIENT_EVIDENCE", ""), snapshots, batch).getFirst();
        assertThat(decision.outcome()).isEqualTo("INSUFFICIENT_EVIDENCE");
        assertThat(decision.evidence()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNSUPPORTED", "SOURCE_CONFLICT"})
    void rejectsNegativeClaimsWithOnlyOneExcerpt(String outcome) {
        var evidence = "{\"code\":\"UA-1\",\"field\":\"descriptionEn\",\"quote\":\"queries the audit log\"}";
        assertThatThrownBy(() -> protocol.parse(negative(outcome, evidence), snapshots, batch))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String negative(String outcome, String evidence) {
        return """
                {"decisions":[{"sourceCode":"UA-1","targetCode":"CR-1","outcome":"%s","relationType":null,
                "evidence":[%s],"conditions":[],"rationale":"The retained texts leave the link unresolved."}]}
                """.formatted(outcome, evidence);
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "unknown pair", "opposite direction", "hallucinated excerpt", "missing endpoint",
            "field mismatch", "duplicate key", "trailing response", "duplicate decision", "unsupported type",
            "wrong value type", "unexpected property", "blank condition"})
    void rejectsMalformedOrUngroundedResponses(String defect) {
        String response = switch (defect) {
            case "empty" -> "{\"decisions\":[]}";
            case "unknown pair" -> VALID.replace("UA-1", "UA-9");
            case "opposite direction" -> VALID.replace("UA-1", "_TEMP").replace("CR-1", "UA-1").replace("_TEMP", "CR-1");
            case "hallucinated excerpt" -> VALID.replace("queries the audit log", "must query the audit log");
            case "missing endpoint" -> VALID.replace("\"code\":\"CR-1\",\"field\":\"descriptionDe\",\"quote\":\"stellt Audit-Protokolle bereit\"",
                    "\"code\":\"UA-1\",\"field\":\"descriptionDe\",\"quote\":\"fragt das Audit-Protokoll ab\"");
            case "field mismatch" -> VALID.replace("descriptionDe", "descriptionEn");
            case "duplicate key" -> VALID.replace("\"outcome\":\"SUPPORTED\"", "\"outcome\":\"UNSUPPORTED\",\"outcome\":\"SUPPORTED\"");
            case "trailing response" -> VALID + "{}";
            case "duplicate decision" -> VALID.strip().replace("]}", "," + VALID.substring(14, VALID.lastIndexOf("]")) + "]}");
            case "unsupported type" -> VALID.replace("USES", "CONTAINS");
            case "wrong value type" -> VALID.replace("\"USES\"", "42");
            case "unexpected property" -> VALID.replace("\"outcome\":", "\"confidence\":0.99,\"outcome\":");
            case "blank condition" -> VALID.replace("Only when audit logging is enabled", " ");
            default -> throw new AssertionError(defect);
        };
        var offered = defect.equals("duplicate decision")
                ? List.of(batch.getFirst(), new Pair("UA", "CR-1", List.of("USES"), "e".repeat(64))) : batch;
        assertThatThrownBy(() -> protocol.parse(response, snapshots, offered)).isInstanceOf(IllegalArgumentException.class);
    }

    static List<RootCatalogueSnapshot> snapshots(String revision) {
        return snapshots(revision, "queries the audit log");
    }

    static List<RootCatalogueSnapshot> snapshots(String revision, String sourceDescription) {
        var definition = new CatalogueDefinition.Spec("fixture-v1", false, List.of(
                new CatalogueDefinition.Root("Applications", "UA", "UserApplication"),
                new CatalogueDefinition.Root("Services", "CR", "CoreService")),
                List.of(new CatalogueDefinition.Direction("UA", "USES", "CR")));
        return List.of(snapshot(definition, revision, "UA", "Client family", "Client-Familie", SOURCE_UUID,
                        "Audit browser", "Audit-Browser", sourceDescription, "fragt das Audit-Protokoll ab"),
                snapshot(definition, revision, "CR", "Service family", "Dienstfamilie", TARGET_UUID,
                        "Audit service", "Audit-Dienst", "supplies audit logs", "stellt Audit-Protokolle bereit"));
    }

    private static RootCatalogueSnapshot snapshot(CatalogueDefinition.Spec definition, String revision,
                                                  String root, String familyEn, String familyDe, String uuid,
                                                  String nameEn, String nameDe, String descriptionEn, String descriptionDe) {
        var metadata = new CatalogueOverlayService.NodeMetadata("CATEGORY", List.of(), 1, false, null);
        var nodes = List.of(
                new RootCatalogueSnapshot.Node(null, root, java.util.UUID.nameUUIDFromBytes(root.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(),
                        familyEn, familyDe, null, null, null, root, 0, null, null, null, null, null, null, metadata, false),
                new RootCatalogueSnapshot.Node(null, root + "-1", uuid, nameEn, nameDe, descriptionEn, descriptionDe,
                        root, root, 1, null, null, null, null, null, null, metadata, false));
        var input = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        return new RootCatalogueSnapshot(3, new CatalogueSourceIdentity("tenant-secret", null, "branch-secret", "commit-secret"),
                root, nodes, new CatalogueOverlayService.OverlayMetadata(false, "frozen", "fixture", "v1", null, 0),
                new CatalogueSourceJournal.Snapshot(revision, Instant.EPOCH, input, input, input), null, definition);
    }
}

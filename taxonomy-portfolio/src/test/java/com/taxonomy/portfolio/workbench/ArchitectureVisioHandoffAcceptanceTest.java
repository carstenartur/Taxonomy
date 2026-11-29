package com.taxonomy.portfolio.workbench;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.*;
import com.taxonomy.export.*;
import com.taxonomy.architecture.export.CanonicalDiagramExportService;
import com.taxonomy.portfolio.model.PortfolioTypes.*;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Real serializers behind the authorized snapshot boundary, without an analysis collaborator. */
class ArchitectureVisioHandoffAcceptanceTest {
    private static final WorkspaceContext CONTEXT = new WorkspaceContext("alice", "workspace-a", "reviewed", "repository-a");
    private static final Instant CREATED = Instant.parse("2026-09-08T10:00:00Z");
    private static final JsonMapper JSON = new JsonMapper();

    @Test void bundlePreservesExactAuthorityAndSafeHumanDecisions() throws Exception {
        var source = new FrozenWorkbench(projection());
        var service = service(source);
        var artifact = service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT);
        JsonNode manifest = JSON.readTree(entry(artifact.content(), "manifest.json"));
        JsonNode authority = manifest.at("/handoff/authority");
        assertEquals("repository-a", authority.at("/taxonomy.repositoryId/value").asText());
        assertEquals("workspace-a", authority.at("/taxonomy.workspaceId/value").asText());
        assertEquals("reviewed", authority.at("/taxonomy.branch/value").asText());
        assertEquals("abcdef1234567890", authority.at("/taxonomy.authoritativeCommit/value").asText());
        assertEquals("snapshot-965", authority.at("/taxonomy.snapshotId/value").asText());
        assertEquals("901", authority.at("/taxonomy.requirementVersionId/value").asText());
        assertEquals("catalogue-fingerprint", authority.at("/taxonomy.taxonomyFingerprint/value").asText());
        assertEquals(CREATED.toString(), authority.at("/taxonomy.generatedAt/value").asText());
        assertEquals("SOURCE_SNAPSHOT_CREATED_AT", authority.at("/taxonomy.timestampPolicy/value").asText());
        assertEquals(artifact.canonicalGraphSha256(), authority.at("/taxonomy.canonicalGraphSha256/value").asText());
        assertEquals(VisioHandoffProfile.ID, artifact.exporterProfile());
        assertEquals("application/zip", artifact.mediaType());
        assertTrue(artifact.fileName().endsWith(".visio.zip"));
        String data = manifest.toString();
        assertTrue(data.contains("CONFIRMED"));
        assertTrue(data.contains("Reviewed rationale"));
        assertTrue(data.contains("Approved evidence reference"));
        assertTrue(data.contains("ORIGINAL_PROVIDER_REASON_SENTINEL"));
        assertEquals("FROZEN_REQUIREMENT_SENTINEL", authority.at("/taxonomy.requirementText/value").asText());
        assertEquals("R90", authority.at("/taxonomy.requirementKey/value").asText());
        assertEquals("Requirement", authority.at("/taxonomy.requirementTitle/value").asText());
        assertEquals("Taxonomy Architecture Analyzer", authority.at("/taxonomy.generatorName/value").asText());
        assertEquals("alice", authority.at("/taxonomy.exportedBy/value").asText());
        assertEquals("1.5.3-test", authority.at("/taxonomy.generatorVersion/value").asText());
        assertEquals("version-author", authority.at("/taxonomy.requirementVersionCreatedBy/value").asText());
        assertEquals("2026-09-07T10:00:00Z", authority.at("/taxonomy.requirementVersionCreatedAt/value").asText());
        assertEquals("2026-10-27T12:34:56Z", authority.at("/taxonomy.exportedAt/value").asText());
        assertEquals("https://taxonomy.example/app/projects/42/requirements/90", authority.at("/taxonomy.requirementUrl/value").asText());
        assertFalse(authority.at("/taxonomy.exportedAt/value").asText().isBlank());
        assertFalse(data.contains("PRIVATE_WARNING_SENTINEL"));
        assertEquals(1, source.loads);
    }

    @Test void visioArchiMateAndBundleShareCanonicalSemanticAuthority() throws Exception {
        var source = new FrozenWorkbench(projection()); var service = service(source);
        var archimate = service.exportArchiMate(42L, "snapshot-965", "alice", CONTEXT);
        var vsdx = service.exportVisio(42L, "snapshot-965", "alice", CONTEXT);
        var bundle = service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT);
        assertEquals(archimate.canonicalGraphSha256(), vsdx.canonicalGraphSha256());
        assertEquals(vsdx.canonicalGraphSha256(), bundle.canonicalGraphSha256());
        assertArrayEquals(vsdx.content(), entry(bundle.content(), "diagram.vsdx"));
        assertEquals(vsdx.artifactSha256(), VisioHandoffProfile.sha256(vsdx.content()));
        assertArrayEquals(bundle.content(), service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT).content());
        assertEquals(4, source.loads);
    }

    @Test void unavailableHistoricalFieldsAreNamedAndNeverReplacedWithCurrentValues() {
        Projection p = projection();
        Projection legacy = new Projection(p.projectId(), p.projectKey(), p.projectTitle(), p.requirementId(), p.requirementKey(),
                p.requirementTitle(), p.requirementText(), p.snapshotId(), p.snapshotStatus(), p.snapshotCreatedAt(), p.provider(),
                p.modelName(), p.workspaceId(), p.branchName(), p.commitSha(), p.diagram(), p.scene(), p.elements(), p.relations(), p.warnings());
        var metadata = VisioSnapshotMetadata.from(legacy, legacy.diagram(), "graph-hash");
        assertFalse(metadata.document().containsKey("taxonomy.requirementVersionId"));
        assertTrue(metadata.losses().stream().anyMatch(loss -> loss.field().equals("requirementVersionId") && loss.kind().equals("OMITTED")));
        assertTrue(metadata.losses().stream().anyMatch(loss -> loss.field().equals("selectionProfileFingerprint")));
        assertFalse(metadata.document().containsKey("taxonomy.requirementVersionCreatedBy"));
        assertTrue(metadata.losses().stream().anyMatch(loss -> loss.field().equals("requirementVersionCreatedBy")));
        assertFalse(metadata.losses().stream().anyMatch(loss -> loss.field().equals("requirementText")));
    }

    @Test void retainedAssessmentIsVisibleInEachExchangeWithoutIntroducingModelElements() throws Exception {
        var known = new com.taxonomy.dto.AnalysisCoverage.NodeAssessment(com.taxonomy.dto.AnalysisCoverage.State.RELEVANT,
                85, 85, com.taxonomy.dto.AnalysisCoverage.Descendants.COMPLETE, null);
        var skipped = new com.taxonomy.dto.AnalysisCoverage.NodeAssessment(com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN,
                null, null, com.taxonomy.dto.AnalysisCoverage.Descendants.UNASSESSED, "NOT_VISITED_PARENT_EXCLUDED");
        var blocked = new com.taxonomy.dto.AnalysisCoverage.NodeAssessment(com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN,
                null, null, com.taxonomy.dto.AnalysisCoverage.Descendants.UNASSESSED, "BLOCKED_BY:BP");
        var coverage = new com.taxonomy.dto.AnalysisCoverage(Map.of("IP", known, "BP", blocked, "UA", skipped), 1, 2, 1);
        var source = new com.taxonomy.export.AnalysisDiagramSource("provider", "PARTIAL", "reviewed", null, coverage);
        var projected = projection(source);
        var service = service(new FrozenWorkbench(projected));
        byte[] xml = service.exportArchiMate(42L, "snapshot-965", "alice", CONTEXT).content();
        var document = com.taxonomy.archimate.exchange.ArchiMateSchema.parse(xml);
        var view = (org.w3c.dom.Element) document.getElementsByTagNameNS("*", "view").item(0);
        var namespace = com.taxonomy.archimate.exchange.ArchiMateSchema.NAMESPACE;
        for (var owner : List.of(document.getDocumentElement(), view)) {
            // Direct documentation is visible when the model or its diagram is selected in another tool.
            var doc = com.taxonomy.archimate.exchange.ArchiMateExchangeReader.child(owner, "documentation");
            assertEquals("de", doc.getAttributeNS(javax.xml.XMLConstants.XML_NS_URI, "lang"));
            assertTrue(doc.getTextContent().contains("Teilergebnis"));
            assertTrue(doc.getTextContent().contains("Bewertete Katalogelemente: 1 von 3"));
            assertTrue(doc.getTextContent().contains("Ohne Bewertung: 2"));
            assertTrue(doc.getTextContent().contains("Davon offen, blockiert oder fehlgeschlagen: 1"));
        }
        var imported = new com.taxonomy.archimate.exchange.ArchiMateExchangeReader().read(xml);
        assertEquals(2, imported.elements().size());
        assertEquals(1, imported.relationships().size());
        assertEquals(2, view.getElementsByTagNameNS(namespace, "node").getLength());
        var returnedXml = new String(xml, StandardCharsets.UTF_8)
                .replace("<documentation xml:lang=\"de\">", "<documentation>");
        var profile = new com.taxonomy.archimate.exchange.ArchiMateReturnProfile();
        var returnedModel = profile.read(xml, returnedXml.getBytes(StandardCharsets.UTF_8));
        assertEquals(1 + imported.views().size(), returnedModel.losses().stream()
                .filter(loss -> "ARCHI_DOCUMENTATION_LANGUAGE_OMITTED".equals(loss.kind())).count());
        var editedXml = returnedXml.replaceFirst("Teilergebnis", "Vollständig");
        assertThrows(IllegalArgumentException.class,
                () -> profile.read(xml, editedXml.getBytes(StandardCharsets.UTF_8)));
        var modified = com.taxonomy.archimate.exchange.ArchiMateExchangeReader.child(view, "documentation");
        modified.setTextContent("An independent note that cannot be reconstructed from retained data.");
        assertThrows(IllegalArgumentException.class, () -> new com.taxonomy.archimate.exchange.ArchiMateExchangeReader().read(document));
        var visio = service.exportVisio(42L, "snapshot-965", "alice", CONTEXT, java.util.Locale.ENGLISH);
        var overview = new String(entry(visio.content(), "visio/pages/page1.xml"), StandardCharsets.UTF_8);
        assertTrue(overview.contains("Analysis status: Partial result"));
        assertTrue(overview.contains("Unassessed: 2"));
        assertTrue(overview.contains("Of these, open, blocked or failed: 1"));
    }

    @Test void otherRepositoryAndUnexpectedSnapshotCannotProduceAnArtifact() {
        var service = service(new FrozenWorkbench(projection()));
        assertThrows(PortfolioException.class, () -> service.exportVisioBundle(42L, "snapshot-965", "alice",
                new WorkspaceContext("alice", "workspace-a", "reviewed", "repository-b")));
        assertThrows(PortfolioException.class, () -> service.exportVisioBundle(42L, "other-snapshot", "alice", CONTEXT));
    }

    @Test void recordedNeutralReasonsHaveTruthfulLossReportsInBothActualBundles() throws Exception {
        var source = new FrozenWorkbench(projectionWithRecordedReason("Recorded scoped relationship reason"));
        var service = service(source);
        var archimate = service.exportArchiMateBundle(42L, "snapshot-965", "alice", CONTEXT);
        var archimateManifest = JSON.readTree(entry(archimate.content(), "manifest.json"));
        var imported = new com.taxonomy.archimate.exchange.ArchiMateExchangeReader().read(entry(archimate.content(), "model.archimate.xml"));
        assertEquals("Recorded scoped relationship reason", imported.relationships().getFirst().properties()
                .get("taxonomy.provenance.presenceReason").value());
        assertEquals(source.value.elements().get("CP-1").presenceReason(),
                imported.elements().getFirst().properties().get("taxonomy.presenceReason").value());
        var visio = service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT);
        var visioManifest = JSON.readTree(entry(visio.content(), "manifest.json")).path("handoff");
        assertEquals("Recorded scoped relationship reason", visioManifest.at("/pages/0/relationships/0/properties/taxonomy.presenceReason/value").asText());
        for (var manifest : List.of(archimateManifest, visioManifest)) {
            boolean elementOmission = false, rawEvidencePolicy = false;
            for (var loss : manifest.path("losses")) {
                assertFalse(loss.path("scope").asText().equals("relationship") && loss.path("id").asText().equals("r-1")
                        && loss.path("field").asText().equals("presenceReason") && loss.path("kind").asText().equals("OMITTED"));
                if (loss.path("scope").asText().equals("element") && loss.path("field").asText().equals("presenceReason")) elementOmission = true;
                if (loss.path("field").asText().equals("sourceEvidence")) {
                    rawEvidencePolicy = loss.path("rationale").asText().contains("Raw model-level")
                            && loss.path("rationale").asText().contains("scoped relationship evidence");
                }
            }
            assertFalse(elementOmission, "Both formats retain recorded element explanations");
            assertTrue(rawEvidencePolicy, "Raw model evidence must remain distinguished from retained scoped relationship evidence");
        }
    }

    @Test void historicalReviewConfidenceRemainsAuthoritativeAndNeutralConfidenceIsSeparate() throws Exception {
        var service = service(new FrozenWorkbench(projectionWithRecordedReason("Recorded reason")));
        var bundle = service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT);
        var manifest = JSON.readTree(entry(bundle.content(), "manifest.json")).path("handoff");
        var properties = manifest.at("/pages/0/relationships/0/properties");
        assertEquals("0.9", properties.path("taxonomy.confidence").path("value").asText());
        assertEquals("0.42", properties.path("taxonomy.provenanceConfidence").path("value").asText());
        assertEquals("CONFIRMED", properties.path("taxonomy.reviewStatus").path("value").asText());
        assertEquals("alice", properties.path("taxonomy.decisionBy").path("value").asText());
        assertEquals("Reviewed relationship", properties.path("taxonomy.decisionRationale").path("value").asText());
        byte[] vsdx = entry(bundle.content(), "diagram.vsdx");
        String page = new String(entry(vsdx, "visio/pages/page1.xml"), StandardCharsets.UTF_8);
        assertTrue(page.contains("supplied review metadata remains authoritative"));
        assertFalse(page.contains("Human approval is not recorded"));
    }

    @Test void legacyRelationshipsStillReportUnavailablePresenceReasons() throws Exception {
        for (var projection : List.of(projection(), projectionWithRecordedReason(null))) {
            var service = service(new FrozenWorkbench(projection));
            var archimate = JSON.readTree(entry(service.exportArchiMateBundle(42L, "snapshot-965", "alice", CONTEXT).content(), "manifest.json"));
            var visio = JSON.readTree(entry(service.exportVisioBundle(42L, "snapshot-965", "alice", CONTEXT).content(), "manifest.json")).path("handoff");
            for (var manifest : List.of(archimate, visio)) {
                boolean omitted = false;
                for (var loss : manifest.path("losses")) if (loss.path("scope").asText().equals("relationship")
                        && loss.path("field").asText().equals("presenceReason") && loss.path("kind").asText().equals("OMITTED")) omitted = true;
                assertTrue(omitted);
            }
        }
    }

    private static Projection projectionWithRecordedReason(String reason) {
        var p = projection();
        var edge = p.diagram().edges().getFirst();
        var metadata = new DiagramRelationMetadata(42L, com.taxonomy.dto.RelationOrigin.LLM_SUPPORTED, .42,
                "Scoped relationship inclusion", "Recorded derivation", reason, null, List.of());
        var graph = new DiagramModel(p.diagram().title(), p.diagram().nodes(), List.of(new DiagramEdge(edge.id(),
                edge.sourceId(), edge.targetId(), edge.relationType(), edge.relevance(), edge.relationCategory(), metadata)), p.diagram().layout());
        return new Projection(p.projectId(), p.projectKey(), p.projectTitle(), p.requirementId(), p.requirementKey(),
                p.requirementTitle(), p.requirementText(), p.snapshotId(), p.snapshotStatus(), p.snapshotCreatedAt(), p.provider(),
                p.modelName(), p.workspaceId(), p.branchName(), p.commitSha(), graph, null, p.elements(), p.relations(), p.warnings(), p.exportProvenance());
    }

    private static ArchitectureSnapshotExportService service(FrozenWorkbench source) {
        return new ArchitectureSnapshotExportService(source, new CanonicalDiagramExportService(
                new VisioDiagramService(), new VisioPackageBuilder(), new ArchiMateDiagramService(), new ArchiMateXmlExporter()),
                new VisioExportContextService(null, "1.5.3-test",
                        "https://taxonomy.example/app", java.time.Clock.fixed(Instant.parse("2026-10-27T12:34:56Z"), java.time.ZoneOffset.UTC)));
    }

    private static Projection projection() {
        return projection(null);
    }

    private static Projection projection(com.taxonomy.export.AnalysisDiagramSource assessment) {
        DiagramModel graph = new DiagramModel("Reviewed architecture", List.of(
                new DiagramNode("CP-1", "Same name", "Capabilities", .9, true, 0, 2, true, null, false),
                new DiagramNode("CS-1", "Same name", "Core Services", .6, false, 1, 2, false, null, false)),
                List.of(new DiagramEdge("r-1", "CP-1", "CS-1", "SUPPORTS", .7, "trace")), new DiagramLayout("LR", false));
        var element = new ElementMetadata("CP-1", "Same name", "CP", 90, .9, .8, "HUMAN", "CP/CP-1",
                "ORIGINAL_PROVIDER_REASON_SENTINEL", true, ReviewStatus.CONFIRMED, ActionStatus.REUSE,
                "Approved evidence reference", "alice", CREATED, "Reviewed rationale");
        var relation = new RelationMetadata("CP-1", "CS-1", "SUPPORTS", "HUMAN", "trace", .7, .9,
                "ORIGINAL_PROVIDER_REASON_SENTINEL", ReviewStatus.CONFIRMED, "alice", CREATED, "Reviewed relationship");
        return new Projection(42L, "P42", "Project", 90L, "R90", "Requirement", "FROZEN_REQUIREMENT_SENTINEL",
                "snapshot-965", AnalysisStatus.SUCCESS, CREATED, "provider", "model", "workspace-a", "reviewed",
                "abcdef1234567890", graph, null, Map.of("CP-1", element), Map.of(relation.signature(), relation),
                List.of("PRIVATE_WARNING_SENTINEL"), new SnapshotProvenance(901L, "catalogue-fingerprint", "repository-a",
                        "version-author", Instant.parse("2026-09-07T10:00:00Z"), false,
                        assessment == null ? null : com.taxonomy.dto.AnalysisLanguage.GERMAN),
                null, null, Map.of(), assessment);
    }

    private static final class FrozenWorkbench extends ArchitectureWorkbenchService {
        private final Projection value;
        int loads;
        FrozenWorkbench(Projection value) { super(null, null, null, null, null, null); this.value = value; }
        @Override public Projection load(Long projectId, String snapshotId, String username, WorkspaceContext context) {
            loads++;
            if (!CONTEXT.equals(context) || !"alice".equals(username) || !Long.valueOf(42).equals(projectId)) {
                throw PortfolioException.conflict("Unauthorized coordinates");
            }
            return value;
        }
    }

    private static byte[] entry(byte[] zip, String name) throws Exception {
        try (var input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) if (entry.getName().equals(name)) return input.readAllBytes();
        }
        throw new AssertionError("Missing package entry " + name);
    }
}

package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.SequenceInputStream;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RetainedHierarchyReuseTest {
    private static final InputReference UNUSED = new InputReference(Use.NOT_USED, null, 0);
    private final CatalogueSourceJournal journal = mock(CatalogueSourceJournal.class);
    private final CatalogueSnapshotService captures = new CatalogueSnapshotService(null,
            new CatalogueOverlayService(new ObjectMapper(), new DefaultResourceLoader(), true, "unused"),
            CatalogueRuntimePolicy.fullCatalogue(), journal);

    @Test
    void catalogueOnlyCaptureUsesVerifiedBytesWithoutAnyNodeRepositoryOrArchitectureSource() throws Exception {
        var workbook = workbook("Retained title");
        var generation = generation(workbook, UNUSED);
        when(journal.current()).thenReturn(generation);
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        var result = captures.captureCatalogueOnly();
        assertThat(result).hasSize(8).allSatisfy(root -> {
            assertThat(root.catalogueProvenance()).isEqualTo(generation);
            assertThat(root.source().sourceCommit()).isEqualTo(generation.id());
            assertThat(root.source().workspaceId()).isNull();
        });
        assertThat(result.stream().flatMap(root -> root.nodes().stream()).map(RootCatalogueSnapshot.Node::nameEn))
                .contains("Retained title");
        when(journal.retainedWorkbook(reference(workbook))).thenThrow(new IOException("damaged source"));
        assertThatThrownBy(captures::captureCatalogueOnly).hasRootCauseMessage("damaged source");
    }

    @Test
    void sharedPreparationAlsoVerifiesTheRecordedRelationInputWhenHierarchyIsWarm() throws Exception {
        var workbook = workbook("Retained title");
        var relation = new InputReference(Use.PARSE_FAILED, "b".repeat(64), 23);
        var generation = new Snapshot(UUID.randomUUID().toString(), Instant.EPOCH, reference(workbook), UNUSED, relation);
        when(journal.current()).thenReturn(generation);
        when(journal.findRevision(generation.id())).thenReturn(Optional.of(generation));
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        captures.captureCatalogueOnly();
        doThrow(new IOException("damaged relation input")).when(journal).verifyRecordedInput(relation);
        assertThatThrownBy(captures::captureCatalogueOnly).hasRootCauseMessage("damaged relation input");
    }

    @Test
    void usesOriginalWorkbookRelationsWhenNoCsvWasApplied() throws Exception {
        var workbook = workbook("Historical capacity", true);
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        var generation = generation(workbook, UNUSED);
        var source = new CatalogueSourceIdentity("repo", "workspace", "branch", "commit");
        var archived = captures.captureRevision(source, generation.id(), Set.of("CP"));

        assertThat(captures.previewRelationships(archived)).containsExactly(
                new Relationship("CP-1", "CR-1", "REALIZES", "excel", null, false));
        verify(journal).retainedWorkbook(reference(workbook));
    }

    @Test
    void revalidatesTheAppliedCsvBeforeReusingItsParsedRelations() throws Exception {
        var workbook = workbook("Historical capacity");
        var csv = CatalogueSourceBytes.read(new ByteArrayInputStream("""
                SourceCode,TargetCode,RelationType,Description,SourceStandard,SourceReference,Confidence,SeedType,ReviewRequired,Status
                CP-1,CR-1,REALIZES,Example,NAF,NCV-2,0.8,FRAMEWORK_SEED,true,proposed
                """.getBytes(StandardCharsets.UTF_8)));
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        var generation = new Snapshot(UUID.randomUUID().toString(), Instant.EPOCH, reference(workbook), UNUSED, reference(csv));
        when(journal.findRevision(generation.id())).thenReturn(Optional.of(generation));
        when(journal.retainedInput(reference(csv))).thenReturn(csv);
        var source = new CatalogueSourceIdentity("repo", "workspace", "branch", "commit");
        var archived = captures.captureRevision(source, generation.id(), Set.of("CP"));

        assertThat(captures.previewRelationships(archived)).containsExactly(
                new Relationship("CP-1", "CR-1", "REALIZES", "csv-framework:NAF (NCV-2)", "proposed", false));
        when(journal.retainedInput(reference(csv))).thenThrow(new IOException("missing verified relations"));
        assertThatThrownBy(() -> captures.previewRelationships(archived)).hasRootCauseMessage("missing verified relations");
    }

    @Test
    void reusesOnlyVerifiedNodesAcrossSeparateSourcesAndRevisions() throws Exception {
        var workbook = retained("data/C3_Taxonomy_Catalogue_25AUG2025.xlsx");
        var patch = retained("data/nato-taxonomy.json");
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        when(journal.retainedInput(reference(patch))).thenReturn(patch);
        var old = generation(workbook, reference(patch));
        var latest = generation(workbook, reference(patch));
        var one = new CatalogueSourceIdentity("repo-1", "workspace-1", "old", "commit-1");
        var two = new CatalogueSourceIdentity("repo-2", "workspace-2", "new", "commit-2");
        var cp = captures.captureRevision(one, old.id(), Set.of("CP")).getFirst();
        var different = captures.captureRevision(two, latest.id(), Set.of("CP", "IP"));
        assertThat(different).extracting(RootCatalogueSnapshot::rootCode).containsExactly("CP", "IP");
        assertThat(different).allSatisfy(root -> {
            assertThat(root.source()).isEqualTo(two);
            assertThat(root.catalogueProvenance()).isEqualTo(latest);
        });
        assertThat(different.getFirst().nodes()).containsExactlyElementsOf(cp.nodes());
        assertThat(different.getFirst().nodes().getFirst()).as("immutable catalogue node reused across captures")
                .isSameAs(cp.nodes().getFirst());
        assertThat(cp.source()).isEqualTo(one);
        assertThat(cp.catalogueProvenance()).isEqualTo(old);
        assertThatThrownBy(() -> captures.captureRevision(two, latest.id(), Set.of("UNKNOWN")))
                .isInstanceOf(IllegalArgumentException.class);
        when(journal.retainedInput(reference(patch))).thenThrow(new IOException("missing verified overlay"));
        assertThatThrownBy(() -> captures.captureRevision(one, old.id(), Set.of("CP")))
                .hasRootCauseMessage("missing verified overlay");

        // A different, valid JSON encoding has a different retained digest.
        var changed = CatalogueSourceBytes.capture(() -> new SequenceInputStream(patch.openStream(),
                new ByteArrayInputStream(new byte[]{' '})));
        when(journal.retainedInput(reference(changed))).thenReturn(changed);
        var other = generation(workbook, reference(changed));
        var rebuilt = captures.captureRevision(two, other.id(), Set.of("CP")).getFirst();
        assertThat(rebuilt.overlayMetadata().sha256()).isEqualTo(changed.sha256());
        assertThat(rebuilt.nodes().getFirst()).isEqualTo(cp.nodes().getFirst()).isNotSameAs(cp.nodes().getFirst());
        when(journal.retainedWorkbook(reference(workbook))).thenThrow(new IOException("missing verified workbook"));
        assertThatThrownBy(() -> captures.captureRevision(two, other.id(), Set.of("CP")))
                .hasRootCauseMessage("missing verified workbook");
    }

    @Test
    void restoresAnOlderWorkbookAfterAnotherRevisionReplacesTheCachedHierarchy() throws Exception {
        var first = workbook("Historical capacity");
        var second = workbook("Revised capacity");
        var old = generation(first, UNUSED);
        var latest = generation(second, UNUSED);
        when(journal.retainedWorkbook(reference(first))).thenReturn(first);
        when(journal.retainedWorkbook(reference(second))).thenReturn(second);
        var source = new CatalogueSourceIdentity("repo", "workspace", "branch", "commit");
        var historical = captures.captureRevision(source, old.id(), Set.of("CP")).getFirst();
        assertThat(historical.nodes()).extracting(RootCatalogueSnapshot.Node::nameEn).contains("Historical capacity");
        assertThat(captures.captureRevision(source, latest.id(), Set.of("CP")).getFirst().nodes())
                .extracting(RootCatalogueSnapshot.Node::nameEn).contains("Revised capacity").doesNotContain("Historical capacity");
        var reopened = captures.captureRevision(source, old.id(), Set.of("CP")).getFirst();
        assertThat(reopened).isEqualTo(historical);
        assertThat(reopened.nodes().getFirst()).as("the historical hierarchy was evicted and rebuilt")
                .isNotSameAs(historical.nodes().getFirst());
    }

    private static CatalogueSourceBytes workbook(String title) throws IOException {
        return workbook(title, false);
    }

    private static CatalogueSourceBytes workbook(String title, boolean includeRelations) throws IOException {
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Capabilities");
            sheet.createRow(0).createCell(0).setCellValue("Page");
            var entry = sheet.createRow(1);
            entry.createCell(0).setCellValue("CP-1");
            entry.createCell(2).setCellValue(title);
            if (includeRelations) {
                var relations = book.createSheet("Relations");
                relations.createRow(0).createCell(0).setCellValue("SourceCode");
                var relation = relations.createRow(1);
                relation.createCell(0).setCellValue("CP-1");
                relation.createCell(1).setCellValue("CR-1");
                relation.createCell(2).setCellValue("REALIZES");
            }
            book.write(bytes);
            return CatalogueSourceBytes.read(new ByteArrayInputStream(bytes.toByteArray()));
        }
    }

    private Snapshot generation(CatalogueSourceBytes workbook, InputReference overlay) {
        var generation = new Snapshot(UUID.randomUUID().toString(), Instant.EPOCH, reference(workbook), overlay, UNUSED);
        when(journal.findRevision(generation.id())).thenReturn(Optional.of(generation));
        return generation;
    }

    private static InputReference reference(CatalogueSourceBytes bytes) {
        return new InputReference(Use.APPLIED, bytes.sha256(), bytes.length());
    }

    private static CatalogueSourceBytes retained(String path) throws IOException {
        return CatalogueSourceBytes.capture(new ClassPathResource(path)::getInputStream);
    }
}

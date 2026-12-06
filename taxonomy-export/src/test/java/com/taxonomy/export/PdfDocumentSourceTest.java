package com.taxonomy.export;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.CatalogueSourceUuids;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Result;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.identity.StableIdentityHash;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PdfDocumentSourceTest {
    @Test void includesOnlyAssessmentsFromTheExactRequirementAndSelectedGraph() {
        String original = "Die Leitung entscheidet.";
        var process = new Node("BP-A", "BP", "Entscheidung", "", false);
        var other = new Node("BP-B", "BP", "Weitere Entscheidung", "", false);
        var first = new Contribution(process, "Leitung", original, "");
        var second = new Contribution(other, "Dritter", original, "");
        var report = new RelationSearchReport(1, StableIdentityHash.sha256(original), "policy",
                List.of(new SourceAssessment(process, List.of(first), "", ""),
                        new SourceAssessment(other, List.of(second), "", "")),
                new Result(List.of(), List.of(), List.of(), 0, 0, 0), 0, 0, 0, List.of(), null);
        var register = RequirementEvidenceRegister.freeze(original, Map.of(), null, null);
        var scope = Set.of("BP-A");
        var source = ArchitecturePdfRenderer.DocumentSource.analysis("export-user", report, register, original, scope);
        assertThat(source.requirementEvidence()).isNotNull();
        assertThat(source.contributions()).containsOnlyKeys("BP-A");
        assertThat(source.contributions().get("BP-A")).containsExactly(first);
        var revised = ArchitecturePdfRenderer.DocumentSource.analysis("export-user", report, register, original + " Neu.", scope);
        assertThat(revised.requirementEvidence()).isNull();
        assertThat(revised.contributions()).isEmpty();
    }

    @Test void historicalLabelsUseTheOriginalRowAndRespectUserRenamesAndConflictingClaims() {
        var row = new TaxonomyNodeDto();
        row.setLevel(1); row.setCode("BP-1"); row.setTaxonomyRoot("BP");
        row.setNameEn("Award contract"); row.setNameDe("Auftrag vergeben");
        row.setUuid("ddea9967-6be5-48cd-a934-b1d900fae191");
        var element = new RequirementElementView();
        element.setNodeCode("BP-1"); element.setTaxonomySheet("BP"); element.setTitle("Award contract");
        var view = new RequirementArchitectureView(); view.setIncludedElements(List.of(element));
        var analysis = new AnalysisResult(); analysis.setArchitectureView(view);
        var retained = CatalogueSourceUuids.retainedRows(List.of(row));
        assertThat(AnalysisDiagramSource.from(analysis, retained).germanTitles()).containsEntry("BP-1", "Auftrag vergeben");
        element.setTitle("Bezirk entscheidet");
        assertThat(AnalysisDiagramSource.from(analysis, retained).germanTitles()).isEmpty();
        element.retainCatalogueTitles("Award contract", "Nicht derselbe Katalogeintrag");
        element.setTitle("Award contract"); element.setCatalogueUuid("31d0e755-4910-4d9f-bbcb-fd099969f5a0");
        assertThat(AnalysisDiagramSource.from(analysis, retained).germanTitles()).isEmpty();
    }
}

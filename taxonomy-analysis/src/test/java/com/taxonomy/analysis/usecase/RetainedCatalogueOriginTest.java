package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.TaxonomyNodeDto;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetainedCatalogueOriginTest {
    private static final String FIRST = "78505b43-d4b8-4d10-8546-b9ecc42f9803";
    private static final String SECOND = "ddbcd8b7-259e-4f4d-98fa-22e220dc5f34";

    @Test void oldSnapshotsRecoverOnlyTheOriginalUnambiguousRowsInEitherJsonOrder() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        String tree = """
                [{"code":"BP","level":0,"source":"Sheet heading","children":[
                  {"code":"BP-1489","level":3,"taxonomyRoot":"BP","uuid":"%s","source":"ITILv4, 5.2.15.1","reference":"ITIL 4"},
                  {"code":"BP-1000","level":1,"taxonomyRoot":"BP","reference":"Anlage 2"},
                  {"code":"BP-1001","level":1,"taxonomyRoot":"BP","source":"  "}
                ]}]
                """.formatted(FIRST);
        String view = """
                {"includedElements":[{"nodeCode":"BP-1489","taxonomySheet":"BP","catalogueUuid":"%s"},
                 {"nodeCode":"BP-1000","taxonomySheet":"BP"},{"nodeCode":"BP-1001"},{"nodeCode":"BP-1002"},
                 {"nodeCode":"BP-1489","taxonomySheet":"IP"},{"nodeCode":"BP-1489","catalogueUuid":"%s"},
                 {"nodeCode":"BP"},{"nodeCode":"missing","catalogueOrigin":{"source":"Stale source"}}]}
                """.formatted(FIRST, SECOND);
        String binding = """
                {"state":"MODEL_UNCOMMITTED","repositoryId":"repo","workspaceScopeKey":"ws","branch":"main",
                 "modelSource":"WORKSPACE_REVISION","modelSha256":"%s","catalogueRevision":"2026-01",
                 "scope":{"mode":"FULL"},"references":[],"rootCodes":["BP"],"briefFields":{},"excludedRelationTypes":[]}
                """.formatted("a".repeat(64));
        for (String json : List.of("{\"tree\":" + tree + ",\"modelBinding\":" + binding + ",\"architectureView\":" + view + "}",
                "{\"architectureView\":" + view + ",\"tree\":" + tree + ",\"modelBinding\":" + binding + "}")) {
            var result = mapper.readValue(json, AnalysisResult.class);
            var elements = result.getArchitectureView().getIncludedElements();
            assertEquals(new CatalogueElementOrigin("ITILv4, 5.2.15.1", "ITIL 4", "revision:2026-01"),
                    elements.get(0).getCatalogueOrigin());
            assertEquals(new CatalogueElementOrigin(null, "Anlage 2", "revision:2026-01"), elements.get(1).getCatalogueOrigin());
            elements.subList(2, elements.size()).forEach(element -> assertNull(element.getCatalogueOrigin()));
            assertFalse(mapper.writeValueAsString(elements.get(2)).contains("catalogueOrigin"));
        }
    }

    @Test void anEditionAloneCannotBecomeASourceInAClientDocument() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        var element = mapper.readValue("""
                {"nodeCode":"local","catalogueOrigin":{"source":"  ","edition":"revision:2026"}}
                """, RequirementElementView.class);
        assertNull(element.getCatalogueOrigin());
    }

    @Test void anExplicitConflictCannotBecomeACodeOnlyMatchAfterAnotherSave() {
        var row = new TaxonomyNodeDto();
        row.setCode("BP-1489");
        row.setUuid(FIRST);
        row.setLevel(3);
        row.setSource("ITILv4, 5.2.15.1");
        var graph = new RequirementArchitectureView();
        var element = new RequirementElementView();
        element.setNodeCode("BP-1489");
        element.setCatalogueUuid(SECOND);
        element.reconcileCatalogueUuid(FIRST);
        graph.setIncludedElements(List.of(element));
        var result = new AnalysisResult();
        result.setTree(List.of(row));
        result.setArchitectureView(graph);
        var json = new tools.jackson.databind.ObjectMapper();
        var reopened = json.readValue(json.writeValueAsString(result), AnalysisResult.class)
                .getArchitectureView().getIncludedElements().getFirst();
        assertNull(reopened.getCatalogueUuid());
        assertNull(reopened.getCatalogueOrigin());
        assertEquals(SECOND, reopened.claimedCatalogueUuid());
    }
}

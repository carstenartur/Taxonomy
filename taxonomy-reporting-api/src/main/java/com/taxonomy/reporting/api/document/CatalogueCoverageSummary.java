package com.taxonomy.reporting.api.document;

import com.taxonomy.dto.AnalysisCoverage;

/** Format-independent catalogue coverage statements for reports and their delivery summaries. */
public final class CatalogueCoverageSummary {
    private CatalogueCoverageSummary() {}

    public static String compact(AnalysisCoverage coverage, boolean german) {
        String pattern = german
                ? "Katalogumfang · %d von %d bewertet · %d ohne eigene Bewertung · davon %d offen oder blockiert."
                : "Catalogue scope · %d of %d assessed · %d without an individual assessment · of those, %d open or blocked.";
        return pattern.formatted(coverage.assessedNodes(), coverage.nodes().size(), coverage.unknownNodes(),
                coverage.failedOrBlockedNodes());
    }

    public static String recordedScoresWithoutCatalogueScope(int scored, boolean german) {
        return (german ? "Katalogelemente mit gespeicherter Bewertung: %d. Der damalige Gesamtumfang ist nicht dokumentiert."
                : "Catalogue elements with a recorded score: %d. The original catalogue size was not recorded.").formatted(scored);
    }
}

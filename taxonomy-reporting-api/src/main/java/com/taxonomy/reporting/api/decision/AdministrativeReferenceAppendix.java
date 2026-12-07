package com.taxonomy.reporting.api.decision;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dto.AnalysisResult;
import java.util.List;
import java.util.Objects;

/** Reference evidence for the original requirement, including when only selected C3 roots are displayed. */
public record AdministrativeReferenceAppendix(String catalogueRevision, List<Entry> sources) {

    public AdministrativeReferenceAppendix {
        Objects.requireNonNull(AdministrativeSourceMatch.checkRevision(catalogueRevision));
        sources = List.copyOf(sources);
    }

    /** The report exports bibliographic details independently of editorial crosswalks in the source catalogue. */
    public record Entry(String scheme, String externalId, String title, AdministrativeSourceMatch.Kind kind,
            String publisher, String jurisdiction, String sourceUri, String version, String releaseStatus,
            String sourceSha256, List<String> matchedTerms,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            AdministrativeSourceMatch.ModelExcerpt model) {
        public Entry {
            matchedTerms = List.copyOf(matchedTerms);
        }

        private static Entry from(AdministrativeSourceMatch match) {
            var source = match.source();
            return new Entry(source.scheme(), source.externalId(), source.title(), source.kind(), source.publisher(),
                    source.jurisdiction(), source.sourceUri(), source.version(), source.releaseStatus(),
                    source.sourceSha256(), match.matchedTerms(), source.model());
        }
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String getEvidenceScope() {
        return "REQUIREMENT_CONTEXT";
    }

    public static AdministrativeReferenceAppendix frozen(AnalysisResult result) {
        String revision = result.getAnalysisScope().publicAdministrationRevision();
        if (revision == null) return null;
        return new AdministrativeReferenceAppendix(revision,
                result.getAdministrativeSources().stream().map(Entry::from).toList());
    }
}

package com.taxonomy.export;

import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.visio.converter.VisioPropertyLabels;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Property names shared by editable architecture handoffs. Values come from the element's frozen catalogue row. */
public final class CatalogueExportProperties {
    private CatalogueExportProperties() { }

    public static Map<String, String> from(CatalogueElementOrigin origin) {
        if (origin == null) return Map.of();
        var values = new LinkedHashMap<String, String>();
        if (origin.source() != null) values.put("taxonomy.catalogueSource", origin.source());
        if (origin.reference() != null) values.put("taxonomy.catalogueReference", origin.reference());
        if (origin.edition() != null) values.put("taxonomy.catalogueEdition", origin.edition());
        return values;
    }

    static Map<String, String> proposal(DiagramNode.FragmentProposal proposal) {
        if (proposal == null) return Map.of();
        var values = new LinkedHashMap<String, String>();
        values.put("taxonomy.provenance.origin", NodeOrigin.FRAGMENT_PROPOSAL.name());
        if (proposal.includedBecause() != null) values.put("taxonomy.provenance.includedBecause", proposal.includedBecause());
        if (proposal.presenceReason() != null) values.put("taxonomy.provenance.presenceReason", proposal.presenceReason());
        return values;
    }

    static List<String> lines(CatalogueElementOrigin origin, DiagramLanguage language) {
        return from(origin).entrySet().stream().map(entry ->
                VisioPropertyLabels.label(entry.getKey(), language.german()) + ": " + entry.getValue()).toList();
    }
}

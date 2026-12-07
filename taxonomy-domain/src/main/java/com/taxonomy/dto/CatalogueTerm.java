package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Wording retained from one catalogue row and the curated aliases admitted for that edition. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CatalogueTerm(String nameEn, String nameDe, String descriptionEn, String descriptionDe,
                            List<String> aliasesEn, List<String> aliasesDe) {
    public CatalogueTerm {
        aliasesEn = clean(aliasesEn);
        aliasesDe = clean(aliasesDe);
    }

    private static List<String> clean(List<String> values) {
        return values == null ? List.of() : values.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
    }

    public String name(boolean german) { return german ? nameDe : nameEn; }
    /** A translated catalogue title is appropriate only when the model still uses that catalogue's title. */
    public static String displayLabel(String label, CatalogueTerm term, boolean german) {
        if (term == null || label == null || !label.equals(term.name(!german))) return label;
        String translated = term.name(german);
        return translated == null || translated.isBlank() ? label : translated;
    }
    public String description(boolean german) { return german ? descriptionDe : descriptionEn; }
    public List<String> aliases(boolean german) { return german ? aliasesDe : aliasesEn; }

    public boolean hasExplanation(boolean german) {
        return description(german) != null && !description(german).isBlank() || !aliases(german).isEmpty();
    }

    public static CatalogueTerm described(String en, String de, String descriptionEn, String descriptionDe) {
        if ((descriptionEn == null || descriptionEn.isBlank()) && (descriptionDe == null || descriptionDe.isBlank())) return null;
        return new CatalogueTerm(en, de, descriptionEn, descriptionDe, List.of(), List.of());
    }

    public static CatalogueTerm from(TaxonomyNodeDto row) {
        if (row == null) return null;
        var term = new CatalogueTerm(row.getNameEn(), row.getNameDe(), row.getDescriptionEn(), row.getDescriptionDe(),
                row.getCatalogueAliasesEn(), row.getCatalogueAliasesDe());
        return term.hasExplanation(true) || term.hasExplanation(false) ? term : null;
    }
}

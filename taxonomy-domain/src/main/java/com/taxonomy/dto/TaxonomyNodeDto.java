package com.taxonomy.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class TaxonomyNodeDto {

    private Long id;
    private String code;
    private String uuid;
    private String nameEn;
    private String nameDe;
    private String descriptionEn;
    private String descriptionDe;
    private List<String> catalogueAliasesEn = List.of();
    private List<String> catalogueAliasesDe = List.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<String> getCatalogueAliasesEn() { return catalogueAliasesEn; }
    public void setCatalogueAliasesEn(List<String> values) { catalogueAliasesEn = values == null ? List.of() : List.copyOf(values); }
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<String> getCatalogueAliasesDe() { return catalogueAliasesDe; }
    public void setCatalogueAliasesDe(List<String> values) { catalogueAliasesDe = values == null ? List.of() : List.copyOf(values); }
    private String parentCode;
    private String taxonomyRoot;
    private int level;
    private String dataset;
    private String externalId;
    private String source;
    private String reference;
    private Integer sortOrder;
    private String state;
    private String analysisRole = "CATEGORY";
    private List<String> secondaryClassificationCodes = new ArrayList<>();
    private Double classificationConfidence;
    private boolean classificationReviewRequired;
    private String classificationJustification;
    private List<TaxonomyNodeDto> children = new ArrayList<>();
    private Double matchPercentage;
    private List<TaxonomyRelationDto> outgoingRelations = new ArrayList<>();
    private List<TaxonomyRelationDto> incomingRelations = new ArrayList<>();

    public TaxonomyNodeDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getUuid() { return uuid; }
    public void setUuid(String uuid) { this.uuid = uuid; }

    public String getNameEn() { return nameEn; }
    public void setNameEn(String nameEn) { this.nameEn = nameEn; }

    public String getNameDe() { return nameDe; }
    public void setNameDe(String nameDe) { this.nameDe = nameDe; }

    /** Backward-compatible getter; returns the English name. */
    public String getName() { return nameEn; }

    public String getDescriptionEn() { return descriptionEn; }
    public void setDescriptionEn(String descriptionEn) { this.descriptionEn = descriptionEn; }

    public String getDescriptionDe() { return descriptionDe; }
    public void setDescriptionDe(String descriptionDe) { this.descriptionDe = descriptionDe; }

    /** Backward-compatible getter; returns the English description. */
    public String getDescription() { return descriptionEn; }

    public String getParentCode() { return parentCode; }
    public void setParentCode(String parentCode) { this.parentCode = parentCode; }

    public String getTaxonomyRoot() { return taxonomyRoot; }
    public void setTaxonomyRoot(String taxonomyRoot) { this.taxonomyRoot = taxonomyRoot; }

    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = level; }

    /**
     * Read-only presentation metadata for a sub-taxonomy's navigation container.
     * The original catalogue hierarchy and analysis role retain their own semantics.
     */
    public boolean isTaxonomyContainer() {
        return code != null && !code.isBlank() && code.equals(taxonomyRoot)
                && level == 0 && (parentCode == null || parentCode.isBlank());
    }

    /** Uses retained structure to recognize an original area wrapper without consulting the current catalogue. */
    public boolean architectureNavigationOnly(TaxonomyNodeDto retainedParent) {
        if (isTaxonomyContainer()) return true;
        return code != null && "CATEGORY".equals(analysisRole)
                && retainedParent != null && retainedParent.isTaxonomyContainer()
                && Objects.equals(retainedParent.code, parentCode) && Objects.equals(retainedParent.code, taxonomyRoot)
                && children != null && children.stream().anyMatch(child -> child != null
                        && Objects.equals(child.parentCode, code) && Objects.equals(child.taxonomyRoot, taxonomyRoot)
                        && "CATEGORY".equals(child.analysisRole));
    }

    public String getDataset() { return dataset; }
    public void setDataset(String dataset) { this.dataset = dataset; }

    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public String getAnalysisRole() { return analysisRole; }
    public void setAnalysisRole(String analysisRole) { this.analysisRole = analysisRole; }

    public List<String> getSecondaryClassificationCodes() { return secondaryClassificationCodes; }
    public void setSecondaryClassificationCodes(List<String> secondaryClassificationCodes) {
        this.secondaryClassificationCodes = secondaryClassificationCodes != null
                ? secondaryClassificationCodes : new ArrayList<>();
    }

    public Double getClassificationConfidence() { return classificationConfidence; }
    public void setClassificationConfidence(Double classificationConfidence) {
        this.classificationConfidence = classificationConfidence;
    }

    public boolean isClassificationReviewRequired() { return classificationReviewRequired; }
    public void setClassificationReviewRequired(boolean classificationReviewRequired) {
        this.classificationReviewRequired = classificationReviewRequired;
    }

    public String getClassificationJustification() { return classificationJustification; }
    public void setClassificationJustification(String classificationJustification) {
        this.classificationJustification = classificationJustification;
    }

    public List<TaxonomyNodeDto> getChildren() { return children; }
    public void setChildren(List<TaxonomyNodeDto> children) { this.children = children; }

    public Double getMatchPercentage() { return matchPercentage; }
    public void setMatchPercentage(Number matchPercentage) { this.matchPercentage = matchPercentage == null ? null : AnalysisPercentages.require(matchPercentage); }

    public List<TaxonomyRelationDto> getOutgoingRelations() { return outgoingRelations; }
    public void setOutgoingRelations(List<TaxonomyRelationDto> outgoingRelations) { this.outgoingRelations = outgoingRelations; }

    public List<TaxonomyRelationDto> getIncomingRelations() { return incomingRelations; }
    public void setIncomingRelations(List<TaxonomyRelationDto> incomingRelations) { this.incomingRelations = incomingRelations; }
}

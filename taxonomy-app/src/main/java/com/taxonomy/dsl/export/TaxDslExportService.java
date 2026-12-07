package com.taxonomy.dsl.export;

import com.taxonomy.dsl.mapper.ModelToAstMapper;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.model.*;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.model.TaxonomyRelation;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.repository.TaxonomyRelationRepository;
import com.taxonomy.workspace.service.ProjectCatalogueSeed;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import com.taxonomy.dsl.model.ArchitectureElement;
import com.taxonomy.dsl.model.ArchitectureRelation;
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;

/**
 * Exports the current architecture state (taxonomy nodes and relations)
 * as DSL text.
 */
@Service
public class TaxDslExportService implements ProjectCatalogueSeed {

    private final CatalogueSourceJournal catalogueSources;
    private final RetainedCatalogueDefinitions definitions;
    private final TaxonomyNodeRepository nodeRepository;
    private final TaxonomyRelationRepository relationRepository;
    private final @Nullable ProjectDataSeed projectData;
    private final ModelToAstMapper modelToAstMapper = new ModelToAstMapper();
    private final TaxDslSerializer serializer = new TaxDslSerializer();

    public TaxDslExportService(TaxonomyNodeRepository nodeRepository,
                               TaxonomyRelationRepository relationRepository,
                               CatalogueSourceJournal catalogueSources) {
        this(nodeRepository, relationRepository, catalogueSources, new RetainedCatalogueDefinitions(catalogueSources));
    }

    public TaxDslExportService(TaxonomyNodeRepository nodeRepository, TaxonomyRelationRepository relationRepository,
                               CatalogueSourceJournal catalogueSources, RetainedCatalogueDefinitions definitions) {
        this(nodeRepository, relationRepository, catalogueSources, definitions, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TaxDslExportService(TaxonomyNodeRepository nodeRepository, TaxonomyRelationRepository relationRepository,
                               CatalogueSourceJournal catalogueSources, RetainedCatalogueDefinitions definitions,
                               @Nullable ProjectDataSeed projectData) {
        this.definitions = definitions;
        this.catalogueSources = catalogueSources;
        this.nodeRepository = nodeRepository;
        this.relationRepository = relationRepository;
        this.projectData = projectData;
    }

    @Override public List<Choice> choices() {
        return projectData == null ? ProjectCatalogueSeed.super.choices() : projectData.choices();
    }

    @Override @Transactional
    public String newProject(String namespace, String provider) {
        if (projectData == null || provider == null) return ProjectCatalogueSeed.super.newProject(namespace, provider);
        var current = catalogueSources.lockForCapture();
        return projectData.initial(namespace, provider, UUID.fromString(current.id()), definitions::forRevision);
    }

    /** A new project begins with a pinned source and zero adopted architecture objects. */
    @Transactional
    public String newProject(String namespace) {
        var generation = catalogueSources.lockForCapture();
        return ProjectCatalogue.initial(namespace, UUID.fromString(generation.id()));
    }

    /**
     * Export the complete current architecture as a single DSL document.
     *
     * @param namespace the namespace for the meta block
     * @return serialized DSL text
     */
    @Transactional
    public String exportAll(String namespace) {
        var source = catalogueSources.lockForCapture();
        CanonicalArchitectureModel model = buildCanonicalModel(definitions.forGeneration(source));
        model.setCatalogueRevision(source.id());
        var doc = modelToAstMapper.toDocument(model, namespace);
        return serializer.serialize(doc);
    }

    /**
     * Build a canonical architecture model from the current database state.
     */
    @Transactional(readOnly = true)
    public CanonicalArchitectureModel buildCanonicalModel() {
        return buildCanonicalModel(definitions.current());
    }

    private CanonicalArchitectureModel buildCanonicalModel(CatalogueDefinition definition) {
        CanonicalArchitectureModel model = new CanonicalArchitectureModel();

        // Export all non-root taxonomy nodes as elements
        List<TaxonomyNode> allNodes = nodeRepository.findAll();
        Set<String> virtualRoots = new HashSet<>();
        Set<String> elementIds = new HashSet<>();
        for (TaxonomyNode node : allNodes) {
            if (node.getLevel() == 0) virtualRoots.add(node.getCode());
            if (node.getLevel() > 0) { // Skip virtual root nodes
                ArchitectureElement el = new ArchitectureElement();
                el.setId(node.getCode());
                String type = definition.typeFor(node.getTaxonomyRoot());
                if (type == null) throw new IllegalStateException("Catalogue node has no declared type: " + node.getCode());
                el.setType(type);
                el.setTitle(node.getNameEn());
                el.setDescription(node.getDescriptionEn());
                el.setTaxonomy(node.getTaxonomyRoot());
                var reference = CatalogueReference.from(node.getUuid(), node.getNameEn(), node.getNameDe(),
                        node.getSource(), node.getReference(), null);
                reference = CatalogueReference.withTerm(reference, com.taxonomy.export.CatalogueTermJson.write(
                        com.taxonomy.dto.CatalogueTerm.described(node.getNameEn(), node.getNameDe(), node.getDescriptionEn(), node.getDescriptionDe())));
                if (reference != null) reference.writeTo(el.getExtensions());
                if (node.getParentCode() != null) el.getExtensions().put("x-catalogue-parent", node.getParentCode());
                if (node.getSortOrder() != null) el.getExtensions().put("x-catalogue-order", node.getSortOrder().toString());
                model.getElements().add(el);
                elementIds.add(node.getCode());
            }
        }

        // Category-root templates stay in the catalogue; they are not accepted
        // relationships between architecture instances. Never synthesize virtual
        // components just to make those templates exportable.
        List<TaxonomyRelation> allRelations = relationRepository.findAll();
        for (TaxonomyRelation rel : allRelations) {
            String sourceId = rel.getSourceNode().getCode();
            String targetId = rel.getTargetNode().getCode();
            if (virtualRoots.contains(sourceId) || virtualRoots.contains(targetId)) continue;
            if (!elementIds.contains(sourceId) || !elementIds.contains(targetId)) {
                throw new IllegalStateException("Concrete catalogue relation has an absent endpoint: "
                        + sourceId + " -> " + targetId);
            }
            ArchitectureRelation archRel = new ArchitectureRelation();
            archRel.setSourceId(sourceId);
            archRel.setRelationType(rel.getRelationType().name());
            archRel.setTargetId(targetId);
            archRel.setStatus("accepted");
            archRel.setProvenance(rel.getProvenance());
            model.getRelations().add(archRel);
        }

        return model;
    }
}

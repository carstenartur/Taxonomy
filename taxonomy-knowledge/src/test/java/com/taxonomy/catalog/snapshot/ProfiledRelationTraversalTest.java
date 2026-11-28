package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.model.TaxonomyRelation;
import com.taxonomy.catalog.repository.TaxonomyRelationRepository;
import com.taxonomy.catalog.service.RelevancePropagationService;
import com.taxonomy.catalog.service.TaxonomyRelationService;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.service.AdmittedRelationRules;
import com.taxonomy.relations.service.RelationTraversalService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProfiledRelationTraversalTest {

    @Test
    void aStoredBidirectionalFlagCannotPropagateTheEdgeBackwardOrRepairAnInvalidOrientation() {
        var relations = mock(TaxonomyRelationRepository.class);
        var traversal = new RelationTraversalService(relations, new TaxonomyRelationService(relations, null, null));
        var propagation = new RelevancePropagationService(traversal);
        // Both identifiers deliberately suggest the opposite root.
        String capability = "CR-looking-capability";
        String service = "CP-looking-service";
        var legal = relation(capability, service);
        var reversed = relation(service, capability);
        when(relations.findByRelationTypeIn(anyList())).thenReturn(List.of(legal, reversed));
        when(relations.findBySourceNodeCodeAndRelationTypeIn(eq(capability), anyList())).thenReturn(List.of(legal));
        when(relations.findByTargetNodeCodeAndRelationTypeIn(eq(capability), anyList())).thenReturn(List.of(reversed));
        when(relations.findBySourceNodeCodeAndRelationTypeIn(eq(service), anyList())).thenReturn(List.of(reversed));
        when(relations.findByTargetNodeCodeAndRelationTypeIn(eq(service), anyList())).thenReturn(List.of(legal));
        // This opaque leaf can inherit its real CP root's legal edge.
        when(relations.findBySourceNodeCodeAndRelationTypeIn(eq("CP"), anyList()))
                .thenReturn(List.of(relation("CP", service)));

        var frozen = mock(FrozenCatalogueView.class);
        when(frozen.definition()).thenReturn(CatalogueDefinition.standard());
        when(frozen.rootOf(capability)).thenReturn("CP");
        when(frozen.rootOf(service)).thenReturn("CR");
        when(frozen.rootOf("leaf")).thenReturn("CP");
        when(frozen.rootOf("CP")).thenReturn("CP");
        var binding = mock(AnalysisModelBinding.class);
        when(binding.references()).thenReturn(List.of(new AnalysisModelBinding.Reference("rule", "source", "version",
                "section", Map.of("role", "binding", "scope", "architecture", "edition", "2026.05",
                "section", "C1-S1", "rule", AdmbwFffmlvProfile.ID))));
        try (var snapshot = FrozenCatalogueContext.bind(frozen); var profile = AdmittedRelationRules.open(binding)) {
            assertThat(traversal.getAllTraversableRelations()).singleElement().satisfies(edge -> {
                assertThat(edge.getSourceCode()).isEqualTo(capability);
                assertThat(edge.getTargetCode()).isEqualTo(service);
                assertThat(edge.isBidirectional()).isFalse();
            });
            assertThat(propagation.propagate(Map.of(capability, 1d)).getRelevanceMap()).containsKey(service);
            assertThat(propagation.propagate(Map.of(service, 1d)).getRelevanceMap()).containsOnlyKeys(service);
            assertThat(propagation.propagate(Map.of("leaf", 1d)).getRelevanceMap()).containsKey(service);
        }
        assertThat(traversal.getAllTraversableRelations()).hasSize(2).allMatch(edge -> edge.isBidirectional());
        assertThat(legal.isBidirectional()).isTrue();
    }

    private static TaxonomyRelation relation(String source, String target) {
        var relation = new TaxonomyRelation();
        var client = new TaxonomyNode();
        client.setCode(source);
        var supplier = new TaxonomyNode();
        supplier.setCode(target);
        relation.setSourceNode(client);
        relation.setTargetNode(supplier);
        relation.setRelationType(RelationType.REALIZES);
        relation.setBidirectional(true);
        return relation;
    }
}

package com.taxonomy.interop;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.exchange.ArchiMateExchangeCodec;
import com.taxonomy.extension.api.integration.IntegrationContracts.ArtifactKind;
import com.taxonomy.extension.api.integration.IntegrationContracts.Relation;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureFragmentReferenceModelTest {
    private static List<String> meaning(Relation relation) {
        return List.of(relation.id(), relation.source(), relation.target(), relation.type(),
                relation.extensions().get("canonicalType"), relation.extensions().getOrDefault("accessType", ""));
    }

    @Test
    void everyCurrentFragmentOffersAnEditableReferenceWithIndependentIdentities() throws Exception {
        var codec = new ArchiMateExchangeCodec();
        var allIdentifiers = new HashSet<String>();
        for (var fragment : ArchitectureFragmentMatch.CURRENT_IDS) {
            var path = "/static/architecture-fragments/" + ArchitectureFragmentMatch.VERSION + "/" + fragment + ".xml";
            try (var input = getClass().getResourceAsStream(path)) {
                assertThat(input).as(path).isNotNull();
                var model = codec.read(input.readAllBytes(), null, true);
                assertThat(model.losses()).as(fragment).isEmpty();
                var elements = model.artifacts().stream().filter(a -> a.kind() == ArtifactKind.ELEMENT)
                        .map(a -> a.id()).toList();
                assertThat(elements).hasSize(4);
                assertThat(model.artifacts()).filteredOn(a -> a.kind() == ArtifactKind.VIEW).hasSize(1);
                assertThat(model.placements()).extracting(p -> p.artifactId()).containsExactlyInAnyOrderElementsOf(elements);
                assertThat(model.relations()).hasSize(fragment.equals("EVIDENCE_ASSIGNMENT") ? 4 : 3);
                for (var relation : model.relations()) {
                    assertThat(elements).contains(relation.source(), relation.target());
                    assertThat(relation.source()).isNotEqualTo(relation.target());
                }
                for (var artifact : model.artifacts()) assertThat(allIdentifiers.add(artifact.id())).isTrue();
                for (var relation : model.relations()) assertThat(allIdentifiers.add(relation.id())).isTrue();
                var returned = codec.read(codec.write(model), null, true);
                assertThat(returned.losses()).isEmpty();
                assertThat(returned.relations()).extracting(ArchitectureFragmentReferenceModelTest::meaning)
                        .containsExactlyInAnyOrderElementsOf(model.relations().stream()
                                .map(ArchitectureFragmentReferenceModelTest::meaning).toList());
                assertThat(returned.placements()).usingRecursiveFieldByFieldElementComparatorOnFields(
                        "id", "containerId", "parentId", "artifactId").containsExactlyInAnyOrderElementsOf(model.placements());
            }
        }
    }
}

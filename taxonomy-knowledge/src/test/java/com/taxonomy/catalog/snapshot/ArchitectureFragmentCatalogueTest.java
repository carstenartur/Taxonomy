package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.snapshot.ArchitectureFragmentCatalogue.CitationRules;
import com.taxonomy.catalog.snapshot.ArchitectureFragmentCatalogue.Definition;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArchitectureFragmentCatalogueTest {
    private static final Map<String, Definition> DEFINITIONS = ArchitectureFragmentCatalogue.load().definitions().stream()
            .collect(Collectors.toMap(Definition::id, Function.identity()));

    @Test void reusedServicesShareTheCompiledSlotAndRespectTheDeclaredScope() {
        var access = DEFINITIONS.get("CONTINUITY_ACCESS");
        var collaboration = DEFINITIONS.get("PROTECTED_COLLABORATION");
        assertThat(collaboration.systemScopeOnly()).containsExactlyInAnyOrder("dataStorage", "nameResolution");
        assertThat(collaboration.services()).hasSize(2).allSatisfy(slot -> {
            assertThat(slot).isSameAs(access.services().stream().filter(s -> slot.id().equals(s.id())).findFirst().orElseThrow());
            assertThat(collaboration.bindings()).contains(access.bindings().stream()
                    .filter(binding -> binding.role().equals(slot.id())).findFirst().orElseThrow());
        });
        assertThat(ArchitectureFragmentMatch.serviceRoles(ArchitectureFragmentMatch.SERVICE_EDITION, collaboration.id())).isEmpty();
    }

    @Test void actionSelectionIsRoleDrivenAndRejectsUnknownOrDerivedRoles() {
        var procurement = DEFINITIONS.get("PROCUREMENT_AWARD");
        var actions = new CitationRules("committee", "draft", Map.of("report", "submit"));
        var rule = actions.compile(procurement.slots()).getFirst();
        assertThat(rule.role()).isEqualTo("report");
        assertThat(rule.action().matcher("The committee must submit a report.").find()).isTrue();
        for (String invalid : new String[]{"unknown", "documentedAward"}) {
            var broken = new CitationRules("committee", "draft", Map.of(invalid, "submit"));
            assertThatThrownBy(() -> broken.compile(procurement.slots())).isInstanceOf(IllegalArgumentException.class);
        }
    }
}

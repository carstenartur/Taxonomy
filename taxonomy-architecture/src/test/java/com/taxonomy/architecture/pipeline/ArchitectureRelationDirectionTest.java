package com.taxonomy.architecture.pipeline;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.catalog.snapshot.CatalogueRuntimePolicy;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.RelationHypothesisDto;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.relations.service.AdmittedRelationRules;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ArchitectureRelationDirectionTest {
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("r", "w", "main", "a".repeat(40));
    private static final String GENERATION = "00000000-0000-0000-0000-000000000001";
    private static final String SERVICE = "CP-looks-like-capability";
    private static final String CAPABILITY = "CR-looks-like-service";

    @Test void incomingEvidenceUsesDirectedCatalogueEndpointsBeforeReservingNodeBudget() {
        var service = new Node(SERVICE, "CR", "Service", "", false);
        var capability = new Node(CAPABILITY, "CP", "Capability", "", false);
        var contribution = new Contribution(service, "Deliver service", "Provide the service", "");
        var decision = new Decision(CAPABILITY, Outcome.VERIFIED, "Realize capability", "Provide the service",
                Necessity.REQUIRED, "", "", "Evidence", "");
        var wrong = new Edge(contribution, capability, "REALIZES", Direction.OUTGOING, decision);
        var legal = new Edge(contribution, capability, "REALIZES", Direction.INCOMING, decision);
        var report = EvidenceRelationProjectionContract.report(List.of(wrong, legal), "Provide the service");
        try (var profile = AdmittedRelationRules.open(binding()); var catalogue = catalogue()) {
            var view = new ArchitectureViewPipeline(null, new ArchitecturePipelineInvariantValidator())
                    .projectEvidence(report, Map.of(), 2, "Provide the service");
            assertThat(view.getIncludedRelationships()).singleElement().satisfies(edge -> {
                assertThat(edge.getSourceCode()).isEqualTo(CAPABILITY);
                assertThat(edge.getTargetCode()).isEqualTo(SERVICE);
            });
            assertThat(view.getNotes()).anyMatch(note -> note.contains("RELATION_PROFILE") && note.contains(SERVICE));
            assertThat(report.result().edges()).containsExactly(wrong, legal);

            // The reported labels alone would admit the wrong direction.
            var mislabeledSource = new Node(SERVICE, "CP", "Service", "", false);
            var mislabeledTarget = new Node(CAPABILITY, "CR", "Capability", "", false);
            var mislabeled = new Edge(new Contribution(mislabeledSource, "Deliver service", "Provide the service", ""),
                    mislabeledTarget, "REALIZES", Direction.OUTGOING, decision);
            var stale = EvidenceRelationProjectionContract.report(List.of(mislabeled));
            assertThat(EvidenceRelationProjectionContract.project(stale, 2).getRelationships()).isEmpty();
        }
        assertThat(EvidenceRelationProjectionContract.project(report, 2).getRelationships()).hasSize(2);
    }

    @Test void provisionalAndImpactEdgesUseCatalogueRootsAndExtensionsCannotReintroduceReversedEdges() {
        var nodes = mock(TaxonomyNodeRepository.class);
        var bad = new RelationHypothesisDto(SERVICE, "service", CAPABILITY, "capability", "REALIZES", .8, "reverse");
        var good = new RelationHypothesisDto(SERVICE, "service", CAPABILITY, "capability", "FULFILLS", .8, "legal");
        var proposals = new ArrayList<>(List.of(bad, good));
        var ctx = new ArchitectureViewContext(Map.of(), "", 0, proposals);
        try (var profile = AdmittedRelationRules.open(binding()); var catalogue = catalogue()) {
            new ProvisionalRelationStep(nodes, mock(TaxonomyService.class)).apply(ctx);
            assertThat(ctx.getRelationships()).extracting(RequirementRelationshipView::getRelationType)
                    .containsExactly("FULFILLS");
            ctx.getRelationships().clear();
            var trace = new RequirementRelationshipView();
            trace.setSourceCode("CR"); trace.setTargetCode("CP"); trace.setRelationType("FULFILLS");
            ctx.getRelationships().add(trace);
            for (String root : Set.of("CR", "CP")) {
                var element = new RequirementElementView();
                element.setNodeCode(root); element.setTaxonomySheet(root);
                ctx.getElements().add(element);
            }
            proposals.clear();
            var impact = new ImpactRelationStep(nodes);
            impact.apply(ctx);
            assertThat(proposals).singleElement().satisfies(edge -> {
                assertThat(edge.getSourceCode()).isEqualTo(SERVICE);
                assertThat(edge.getTargetCode()).isEqualTo(CAPABILITY);
                assertThat(edge.getRelationType()).isEqualTo("FULFILLS");
            });
            verifyNoInteractions(nodes);
            trace.setRelationType("REALIZES");
            assertThatThrownBy(() -> new ArchitecturePipelineInvariantValidator().afterStep(impact, ctx))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("binding profile");
        }
    }

    private static AnalysisModelBinding binding() {
        var ref = new AnalysisModelBinding.Reference("delivery", "mdg", "2026.05", null,
                Map.of("rule", AdmbwFffmlvProfile.ID, "role", "binding", "scope", "architecture",
                        "edition", "2026.05", "section", "C1-S1"));
        return new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "r", "w", "main", SOURCE.sourceCommit(),
                1L, "git", "b".repeat(64), GENERATION, "1", Set.of("CP", "CR"), AnalysisScope.full(),
                "1", Map.of(), List.of(ref), Set.of(), null);
    }

    private static FrozenCatalogueContext.Scope catalogue() {
        var unused = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        var provenance = new CatalogueSourceJournal.Snapshot(GENERATION, Instant.EPOCH, unused, unused, unused);
        var overlay = new CatalogueOverlayService.OverlayMetadata(false, "fixture", "fixture", "v1", null, 0);
        var roots = List.of("CP", "CR");
        var snapshots = roots.stream().map(root -> {
            var metadata = new CatalogueOverlayService.NodeMetadata("CATEGORY", List.of(), 1, false, null);
            var leaf = node(root.equals("CP") ? CAPABILITY : SERVICE, root);
            var members = List.of(node(root, root), leaf).stream()
                    .map(value -> RootCatalogueSnapshot.Node.capture(value, metadata, false)).toList();
            return new RootCatalogueSnapshot(RootCatalogueSnapshot.SCHEMA_VERSION, SOURCE, root, members, overlay, provenance);
        }).toList();
        return new CatalogueSnapshotService(null, null, new CatalogueRuntimePolicy("worker", "CP,CR"), null)
                .bind(SOURCE, Set.copyOf(roots), snapshots);
    }

    private static TaxonomyNode node(String code, String root) {
        var node = new TaxonomyNode();
        node.setCode(code); node.setNameEn(code); node.setTaxonomyRoot(root);
        if (!code.equals(root)) { node.setParentCode(root); node.setLevel(1); }
        return node;
    }
}

package com.taxonomy.relations.service;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.model.RelationProposal;
import com.taxonomy.relations.repository.RelationProposalRepository;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.RepositoryScope;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PreparedCatalogueProposalImportTest {
    static final String PREPARATION = "af5abeca-ebf7-4802-9da0-2146cff22f82";
    static final String REVISION = "1feec683-7214-450d-b2bd-3c15ddd1238b";
    static final String HYPOTHESIS = "4".repeat(64);
    static final String SOURCE_UUID = "78d543a0-0b08-4b95-8df6-df48a8f2ac27";
    static final String TARGET_UUID = "54d01f50-2f3d-48fb-bebf-2ce42bb5ac12";
    static final Hypothesis EVIDENCE = new Hypothesis(HYPOTHESIS, "UA-1", SOURCE_UUID, "CR-1", TARGET_UUID, "USES",
            List.of(new Evidence("UA-1", "descriptionEn", "reads audit logs"),
                    new Evidence("CR-1", "descriptionDe", "stellt Audit-Protokolle bereit")),
            List.of("When audit is enabled"), "The descriptions identify a directed audit log dependency.", PREPARATION,
            REVISION, "a".repeat(64), "b".repeat(64));
    private static final RepositoryContext CONTEXT = new RepositoryContext("repo", "workspace", "draft", "alice", RepositoryScope.WORKSPACE);

    private final TaxonomyNodeRepository nodes = mock(TaxonomyNodeRepository.class);
    private final RelationProposalRepository proposals = mock(RelationProposalRepository.class);
    private final RelationProjectionReadService relations = mock(RelationProjectionReadService.class);
    private final RelationProposalService service = new RelationProposalService(nodes, proposals,
            mock(RelationCandidateService.class), relations, mock(RelationValidationService.class), mock(WorkspaceResolver.class));

    @Test
    void createsPendingProposalWithFullEvidenceInTheSelectedWorkspace() {
        when(nodes.findByCode("UA-1")).thenReturn(Optional.of(node("UA-1", "UA", SOURCE_UUID)));
        when(nodes.findByCode("CR-1")).thenReturn(Optional.of(node("CR-1", "CR", TARGET_UUID)));
        when(relations.readIdentitySnapshot(CONTEXT)).thenReturn(new RelationProjectionReadService.IdentitySnapshot(
                RelationProjectionReadService.ReadModel.PROJECTION,
                RelationBranchProjectionReadinessService.ReadinessState.READY, "a".repeat(40), Set.of()));
        when(proposals.saveAndFlush(any(RelationProposal.class))).thenAnswer(saved -> {
            RelationProposal row = saved.getArgument(0);
            row.setId(10L);
            assertThat(row.getRepositoryId()).isEqualTo("repo");
            assertThat(row.getWorkspaceId()).isEqualTo("workspace");
            return row;
        });

        var result = service.createFromPreparedInContext(EVIDENCE, CONTEXT);

        assertThat(result.getStatus()).isEqualTo("PENDING");
        assertThat(result.getPreparedHypothesis()).isEqualTo(EVIDENCE);
        assertThat(result.getProvenance()).isEqualTo("prepared-catalogue");
        assertThat(result.getRelationType()).isEqualTo(RelationType.USES.name());
    }

    @Test
    void aCodeReusedForAnotherCatalogueIdentityCannotImportOldEvidence() {
        when(nodes.findByCode("UA-1")).thenReturn(Optional.of(node("UA-1", "UA", "deadbeef-7d47-420a-96fa-d60211c375fd")));
        when(nodes.findByCode("CR-1")).thenReturn(Optional.of(node("CR-1", "CR", TARGET_UUID)));

        assertThatThrownBy(() -> service.createFromPreparedInContext(EVIDENCE, CONTEXT))
                .isInstanceOf(PreparedCatalogueProposalImportService.SourceConflictException.class);
        verifyNoInteractions(proposals, relations);
    }

    @Test
    void importCannotUseEvidenceWhenCurrentCatalogueIsUnavailable() {
        var snapshots = mock(CatalogueSnapshotService.class);
        var preparations = mock(CatalogueRelationPreparationStore.class);
        when(snapshots.captureCatalogueOnly()).thenReturn(List.of());
        var imports = new PreparedCatalogueProposalImportService(snapshots, preparations, service);

        assertThatThrownBy(() -> imports.importHypothesis(PREPARATION, HYPOTHESIS, REVISION, CONTEXT))
                .isInstanceOf(PreparedCatalogueProposalImportService.SourceConflictException.class);
        verifyNoInteractions(preparations, nodes, proposals, relations);
    }

    private static TaxonomyNode node(String code, String root, String uuid) {
        var node = new TaxonomyNode();
        node.setCode(code);
        node.setTaxonomyRoot(root);
        node.setUuid(uuid);
        node.setNameEn(code);
        return node;
    }
}

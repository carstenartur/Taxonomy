package com.taxonomy.backup.runtime;

import com.taxonomy.backup.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.taxonomy.catalog.backup.KnowledgeBackupContributor;
import com.taxonomy.catalog.backup.KnowledgeBackupContributor.ProposalRecord;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.exchange.backup.PortableRows;
import com.taxonomy.catalog.model.*;
import com.taxonomy.relations.model.*;
import com.taxonomy.model.*;
import com.taxonomy.portfolio.backup.PortfolioBackupContributor;
import com.taxonomy.portfolio.model.*;
import com.taxonomy.workspace.service.SystemRepositoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.orm.jpa.hibernate.SpringBeanContainer;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.taxonomy.backup.runtime.CurrentStateExportIT.*;
import static com.taxonomy.relations.service.RequirementCoverageService.recordedSource;
import static org.assertj.core.api.Assertions.*;

class KnowledgeExportIT {
    static final BackupScope SCOPE = new BackupScope.Workspace("repo-a", "private-a");

    @Test void freshInstallationWithoutALegacyTableStillCapturesAnEmptyLegacySection() throws Exception {
        try (var f = new Fixture()) {
            f.rows.jdbc.execute("drop table requirement_coverage");
            var output = new Contents();
            f.contributor(Set.of()).write(snapshot(BackupProfile.INSTALLATION_FULL, new BackupScope.Installation()), output);
            assertThat(records(output, "legacy-coverage")).isEmpty();
        }
    }

    @Test void scopedCoverageExportsOnlyEligibleOwnersAndCurrentBranchTips() throws Exception {
        try (var f = new Fixture()) {
            var context = com.taxonomy.workspace.service.RepositoryContext.workspace("repo-a", "private-a", "draft", "original-actor");
            var other = com.taxonomy.workspace.service.RepositoryContext.workspace("repo-b", "private-a", "draft", "other");
            f.persist(new RequirementCoverage(recordedSource(context, COMMIT), "R", "visible-current", "A", 88, NOW));
            f.persist(new RequirementCoverage(recordedSource(context, "b".repeat(40)), "R", "visible-history", "A", 64, NOW));
            f.persist(new RequirementCoverage(recordedSource(other, COMMIT), "R", "foreign-coverage", "A", 91, NOW));
            f.legacyCoverage("R", "legacy-installation-only");
            var contributor = f.contributor(Set.of());
            var current = new Contents();
            contributor.write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), current);
            assertThat(current.text()).contains("visible-current", "original-actor")
                    .doesNotContain("visible-history", "foreign-coverage", "legacy-installation-only");
            var history = new Contents();
            contributor.write(snapshot(BackupProfile.REPOSITORY_HISTORY, SCOPE), history);
            assertThat(history.text()).contains("visible-current", "visible-history")
                    .doesNotContain("foreign-coverage", "legacy-installation-only");
        }
    }

    @Test void currentCatalogueClosureKeepsDecisionsWithoutEarlierOrForeignEvidence() throws Exception {
        try (var f = new Fixture()) {
            var current = f.hypothesis("repo-a", "private-a", "current");
            var old = f.hypothesis("repo-a", "private-a", "old");
            var foreign = f.hypothesis("repo-b", "private-a", "foreign");
            f.evidence(current, "CURRENT-EVIDENCE"); f.evidence(old, "DELETED-SECRET"); f.evidence(foreign, "FOREIGN-SECRET");
            var relation = new TaxonomyRelation(); relation.setRepositoryId("repo-a"); relation.setWorkspaceId("private-a");
            relation.setSourceNode(f.a); relation.setTargetNode(f.b); relation.setRelationType(RelationType.DEPENDS_ON); f.persist(relation);
            var proposal = new RelationProposal(); proposal.setRepositoryId("repo-a"); proposal.setWorkspaceId("private-a");
            proposal.setSourceNode(f.a); proposal.setTargetNode(f.b); proposal.setRelationType(RelationType.DEPENDS_ON);
            proposal.setStatus(ProposalStatus.REJECTED); proposal.setRationale("CURRENT-REJECTION"); f.persist(proposal);
            f.legacyCoverage("R-SAME", "UNATTRIBUTED-OLD-TEXT");
            var contributor = f.contributor(Set.of(new SourceRecordId("knowledge.hypothesis", current.getId().toString())));
            var currentOutput = new Contents(); contributor.write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), currentOutput);
            assertThat(currentOutput.text()).contains("CURRENT-EVIDENCE", "CURRENT-REJECTION", "REJECTED", "Actual imported A", "Parent catalogue")
                    .doesNotContain("DELETED-SECRET", "FOREIGN-SECRET", "UNATTRIBUTED-OLD-TEXT", "Unrelated imported C");
            var history = new Contents(); contributor.write(snapshot(BackupProfile.REPOSITORY_HISTORY, SCOPE), history);
            assertThat(history.text()).contains("DELETED-SECRET", "CURRENT-EVIDENCE").doesNotContain("FOREIGN-SECRET", "UNATTRIBUTED-OLD-TEXT");
        }
    }

    @Test void exportsTheEntirePreparedProposalAndReadsLegacyProposalRecords() throws Exception {
        try (var f = new Fixture()) {
            var json = PortableRows.json();
            var hypothesis = new Hypothesis("f".repeat(64), "A", "b3239b50-1037-4d3e-8ebc-6a00393fbcd7",
                    "B", "1addd9ed-655f-4737-b4e0-465be34b432d", "DEPENDS_ON",
                    List.of(new Evidence("A", "descriptionDe", "Einträge übermitteln\n".repeat(70)),
                            new Evidence("B", "descriptionEn", "Responds to audit queries. ".repeat(50))),
                    List.of("Only when the audit programme is enabled"), "A depends on B for audits.",
                    "67eda0f9-bb0c-4b89-b4a5-788fee63aef4", "9a26aad2-32ba-4f23-b454-005ada18c504",
                    PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, "b".repeat(64), null, List.of(
                    new PreparedRelationGraph.Publication("audit", "Audit manual", "2024", "https://example.org/audit",
                            "8".repeat(64), "Appendix, p. 6")));
            String payload = json.writeValueAsString(hypothesis);
            assertThat(payload.length()).isGreaterThan(2000);
            var prepared = f.proposal(RelationType.DEPENDS_ON);
            prepared.setProvenance("prepared-catalogue");
            prepared.setPreparedHypothesisJson(payload);
            f.persist(prepared);
            f.persist(f.proposal(RelationType.USES));
            var output = new Contents();
            f.contributor(Set.of()).write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), output);

            var proposals = records(output, "proposal");
            assertThat(proposals).hasSize(2);
            var exported = proposals.stream().filter(p -> p.path("relationType").asText().equals("DEPENDS_ON"))
                    .findFirst().orElseThrow();
            assertThat(exported.path("preparedHypothesisJson").asText()).isEqualTo(payload);
            var decoded = json.readValue(exported.toString(), ProposalRecord.class);
            JsonNode reencoded = json.valueToTree(decoded);
            assertThat(json.readValue(reencoded.path("preparedHypothesisJson").asText(), Hypothesis.class)).isEqualTo(hypothesis);

            var legacy = proposals.stream().filter(p -> p.path("relationType").asText().equals("USES"))
                    .findFirst().orElseThrow();
            assertThat(legacy.has("preparedHypothesisJson")).isFalse();
            assertThat(json.readValue(legacy.toString(), ProposalRecord.class).relationType()).isEqualTo(RelationType.USES);
        }
    }

    @Test void analysisHypothesesRequireTheExactProjectRequirementSessionAndActiveVersion() throws Exception {
        try (var f = new Fixture()) {
            f.rows.requirement("repo-a", "private-a", "OLD", "CURRENT");
            f.rows.requirement("repo-b", "private-a", "FOREIGN-OLD", "FOREIGN");
            var own = f.snapshot("repo-a"); var foreign = f.snapshot("repo-b");
            var hypothesis = f.hypothesis("repo-a", "private-a", own.getAnalysisSessionId());
            f.rows.jdbc.update("update relation_hypothesis set project_id=?, requirement_id=?, analysis_snapshot_id=? where id=?",
                    own.getProjectId(), own.getRequirementId(), own.getId(), hypothesis.getId());
            f.evidence(hypothesis, "ACTIVE-ANALYSIS");
            var output = new Contents(); f.contributor(Set.of()).write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), output);
            assertThat(output.text()).contains("ACTIVE-ANALYSIS");
            f.rows.jdbc.update("update project_requirement set current_snapshot_id=null where id=?", own.getRequirementId());
            var stale = new Contents(); f.contributor(Set.of()).write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), stale);
            assertThat(stale.text()).doesNotContain("ACTIVE-ANALYSIS");
            var history = new Contents(); f.contributor(Set.of()).write(snapshot(BackupProfile.REPOSITORY_HISTORY, SCOPE), history);
            assertThat(history.text()).contains("ACTIVE-ANALYSIS");
            f.rows.jdbc.update("update relation_hypothesis set project_id=? where id=?", foreign.getProjectId(), hypothesis.getId());
            var invalid = new Contents();
            assertThatThrownBy(() -> f.contributor(Set.of()).write(snapshot(BackupProfile.REPOSITORY_HISTORY, SCOPE), invalid))
                    .isInstanceOf(IOException.class);
            assertThat(invalid.entries).isEmpty();
        }
    }

    @Test void unlinkedBranchOverlapRetainsRecordedAuthorityAndExactEvidenceParents() throws Exception {
        try (var f = new Fixture()) {
            var main = f.hypothesis("repo-a", "private-a", "main", "same-session");
            var draft = f.hypothesis("repo-a", "private-a", "draft", "same-session");
            var mainId = new SourceRecordId("knowledge.hypothesis", main.getId().toString());
            var draftId = new SourceRecordId("knowledge.hypothesis", draft.getId().toString());
            f.evidence(main, "MAIN-EVIDENCE"); f.evidence(draft, "DRAFT-EVIDENCE");
            var contributor = f.contributor(Set.of(draftId));
            var history = new Contents();
            contributor.write(snapshot(BackupProfile.REPOSITORY_HISTORY, SCOPE), history);

            var hypotheses = records(history, "hypothesis");
            assertThat(hypotheses).extracting(row -> row.path("sourceId").path("value").asText(),
                            row -> row.path("branchName").asText())
                    .containsExactlyInAnyOrder(tuple(mainId.value(), "main"), tuple(draftId.value(), "draft"));
            assertThat(hypotheses).allSatisfy(row -> {
                assertThat(row.path("project").isNull()).isTrue();
                assertThat(row.path("requirement").isNull()).isTrue();
                assertThat(row.path("analysisSnapshot").isNull()).isTrue();
            });
            assertThat(records(history, "evidence")).extracting(row -> row.path("hypothesis").path("kind").asText(),
                            row -> row.path("hypothesis").path("value").asText(),
                            row -> row.path("summary").asText())
                    .containsExactlyInAnyOrder(tuple("knowledge.hypothesis", mainId.value(), "MAIN-EVIDENCE"),
                            tuple("knowledge.hypothesis", draftId.value(), "DRAFT-EVIDENCE"));
            assertThat(contributor.schemaVersion()).isEqualTo(3);

            var current = new Contents();
            contributor.write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), current);
            assertThat(records(current, "hypothesis")).extracting(row -> row.path("sourceId").path("value").asText(),
                            row -> row.path("branchName").asText())
                    .containsExactly(tuple(draftId.value(), "draft"));
            assertThat(records(current, "evidence")).extracting(row -> row.path("hypothesis").path("kind").asText(),
                            row -> row.path("hypothesis").path("value").asText(),
                            row -> row.path("summary").asText())
                    .containsExactly(tuple("knowledge.hypothesis", draftId.value(), "DRAFT-EVIDENCE"));
        }
    }

    @Test void brokenCatalogueHierarchyFailsBeforeWritingAnyEntry() throws Exception {
        try (var f = new Fixture()) {
            f.rows.jdbc.update("update taxonomy_node set parent_code='MISSING' where code='A'");
            assertBroken(f);
            f.rows.jdbc.update("update taxonomy_node set parent_code='P' where code='A'");
            f.rows.jdbc.update("update taxonomy_node set parent_code='A' where code='P'");
            assertBroken(f);
            f.rows.jdbc.update("update taxonomy_node set parent_code=null where code='P'");
            f.rows.jdbc.update("update taxonomy_node set parent_id=? where code='A'", f.b.getId());
            assertBroken(f);
        }
    }

    @Test void selectedVersionNeverReadsPresentDayCatalogueOrReviewRows() throws Exception {
        try (var f = new Fixture()) {
            var output = new Contents();
            new KnowledgeBackupContributor(f.rows.database, context -> { throw new AssertionError("present-day analysis read"); },
                    context -> { throw new AssertionError("present-day selection read"); }).write(snapshot(BackupProfile.SELECTED_VERSION, SCOPE), output);
            assertThat(output.entries).hasSize(8);
            assertThat(output.text()).doesNotContain("Actual imported A", "Parent catalogue");
        }
    }

    @Test void installationRetainsCurrentReviewAndPendingRecoveryButDoesNotReactivateWorkers() throws Exception {
        try (var f = new Fixture()) {
            f.legacyCoverage("legacy", "OLD-LEGACY-TEXT");
            var pending = new RelationProjectionRecovery(); pending.setRepositoryId("repo-a"); pending.setWorkspaceId("private-a");
            pending.setBranch("draft"); pending.setPreviousHeadCommit("b".repeat(40)); pending.setAuthoritativeCommitId(COMMIT);
            pending.setCausationId("pending-operation"); pending.recordFailure(new IllegalStateException("PRIVATE-DIAGNOSTICS")); f.persist(pending);
            var completed = new RelationProjectionRecovery(); completed.setRepositoryId("repo-a"); completed.setWorkspaceId("private-a");
            completed.setBranch("draft"); completed.setAuthoritativeCommitId("c".repeat(40)); completed.setCausationId("old-operation");
            completed.recordFailure(new IllegalStateException("OLD-DIAGNOSTICS")); completed.complete(RelationProjectionRecovery.RecoveryStatus.RECOVERED); f.persist(completed);
            var output = new Contents(); f.contributor(Set.of()).write(snapshot(BackupProfile.INSTALLATION_CURRENT, new BackupScope.Installation()), output);
            assertThat(output.text()).contains("pending-operation", "REBUILD_FROM_CAPTURE", "Unrelated imported C", "legacy")
                    .doesNotContain("old-operation", "PRIVATE-DIAGNOSTICS", "OLD-DIAGNOSTICS", "OLD-LEGACY-TEXT", "b".repeat(40));
            var history = new Contents(); f.contributor(Set.of()).write(snapshot(BackupProfile.INSTALLATION_FULL, new BackupScope.Installation()), history);
            assertThat(history.text()).contains("old-operation", "OLD-LEGACY-TEXT", "b".repeat(40))
                    .doesNotContain("PRIVATE-DIAGNOSTICS", "OLD-DIAGNOSTICS");
        }
    }

    private void assertBroken(Fixture f) {
        var output = new Contents();
        assertThatThrownBy(() -> f.contributor(Set.of()).write(snapshot(BackupProfile.CURRENT_STATE, SCOPE), output)).isInstanceOf(IOException.class);
        assertThat(output.entries).isEmpty();
    }

    private static List<JsonNode> records(Contents output, String kind) throws IOException {
        var lines = new String(output.entries.get("data/knowledge/" + kind + ".ndjson"), StandardCharsets.UTF_8).lines().toList();
        var json = PortableRows.json();
        assertThat(json.readValue(lines.getFirst(), PortableRows.Header.class).schemaVersion()).isEqualTo(1);
        var records = new ArrayList<JsonNode>();
        for (String line : lines.subList(1, lines.size())) records.add(json.readTree(line));
        return records;
    }

    static final class Fixture implements AutoCloseable {
        final CurrentStateExportIT.Fixture rows;
        final TaxonomyNode a, b;
        void legacyCoverage(String requirement, String text) throws Exception {
            try (var connection = rows.database.getConnection(); var statement = connection.prepareStatement(
                    "insert into requirement_coverage(requirement_id,requirement_text,node_code,score,analyzed_at) values(?,?,'A',80,current_timestamp)")) {
                statement.setString(1, requirement); statement.setString(2, text); statement.executeUpdate();
            }
        }
        Fixture() {
            rows = new CurrentStateExportIT.Fixture(config -> {
                config.setPhysicalNamingStrategy(new PhysicalNamingStrategySnakeCaseImpl());
                var beans = new DefaultListableBeanFactory();
                beans.registerSingleton("seedListener", new PrimaryRepositorySeedRelationListener(beans.getBeanProvider(SystemRepositoryService.class)));
                config.getProperties().put("hibernate.resource.beans.container", new SpringBeanContainer(beans));
            }, TaxonomyNode.class, TaxonomyRelation.class, RelationHypothesis.class, RelationEvidence.class,
                    RelationProposal.class, RelationProjectionRecovery.class, RequirementCoverage.class);
            rows.jdbc.execute("create table requirement_coverage(id bigint generated by default as identity primary key, "
                    + "requirement_id varchar(255), requirement_text varchar(2000), node_code varchar(255), score double, analyzed_at timestamp)");
            node("P", "Parent catalogue", null); a = node("A", "Actual imported A", "P");
            b = node("B", "Actual imported B", null); node("C", "Unrelated imported C", null);
        }
        TaxonomyNode node(String code, String name, String parent) {
            var node = new TaxonomyNode(); node.setCode(code); node.setNameEn(name); node.setParentCode(parent); return persist(node);
        }
        <T> T persist(T entity) {
            try (var em = rows.factory.createEntityManager()) {
                var tx = em.getTransaction(); tx.begin(); em.persist(entity); tx.commit(); return entity;
            }
        }
        RelationProposal proposal(RelationType type) {
            var proposal = new RelationProposal();
            proposal.setRepositoryId("repo-a");
            proposal.setWorkspaceId("private-a");
            proposal.setSourceNode(a);
            proposal.setTargetNode(b);
            proposal.setRelationType(type);
            return proposal;
        }
        RelationHypothesis hypothesis(String repository, String workspace, String session) {
            return hypothesis(repository, workspace, "draft", session);
        }
        RelationHypothesis hypothesis(String repository, String workspace, String branch, String session) {
            var h = new RelationHypothesis(); h.setRepositoryId(repository); h.setWorkspaceId(workspace);
            h.setBranchName(branch);
            h.setSourceNodeId("A"); h.setTargetNodeId("B"); h.setRelationType(RelationType.DEPENDS_ON); h.setAnalysisSessionId(session); return persist(h);
        }
        void evidence(RelationHypothesis hypothesis, String text) {
            var e = new RelationEvidence(); e.setHypothesis(hypothesis); e.setEvidenceType("MANUAL"); e.setSummary(text); e.setFullText(text); persist(e);
        }
        RequirementAnalysisSnapshot snapshot(String repo) {
            try (var em = rows.factory.createEntityManager()) {
                return em.createQuery("from RequirementAnalysisSnapshot where project.repositoryId=:repo", RequirementAnalysisSnapshot.class)
                        .setParameter("repo", repo).getSingleResult();
            }
        }
        KnowledgeBackupContributor contributor(Set<SourceRecordId> selected) {
            return new KnowledgeBackupContributor(rows.database, new PortfolioBackupContributor(rows.database)::analysisReferences,
                    context -> new KnowledgeBackupContributor.Selection(Set.of("A"), selected));
        }
        @Override public void close() { rows.close(); }
    }
}

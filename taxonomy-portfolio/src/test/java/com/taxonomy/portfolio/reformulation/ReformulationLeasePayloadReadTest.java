package com.taxonomy.portfolio.reformulation;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.model.*;
import com.taxonomy.portfolio.repository.*;
import com.taxonomy.portfolio.service.*;
import com.taxonomy.reformulation.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.Reader;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.taxonomy.portfolio.model.PortfolioTypes.*;
import static org.assertj.core.api.Assertions.*;

/** Real SQL and ordinary baseline validation; the large archive is irrelevant to lease traffic. */
class ReformulationLeasePayloadReadTest {
    private static final String ORIGINAL = "Retain the source requirement and its evidence.";
    private static final String FINGERPRINT = "a".repeat(64);

    @Test
    void fullGetDecodesTheBaselineOnceAndRetainsTheCompleteResponse() {
        try (var f = new Fixture(true)) {
            assertThat(f.baselinePayload.length()).isGreaterThan(2_000_000);
            var baseline = f.mapper.readValue(f.baselinePayload, ReformulationBaseline.class);
            var created = Instant.parse("2026-11-30T00:00:00Z");
            var revision = new ReformulationDtos.Revision(1, null, ORIGINAL, List.of(), List.of(), List.of(), List.of(),
                    new ValidationReport(List.of()), "owner", created, "Original draft");
            var expected = new ReformulationDtos.Proposal("proposal", baseline, "owner", created, "SAVED", revision);
            f.resetReads();

            var actual = f.proposals.get(f.projectId, f.requirementId, "proposal", "owner", f.context);

            assertThat(actual).isEqualTo(expected);
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
            assertThat(f.json.fullBaselineReads)
                    .as("One full detail read needs one validated archive, not separate copies for identity, DTO and revision review")
                    .hasValue(1);
        }
    }

    @Test
    void saveDraftDecodesTheBaselineOnceAndRetainsTheCompleteResponse() {
        try (var f = new Fixture(true)) {
            assertThat(f.baselinePayload.length()).isGreaterThan(2_000_000);
            var previous = f.appendReviewableRevision();
            var baseline = f.mapper.readValue(f.baselinePayload, ReformulationBaseline.class);
            String text = previous.text() + "\n\nHuman clarification.";
            f.resetReads();

            var actual = f.proposals.saveDraft(f.projectId, f.requirementId, "proposal", 2,
                    new ReformulationDtos.SaveDraftRequest(text, "Clarify the reviewed wording"), "owner", f.context);

            var human = actual.currentRevision().statements().getLast();
            assertThat(human.id()).startsWith("human-");
            assertThat(human).isEqualTo(new Statement(human.id(), text, List.of(), Statement.Provenance.HUMAN_DECISION,
                    List.of(), List.of(), null, Statement.EditingOrigin.HUMAN, "UNREVIEWED"));
            var expected = new ReformulationDtos.Revision(3, 2L, text, previous.sections(),
                    List.of(previous.statements().getFirst(), human), previous.questions(), previous.answers(),
                    reviewedValidation(), "owner", actual.currentRevision().createdAt(), "Clarify the reviewed wording",
                    new ReformulationImpact(List.of("model-value"), List.of("CP"), List.of("review-question"),
                            List.of("edge-retained"), true), previous.variantOrigin());
            assertThat(actual).isEqualTo(new ReformulationDtos.Proposal("proposal", baseline, "owner",
                    Instant.parse("2026-11-30T00:00:00Z"), "SAVED", expected));
            assertThat(actual.currentRevision().createdAt()).isAfter(previous.createdAt());
            f.transaction(em -> {
                var rows = em.createQuery("select r.payload from ReformulationRevision r where r.proposalId='proposal' order by r.number", String.class)
                        .getResultList();
                assertThat(rows).hasSize(3);
                assertThat(f.mapper.readValue(rows.get(1), ReformulationDtos.Revision.class)).isEqualTo(previous);
                assertThat(f.mapper.readValue(rows.get(2), ReformulationDtos.Revision.class)).isEqualTo(expected);
                assertThat(em.find(ReformulationProposal.class, "proposal").getCurrentRevision()).isEqualTo(3);
                assertThat(em.createQuery("select count(v) from ProjectRequirementVersion v", Long.class).getSingleResult()).isEqualTo(2);
            });
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
            assertThat(f.json.fullBaselineReads)
                    .as("Saving one draft reuses its validated frozen archive for review, impact and the full response")
                    .hasValue(1);
        }
    }

    @Test
    void revisionReadDecodesTheBaselineOnceAndRetainsHistoricalContent() {
        try (var f = new Fixture(true)) {
            var previous = f.appendReviewableRevision();
            f.transaction(em -> {
                em.find(ReformulationProposal.class, "proposal").advanceRevision();
                var later = new ReformulationDtos.Revision(3, 2L, "Later wording", List.of(), List.of(), List.of(), List.of(),
                        new ValidationReport(List.of()), "owner", Instant.now(), "A later revision");
                em.persist(new ReformulationRevision("proposal", f.scope, 3, f.json.write(later)));
            });
            f.resetReads();

            var actual = f.proposals.revision(f.projectId, f.requirementId, "proposal", 2, "owner", f.context);

            assertThat(actual).isEqualTo(new ReformulationDtos.Revision(2, 1L, previous.text(), previous.sections(),
                    previous.statements(), previous.questions(), previous.answers(), reviewedValidation(), "owner",
                    previous.createdAt(), previous.rationale(), previous.impact(), previous.variantOrigin()));
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
            f.transaction(em -> {
                assertThat(em.find(ReformulationProposal.class, "proposal").getCurrentRevision()).isEqualTo(3);
                var payload = em.createQuery("select r.payload from ReformulationRevision r where r.proposalId='proposal' and r.number=2", String.class)
                        .getSingleResult();
                assertThat(f.mapper.readValue(payload, ReformulationDtos.Revision.class)).isEqualTo(previous);
            });
            assertThat(f.json.fullBaselineReads)
                    .as("Historical revision review uses the same frozen archive that passed identity validation")
                    .hasValue(1);
        }
    }

    @Test
    void draftAndRevisionReadsRetainAuthorizationPreconditionsAndBaselineValidation() {
        try (var f = new Fixture(false)) {
            var request = new ReformulationDtos.SaveDraftRequest("Human draft", "Deliberate edit");
            assertThatThrownBy(() -> f.proposals.saveDraft(f.projectId, f.requirementId, "proposal", 0, request, "owner", f.context))
                    .isInstanceOf(ReformulationPreconditionException.class);
            for (var invalid : Arrays.asList(null, new ReformulationDtos.SaveDraftRequest(" ", "Rationale"),
                    new ReformulationDtos.SaveDraftRequest("Text", " "), new ReformulationDtos.SaveDraftRequest("Text", "x".repeat(1001)))) {
                assertThatThrownBy(() -> f.proposals.saveDraft(f.projectId, f.requirementId, "proposal", 1, invalid, "owner", f.context))
                        .isInstanceOf(PortfolioException.class);
            }
            var foreign = new WorkspaceContext("owner", "another-workspace", "draft", "repository");
            assertThatThrownBy(() -> f.proposals.saveDraft(f.projectId, f.requirementId, "proposal", 1, request, "owner", foreign))
                    .isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.proposals.revision(f.projectId, f.requirementId, "proposal", 1, "owner", foreign))
                    .isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.proposals.saveDraft(f.projectId, f.requirementId + 1, "proposal", 1, request, "owner", f.context))
                    .isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.proposals.revision(f.projectId, f.requirementId + 1, "proposal", 1, "owner", f.context))
                    .isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.proposals.revision(f.projectId, f.requirementId, "proposal", 99, "owner", f.context))
                    .isInstanceOf(PortfolioException.class).hasMessage("Proposal revision not found");
            var malformed = (ObjectNode) f.mapper.readTree(f.baselinePayload);
            malformed.put("sourceVersionId", f.sourceVersionId + 1);
            f.replaceBaseline(f.mapper.writeValueAsString(malformed));
            assertThatThrownBy(() -> f.proposals.saveDraft(f.projectId, f.requirementId, "proposal", 1, request, "owner", f.context))
                    .isInstanceOf(PortfolioException.class).hasMessage("Stored reformulation baseline does not match proposal identity");
            assertThatThrownBy(() -> f.proposals.revision(f.projectId, f.requirementId, "proposal", 1, "owner", f.context))
                    .isInstanceOf(PortfolioException.class).hasMessage("Stored reformulation baseline does not match proposal identity");
            f.transaction(em -> {
                assertThat(em.find(ReformulationProposal.class, "proposal").getCurrentRevision()).isEqualTo(1);
                assertThat(em.createQuery("select count(r) from ReformulationRevision r", Long.class).getSingleResult()).isEqualTo(1);
            });
        }
    }

    private static ValidationReport reviewedValidation() {
        return new ValidationReport(List.of(
                new ValidationReport.Finding(ValidationReport.Kind.CONFLICT, "RETAINED_FINDING", "Retain prior review", List.of(), List.of()),
                new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, "MODEL_VALUE_REVIEW", "99.95 %", List.of("model-value"), List.of())));
    }

    @Test
    void fullGetReviewsModelValuesAgainstTheFrozenOriginalEvenWhenTheCurrentRequirementChanges() {
        try (var f = new Fixture(false)) {
            String wording = "Availability is 99.95 %.";
            var statement = new Statement("model-value", wording, List.of(), Statement.Provenance.MODEL_ADDITION,
                    List.of(), List.of(), null, Statement.EditingOrigin.MODEL, "UNREVIEWED");
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = new ProjectRequirementVersion(requirement, 2, wording, StableIdentityHash.sha256(wording),
                        "New requirement", "owner", Instant.now(), null, null, null, null, null, null);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), Instant.now());
                em.find(ReformulationProposal.class, "proposal").advanceRevision();
                var revision = new ReformulationDtos.Revision(2, 1L, ORIGINAL + "\n\n" + wording, List.of(),
                        List.of(statement), List.of(), List.of(), new ValidationReport(List.of()),
                        "owner", Instant.now(), "Model proposal");
                em.persist(new ReformulationRevision("proposal", f.scope, 2, f.json.write(revision)));
            });

            var detail = f.proposals.get(f.projectId, f.requirementId, "proposal", "owner", f.context);

            assertThat(detail.baseline().sourceVersionId()).isEqualTo(f.sourceVersionId);
            assertThat(detail.baseline().originalText()).isEqualTo(ORIGINAL);
            assertThat(detail.currentRevision().number()).isEqualTo(2);
            assertThat(detail.currentRevision().validation().findings()).singleElement().satisfies(finding -> {
                assertThat(finding.code()).isEqualTo("MODEL_VALUE_REVIEW");
                assertThat(finding.message()).isEqualTo("99.95 %");
                assertThat(finding.statementIds()).containsExactly("model-value");
            });
            assertThatThrownBy(() -> f.proposals.get(f.projectId, f.requirementId + 1, "proposal", "owner", f.context))
                    .isInstanceOf(PortfolioException.class);
            var foreign = new WorkspaceContext("owner", "another-workspace", "draft", "repository");
            assertThatThrownBy(() -> f.proposals.get(f.projectId, f.requirementId, "proposal", "owner", foreign))
                    .isInstanceOf(PortfolioException.class);
        }
    }

    @Test
    void heartbeatsAndProviderAdmissionDoNotHydrateOrDecodeTheFullFrozenProposal() {
        try (var f = new Fixture(true)) {
            assertThat(f.baselinePayload.length()).isGreaterThan(2_000_000);
            f.resetReads();
            assertThat(f.recovery.heartbeat(f.claim)).isTrue();
            f.recovery.checkActive(f.claim);
            f.assertNoFullBaselineReads();
            assertThat(f.factory.getStatistics().getEntityStatistics(ArchitectureProject.class.getName()).getLoadCount())
                    .as("Current project authorization remains a database read on every control operation")
                    .isEqualTo(2);
            assertThat(f.factory.getStatistics().getEntityStatistics(ProjectRequirement.class.getName()).getLoadCount())
                    .isEqualTo(2);
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
        }
    }

    @Test
    void checkpointMissCommitAndReplayKeepTheExactExistingIdentityWithoutLoadingTheArchive() {
        try (var f = new Fixture(true)) {
            f.resetReads();
            assertThat(f.recovery.checkpoint(f.claim, "NODE", FINGERPRINT)).isEmpty();
            assertThat(f.recovery.completeCheckpoint(f.claim, "NODE", FINGERPRINT, "{\"accepted\":true}"))
                    .isEqualTo("{\"accepted\":true}");
            assertThat(f.recovery.completeCheckpoint(f.claim, "NODE", FINGERPRINT, "{\"replacement\":true}"))
                    .isEqualTo("{\"accepted\":true}");
            assertThat(f.recovery.checkpoint(f.claim, "NODE", FINGERPRINT)).contains("{\"accepted\":true}");
            f.assertNoFullBaselineReads();
            String expectedKey = StableIdentityHash.sha256(f.json.write(List.of(f.scope, "proposal", "NODE", FINGERPRINT)));
            f.transaction(em -> {
                var stored = em.find(ReformulationNodeCheckpoint.class, expectedKey);
                assertThat(stored).isNotNull();
                assertThat(stored.getResultPayload()).isEqualTo("{\"accepted\":true}");
                assertThat(em.createQuery("select count(c) from ReformulationNodeCheckpoint c", Long.class).getSingleResult())
                        .isEqualTo(1);
            });
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
        }
    }

    @Test
    void statusReadsOnlyScopedMetadataAndRunPayloadsWithoutLoadingTheFrozenArchive() {
        try (var f = new Fixture(true)) {
            f.resetReads();
            var status = f.proposals.status(f.projectId, f.requirementId, "proposal", "owner", f.context);
            assertThat(status.proposal().id()).isEqualTo("proposal");
            assertThat(status.proposal().sourceVersionId()).isEqualTo(f.sourceVersionId);
            assertThat(status.proposal().snapshotId()).isEqualTo("snapshot");
            assertThat(status.proposal().currentRevision()).isEqualTo(1);
            assertThat(status.runs()).singleElement().satisfies(run -> {
                assertThat(run.id()).isEqualTo(f.claim.dispatch().run().id());
                assertThat(run.proposalId()).isEqualTo("proposal");
                assertThat(run.status()).isEqualTo("RUNNING");
            });
            f.assertNoFullBaselineReads();
            assertThat(f.json.write(status)).doesNotContain("frozenContext", "snapshotPayload", "baseline", ORIGINAL);
            assertThat(f.storedBaseline()).isEqualTo(f.baselinePayload);
        }
    }

    @Test
    void statusKeepsItsHistoricalSourceAndCannotBeReadThroughAnotherRequirementOrScope() {
        try (var f = new Fixture(false)) {
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                String newer = "New active requirement";
                var next = new ProjectRequirementVersion(requirement, 2, newer, StableIdentityHash.sha256(newer),
                        "Explicit source change", "owner", Instant.now(), null, null, null, null, null, null);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), Instant.now());
            });
            var status = f.proposals.status(f.projectId, f.requirementId, "proposal", "owner", f.context);
            assertThat(status.proposal().sourceVersionId()).isEqualTo(f.sourceVersionId);
            assertThatThrownBy(() -> f.proposals.status(f.projectId, f.requirementId + 1, "proposal", "owner", f.context))
                    .isInstanceOf(PortfolioException.class);
            var foreign = new WorkspaceContext("owner", "another-workspace", "draft", "repository");
            assertThatThrownBy(() -> f.proposals.status(f.projectId, f.requirementId, "proposal", "owner", foreign))
                    .isInstanceOf(PortfolioException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"escape", "newline", "truncated"})
    void skippingUnusedContextTextStillRejectsInvalidJsonStrings(String corruption) {
        try (var f = new Fixture(false)) {
            String marker = "\"catalogue\":\"Frozen evidence\"";
            assertThat(f.baselinePayload).contains(marker);
            String broken = switch (corruption) {
                case "escape" -> f.baselinePayload.replace(marker, "\"catalogue\":\"\\q\"");
                case "newline" -> f.baselinePayload.replace(marker, "\"catalogue\":\"invalid\ncontext\"");
                case "truncated" -> f.baselinePayload.substring(0, f.baselinePayload.indexOf(marker)) + "\"catalogue\":\"unterminated";
                default -> throw new AssertionError(corruption);
            };
            f.replaceBaseline(broken);
            var before = f.ownership();
            assertThatThrownBy(() -> f.proposals.get(f.projectId, f.requirementId, "proposal", "owner", f.context))
                    .isInstanceOf(PortfolioException.class)
                    .hasMessage("Stored reformulation baseline does not match proposal identity");
            assertThatThrownBy(() -> f.recovery.heartbeat(f.claim)).isInstanceOf(PortfolioException.class)
                    .hasMessage("Stored reformulation baseline does not match proposal identity");
            assertThat(f.ownership()).isEqualTo(before);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"originalHash", "sourceVersion", "snapshot", "scope", "language", "algorithm",
            "blankSnapshotPayload", "nullContext", "nullContextValue", "objectContextValue"})
    void controlReadRetainsAllOrdinaryBaselineIntegrityChecks(String corruption) {
        try (var f = new Fixture(false)) {
            var malformed = (ObjectNode) f.mapper.readTree(f.baselinePayload);
            switch (corruption) {
                case "originalHash" -> malformed.put("originalTextHash", "f".repeat(64));
                case "sourceVersion" -> malformed.put("sourceVersionId", f.sourceVersionId + 1);
                case "snapshot" -> malformed.put("snapshotId", "another-snapshot");
                case "scope" -> ((ObjectNode) malformed.path("scope")).put("branch", "another-branch");
                case "language" -> malformed.put("language", "fr");
                case "algorithm" -> malformed.put("algorithmVersion", " ");
                case "blankSnapshotPayload" -> malformed.put("snapshotPayload", " \t\n");
                case "nullContext" -> malformed.putNull("frozenContext");
                case "nullContextValue" -> ((ObjectNode) malformed.path("frozenContext")).putNull("catalogue");
                case "objectContextValue" -> ((ObjectNode) malformed.path("frozenContext")).putObject("catalogue").put("unexpected", true);
                default -> throw new AssertionError(corruption);
            }
            f.replaceBaseline(f.mapper.writeValueAsString(malformed));
            var ownership = f.ownership();
            assertThatThrownBy(() -> f.proposals.get(f.projectId, f.requirementId, "proposal", "owner", f.context))
                    .isInstanceOf(PortfolioException.class)
                    .hasMessage("Stored reformulation baseline does not match proposal identity");
            assertThatThrownBy(() -> f.recovery.heartbeat(f.claim))
                    .isInstanceOf(PortfolioException.class)
                    .hasMessage("Stored reformulation baseline does not match proposal identity");
            assertThat(f.ownership()).isEqualTo(ownership);
            assertThatThrownBy(() -> f.recovery.completeCheckpoint(f.claim, "NODE", FINGERPRINT, "{}"))
                    .isInstanceOf(PortfolioException.class);
            f.transaction(em -> assertThat(em.createQuery("select count(c) from ReformulationNodeCheckpoint c", Long.class)
                    .getSingleResult()).isZero());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"repository", "workspace", "branch", "project", "requirement", "proposal", "run",
            "actor", "model", "provider", "endpoint", "sourceRevision"})
    void controlReadRejectsForeignScopeAndChangedPersistedDispatch(String changed) {
        try (var f = new Fixture(false)) {
            var original = f.claim.dispatch();
            var context = original.context();
            var run = original.run();
            if (List.of("repository", "workspace", "branch").contains(changed))
                context = new WorkspaceContext(context.username(), changed.equals("workspace") ? "foreign-workspace" : context.workspaceId(),
                        changed.equals("branch") ? "foreign-branch" : context.currentBranch(),
                        changed.equals("repository") ? "foreign-repository" : context.repositoryId());
            if (List.of("run", "model", "provider", "sourceRevision").contains(changed))
                run = new ReformulationDtos.Run(changed.equals("run") ? "foreign-run" : run.id(), run.proposalId(),
                        changed.equals("sourceRevision") ? run.sourceRevision() + 1 : run.sourceRevision(), run.status(),
                        changed.equals("provider") ? "another-provider" : run.provider(), changed.equals("model") ? "another-model" : run.model(),
                        run.promptVersion(), run.schemaVersion(), run.promptContent(), run.failureCode(), run.resultRevision(), run.candidate(),
                        run.actor(), run.createdAt(), run.reconcileContext(), run.providerBinding());
            var changedDispatch = new ReformulationRecoveryService.Dispatch(
                    changed.equals("project") ? f.projectId + 1 : f.projectId,
                    changed.equals("requirement") ? f.requirementId + 1 : f.requirementId,
                    changed.equals("proposal") ? "foreign-proposal" : original.proposalId(),
                    changed.equals("actor") ? "another-actor" : original.actor(), context, run,
                    changed.equals("endpoint") ? "another-endpoint" : original.endpointHash());
            var token = new ReformulationRecoveryService.Claim(changedDispatch, f.claim.owner(), f.claim.epoch());
            var ownership = f.ownership();
            assertThatThrownBy(() -> f.recovery.heartbeat(token)).isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.recovery.completeCheckpoint(token, "NODE", FINGERPRINT, "{}"))
                    .isInstanceOf(PortfolioException.class);
            assertThat(f.ownership()).isEqualTo(ownership);
        }
    }

    @Test
    void releasedOldEpochCannotRenewWriteReplayOrFinalizeTheSuccessor() {
        try (var f = new Fixture(false)) {
            assertThat(f.recovery.releaseUnadmitted(f.claim)).isTrue();
            var successor = f.recovery.claim(f.claim.dispatch(), "worker-b").orElseThrow();
            assertThat(successor.epoch()).isEqualTo(f.claim.epoch() + 1);
            assertThat(f.recovery.completeCheckpoint(successor, "NODE", FINGERPRINT, "{\"accepted\":true}"))
                    .isEqualTo("{\"accepted\":true}");
            var ownership = f.ownership();
            assertThat(f.recovery.heartbeat(f.claim)).isFalse();
            assertThatThrownBy(() -> f.recovery.checkpoint(f.claim, "NODE", FINGERPRINT))
                    .isInstanceOf(PortfolioException.class).hasMessage("REFORMULATION_LEASE_LOST");
            assertThatThrownBy(() -> f.recovery.completeCheckpoint(f.claim, "NODE", FINGERPRINT, "{}"))
                    .isInstanceOf(PortfolioException.class).hasMessage("REFORMULATION_LEASE_LOST");
            assertThat(f.recovery.finish(f.claim, null, "LATE_FAILURE")).isFalse();
            assertThat(f.ownership()).isEqualTo(ownership);
            assertThat(f.recovery.checkpoint(successor, "NODE", FINGERPRINT)).contains("{\"accepted\":true}");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"proposal", "run"})
    void heartbeatHoldsBothActualRowLocksUntilTheOutermostTransactionCommits(String row) throws Exception {
        try (var f = new Fixture(false); var workers = Executors.newFixedThreadPool(2)) {
            var locked = new CountDownLatch(1);
            var attempted = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var holder = workers.submit(() -> f.transaction(em -> {
                assertThat(f.recovery.heartbeat(f.claim)).isTrue();
                locked.countDown();
                await(release);
            }));
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
                var writer = workers.submit(() -> f.transaction(em -> em.unwrap(org.hibernate.Session.class).doWork(connection -> {
                    String statement = row.equals("proposal")
                            ? "update reformulation_proposal set current_revision = current_revision where id = ? and scope_key = ?"
                            : "update reformulation_run set run_payload = run_payload where id = ? and scope_key = ?";
                    try (var update = connection.prepareStatement(statement)) {
                        update.setString(1, row.equals("proposal") ? "proposal" : f.claim.dispatch().run().id());
                        update.setString(2, f.scope);
                        attempted.countDown();
                        assertThat(update.executeUpdate()).isEqualTo(1);
                    }
                })));
                assertThat(attempted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> writer.get(250, TimeUnit.MILLISECONDS))
                        .as("A second database connection cannot update %s under its control lock", row)
                        .isInstanceOf(TimeoutException.class);
                release.countDown();
                writer.get(10, TimeUnit.SECONDS);
                holder.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) throw new AssertionError("Test transaction was not released");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new AssertionError(interrupted);
        }
    }

    private static final class CountingCodec extends PortfolioJsonCodec {
        final AtomicInteger fullBaselineReads = new AtomicInteger();
        CountingCodec(JsonMapper mapper) { super(mapper); }
        @Override public <T> T read(String payload, Class<T> type) {
            if (type == ReformulationBaseline.class) fullBaselineReads.incrementAndGet();
            return super.read(payload, type);
        }
        @Override public <T> T read(Reader payload, Class<T> type) {
            if (type == ReformulationBaseline.class) fullBaselineReads.incrementAndGet();
            return super.read(payload, type);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final WorkspaceContext context = new WorkspaceContext("owner", "workspace", "draft", "repository");
        final String scope = PortfolioScope.key("owner", context);
        final JsonMapper mapper = JsonMapper.builder().build();
        final CountingCodec json = new CountingCodec(mapper);
        final SessionFactory factory;
        final JpaTransactionManager transactions;
        final EntityManager shared;
        final ReformulationService proposals;
        final ReformulationRecoveryService recovery;
        ReformulationRecoveryService.Claim claim;
        Long projectId, requirementId, sourceVersionId;
        String baselinePayload;

        Fixture(boolean large) {
            var configuration = new Configuration()
                    .setProperty("hibernate.connection.driver_class", "org.hsqldb.jdbc.JDBCDriver")
                    .setProperty("hibernate.connection.url", "jdbc:hsqldb:mem:reformulation-control-" + UUID.randomUUID() + ";shutdown=true")
                    .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                    .setProperty("hibernate.generate_statistics", "true")
                    .setProperty("hibernate.session.events.log", "false")
                    .setProperty("hibernate.search.enabled", "false");
            for (var type : List.of(ArchitectureProject.class, ProjectRequirement.class, ProjectRequirementVersion.class,
                    RequirementAnalysisJob.class, RequirementAnalysisSnapshot.class, SnapshotReference.class,
                    ReformulationProposal.class, ReformulationRevision.class, ReformulationRun.class,
                    ReformulationRecoveryLease.class, ReformulationNodeCheckpoint.class)) configuration.addAnnotatedClass(type);
            factory = configuration.buildSessionFactory();
            try {
            transactions = new JpaTransactionManager(factory);
            shared = SharedEntityManagerCreator.createSharedEntityManager(factory);
            var repositories = new JpaRepositoryFactory(shared);
            var projects = proxied(new ProjectPortfolioService(repositories.getRepository(ArchitectureProjectRepository.class),
                    repositories.getRepository(ProjectRequirementRepository.class), repositories.getRepository(ProjectRequirementVersionRepository.class),
                    null, null, null, json, null));
            var proposalRows = repositories.getRepository(ReformulationProposalRepository.class);
            var runRows = repositories.getRepository(ReformulationRunRepository.class);
            var checkpoints = new ReformulationCheckpointStore(repositories.getRepository(ReformulationNodeCheckpointRepository.class), json);
            proposals = proxied(new ReformulationService(projects, repositories.getRepository(ProjectRequirementVersionRepository.class),
                    repositories.getRepository(RequirementAnalysisSnapshotRepository.class), null, null, proposalRows,
                    repositories.getRepository(ReformulationRevisionRepository.class), json, runRows, checkpoints, null));
            var controls = new ReformulationControlReader(projects, new ReformulationAncestryRepository(shared),
                    repositories.getRepository(ReformulationRevisionRepository.class), json, shared);
            var recoveryTarget = new ReformulationRecoveryService(proposals, controls, checkpoints, json, 120_000, 3);
            ReflectionTestUtils.setField(recoveryTarget, "em", shared);
            recovery = proxied(recoveryTarget);
            transaction(em -> seed(em, large));
            var dispatch = recovery.enqueue(projectId, requirementId, "proposal", 1, "CUSTOM_OPENAI", "frozen-model",
                    "prompt-v1", "schema-v1", "Frozen prompt", Map.of(), "endpoint-hash", "owner", context);
            claim = recovery.claim(dispatch, "worker-a").orElseThrow();
            } catch (RuntimeException | Error failure) {
                factory.close(); throw failure;
            }
        }

        private void seed(EntityManager em, boolean large) {
            Instant now = Instant.parse("2026-11-30T00:00:00Z");
            var project = new ArchitectureProject(scope, context.workspaceId(), "owner", "P", "Project", "", ProjectStatus.PLANNING, now);
            em.persist(project); projectId = project.getId();
            var requirement = new ProjectRequirement(project, "R", "Retain evidence", RequirementStatus.APPROVED, 50,
                    Criticality.HIGH, RequirementType.FUNCTIONAL, ReviewStatus.PROPOSED, "owner", now);
            em.persist(requirement); requirementId = requirement.getId();
            var version = new ProjectRequirementVersion(requirement, 1, ORIGINAL, StableIdentityHash.sha256(ORIGINAL),
                    "Original", "owner", now, null, null, null, null, null, null);
            em.persist(version); sourceVersionId = version.getId();
            requirement.pointToVersion(version.getId(), now);
            var job = new RequirementAnalysisJob("analysis-job", project, "operation", "CUSTOM_OPENAI", 10, "owner", context.workspaceId(), 1, now);
            em.persist(job);
            em.persist(new RequirementAnalysisSnapshot("snapshot", project, requirement, version, job,
                    AnalysisStatus.PARTIAL, "analysis-reference", "CUSTOM_OPENAI", "frozen-model", "p".repeat(64), "t".repeat(64),
                    context.workspaceId(), context.currentBranch(), "c".repeat(40), "owner", now, 1L, 0, null,
                    "{}", null, null, null));
            String retained = large ? "Frozen evidence é ".repeat(80_000) : "Frozen evidence";
            var baseline = new ReformulationBaseline(new ReformulationBaseline.Scope(context.repositoryId(), context.workspaceId(),
                    context.currentBranch(), projectId, requirementId), sourceVersionId, ORIGINAL, StableIdentityHash.sha256(ORIGINAL),
                    "snapshot", large ? json.write(Map.of("retained", retained)) : "{}",
                    Map.of("catalogue", retained, "snapshotDetail", retained), "en", "reformulation-v1");
            baselinePayload = json.write(baseline);
            em.persist(new ReformulationProposal("proposal", scope, projectId, requirementId, sourceVersionId,
                    "snapshot", baselinePayload, "owner", now));
            var revision = new ReformulationDtos.Revision(1, null, ORIGINAL, List.of(), List.of(), List.of(), List.of(),
                    new ValidationReport(List.of()), "owner", now, "Original draft");
            em.persist(new ReformulationRevision("proposal", scope, 1, json.write(revision)));
        }

        ReformulationDtos.Revision appendReviewableRevision() {
            Instant at = Instant.parse("2026-11-30T00:01:00Z");
            String wording = "Availability is 99.95 %.";
            var statement = new Statement("model-value", wording, List.of(), Statement.Provenance.MODEL_ADDITION,
                    List.of(), List.of("review-question"), null, Statement.EditingOrigin.MODEL, "UNREVIEWED");
            var question = new DecisionQuestion("review-question", new DecisionQuestion.Key("review", "method", "CP"),
                    "Review method?", List.of(), List.of("model-value"),
                    new DecisionQuestion.AnswerSchema(DecisionQuestion.AnswerSchema.Kind.TEXT, List.of(), null, null, null),
                    List.of(), List.of(), "Retain audit", DecisionQuestion.State.ANSWERED);
            var answer = new DecisionAnswer("answer", "review-question", "proposal", 2, List.of("Manual audit"),
                    DecisionQuestion.State.ANSWERED, "owner", at, "Explicit review method");
            var revision = new ReformulationDtos.Revision(2, 1L, ORIGINAL + "\n\n" + wording,
                    List.of(new Section("CP", "CP", "Capabilities", "Retained section", List.of(), List.of("model-value"), List.of("review-question"))),
                    List.of(statement), List.of(question), List.of(answer),
                    new ValidationReport(List.of(new ValidationReport.Finding(ValidationReport.Kind.CONFLICT,
                            "RETAINED_FINDING", "Retain prior review", List.of(), List.of()))),
                    "owner", at, "Reviewable revision", new ReformulationImpact(List.of(), List.of(), List.of(), List.of("edge-retained"), false),
                    new ReformulationDtos.VariantOrigin("origin-proposal", 7));
            transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, requirementId);
                var next = new ProjectRequirementVersion(requirement, 2, wording, StableIdentityHash.sha256(wording),
                        "Changed active requirement", "owner", at, null, null, null, null, null, null);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), at);
                em.find(ReformulationProposal.class, "proposal").advanceRevision();
                em.persist(new ReformulationRevision("proposal", scope, 2, json.write(revision)));
            });
            return revision;
        }

        void resetReads() { factory.getStatistics().clear(); json.fullBaselineReads.set(0); }
        void assertNoFullBaselineReads() {
            assertThat(json.fullBaselineReads).as("Control traffic must not reconstruct full frozen evidence").hasValue(0);
            assertThat(factory.getStatistics().getEntityStatistics(ReformulationProposal.class.getName()).getLoadCount())
                    .as("A full proposal entity eagerly loads its large baseline column").isZero();
            assertThat(factory.getStatistics().getEntityStatistics(RequirementAnalysisSnapshot.class.getName()).getLoadCount()).isZero();
        }
        List<Object> ownership() {
            return new TransactionTemplate(transactions).execute(status -> Arrays.asList(shared.createQuery(
                            "select l.ownerId, l.epoch, l.leaseUntil, l.active from ReformulationRecoveryLease l where l.runId=:run", Object[].class)
                    .setParameter("run", claim.dispatch().run().id()).getSingleResult()));
        }
        String storedBaseline() {
            return new TransactionTemplate(transactions).execute(status -> shared.createQuery(
                    "select p.baselinePayload from ReformulationProposal p where p.id='proposal'", String.class).getSingleResult());
        }
        void replaceBaseline(String payload) {
            transaction(em -> em.unwrap(org.hibernate.Session.class).doWork(connection -> {
                try (var statement = connection.prepareStatement("update reformulation_proposal set baseline_payload=? where id=? and scope_key=?")) {
                    statement.setString(1, payload); statement.setString(2, "proposal"); statement.setString(3, scope);
                    assertThat(statement.executeUpdate()).isEqualTo(1);
                }
            }));
        }
        void transaction(Consumer<EntityManager> work) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> work.accept(shared));
        }
        @SuppressWarnings("unchecked") private <T> T proxied(T target) {
            var proxy = new ProxyFactory(target); proxy.setProxyTargetClass(true);
            proxy.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
            return (T) proxy.getProxy();
        }
        @Override public void close() { factory.close(); }
    }
}

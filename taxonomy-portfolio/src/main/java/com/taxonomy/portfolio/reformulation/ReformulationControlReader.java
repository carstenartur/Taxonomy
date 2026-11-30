package com.taxonomy.portfolio.reformulation;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.portfolio.service.PortfolioScope;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.reformulation.ModelValueReview;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.jdk.StringDeserializer;

import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;

/** Validates control authority without hydrating the proposal's immutable evidence archive. */
@Component
class ReformulationControlReader {
    record Identity(String id, String scopeKey) {}
    private record Header(Long sourceVersionId, String snapshotId, long currentRevision) {}

    private final ProjectPortfolioService projects;
    private final ReformulationAncestryRepository baselines;
    private final ReformulationRevisionRepository revisions;
    private final PortfolioJsonCodec json;
    private final EntityManager entities;

    ReformulationControlReader(ProjectPortfolioService projects, ReformulationAncestryRepository baselines,
            ReformulationRevisionRepository revisions, PortfolioJsonCodec json, EntityManager entities) {
        this.projects = projects; this.baselines = baselines; this.revisions = revisions;
        this.json = json; this.entities = entities;
    }

    /** Caller owns the transaction and continues with run and execution-lease locks in that order. */
    Identity lock(Long projectId, Long requirementId, String id, String actor, WorkspaceContext context) {
        String scope = PortfolioScope.key(actor, context);
        Header header = lockHeader(projectId, requirementId, id, scope);
        // Retain the current project/requirement check after acquiring the proposal lock.
        projects.requireRequirement(projectId, requirementId, actor, context);
        var row = baselines.read(id, scope, requirementId, header.sourceVersionId(), reader -> {
            try { return json.read(reader, BaselineIdentity.class); }
            catch (PortfolioException invalid) { throw invalidBaseline(); }
        }).orElseThrow(() -> PortfolioException.notFound("Reformulation proposal not found"));
        var baseline = row.baseline();
        var expected = new ReformulationBaseline.Scope(PortfolioScope.repositoryId(context), PortfolioScope.workspaceId(context),
                PortfolioScope.branch(context), projectId, requirementId);
        if (baseline == null || !expected.equals(baseline.scope())
                || !Objects.equals(row.projectId(), projectId) || !Objects.equals(row.requirementId(), requirementId)
                || !Objects.equals(header.sourceVersionId(), row.sourceVersionId())
                || !Objects.equals(header.snapshotId(), row.snapshotId())
                || !Objects.equals(header.sourceVersionId(), baseline.sourceVersionId())
                || !Objects.equals(header.snapshotId(), baseline.snapshotId())) throw invalidBaseline();

        // get() previously checked this revision as well. Keep those semantic checks,
        // but use the original already validated above instead of decoding the baseline again.
        var revision = json.read(revisions.findPayloadByProposalIdAndNumberAndScopeKey(id, header.currentRevision(), scope)
                .orElseThrow(() -> PortfolioException.notFound("Proposal revision not found")), ReformulationDtos.Revision.class);
        ModelValueReview.update(revision.validation(), baseline.originalText(), revision.text(),
                revision.statements(), revision.questions(), revision.answers());
        return new Identity(id, scope);
    }

    private Header lockHeader(Long projectId, Long requirementId, String id, String scope) {
        Session session = session();
        return session.doReturningWork(connection -> {
            String sql = lockingSql(connection.getMetaData().getDatabaseProductName(),
                    "source_version_id, snapshot_id, current_revision", "reformulation_proposal",
                    "id = ? and project_id = ? and requirement_id = ? and scope_key = ?");
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, id); statement.setObject(2, projectId);
                statement.setObject(3, requirementId); statement.setString(4, scope);
                try (var row = statement.executeQuery()) {
                    if (!row.next()) throw PortfolioException.notFound("Reformulation proposal not found");
                    return new Header(row.getObject(1, Long.class), row.getString(2), row.getLong(3));
                }
            }
        });
    }

    /** A composite lazy Run→Proposal association can still hydrate its large baseline. */
    ReformulationDtos.Run lockRun(Identity proposal, String runId) {
        return session().doReturningWork(connection -> {
            String sql = lockingSql(connection.getMetaData().getDatabaseProductName(),
                    "run_payload", "reformulation_run", "id = ? and proposal_id = ? and scope_key = ?");
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, runId); statement.setString(2, proposal.id()); statement.setString(3, proposal.scopeKey());
                try (var row = statement.executeQuery()) {
                    if (!row.next()) throw PortfolioException.notFound("Synthesis run not found");
                    return json.read(row.getString(1), ReformulationDtos.Run.class);
                }
            }
        });
    }

    private Session session() {
        Session session = entities.unwrap(Session.class);
        if (!session.isJoinedToTransaction()) throw new IllegalStateException("Reformulation control requires an active transaction");
        // JDBC does not auto-flush pending aggregate writes in a joined transaction.
        if (session.getHibernateFlushMode() != FlushMode.MANUAL && session.isDirty()) session.flush();
        return session;
    }

    private static String lockingSql(String product, String columns, String table, String predicate) throws SQLException {
        String lockedTable = switch (product) {
            case "PostgreSQL", "Oracle", "HSQL Database Engine" -> table;
            case "Microsoft SQL Server" -> table + " with (updlock, rowlock)";
            default -> throw new SQLException("Unsupported reformulation control lock database: " + product);
        };
        return "select " + columns + " from " + lockedTable + " where " + predicate
                + (product.equals("Microsoft SQL Server") ? "" : " for update");
    }

    private static PortfolioException invalidBaseline() {
        return PortfolioException.conflict("Stored reformulation baseline does not match proposal identity");
    }

    /** Constructor validation remains identical; irrelevant context strings need not be retained. */
    private record BaselineIdentity(ReformulationBaseline.Scope scope, long sourceVersionId,
                                    String snapshotId, String originalText) {
        @JsonCreator
        static BaselineIdentity from(@JsonProperty("scope") ReformulationBaseline.Scope scope,
                @JsonProperty("sourceVersionId") long sourceVersionId, @JsonProperty("originalText") String originalText,
                @JsonProperty("originalTextHash") String originalTextHash, @JsonProperty("snapshotId") String snapshotId,
                @JsonProperty("snapshotPayload") String snapshotPayload,
                @JsonProperty("frozenContext") @JsonDeserialize(contentUsing = ContextText.class) Map<String, String> context,
                @JsonProperty("language") String language, @JsonProperty("algorithmVersion") String algorithmVersion) {
            new ReformulationBaseline(scope, sourceVersionId, originalText, originalTextHash,
                    snapshotId, snapshotPayload, context, language, algorithmVersion);
            return new BaselineIdentity(scope, sourceVersionId, snapshotId, originalText);
        }
    }

    private static final class ContextText extends ValueDeserializer<String> {
        @Override public String deserialize(JsonParser parser, DeserializationContext context) {
            // Jackson skips lazy string contents when advancing. Nulls, malformed
            // values and ordinary scalar coercions retain the normal map contract.
            if (parser.hasToken(JsonToken.VALUE_STRING)) return "";
            return StringDeserializer.instance.deserialize(parser, context);
        }
    }
}

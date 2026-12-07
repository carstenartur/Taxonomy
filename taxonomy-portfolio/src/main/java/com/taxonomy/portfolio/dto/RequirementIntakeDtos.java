package com.taxonomy.portfolio.dto;

import com.taxonomy.dto.AnalysisLanguage;
import java.util.List;

/** Read-only suggestions; none of these values authorizes or performs a mutation. */
public final class RequirementIntakeDtos {
    private RequirementIntakeDtos() { }
    public enum Status { COMPLETE, PARTIAL, UNAVAILABLE, FAILED }
    public enum Classification { DUPLICATE, CHANGE, ADDITION, CONFLICT, NONE }
    public record Request(Long projectId, String title, String text, AnalysisLanguage analysisLanguage) { }
    public record Scope(String repositoryId, String workspaceId, String workspaceScopeKey, String branch) { }
    public record Coverage(int scanned, int admitted, boolean truncated) { }
    public record SearchedRepository(String repositoryId, String branch, String title, String sourceCommit,
                                     boolean modelInspected) { }
    public record SearchedProject(Long id, String projectKey, String title) { }
    public record SearchScope(Long projectId, List<SearchedRepository> repositories, List<SearchedProject> projects) {
        public SearchScope {
            repositories = List.copyOf(repositories);
            projects = List.copyOf(projects);
        }
        public SearchScope(Long projectId, List<SearchedRepository> repositories) {
            this(projectId, repositories, List.of());
        }
    }
    public record OrganizationRef(String id, String title) { }
    public record RelationEndpoint(String id, String title, OrganizationRef organization) { }
    public record DirectedRelation(RelationEndpoint source, String type, RelationEndpoint target, String provenance) { }
    public record Candidate(String id, String kind, String repositoryId, String workspaceId, String branch,
                            Long projectId, String projectKey, Long requirementId, Long requirementVersionId,
                            String requirementKey, String title, String text, String contentHash,
                            Classification classification, String rationale, List<String> quotes,
                            List<String> actions, String sourceCommit, String sourceVersion, String sourceObjectId,
                            OrganizationRef organization, DirectedRelation relation) {
        public Candidate { quotes = List.copyOf(quotes); actions = List.copyOf(actions); }
        public Candidate(String id, String kind, String repositoryId, String workspaceId, String branch,
                         Long projectId, String projectKey, Long requirementId, Long requirementVersionId,
                         String requirementKey, String title, String text, String contentHash,
                         Classification classification, String rationale, List<String> quotes, List<String> actions,
                         String sourceCommit, String sourceVersion, String sourceObjectId) {
            this(id, kind, repositoryId, workspaceId, branch, projectId, projectKey, requirementId, requirementVersionId,
                    requirementKey, title, text, contentHash, classification, rationale, quotes, actions, sourceCommit,
                    sourceVersion, sourceObjectId, null, null);
        }
        public Candidate(String id, String kind, String repositoryId, String workspaceId, String branch,
                         Long projectId, String projectKey, Long requirementId, Long requirementVersionId,
                         String requirementKey, String title, String text, String contentHash,
                         Classification classification, String rationale, List<String> quotes, List<String> actions,
                         String sourceCommit, String sourceVersion) {
            this(id, kind, repositoryId, workspaceId, branch, projectId, projectKey, requirementId,
                    requirementVersionId, requirementKey, title, text, contentHash, classification, rationale,
                    quotes, actions, sourceCommit, sourceVersion, null);
        }
        public Candidate(String id, String kind, String repositoryId, String workspaceId, String branch,
                         Long projectId, String projectKey, Long requirementId, Long requirementVersionId,
                         String requirementKey, String title, String text, String contentHash,
                         Classification classification, String rationale, List<String> quotes, List<String> actions) {
            this(id, kind, repositoryId, workspaceId, branch, projectId, projectKey, requirementId,
                    requirementVersionId, requirementKey, title, text, contentHash, classification, rationale,
                    quotes, actions, null, null);
        }
        public Candidate assessed(Classification classification, String rationale, List<String> quotes) {
            return new Candidate(id, kind, repositoryId, workspaceId, branch, projectId, projectKey,
                    requirementId, requirementVersionId, requirementKey, title, text, contentHash,
                    classification, rationale, quotes, actions, sourceCommit, sourceVersion, sourceObjectId, organization, relation);
        }
    }
    public record Response(Status status, String code, String inputHash, Scope scope, String provider,
                           Coverage coverage, List<Candidate> candidates, boolean manualReviewRequired, SearchScope searchScope) {
        public Response { candidates = List.copyOf(candidates); }
        public Response(Status status, String code, String inputHash, Scope scope, String provider,
                        Coverage coverage, List<Candidate> candidates, boolean manualReviewRequired) {
            this(status, code, inputHash, scope, provider, coverage, candidates, manualReviewRequired, null);
        }
    }
}

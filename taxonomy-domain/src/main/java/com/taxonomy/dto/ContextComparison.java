package com.taxonomy.dto;

import java.util.List;

/**
 * Result of comparing two architecture contexts.
 *
 * <p>Provides a multi-level view of changes:
 * <ol>
 *   <li><b>Summary</b> — counts of added/changed/removed elements and relations</li>
 *   <li><b>Semantic changes</b> — individual change descriptions</li>
 *   <li><b>Findings</b> — changes to directed relations supported by a recorded review</li>
 *   <li><b>Raw DSL diff</b> — textual diff for expert users</li>
 * </ol>
 *
 * @param left          the left (older/source) context reference
 * @param right         the right (newer/target) context reference
 * @param summary       change counts
 * @param changes       individual semantic changes
 * @param rawDslDiff    raw DSL text diff (optional, may be null)
 * @param findings     version-bound semantic review findings
 */
public record ContextComparison(
    ContextRef left,
    ContextRef right,
    DiffSummary summary,
    List<SemanticChange> changes,
    String rawDslDiff,
    List<SemanticFinding> findings
) {
    public ContextComparison {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public ContextComparison(ContextRef left, ContextRef right, DiffSummary summary,
                             List<SemanticChange> changes, String rawDslDiff) {
        this(left, right, summary, changes, rawDslDiff, List.of());
    }

    public record RelationIdentity(String id, String sourceId, String relationType, String targetId) {}

    public record ReviewedRequirementVersion(String requirementId, int version, String contentHash) {}

    public record SemanticFinding(String code, String sourceCommit, String targetCommit,
                                  RelationIdentity beforeRelation, RelationIdentity afterRelation,
                                  List<ReviewedRequirementVersion> reviewedRequirements) {
        public SemanticFinding { reviewedRequirements = List.copyOf(reviewedRequirements); }
    }

    /**
     * Counts of changes grouped by category.
     *
     * @param elementsAdded    number of new elements
     * @param elementsChanged  number of modified elements
     * @param elementsRemoved  number of deleted elements
     * @param relationsAdded   number of new relations
     * @param relationsChanged number of modified relations
     * @param relationsRemoved number of deleted relations
     */
    public record DiffSummary(
        int elementsAdded,
        int elementsChanged,
        int elementsRemoved,
        int relationsAdded,
        int relationsChanged,
        int relationsRemoved
    ) {
        public int totalChanges() {
            return elementsAdded + elementsChanged + elementsRemoved
                 + relationsAdded + relationsChanged + relationsRemoved;
        }
    }
}

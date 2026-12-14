package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** Frozen navigation and model evidence. Passages are exact source occurrences, not functional duties. */
public record RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages,
                                         List<Witness> witnesses, String stopReason,
                                         @JsonInclude(JsonInclude.Include.NON_EMPTY) List<RequirementDuty> duties,
                                         @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ExternalHandoffEvidence.View> externalHandoffs,
                                         @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ArchitectureFragmentMatch> architectureFragments,
                                         @JsonInclude(JsonInclude.Include.NON_NULL) ProcurementWorkflowDesign operationalDesign,
                                         @JsonInclude(JsonInclude.Include.NON_EMPTY) List<OrganizationBlockMatch> organizationBlocks) {
    public RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages, List<Witness> witnesses,
            String stopReason, List<RequirementDuty> duties, List<ExternalHandoffEvidence.View> externalHandoffs,
            List<ArchitectureFragmentMatch> architectureFragments, ProcurementWorkflowDesign operationalDesign) {
        this(version, sourceSha256, passages, witnesses, stopReason, duties, externalHandoffs, architectureFragments,
                operationalDesign, List.of());
    }
    public RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages, List<Witness> witnesses,
            String stopReason, List<RequirementDuty> duties, List<ExternalHandoffEvidence.View> externalHandoffs,
            List<ArchitectureFragmentMatch> architectureFragments) {
        this(version, sourceSha256, passages, witnesses, stopReason, duties, externalHandoffs, architectureFragments, null);
    }
    /** Version 11 retains organization block suggestions independently from verified model claims. */
    public static final int CURRENT_VERSION = 11;

    public RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages,
            List<Witness> witnesses, String stopReason, List<RequirementDuty> duties, List<ExternalHandoffEvidence.View> externalHandoffs) {
        this(version, sourceSha256, passages, witnesses, stopReason, duties, externalHandoffs, List.of());
    }

    public RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages,
                                      List<Witness> witnesses, String stopReason, List<RequirementDuty> duties) {
        this(version, sourceSha256, passages, witnesses, stopReason, duties, List.of());
    }

    public RequirementEvidenceRegister(int version, String sourceSha256, List<Passage> passages,
                                      List<Witness> witnesses, String stopReason) {
        this(version, sourceSha256, passages, witnesses, stopReason, List.of());
    }
    public enum Kind { NODE_ASSESSMENT, SOURCE_CONTRIBUTION, VERIFIED_RELATION, OPEN_RELATION }
    public enum State { SUPPORTED, CONDITIONAL, UNRESOLVED, CONFLICT, NOT_APPLICABLE, OUT_OF_SCOPE }
    public enum Attribution { EXACT, NO_QUOTE, UNMATCHED, REPEATED, MULTIPLE_PASSAGES, OTHER_SOURCE }
    public record Passage(String id, SourceSpan span) {}
    /** Exact offsets are zero-based UTF-16 indices, with exclusive end. */
    public record Location(Attribution attribution, Integer passage, Integer start, Integer end) {}
    /** One assessed catalogue condition with its original requirement quote and hypothesis identity. */
    public record CatalogueCondition(String hypothesisId, String preparationId, int conditionIndex, String condition,
                                     RelationSearchModel.Applicability disposition, String requirementQuote,
                                     Location location, String rationale) {
        public CatalogueCondition {
            if (hypothesisId == null || hypothesisId.isBlank() || conditionIndex < 0 || condition == null || condition.isBlank()
                    || disposition != RelationSearchModel.Applicability.SATISFIED || requirementQuote == null
                    || requirementQuote.isBlank() || rationale == null || rationale.isBlank())
                throw new IllegalArgumentException("Invalid verified catalogue condition");
            Objects.requireNonNull(location);
        }
    }
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Witness(Kind kind, String nodeCode, List<String> counterparts, String relationType,
                          RelationSearchModel.Direction direction, String quote, Location location,
                          State state, String necessity, String scope, String condition, String interpretation,
                          String question, QuestionOwner questionOwner, List<CatalogueCondition> catalogueConditions,
                          @JsonInclude(JsonInclude.Include.NON_NULL) RequirementDuty.Claim duty,
                          @JsonInclude(JsonInclude.Include.NON_NULL) RelationSearchModel.Handoff confirmedHandoff) {
        public Witness(Kind kind, String nodeCode, List<String> counterparts, String relationType,
                       RelationSearchModel.Direction direction, String quote, Location location, State state, String necessity,
                       String scope, String condition, String interpretation, String question, QuestionOwner questionOwner,
                       List<CatalogueCondition> catalogueConditions) {
            this(kind, nodeCode, counterparts, relationType, direction, quote, location, state, necessity, scope,
                    condition, interpretation, question, questionOwner, catalogueConditions, null, null);
        }
        public Witness {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(state);
            Objects.requireNonNull(location);
            if (nodeCode == null || nodeCode.isBlank()) throw new IllegalArgumentException("Missing evidence node");
            if (necessity != null) RequirementNodeAssessment.Necessity.valueOf(necessity);
            if (scope != null) RequirementNodeAssessment.Scope.valueOf(scope);
            counterparts = counterparts == null ? List.of() : List.copyOf(counterparts);
            catalogueConditions = catalogueConditions == null ? List.of() : List.copyOf(catalogueConditions);
            if (kind == Kind.VERIFIED_RELATION) {
                if (counterparts.size() != 1 || counterparts.getFirst().isBlank() || counterparts.getFirst().equals(nodeCode)
                        || relationType == null || relationType.isBlank() || direction == null || necessity == null)
                    throw new IllegalArgumentException("Verified relationship requires two distinct endpoints, type, direction and necessity");
                if (!closedVerifiedClaim(RelationSearchModel.Necessity.valueOf(necessity), condition, quote, interpretation, question, questionOwner)
                        || location.attribution() == Attribution.NO_QUOTE || location.attribution() == Attribution.UNMATCHED)
                    throw new IllegalArgumentException("Verified relationship requires a closed decision with quotation and rationale");
                if (state != State.CONDITIONAL && (state != State.SUPPORTED || !catalogueConditions.isEmpty()
                        || !RelationSearchModel.Necessity.REQUIRED.name().equals(necessity) || condition != null && !condition.isBlank()))
                    throw new IllegalArgumentException("Invalid verified relationship state");
            } else if (!catalogueConditions.isEmpty()) throw new IllegalArgumentException("Catalogue conditions require a verified relationship");
            if (duty != null && (kind != Kind.NODE_ASSESSMENT || quote == null || !quote.contains(duty.quote())))
                throw new IllegalArgumentException("Duty extraction requires a source assessment quotation");
            if (confirmedHandoff != null && (kind != Kind.VERIFIED_RELATION || !"REQUIRED".equals(necessity) || !confirmedHandoff.matches(
                    counterparts.getFirst(), relationType, direction) || location.attribution() == Attribution.OTHER_SOURCE))
                throw new IllegalArgumentException("Confirmed duty step requires a verified relationship on this revision");
            if (confirmedHandoff != null && confirmedHandoff.branch() != null
                    && (state != State.CONDITIONAL || condition == null || !condition.contains(confirmedHandoff.branch().conditionQuote())))
                throw new IllegalArgumentException("Confirmed guarded steps must retain the original condition");
            quote = Objects.toString(quote, "");
            condition = Objects.toString(condition, "");
            question = Objects.toString(question, "");
            interpretation = Objects.toString(interpretation, "");
        }
    }
    private static boolean blank(String text) { return text == null || text.isBlank(); }

    private static boolean closedVerifiedClaim(RelationSearchModel.Necessity necessity, String conditionOrGroup,
            String quote, String rationale, String question, QuestionOwner owner) {
        return necessity != null && !blank(quote) && !blank(rationale) && blank(question) && owner == null
                && (necessity == RelationSearchModel.Necessity.REQUIRED || !blank(conditionOrGroup));
    }

    /** Counts nonblank source passages, including each attributed passage at most once. */
    public record TextPassageCoverage(int passages, int withEvidence) {
        public int unvisited() { return passages - withEvidence; }
    }

    public record Overview(int passages, int withEvidence, int unvisited, int unattributable,
                           int modelVerifiedWitnesses, Map<State, Integer> passagesByState, List<Integer> priorities, int omittedIssues) {}

    public RequirementEvidenceRegister {
        if (version < 1 || version > CURRENT_VERSION) throw new IllegalArgumentException("Unsupported passage inventory version");
        duties = duties == null ? List.of() : List.copyOf(duties);
        externalHandoffs = externalHandoffs == null ? List.of() : List.copyOf(externalHandoffs);
        organizationBlocks = OrganizationBlockMatch.checked(organizationBlocks);
        if (version < 11 && !organizationBlocks.isEmpty())
            throw new IllegalArgumentException("Historical evidence cannot carry published block suggestions");
        architectureFragments = architectureFragments == null ? List.of() : List.copyOf(architectureFragments);
        if (operationalDesign != null && (version < 9 || architectureFragments.stream().noneMatch(fragment ->
                operationalDesign.context().equals(ProcurementWorkflowDesign.scope(sourceSha256, fragment)))))
            throw new IllegalArgumentException("Operational design needs its admitted source and participants");
        if ((version < 8 && !architectureFragments.isEmpty()) || architectureFragments.size() > ArchitectureFragmentMatch.CURRENT_IDS.size()
                || architectureFragments.stream().map(ArchitectureFragmentMatch::id).distinct().count() != architectureFragments.size())
            throw new IllegalArgumentException("Invalid saved architecture fragment guidance");
        if (version < 6 && !externalHandoffs.isEmpty())
            throw new IllegalArgumentException("External delivery assessments require evidence version 6");
        for (var entry : externalHandoffs) {
            if (entry.state() == null || blank(entry.sourceId()) || blank(entry.predecessorSourceId())
                    || blank(entry.predecessorTargetId()) || entry.predecessorSourceId().equals(entry.predecessorTargetId())
                    || !(entry.sourceId().equals(entry.predecessorSourceId()) || entry.sourceId().equals(entry.predecessorTargetId()))
                    || blank(entry.inputState()) || blank(entry.outputState()) || entry.inputState().equals(entry.outputState())
                    || blank(entry.actorQuote()) || blank(entry.goalQuote()) || blank(entry.objectQuote())
                    || blank(entry.requirementQuote()) || entry.condition() == null || entry.recipientQuote() == null
                    || !entry.goalQuote().contains(entry.recipientQuote()) || entry.rationale() == null)
                throw new IllegalArgumentException("Invalid external delivery assessment");
            if (entry.state() == ExternalHandoffEvidence.State.VERIFIED_DESIGN
                    && (blank(entry.recipientQuote()) || blank(entry.rationale()) || !hasPredecessor(witnesses, entry)))
                throw new IllegalArgumentException("Verified external delivery requires its confirmed predecessor and recipient");
        }
        if (version == 1 && (!duties.isEmpty() || witnesses.stream().anyMatch(w -> w.duty() != null || w.confirmedHandoff() != null)))
            throw new IllegalArgumentException("Historical source evidence cannot carry a duty assessment");
        if (duties.stream().map(RequirementDuty::id).distinct().count() != duties.size())
            throw new IllegalArgumentException("Duplicate duty identity");
        passages = List.copyOf(passages);
        witnesses = List.copyOf(witnesses);
        if (sourceSha256 == null || !sourceSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid source revision");
        for (var witness : witnesses) {
            var location = witness.location();
            if ((location.passage() != null) != (location.attribution() == Attribution.EXACT))
                throw new IllegalArgumentException("Invalid passage attribution");
            if (location.passage() != null && (location.passage() < 0 || location.passage() >= passages.size()))
                throw new IllegalArgumentException("Invalid passage index");
        }
        stopReason = Objects.toString(stopReason, "");
    }

    private static boolean hasPredecessor(List<Witness> witnesses, ExternalHandoffEvidence.View entry) {
        for (var witness : witnesses) {
            var handoff = witness.confirmedHandoff();
            if (handoff == null || handoff.position() == RelationSearchModel.Handoff.Position.END
                    || "ASSIGNED_TO".equals(witness.relationType())) continue;
            String peer = witness.counterparts().getFirst();
            boolean outgoing = witness.direction() == RelationSearchModel.Direction.OUTGOING;
            String reached = handoff.transfer() == RelationSearchModel.Direction.OUTGOING ? peer : witness.nodeCode();
            if (entry.sourceId().equals(reached)
                    && entry.predecessorSourceId().equals(outgoing ? witness.nodeCode() : peer)
                    && entry.predecessorTargetId().equals(outgoing ? peer : witness.nodeCode())
                    && handoff.outputState().equals(entry.inputState()) && handoff.goalQuote().equals(entry.goalQuote())
                    && handoff.actorQuote().equals(entry.actorQuote()) && handoff.objectQuote().equals(entry.objectQuote())
                    && witness.condition().equals(entry.condition())
                    && (entry.condition().isEmpty() || handoff.branch() != null)) return true;
        }
        return false;
    }

    /** Also validate imported position-bearing evidence against the complete original on portable boundaries. */
    public void requireSource(String original) {
        if (original == null || !sourceSha256.equals(StableIdentityHash.sha256(original))
                || !passages.equals(inventory(original, sourceSha256)))
            throw new IllegalArgumentException("Evidence belongs to a different source revision");
        if (organizationBlocks.stream().anyMatch(block -> !block.evidence().matches(original)))
            throw new IllegalArgumentException("Published block wording differs from the original requirement");
        for (var fragment : architectureFragments) fragment.requireSource(original);
        if (operationalDesign != null) operationalDesign.context().requireSource(original);
        for (var entry : externalHandoffs) {
            if (!original.contains(entry.goalQuote()) || !original.contains(entry.actorQuote())
                    || !original.contains(entry.objectQuote()) || !original.contains(entry.requirementQuote())
                    || !original.contains(entry.condition()))
                throw new IllegalArgumentException("External delivery evidence belongs to a different requirement");
        }
        if (!duties.isEmpty()) {
            var findings = DutyInventory.modelFindings(sourceSha256, witnesses, version >= 3);
            duties.forEach(duty -> duty.validate(original, sourceSha256, witnesses, findings.getOrDefault(duty.id(), List.of()), version));
        }
        var resolver = new Resolver(original, passages);
        for (var witness : witnesses) {
            if (witness.duty() != null) witness.duty().requireSource(original);
            if (witness.confirmedHandoff() != null && !witness.confirmedHandoff().groundedIn(original))
                throw new IllegalArgumentException("Handoff belongs to a different requirement");
            var location = witness.location();
            if (location.attribution() == Attribution.OTHER_SOURCE) {
                if (location.passage() != null || location.start() != null || location.end() != null)
                    throw new IllegalArgumentException("Foreign evidence cannot identify a local source position");
                for (var condition : witness.catalogueConditions()) {
                    if (!condition.location().equals(location)) throw new IllegalArgumentException("Foreign catalogue condition has local position");
                }
                continue;
            }
            if (!location.equals(resolver.locate(witness.quote(), witness.duty())))
                throw new IllegalArgumentException("Evidence does not match the recorded source occurrence");
            for (var condition : witness.catalogueConditions()) {
                var expected = resolver.locate(condition.requirementQuote());
                if (expected.attribution() == Attribution.UNMATCHED || !condition.location().equals(expected))
                    throw new IllegalArgumentException("Catalogue condition does not match the recorded source occurrence");
            }
        }
    }

    private static List<Passage> inventory(String original, String hash) {
        return SourceSpan.passages(original).stream().map(span -> new Passage(passageId(hash, span), span)).toList();
    }

    public static String passageId(String hash, SourceSpan span) {
        return StableIdentityHash.sha256("requirement-passage-v1/" + hash + "/" + span.start() + "/" + span.end());
    }

    public RequirementEvidenceRegister withStopReason(String reason) {
        return stopReason.equals(reason) ? this : new RequirementEvidenceRegister(version, sourceSha256, passages, witnesses, reason, duties, externalHandoffs, architectureFragments, operationalDesign, organizationBlocks);
    }

    /** Restrict every affected catalogue endpoint; passage positions and the source revision are immutable. */
    public RequirementEvidenceRegister select(Set<String> codes) {
        var selected = new ArrayList<Witness>();
        var indices = new HashMap<Integer, Integer>();
        int index = -1;
        for (var w : witnesses) {
            index++;
            if (!codes.contains(w.nodeCode())) continue;
            if (codes.containsAll(w.counterparts())) {
                indices.put(index, selected.size());
                selected.add(w);
            } else if (w.kind() == Kind.OPEN_RELATION) {
                var targets = w.counterparts().stream().filter(codes::contains).toList();
                if (!targets.isEmpty()) selected.add(new Witness(w.kind(), w.nodeCode(), targets, w.relationType(),
                        w.direction(), w.quote(), w.location(), w.state(), w.necessity(), w.scope(), w.condition(),
                        w.interpretation(), w.question(), w.questionOwner(), w.catalogueConditions()));
            }
        }
        return new RequirementEvidenceRegister(version, sourceSha256, passages, selected, stopReason,
                DutyInventory.select(sourceSha256, duties, indices, selected, version),
                externalHandoffs.stream().filter(e -> codes.contains(e.sourceId())
                        && codes.contains(e.predecessorSourceId()) && codes.contains(e.predecessorTargetId())).toList(),
                architectureFragments.stream().map(f -> {
                    if (f.roles().stream().anyMatch(r -> r.reviewRole() != null)) return f.selectWorkflow(codes);
                    return !f.candidates().isEmpty() && f.candidates().stream().allMatch(b -> codes.contains(b.code())) ? f : null;
                }).filter(Objects::nonNull).toList(),
                operationalDesign != null && operationalDesign.context().selected(codes) ? operationalDesign : null,
                organizationBlocks.stream().filter(block -> block.elements().stream().allMatch(e -> codes.contains(e.code()))).toList());
    }

    /** Source wording and independently checked project paths have different evidentiary scopes. */
    public record WorkflowStep(String fragment, String edition, String role, SourceSpan source,
                               RequirementDuty.State modelState, List<Integer> witnesses,
                               @JsonInclude(JsonInclude.Include.NON_NULL) String operationalReviewId,
                               @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Integer> prerequisiteWitnesses) {}

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public List<WorkflowStep> getWorkflowSteps() {
        var steps = new ArrayList<WorkflowStep>();
        for (var fragment : architectureFragments) {
            if (fragment.status() != ArchitectureFragmentMatch.Status.SUGGESTED
                    && fragment.status() != ArchitectureFragmentMatch.Status.INCOMPLETE) continue;
            for (var role : fragment.roles()) {
                if (role.reviewRole() == null) continue;
                var duty = WorkflowPathEvidence.find(fragment, role, duties, witnesses, version);
                var operational = WorkflowPathEvidence.operational(operationalDesign, fragment, role, duties, witnesses);
                String reviewId = null;
                if (operational != null && (duty == null || duty.state() != RequirementDuty.State.CONFLICT)) {
                    duty = operational;
                    reviewId = operationalDesign.review().proposalId();
                }
                var direct = duty == null ? List.<Integer>of() : duty.witnessIndices();
                steps.add(new WorkflowStep(fragment.id(), fragment.version(), role.id(), role.evidence(),
                        duty == null ? RequirementDuty.State.OPEN : duty.state(),
                        direct, reviewId, duty == null ? List.of() : duty.prerequisites()));
            }
        }
        return List.copyOf(steps);
    }

    public String sourceText() {
        var text = new StringBuilder();
        for (var passage : passages) text.append(passage.span().exactText());
        return text.toString();
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public SourceProcessReview getSourceProcessReview() {
        var reading = SourceProcessReview.read(this);
        return reading == null ? null : reading.review();
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public RequirementOutcomeTrace getOutcomeTrace() { return RequirementOutcomeTrace.from(this); }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public TextPassageCoverage getTextPassageCoverage() {
        var nonblank = new java.util.BitSet(passages.size());
        for (int i = 0; i < passages.size(); i++) {
            if (!passages.get(i).span().exactText().isBlank()) nonblank.set(i);
        }
        var attributed = new java.util.BitSet(passages.size());
        for (var witness : witnesses) {
            Integer passage = witness.location().passage();
            if (passage != null && nonblank.get(passage)) attributed.set(passage);
        }
        return new TextPassageCoverage(nonblank.cardinality(), attributed.cardinality());
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public Overview getOverview() {
        var seen = new java.util.BitSet();
        var counts = new EnumMap<State, java.util.BitSet>(State.class);
        // Keep only the first three issues by severity, source position and stable capture order.
        var issues = new ArrayList<Integer>();
        int unattributable = 0, issueCount = 0, verified = 0;
        Integer architectureFollowUp = null;
        var order = java.util.Comparator.<Integer>comparingInt(i -> priority(witnesses.get(i)))
                .thenComparingInt(i -> Objects.requireNonNullElse(witnesses.get(i).location().start(), Integer.MAX_VALUE))
                .thenComparingInt(Integer::intValue);
        for (int i = 0; i < witnesses.size(); i++) {
            var w = witnesses.get(i);
            Integer passage = w.location().passage();
            if (passage == null) unattributable++;
            else {
                seen.set(passage);
                if (w.kind() == Kind.VERIFIED_RELATION) verified++;
                counts.computeIfAbsent(w.state(), ignored -> new java.util.BitSet()).set(passage);
            }
            if (w.location().attribution() != Attribution.OTHER_SOURCE && (w.state() == State.CONFLICT || w.state() == State.UNRESOLVED)) {
                issueCount++;
                if (architectureFollowUp == null && (w.kind() == Kind.OPEN_RELATION || w.questionOwner() == QuestionOwner.ARCHITECTURE))
                    architectureFollowUp = i;
                issues.add(i);
                issues.sort(order);
                if (issues.size() > 3) issues.removeLast();
            }
        }
        if (architectureFollowUp != null && !issues.contains(architectureFollowUp) && issues.stream().noneMatch(i ->
                witnesses.get(i).kind() == Kind.OPEN_RELATION || witnesses.get(i).questionOwner() == QuestionOwner.ARCHITECTURE)) {
            issues.set(issues.size() - 1, architectureFollowUp);
        }
        var totals = new EnumMap<State, Integer>(State.class);
        counts.forEach((state, units) -> totals.put(state, units.cardinality()));
        return new Overview(passages.size(), seen.cardinality(), passages.size() - seen.cardinality(),
                unattributable, verified, java.util.Collections.unmodifiableMap(totals), List.copyOf(issues), issueCount - issues.size());
    }

    /** Catalogue search and source extraction both have finite scope; coverage remains open. */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String getExtractionStatus() { return version == 1 ? "NOT_ASSESSED" : "PARTIAL"; }

    private static int priority(Witness w) {
        if (w.state() == State.CONFLICT) return 0;
        if ("REQUIRED".equals(w.necessity()) && "DELIVERY".equals(w.scope())) return 1;
        return 2;
    }

    /** Source contract shared by the passage register and cross-references in the decision tree. */
    public static boolean hasClosedVerifiedClaim(RelationSearchModel.Edge edge, String original) {
        var d = edge.evidence();
        if (d == null || d.outcome() != RelationSearchModel.Outcome.VERIFIED || edge.target() == null
                || edge.contribution() == null || edge.target().container() || edge.contribution().source().container()
                || Objects.equals(edge.target().id(), edge.contribution().source().id()) || edge.direction() == null
                || blank(edge.type()) || !Objects.equals(edge.target().id(), d.targetId()) || blank(d.contribution())
                || !d.preparedConditionsSupportedBy(original)) return false;
        boolean alternative = d.necessity() == RelationSearchModel.Necessity.ALTERNATIVE;
        return closedVerifiedClaim(d.necessity(), alternative ? d.alternativeGroup() : d.condition(), d.quote(),
                d.rationale(), d.question(), d.questionOwner()) && (alternative || blank(d.alternativeGroup()));
    }

    /** Called only when recording an analysis. Historical reads never synthesize an inventory. */
    public static RequirementEvidenceRegister freeze(String original, AnalysisResult result) {
        var saved = result.getRequirementEvidence();
        // Recalculate model findings while preserving the admitted evidence of this exact source revision.
        boolean sameSource = saved != null && saved.sourceSha256().equals(StableIdentityHash.sha256(original));
        return freeze(original, result.getNodeAssessments(), result.getRelationSearchReport(), result.getErrorMessage(),
                sameSource ? saved.architectureFragments() : List.of(),
                sameSource ? saved.organizationBlocks().stream().filter(block -> block.belongsTo(result.getModelBinding())
                        && block.evidence().matches(original)).toList() : List.of());
    }

    public static RequirementEvidenceRegister freeze(String original, Map<String, List<RequirementNodeAssessment>> claimsByNode,
                                                     RelationSearchReport report, String stopReason) {
        return freeze(original, claimsByNode, report, stopReason, List.of(), List.of());
    }

    public static RequirementEvidenceRegister freeze(String original, AnalysisResult result, CandidateCohort cohort) {
        var plan = cohort == null ? null : cohort.retrievalPlan();
        if (plan != null && (!plan.architectureFragments().isEmpty() || !plan.organizationBlocks().isEmpty())) {
            // The admitted cohort already validated its passages. Only the original and role offsets enter this register.
            if (!plan.originalSha256().equals(StableIdentityHash.sha256(original)))
                throw new IllegalArgumentException("Fragment admission belongs to another original requirement");
            plan.architectureFragments().forEach(fragment -> fragment.requireSource(original));
            for (var block : plan.organizationBlocks()) {
                block.requireModel(result.getModelBinding());
                if (!block.evidence().matches(original))
                    throw new IllegalArgumentException("Published block wording differs from the original requirement");
            }
            return freeze(original, result.getNodeAssessments(), result.getRelationSearchReport(), result.getErrorMessage(),
                    plan.architectureFragments(), plan.organizationBlocks());
        }
        return freeze(original, result.getNodeAssessments(), result.getRelationSearchReport(), result.getErrorMessage());
    }

    private static RequirementEvidenceRegister freeze(String original, Map<String, List<RequirementNodeAssessment>> claimsByNode,
            RelationSearchReport report, String stopReason, List<ArchitectureFragmentMatch> fragments,
            List<OrganizationBlockMatch> blocks) {
        String digest = StableIdentityHash.sha256(original);
        var passages = inventory(original, digest);
        var resolver = new Resolver(original, passages);
        var witnesses = new ArrayList<Witness>();
        new TreeMap<>(claimsByNode).forEach((code, claims) -> {
            for (var a : claims) {
                State state = State.valueOf(a.evidenceStatus().name());
                if (state == State.SUPPORTED && !a.condition().isBlank()) state = State.CONDITIONAL;
                witnesses.add(new Witness(Kind.NODE_ASSESSMENT, code, List.of(), null, null, a.requirementQuote(),
                        resolver.locate(a.requirementQuote(), a.duty()), state, a.necessity().name(), a.scope().name(),
                        a.condition(), a.rationale(), a.question(), a.questionOwner(), List.of(), a.duty(), null));
            }
        });
        String stop = Objects.toString(stopReason, "");
        if (report != null) {
            boolean bound = digest.equals(report.originalSha256());
            for (var source : report.sources()) {
                for (var c : source.contributions()) {
                    witnesses.add(new Witness(Kind.SOURCE_CONTRIBUTION, c.source().id(), List.of(), null, null,
                            c.quote(), resolver.locate(c.quote(), bound), c.condition().isBlank() ? State.SUPPORTED : State.CONDITIONAL,
                            null, null, c.condition(), c.text(), null, null, List.of()));
                }
                if (source.contributions().isEmpty() && source.question() != null && !source.question().isBlank())
                    witnesses.add(new Witness(Kind.SOURCE_CONTRIBUTION, source.node().id(), List.of(), null, null,
                            "", resolver.locate("", bound), State.UNRESOLVED, null, null, null,
                            source.rationale(), source.question(), source.questionOwner(), List.of()));
            }
            for (var edge : report.result().edges()) {
                var d = edge.evidence();
                if (!hasClosedVerifiedClaim(edge, original)) continue;
                var location = resolver.locate(d.quote(), bound);
                if (location.attribution() == Attribution.UNMATCHED) continue;
                var catalogueConditions = new ArrayList<CatalogueCondition>();
                for (var origin : d.preparedEvidence()) {
                    var hypothesis = origin.hypothesis();
                    for (var check : origin.applicability()) {
                        catalogueConditions.add(new CatalogueCondition(hypothesis.id(), hypothesis.preparationId(),
                                check.conditionIndex(), hypothesis.conditions().get(check.conditionIndex()), check.disposition(),
                                check.requirementQuote(), resolver.locate(check.requirementQuote(), bound), check.rationale()));
                    }
                }
                var c = edge.contribution();
                String condition = java.util.stream.Stream.of(c.condition(), d.condition(), d.alternativeGroup())
                        .filter(s -> s != null && !s.isBlank()).distinct().collect(java.util.stream.Collectors.joining(" · "));
                witnesses.add(new Witness(Kind.VERIFIED_RELATION, c.source().id(), List.of(edge.target().id()),
                        edge.type(), edge.direction(), d.quote(), location,
                        condition.isEmpty() && catalogueConditions.isEmpty() && d.necessity() == RelationSearchModel.Necessity.REQUIRED
                                ? State.SUPPORTED : State.CONDITIONAL,
                        d.necessity().name(), null, condition, d.rationale(), null, null, catalogueConditions, null,
                        bound && edge.confirmedHandoff() && (edge.unconditionalHandoff() || edge.requiredConditionalHandoff())
                                && c.handoff().groundedIn(original) ? c.handoff() : null));
            }
            for (var work : report.result().unfinished())
                witnesses.add(new Witness(Kind.OPEN_RELATION, work.sourceId(), work.targets(), work.type(),
                        work.direction(), "", resolver.locate("", bound), State.UNRESOLVED, null, null, null,
                        work.reason(), work.question(), work.questionOwner(), List.of()));
            if (bound && !report.stopReason().isBlank() && !stop.contains(report.stopReason()))
                stop = stop.isBlank() ? report.stopReason() : report.stopReason() + " · " + stop;
        }
        var duties = DutyInventory.extract(original, digest, witnesses, report != null && digest.equals(report.originalSha256())
                ? report : null);
        var external = report != null && digest.equals(report.originalSha256()) ? report.getExternalHandoffs()
                : List.<ExternalHandoffEvidence.View>of();
        var designs = report == null || !digest.equals(report.originalSha256()) ? List.<ProcurementWorkflowDesign>of()
                : report.sources().stream().map(RelationSearchModel.SourceAssessment::operationalDesign).filter(Objects::nonNull)
                    .filter(design -> design.matchesAssessedParticipants(report.sources())
                            && fragments.stream().anyMatch(fragment -> design.context().equals(ProcurementWorkflowDesign.scope(digest, fragment))))
                    .distinct().toList();
        return new RequirementEvidenceRegister(CURRENT_VERSION, digest, passages, witnesses, stop, duties, external, fragments,
                designs.size() == 1 ? designs.getFirst() : null, blocks);
    }

    private static final class Resolver {
        private final String original;
        private final List<Passage> passages;
        private final Map<String, Location> cache = new HashMap<>();

        // Portfolio originals are limited to 100,000 UTF-16 units. Larger legacy/portable inputs
        // retain the old low-allocation lookup rather than an unbounded auxiliary source index.
        private static final int MAX_INDEXED_SOURCE_LENGTH = 100_000;
        private SourceQuoteIndex quoteIndex;
        private int[] passageAtOffset;

        Resolver(String original, List<Passage> passages) { this.original = original; this.passages = passages; }
        Location locate(String quote, boolean bound) { return bound ? locate(quote) : missing(Attribution.OTHER_SOURCE); }
        Location locate(String quote) { return cache.computeIfAbsent(Objects.toString(quote, ""), this::find); }
        Location locate(String quote, RequirementDuty.Claim duty) {
            if (duty == null || duty.selection() == null) return locate(quote);
            return at(duty.selectedAssessmentStart(original, quote), quote.length());
        }
        private static Location missing(Attribution reason) { return new Location(reason, null, null, null); }
        private Location find(String quote) {
            if (quote.isEmpty()) return missing(Attribution.NO_QUOTE);
            if (quoteIndex == null && original.length() >= 512 && original.length() <= MAX_INDEXED_SOURCE_LENGTH
                    && (cache.size() >= 32 || quote.length() > 128)) {
                quoteIndex = new SourceQuoteIndex(original);
                passageAtOffset = new int[original.length()];
                for (int i = 0; i < passages.size(); i++) {
                    var span = passages.get(i).span();
                    java.util.Arrays.fill(passageAtOffset, span.start(), span.end(), i);
                }
            }
            int start = quoteIndex == null ? original.indexOf(quote) : quoteIndex.occurrence(quote);
            if (start == SourceQuoteIndex.REPEATED) return missing(Attribution.REPEATED);
            if (start < 0) return missing(Attribution.UNMATCHED);
            if (quoteIndex == null && original.indexOf(quote, start + 1) >= 0) return missing(Attribution.REPEATED);
            return at(start, quote.length());
        }
        private Location at(int start, int length) {
            int end = start + length;
            int low = 0, high = passages.size();
            if (passageAtOffset != null) low = passageAtOffset[start];
            else while (low < high) {
                int middle = (low + high) >>> 1;
                if (passages.get(middle).span().end() <= start) low = middle + 1;
                else high = middle;
            }
            if (end > passages.get(low).span().end()) return new Location(Attribution.MULTIPLE_PASSAGES, null, start, end);
            return new Location(Attribution.EXACT, low, start, end);
        }
    }
}

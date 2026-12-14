package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.*;
import com.taxonomy.dto.ArchitectureFragmentMatch.Finding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.dto.FunctionalDesign.Step;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;

/** Only admitted, source-local review hints. No second catalogue search or live architecture access. */
record FunctionalReviewContext(List<ArchitectureFragmentMatch> fragments, List<OrganizationBlockMatch> blocks,
        List<PreparedRelationGraph.Hypothesis> hypotheses, List<CandidateRetrievalPlan.Query> queries) {
    static final FunctionalReviewContext EMPTY = new FunctionalReviewContext(List.of(), List.of(), List.of(), List.of());

    static FunctionalReviewContext from(AnalyzeRequirementCommand command) {
        var cohort = command.candidateCohort();
        if (cohort == null || cohort.retrievalPlan() == null) return EMPTY;
        var plan = cohort.retrievalPlan();
        boolean include = CandidateAnalysisAdmission.usesFragments(command.analysisScope(), command.modelBinding());
        boolean relations = command.analysisScope().includesRelations();
        return new FunctionalReviewContext(include ? plan.architectureFragments() : List.of(),
                include && relations ? plan.organizationBlocks() : List.of(),
                !relations || cohort.preparedFocus() == null ? List.of() : cohort.preparedFocus().hypotheses(), plan.queries());
    }

    /** Source-local by UTF-16 offsets, even when candidate and design segmentation differ. */
    Map<String, Object> packet(List<SourceSpan> spans, int start, int end, Locale locale,
            List<Step> seeds) {
        int left = spans.get(start).start(), right = spans.get(end - 1).end();
        java.util.function.Predicate<SourceSpan> here = span -> span != null && span.end() > left && span.start() < right;
        var hints = new LinkedHashMap<String,Object>();
        var codes = new LinkedHashSet<String>();
        var matches = new ArrayList<Object>();
        for (var fragment : fragments) {
            if (fragment.status() != Status.SUGGESTED || fragment.candidates().isEmpty()) continue;
            var roles = fragment.roles().stream().filter(r -> r.finding() == Finding.PRESENT && here.test(r.evidence()))
                    .map(ArchitectureFragmentMatch.Role::id).toList();
            if (roles.isEmpty() && seeds.stream().noneMatch(s -> here.test(s.source())
                    && fragment.id().equals(s.derivation().fragment()))) continue;
            var bindings = fragment.candidates().stream().map(c -> List.of(c.role(), c.code())).toList();
            var clauses = fragment.roles().stream().filter(r -> r.reviewRole() != null && here.test(r.evidence()))
                    .map(r -> Map.of("role", r.id(), "reviewRole", r.reviewRole(), "source", r.evidence())).toList();
            fragment.candidates().forEach(c -> codes.add(c.code()));
            matches.add(Map.of("family", fragment.id(), "sourceRoles", roles, "candidates", bindings,
                    "sourceClauses", clauses, "localOption", fragment.localImplementation() != null));
            if (matches.size() == 4) break;
        }
        if (!matches.isEmpty()) hints.put("fragments", matches);
        // Keep local names, organizational identifiers, policies' free text and versions off the wire.
        var local = blocks.stream().filter(b -> here.test(b.evidence())).map(block -> {
            block.elements().forEach(e -> codes.add(e.code()));
            return Map.of("policy", block.policy(), "elements", block.elements().stream().map(e -> e.code()).toList(),
                    "edges", block.relations().stream().map(e -> List.of(e.sourceCode(), e.type(), e.targetCode())).toList());
        }).toList();
        if (!local.isEmpty()) hints.put("localOptions", local);
        for (var query : queries) if (here.test(query.span())) codes.addAll(query.codes());
        var relations = new ArrayList<Object>();
        for (var edge : hypotheses) {
            if (!codes.contains(edge.sourceCode()) || !codes.contains(edge.targetCode())) continue;
            var conditions = "en".equals(locale.getLanguage()) && edge.english() != null
                    ? edge.english().conditions() : edge.conditions();
            // Never clip conditions or choose a partial set of prerequisites.
            if (conditions.isEmpty() || conditions.stream().mapToInt(String::length).sum() > 400) continue;
            relations.add(Map.of("edge", List.of(edge.sourceCode(), edge.relationType(), edge.targetCode()),
                    "requires", conditions));
            if (relations.size() == 4) break;
        }
        if (!relations.isEmpty()) hints.put("unverifiedDependencies", relations);
        return hints;
    }
}

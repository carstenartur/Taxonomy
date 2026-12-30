package com.taxonomy.dto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** A frozen, advisory observation. Neither a certification nor approval of a proposed relation. */
public record ArchitectureGuidance(String profileId, String edition, String profileSha256,
        String catalogueFingerprint, String inputSha256, String evaluatorVersion,
        List<Publication> publications, List<Finding> findings, List<Trace> traces, List<String> suggestedFragments,
        List<Reference> references) {
    public ArchitectureGuidance(String profileId, String edition, String profileSha256, String catalogueFingerprint,
            String inputSha256, String evaluatorVersion, List<Publication> publications, List<Finding> findings,
            List<Trace> traces, List<String> suggestedFragments) {
        this(profileId, edition, profileSha256, catalogueFingerprint, inputSha256, evaluatorVersion, publications,
                findings, traces, suggestedFragments, List.of());
    }

    /** Owner is a process code or viewpoint identifier, retained alongside its exact publication. */
    public record Reference(String owner, String publication, String section, String pages, String status, String hint) {}

    public ArchitectureGuidance {
        references = references == null ? List.of() : List.copyOf(references);
        publications = List.copyOf(publications);
        findings = List.copyOf(findings);
        traces = List.copyOf(traces);
        suggestedFragments = List.copyOf(suggestedFragments);
    }

    /** Null digest means a bibliographic reference without verified document bytes. */
    public record Publication(String id, String title, String edition, String url, String sha256) {}

    public record Finding(String viewId, String title, String section, int page, String scope, String status,
            List<String> missing, List<String> unmapped, List<String> witnesses) {
        public Finding {
            missing = List.copyOf(missing);
            unmapped = List.copyOf(unmapped);
            witnesses = List.copyOf(witnesses);
        }
    }

    public record Trace(String source, String relation, String target, String origin, String status, String basis) {}

    /** Old snapshots and projections of other input must not acquire findings at read time. */
    public static ArchitectureGuidance validated(RequirementArchitectureView view, FunctionalDesign design) {
        if (view == null || view.hasCandidateReview() || view.getGuidance() == null) return null;
        var snapshot = view.getGuidance();
        boolean scoped = snapshot.findings().stream().anyMatch(f -> "FUNCTIONAL_DESIGN".equals(f.scope()));
        if (scoped && (design == null || !design.matches(view.getOriginalRequirementText()))) return null;
        return fingerprint(view, scoped ? design : null).equals(snapshot.inputSha256()) ? snapshot : null;
    }

    /** Hash the adapter inputs in encounter order, excluding presentation settings and the result itself. */
    public static String fingerprint(RequirementArchitectureView view, FunctionalDesign design) {
        var hash = new InputHash();
        hash.add("guidance-input-v1", view.getOriginalRequirementText(), view.getAnalysisStatus(),
                view.hasCandidateReview(), view.getTotalElements(), view.getTotalRelationships(),
                view.getAnalysisCoverage() != null && view.getAnalysisCoverage().hasOpenEvaluations(),
                view.getRelationSearchReport() != null && !view.getRelationSearchReport().isSearchExhausted());
        if (view.getIncludedElements() != null) for (var node : view.getIncludedElements()) {
            if (node == null) { hash.add("null-node"); continue; }
            var origin = node.getCatalogueOrigin();
            hash.add("node", node.getNodeCode(), node.getTaxonomySheet(), node.getCatalogueUuid(),
                    node.getUnresolvedCatalogueUuid(), node.getOrigin(), node.getFragmentProposal() != null,
                    origin == null ? null : origin.source(), origin == null ? null : origin.reference());
        }
        if (view.getIncludedRelationships() != null) for (var edge : view.getIncludedRelationships()) {
            if (edge == null) { hash.add("null-edge"); continue; }
            hash.add("edge", edge.getSourceCode(), edge.getRelationType(), edge.getTargetCode(),
                    edge.getOrigin(), edge.getFragmentProposal() != null, edge.getRelationId());
            for (var item : edge.getRequirementEvidence()) {
                var contribution = item.contribution();
                var decision = item.evidence();
                hash.add("evidence", item.direction(), item.type(), item.target(),
                        contribution == null ? null : contribution.source(),
                        contribution == null ? null : contribution.condition(),
                        contribution == null ? null : contribution.quote(),
                        contribution != null && contribution.handoff() != null, item.unconditionalHandoff());
                if (decision != null) hash.add("decision", decision.targetId(), decision.outcome(),
                        decision.necessity(), decision.condition(), decision.alternativeGroup(),
                        decision.quote(), decision.handoffConfirmed(),
                        decision.preparedEvidence().stream().allMatch(origin -> origin.applicability().isEmpty()));
            }
        }
        if (design != null) {
            hash.add("design", design.sourceSha256(), design.status());
            for (var step : design.steps()) hash.add("step", step.id(), step.actor(), step.role(), step.action(),
                    step.object(), step.inputState(), step.outputState(), step.condition(), step.kind(),
                    step.source().start(), step.source().end(), step.derivation());
            for (var step : design.steps()) {
                if (step.follows() != null) hash.add("control", step.follows(), step.id());
            }
            for (var transfer : design.transfers()) hash.add("transfer", transfer.fromStep(), transfer.toStep(),
                    transfer.object(), transfer.state(), transfer.source().start(), transfer.source().end(),
                    transfer.reference(), transfer.derivation());
        }
        return HexFormat.of().formatHex(hash.digest.digest());
    }

    private static final class InputHash {
        private final MessageDigest digest;

        InputHash() {
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        void add(Object... fields) {
            for (Object value : fields) {
                if (value == null) {
                    digest.update((byte) 0);
                    continue;
                }
                digest.update((byte) 1);
                var bytes = value.toString().getBytes(StandardCharsets.UTF_8);
                for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (bytes.length >>> shift));
                digest.update(bytes);
            }
        }
    }
}

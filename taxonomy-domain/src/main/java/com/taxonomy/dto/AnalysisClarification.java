package com.taxonomy.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** A question for the requirement author, with the recorded claim or relationship that prompted it. */
public record AnalysisClarification(String kind, List<String> nodes, String wording, String context,
                                    String contribution, RequirementNodeAssessment assessment) {
    public AnalysisClarification {
        nodes = List.copyOf(nodes);
        wording = wording.strip();
    }

    public static List<AnalysisClarification> from(AnalysisResult analysis) {
        if (analysis == null) return List.of();
        var found = new ArrayList<AnalysisClarification>();
        analysis.getNodeAssessments().forEach((code, assessments) -> assessments.forEach(assessment -> {
            if (assessment.evidenceStatus() == RequirementNodeAssessment.EvidenceStatus.UNRESOLVED
                    && assessment.questionOwner() != QuestionOwner.ARCHITECTURE) {
                add(found, "REQUIREMENT_CONTRIBUTION", List.of(code), assessment.question(),
                        "", assessment.contributionType().name(), assessment);
            }
        }));
        if (analysis.getAnalysisCoverage() != null) {
            analysis.getAnalysisCoverage().nodes().forEach((code, assessment) -> {
                String reason = assessment.reason();
                if (assessment.questionOwner() != QuestionOwner.ARCHITECTURE
                        && reason != null && reason.startsWith(AnalysisCoverage.CLARIFICATION)) {
                    // Historical results retain the reason and question together.
                    add(found, "ROOT", List.of(code), reason.substring(AnalysisCoverage.CLARIFICATION.length()), "", "", null);
                }
            });
        }
        var report = analysis.getRelationSearchReport();
        if (report == null && analysis.getArchitectureView() != null) report = analysis.getArchitectureView().getRelationSearchReport();
        if (report != null) {
            for (var source : report.sources()) {
                if (source.questionOwner() != QuestionOwner.ARCHITECTURE)
                    add(found, "SOURCE", List.of(source.node().id()), source.question(), source.rationale(), "", null);
            }
            for (var work : report.result().unfinished()) {
                if (!"UNRESOLVED".equals(work.reason()) || work.questionOwner() == QuestionOwner.ARCHITECTURE) continue;
                var nodes = Stream.concat(Stream.of(work.sourceId()), work.targets().stream())
                        .filter(Objects::nonNull).distinct().toList();
                add(found, work.reason(), nodes, work.question(),
                        String.join(" · ", Objects.toString(work.type(), ""), Objects.toString(work.direction(), "")),
                        Objects.toString(work.contributionKey(), ""), null);
            }
        }
        return List.copyOf(found);
    }

    private static void add(List<AnalysisClarification> found, String kind, List<String> nodes, String wording,
                            String context, String contribution, RequirementNodeAssessment assessment) {
        if (wording != null && !wording.isBlank() && !nodes.isEmpty())
            found.add(new AnalysisClarification(kind, nodes, wording, context, contribution, assessment));
    }
}

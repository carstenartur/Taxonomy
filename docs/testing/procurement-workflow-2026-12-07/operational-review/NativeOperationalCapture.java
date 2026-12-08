package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmResponseParser;
import com.taxonomy.analysis.service.OpenAiCompatibleGateway;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import com.taxonomy.dto.RequirementEvidenceRegister;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Runs new native design and review calls with the original assessed functions and source. */
public class NativeOperationalCapture {
    public static void main(String[] args) throws Exception {
        if (args.length < 3 || args.length > 4) {
            throw new IllegalArgumentException("Expected snapshot file, source text file, output file, and optional policy");
        }
        var json = JsonMapper.builder().build();
        var analysis = json.readTree(Files.readAllBytes(Path.of(args[0]))).required("analysis");
        String original = Files.readString(Path.of(args[1]));
        var register = json.treeToValue(analysis.required("requirementEvidence"), RequirementEvidenceRegister.class);
        register.requireSource(original);

        var assessed = new ArrayList<SourceAssessment>();
        for (var node : analysis.required("relationSearchReport").required("sources")) {
            assessed.add(json.treeToValue(node, SourceAssessment.class));
        }
        String policy = args.length == 4 ? args[3] : CandidateRetrievalPlan.OPERATIONAL_REVIEW_POLICY;
        var plan = new CandidateRetrievalPlan(policy, register.sourceSha256(), 0, List.of(), List.of(), Map.of(),
                register.architectureFragments());
        var client = new SimpleClientHttpRequestFactory();
        client.setReadTimeout(900_000);
        client.setConnectTimeout(20_000);
        var gateway = new OpenAiCompatibleGateway(LlmProvider.CUSTOM_OPENAI,
                "http://127.0.0.1:18453/v1/chat/completions", "assistant-path-review", 0,
                new RestTemplate(client), json, new LlmResponseParser(json), null, client, null);
        var protocol = new RelationSearchProtocol(prompt -> {
            var options = RelationSearchProtocol.completionOptions(prompt, 4096);
            return gateway.extractResponseText(gateway.sendHttpRequest(prompt, null, options));
        });
        protocol.useDutyReview(plan);
        if (!protocol.reviewOperationalDesign(original, assessed)) {
            throw new IllegalStateException("Native protocol returned no design");
        }
        var design = assessed.stream().map(SourceAssessment::operationalDesign).filter(Objects::nonNull)
                .findFirst().orElseThrow();
        var combined = new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION,
                register.sourceSha256(), register.passages(), register.witnesses(), register.stopReason(), register.duties(),
                register.externalHandoffs(), register.architectureFragments(), design);
        combined.requireSource(original);
        Files.writeString(Path.of(args[2]), json.writerWithDefaultPrettyPrinter().writeValueAsString(
                Map.of("operationalDesign", design, "workflowSteps", combined.getWorkflowSteps())) + "\n");
    }
}

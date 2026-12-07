import com.taxonomy.dto.RequirementEvidenceRegister;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Read-only derivation check. Run with the application's test classpath and Java 25. */
public final class WorkflowProjectionReplay {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Expected capture root, new output path and compiled source commit");
        var json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        var report = json.createObjectNode();
        report.put("method", "Recompute the read-only workflowSteps getter from each original saved register; no model calls or artifact edits.");
        report.put("compiledSourceCommit", args[2]);
        try (var bytes = RequirementEvidenceRegister.class.getResourceAsStream("/com/taxonomy/dto/WorkflowPathEvidence.class")) {
            if (bytes == null) throw new IllegalStateException("Current workflow derivation class is absent");
            report.put("workflowPathEvidenceClassSha256", digest(bytes.readAllBytes()));
        }
        var cases = report.putArray("cases");
        int changed = 0;
        for (String arm : List.of("baseline", "candidate")) {
            for (String name : List.of("PROC-001", "FIBF-001", "WQW-001")) {
                Path path = Path.of(args[0], arm, name, "V1", "1", "snapshot.json");
                byte[] originalBytes = Files.readAllBytes(path);
                var snapshot = json.readTree(originalBytes);
                var raw = snapshot.at("/analysis/requirementEvidence");
                // Computed JSON properties are not authority; the canonical record and source remain validated.
                var register = json.treeToValue(raw, RequirementEvidenceRegister.class);
                register.requireSource(snapshot.at("/analysis/architectureView/originalRequirementText").asString());
                if (register.witnesses().size() != raw.required("witnesses").size()
                        || register.duties().size() != raw.path("duties").size()
                        || register.architectureFragments().size() != raw.path("architectureFragments").size()) {
                    throw new IllegalStateException("Saved authority was not fully retained: " + arm + "/" + name);
                }
                var before = raw.path("workflowSteps");
                if (before.isMissingNode()) before = json.createArrayNode();
                var after = json.valueToTree(register.getWorkflowSteps());
                boolean same = before.equals(after);
                if (!same) changed++;
                var row = cases.addObject().put("arm", arm).put("caseId", name)
                        .put("snapshotId", snapshot.at("/summary/id").asString())
                        .put("snapshotSha256", digest(originalBytes)).put("sourceSha256", register.sourceSha256())
                        .put("retainedWitnesses", register.witnesses().size()).put("retainedDuties", register.duties().size())
                        .put("beforeSteps", before.size()).put("afterSteps", after.size()).put("unchanged", same);
                if (!same) {
                    row.set("recordedWorkflowSteps", before);
                    row.set("currentWorkflowSteps", after);
                }
                if (!MessageDigest.isEqual(originalBytes, Files.readAllBytes(path))) {
                    throw new IllegalStateException("Original snapshot changed during read-only replay");
                }
            }
        }
        report.put("changedCases", changed).put("allWorkflowProjectionsUnchanged", changed == 0);
        Files.writeString(Path.of(args[1]), json.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n",
                StandardOpenOption.CREATE_NEW);
        if (changed != 0) throw new IllegalStateException("Review changed workflow projections before carrying forward judgments");
        System.out.println("Six original workflow projections remain unchanged; no model calls or source artifact edits.");
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}

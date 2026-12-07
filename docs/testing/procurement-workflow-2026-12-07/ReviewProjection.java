import com.taxonomy.dto.RequirementEvidenceRegister;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Read-only comparison of a native snapshot or report register with the current workflow projection. */
public final class ReviewProjection {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected snapshot or decision report and original source file");
        var mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        byte[] bytes = Files.readAllBytes(Path.of(args[0]));
        var document = mapper.readTree(bytes);
        String source = Files.readString(Path.of(args[1]));
        boolean snapshot = document.has("analysis");
        var stored = snapshot ? document.at("/analysis/requirementEvidence") : document.required("requirementEvidence");
        if (!snapshot && !stored.equals(document.at("/architecture/requirementEvidence"))) {
            throw new IllegalArgumentException("Decision report registers disagree");
        }
        var register = mapper.treeToValue(stored, RequirementEvidenceRegister.class);
        register.requireSource(source);
        JsonNode after = mapper.valueToTree(register.getWorkflowSteps());
        var out = mapper.createObjectNode();
        out.put("fileSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        out.put("sourceSha256", register.sourceSha256());
        out.set("recorded", stored.required("workflowSteps"));
        out.set("recomputed", after);
        System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(out));
    }
}

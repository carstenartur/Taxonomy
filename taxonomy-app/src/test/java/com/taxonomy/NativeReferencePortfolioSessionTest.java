package com.taxonomy;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/** Operator-assisted live reference run against a disposable local packaged server. See the reference playbook. */
@Tag("real-llm")
@EnabledIfSystemProperty(named = "taxonomy.reference.capture", matches = "true")
class NativeReferencePortfolioSessionTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(10)).build();
    private ScenarioHttpSession session;
    private int port;
    private boolean candidateReview;
    private boolean architectureFragments;
    private int maxSlices;
    private String expectedModelCommit;
    private Long expectedModelRevision;

    @Test
    void captureTwoReviewedRequirementVersions() throws Exception {
        String caseId = setting("case"), model = setting("model");
        boolean singleVersion = Boolean.getBoolean("taxonomy.reference.singleVersion");
        candidateReview = Boolean.getBoolean("taxonomy.reference.candidateReview");
        architectureFragments = Boolean.getBoolean("taxonomy.reference.architectureFragments");
        expectedModelCommit = System.getProperty("taxonomy.reference.expectedModelCommit");
        String modelRevision = System.getProperty("taxonomy.reference.expectedModelRevision");
        expectedModelRevision = modelRevision == null ? null : Long.valueOf(modelRevision);
        maxSlices = sliceLimit(System.getProperty("taxonomy.reference.maxSlices"), singleVersion);
        String original = Files.readString(Path.of(setting("source")), StandardCharsets.UTF_8);
        assertThat(caseId).matches("[A-Za-z0-9_-]{1,32}");
        assertThat(original).isNotBlank();
        String password = System.getenv("TAXONOMY_REFERENCE_PASSWORD");
        assertThat(password).as("Set password of disposable local account in TAXONOMY_REFERENCE_PASSWORD").isNotBlank();
        session = new ScenarioHttpSession(http, cookies, JSON, System.getProperty("taxonomy.reference.user","admin"), password);
        port = Integer.parseInt(setting("port"));
        Path output = Files.createDirectory(Path.of(setting("output")));
        String project = "/api/projects/" + post("/api/projects", Map.of("projectKey","REF-" + UUID.randomUUID().toString().substring(0,8),
                "title",caseId,"status","ACTIVE"),null,201).required("id").asLong();
        String requirement = project + "/requirements/" + post(project + "/requirements", Map.of("requirementKey",caseId,
                "title",caseId,"text",original,"status","DRAFT","requirementType","TECHNICAL","reviewStatus","PROPOSED",
                "source", Map.of("originalText",original)),null,201).required("id").asLong();
        save(output.resolve("identity.json"),Map.of("requirement",requirement,"project",project,"sourceSha256",digest(original),
                "candidateReview",candidateReview,"architectureFragments",architectureFragments,"singleVersion",singleVersion,"maxSlices",maxSlices));
        String first = analyze(output.resolve("V1"),project,requirement,caseId,model,original);
        if (singleVersion) return;
        String revised = reviewAndAdopt(output,requirement,first);
        analyze(output.resolve("V2"),project,requirement,caseId,model,revised);
        assertThat(get(project + "/snapshots/" + first).at("/analysis/requirementEvidence/sourceSha256").asString())
                .as("The original snapshot remains bound to V1").isEqualTo(digest(original));
    }

    private String analyze(Path dir,String project,String requirement,String caseId,String model,String source) throws Exception {
        Files.createDirectory(dir);
        var savedRequirement = get(requirement);
        save(dir.resolve("project.json"), get(project));
        save(dir.resolve("requirement.json"), savedRequirement);
        var current = savedRequirement.required("currentVersion");
        assertThat(current.required("text").asString()).isEqualTo(source);
        long version = current.required("id").asLong(), started = System.nanoTime();
        Instant start = Instant.now();
        var request = analysisRequest(version, candidateReview, architectureFragments,
                System.getProperty("taxonomy.reference.roots"), expectedModelCommit, expectedModelRevision);
        save(dir.resolve("analysis-request.json"), request);
        var job = post(requirement + "/analyses", request, null, 202);
        save(dir.resolve("admission.json"),job);
        String jobPath = project + "/analysis-jobs/" + job.required("id").asString();
        String previous = null;
        JsonNode retainedSnapshot = null;
        for (int attempt = 1; attempt <= maxSlices; attempt++) {
            String prior = previous;
            JsonNode terminal = poll(jobPath, j -> {
                var item = j.at("/items/0");
                String status = item.path("status").asString("");
                if (Set.of("FAILED","CANCELLED").contains(status)) return true;
                return (status.equals("SUCCESS") || status.equals("PARTIAL")) && item.path("snapshotId").isString()
                        && !item.required("snapshotId").asString().equals(prior);
            });
            var item = terminal.at("/items/0");
            Path slice = Files.createDirectory(dir.resolve(Integer.toString(attempt)));
            save(slice.resolve("job.json"),terminal);
            assertThat(item.required("status").asString()).as("Native item in %s; terminal job saved in %s",jobPath,slice)
                    .isIn("SUCCESS","PARTIAL");
            previous = item.required("snapshotId").asString();
            var snapshot = get(project + "/snapshots/" + previous);
            retainedSnapshot = snapshot;
            assertThat(snapshot.at("/summary/requirementVersionId").asLong()).isEqualTo(version);
            assertThat(snapshot.at("/summary/modelName").asString()).isEqualTo(model);
            assertThat(snapshot.at("/analysis/requirementEvidence/sourceSha256").asString()).isEqualTo(digest(source));
            if (expectedModelCommit != null)
                assertThat(snapshot.at("/analysis/modelBinding/commit").asString()).isEqualTo(expectedModelCommit);
            if (expectedModelRevision != null) {
                assertThat(snapshot.at("/analysis/modelBinding/semanticRevision").isIntegralNumber()).isTrue();
                assertThat(snapshot.at("/analysis/modelBinding/semanticRevision").asLong()).isEqualTo(expectedModelRevision.longValue());
            }
            save(slice.resolve("snapshot.json"),snapshot);
            var observation=JSON.createObjectNode().put("at",Instant.now().toString()).put("start",start.toString())
                    .put("seconds",Duration.ofNanos(System.nanoTime()-started).toMillis()/1000d).put("caseId",caseId)
                    .put("versionId",version).put("sourceSha256",digest(source)).put("snapshotId",previous);
            JsonNode report = snapshot.at("/analysis/relationSearchReport");
            if (report.isObject()) {
                observation.set("relationCalls", report.required("budget").required("spentCalls"));
                observation.set("relationCallsThisCycle", report.required("totalCalls"));
            } else {
                observation.putNull("relationCalls").putNull("relationCallsThisCycle");
            }
            save(slice.resolve("observation.json"),observation);
            if (!item.path("status").asString().equals("PARTIAL")) break;
            String itemPath=jobPath+"/items/"+item.required("id").asLong();
            JsonNode next=get(itemPath+"/continuation");
            save(slice.resolve("continuation.json"),next);
            if (!next.required("available").asBoolean() || attempt == maxSlices) break;
            assertThat(next.required("snapshotId").asString()).isEqualTo(previous);
            assertThat(next.required("requirementVersionId").asLong()).isEqualTo(version);
            post(itemPath+"/continue",Map.of("snapshotId",previous,"continuationVersion",next.required("continuationVersion").asLong()),null,202);
        }
        Path exports = Files.createDirectory(dir.resolve("exports"));
        assertThat(retainedSnapshot).isNotNull();
        JsonNode snapshot = retainedSnapshot;
        String snapshotId = snapshot.required("summary").required("id").asString();
        var checks = new ArrayList<Executable>();
        for (String format : List.of("json","html","docx","csv","xlsx")) {
            checks.add(() -> {
                var response = request("GET",project+"/snapshots/"+snapshotId+"/decision-report/"+format+"?language=de",null,null,200);
                assertThat(response.headers().firstValue("X-Taxonomy-Snapshot-Id")).contains(snapshotId);
                assertThat(response.body()).isNotEmpty();
                Files.write(exports.resolve("report."+format),response.body(),StandardOpenOption.CREATE_NEW);
            });
        }
        checks.add(() -> captureArchitectureReports(exports, project, snapshot, source));
        assertAll("Recipient exports for snapshot " + snapshotId, checks);
        return previous;
    }

    static int sliceLimit(String configured, boolean singleVersion) {
        if (configured == null) return singleVersion ? 1 : 4;
        if (!configured.matches("[1-9][0-9]{0,4}")) {
            throw new IllegalArgumentException("taxonomy.reference.maxSlices must identify a positive, at most five-digit capture index");
        }
        return Integer.parseInt(configured);
    }

    static Map<String,Object> analysisRequest(long version, boolean candidateReview, boolean architectureFragments) {
        return analysisRequest(version, candidateReview, architectureFragments, null);
    }

    static Map<String,Object> analysisRequest(long version, boolean candidateReview, boolean architectureFragments,
            String configuredRoots) {
        return analysisRequest(version, candidateReview, architectureFragments, configuredRoots, null, null);
    }

    static Map<String,Object> analysisRequest(long version, boolean candidateReview, boolean architectureFragments,
            String configuredRoots, String expectedCommit, Long expectedRevision) {
        if (expectedCommit != null && !expectedCommit.matches("[0-9a-f]{40}")
                || expectedRevision != null && expectedRevision < 0)
            throw new IllegalArgumentException("Select an exact architecture commit or nonnegative semantic revision");
        List<String> roots = candidateReview ? List.of("BP", "IP", "UA") : List.of();
        if (configuredRoots != null) {
            roots = java.util.Arrays.stream(configuredRoots.split(",", -1)).map(String::strip).toList();
            if (Set.copyOf(roots).size() != roots.size() || !com.taxonomy.dsl.model.CatalogueDefinition.standard().rootCodes().containsAll(roots))
                throw new IllegalArgumentException("Select distinct C3 roots in taxonomy.reference.roots");
        }
        var request = new LinkedHashMap<String,Object>();
        request.put("provider","CUSTOM_OPENAI");
        request.put("analysisLanguage","de");
        request.put("maxArchitectureNodes",candidateReview ? 48 : 50);
        request.put("requirementVersionId",version);
        request.put("idempotencyKey",UUID.randomUUID().toString());
        if (candidateReview) {
            request.put("candidateReview",true);
        }
        if (candidateReview || architectureFragments || configuredRoots != null || expectedCommit != null || expectedRevision != null) {
            var selection = new LinkedHashMap<String,Object>();
            selection.put("scope", Map.of("taxonomyRoots", roots, "mode", "FULL", "architectureFragments", architectureFragments));
            if (expectedCommit != null) selection.put("expectedCommit", expectedCommit);
            if (expectedRevision != null) selection.put("expectedSemanticRevision", expectedRevision);
            request.put("model", selection);
        }
        return request;
    }

    static boolean hasSourceBoundDesign(JsonNode analysis, String originalRequirement) {
        JsonNode value = analysis.path("functionalDesign");
        return value.isObject() && JSON.treeToValue(value, com.taxonomy.dto.FunctionalDesign.class).matches(originalRequirement);
    }

    private void captureArchitectureReports(Path exports, String project, JsonNode snapshot, String originalRequirement) throws Exception {
        JsonNode summary = snapshot.required("summary");
        String id = summary.required("id").asString();
        JsonNode analysis = snapshot.required("analysis");
        JsonNode view = analysis.path("architectureView");
        boolean emptyCatalogue = view.path("includedElements").isEmpty() && view.path("includedRelationships").isEmpty()
                && view.path("totalElements").asInt(0) == 0 && view.path("totalRelationships").asInt(0) == 0;
        boolean hasDesign = hasSourceBoundDesign(analysis, originalRequirement);
        boolean empty = emptyCatalogue && !hasDesign;
        for (String format : List.of("pdf", "docx")) {
            String path = format.equals("pdf") ? project + "/architecture-workbench/" + id + ".pdf"
                    : project + "/snapshots/" + id + "/architecture-report/docx";
            var response = request("GET", path + "?language=de", null, null, empty ? 409 : 200);
            if (empty) {
                var problem = JSON.readTree(response.body());
                assertThat(problem.required("code").asString()).isEqualTo("SNAPSHOT_ARCHITECTURE_EMPTY");
                assertThat(problem.required("instance").asString()).isEqualTo(path);
                assertThat(problem.required("status").asInt()).isEqualTo(409);
                for (String field : List.of("projectId", "requirementId")) {
                    assertThat(problem.required(field).asLong()).isEqualTo(summary.required(field).asLong());
                }
                assertThat(problem.required("snapshotId").asString()).isEqualTo(id);
                assertThat(problem.required("snapshotStatus").asString()).isEqualTo(summary.required("status").asString());
                Files.write(exports.resolve("architecture-" + format + "-unavailable.json"), response.body(), StandardOpenOption.CREATE_NEW);
            } else {
                if (format.equals("pdf")) {
                    assertThat(response.headers().firstValue("Content-Type")).contains("application/pdf");
                    try (var pdf = org.apache.pdfbox.Loader.loadPDF(response.body())) {
                        var properties = pdf.getDocumentInformation();
                        assertThat(properties.getCreationDate()).as("PDF export time").isNotNull();
                        assertThat(properties.getCreator()).as("PDF generator").isNotBlank();
                        assertThat(pdf.getDocumentCatalog().getLanguage()).startsWith("de");
                        var readerText = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf)
                                .replaceAll("\\s+", " ").strip();
                        assertThat(readerText).contains("Ausgangsanforderung", id);
                        String original = originalRequirement.replaceAll("\\s+", " ").strip();
                        int length = Math.min(50, original.length());
                        assertThat(readerText).as("Start and end of the original requirement")
                                .contains(original.substring(0, length), original.substring(original.length() - length));
                    }
                } else {
                    assertThat(response.headers().firstValue("X-Taxonomy-Snapshot-Id")).contains(id);
                }
                Files.write(exports.resolve("architecture." + format), response.body(), StandardOpenOption.CREATE_NEW);
            }
        }
        if (!empty && Boolean.getBoolean("taxonomy.reference.exchangeBundles")) {
            if (hasDesign) {
                var response = request("GET", project + "/architecture-workbench/" + id + "/functional-design.taxdsl", null, null, 200);
                assertThat(response.body()).isNotEmpty();
                Files.write(exports.resolve("functional-design.taxdsl"), response.body(), StandardOpenOption.CREATE_NEW);
            }
            List<String> formats = emptyCatalogue ? List.of("csv", "xlsx") : List.of("svg", "csv", "xlsx");
            for (String format : formats) {
                var response = request("GET", project + "/architecture-workbench/" + id + "." + format + "?language=de",
                        null, null, 200);
                assertThat(response.body()).isNotEmpty();
                Files.write(exports.resolve("architecture." + format), response.body(), StandardOpenOption.CREATE_NEW);
            }
            if (emptyCatalogue) return;
            for (String format : List.of("archimate", "visio")) {
                var response = request("GET", project + "/architecture-workbench/" + id + "." + format + ".zip",
                        null, null, 200);
                assertThat(response.headers().firstValue("X-Taxonomy-Snapshot-Id")).contains(id);
                String received = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(response.body()));
                assertThat(response.headers().firstValue("X-Taxonomy-Artifact-Sha256")).contains(received);
                Files.write(exports.resolve("architecture." + format + ".zip"), response.body(), StandardOpenOption.CREATE_NEW);
            }
        }
    }

    private String reviewAndAdopt(Path dir,String requirement,String snapshot) throws Exception {
        long version = get(requirement).required("currentVersionId").asLong();
        var proposal=post(requirement+"/reformulations",Map.of("sourceVersionId",version,"snapshotId",snapshot,
                "language","de","includeAnalysisQuestions",false),null,202);
        String id=proposal.required("id").asString();
        String path=requirement+"/reformulations/"+id;
        JsonNode runs = poll(path+"/synthesis-runs", list -> list.isArray() && !list.isEmpty()
                && list.valueStream().noneMatch(r -> Set.of("QUEUED","RUNNING").contains(r.required("status").asString())));
        save(dir.resolve("synthesis.json"),runs);
        proposal=get(path);save(dir.resolve("proposal-to-review.json"),proposal);
        JsonNode decisions = awaitDecision(dir.resolve("reviewed.json"));
        long revision=proposal.at("/currentRevision/number").asLong();
        assertThat(decisions.required("proposalId").asString()).isEqualTo(id);
        assertThat(decisions.required("revision").asLong()).isEqualTo(revision);
        String rationale=decisions.required("rationale").asString();
        assertThat(rationale).isNotBlank();
        if (decisions.path("text").isString()) {
            proposal=post(path+"/revisions",Map.of("text",decisions.required("text").asString(),"rationale",rationale),revision,201);
            revision=proposal.at("/currentRevision/number").asLong();
        }
        JsonNode preview=post(path+"/adoption-previews",Map.of(),revision,201);
        save(dir.resolve("preview.json"),preview);
        assertThat(preview.at("/content/blockingReasons").isEmpty()).isTrue();
        JsonNode decision=awaitDecision(dir.resolve("confirmation.json"));
        assertThat(decision.required("hash").asString()).isEqualTo(preview.required("hash").asString());
        assertThat(decision.required("confirmed").isBoolean() && decision.required("confirmed").asBoolean()).isTrue();
        var receipt=post(path+"/adoptions",Map.of("previewId",preview.at("/content/id").asString(),
                "previewHash",preview.required("hash").asString(),"commandId",UUID.randomUUID().toString(),"confirmed",true,
                "acknowledgeWarnings",decision.required("acknowledgeWarnings").asBoolean(),"rationale",rationale),revision,200);
        save(dir.resolve("adoption.json"),receipt);
        assertThat(get(requirement).required("currentVersionId").asLong()).isNotEqualTo(version);
        return preview.at("/content/finalText").asString();
    }

    private JsonNode poll(String path, java.util.function.Predicate<JsonNode> complete) throws Exception {
        long start = System.nanoTime();
        do {
            try {
                JsonNode value = get(path);
                if (complete.test(value)) return value;
            } catch (HttpTimeoutException slowRead) {
                // A timed-out read leaves the admitted native job intact. Poll its same immutable identity again.
            }
            Thread.sleep(Duration.ofSeconds(2));
        } while (System.nanoTime() - start < Duration.ofHours(2).toNanos());
        throw new AssertionError("Native stage did not finish within two hours: " + path);
    }
    private static JsonNode awaitDecision(Path file) throws Exception {
        long start=System.nanoTime();
        while (!Files.isRegularFile(file) && System.nanoTime()-start < Duration.ofHours(2).toNanos())
            Thread.sleep(Duration.ofSeconds(2));
        return JSON.readTree(file.toFile());
    }
    private static String setting(String key) {
        String value=System.getProperty("taxonomy.reference."+key);
        if (value==null || value.isBlank()) throw new IllegalArgumentException("Set -Dtaxonomy.reference."+key);
        return value;
    }
    private JsonNode get(String path) throws Exception { return JSON.readTree(request("GET",path,null,null,200).body()); }
    private JsonNode post(String path,Object body,Long revision,int expected) throws Exception {
        return JSON.readTree(request("POST",path,body,revision,expected).body());
    }
    private HttpResponse<byte[]> request(String method,String path,Object body,Long revision,int expected) throws Exception {
        var builder = session.request(port, method, path).timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json");
        if (revision!=null) builder.header("If-Match","\"" + revision + "\"");
        var publisher=body==null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body));
        var response=http.send(builder.method(method,publisher).build(),HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != expected && response.headers().firstValue("Content-Type").orElse("").contains("json")) {
            var problem = JSON.readTree(response.body());
            assertThat(response.statusCode()).as("%s %s (%s)",method,path,
                    problem.path("detail").asString(problem.path("message").asString(""))).isEqualTo(expected);
        }
        assertThat(response.statusCode()).as("%s %s",method,path).isEqualTo(expected);
        return response;
    }
    private static void save(Path file,Object value) throws Exception {
        Files.write(file,JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(value),StandardOpenOption.CREATE_NEW);
    }
    private static String digest(String source) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
    }
}

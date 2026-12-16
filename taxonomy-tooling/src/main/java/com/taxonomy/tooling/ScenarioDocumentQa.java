package com.taxonomy.tooling;

import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Independent LibreOffice/Poppler checks of the actual scenario acceptance exports. */
final class ScenarioDocumentQa {
    private static final String POPPLER_DOCTYPE = "<!DOCTYPE html PUBLIC "
            + "\"-//W3C//DTD XHTML 1.0 Transitional//EN\" "
            + "\"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">";

    private ScenarioDocumentQa() { }

    record PageProfile(int decisionPages, int architecturePages) { }

    private static final PageProfile LEGACY_PAGE_PROFILE = new PageProfile(74, 12);
    // Both authored playback revisions produce the reviewed document corpus below.
    private static final Set<String> COMPLETE_FLOOD_FIXTURE_HASHES = Set.of(
            "5fd17eddbdeb5232e45c294bc726f43c1aef3d3d0572dd16078a912cf64b8609",
            "e258ed6440d1dd0a99edaf2ef2a4acb40a374520f19a5d3da210bca656463ba2");
    private static final String COMPLETE_FLOOD_REQUIREMENT_SHA256 =
            "a5546798b6117e9d66cc3c63ce316ae9985b980aa949df7669d3c28fb5d9d989";
    // Canonical, key-sorted JSON of the exact captured PARTIAL designs from CI runs 49204554086
    // and 49222137320: six steps, no transfers, three gaps and two unassessed source passages.
    // The latter adds six explicit MODEL origins; all other wording and source evidence is identical.
    // Production playback on 034e032 adds only two source-bound clarifications to the latter.
    // Native template-backed replay retains every prior field and measures 170/60 Word pages.
    private static final Set<String> COMPLETE_FLOOD_FUNCTIONAL_DESIGN_HASHES = Set.of(
            "c34af3b894e60d0707d83d172c74f15aad2d409955cc7dd2a5e532aa6df80b38",
            "06f041143ba131f6098fb8428b2ba844c9df25e99d8e6f90ba500ef9ba7ea04b",
            "b62b8f26efa1e4fa3664be1d27ed8a12af01152b054a71acf236b6bc0ee8639d");

    static PageProfile pageProfile(Map<?, ?> run, Map<?, ?> decision, Map<?, ?> architecture) {
        if (!"flood-information-v1".equals(run.get("scenario"))
                || !(run.get("fixtureSha256") instanceof String hash && COMPLETE_FLOOD_FIXTURE_HASHES.contains(hash))) {
            return LEGACY_PAGE_PROFILE;
        }
        String requirement = text(decision, "requirement");
        require(COMPLETE_FLOOD_REQUIREMENT_SHA256.equals(sha256(requirement.getBytes(StandardCharsets.UTF_8)))
                        && requirement.equals(text(architecture, "requirementText")),
                "Reviewed complete flood corpus mismatch: requirement");
        var diagram = object(architecture.get("diagram"));
        var edges = array(diagram.get("edges"));
        int scopedEvidence = edges.stream().map(ScenarioDocumentQa::object)
                .map(edge -> object(edge.get("metadata")))
                .mapToInt(metadata -> array(metadata.get("requirementEvidence")).size()).sum();
        var scope = object(decision.get("scope"));
        var rows = array(object(scope.get("decisionTree")).get("rows"));
        require(array(diagram.get("nodes")).size() == 50 && edges.size() == 36 && scopedEvidence == 72
                        && rows.size() == 298 && object(scope.get("recordedReasons")).size() == 298
                        && reviewedChapterInventory(array(decision.get("chapters")), rows),
                "Reviewed complete flood corpus mismatch: graph, scoped evidence or decision inventory");
        if (architecture.containsKey("nodeReasons")) {
            var reasons = object(architecture.get("nodeReasons"));
            var nodeIds = new java.util.HashSet<String>();
            for (Object node : array(diagram.get("nodes"))) nodeIds.add(text(object(node), "id"));
            require(reasons.keySet().equals(nodeIds)
                            && reasons.values().stream().allMatch(value -> value instanceof String reason && !reason.isBlank()),
                    "Reviewed complete flood corpus mismatch: recorded node evidence");
            if (architecture.get("functionalDesign") != null) {
                var design = object(architecture.get("functionalDesign"));
                require(COMPLETE_FLOOD_FUNCTIONAL_DESIGN_HASHES.contains(
                                sha256(FlatJson.pretty(canonicalJson(design)).getBytes(StandardCharsets.UTF_8)))
                                && decision.get("architecture") instanceof Map<?, ?> frozen
                                && design.equals(frozen.get("functionalDesign")),
                        "Reviewed complete flood corpus mismatch: functional design inventory");
                // The additional mandatory functional introduction exceeded the historical 59-page
                // contract (61 pages). A lossless shared catalogue revision reduces it to 60 pages.
                // Retain the same two-page margin only for this exact reviewed payload; see the QA log.
                return new PageProfile(178, 62);
            }
            // Full visible node evidence is a new report payload, not renderer variance.
            // Measured after exact relationship-reason deduplication: 175/57 pages;
            // retain the same 3/2-page margin and require every saved reason below.
            return new PageProfile(178, 59);
        }
        // Complete fixture: CI LibreOffice 24.2 decision 165; local LibreOfficeDev 26.8 report 52.
        // Retain measured 3/2-page variance only for this corpus; final CI report confirmation remains required.
        return new PageProfile(168, 54);
    }

    /** Historical reports had 45 chapters. The reviewed terminal-parent report retains
     * those decisions and adds exactly the two selections with fully rejected children.
     * Evidence and existing page ceilings are unchanged. */
    private static boolean reviewedChapterInventory(List<?> chapters, List<?> rows) {
        var selectedParents = rows.stream().map(ScenarioDocumentQa::object)
                .filter(row -> "SELECTED_PARENT".equals(row.get("disposition"))).toList();
        if (chapters.size() == 45 && selectedParents.isEmpty()) return true;
        if (chapters.size() != 47 || selectedParents.size() != 2) return false;
        var expectedCodes = Set.of(
                "BP", "BP-1000", "BP-1327", "BP-1147", "BP-1141", "BP-2001", "BP-1060", "BP-1533",
                "BR", "BR-1000", "BR-1228", "BR-1094",
                "CI", "CI-1000", "CI-1023", "CI-1045", "CI-1021",
                "CO", "CO-1000", "CO-1011", "CO-1030", "CO-1031",
                "CP", "CP-1000", "CP-1023", "CP-1059",
                "CR", "CR-1000", "CR-1011", "CR-1014", "CR-1038", "CR-1111", "CR-1099", "CR-1047", "CR-1039",
                "IP", "IP-1000", "IP-1005", "IP-1069", "IP-1102", "IP-2049", "IP-2054",
                "UA", "UA-1000", "UA-1100", "UA-1524", "UA-1226");
        var codes = chapters.stream().map(ScenarioDocumentQa::object)
                .map(chapter -> text(chapter, "parentCode")).collect(java.util.stream.Collectors.toSet());
        return codes.equals(expectedCodes)
                && reviewedTerminalChapter(chapters, selectedParents, "BR-1094", 55,
                        Set.of("BR-1223", "BR-1224", "BR-1225", "BR-1226", "BR-1227", "BR-1235"))
                && reviewedTerminalChapter(chapters, selectedParents, "IP-2054", 10,
                        Set.of("IP-1171", "IP-1320", "IP-1406", "IP-1491", "IP-1702",
                                "IP-1916", "IP-1965", "IP-1970", "IP-1998"));
    }

    private static boolean reviewedTerminalChapter(List<?> chapters, List<Map<?, ?>> selectedParents,
                                                   String code, double score, Set<String> childCodes) {
        var chapter = chapters.stream().map(ScenarioDocumentQa::object)
                .filter(value -> code.equals(value.get("parentCode"))).findFirst().orElseThrow();
        var children = array(chapter.get("children"));
        return chapter.get("parentScore") instanceof Number parentScore && parentScore.doubleValue() == score
                && children.size() == childCodes.size()
                && children.stream().map(ScenarioDocumentQa::object)
                        .map(child -> text(child, "code")).collect(java.util.stream.Collectors.toSet()).equals(childCodes)
                && children.stream().map(ScenarioDocumentQa::object).allMatch(child ->
                        child.get("absoluteScore") instanceof Number value && value.doubleValue() == 0
                                && "REJECTED".equals(child.get("disposition")))
                && chapter.get("number") instanceof Number chapterNumber
                && selectedParents.stream().anyMatch(row -> code.equals(row.get("code"))
                        && row.get("score") instanceof Number rowScore && rowScore.doubleValue() == score
                        && row.get("chapterNumber") instanceof Number link && link.intValue() == chapterNumber.intValue());
    }

    static int run(String[] rawArguments, Path workingDirectory, PrintStream output, PrintStream error) {
        try {
            var arguments = TaxonomyTooling.Arguments.parse(rawArguments);
            Path root = workingDirectory.resolve(arguments.required("artifacts")).toAbsolutePath().normalize();
            String soffice = arguments.optionalOrDefault("soffice", "soffice");
            output.println(FlatJson.pretty(arguments.flag("reformulation-only")
                    ? inspectReformulations(root, soffice) : inspect(root, soffice, arguments.flag("visio-only"))));
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println("::error::Scenario document QA failed: " + failure.getMessage());
            return 1;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            error.println("::error::Scenario document QA interrupted");
            return 1;
        }
    }

    static Map<String, Object> inspect(Path root, String soffice) throws IOException, InterruptedException {
        return inspect(root, soffice, false);
    }

    /** Paired historical JSON is the content oracle; DOCX is independently rendered by LibreOffice. */
    static Map<String, Object> inspectReformulations(Path root, String soffice) throws IOException, InterruptedException {
        Files.deleteIfExists(root.resolve("reformulation-document-quality.json"));
        List<Path> cases;
        try (var files = Files.walk(root)) {
            cases = files.filter(p -> p.getFileName().toString().equals("identity.json")).map(Path::getParent).sorted().toList();
        }
        require(!cases.isEmpty(), "No completed reformulation lifecycle artifacts");
        var documents = new LinkedHashMap<String, Object>();
        for (Path directory : cases) for (String kind : List.of("revision", "adoption")) {
            Path source = directory.resolve(kind + ".docx");
            require(Files.isRegularFile(source), "Missing paired reformulation Word file: " + source);
            var report = FlatJson.parseObject(Files.readString(directory.resolve(kind + ".json")));
            var revision = object(report.get("revision"));
            var expected = new ArrayList<String>();
            expected.add(text(object(report.get("source")), "originalText"));
            expected.add(text(revision, "text"));
            for (Object value : array(revision.get("questions"))) expected.add(text(object(value), "wording"));
            for (Object value : array(revision.get("answers"))) expected.add(text(object(value), "rationale"));
            if (kind.equals("adoption")) expected.add(text(object(report.get("adoption")), "rationale"));
            Path output = Files.createDirectories(directory.resolve("document-qa"));
            clearReformulationRender(output, kind);
            Path temporary = Files.createTempDirectory("reformulation-lo-");
            Path pdf = output.resolve(kind + ".pdf");
            try {
                Path converted = Files.createDirectory(temporary.resolve("rendered"));
                command(soffice, "-env:UserInstallation=" + temporary.resolve("profile").toUri(), "--headless", "--convert-to", "pdf",
                        "--outdir", converted.toString(), source.toString());
                require(Files.isRegularFile(converted.resolve(kind + ".pdf")), "No rendered reformulation PDF");
                Files.copy(converted.resolve(kind + ".pdf"), pdf, StandardCopyOption.REPLACE_EXISTING);
            } finally { deleteDirectory(temporary); }
            String text = command("pdftotext", "-raw", pdf.toString(), "-");
            String bbox = command("pdftotext", "-bbox", pdf.toString(), "-");
            var checked = checkText("reformulation-" + kind + ".docx", bbox, text, expected, true);
            Files.writeString(output.resolve(kind + ".txt"), text);
            Files.writeString(output.resolve(kind + ".bbox.html"), bbox);
            command("pdftoppm", "-scale-to", "1400", "-png", pdf.toString(), output.resolve(kind).toString());
            checked.put("sourceSha256", sha256(source)); checked.put("jsonSha256", sha256(directory.resolve(kind + ".json")));
            checked.put("renderedPdfSha256", sha256(pdf));
            var images = new LinkedHashMap<String, String>();
            try (var files = Files.newDirectoryStream(output, path -> isPageImage(path, kind))) {
                for (Path file : files) images.put(file.getFileName().toString(), sha256(file));
            }
            require(images.size() == ((Number) checked.get("pages")).intValue(),
                    kind + ": rendered page-image count differs from PDF page count");
            checked.put("pageImagesSha256", images);
            documents.put(root.relativize(source).toString(), checked);
        }
        var result = Map.<String, Object>of("renderer", command(soffice, "--version").strip(), "documents", documents);
        Files.writeString(root.resolve("reformulation-document-quality.json"), FlatJson.pretty(result));
        return result;
    }

    static void clearReformulationRender(Path output, String kind) throws IOException {
        require(List.of("revision", "adoption").contains(kind), "Unknown reformulation document kind");
        for (String suffix : List.of(".pdf", ".txt", ".bbox.html")) {
            Files.deleteIfExists(output.resolve(kind + suffix));
        }
        try (var files = Files.newDirectoryStream(output, path -> isPageImage(path, kind))) {
            for (Path old : files) Files.delete(old);
        }
    }

    private static boolean isPageImage(Path path, String kind) {
        return path.getFileName().toString().matches(kind + "-[0-9]+\\.png");
    }

    static Map<String, Object> inspect(Path root, String soffice, boolean visioOnly) throws IOException, InterruptedException {
        Path output = Files.createDirectories(root.resolve("document-qa"));
        Files.deleteIfExists(output.resolve("quality.json"));
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("renderer", command(soffice, "--version").strip());
        Map<String, Object> documents = new LinkedHashMap<>();
        report.put("documents", documents);
        var decision = visioOnly ? Map.<String,Object>of() : FlatJson.parseObject(Files.readString(root.resolve("decision.json")));
        var architecture = FlatJson.parseObject(Files.readString(root.resolve("architecture.json")));
        var run = !visioOnly && Files.isRegularFile(root.resolve("run.json"))
                ? FlatJson.parseObject(Files.readString(root.resolve("run.json"))) : Map.<String, Object>of();
        var profile = visioOnly ? LEGACY_PAGE_PROFILE : pageProfile(run, decision, architecture);
        String wordGraphHash=null;
        for (String name : visioOnly ? List.of("architecture.vsdx") : List.of("decision.docx", "report.docx", "architecture.vsdx")) {
            boolean word = name.endsWith(".docx");
            if(word)wordGraphHash=checkFrozenWordSource(name,unzip(root.resolve(name)),architecture,wordGraphHash);
            String stem = name.substring(0, name.lastIndexOf('.'));
            Path pdf = output.resolve(stem + ".pdf");
            Path temporary = Files.createTempDirectory("scenario-lo-");
            try {
                Path rendered = Files.createDirectory(temporary.resolve("output"));
                command(soffice, "-env:UserInstallation=" + temporary.resolve("profile").toUri(),
                        "--headless", "--convert-to", "pdf", "--outdir", rendered.toString(),
                        root.resolve(name).toString());
                Path converted = rendered.resolve(pdf.getFileName());
                require(Files.isRegularFile(converted), "LibreOffice did not produce " + pdf.getFileName());
                Files.copy(converted, pdf, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                deleteDirectory(temporary);
            }
            String text = command("pdftotext", "-raw", pdf.toString(), "-");
            String bbox = command("pdftotext", "-bbox", pdf.toString(), "-");
            List<String> expected = new ArrayList<>(name.equals("decision.docx") ? expectedDecisionText(decision)
                    : name.equals("report.docx") ? List.of(text(architecture,"requirementText"),text(architecture,"snapshotId"))
                    : expectedDiagramText(architecture));
            if(word) {
                expected.addAll(expectedRecordedArchitectureText(architecture));
                expected.addAll(expectedScopedEvidenceText(architecture));
                expected.addAll(expectedWitnessInventory(decision, name));
                expected.addAll(expectedCatalogueSourcesText(architecture));
                if (name.equals("report.docx")) expected.addAll(expectedFunctionalDesignText(architecture));
                expected.add(wordGraphHash);
                for(String collection:List.of("nodes","edges"))for(Object value:array(object(architecture.get("diagram")).get(collection)))expected.add(text(object(value),"id"));
            }
            var document = checkText(name, bbox, text, expected, word, profile);
            if (!word) document.put("relationshipCoverage", checkVisioRelationships(unzip(root.resolve(name)), architecture, text));
            Files.writeString(output.resolve(stem + ".txt"), text);
            Files.writeString(output.resolve(stem + ".bbox.html"), bbox);
            try (var files = Files.newDirectoryStream(output, stem + "-*.png")) {
                for (Path old : files) Files.delete(old);
            }
            command("pdftoppm", "-scale-to", "1400", "-png", pdf.toString(), output.resolve(stem).toString());
            document.put("sourceSha256", sha256(root.resolve(name)));
            document.put("architectureSourceSha256", sha256(root.resolve("architecture.json")));
            Map<String, String> imageHashes = new LinkedHashMap<>();
            try (var files = Files.newDirectoryStream(output, stem + "-*.png")) {
                for (Path file : files) imageHashes.put(file.getFileName().toString(), sha256(file));
            }
            document.put("pageImagesSha256", imageHashes);
            if(word){document.put("snapshotId",text(architecture,"snapshotId"));document.put("graphSha256",wordGraphHash);}
            document.put("renderedPdfSha256", sha256(pdf));
            documents.put(name, document);
        }
        Files.writeString(output.resolve("quality.json"), FlatJson.pretty(report) + "\n");
        return report;
    }

    // Encoded native row name: "t" + UTF-8 hex of "taxonomy." and a bounded property suffix.
    private static final java.util.regex.Pattern TAXONOMY_PROPERTY_ROW =
            java.util.regex.Pattern.compile("t7461786f6e6f6d792e(?:[0-9a-fA-F]{2}){1,64}");

    static Map<String, Object> checkVisioRelationships(Map<String, byte[]> parts,
            Map<String, Object> architecture, String rawText) throws IOException {
        Map<String, Map<?, ?>> expected = new LinkedHashMap<>();
        for (Object value : array(object(architecture.get("diagram")).get("edges"))) {
            var edge = object(value); expected.put(text(edge, "id"), edge);
        }
        Map<String, String> nodeKeys = new LinkedHashMap<>();
        array(object(architecture.get("diagram")).get("nodes")).stream().map(value -> text(object(value), "id")).sorted()
                .forEach(id -> nodeKeys.put(id, "N" + (nodeKeys.size() + 1)));
        Map<String, String> relationKeys = new LinkedHashMap<>();
        expected.keySet().stream().sorted().forEach(id -> relationKeys.put(id, "R" + (relationKeys.size() + 1)));
        var canonical = new java.util.HashSet<String>();
        Map<String, Object> coverage = new LinkedHashMap<>();
        String[] renderedPages = rawText.split("\\f", -1);
        for (var part : parts.entrySet()) {
            if (!part.getKey().matches("visio/pages/page[0-9]+\\.xml")) continue;
            int pageNumber = Integer.parseInt(part.getKey().replaceAll("[^0-9]", ""));
            var page = XmlSupport.parse(new ByteArrayInputStream(part.getValue()));
            for (var shape : XmlSupport.descendants(page.getDocumentElement(), "Shape")) {
                Map<String, String> properties = new LinkedHashMap<>();
                for (var section : XmlSupport.descendants(shape, "Section")) if (section.getAttribute("N").equals("Property"))
                    for (var row : XmlSupport.descendants(section, "Row")) {
                        String label = null, value = null;
                        for (var cell : XmlSupport.descendants(row, "Cell")) {
                            if (cell.getAttribute("N").equals("Label")) label = cell.getAttribute("V");
                            if (cell.getAttribute("N").equals("Value")) value = cell.getAttribute("V");
                        }
                        String name = row.getAttribute("N");
                        if (TAXONOMY_PROPERTY_ROW.matcher(name).matches()) {
                            // Taxonomy's native row names encode stable keys independently of translated labels.
                            label = new String(java.util.HexFormat.of().parseHex(name.substring(1)), StandardCharsets.UTF_8);
                        }
                        if (label != null) properties.put(label, value);
                    }
                if (!properties.containsKey("taxonomy.sourceId")) continue;
                String id = properties.get("taxonomy.id");
                var edge = expected.get(id);
                require(edge != null, "Unexpected canonical relationship " + id);
                for (String field : List.of("sourceId", "targetId", "type"))
                    require(text(edge, field.equals("type") ? "relationType" : field).equals(properties.get("taxonomy." + field)),
                            "Canonical relationship " + id + " changed " + field);
                String status = expectedRelationshipStatus(edge.get("metadata"));
                require(status == null ? !properties.containsKey("taxonomy.provenanceStatus")
                                : status.equals(properties.get("taxonomy.provenanceStatus")),
                        "Wrong provenance status for canonical relationship " + id);
                if (pageNumber == 1) canonical.add(id);
                if (!"READABLE_DETAIL".equals(properties.get("taxonomy.captionDisposition"))) continue;
                String caption = XmlSupport.descendants(shape, "Text").getFirst().getTextContent();
                String expectedCaption = relationKeys.get(id) + " " + nodeKeys.get(text(edge, "sourceId")) + " → "
                        + nodeKeys.get(text(edge, "targetId")) + " " + text(edge, "relationType")
                        + (status == null ? "" : " " + status);
                require(relationshipText(caption).equals(relationshipText(expectedCaption)),
                        "Wrong caption semantics for canonical relationship " + id);
                require(pageNumber <= renderedPages.length && !caption.isBlank()
                                && relationshipText(renderedPages[pageNumber - 1]).contains(relationshipText(caption)),
                        "Missing rendered relationship " + id + " key/direction/type on page " + pageNumber);
                coverage.put(id, Map.of("key", properties.get("taxonomy.displayKey"), "page", pageNumber,
                        "sourceId", text(edge, "sourceId"), "targetId", text(edge, "targetId"), "type", text(edge, "relationType")));
            }
        }
        require(canonical.equals(expected.keySet()), "Missing canonical relationship in overview");
        require(coverage.keySet().equals(expected.keySet()), "Missing rendered relationship details: "
                + expected.keySet().stream().filter(id -> !coverage.containsKey(id)).toList());
        return Map.of("canonicalRelationships", canonical.size(), "renderedRelationships", coverage.size(), "relationships", coverage);
    }

    /** Independent JSON oracle: retain the exact caption, including its recorded provenance. */
    private static String expectedRelationshipStatus(Object value) {
        // Legacy edges have no provenance property or caption suffix at all.
        if (value == null) return null;
        var metadata = object(value);
        Object origin = metadata.get("origin");
        String status;
        if (origin == null) status = "Origin unrecorded";
        else status = switch (origin.toString()) {
            case "TAXONOMY_SEED" -> "Catalogue seed";
            case "PROPAGATED_TRACE" -> "Propagated trace";
            case "IMPACT_DERIVED" -> "Derived impact";
            case "FRAGMENT_PROPOSAL" -> "Fragment proposal";
            case "LLM_SUPPORTED", "SUGGESTED_CANDIDATE" -> "AI-proposed";
            default -> throw new IllegalArgumentException("Unknown relationship origin: " + origin);
        };
        Object evidence = metadata.get("requirementEvidence");
        if ((evidence != null && !array(evidence).isEmpty())
                || "provisional (AI-suggested, not yet confirmed)".equals(metadata.get("includedBecause")))
            return "AI-proposed";
        return status;
    }

    static Map<String, Object> checkText(String name, String bbox, String rawText,
                                         List<String> expected, boolean word) throws IOException {
        return checkText(name, bbox, rawText, expected, word, LEGACY_PAGE_PROFILE);
    }

    static Map<String, Object> checkText(String name, String bbox, String rawText,
                                        List<String> expected, boolean word, PageProfile profile) throws IOException {
        // Poppler emits this fixed DOCTYPE. Strip it before our hardened parser;
        // never resolve the external XHTML DTD or accept arbitrary declarations.
        var xml = XmlSupport.parse(new ByteArrayInputStream(
                bbox.replace(POPPLER_DOCTYPE, "").getBytes(StandardCharsets.UTF_8)));
        var pages = XmlSupport.descendants(xml.getDocumentElement(), "page");
        require(!pages.isEmpty(), name + ": no rendered pages");
        List<Integer> empty = new ArrayList<>();
        StringBuilder bodyText = new StringBuilder();
        for (int index = 0; index < pages.size(); index++) {
            Element page = pages.get(index);
            // Running furniture is at 24pt/796pt; a continued body may start at 51pt.
            double top = word ? 45 : 0;
            double bottom = Double.parseDouble(page.getAttribute("height")) - (word ? 55 : 0);
            List<String> body = XmlSupport.descendants(page, "word").stream()
                    .filter(w -> Double.parseDouble(w.getAttribute("yMin")) >= top
                            && Double.parseDouble(w.getAttribute("yMax")) < bottom)
                    .map(Element::getTextContent).filter(t -> !t.isBlank()).toList();
            if (body.isEmpty()) empty.add(index + 1);
            if (word) {
                String pageText = normalized(String.join(" ", body));
                require(!pageText.endsWith(normalized("Comparative rationale"))
                                && !pageText.endsWith(normalized("Decision result")),
                        name + ": orphan rationale heading on page " + (index + 1));
            }
            bodyText.append(String.join(" ", body)).append(' ');
        }
        require(empty.isEmpty(), name + ": empty page bodies " + empty);
        // Complete frozen fixture: decision71 pages (48 chapter pages), architecture10.
        // Allow3/2 pages for renderer variance; content, empty-body and orphan gates remain.
        // Actual full reformulation fixture: saved revision 25 pages, receipt 26;
        // allow three pages for renderer/browser-answer variance, retaining all content checks.
        int pageLimit = switch (name) {
            case "decision.docx" -> profile.decisionPages();
            case "reformulation-revision.docx" -> 28;
            case "reformulation-adoption.docx" -> 29;
            default -> profile.architecturePages();
        };
        require(!word || pages.size() <= pageLimit, name + ": report grew to " + pages.size() + " pages (limit " + pageLimit + ")");
        // Join body paragraphs across pages. Draw's coordinate order interleaves
        // crossing edges and labels, so its label checks use Poppler's raw order.
        String actual = normalized(word ? bodyText.toString() : rawText);
        require(!expected.isEmpty(), name + ": no expected source content");
        for (String phrase : expected) {
            require(!phrase.isBlank() && actual.contains(normalized(phrase)),
                    name + ": missing text " + phrase.substring(0, Math.min(120, phrase.length())));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pages", pages.size());
        result.put("emptyBodyPages", empty);
        result.put("contentAssertions", expected.size());
        return result;
    }

    static String checkFrozenWordSource(String name,Map<String,byte[]> parts,Map<String,Object> architecture,
                                         String previousHash) throws IOException {
        require(parts.containsKey("docProps/custom.xml") && parts.containsKey("word/document.xml"),name+": missing Word source properties");
        var properties=XmlSupport.parse(new ByteArrayInputStream(parts.get("docProps/custom.xml")));
        var values=new LinkedHashMap<String,String>();
        for(var property:XmlSupport.descendants(properties.getDocumentElement(),"property"))values.put(property.getAttribute("name"),property.getTextContent());
        require(text(architecture,"snapshotId").equals(values.get("taxonomy.snapshot.id")),name+": frozen snapshot identity mismatch");
        String hash=values.get("taxonomy.graph.sha256");
        require(hash!=null && hash.matches("[a-f0-9]{64}") && (previousHash==null || previousHash.equals(hash)),name+": frozen graph hash mismatch");
        var body=XmlSupport.parse(new ByteArrayInputStream(parts.get("word/document.xml"))).getDocumentElement();
        String text=body.getTextContent();
        for(String collection:List.of("nodes","edges"))for(Object value:array(object(architecture.get("diagram")).get(collection))) {
            String id=text(object(value),"id");require(text.contains(id),name+": missing graph evidence "+id);
        }
        return hash;
    }

    private static Map<String,byte[]> unzip(Path path) throws IOException {
        var parts=new LinkedHashMap<String,byte[]>();
        try(var input=new java.util.zip.ZipInputStream(Files.newInputStream(path))) {
            for(var entry=input.getNextEntry();entry!=null;entry=input.getNextEntry()) {
                if(entry.getName().equals("word/document.xml") || entry.getName().equals("docProps/custom.xml") || entry.getName().matches("visio/pages/page[0-9]+\\.xml"))parts.put(entry.getName(),input.readAllBytes());
            }
        }
        return parts;
    }

    private static List<String> expectedDecisionText(Map<String, Object> decision) {
        List<String> expected = new ArrayList<>();
        expected.add(text(decision, "requirement"));
        expected.add(text(object(decision.get("metadata")), "analysisSnapshotId"));
        for (Object value : array(decision.get("chapters"))) {
            var chapter = object(value);
            for (String key : List.of("parentCode", "decisionSummary", "comparativeRationale")) {
                expected.add(text(chapter, key));
            }
            for (Object child : array(chapter.get("children"))) {
                Object reason = object(child).get("reason");
                if (reason instanceof String phrase && !phrase.isBlank()) expected.add(phrase);
            }
        }
        return expected;
    }

    /** Full source values, not summaries or prefixes; absent historical fields stay absent. */
    static List<String> expectedRecordedArchitectureText(Map<String, Object> architecture) {
        var expected = new ArrayList<String>();
        if (!architecture.containsKey("nodeReasons")) return expected;
        for (Object value : object(architecture.get("nodeReasons")).values()) {
            require(value instanceof String reason && !reason.isBlank(), "Invalid recorded node evidence");
            expected.add((String) value);
        }
        if (architecture.get("relations") instanceof Map<?, ?> relations) {
            for (Object value : relations.values()) {
                var relation = object(value);
                for (String field : List.of("presenceReason", "decisionComment")) {
                    if (relation.get(field) instanceof String reason && !reason.isBlank()) expected.add(reason);
                }
            }
        }
        return expected;
    }

    /** Complete visible source values remain required even when a shared edition is printed once. */
    static Set<String> expectedCatalogueSourcesText(Map<String, Object> architecture) {
        var expected = new LinkedHashSet<String>();
        for (Object node : array(object(architecture.get("diagram")).get("nodes"))) {
            if (object(node).get("catalogueOrigin") instanceof Map<?, ?> origin)
                addRecordedFields(expected, origin, List.of("source", "reference", "edition"));
        }
        return expected;
    }

    /** The new page profile does not permit a report to drop the functional payload that justifies it. */
    static Set<String> expectedFunctionalDesignText(Map<String, Object> architecture) {
        var expected = new LinkedHashSet<String>();
        if (!(architecture.get("functionalDesign") instanceof Map<?, ?> design)) return expected;
        for (Object item : array(design.get("steps"))) {
            var step = object(item);
            addRecordedFields(expected, step, List.of("id", "actor", "role", "action", "object", "inputState", "outputState", "condition"));
            addRecordedFields(expected, object(step.get("source")), List.of("exactText"));
        }
        for (Object item : array(design.get("transfers"))) {
            var transfer = object(item);
            addRecordedFields(expected, transfer, List.of("fromStep", "toStep", "object", "state", "reference"));
            addRecordedFields(expected, object(transfer.get("source")), List.of("exactText"));
        }
        for (Object gap : array(design.get("gaps"))) if (gap instanceof String text && !text.isBlank()) expected.add(text);
        for (Object source : array(design.get("unassessedSources")))
            addRecordedFields(expected, object(source), List.of("exactText"));
        if (design.get("clarifications") instanceof List<?> clarifications) {
            for (Object item : clarifications) {
                var clarification = object(item);
                addRecordedFields(expected, clarification, List.of("question"));
                addRecordedFields(expected, object(clarification.get("source")), List.of("exactText"));
            }
        }
        return expected;
    }

    private static List<String> expectedDiagramText(Map<String, Object> architecture) {
        List<String> expected = new ArrayList<>();
        for (Object value : array(object(architecture.get("diagram")).get("nodes"))) {
            var node = object(value);
            if (Boolean.FALSE.equals(node.get("container"))) expected.add(text(node, "label"));
        }
        return expected;
    }

    /** Check all distinct populated scope fields against the rendered Word body, including both ends of a relation. */
    static Set<String> expectedScopedEvidenceText(Map<String, Object> architecture) {
        var expected = new LinkedHashSet<String>();
        for (Object edge : array(object(architecture.get("diagram")).get("edges"))) {
            if (!(object(edge).get("metadata") instanceof Map<?, ?> metadata)
                    || !(metadata.get("requirementEvidence") instanceof List<?> scopes)) continue;
            for (Object scope : scopes) {
                var evidence = object(scope);
                addRecordedFields(expected, object(evidence.get("contribution")), List.of("text", "quote", "condition"));
                if (evidence.get("evidence") instanceof Map<?, ?> decision) {
                    addRecordedFields(expected, decision, List.of("outcome", "necessity", "contribution", "quote",
                            "condition", "alternativeGroup", "rationale", "question"));
                }
            }
        }
        return expected;
    }

    /** Assert each scoped witness occurrence and the distinct original wording in the printed appendix. */
    static Set<String> expectedWitnessInventory(Map<?, ?> decision, String file) {
        Map<?, ?> source = decision;
        if (file.equals("report.docx")) {
            if (!(decision.get("architecture") instanceof Map<?, ?> frozen)) return Set.of();
            source = frozen;
        } else if (decision.get("scope") instanceof Map<?, ?> scope && scope.get("options") instanceof Map<?, ?> options
                && options.get("sections") instanceof List<?> sections && !sections.contains("EVIDENCE")) {
            return Set.of();
        }
        if (!(source.get("requirementEvidence") instanceof Map<?, ?> register)) return Set.of();
        var expected = new LinkedHashSet<String>();
        int passageNumber = 0;
        for (Object value : array(register.get("passages"))) {
            var span = object(object(value).get("span"));
            String occurrence = "Passage " + ++passageNumber + " [" + span.get("start") + ", " + span.get("end") + ")";
            String wording = text(span, "exactText");
            expected.add(wording.isBlank() ? occurrence : occurrence + " · " + wording);
        }
        int ordinal = 0;
        for (Object value : array(register.get("witnesses"))) {
            var witness = object(value);
            expected.add("#" + ++ordinal + " " + text(witness, "nodeCode"));
            addRecordedFields(expected, witness, List.of("quote", "condition", "interpretation", "question", "relationType"));
            if (witness.get("counterparts") instanceof List<?> targets)
                for (Object target : targets) expected.add((String) target);
            if (witness.get("catalogueConditions") instanceof List<?> conditions) {
                for (Object condition : conditions) addRecordedFields(expected, object(condition),
                        List.of("hypothesisId", "preparationId", "condition", "requirementQuote", "rationale"));
            }
        }
        return expected;
    }

    private static void addRecordedFields(Set<String> expected, Map<?, ?> fields, List<String> keys) {
        for (String key : keys) {
            if (fields.get(key) instanceof String text && !text.isBlank()) expected.add(text);
        }
    }

    private static Map<?, ?> object(Object value) {
        if (value instanceof Map<?, ?> object) return object;
        throw new IllegalArgumentException("Expected a JSON object");
    }

    private static List<?> array(Object value) {
        if (value instanceof List<?> array) return array;
        throw new IllegalArgumentException("Expected a JSON array");
    }

    private static String text(Map<?, ?> object, String key) {
        if (object.get(key) instanceof String text) return text;
        throw new IllegalArgumentException("Missing text field " + key);
    }

    private static String relationshipText(String text) {
        // Keep arrows and punctuation: a reversed or missing direction glyph is
        // not equivalent to the canonical source → target caption.
        return text.replaceAll("(?U)\\s+", "");
    }

    private static String normalized(String text) {
        return text.replaceAll("(?U)\\W+", "").toLowerCase(Locale.ROOT);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private static String sha256(Path file) throws IOException {
        return sha256(Files.readAllBytes(file));
    }

    private static Object canonicalJson(Object value) {
        if (value instanceof Map<?, ?> object) {
            var sorted = new java.util.TreeMap<String, Object>();
            object.forEach((key, field) -> sorted.put((String) key, canonicalJson(field)));
            return sorted;
        }
        if (value instanceof List<?> items) return items.stream().map(ScenarioDocumentQa::canonicalJson).toList();
        return value;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String command(String... arguments) throws IOException, InterruptedException {
        Path stdout = Files.createTempFile("scenario-command-", ".out");
        Path stderr = Files.createTempFile("scenario-command-", ".err");
        Process process = null;
        try {
            process = new ProcessBuilder(arguments).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            require(process.waitFor(120, TimeUnit.SECONDS), arguments[0] + " timed out");
            require(process.exitValue() == 0, arguments[0] + " failed (" + process.exitValue() + "): "
                    + Files.readString(stderr) + " " + Files.readString(stdout));
            return Files.readString(stdout);
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            Files.deleteIfExists(stdout);
            Files.deleteIfExists(stderr);
        }
    }

    private static void deleteDirectory(Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}

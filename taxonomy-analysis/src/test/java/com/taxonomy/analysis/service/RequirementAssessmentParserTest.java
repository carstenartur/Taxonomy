package com.taxonomy.analysis.service;

import com.taxonomy.catalog.model.TaxonomyNode;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.RequirementNodeAssessment.*;

import static org.junit.jupiter.api.Assertions.*;

class RequirementAssessmentParserTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SOURCE = "Use the existing archive. If required, duplicate it to tape.";
    private static final String CLAIM = """
            {"requirementQuote":"Use the existing archive.","subjectKinds":["PRODUCT"],"requirementKinds":["FUNCTIONAL"],
             "contributionType":"SUPPORTS","evidenceStatus":"SUPPORTED","evidenceBasis":"INFERRED",
             "necessity":"REQUIRED","scope":"EXISTING_ENVIRONMENT","condition":"","rationale":"The archive enables recovery.","question":""}
            """;
    private static final String OPEN = """
            {"requirementQuote":"","subjectKinds":["PROCESS"],"requirementKinds":["FUNCTIONAL"],
             "contributionType":"DIRECT_SUBJECT","evidenceStatus":"UNRESOLVED","evidenceBasis":"UNSPECIFIED",
             "necessity":"ALTERNATIVE","scope":"UNSPECIFIED","condition":"","rationale":"Destination is unknown.","question":"Which tape library is used?"}
            """;

    @Test
    void supportedIndirectAndUnresolvedDirectClaimsSurviveInPassageOrder() throws Exception {
        var parsed = parse(response(CLAIM + "," + OPEN), SOURCE);
        assertEquals(Map.of("BP", 5d), parsed.scores());
        var claims = parsed.nodeAssessments().get("BP");
        assertEquals(List.of(EvidenceStatus.SUPPORTED, EvidenceStatus.UNRESOLVED),
                claims.stream().map(RequirementNodeAssessment::evidenceStatus).toList());
        assertEquals(ContributionType.SUPPORTS, claims.getFirst().contributionType());
        assertEquals(Scope.EXISTING_ENVIRONMENT, claims.getFirst().scope());
        assertEquals(ContributionType.DIRECT_SUBJECT, claims.getLast().contributionType());
        assertEquals("Which tape library is used?", claims.getLast().question());
    }

    @Test
    void retainsTheQuestionOwnerWithoutChangingPassageEvidence() throws Exception {
        String ownedOpen = OPEN.replace("\"question\":", "\"questionOwner\":\"ARCHITECTURE\",\"question\":");
        var claims = parse(response(CLAIM + "," + ownedOpen), SOURCE).nodeAssessments().get("BP");
        assertEquals("Use the existing archive.", claims.getFirst().requirementQuote());
        assertEquals(EvidenceBasis.INFERRED, claims.getFirst().evidenceBasis());
        assertEquals("ARCHITECTURE", JSON.valueToTree(claims.getLast()).path("questionOwner").asString());
        assertEquals("Which tape library is used?", claims.getLast().question());
        assertThrows(IllegalArgumentException.class, () -> parse(response(ownedOpen.replace("ARCHITECTURE", "SOMEONE")), SOURCE));
        assertThrows(IllegalArgumentException.class, () -> parse(response(CLAIM.replace("\"question\":",
                "\"questionOwner\":\"REQUIREMENT_AUTHOR\",\"question\":")), SOURCE));
    }

    @Test
    void conflictAndNeutralStatesAreIndependentOfScore() throws Exception {
        String conflict = CLAIM.replace("SUPPORTED", "CONFLICT");
        String neutral = CLAIM.replace("SUPPORTED", "OUT_OF_SCOPE")
                .replace("Use the existing archive.", "").replace("INFERRED", "UNSPECIFIED");
        var claims = parse(response(conflict + "," + neutral), SOURCE).nodeAssessments().get("BP");
        assertEquals(List.of(EvidenceStatus.CONFLICT, EvidenceStatus.OUT_OF_SCOPE),
                claims.stream().map(RequirementNodeAssessment::evidenceStatus).toList());
    }

    @Test
    void rejectsClaimsWithoutOriginalEvidenceOrRequiredContext() {
        for (String invalid : List.of(
                CLAIM.replace("Use the existing archive.", "Use the catalogue archive."),
                CLAIM.replace("Use the existing archive.", "use the existing archive."),
                CLAIM.replace("REQUIRED", "OPTIONAL"),
                CLAIM.replace("REQUIRED", "OPTIONAL").replace("\"condition\":\"\"", "\"condition\":\"   \""),
                CLAIM.replace("REQUIRED", "ALTERNATIVE"),
                OPEN.replace("Which tape library is used?", ""),
                OPEN.replace("\"evidenceBasis\":\"UNSPECIFIED\"", "\"evidenceBasis\":\"EXPLICIT\""),
                CLAIM.replace("INFERRED", "UNSPECIFIED"),
                CLAIM.replace("\"PRODUCT\"", "\"PRODUCT\",\"PRODUCT\""),
                CLAIM.replace("\"question\"", "\"extra\":42,\"question\""),
                CLAIM + "," + CLAIM,
                String.join(",", java.util.Collections.nCopies(9, CLAIM)))) {
            assertThrows(IllegalArgumentException.class, () -> parse(response(invalid), SOURCE), invalid);
        }
    }

    @Test
    void conditionalClaimsSurviveWithVerbatimQuotes() throws Exception {
        String optional = CLAIM.replace("REQUIRED", "OPTIONAL").replace("\"condition\":\"\"", "\"condition\":\"If required\"")
                .replace("Use the existing archive.", "If required, duplicate it to tape.");
        String alternative = optional.replace("OPTIONAL", "ALTERNATIVE").replace("SUPPORTS", "PROVIDES");
        var claims = parse(response(optional + "," + alternative), SOURCE).nodeAssessments().get("BP");
        assertEquals(List.of(Necessity.OPTIONAL, Necessity.ALTERNATIVE), claims.stream().map(RequirementNodeAssessment::necessity).toList());
        assertEquals("If required, duplicate it to tape.", claims.getFirst().requirementQuote());
        assertEquals("If required", claims.getFirst().condition());
    }

    @Test
    void legacyReplyLeavesEvidenceAbsent() throws Exception {
        assertTrue(parse("""
                {"BP":{"score":5,"reason":"Old provider"}}
                """, SOURCE).nodeAssessments().isEmpty());
    }

    @Test
    void typedRootCanRetainEvidenceWithoutAllocatingAScore() throws Exception {
        var parsed = parse("""
                {"BP":{"status":"UNRESOLVED","score":null,"reason":"Missing destination","question":"Where?",
                       "assessments":[%s]}}
                """.formatted(OPEN), SOURCE);
        assertTrue(parsed.scores().isEmpty());
        assertEquals(EvidenceStatus.UNRESOLVED, parsed.nodeAssessments().get("BP").getFirst().evidenceStatus());
    }

    @Test
    void productThresholdLeavesSupportedEvidenceAndCatalogueOrderIntact() throws Exception {
        var first = new TaxonomyNode();
        first.setCode("IP-1");
        var second = new TaxonomyNode();
        second.setCode("IP-2");
        var parsed = new LlmResponseParser(JSON).parseIndependentScoreParseResult("""
                {"IP-2":{"score":7,"reason":"Relevant archive","assessments":[%s]},
                 "IP-1":{"score":8,"reason":"Relevant backup","assessments":[%s]}}
                """.formatted(CLAIM, CLAIM), List.of(first, second), 50, SOURCE);
        assertEquals(Map.of("IP-1", 0d, "IP-2", 0d), parsed.scores());
        assertEquals(List.of("IP-1", "IP-2"), List.copyOf(parsed.nodeAssessments().keySet()));
        assertEquals(EvidenceStatus.SUPPORTED, parsed.nodeAssessments().get("IP-2").getFirst().evidenceStatus());
    }

    @Test
    void completionSchemasPermitSourceEvidenceInExistingNodeObjects() {
        var root = AssessmentCompletion.forRoot("BP", SOURCE, 1000);
        var child = AssessmentCompletion.forChildren(List.of("BP-2"), SOURCE, 1000);
        var rootNode = JSON.valueToTree(root.schema()).path("properties").path("BP").path("anyOf").path(0);
        var childNode = JSON.valueToTree(child.schema()).path("$defs").path("assessment");
        assertTrue(rootNode.path("properties").has("assessments"));
        assertTrue(childNode.path("properties").has("assessments"));
    }

    @Test
    void structuredPassageAlternativesFollowEvidenceStatusBasisAndNecessity() {
        for (var options : List.of(AssessmentCompletion.forRoot("IP", SOURCE, 1024),
                AssessmentCompletion.forChildren(List.of("IP-2"), SOURCE, 1024))) {
            var schema = JSON.valueToTree(options.schema());
            var choices = schema.at("/$defs/passage/anyOf");
            assertFalse(schema.at("/$defs/quotedEvidence/enum").valueStream().anyMatch(v -> v.asString().isBlank()));
            assertFalse(schema.at("/$defs/supportedContribution/enum").valueStream().anyMatch(v -> v.asString().equals("UNDETERMINED")));
            for (var status : RequirementNodeAssessment.EvidenceStatus.values()) {
                for (var basis : RequirementNodeAssessment.EvidenceBasis.values()) {
                    for (var necessity : RequirementNodeAssessment.Necessity.values()) {
                        var accepted = choices.valueStream().filter(choice ->
                                choice.at("/properties/evidenceStatus/enum").valueStream().anyMatch(v -> status.name().equals(v.asString()))
                                && choice.at("/properties/evidenceBasis/enum").valueStream().anyMatch(v -> basis.name().equals(v.asString()))
                                && choice.at("/properties/necessity/enum").valueStream().anyMatch(v -> necessity.name().equals(v.asString())))
                                .toList();
                        boolean supported = status == RequirementNodeAssessment.EvidenceStatus.SUPPORTED;
                        if (supported && basis == RequirementNodeAssessment.EvidenceBasis.UNSPECIFIED) {
                            assertTrue(accepted.isEmpty());
                            continue;
                        }
                        assertEquals(1, accepted.size(), status + "/" + basis + "/" + necessity);
                        var variant = accepted.getFirst();
                        assertFalse(variant.path("additionalProperties").booleanValue());
                        assertEquals(variant.path("properties").size(), variant.path("required").size());
                        boolean quoted = supported || status == RequirementNodeAssessment.EvidenceStatus.CONFLICT
                                || basis == RequirementNodeAssessment.EvidenceBasis.EXPLICIT;
                        assertEquals(quoted ? "#/$defs/quotedEvidence" : "#/$defs/requirementQuote",
                                variant.at("/properties/requirementQuote/$ref").asString());
                        assertEquals(supported ? "#/$defs/supportedContribution" : "#/$defs/contributionType",
                                variant.at("/properties/contributionType/$ref").asString());
                        var question = variant.at("/properties/question");
                        if (status == RequirementNodeAssessment.EvidenceStatus.UNRESOLVED) assertEquals(1, question.path("minLength").intValue());
                        else assertEquals(List.of(""), question.path("enum").valueStream().map(v -> v.asString()).toList());
                        boolean conditional = supported && (necessity == RequirementNodeAssessment.Necessity.OPTIONAL
                                || necessity == RequirementNodeAssessment.Necessity.ALTERNATIVE);
                        var condition = variant.at("/properties/condition");
                        assertEquals(conditional ? 1 : 0, condition.path("minLength").intValue());
                        assertEquals(RequirementNodeAssessment.MAX_CONDITION_LENGTH, condition.path("maxLength").intValue());
                    }
                }
            }
        }
    }

    @Test
    void childSchemaOffersOriginalSentencesAndKeepsLongSourceQuotesFree() {
        String source = "  Prüfe den Pegel.\r\nDie Behörde ruft Stufe 3 aus.";
        var options = AssessmentCompletion.forChildren(List.of("IP-1000"), source, 750);
        var quote = JSON.valueToTree(options.schema()).at("/$defs/requirementQuote");
        assertEquals(List.of("Prüfe den Pegel.", "Die Behörde ruft Stufe 3 aus.", source.strip(), ""),
                quote.path("enum").valueStream().map(node -> node.asString()).toList());
        assertEquals(750, options.maxOutputTokens());
        String manySentences = IntStream.range(0, 13).mapToObj(i -> "Sentence " + i + ".")
                .collect(Collectors.joining(" "));
        for (String longer : List.of("A".repeat(1025), manySentences)) {
            var free = JSON.valueToTree(AssessmentCompletion.forRoot("IP", longer, 750).schema())
                    .at("/$defs/requirementQuote");
            assertFalse(free.has("enum"));
            assertEquals(RequirementNodeAssessment.MAX_QUOTE_LENGTH, free.path("maxLength").intValue());
        }
    }

    @Test
    void renderedPromptDistinguishesContributionDirectionAndConditionalObligations() {
        var templates = new PromptTemplateService();
        templates.setTemplate("BP", "Business Requirement: {{BUSINESS_TEXT}}");
        String prompt = templates.renderPrompt("BP", SOURCE, "BP-1: Example", 100, "BP-1");
        assertTrue(prompt.contains("DIRECT_SUBJECT:") && prompt.contains("own function"));
        assertTrue(prompt.contains("SUPPORTS:") && prompt.contains("downstream"));
        assertTrue(prompt.contains("REQUIRES:") && prompt.contains("depends"));
        assertTrue(prompt.contains("original passage") && prompt.contains("REQUIRED can be conditional"));
    }

    private static String response(String claims) {
        return """
                {"BP":{"score":5,"reason":"Ranking explanation","assessments":[%s]}}
                """.formatted(claims);
    }

    private static LlmService.ScoreParseResult parse(String response, String source) throws Exception {
        var root = new TaxonomyNode();
        root.setCode("BP");
        root.setTaxonomyRoot("BP");
        var parser = new LlmResponseParser(JSON);
        return parser.parseScoreParseResult(response, List.of(root), 100d, ScoreAssessmentKind.ROOT_RELEVANCE, source);
    }
}

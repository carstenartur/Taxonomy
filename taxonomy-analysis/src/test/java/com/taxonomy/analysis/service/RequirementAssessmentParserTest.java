package com.taxonomy.analysis.service;

import com.taxonomy.analysis.assessment.AssessmentSourceSpans;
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

    @Test
    void selectedDuplicateKeepsItsExactOccurrenceAndConditionThroughReceiptAndEvidenceFreeze() throws Exception {
        String sentence = "Die Werkstatt darf das Gerät nicht freigeben.";
        String source = sentence + "\r\n" + sentence;
        String id = AssessmentSourceSpans.offer(source).selectionId();
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        String prompt = templates.renderRootPrompt("BP", source, "BP");
        assertTrue(prompt.contains("S2: 9=Die 10=Werkstatt"));
        assertTrue(prompt.contains(id));
        String archiveDigest = com.taxonomy.identity.StableIdentityHash.sha256(source);
        assertFalse(prompt.contains(archiveDigest));
        String schema = JSON.writeValueAsString(AssessmentCompletion.forRoot("BP", source, 1000).schema());
        assertTrue(schema.contains(id));
        assertFalse(schema.contains(archiveDigest));
        String selected = CLAIM.replace("Use the existing archive.", sentence)
                .replace("\"question\":", """
                        "duty":{"sourceId":"%s","kind":"PROHIBITION","quote":2,"actor":[9,10],"object":[12,13],
                                "condition":[14,15],"requiredEvidence":"Gerät bleibt gesperrt."},"question":
                        """.formatted(id));
        var assessments = parse(response(selected), source).nodeAssessments();
        var claim = assessments.get("BP").getFirst();
        assertEquals(sentence, claim.requirementQuote());
        assertEquals(archiveDigest, claim.duty().selection().sourceId());
        assertThrows(IllegalArgumentException.class, () -> parse(response(selected.replace(id, archiveDigest)), source));
        assertEquals("Die Werkstatt", claim.duty().actor());
        assertEquals("das Gerät", claim.duty().object());
        assertEquals("nicht freigeben", claim.duty().condition());
        var recorded = JSON.treeToValue(JSON.valueToTree(assessments.get("BP")), Object.class);
        assertEquals(assessments.get("BP"), com.taxonomy.analysis.assessment.RequirementAssessmentContract.decodeRecorded(recorded));
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, assessments, null, "");
        register.requireSource(source);
        var modeled = register.duties().stream().filter(duty -> duty.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL)
                .findFirst().orElseThrow();
        assertEquals(source.lastIndexOf(sentence), modeled.span().start());
        assertEquals(com.taxonomy.dto.RequirementDuty.State.OPEN, modeled.state());
        for (String invalid : List.of(selected.replace(id, "0".repeat(64)), selected.replace("[9,10]", "[1,2]"),
                selected.replace("[9,10]", "[10,9]"), selected.replace("[12,13]", "[13,999]"),
                selected.replace("[12,13]", "[12.0,13]"), selected.replace(sentence, "Eine andere Quelle.")))
            assertThrows(IllegalArgumentException.class, () -> parse(response(invalid), source));
        assertThrows(IllegalArgumentException.class, () -> parse(response(selected), source + "!"));
        assertThrows(IllegalArgumentException.class, () -> parse(response(CLAIM.replace("\"Use the existing archive.\"", "2")), source));
        assertEquals("string", JSON.valueToTree(AssessmentCompletion.forRoot("BP", source, 1000).schema())
                .at("/$defs/quotedEvidence/type").asString());
        assertThrows(IllegalArgumentException.class, () -> parse(response(JSON.writeValueAsString(claim)), source));
        assertEquals("", parse(response(selected.replace("[9,10]", "null")), source)
                .nodeAssessments().get("BP").getFirst().duty().actor());
    }

    @Test
    void twoSelectedObjectOccurrencesInOneSentenceKeepTheirOwnDutiesCriteriaAndArchivedWitnesses() throws Exception {
        String source = "Das Amt muss die Akte speichern und die Akte freigeben.";
        String digest = com.taxonomy.identity.StableIdentityHash.sha256(source);
        String base = CLAIM.replace("Use the existing archive.", source);
        String first = base.replace("\"question\":", """
                "duty":{"sourceId":"%s","kind":"FUNCTION","quote":"S1","actor":"[2,2]","object":"[4,5]",
                        "condition":null,"requiredEvidence":"Speichern prüfen."},"question":
                """.formatted(AssessmentSourceSpans.offer(source).selectionId()));
        String second = first.replace("[4,5]", "[8,9]").replace("Speichern prüfen.", "Freigabe prüfen.");
        var firstClaims = parse(response(first), source).nodeAssessments().get("BP");
        var secondClaims = parse(response(second), source).nodeAssessments().get("BP");
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, Map.of("BP", firstClaims, "AP", secondClaims), null, "");
        var restored = JSON.readValue(JSON.writeValueAsBytes(register), com.taxonomy.dto.RequirementEvidenceRegister.class);
        restored.requireSource(source);
        assertEquals(com.taxonomy.dto.RequirementEvidenceRegister.CURRENT_VERSION, restored.version());
        assertEquals(2, restored.duties().size());
        assertNotEquals(restored.duties().getFirst().id(), restored.duties().getLast().id());
        for (var duty : restored.duties()) {
            assertEquals(1, duty.witnessIndices().size());
            var witness = restored.witnesses().get(duty.witnessIndices().getFirst());
            boolean store = duty.requiredEvidence().equals("Speichern prüfen.");
            assertEquals(store ? "BP" : "AP", witness.nodeCode());
            assertEquals(store ? source.indexOf("die Akte") : source.lastIndexOf("die Akte"), witness.duty().selection().objectStart());
        }
        var swapped = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(restored);
        var swappedDuty = (tools.jackson.databind.node.ObjectNode) swapped.path("duties").get(0);
        swappedDuty.putArray("witnessIndices").add(restored.duties().getLast().witnessIndices().getFirst());
        var forged = JSON.treeToValue(swapped, com.taxonomy.dto.RequirementEvidenceRegister.class);
        assertThrows(IllegalArgumentException.class, () -> forged.requireSource(source));
        var limited = restored.select(java.util.Set.of("AP"));
        limited.requireSource(source);
        assertEquals(List.of("Freigabe prüfen."), limited.duties().stream()
                .filter(duty -> duty.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL)
                .map(com.taxonomy.dto.RequirementDuty::requiredEvidence).toList());

        // Version 2 archives used one literal identity even when their source witnesses retained positions.
        String legacyId = "d3c8d3dc99fb1163b6767b1f93906bc1d4f748c1c29209e7c3ee772f953ebc5c";
        var oldDuty = new com.taxonomy.dto.RequirementDuty(legacyId, restored.duties().getFirst().span(),
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, com.taxonomy.dto.RequirementDuty.Origin.MODEL,
                "Amt", "die Akte", "", "Speichern prüfen.", com.taxonomy.dto.RequirementDuty.State.OPEN, List.of(0, 1));
        var old = new com.taxonomy.dto.RequirementEvidenceRegister(2, digest, restored.passages(), restored.witnesses(), "", List.of(oldDuty));
        var reopened = JSON.readValue(JSON.writeValueAsBytes(old), com.taxonomy.dto.RequirementEvidenceRegister.class);
        reopened.requireSource(source);
        assertEquals(2, reopened.version());
        assertEquals(legacyId, reopened.select(java.util.Set.of("BP")).duties().getFirst().id());
        String literal = base.replace("\"question\":", """
                "duty":{"kind":"FUNCTION","quote":"%s","actor":"Amt","object":"die Akte",
                        "condition":"","requiredEvidence":"Speichern prüfen."},"question":
                """.formatted(source));
        var fresh = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parse(response(literal), source).nodeAssessments(), null, "");
        assertEquals(com.taxonomy.dto.RequirementEvidenceRegister.CURRENT_VERSION, fresh.version());
        assertEquals(legacyId, fresh.duties().getFirst().id());
    }

    @Test
    void printedSentenceLabelsQuotedTokenRangesAndUniqueVerbatimPhrasesResolveAgainstTheSameSentence() throws Exception {
        String sentence = "Das Amt darf bei Bedarf den Aktenstand lesen.";
        String source = "Start. Weiter. " + sentence;
        String id = AssessmentSourceSpans.offer(source).selectionId();
        String wire = CLAIM.replace("Use the existing archive.", sentence).replace("\"question\":", """
                "duty":{"sourceId":"%s","kind":"FUNCTION","quote":"S3","actor":"[5,6]","object":"[10,11]",
                        "condition":"bei Bedarf","requiredEvidence":"Zugriff nachvollziehen."},"question":
                """.formatted(id));
        var claim = parse(response(wire), source).nodeAssessments().get("BP").getFirst().duty();
        assertEquals("Das Amt", claim.actor());
        assertEquals("den Aktenstand", claim.object());
        assertEquals("bei Bedarf", claim.condition());
        assertEquals(source.indexOf("bei Bedarf"), claim.selection().conditionStart());
        var numeric = wire.replace("\"S3\"", "3").replace("\"[5,6]\"", "[5,6]")
                .replace("\"[10,11]\"", "[10,11]").replace("\"bei Bedarf\"", "[8,9]");
        assertEquals(claim, parse(response(numeric), source).nodeAssessments().get("BP").getFirst().duty());
        for (String bad : List.of("[-1,6]", "[5,321]", "[6,5]", "[4,5]", "[5,06]", "Start", "Akten", "das Amt"))
            assertThrows(IllegalArgumentException.class, () -> parse(response(wire.replace("[5,6]", bad)), source));
        for (String bad : List.of("S0", "S03", "S4", "-1", "s3"))
            assertThrows(IllegalArgumentException.class, () -> parse(response(wire.replace("\"S3\"", "\"" + bad + "\"")), source));
        String repeated = source.replace("lesen.", "und bei Bedarf lesen.");
        String ambiguous = wire.replace(id, AssessmentSourceSpans.offer(repeated).selectionId())
                .replace("lesen.", "und bei Bedarf lesen.");
        assertThrows(IllegalArgumentException.class, () -> parse(response(ambiguous), repeated));
        String longer = "Warten. ".repeat(8) + source;
        String extended = wire.replace(id, AssessmentSourceSpans.offer(longer).selectionId())
                .replace("\"S3\"", "\"S11\"").replace("[5,6]", "[21,22]").replace("[10,11]", "[26,27]");
        assertEquals(sentence, parse(response(extended), longer).nodeAssessments().get("BP").getFirst().duty().quote());
        var schema = JSON.valueToTree(AssessmentCompletion.forRoot("BP", longer, 1000).schema());
        assertEquals("S11", schema.at("/$defs/duty/anyOf/1/properties/quote/anyOf/0/enum/10").asString());
        assertTrue(schema.at("/$defs/sourceRange/anyOf").valueStream().anyMatch(x -> x.path("type").asString().equals("string")));
    }

    @Test
    void oversizedOfferPreservesTheCompleteSourceAndVerbatimEvidence() throws Exception {
        String source = SOURCE + " x".repeat(400);
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        String prompt = templates.renderRootPrompt("BP", source, "BP");
        assertTrue(prompt.contains(source));
        assertFalse(prompt.contains("Source selections for this requirement. sourceId="));
        assertEquals(1, parse(response(CLAIM), source).nodeAssessments().get("BP").size());
        assertEquals(2, JSON.valueToTree(AssessmentCompletion.forRoot("BP", source, 1000).schema())
                .at("/$defs/duty/anyOf").size());
    }

    @Test
    void selectedDutyRetainsItsLargerOriginalAssessmentQuote() throws Exception {
        String source = "Vorbedingung. Das Amt muss die Akte speichern.";
        var parsed = parse(response(selectedClaim(source, source, "S2")), source);
        var claim = parsed.nodeAssessments().get("BP").getFirst();
        assertEquals(source, claim.requirementQuote());
        assertEquals("Das Amt muss die Akte speichern.", claim.duty().quote());

        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parsed.nodeAssessments(), null, "");
        register.requireSource(source);
        assertEquals(0, register.witnesses().getFirst().location().start());
        assertEquals(source.length(), register.witnesses().getFirst().location().end());
        var duties = register.duties().stream()
                .filter(duty -> duty.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL).toList();
        assertEquals(1, duties.size());
        assertEquals(14, duties.getFirst().span().start());
        assertEquals("Das Amt muss die Akte speichern.", duties.getFirst().span().exactText());
    }

    @Test
    void selectedDutyPreservesQuotationMarksAndWhitespaceInTheOriginalContext() throws Exception {
        for (String name : List.of("\"Akte A\"", "„Akte A“", "»Akte A«", "„Akte\u00a0A“")) {
            String sentence = "Das Amt muss " + name + " speichern.";
            String source = "Kontext.\r\n" + sentence + "\r\nDer Beleg bleibt erhalten.";
            var parsed = parse(response(selectedClaim(source, source, "S2")), source);
            var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parsed.nodeAssessments(), null, "");
            register.requireSource(source);
            var witness = register.witnesses().getFirst();
            assertEquals(source, witness.quote());
            assertEquals(sentence, witness.duty().quote());
            assertEquals(10, witness.duty().selection().quoteStart());
            assertEquals(0, witness.location().start());
            assertEquals(source.length(), witness.location().end());
            assertEquals(com.taxonomy.dto.RequirementEvidenceRegister.Attribution.MULTIPLE_PASSAGES,
                    witness.location().attribution());
        }
    }

    @Test
    void selectedDutyKeepsItsOccurrenceInsideRepeatedContextAfterArchiveRoundTrip() throws Exception {
        String sentence = "Das Amt muss die Akte speichern.";
        String source = sentence + "\r\n" + sentence;
        var parsed = parse(response(selectedClaim(source, source, "S2")), source);
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parsed.nodeAssessments(), null, "");
        var restored = JSON.readValue(JSON.writeValueAsBytes(register), com.taxonomy.dto.RequirementEvidenceRegister.class);
        restored.requireSource(source);
        var selected = restored.select(java.util.Set.of("BP"));
        selected.requireSource(source);
        var duties = selected.duties().stream()
                .filter(duty -> duty.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL).toList();
        assertEquals(1, duties.size());
        assertEquals(34, duties.getFirst().span().start());
        assertEquals(sentence, duties.getFirst().span().exactText());
        assertEquals(source, selected.witnesses().getFirst().quote());
        assertEquals(34, selected.witnesses().getFirst().duty().selection().quoteStart());

        var changed = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(restored);
        ((tools.jackson.databind.node.ObjectNode) changed.at("/witnesses/0/duty/selection")).put("quoteStart", 0);
        var forged = JSON.treeToValue(changed, com.taxonomy.dto.RequirementEvidenceRegister.class);
        assertThrows(IllegalArgumentException.class, () -> forged.requireSource(source));
    }

    @Test
    void selectedDutyLocatesTheRightOccurrenceOfItsRepeatedEnclosingQuote() throws Exception {
        String quote = "Kontext. Das Amt muss handeln.";
        String source = quote + "\r\n" + quote;
        var parsed = parse(response(selectedClaim(source, quote, "S4")), source);
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parsed.nodeAssessments(), null, "");
        register.requireSource(source);
        assertEquals(quote, register.witnesses().getFirst().quote());
        assertEquals(32, register.witnesses().getFirst().location().start());
        assertEquals(62, register.witnesses().getFirst().location().end());
        var duties = register.duties().stream()
                .filter(duty -> duty.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL).toList();
        assertEquals(1, duties.size());
        assertEquals(41, duties.getFirst().span().start());
    }

    @Test
    void selectedDutyRejectsContextFromAnotherOccurrence() {
        String source = "Kontext. Das Amt muss handeln. Abweichung. Das Amt muss handeln.";
        String quote = "Kontext. Das Amt muss handeln.";
        assertThrows(IllegalArgumentException.class,
                () -> parse(response(selectedClaim(source, quote, "S4")), source));
    }

    @Test
    void selectedDutyRejectsAnAmbiguousEnclosingQuote() {
        String sentence = "Das Amt muss handeln.";
        String quote = sentence + " " + sentence;
        String source = quote + " " + sentence;
        assertThrows(IllegalArgumentException.class,
                () -> parse(response(selectedClaim(source, quote, "S2")), source));
    }

    @Test
    void selectedDutyRejectsChangedSourceCharactersAndMeaning() {
        String source = "Kontext.\r\nDas Amt darf „Akte\u00a0A“ nicht vor 3 Tagen freigeben.";
        for (String quote : List.of(source.replace('„', '"').replace('“', '"'),
                source.replace('\u00a0', ' '), source.replace("\r\n", "\n"),
                source.replace("nicht ", ""), source.replace("3 Tagen", "2 Tagen"),
                source.replace("freigeben", "speichern"))) {
            assertThrows(IllegalArgumentException.class,
                    () -> parse(response(selectedClaim(source, quote, "S2")), source), quote);
        }
    }

    private static String selectedClaim(String source, String quote, String sentence) {
        var claim = (tools.jackson.databind.node.ObjectNode) JSON.readTree(CLAIM);
        claim.put("requirementQuote", quote);
        var duty = claim.putObject("duty");
        duty.put("sourceId", AssessmentSourceSpans.offer(source).selectionId());
        duty.put("kind", "FUNCTION");
        duty.put("quote", sentence);
        duty.putNull("actor");
        duty.putNull("object");
        duty.putNull("condition");
        duty.put("requiredEvidence", "Speicherung prüfen.");
        return JSON.writeValueAsString(claim);
    }

    @Test
    void selectedAtomicClauseUsesOriginalOffsetsWithoutEchoingTheDutyText() throws Exception {
        String source = "Das Amt muss die Akte speichern und bei Bedarf die Akte freigeben.";
        String selected = selectedClaim(source, source, "[8,13]");
        var wire = (tools.jackson.databind.node.ObjectNode) JSON.readTree(selected);
        var duty = (tools.jackson.databind.node.ObjectNode) wire.get("duty");
        duty.put("object", "[10,11]");
        duty.put("condition", "[8,9]");
        String reply = response(JSON.writeValueAsString(wire));

        var parsed = parse(reply, source);
        var claim = parsed.nodeAssessments().get("BP").getFirst().duty();
        assertEquals("bei Bedarf die Akte freigeben.", claim.quote());
        assertEquals("die Akte", claim.object());
        assertEquals("bei Bedarf", claim.condition());
        assertEquals(source.indexOf("bei Bedarf"), claim.selection().quoteStart());
        var register = com.taxonomy.dto.RequirementEvidenceRegister.freeze(source, parsed.nodeAssessments(), null, "");
        register.requireSource(source);
        assertEquals(claim.quote(), register.duties().stream()
                .filter(item -> item.origin() == com.taxonomy.dto.RequirementDuty.Origin.MODEL)
                .findFirst().orElseThrow().span().exactText());

        for (String invalid : List.of(reply.replace("[8,13]", "[13,8]"),
                reply.replace("[8,13]", "[8,14]"), reply.replace("[10,11]", "[4,5]"),
                reply.replace("[8,9]", "[7,9]")))
            assertThrows(IllegalArgumentException.class, () -> parse(invalid, source));
        String crossed = "Das Amt muss die Akte speichern. Bei Bedarf die Akte freigeben.";
        assertThrows(IllegalArgumentException.class,
                () -> parse(response(selectedClaim(crossed, crossed, "[6,9]")), crossed));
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

package com.taxonomy.dto;

import com.taxonomy.dto.ArchitectureFragmentMatch.Binding;
import com.taxonomy.dto.ArchitectureFragmentMatch.Finding;
import com.taxonomy.dto.ArchitectureFragmentMatch.LocalizedText;
import com.taxonomy.dto.ArchitectureFragmentMatch.Reference;
import com.taxonomy.dto.ArchitectureFragmentMatch.Role;
import com.taxonomy.dto.ArchitectureFragmentMatch.Status;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class FragmentEvidenceRegisterTest {
    @Test void frozenAdmissionSurvivesReportsAndPartialSelectionsCannotRetainForeignEndpoints() {
        String source = "The catalogue publishes discovery metadata.";
        var span = new SourceSpan(0, source.length(), source);
        var refs = List.of(new Reference("metadata", "DCAT", "3", "Section 5", "https://www.w3.org/TR/vocab-dcat-3/",
                "Der Katalog beschreibt Ressourcen.", "The catalogue describes resources."));
        var checks = List.of(new LocalizedText("Metadaten prüfen.", "Check the metadata."));
        var questions = List.of(new LocalizedText("Wer pflegt den Katalog?", "Who maintains the catalogue?"));
        var bindings = List.of(new Binding("CR-1112", "00000000-0000-0000-0000-000000000001", "metadata", "approved"),
                new Binding("IP-1158", "00000000-0000-0000-0000-000000000002", "metadata", "draft"));
        var match = new ArchitectureFragmentMatch("DATA_CATALOGUE", ArchitectureFragmentMatch.VERSION, Status.SUGGESTED,
                List.of(new Role("metadata", true, Finding.PRESENT, span)), bindings, List.of(), refs, checks, questions);
        var codes = bindings.stream().map(Binding::code).toList();
        String policy = CandidateRetrievalPlan.ADJACENT_TARGET_POLICY;
        var queries = CandidateRetrievalPlan.sourceSpans(source, policy).stream()
                .map(s -> new CandidateRetrievalPlan.Query(s, "CATALOGUE_LEXICAL", codes)).toList();
        var plan = new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(source), queries.size(), codes, queries, Map.of(), List.of(match));
        var admitted = new CandidateCohort("source-revision", "CATALOGUE_LEXICAL", codes, Set.of(), null, Set.of(), plan);
        var result = new AnalysisResult();
        result.freezeRequirementEvidence(source, admitted);
        var evidence = result.getRequirementEvidence();
        assertEquals(List.of(match), evidence.architectureFragments());
        assertTrue(evidence.witnesses().isEmpty());
        assertEquals(0, evidence.getOverview().modelVerifiedWitnesses());
        assertEquals(List.of(match), evidence.select(Set.copyOf(codes)).architectureFragments());
        assertTrue(evidence.select(Set.of("CR-1112")).architectureFragments().isEmpty());
        assertEquals(List.of(match), evidence.withStopReason("PAUSED").architectureFragments());
        var mapper = JsonMapper.builder().build();
        String saved = mapper.writeValueAsString(evidence);
        var restored = mapper.readValue(saved, RequirementEvidenceRegister.class);
        assertEquals(evidence, restored);
        restored.requireSource(source);
        var tampered = mapper.readTree(saved);
        var roleEvidence = (tools.jackson.databind.node.ObjectNode) tampered.at("/architectureFragments/0/roles/0/evidence");
        roleEvidence.put("exactText", "X" + source.substring(1));
        assertThrows(IllegalArgumentException.class, () -> mapper.treeToValue(tampered, RequirementEvidenceRegister.class).requireSource(source));
        assertThrows(IllegalArgumentException.class, () -> result.freezeRequirementEvidence("new text", admitted));
        result.freezeRequirementEvidence(source, null);
        assertTrue(result.getRequirementEvidence().architectureFragments().isEmpty());
    }
}

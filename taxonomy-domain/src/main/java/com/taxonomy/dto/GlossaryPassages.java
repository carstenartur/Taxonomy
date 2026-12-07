package com.taxonomy.dto;

import com.taxonomy.identity.StableIdentityHash;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Exact, zero-based locations of node evidence in this particular version of the original text. */
public final class GlossaryPassages {
    private GlossaryPassages() {}

    public static Map<String, List<Integer>> forText(RequirementEvidenceRegister register, String original) {
        if (register == null || original == null || !StableIdentityHash.sha256(original).equals(register.sourceSha256()))
            return Map.of();
        var byCode = new HashMap<String, TreeSet<Integer>>();
        for (var witness : register.witnesses()) {
            var location = witness.location();
            if (location.attribution() != RequirementEvidenceRegister.Attribution.EXACT || location.passage() == null)
                continue;
            int index = location.passage();
            var span = register.passages().get(index).span();
            var start = location.start();
            var end = location.end();
            if (start == null || end == null || start < span.start() || end > span.end() || start >= end
                    || span.end() > original.length() || !original.startsWith(span.exactText(), span.start())
                    || end - start != witness.quote().length() || !original.startsWith(witness.quote(), start)) continue;
            byCode.computeIfAbsent(witness.nodeCode(), ignored -> new TreeSet<>()).add(index);
        }
        var result = new HashMap<String, List<Integer>>();
        byCode.forEach((code, indices) -> result.put(code, List.copyOf(indices)));
        return Map.copyOf(result);
    }
}

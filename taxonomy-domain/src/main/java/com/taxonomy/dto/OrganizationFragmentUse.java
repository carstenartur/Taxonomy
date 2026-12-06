package com.taxonomy.dto;

import java.util.List;

/** A reference to an existing element in the exact architecture used to choose a local implementation. */
public record OrganizationFragmentUse(String targetOrgId, String targetOrgTitle, String ruleOrgId, String ruleOrgTitle,
        String elementId, String elementTitle, String elementType, String repositoryId, String modelSha256) {
    public OrganizationFragmentUse {
        for (String value : List.of(targetOrgId, targetOrgTitle, ruleOrgId, ruleOrgTitle,
                elementId, elementTitle, elementType, repositoryId)) {
            if (value.isBlank()) throw new IllegalArgumentException("Incomplete local fragment reference");
        }
        if (modelSha256 == null || !modelSha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("A local implementation needs an exact architecture version");
    }
}

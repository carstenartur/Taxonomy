package com.taxonomy.reporting.api.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.RequirementEvidenceRegister;
import java.util.Map;

/** Captured graph and its source metadata for CSV and Excel report extensions. */
public record ArchitectureInventory(DiagramModel graph, Map<String, String> nodeReasons,
                                   Map<String, Map<String, String>> relationReasons, Map<String, String> metadata,
                                   boolean german, RequirementEvidenceRegister evidence, String requirement,
                                   com.taxonomy.dto.FunctionalDesign functionalDesign,
                                   @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                   com.taxonomy.dto.ArchitectureGuidance guidance) {
    public ArchitectureInventory(DiagramModel graph, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons, Map<String, String> metadata,
            boolean german, RequirementEvidenceRegister evidence, String requirement,
            com.taxonomy.dto.FunctionalDesign functionalDesign) {
        this(graph, nodeReasons, relationReasons, metadata, german, evidence, requirement, functionalDesign, null);
    }

    public ArchitectureInventory(DiagramModel graph, Map<String, String> nodeReasons,
            Map<String, Map<String, String>> relationReasons, Map<String, String> metadata,
            boolean german, RequirementEvidenceRegister evidence, String requirement) {
        this(graph, nodeReasons, relationReasons, metadata, german, evidence, requirement, null);
    }
}

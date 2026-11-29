package com.taxonomy.portfolio.reformulation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

final class ReformulationWorkerAnswers {
    private ReformulationWorkerAnswers() {}

    static JsonNode textSchema(ObjectMapper json) {
        return json.readTree("""
                {"kind":"TEXT","options":[],"unit":null,"minimum":null,"maximum":null,
                 "optionMeanings":[],"incompatibleOptions":[],"applicability":[]}
                """);
    }
}

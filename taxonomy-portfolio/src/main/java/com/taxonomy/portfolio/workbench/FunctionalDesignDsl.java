package com.taxonomy.portfolio.workbench;

import com.taxonomy.dsl.mapper.ModelToAstMapper;
import com.taxonomy.dsl.model.ArchitectureElement;
import com.taxonomy.dsl.model.ArchitectureRelation;
import com.taxonomy.dsl.model.ArchitectureRequirement;
import com.taxonomy.dsl.model.ArchitectureView;
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.LinkedHashMap;
import java.util.Map;

/** An editable logical design. Transfer objects describe exchanged information, including a physical object's state. */
final class FunctionalDesignDsl {
    private FunctionalDesignDsl() { }

    static String render(FunctionalDesign design, String original, String snapshot, String requirementKey, String title) {
        if (design == null || !design.matches(original))
            throw PortfolioException.conflict("This snapshot has no functional design for the selected requirement version");
        String prefix = "FD-" + design.sourceSha256().substring(0, 12) + "-";
        var model = new CanonicalArchitectureModel();
        var originalRequirement = new ArchitectureRequirement(prefix + "SOURCE", title, original);
        var provenance = originalRequirement.getExtensions();
        provenance.put("x-source-sha256", design.sourceSha256());
        provenance.put("x-snapshot", snapshot);
        provenance.put("x-requirement-key", requirementKey);
        provenance.put("x-design-status", design.status().name());
        for (int i = 0; i < design.gaps().size(); i++)
            provenance.put("x-open-question-" + (i + 1), design.gaps().get(i));
        for (int i = 0; i < design.unassessedSources().size(); i++) {
            var span = design.unassessedSources().get(i);
            provenance.put("x-unassessed-span-" + (i + 1), span.start() + ":" + span.end());
        }
        for (int i = 0; i < design.clarifications().size(); i++) {
            var clarification = design.clarifications().get(i);
            provenance.put("x-clarification-span-" + (i + 1), clarification.source().start() + ":" + clarification.source().end());
            provenance.put("x-clarification-question-" + (i + 1), clarification.question());
        }
        for (int i = 0; i < design.reviewQuestions().size(); i++) {
            var review = design.reviewQuestions().get(i);
            provenance.put("x-review-span-" + (i + 1), review.source().start() + ":" + review.source().end());
            provenance.put("x-review-question-" + (i + 1), review.question());
        }
        model.getRequirements().add(originalRequirement);
        var view = new ArchitectureView(prefix + "VIEW", title);
        view.setLayout("hierarchical");
        view.getExtensions().put("x-design-status", design.status().name());
        for (var step : design.steps()) {
            String id = prefix + step.id();
            var fields = sourceFields(step.source());
            fields.put("x-step-id", step.id());
            if (step.follows() != null) fields.put("x-follows-step", step.follows());
            if (step.derivation() != null) fields.put("x-proposal-origin", step.derivation().key());
            fields.put("x-kind", step.kind().name());
            fields.put("x-actor", step.actor());
            fields.put("x-role", step.role());
            fields.put("x-object", step.object());
            fields.put("x-condition", step.condition());
            fields.put("x-input-state", step.inputState());
            fields.put("x-output-state", step.outputState());
            if (step.kind() == RequirementDuty.Kind.FUNCTION) {
                var function = new ArchitectureElement(id, "Process", step.action(), step.source().exactText(), null);
                function.setExtensions(fields);
                model.getElements().add(function);
                view.getIncludes().add(id);
            } else {
                var obligation = new ArchitectureRequirement(id, step.action(), step.source().exactText());
                obligation.setExtensions(fields);
                model.getRequirements().add(obligation);
            }
        }
        int index = 0;
        for (var transfer : design.transfers()) {
            String id = prefix + "TRANSFER-" + ++index;
            var information = new ArchitectureElement(id, "InformationProduct",
                    transfer.object() + " · " + transfer.state(), transfer.source().exactText(), null);
            var fields = sourceFields(transfer.source());
            fields.put("x-object", transfer.object());
            fields.put("x-state", transfer.state());
            if (transfer.derivation() != null) fields.put("x-proposal-origin", transfer.derivation().key());
            if (transfer.reference() != null) fields.put("x-reference", transfer.reference());
            information.setExtensions(fields);
            model.getElements().add(information);
            view.getIncludes().add(id);
            model.getRelations().add(relation(prefix + transfer.fromStep(), "PRODUCES", id, fields));
            model.getRelations().add(relation(prefix + transfer.toStep(), "CONSUMES", id, fields));
        }
        if (!view.getIncludes().isEmpty()) model.getViews().add(view);
        return new TaxDslSerializer().serialize(new ModelToAstMapper().toDocument(model, "functional-design." + design.sourceSha256()));
    }

    private static Map<String,String> sourceFields(SourceSpan span) {
        var fields = new LinkedHashMap<String,String>();
        fields.put("x-source-start-utf16", Integer.toString(span.start()));
        fields.put("x-source-end-utf16-exclusive", Integer.toString(span.end()));
        fields.put("x-review-status", "unreviewed");
        return fields;
    }

    private static ArchitectureRelation relation(String source, String kind, String target, Map<String,String> sourceFields) {
        var relation = new ArchitectureRelation(source, kind, target);
        relation.setStatus("proposed");
        relation.setProvenance("functional-design");
        relation.setExtensions(new LinkedHashMap<>(sourceFields));
        return relation;
    }
}

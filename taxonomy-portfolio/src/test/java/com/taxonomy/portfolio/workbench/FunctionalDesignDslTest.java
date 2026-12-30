package com.taxonomy.portfolio.workbench;

import com.taxonomy.dsl.mapper.AstToModelMapper;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FunctionalDesignDslTest {
    @Test void editableStepsKeepExplicitOrderWithoutCreatingAnExchange() {
        String source = "A must log a request.\nThen: B (Reviewer) must check the request.";
        var passages = FunctionalDesign.passages(source, java.util.Locale.ENGLISH);
        var first = FunctionalDesign.Step.explicit("S1", source, passages.getFirst(), null);
        var last = FunctionalDesign.Step.explicit("S2", source, passages.getLast(), first);
        var design = new FunctionalDesign(StableIdentityHash.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(first, last), List.of(), List.of(), passages);
        var text = FunctionalDesignDsl.render(design, source, "snap-1", "REQ-1", "Lab");
        var model = new AstToModelMapper().map(new TaxDslParser().parse(text));
        assertThat(model.getRelations()).isEmpty();
        assertThat(model.getElements()).hasSize(2).anySatisfy(element -> assertThat(element.getExtensions())
                .containsEntry("x-step-id", "S2").containsEntry("x-follows-step", "S1")
                .containsEntry("x-proposal-origin", "EXPLICIT").containsEntry("x-role", "Reviewer"));
    }

    @Test void editableModelPreservesBothEndsOfAnExchangeAndKeepsProhibitionsOutOfPositiveFlow() {
        String source = "A prepares a \"sample\".\nB receives the sample.\nC cannot release the sample.";
        var passages = SourceSpan.passages(source);
        var prepare = new FunctionalDesign.Step("S1", "A", "", "prepare", "sample", "", "prepared", "",
                RequirementDuty.Kind.FUNCTION, passages.get(0));
        var receive = new FunctionalDesign.Step("S2", "B", "", "receive", "sample", "prepared", "held", "",
                RequirementDuty.Kind.FUNCTION, passages.get(1));
        var denial = new FunctionalDesign.Step("S3", "C", "", "cannot release", "sample", "", "", "",
                RequirementDuty.Kind.PROHIBITION, passages.get(2));
        var design = new FunctionalDesign(StableIdentityHash.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(prepare, receive, denial), List.of(new FunctionalDesign.Transfer("S1", "S2", "sample",
                "prepared", new SourceSpan(0, source.length(), source))), List.of("Who records the handover?"), List.of(),
                List.of(new FunctionalDesign.Clarification(passages.get(0), "Who records the \"sample\"?\nWho verifies it?")));
        var text = FunctionalDesignDsl.render(design, source, "snap-1", "REQ-1", "Lab");
        var model = new AstToModelMapper().map(new TaxDslParser().parse(text));
        assertThat(model.getElements()).hasSize(3);
        assertThat(model.getViews()).singleElement().satisfies(view -> assertThat(view.getIncludes()).hasSize(3));
        assertThat(model.getRelations()).hasSize(2).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo("proposed"));
        var produces = model.getRelations().stream().filter(r -> "PRODUCES".equals(r.getRelationType())).findFirst().orElseThrow();
        var consumes = model.getRelations().stream().filter(r -> "CONSUMES".equals(r.getRelationType())).findFirst().orElseThrow();
        assertThat(produces.getTargetId()).isEqualTo(consumes.getTargetId());
        assertThat(produces.getSourceId()).endsWith("-S1");
        assertThat(consumes.getSourceId()).endsWith("-S2");
        assertThat(model.getRequirements()).anySatisfy(r -> {
            assertThat(r.getText()).isEqualTo(source);
            assertThat(r.getExtensions()).containsEntry("x-open-question-1", design.gaps().getFirst());
            assertThat(r.getExtensions()).containsEntry("x-clarification-span-1", passages.getFirst().start() + ":" + passages.getFirst().end())
                    .containsEntry("x-clarification-question-1", design.clarifications().getFirst().question());
        }).anySatisfy(r -> assertThat(r.getExtensions()).containsEntry("x-kind", "PROHIBITION"));
        assertThatThrownBy(() -> FunctionalDesignDsl.render(design, source + " X", "snap-2", "REQ-1", "Lab"))
                .isInstanceOf(PortfolioException.class);
    }

    @Test void provisionalStepsAndQuestionsSurviveWithoutAssignedActorsOrControl() {
        String source = "Two authorized members must exchange messages.";
        var span = new SourceSpan(0, source.length(), source);
        var step = new FunctionalDesign.Step("S1", "", "Sender", "Send message", "messages", "", "", "",
                RequirementDuty.Kind.FUNCTION, span, new FunctionalDesign.Derivation(FunctionalDesign.Origin.PATTERN));
        var question = new FunctionalDesign.Clarification(span, "Who replies?");
        var design = new FunctionalDesign(StableIdentityHash.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(step), List.of(), List.of(), List.of(span), List.of(), List.of(question));
        var text = FunctionalDesignDsl.render(design, source, "snap-1", "REQ-1", "Lab");
        var model = new AstToModelMapper().map(new TaxDslParser().parse(text));
        assertThat(model.getRelations()).isEmpty();
        assertThat(model.getElements()).singleElement().satisfies(element -> assertThat(element.getExtensions())
                .containsEntry("x-proposal-origin", "PATTERN").doesNotContainKey("x-follows-step"));
        assertThat(model.getRequirements()).anySatisfy(r -> assertThat(r.getExtensions())
                .containsEntry("x-review-span-1", "0:" + source.length()).containsEntry("x-review-question-1", question.question())
                .doesNotContainKey("x-clarification-question-1"));
    }
}

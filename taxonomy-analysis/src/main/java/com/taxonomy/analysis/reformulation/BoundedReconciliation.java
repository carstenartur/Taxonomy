package com.taxonomy.analysis.reformulation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.analysis.service.PromptBudgetExceededException;
import com.taxonomy.reformulation.ReconciliationBudgetFailure;
import com.taxonomy.reformulation.ReconciliationBudgetFailure.ItemKind;
import com.taxonomy.reformulation.ReconciliationBudgetFailure.Reason;
import com.taxonomy.reformulation.DecisionAnswer;
import com.taxonomy.reformulation.DecisionQuestion;
import com.taxonomy.reformulation.ReconciliationInput;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.reformulation.Section;
import com.taxonomy.reformulation.Statement;
import com.taxonomy.reformulation.ValidationReport;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Exact round evidence stays frozen while provider-sized views are reviewed independently. */
final class BoundedReconciliation {
    private static final String ENCODING = "bounded-reconciliation-v1";
    private static final int MAX_DETAIL_VIEWS = 16;

    enum Scope { OVERVIEW, DETAIL, ARCHIVE }
    record View(String encoding, Scope scope, ReconciliationInput input,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            List<String> attachmentIds) {
        View(String encoding, Scope scope, ReconciliationInput input) { this(encoding, scope, input, null); }
        View(Scope scope, ReconciliationInput input) { this(ENCODING, scope, input); }
    }
    record Plan(List<View> views, boolean hasOverview) {
        ValidationReport.Finding coverageFinding() {
            return new ValidationReport.Finding(ValidationReport.Kind.SEMANTIC_REVIEW, "BOUNDED_RECONCILIATION",
                    hasOverview
                            ? "The joint review compared the requirement and current proposals. Taxonomy, discovery and archival evidence were reviewed in separate views, so interactions between those views still need review."
                            : "The joint review exceeded the provider budget. Each view was reviewed separately, so comparisons across views still need review.",
                    List.of(), List.of());
        }
    }

    private record Item(ItemKind kind, String id) {}

    private final ObjectMapper json;

    BoundedReconciliation(ObjectMapper json) { this.json = json; }

    Plan plan(ReconciliationInput input, Consumer<View> budget) {
        var overview = new View(Scope.OVERVIEW, input);
        boolean hasOverview = rejection(budget, overview) == null;
        try {
            return pack(input, budget, overview, hasOverview, false);
        } catch (ReconciliationBudgetException rejected) {
            if (rejected.detail().reason() != Reason.DEPENDENCY_CLOSURE
                    || rejected.detail().itemKind() != ItemKind.QUESTION) throw rejected;
            var separated = pack(input, budget, overview, hasOverview, true);
            verifyCoverage(input, separated);
            return separated;
        }
    }

    private Plan pack(ReconciliationInput input, Consumer<View> budget, View overview, boolean hasOverview, boolean scopedAttachments) {
        var views = new LinkedHashSet<View>();
        if (hasOverview) views.add(overview);

        var selected = new LinkedHashSet<Item>();
        View accepted = null;
        int ordinal = 0;
        for (var item : items(input)) {
            ordinal++;
            selected.add(item);
            var next = view(input, selected, scopedAttachments);
            var rejected = rejection(budget, next);
            if (rejected != null && accepted != null) {
                addDetail(views, accepted, hasOverview);
                selected.clear();
                selected.add(item);
                next = view(input, selected, scopedAttachments);
                rejected = rejection(budget, next);
            }
            if (rejected != null) {
                checkMinimum(input, budget, scopedAttachments);
                throw tooLarge(Reason.DEPENDENCY_CLOSURE, Scope.DETAIL, item.kind(), ordinal, rejected);
            }
            accepted = next;
        }
        if (accepted == null) accepted = checkMinimum(input, budget, scopedAttachments);
        addDetail(views, accepted, hasOverview);
        appendArchiveViews(input, budget, views, hasOverview);
        return new Plan(List.copyOf(views), hasOverview);
    }

    private View checkMinimum(ReconciliationInput input, Consumer<View> budget, boolean scopedAttachments) {
        var minimum = view(input, Set.of(), scopedAttachments);
        var rejected = rejection(budget, minimum);
        if (rejected != null) throw tooLarge(Reason.MINIMUM_ENVELOPE, Scope.DETAIL, ItemKind.NONE, 0, rejected);
        return minimum;
    }

    private static PromptBudgetExceededException rejection(Consumer<View> budget, View view) {
        try {
            budget.accept(view);
            return null;
        } catch (PromptBudgetExceededException rejected) {
            return rejected;
        }
    }

    private void appendArchiveViews(ReconciliationInput input, Consumer<View> budget, Set<View> views, boolean hasOverview) {
        String frozen = input.baseline().frozenContext().get("inheritedDecisionContext");
        if (frozen == null) return;
        var entries = json.readTree(frozen);
        if (!entries.isArray()) throw new IllegalArgumentException("Malformed inherited decision context");
        var selected = json.createArrayNode();
        View accepted = null;
        int entryIndex = 0;
        int firstEntryIndex = 0;
        for (var entry : entries) {
            selected.add(entry);
            var next = archiveView(input, selected, firstEntryIndex);
            var rejected = rejection(budget, next);
            if (rejected != null && accepted != null) {
                addDetail(views, accepted, hasOverview);
                selected = json.createArrayNode().add(entry);
                firstEntryIndex = entryIndex;
                next = archiveView(input, selected, firstEntryIndex);
                rejected = rejection(budget, next);
            }
            if (rejected != null) throw tooLarge(Reason.ARCHIVE_ENTRY, Scope.ARCHIVE, ItemKind.ARCHIVE_ENTRY, entryIndex + 1, rejected);
            accepted = next;
            entryIndex++;
        }
        if (accepted != null) addDetail(views, accepted, hasOverview);
    }

    private View archiveView(ReconciliationInput input, JsonNode entries, int firstEntryIndex) {
        var baseline = input.baseline();
        var context = new TreeMap<>(baseline.frozenContext());
        context.put("inheritedDecisionContext", json.writeValueAsString(entries));
        var archive = new ReformulationBaseline(baseline.scope(), baseline.sourceVersionId(), baseline.originalText(),
                baseline.originalTextHash(), baseline.snapshotId(), baseline.snapshotPayload(), context,
                baseline.language(), baseline.algorithmVersion());
        // Repeated entries at different original positions are separate evidence in the plan.
        return new View(ENCODING + "-archive-" + firstEntryIndex, Scope.ARCHIVE,
                new ReconciliationInput(archive, input.round(), List.of(), List.of(), List.of(), List.of(), Map.of(), Map.of(), List.of()));
    }

    private static void addDetail(Set<View> views, View detail, boolean hasOverview) {
        if (!views.add(detail)) return;
        int count = views.size() - (hasOverview ? 1 : 0);
        if (count > MAX_DETAIL_VIEWS)
            throw new ReconciliationBudgetException(new ReconciliationBudgetFailure(Reason.VIEW_LIMIT,
                    failureScope(detail.scope()), ItemKind.NONE, 0, null, count, MAX_DETAIL_VIEWS));
    }

    private static Set<Item> items(ReconciliationInput input) {
        var items = new LinkedHashSet<Item>();
        var knownStatements = new LinkedHashSet<String>();
        input.statements().forEach(s -> knownStatements.add(s.id()));
        var aliases = new LinkedHashSet<String>();
        input.questions().forEach(q -> aliases.addAll(q.referenceIds()));
        // Section order is already frozen. Place its evidence next to its first use, then
        // include any records without a section and all directed boundaries.
        for (var section : input.sections()) {
            items.add(new Item(ItemKind.SECTION, section.id()));
            section.statementIds().stream().filter(knownStatements::contains).forEach(id -> items.add(new Item(ItemKind.STATEMENT, id)));
            section.questionIds().stream().filter(aliases::contains).forEach(id -> items.add(new Item(ItemKind.QUESTION, id)));
        }
        input.statements().forEach(s -> items.add(new Item(ItemKind.STATEMENT, s.id())));
        input.questions().forEach(q -> items.add(new Item(ItemKind.QUESTION, q.id())));
        input.boundaryEdges().keySet().stream().sorted().forEach(id -> items.add(new Item(ItemKind.EDGE, id)));
        input.answers().stream().filter(a -> !aliases.contains(a.questionId()))
                .forEach(a -> items.add(new Item(ItemKind.ANSWER, a.id())));
        return items;
    }

    private View view(ReconciliationInput input, Set<Item> items, boolean scopedAttachments) {
        var questionIds = new LinkedHashSet<String>();
        var statementIds = new LinkedHashSet<String>();
        var sectionIds = new LinkedHashSet<String>();
        var edgeIds = new LinkedHashSet<String>();
        var questions = input.questions().stream().filter(q -> q.referenceIds().stream()
                .anyMatch(id -> items.contains(new Item(ItemKind.QUESTION, id)))).toList();
        questions.forEach(q -> {
            questionIds.addAll(q.referenceIds());
            statementIds.addAll(q.affectedStatementIds());
            q.discoveries().forEach(d -> edgeIds.addAll(d.edgeIds()));
        });
        if (scopedAttachments) input.sections().stream().filter(s -> items.contains(new Item(ItemKind.SECTION, s.id())))
                .forEach(s -> statementIds.addAll(s.statementIds()));
        var statements = input.statements().stream().filter(s -> statementIds.contains(s.id())
                || items.contains(new Item(ItemKind.STATEMENT, s.id()))).toList();
        statements.forEach(s -> edgeIds.addAll(s.architectureLinks()));
        statementIds.clear();
        statements.forEach(s -> statementIds.add(s.id()));
        var edges = new TreeMap<String, String>();
        input.boundaryEdges().forEach((id, evidence) -> {
            if (edgeIds.contains(id) || items.contains(new Item(ItemKind.EDGE, id))) {
                edges.put(id, evidence);
                var edge = json.readTree(evidence);
                sectionIds.add(edge.path("sourceCode").asText());
                sectionIds.add(edge.path("targetCode").asText());
            }
        });
        List<Section> sections = input.sections().stream().filter(s -> sectionIds.contains(s.id())
                || items.contains(new Item(ItemKind.SECTION, s.id()))
                || s.questionIds().stream().anyMatch(questionIds::contains)).toList();
        List<DecisionAnswer> answers = input.answers().stream().filter(a -> questionIds.contains(a.questionId())
                || items.contains(new Item(ItemKind.ANSWER, a.id()))).toList();
        var shared = new TreeMap<String, List<String>>();
        input.sharedInformation().forEach((id, members) -> {
            if (members.stream().anyMatch(statementIds::contains)) shared.put(id, members);
        });
        var detail = new ReconciliationInput(input.baseline(), input.round(), sections, statements, questions, answers,
                edges, shared, input.globalConstraintIds());
        if (!scopedAttachments) return new View(Scope.DETAIL, detail);
        // Keep every section carrying an alias in the decision review. Fetch its catalogue attachments
        // when that section is explicitly selected, or sooner if independently referenced by evidence.
        var attachments = ReconcilePromptBuilder.evidenceCodes(detail, json);
        items.stream().filter(i -> i.kind() == ItemKind.SECTION).forEach(i -> attachments.add(i.id()));
        return new View("bounded-reconciliation-v2-scoped-attachments", Scope.DETAIL, detail, List.copyOf(attachments));
    }

    private void verifyCoverage(ReconciliationInput source, Plan plan) {
        var sections = new LinkedHashSet<Section>();
        var statements = new LinkedHashSet<Statement>();
        var questions = new LinkedHashSet<DecisionQuestion>();
        var answers = new LinkedHashSet<DecisionAnswer>();
        var edges = new TreeMap<String,String>();
        var shared = new TreeMap<String,List<String>>();
        var attachments = new LinkedHashSet<String>();
        var archive = json.createArrayNode();
        for (var view : plan.views()) {
            var part = view.input();
            if (view.scope() == Scope.ARCHIVE)
                json.readTree(part.baseline().frozenContext().get("inheritedDecisionContext")).forEach(archive::add);
            if (view.scope() != Scope.DETAIL) continue;
            if (part.baseline() != source.baseline() || !part.globalConstraintIds().equals(source.globalConstraintIds()))
                throw new IllegalStateException("Incomplete bounded reconciliation constraints");
            sections.addAll(part.sections());
            statements.addAll(part.statements());
            questions.addAll(part.questions());
            answers.addAll(part.answers());
            edges.putAll(part.boundaryEdges());
            shared.putAll(part.sharedInformation());
            attachments.addAll(view.attachmentIds());
        }
        var expectedCodes = ReconcilePromptBuilder.evidenceCodes(source, json);
        source.sections().forEach(section -> expectedCodes.add(section.id()));
        String history = source.baseline().frozenContext().get("inheritedDecisionContext");
        if (!sections.containsAll(source.sections()) || !statements.containsAll(source.statements())
                || !questions.containsAll(source.questions()) || !answers.containsAll(source.answers())
                || !edges.equals(source.boundaryEdges()) || !shared.equals(source.sharedInformation())
                || !attachments.equals(expectedCodes) || history != null && !archive.equals(json.readTree(history)))
            throw new IllegalStateException("Incomplete bounded reconciliation evidence");
    }

    private static ReconciliationBudgetFailure.Scope failureScope(Scope scope) {
        return scope == Scope.ARCHIVE ? ReconciliationBudgetFailure.Scope.ARCHIVE : ReconciliationBudgetFailure.Scope.DETAIL;
    }

    private static ReconciliationBudgetException tooLarge(Reason reason, Scope scope, ItemKind itemKind, int ordinal,
            PromptBudgetExceededException rejection) {
        var envelope = new ReconciliationBudgetFailure.Envelope(rejection.getInputCharacters(), rejection.getMaxInputCharacters(),
                rejection.getInputBytes(), rejection.getMaxInputBytes(), rejection.getEstimatedInputTokens(),
                rejection.getEstimatedMaxInputTokens());
        return new ReconciliationBudgetException(new ReconciliationBudgetFailure(reason, failureScope(scope), itemKind, ordinal, envelope, 0, 0));
    }
}

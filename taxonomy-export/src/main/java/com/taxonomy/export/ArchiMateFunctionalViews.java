package com.taxonomy.export;

import com.taxonomy.archimate.ArchiMateView;
import com.taxonomy.archimate.ArchiMateView.Note;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.export.FunctionalDesignSections.Section;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reading pages for proposed behaviour. ArchiMate Label nodes are editable diagram notes,
 * so a handoff never asserts a Flow between unrelated catalogue elements.
 */
public final class ArchiMateFunctionalViews {
    private static final int WIDTH = 1134;
    private static final int GAP = 18;
    private static final int MARGIN = 24;
    private static final int HEADING = 0xcbe1f4;
    private static final int STEP = 0xebf4ff;
    private static final int HANDOFF = 0xd7f2eb;
    private static final int QUESTION = 0xffefcf;
    private static final int CONTROL = 0xfce4e2;
    private static final int SOURCE = 0xf2f4f7;

    private final List<ArchiMateView> views = new ArrayList<>();
    private final boolean de;

    private ArchiMateFunctionalViews(boolean de) {
        this.de = de;
    }

    public static List<ArchiMateView> from(FunctionalDesign design, String original,
                                           RequirementEvidenceRegister register, boolean de) {
        if (design == null || !design.matches(original)) return List.of();
        var pages = new ArchiMateFunctionalViews(de);
        var details = FunctionalDesignSections.details(design, original, register, de);
        var steps = new ArrayList<Card>();
        for (int i = 0; i < design.steps().size(); i++) {
            var step = design.steps().get(i);
            var section = details.steps().get(i);
            int colour = switch (step.kind()) {
                case FUNCTION -> STEP;
                case PROHIBITION -> CONTROL;
                case CONSTRAINT, QUALITY -> QUESTION;
            };
            steps.add(new Card(step.id(), section.title() + "\n" + String.join("\n", section.lines()), colour));
        }
        pages.pages("steps", details.summary().title(), String.join(" ", details.summary().lines()), pairs(steps));
        pages.handoffs(design, details.handoffs());
        pages.list("questions", details.questions(), QUESTION);
        pages.list("criteria", details.criteria(), HANDOFF);
        pages.list("sources", details.sources(), SOURCE);
        return List.copyOf(pages.views);
    }

    private void handoffs(FunctionalDesign design, Section section) {
        Map<String, FunctionalDesign.Step> steps = design.steps().stream()
                .collect(Collectors.toMap(FunctionalDesign.Step::id, Function.identity()));
        var rows = new ArrayList<List<Card>>();
        if (design.transfers().isEmpty()) rows.add(List.of(new Card("none", section.lines().getFirst(), SOURCE)));
        for (int i = 0; i < design.transfers().size(); i++) {
            var transfer = design.transfers().get(i);
            String key = "handoff-" + (i + 1);
            rows.add(List.of(endpoint(key + "-from", de ? "Von" : "From", steps.get(transfer.fromStep())),
                    new Card(key, section.lines().get(i), HANDOFF),
                    endpoint(key + "-to", de ? "An" : "To", steps.get(transfer.toStep()))));
        }
        pages("handoffs", section.title(), de
                ? "Je Zeile eine vorgeschlagene Übergabe. Die Pfeile beschreiben die Richtung zwischen Schritten."
                : "Each row shows one proposed handoff. Arrows indicate the direction between steps.", rows);
    }

    private static Card endpoint(String id, String label, FunctionalDesign.Step step) {
        String actor = step.actor().isBlank() ? step.role() : step.actor();
        return new Card(id, label + " " + step.id() + (actor.isBlank() ? "" : " · " + actor) + "\n" + step.action(), STEP);
    }

    private void list(String key, Section section, int colour) {
        if (section == null) return;
        var cards = new ArrayList<Card>();
        for (var line : section.lines()) {
            if (!line.isBlank()) cards.add(new Card(key + "-" + (cards.size() + 1), line, colour));
        }
        if (cards.isEmpty()) return;
        String guide = de ? "Q verweist auf eine Belegstelle im Anforderungstext." : "Q refers to a passage in the requirement.";
        if ("sources".equals(key)) guide = de
                ? "Textbereiche [Start, Ende) in UTF-16. Der vollständige Originaltext steht in taxonomy.requirementText."
                : "Ranges [start, end) use UTF-16. See taxonomy.requirementText for the complete original.";
        pages(key, section.title(), guide, pairs(cards));
    }

    private static List<List<Card>> pairs(List<Card> cards) {
        var rows = new ArrayList<List<Card>>();
        for (int i = 0; i < cards.size(); i += 2) rows.add(cards.subList(i, Math.min(i + 2, cards.size())));
        return rows;
    }

    private void pages(String key, String title, String guide, List<List<Card>> rows) {
        // Five sections of at most six pages leave room for both native catalogue diagrams
        // inside the 32-view exchange limit. Long designs use a taller canvas, never elision.
        var heights = rows.stream().mapToInt(row -> row.stream().mapToInt(c -> c.height(width(row))).max().orElseThrow() + GAP).toArray();
        long target = Math.max(920, Math.ceilDiv(java.util.Arrays.stream(heights).asLongStream().sum(), 6));
        long used = 0;
        var sheets = new ArrayList<List<Note>>();
        var notes = new ArrayList<Note>();
        sheets.add(notes);
        int start = MARGIN + new Card("heading", title + " · 6/6\n" + guide, HEADING).height(WIDTH) + GAP;
        int y = start;
        for (int i = 0; i < rows.size(); i++) {
            if (used >= target * sheets.size()) {
                notes = new ArrayList<>();
                sheets.add(notes);
                y = start;
            }
            int x = MARGIN;
            var row = rows.get(i);
            for (var card : row) {
                notes.add(card.note(x, y, width(row), heights[i] - GAP));
                x += width(row) + GAP;
            }
            y += heights[i];
            used += heights[i];
        }
        for (int i = 0; i < sheets.size(); i++) {
            String name = title + (sheets.size() == 1 ? "" : " · " + (i + 1) + "/" + sheets.size());
            var heading = new Card("heading", name + "\n" + guide, HEADING);
            sheets.get(i).addFirst(heading.note(MARGIN, MARGIN, WIDTH, start - MARGIN - GAP));
            views.add(new ArchiMateView("functional-" + key + "-" + (i + 1), name, List.of(), List.of(),
                    sheets.get(i), de ? "de" : "en"));
        }
    }

    private static int width(List<Card> row) {
        return (WIDTH + GAP) / row.size() - GAP;
    }

    private record Card(String id, String text, int colour) {
        int height(int width) {
            int columns = (width - 40) / 9;
            int lines = text.lines().mapToInt(line -> ArchiMateDiagramService.labelLines(line, columns)).sum();
            return Math.max(62, 28 + 19 * lines);
        }

        Note note(int x, int y, int width, int height) {
            return new Note(id, text, x, y, width, height, colour >> 16, colour >> 8 & 255, colour & 255);
        }
    }
}

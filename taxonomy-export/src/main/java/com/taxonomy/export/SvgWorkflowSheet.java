package com.taxonomy.export;

import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.export.FunctionalDesignSections.Section;

import java.util.ArrayList;
import java.util.List;

import static com.taxonomy.export.SvgDiagramRenderer.font;
import static com.taxonomy.export.SvgDiagramRenderer.number;
import static com.taxonomy.export.SvgDiagramRenderer.text;

/** A separate reading order for the proposed behaviour. Only recorded handoffs imply direction. */
final class SvgWorkflowSheet {
    private static final int COLUMN = 600;
    private static final int LEADING = 21;
    private static final int SIZE = 14;
    private static final String INK = "#26374b";
    private static final String ACCENT = "#00645c";

    private final DiagramExportContext.Workflow workflow;
    private final DiagramLanguage language;
    private final ExportTheme theme;
    private final Section introduction;
    private final List<Group> groups = new ArrayList<>();
    private final List<String> requirement = new ArrayList<>();

    private record Group(String title, List<Card> cards) {}
    private record Card(String attributes, String color, List<String> title, List<String> lines, String target) {
        int height() { return LEADING * (title.size() + lines.size()) + 22; }
    }

    SvgWorkflowSheet(DiagramExportContext.Workflow workflow, DiagramLanguage language, ExportTheme theme) {
        this.workflow = workflow;
        this.language = language;
        this.theme = theme;
        var design = workflow.design();
        var details = FunctionalDesignSections.details(design, workflow.original(), workflow.register(), language.german());
        introduction = details.summary();
        var steps = new ArrayList<Card>();
        for (var step : design.steps()) {
            var section = details.steps().get(steps.size());
            String color = switch (step.kind()) {
                case FUNCTION -> ACCENT;
                case PROHIBITION -> "#a02e24";
                case CONSTRAINT -> "#67418f";
                case QUALITY -> "#175b91";
            };
            // Step identifiers are constrained to S[1-9][0-9]* by FunctionalDesign.
            String passage = details.sourceIds().get(step.source());
            steps.add(new Card("class=\"functional-step\" id=\"functional-step-" + step.id()
                    + "\" data-step-id=\"" + step.id() + "\"", color, wrap(section.title(), true),
                    section.lines().stream().flatMap(line -> wrap(line, false).stream()).toList(), "functional-source-" + passage));
        }
        if (!steps.isEmpty()) groups.add(new Group(language.text("Steps and constraints", "Schritte und Vorgaben"), steps));
        var transfers = details.handoffs();
        var handoffs = new ArrayList<Card>();
        for (int i = 0; i < design.transfers().size(); i++) {
            var transfer = design.transfers().get(i);
            handoffs.add(new Card("class=\"functional-handoff\" data-from-step=\"" + transfer.fromStep()
                    + "\" data-to-step=\"" + transfer.toStep() + "\"", "#175b91", List.of(),
                    wrap(transfers.lines().get(i), false), "functional-step-" + transfer.toStep()));
        }
        groups.add(handoffs.isEmpty() ? register(transfers, false) : new Group(transfers.title(), handoffs));
        if (details.questions() != null) groups.add(register(details.questions(), false));
        if (details.criteria() != null) groups.add(register(details.criteria(), false));
        if (details.sources() != null) groups.add(register(details.sources(), true));
        workflow.original().lines().filter(line -> !line.isBlank()).forEach(line -> requirement.addAll(wrap(line, false)));
    }

    private static Group register(Section section, boolean sources) {
        var entries = new ArrayList<Card>();
        for (String line : section.lines()) {
            if (line.isBlank()) continue;
            String id = sources ? " id=\"functional-source-Q" + (entries.size() + 1) + "\"" : "";
            entries.add(new Card("class=\"functional-entry\"" + id, INK, List.of(), wrap(line, false), null));
        }
        return new Group(section.title(), entries);
    }

    private static List<String> wrap(String value, boolean bold) {
        return DiagramTextWrapper.wrapMeasured(value, font(SIZE, bold), COLUMN - 60, Integer.MAX_VALUE, "");
    }

    double preferredWidth() {
        int totalHeight = groups.stream().flatMap(group -> group.cards().stream()).mapToInt(Card::height).sum()
                + LEADING * requirement.size();
        // Fit two cards side by side on a laptop. Use more columns only for very long inventories.
        return COLUMN * Math.max(2, Math.ceil(totalHeight / 10_000.0));
    }

    String linkTitle() {
        FunctionalDesign design = workflow.design();
        return introduction.title() + language.text(" · Steps: ", " · Schritte: ") + design.steps().size()
                + language.text(" · Handoffs: ", " · Übergaben: ") + design.transfers().size();
    }

    double append(StringBuilder svg, double width, double top) {
        int columns = (int) (width / COLUMN);
        svg.append("<g id=\"functional-design\" data-source-sha256=\"").append(workflow.design().sourceSha256()).append("\">\n");
        double y = heading(svg, top, linkTitle());
        for (String line : introduction.lines()) {
            text(svg, 14, y + 15, "start", SIZE, false, theme.canvasText(INK), line);
            y += LEADING;
        }
        for (var group : groups) {
            if (group.cards().isEmpty()) continue;
            y = heading(svg, y, group.title());
            for (int i = 0; i < group.cards().size(); i += columns) {
                int rowHeight = 0;
                for (int col = 0; col < columns && i + col < group.cards().size(); col++) {
                    var card = group.cards().get(i + col);
                    appendCard(svg, card, col * COLUMN + 14, y);
                    rowHeight = Math.max(rowHeight, card.height());
                }
                y += rowHeight + 10;
            }
        }
        y = heading(svg, y, language.text("Source requirement", "Ausgangsanforderung"));
        text(svg, 14, y + 15, "start", SIZE, false, theme.canvasText(INK), "SHA-256 · " + workflow.design().sourceSha256());
        y += LEADING + 8;
        int rows = Math.ceilDiv(requirement.size(), columns);
        for (int index = 0; index < requirement.size(); index++) {
            text(svg, 14 + (index / rows) * COLUMN, y + 15 + (index % rows) * LEADING, "start",
                    SIZE, false, theme.canvasText(INK), requirement.get(index));
        }
        svg.append("</g>\n");
        return y + rows * LEADING + 24;
    }

    private double heading(StringBuilder svg, double y, String label) {
        text(svg, 14, y + 28, "start", 18, true, theme.canvasText("#10253f"), label);
        return y + 44;
    }

    private void appendCard(StringBuilder svg, Card card, int x, double y) {
        String accent = theme.canvasText(card.color());
        svg.append("<g ").append(card.attributes()).append(">\n")
                .append("<rect x=\"").append(x).append("\" y=\"").append(number(y)).append("\" width=\"")
                .append(COLUMN - 26).append("\" height=\"").append(card.height()).append("\" rx=\"6\" fill=\"")
                .append(accent).append("\" fill-opacity=\"0.055\"/>\n")
                .append("<rect x=\"").append(x).append("\" y=\"").append(number(y + 8)).append("\" width=\"3\" height=\"")
                .append(card.height() - 16).append("\" fill=\"").append(accent).append("\"/>\n");
        double baseline = y + 25;
        for (String line : card.title()) {
            text(svg, x + 16, baseline, "start", SIZE, true, accent, line);
            baseline += LEADING;
        }
        // A multiline handoff is one tab stop. On step cards only the source citation is a link.
        boolean handoff = card.target() != null && card.title().isEmpty();
        if (handoff) link(svg, card.target());
        for (String line : card.lines()) {
            boolean citation = !handoff && card.target() != null && line.startsWith(language.text("Source Q", "Quelle Q"));
            if (citation) link(svg, card.target());
            text(svg, x + 16, baseline, "start", SIZE, false, handoff || citation ? accent : theme.canvasText(INK), line);
            if (citation) svg.append("</a>");
            baseline += LEADING;
        }
        if (handoff) svg.append("</a>");
        svg.append("</g>\n");
    }

    private static void link(StringBuilder svg, String target) {
        svg.append("<a xlink:href=\"#").append(target).append("\" text-decoration=\"underline\">");
    }
}

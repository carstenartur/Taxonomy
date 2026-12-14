package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

/** Recipient-facing fragments from the frozen analysis. No catalogue lookup or new matching. */
final class FragmentEvidenceSection {
    record Entry(String text, String citation, String url) {
        Entry(String text) { this(text, "", ""); }
    }
    record Group(String label, List<Entry> entries) {}
    record Fragment(String heading, List<Group> groups) {}
    private record Occurrence(ArchitectureFragmentMatch.Finding finding, SourceSpan span) {}

    private FragmentEvidenceSection() {}

    static String title(boolean german) {
        return label(bundle(german), "heading");
    }

    private static ResourceBundle bundle(boolean german) {
        return ResourceBundle.getBundle("i18n.messages_architecture_fragments", german ? Locale.GERMAN : Locale.ROOT);
    }

    static List<Fragment> project(RequirementEvidenceRegister register, boolean german) {
        if (register == null || register.architectureFragments().isEmpty() && register.organizationBlocks().isEmpty()) return List.of();
        var labels = bundle(german);
        var steps = register.getWorkflowSteps();
        var sections = new ArrayList<Fragment>();
        register.organizationBlocks().forEach(block -> sections.add(suggestion(block, labels)));
        register.architectureFragments().stream()
                .sorted(java.util.Comparator.comparing(match -> match.status() != ArchitectureFragmentMatch.Status.SUGGESTED))
                .map(match -> fragment(match, labels, german, steps, register.operationalDesign())).forEach(sections::add);
        return List.copyOf(sections);
    }

    private static Fragment suggestion(OrganizationBlockMatch block, ResourceBundle labels) {
        var groups = new ArrayList<Group>();
        add(groups, labels, "org.policy", List.of(
                new Entry(block.title() + " · " + block.blockId() + " · " + block.version()),
                new Entry(java.text.MessageFormat.format(label(labels, "org." + block.policy()), block.targetOrgId(), block.ruleOrgId()))));
        var evidence = block.evidence();
        add(groups, labels, "org.match", List.of(new Entry("[" + evidence.start() + ", " + evidence.end() + ") “"
                + evidence.exactText() + "”")));
        add(groups, labels, "catalogue", block.elements().stream().map(element -> new Entry(
                element.code() + " · " + element.title() + (element.interfaceElement() ? " · " + label(labels, "org.interface") : ""))).toList());
        add(groups, labels, "org.edges", block.relations().stream().map(edge ->
                new Entry(edge.sourceCode() + " · " + edge.type() + " → " + edge.targetCode())).toList());
        return new Fragment(label(labels, "org.heading"), List.copyOf(groups));
    }

    private static String decisionForm(RequirementEvidenceRegister.WorkflowStep step, com.taxonomy.dto.ProcurementWorkflowDesign design,
                                       ResourceBundle labels) {
        if (design == null || !"documentedAward".equals(step.role()) || step.modelState() != com.taxonomy.dto.RequirementDuty.State.DESIGN_SUPPORTED)
            return "";
        return " · " + label(labels, "operation." + design.proposal().decision().steps().getFirst().output());
    }

    private static Fragment fragment(ArchitectureFragmentMatch match, ResourceBundle labels, boolean german,
                                     List<RequirementEvidenceRegister.WorkflowStep> steps, com.taxonomy.dto.ProcurementWorkflowDesign design) {
        var groups = new ArrayList<Group>();
        var use = match.localImplementation();
        if (use != null) {
            add(groups, labels, "localHeading", List.of(
                    new Entry(java.text.MessageFormat.format(label(labels, "localUse"),
                            use.elementTitle(), use.elementId(), use.targetOrgTitle(), use.ruleOrgTitle())),
                    new Entry(use.targetOrgId() + " · " + use.ruleOrgId() + " · " + use.elementType()
                            + " · " + use.repositoryId() + " · SHA-256 " + use.modelSha256())));
        }
        // One occurrence can support several roles. Retain its exact position and every role once.
        var occurrences = new LinkedHashMap<Occurrence, List<String>>();
        for (var role : match.roles()) {
            if (role.reviewRole() == null && (role.required() || role.evidence() != null)) {
                occurrences.computeIfAbsent(new Occurrence(role.finding(), role.evidence()), unused -> new ArrayList<>())
                        .add(label(labels, "role." + role.id()));
            }
        }
        var project = new ArrayList<Entry>();
        occurrences.forEach((occurrence, roles) -> {
            String line = String.join(", ", roles) + " · " + label(labels, occurrence.finding().name());
            var span = occurrence.span();
            if (span != null)
                line += " [" + span.start() + ", " + span.end() + ") “" + span.exactText() + "”";
            project.add(new Entry(line));
        });
        add(groups, labels, "projectEvidence", project);
        add(groups, labels, "projectSteps", steps.stream().filter(step -> step.fragment().equals(match.id()))
                .map(step -> new Entry(label(labels, "role." + step.role()) + " · "
                        + label(labels, "design." + step.modelState()) + (step.operationalReviewId() == null ? "" : " · " + label(labels, "operationalReview") + decisionForm(step, design, labels)) + " · “" + step.source().exactText() + "”")).toList());
        add(groups, labels, "referenceKnowledge", match.references().stream().map(ref -> new Entry(
                label(labels, "role." + ref.role()) + " · " + (german ? ref.statementDe() : ref.statementEn()),
                java.util.stream.Stream.of(ref.title(), ref.edition(), ref.locator()).filter(s -> !s.isBlank())
                        .collect(Collectors.joining(" · ")), ref.url())).toList());
        add(groups, labels, "catalogue", match.candidates().stream().map(node -> new Entry(
                label(labels, "role." + node.role()) + " · " + node.code() + (node.catalogueState() == null
                ? "" : " · " + label(labels, "catalogueState." + node.catalogueState())))).toList());
        add(groups, labels, "recordedRelationships", match.recordedRelationships().stream().map(edge ->
                new Entry(edge.sourceCode() + " · " + edge.relationType() + (edge.bidirectional() ? " ↔ " : " → ") + edge.targetCode())).toList());
        add(groups, labels, "checks", match.checks().stream().map(text -> new Entry(german ? text.de() : text.en())).toList());
        add(groups, labels, "questions", match.questions().stream().map(text -> new Entry(german ? text.de() : text.en())).toList());
        return new Fragment(label(labels, match.id()) + " · " + label(labels, match.status().name())
                + " (" + match.version() + ")", List.copyOf(groups));
    }

    private static void add(List<Group> groups, ResourceBundle labels, String key, List<Entry> entries) {
        if (!entries.isEmpty()) groups.add(new Group(label(labels, key), entries));
    }

    private static String label(ResourceBundle labels, String key) {
        String full = "analysis.preview.fragments." + key;
        return labels.containsKey(full) ? labels.getString(full) : key.substring(key.lastIndexOf('.') + 1);
    }

    static void html(StringBuilder html, RequirementEvidenceRegister register, boolean german) {
        var fragments = project(register, german);
        if (fragments.isEmpty()) return;
        html.append("<section><h2>").append(title(german)).append("</h2>");
        for (var fragment : fragments) {
            html.append("<section class=\"fragment-evidence\"><h3>").append(escape(fragment.heading())).append("</h3>");
            for (var group : fragment.groups()) {
                html.append("<h4>").append(escape(group.label())).append("</h4><ul>");
                for (var entry : group.entries()) {
                    html.append("<li><span style=\"white-space:pre-wrap;overflow-wrap:anywhere\">")
                            .append(escape(entry.text())).append("</span>");
                    if (!entry.citation().isEmpty())
                        html.append(" · <a href=\"").append(escape(entry.url())).append("\">")
                                .append(escape(entry.citation())).append("</a>");
                    html.append("</li>");
                }
                html.append("</ul>");
            }
            html.append("</section>");
        }
        html.append("</section>");
    }

    private static String escape(String value) { return HtmlUtils.htmlEscape(value); }

    static void word(WordDocumentWriter writer, RequirementEvidenceRegister register, boolean german) {
        var fragments = project(register, german);
        if (fragments.isEmpty()) return;
        writer.heading(title(german), 1, null);
        for (var fragment : fragments) {
            writer.heading(fragment.heading(), 2, null);
            for (var group : fragment.groups()) {
                writer.heading(group.label(), 3, null);
                for (var entry : group.entries()) {
                    var paragraph = writer.paragraph(entry.text());
                    if (!entry.citation().isEmpty()) {
                        paragraph.getCTP().getPPr().addNewKeepLines();
                        paragraph.createRun().setText(" · ");
                        var link = paragraph.createHyperlinkRun(entry.url());
                        link.setText(entry.citation());
                        link.setColor("007A78");
                        link.setUnderline(org.apache.poi.xwpf.usermodel.UnderlinePatterns.SINGLE);
                    }
                }
            }
        }
    }
}

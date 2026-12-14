package com.taxonomy.composition.analysis;

import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort.OrganizationBlocks;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.Policy;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.PolicyDecision;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.Published;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver.Node;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.CandidateCohort.RejectedRelation;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.dto.OrganizationBlockMatch.Element;
import com.taxonomy.dto.OrganizationBlockMatch.Relation;
import com.taxonomy.dto.RequirementDutyHints;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Resolve only publications already readable in the exact selected model. No repository discovery or installation. */
final class OrganizationBlockSuggestions {
    private OrganizationBlockSuggestions() { }

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{4,}");
    private static final Set<String> COMMON = Set.of("eine", "einen", "eines", "einer", "durch", "oder", "über",
            "muss", "müssen", "soll", "sollen", "kann", "können", "wird", "werden", "shall", "must", "should",
            "from", "with", "that", "this", "their", "service", "dienst", "system", "services", "anwendung");
    private static final Pattern EXCLUDED = Pattern.compile(
            "(?iu)\\b(?:ausgeschlossen|entfällt|entfallen|unzulässig|unavailable|excluded|disabled|out of scope)\\b");

    static OrganizationBlocks from(String dsl, AnalysisModelBinding binding, CatalogueDefinition definition,
                                   CatalogueDefinitionResolver catalogue) {
        if (!binding.scope().architectureFragments() || !binding.scope().includesRelations()
                || !RetainedCataloguePreview.permitsArchitectureFragments(binding)
                || !binding.briefFields().containsKey(ArchitectureBrief.TARGET_ORGANIZATION)
                || !dsl.contains("x-building-block-kind")) return OrganizationBlocks.NONE;
        // The resolver applies the nearest ancestor override, including an explicit exclusion.
        var rules = ArchitectureBuildingBlocks.policies(dsl).stream()
                .filter(p -> binding.repositoryId().equals(p.repositoryId()) && p.mode() != Policy.EXCLUDE)
                .collect(Collectors.toMap(PolicyDecision::blockId, p -> p));
        if (rules.isEmpty()) return OrganizationBlocks.NONE;
        var publications = ArchitectureBuildingBlocks.publications(dsl).stream()
                .filter(p -> rules.containsKey(p.blockId())).toList();
        if (publications.isEmpty()) return OrganizationBlocks.NONE;

        return (text, admitted, rejected) -> {
            if (admitted.isEmpty()) return List.of();
            var phrases = RequirementDutyHints.analyze(text).fragments().stream()
                    .filter(hint -> hint.negationCues().isEmpty() && hint.text().length() <= OrganizationBlockMatch.MAX_EVIDENCE
                            && !hint.text().endsWith("?") && !EXCLUDED.matcher(hint.text()).find())
                    .map(hint -> new Phrase(hint.span(), words(hint.text()))).toList();
            if (phrases.isEmpty()) return List.of();
            var index = new CatalogueIndex(catalogue.analysisNodes(binding.analysisCatalogueRevision()));
            var ranked = new ArrayList<Scored>();
            for (var publication : publications) {
                var policy = rules.get(publication.blockId());
                var suggestion = suggest(publication, policy, binding, index, definition, admitted, rejected, phrases);
                if (suggestion != null) ranked.add(suggestion);
            }
            return ranked.stream().sorted(Comparator.comparing((Scored s) -> !s.match().policy().equals(Policy.REQUIRE.name()))
                            .thenComparing(Comparator.comparingInt(Scored::score).reversed())
                            .thenComparing(s -> s.match().blockId()).thenComparing(s -> s.match().version()))
                    .limit(OrganizationBlockMatch.MAX_BLOCKS).map(Scored::match).toList();
        };
    }

    private record Phrase(SourceSpan evidence, Set<String> terms) { }
    private record Scored(OrganizationBlockMatch match, int score) { }

    private static Set<String> words(String text) {
        return WORD.matcher(text.toLowerCase(Locale.ROOT)).results().map(m -> m.group())
                .filter(word -> !COMMON.contains(word)).collect(Collectors.toCollection(HashSet::new));
    }

    private static Scored suggest(Published publication, PolicyDecision policy, AnalysisModelBinding binding,
                                  CatalogueIndex index, CatalogueDefinition definition, Set<String> admitted,
                                  Set<RejectedRelation> rejected, List<Phrase> phrases) {
        if (publication.title().length() > OrganizationBlockMatch.MAX_TITLE) return null;
        var graph = new ArchitectureDslCommands().model(publication.graphDsl());
        if (graph.getElements().size() > OrganizationBlockMatch.MAX_ELEMENTS
                || graph.getRelations().size() > OrganizationBlockMatch.MAX_RELATIONS) return null;

        var titles = words(publication.title());
        var mapped = new HashMap<String, Node>();
        var codes = new HashSet<String>();
        var elements = new ArrayList<Element>();
        for (var member : graph.getElements()) {
            var node = index.resolve(member.getId(), member.getExtensions().get(CatalogueReference.UUID_PROPERTY));
            // Never project a truncated graph or a UUID that conflicts with a native code.
            if (node == null || !admitted.contains(node.code()) || !codes.add(node.code())
                    || !node.root().equals(definition.rootFor(member.getType())) || !binding.rootCodes().contains(node.root())
                    || !binding.scope().selects(node.root()) || member.getTitle().length() > OrganizationBlockMatch.MAX_TITLE)
                return null;
            mapped.put(member.getId(), node);
            elements.add(new Element(node.code(), member.getType(), member.getTitle(),
                    publication.interfaceElementIds().contains(member.getId())));
            titles.addAll(words(member.getTitle()));
        }

        var edges = new ArrayList<Relation>();
        for (var edge : graph.getRelations()) {
            var source = mapped.get(edge.getSourceId());
            var target = mapped.get(edge.getTargetId());
            var type = edge.getRelationType();
            if (binding.excludedRelationTypes().contains(type) || !definition.allows(source.root(), type, target.root()))
                return null;
            var relation = new Relation(source.code(), type, target.code());
            if (relation.rejectedBy(rejected)) return null;
            edges.add(relation);
        }

        // Require independent wording in one positive passage, including a title term.
        var terms = words(publication.description());
        terms.addAll(titles);
        int score = 1;
        SourceSpan evidence = null;
        for (var phrase : phrases) {
            if (phrase.terms().stream().noneMatch(titles::contains)) continue;
            int common = (int) phrase.terms().stream().filter(terms::contains).count();
            if (common > score) {
                score = common;
                evidence = phrase.evidence();
            }
        }
        if (evidence == null) return null;
        return new Scored(new OrganizationBlockMatch(publication.blockId(), publication.version(), publication.title(),
                publication.digest(), binding.repositoryId(), binding.modelSha256(), policy.targetOrganizationId(),
                policy.ruleOrganizationId(), policy.mode().name(), evidence, elements, edges), score);
    }

    /** Local or imported element identifiers may differ from catalogue codes. A unique source UUID is mandatory. */
    private static final class CatalogueIndex {
        private final Map<String, Node> byUuid = new HashMap<>();
        private final Set<String> codes = new HashSet<>();

        CatalogueIndex(List<Node> nodes) {
            for (Node node : nodes) {
                codes.add(node.code());
                var reference = CatalogueReference.from(node.uuid(), null, null);
                if (reference == null) continue;
                String uuid = reference.uuid();
                byUuid.put(uuid, byUuid.containsKey(uuid) ? null : node);
            }
        }

        Node resolve(String id, String uuid) {
            var reference = CatalogueReference.from(uuid, null, null);
            if (reference == null) return null;
            var node = byUuid.get(reference.uuid());
            return node != null && (!codes.contains(id) || id.equals(node.code())) ? node : null;
        }
    }
}

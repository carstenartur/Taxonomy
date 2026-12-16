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
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.CandidateCohort.RejectedRelation;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.dto.OrganizationBlockMatch.Element;
import com.taxonomy.dto.OrganizationBlockMatch.Relation;
import com.taxonomy.dto.OrganizationBlockMatch.Member;
import com.taxonomy.dto.OrganizationBlockMatch.InstancePlan;
import com.taxonomy.dto.OrganizationBlockMatch.InstanceRelation;
import com.taxonomy.dto.RequirementDutyHints;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Resolve only publications already readable in the exact selected model. No repository discovery or installation. */
public final class OrganizationBlockSuggestions {
    private OrganizationBlockSuggestions() { }

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{4,}");
    private static final Set<String> COMMON = Set.of("eine", "einen", "eines", "einer", "durch", "oder", "über",
            "muss", "müssen", "soll", "sollen", "kann", "können", "wird", "werden", "shall", "must", "should",
            "from", "with", "that", "this", "their", "service", "dienst", "system", "services", "anwendung");
    private static final Pattern EXCLUDED = Pattern.compile(
            "(?iu)\\b(?:ausgeschlossen|entfällt|entfallen|unzulässig|unavailable|excluded|disabled|out of scope)\\b");

    public static OrganizationBlocks from(String dsl, AnalysisModelBinding binding, CatalogueDefinition definition,
                                   CatalogueDefinitionResolver catalogue) {
        return from(dsl, binding, definition, catalogue, null);
    }

    /** Revalidation of a retained selection must not rerank it against other suggestions. */
    public static boolean retains(String dsl, AnalysisModelBinding binding, CatalogueDefinition definition,
                                  CatalogueDefinitionResolver catalogue, String text, OrganizationBlockMatch expected) {
        var codes = expected.elements().stream().map(Element::code).collect(Collectors.toSet());
        return from(dsl, binding, definition, catalogue, expected.digest()).match(text, codes, Set.of()).contains(expected);
    }

    private static OrganizationBlocks from(String dsl, AnalysisModelBinding binding, CatalogueDefinition definition,
                                            CatalogueDefinitionResolver catalogue, String selectedDigest) {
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
                .filter(p -> rules.containsKey(p.blockId()) && (selectedDigest == null || selectedDigest.equals(p.digest()))).toList();
        if (publications.isEmpty()) return OrganizationBlocks.NONE;
        var sourceModel = new ArchitectureDslCommands().model(dsl);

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
                var suggestion = suggest(publication, policy, binding, index, definition, admitted, rejected, phrases, sourceModel);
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
                                  Set<RejectedRelation> rejected, List<Phrase> phrases, CanonicalArchitectureModel sourceModel) {
        if (publication.title().length() > OrganizationBlockMatch.MAX_TITLE) return null;
        var graph = new ArchitectureDslCommands().model(publication.graphDsl());
        if (graph.getElements().size() > OrganizationBlockMatch.MAX_ELEMENTS
                || graph.getRelations().size() > OrganizationBlockMatch.MAX_RELATIONS) return null;

        var titles = words(publication.title());
        var mapped = new HashMap<String, Node>();
        var elements = new LinkedHashMap<String, Element>();
        var members = new ArrayList<Member>();
        for (var member : graph.getElements()) {
            var node = index.resolve(member.getId(), member.getExtensions().get(CatalogueReference.UUID_PROPERTY));
            // Never project a truncated graph or a UUID that conflicts with a native code.
            if (node == null || !admitted.contains(node.code())
                    || !node.root().equals(definition.rootFor(member.getType())) || !binding.rootCodes().contains(node.root())
                    || !binding.scope().selects(node.root()) || member.getTitle().length() > OrganizationBlockMatch.MAX_TITLE)
                return null;
            mapped.put(member.getId(), node);
            boolean exposed = publication.interfaceElementIds().contains(member.getId());
            members.add(new Member(member.getId(), node.code(), node.uuid(), member.getType(), member.getTitle(), exposed));
            elements.merge(node.code(), new Element(node.code(), member.getType(), member.getTitle(), exposed),
                    (prior, next) -> new Element(node.code(), member.getType(),
                            node.nameEn() == null || node.nameEn().isBlank() || node.nameEn().length() > OrganizationBlockMatch.MAX_TITLE
                                    ? node.code() : node.nameEn(), prior.interfaceElement() || next.interfaceElement()));
            titles.addAll(words(member.getTitle()));
        }

        var edges = new ArrayList<Relation>();
        var instanceEdges = new ArrayList<InstanceRelation>();
        var multiplicity = members.stream().collect(Collectors.groupingBy(Member::code, Collectors.counting()));
        for (var edge : graph.getRelations()) {
            var source = mapped.get(edge.getSourceId());
            var target = mapped.get(edge.getTargetId());
            var type = edge.getRelationType();
            if (binding.excludedRelationTypes().contains(type) || !definition.allows(source.root(), type, target.root()))
                return null;
            instanceEdges.add(new InstanceRelation(edge.getSourceId(), type, edge.getTargetId(), "proposed"));
            // Catalogue relevance has no authority to choose one of several members with the same capability.
            if (multiplicity.get(source.code()) == 1 && multiplicity.get(target.code()) == 1) {
                var relation = new Relation(source.code(), type, target.code());
                if (relation.rejectedBy(rejected)) return null;
                edges.add(relation);
            }
        }

        var sourceMembers = sourceModel.getElements().stream().collect(Collectors.groupingBy(e -> e.getId()));
        var sourceEdges = sourceModel.getRelations().stream().collect(Collectors.groupingBy(e ->
                e.getSourceId() + " " + e.getRelationType() + " " + e.getTargetId()));
        for (var rows : sourceEdges.values()) {
            var edge = rows.getFirst();
            if (!mapped.containsKey(edge.getSourceId()) || !mapped.containsKey(edge.getTargetId())) continue;
            if (rows.size() != 1) return null;
            if (!"rejected".equals(edge.getStatus())) continue;
            // Only a decision on the very same original members may constrain their installed counterparts.
            for (String id : List.of(edge.getSourceId(), edge.getTargetId())) {
                var declared = sourceMembers.get(id);
                if (declared == null || declared.size() != 1) return null;
                var member = members.stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
                var actual = declared.getFirst();
                if (!member.type().equals(actual.getType()) || !member.catalogueUuid().equals(
                        com.taxonomy.dto.CatalogueSourceUuids.normalize(actual.getExtensions().get(CatalogueReference.UUID_PROPERTY)))) return null;
            }
            var constraint = new InstanceRelation(edge.getSourceId(), edge.getRelationType(), edge.getTargetId(), "rejected");
            if (instanceEdges.stream().anyMatch(e -> e.key().equals(constraint.key()))
                    || binding.excludedRelationTypes().contains(constraint.type())
                    || !definition.allows(mapped.get(edge.getSourceId()).root(), constraint.type(), mapped.get(edge.getTargetId()).root())) return null;
            instanceEdges.add(constraint);
        }
        if (instanceEdges.size() > OrganizationBlockMatch.MAX_RELATIONS) return null;
        // Legacy uncommitted sources can remain catalogue advice, but may never lose repeated component identities.
        if (binding.commit() == null && members.size() != elements.size()) return null;
        var plan = binding.commit() == null ? null : new InstancePlan(binding.workspaceScopeKey(), binding.branch(),
                binding.commit(), binding.semanticRevision(), members,
                instanceEdges.stream().sorted(Comparator.comparing(InstanceRelation::key)).toList());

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
                policy.ruleOrganizationId(), policy.mode().name(), evidence, List.copyOf(elements.values()), edges, plan), score);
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

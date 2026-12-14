package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.dto.RequirementRelationshipView;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/** An explicit reuse selection replaces capability placeholders, without guessing their concrete dependencies. */
final class SnapshotInstanceComposition {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private SnapshotInstanceComposition() { }

    record Resolved(AnalysisSnapshotAdoptionService.CompositionSelection selection, OrganizationBlockMatch match,
                    ArchitectureBuildingBlocks.Published publication) { }
    record Projection(List<SnapshotElement> elements, List<RelationKey> relations,
                      List<RequirementRelationshipView> evidenceRelations, List<SnapshotComposition> compositions,
                      Map<String, String> provenance, List<AnalysisSnapshotAdoptionService.UnresolvedDependency> unresolved) { }

    static List<String> identity(List<AnalysisSnapshotAdoptionService.CompositionSelection> selections) {
        if (selections.isEmpty()) return List.of();
        var fields = new ArrayList<String>();
        fields.add("snapshot-instance-compositions-v1");
        for (var selection : selections) {
            fields.add(selection.instanceId()); fields.add(selection.digest());
            fields.add(Integer.toString(selection.interfaceBindings().size()));
            new TreeMap<>(selection.interfaceBindings()).forEach((key, value) -> { fields.add(key); fields.add(value); });
        }
        return List.copyOf(fields);
    }

    static Projection project(String baseline, ArchitectureDslCommands commands, List<SnapshotElement> catalogueElements,
                              List<RequirementRelationshipView> catalogueRelations, List<Resolved> selections) {
        var elements = new TreeMap<String, SnapshotElement>();
        var relations = new TreeMap<String, RelationKey>();
        var statuses = new HashMap<String, String>();
        var composed = new ArrayList<SnapshotComposition>();
        var targets = new TreeMap<String, SortedSet<String>>();
        var pins = new ArrayList<Map<String, Object>>();
        String next = baseline;
        for (var resolved : selections) {
            var selection = resolved.selection();
            var match = resolved.match();
            var plan = match.instancePlan();
            var pin = new ArchitectureBuildingBlocks.SourcePin(match.repositoryId(), plan.branch(), plan.commit(),
                    match.blockId(), match.version(), match.digest());
            var prior = ArchitectureBuildingBlocks.installations(next).stream()
                    .filter(instance -> instance.instanceId().equals(selection.instanceId()))
                    .map(ArchitectureBuildingBlocks.Installation::source).findFirst().orElse(null);
            var install = new AdoptBuildingBlock(selection.instanceId(), pin, resolved.publication(), selection.interfaceBindings(), prior);
            // Reuse the installer's identity algorithm, interface contracts and target-policy checks.
            next = commands.apply(next, install).dsl();
            var installed = ArchitectureBuildingBlocks.installations(next).stream()
                    .filter(instance -> instance.instanceId().equals(selection.instanceId())).findFirst().orElseThrow();
            var source = commands.model(resolved.publication().graphDsl());
            for (var member : plan.members()) {
                String id = installed.elementIds().get(member.id());
                var original = source.getElements().stream().filter(e -> e.getId().equals(member.id())).findFirst().orElseThrow();
                var reference = CatalogueReference.from(member.catalogueUuid(),
                        original.getExtensions().get(CatalogueReference.TITLE_EN), original.getExtensions().get(CatalogueReference.TITLE_DE),
                        original.getExtensions().get(CatalogueReference.SOURCE), original.getExtensions().get(CatalogueReference.REFERENCE),
                        original.getExtensions().get(CatalogueReference.EDITION));
                reference = CatalogueReference.withTerm(reference, original.getExtensions().get(CatalogueReference.TERM));
                var element = new SnapshotElement(id, member.type(), member.title(),
                        Objects.toString(original.getDescription(), ""), null, reference);
                var existing = elements.putIfAbsent(id, element);
                if (existing != null && (!existing.type().equals(element.type())
                        || !existing.catalogueReference().uuid().equals(reference.uuid())))
                    throw problem("SNAPSHOT_IDENTITY_CONFLICT", "Composed members disagree about an exact bound interface");
                targets.computeIfAbsent(member.code(), ignored -> new TreeSet<>()).add(id);
            }
            var rejected = new ArrayList<RelationKey>();
            for (var edge : plan.relations()) {
                var original = new RelationKey(edge.sourceId(), edge.type(), edge.targetId());
                var relation = new RelationKey(installed.elementIds().get(edge.sourceId()), edge.type(), installed.elementIds().get(edge.targetId()));
                String priorStatus = statuses.putIfAbsent(relation.id(), edge.status());
                if (priorStatus != null && !priorStatus.equals(edge.status()))
                    throw problem("SNAPSHOT_REJECTION_CONFLICT", "Selected instances disagree about the same directed dependency");
                relations.putIfAbsent(relation.id(), relation);
                if ("rejected".equals(edge.status())) rejected.add(original);
            }
            composed.add(new SnapshotComposition(install, rejected));
            var fields = new TreeMap<String, Object>();
            fields.put("instanceId", selection.instanceId()); fields.put("blockId", match.blockId()); fields.put("version", match.version());
            fields.put("interfaceBindings", new TreeMap<>(selection.interfaceBindings()));
            fields.put("digest", match.digest()); fields.put("repositoryId", match.repositoryId()); fields.put("modelSha256", match.modelSha256());
            fields.put("workspaceScopeKey", plan.workspaceScopeKey()); fields.put("branch", plan.branch()); fields.put("commit", plan.commit());
            if (plan.semanticRevision() != null) fields.put("semanticRevision", plan.semanticRevision());
            pins.add(fields);
        }
        catalogueElements.stream().filter(element -> !targets.containsKey(element.id())).forEach(element -> {
            if (elements.putIfAbsent(element.id(), element) != null)
                throw problem("SNAPSHOT_IDENTITY_CONFLICT", "A capability placeholder collides with a composed member identity");
        });
        var evidence = new ArrayList<RequirementRelationshipView>();
        var unresolved = new ArrayList<AnalysisSnapshotAdoptionService.UnresolvedDependency>();
        for (var relation : catalogueRelations) {
            String source = relation.getSourceCode(), target = relation.getTargetCode();
            if (targets.containsKey(source) || targets.containsKey(target)) {
                unresolved.add(new AnalysisSnapshotAdoptionService.UnresolvedDependency(source, relation.getRelationType(), target,
                        candidates(targets, source), candidates(targets, target)));
            } else {
                var key = new RelationKey(source, relation.getRelationType(), target);
                relations.put(key.id(), key);
                evidence.add(relation);
            }
        }
        Map<String, String> provenance = new TreeMap<>();
        provenance.put("x-analysis-instance-plans", property(pins));
        if (!unresolved.isEmpty()) provenance.put("x-analysis-unresolved-instance-relations", property(unresolved));
        return new Projection(List.copyOf(elements.values()), List.copyOf(relations.values()), List.copyOf(evidence),
                List.copyOf(composed), Map.copyOf(provenance), List.copyOf(unresolved));
    }

    private static List<String> candidates(Map<String, SortedSet<String>> targets, String code) {
        return targets.containsKey(code) ? List.copyOf(targets.get(code)) : List.of(code);
    }

    private static String property(Object value) {
        String encoded = JSON.writeValueAsString(value);
        if (encoded.length() > 8000) throw problem("ITEM_LIMIT", "The retained instance selection exceeds the bounded adoption metadata");
        return encoded;
    }

    private static ArchitectureDslCommands.CommandProblem problem(String code, String message) {
        return new ArchitectureDslCommands.CommandProblem(code, "compositions", message, List.of());
    }
}

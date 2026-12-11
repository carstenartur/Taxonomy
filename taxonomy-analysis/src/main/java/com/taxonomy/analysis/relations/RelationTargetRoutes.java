package com.taxonomy.analysis.relations;

import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.PreparedRelationGraph.Focus;
import com.taxonomy.dto.CandidateCohort.RejectedRelation;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;

import java.util.*;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Resolves one admitted typed direction at a time. Other directions and roots keep their ordinary candidates. */
final class RelationTargetRoutes {
    record Route(String type, Direction direction, String root, List<Node> targets, boolean focused, List<String> omitted) { }

    private final List<String> rootOrder;
    private final boolean concrete;
    private final Map<String, List<Route>> routes = new LinkedHashMap<>();

    RelationTargetRoutes(List<Node> sources, List<Node> roots, RelationCompatibilityMatrix rules,
                         boolean concrete, Focus focus) {
        this(sources, roots, rules, concrete, focus, Set.of(), null);
    }

    RelationTargetRoutes(List<Node> sources, List<Node> roots, RelationCompatibilityMatrix rules,
                         boolean concrete, Focus focus, Set<RejectedRelation> rejected, Set<CatalogueDefinition.Direction> admittedDirections) {
        this(sources, roots, rules, concrete, focus, rejected, admittedDirections, false);
    }

    RelationTargetRoutes(List<Node> sources, List<Node> roots, RelationCompatibilityMatrix rules,
                         boolean concrete, Focus focus, Set<RejectedRelation> rejected,
                         Set<CatalogueDefinition.Direction> admittedDirections, boolean completePreparedRoutes) {
        this.concrete = concrete;
        rootOrder = roots.stream().map(Node::root).distinct().toList();
        var byRoot = new HashMap<String, List<Node>>();
        for (var source : sources) byRoot.computeIfAbsent(source.root(), unused -> new ArrayList<>()).add(source);
        var shared = new HashMap<String, List<Route>>();
        for (Node source : sources) {
            if (!concrete && shared.containsKey(source.root())) {
                routes.put(source.id(), shared.get(source.root()));
                continue;
            }
            var available = new ArrayList<Route>();
            for (RelationType type : RelationType.values()) {
                if (!RelationDiscoveryPolicy.automatic(type)) continue;
                for (var direction : Direction.values()) for (Node root : roots) {
                    var from = direction == Direction.OUTGOING ? source.root() : root.root();
                    var to = direction == Direction.OUTGOING ? root.root() : source.root();
                    if (!rules.isCompatible(from, to, type) || admittedDirections != null
                            && !admittedDirections.contains(new CatalogueDefinition.Direction(from, type.name(), to))) continue;
                    var route = resolve(source, root, type.name(), direction, byRoot.getOrDefault(root.root(), List.of()),
                            concrete, focus, rejected, completePreparedRoutes);
                    if (!route.targets().isEmpty()) available.add(route);
                }
            }
            var resolved = List.copyOf(available);
            routes.put(source.id(), resolved);
            if (!concrete) shared.put(source.root(), resolved);
        }
    }

    static Route resolve(Node source, Node root, String type, Direction direction, List<Node> candidates,
                         boolean concrete, Focus focus, Set<RejectedRelation> rejected) {
        return resolve(source, root, type, direction, candidates, concrete, focus, rejected, false);
    }

    static Route resolve(Node source, Node root, String type, Direction direction, List<Node> candidates,
                         boolean concrete, Focus focus, Set<RejectedRelation> rejected, boolean completePreparedRoutes) {
        if (!concrete) return new Route(type, direction, root.root(), List.of(root), false, List.of());
        var direct = candidates.stream().filter(n -> root.root().equals(n.root()) && !source.id().equals(n.id()))
                .filter(n -> rejected.isEmpty() || !rejected.contains(direction == Direction.OUTGOING
                        ? new RejectedRelation(source.id(), n.id(), type) : new RejectedRelation(n.id(), source.id(), type))).toList();
        if (focus != null && !focus.hypotheses().isEmpty()) {
            var ids = new HashSet<String>();
            for (var h : focus.hypotheses()) {
                if (!type.equals(h.relationType())) continue;
                if (direction == Direction.OUTGOING && source.id().equals(h.sourceCode())) ids.add(h.targetCode());
                if (direction == Direction.INCOMING && source.id().equals(h.targetCode())) ids.add(h.sourceCode());
            }
            var targets = direct.stream().filter(node -> ids.contains(node.id())).toList();
            // New admissions queue every admitted counterpart. Hints affect priority, not coverage.
            // Historical plans retain their explicitly reported subset and original request identities.
            if (!targets.isEmpty() && completePreparedRoutes)
                return new Route(type, direction, root.root(), direct, true, List.of());
            if (!targets.isEmpty()) return new Route(type, direction, root.root(), targets, true,
                    direct.stream().map(Node::id).filter(id -> !ids.contains(id)).toList());
        }
        return new Route(type, direction, root.root(), direct, false, List.of());
    }

    Set<CatalogueDefinition.Direction> canonicalDirections(List<Node> sources) {
        var directions = new LinkedHashSet<CatalogueDefinition.Direction>();
        for (Node source : sources) for (Route route : from(source.id())) {
            directions.add(route.direction() == Direction.OUTGOING
                    ? new CatalogueDefinition.Direction(source.root(), route.type(), route.root())
                    : new CatalogueDefinition.Direction(route.root(), route.type(), source.root()));
        }
        return Collections.unmodifiableSet(directions);
    }

    List<String> rootOrder() { return rootOrder; }
    List<Route> from(String source) { return routes.getOrDefault(source, List.of()); }
    boolean offers(String source, String type, Direction direction, String target) {
        return from(source).stream().filter(route -> route.type().equals(type) && route.direction() == direction)
                .anyMatch(route -> route.targets().stream().anyMatch(node -> node.id().equals(target)));
    }

    boolean permitsPeer(String source, String type, Direction direction, Node peer) {
        return from(source).stream().filter(route -> route.type().equals(type) && route.direction() == direction)
                .anyMatch(route -> concrete ? route.targets().contains(peer) : route.root().equals(peer.root()));
    }
    boolean available() { return routes.values().stream().anyMatch(values -> !values.isEmpty()); }
}

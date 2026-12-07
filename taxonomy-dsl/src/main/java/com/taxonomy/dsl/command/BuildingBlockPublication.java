package com.taxonomy.dsl.command;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.DocumentAst;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import java.util.*;
import static com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;

/** Freeze explicitly selected portable graph data; project evidence and organisation assignments stay at source. */
final class BuildingBlockPublication {
    private BuildingBlockPublication() {}
    private static final Set<String> ELEMENT_FIELDS = Set.of("title", "description", "taxonomy",
            "x-admbw-type", "x-admbw-catalogue-guid", "x-admbw-catalogue-reference",
            CatalogueReference.UUID_PROPERTY, CatalogueReference.TITLE_EN, CatalogueReference.TITLE_DE,
            CatalogueReference.SOURCE, CatalogueReference.REFERENCE, CatalogueReference.EDITION, CatalogueReference.TERM);
    record Graph(Map<String, BlockAst> elements, Map<String, BlockAst> relations) {}

    static String publish(ArchitectureDslCommands commands, String source, Definition definition) {
        var blocks = ArchitectureSemanticPatch.index(source);
        var selected = new ArrayList<BlockAst>();
        for (String id : definition.elementIds()) {
            var element = require(blocks, "element:" + id);
            var fields = portable(element);
            commands.requireType(element.getHeaderTokens().get(2));
            selected.add(ArchitectureDslCommands.block("element", element.getHeaderTokens(), fields, null));
        }
        for (var relation : definition.relations()) {
            var original = require(blocks, "relation:" + relation.id());
            properties(original);
            if ("rejected".equals(original.property("status")))
                throw problem("BLOCK_REJECTED_RELATION", "A rejected relationship cannot become a reusable proposal");
            if (!definition.elementIds().containsAll(List.of(relation.sourceId(), relation.targetId())))
                throw problem("BLOCK_OPEN_GRAPH", "Both endpoints of every selected relationship must belong to the block");
            var fields = new TreeMap<String, String>();
            fields.put("status", "proposed");
            if (original.property("provenance") != null) fields.put("provenance", original.property("provenance"));
            selected.add(ArchitectureDslCommands.block("relation", original.getHeaderTokens(), fields, null));
        }
        String graph = new TaxDslSerializer().serialize(new DocumentAst(null, selected));
        var publication = new Published(definition.blockId(), definition.version(), definition.title(), definition.description(), graph,
                definition.interfaceElementIds(), publicationDigest(definition.blockId(), definition.version(), definition.title(),
                definition.description(), graph, definition.interfaceElementIds()));
        String id = definitionViewId(publication.blockId(), publication.version());
        var existing = blocks.get("view:" + id);
        if (existing != null) {
            if (!read(existing).equals(publication)) throw problem("IMMUTABLE_BLOCK_VERSION", "Publish changed graph content under a new block version");
            return source;
        }
        var fields = new TreeMap<String, String>();
        fields.put(KIND, DEFINITION); fields.put(ID, publication.blockId()); fields.put(VERSION, publication.version());
        fields.put("title", publication.title()); fields.put("description", publication.description());
        fields.put(GRAPH, publication.graphDsl()); fields.put(DIGEST, publication.digest());
        fields.put(INTERFACES, lines(publication.interfaceElementIds()));
        fields.put(RELATIONS, lines(definition.relations().stream().map(ArchitectureCommand.RelationKey::id).toList()));
        String next = ArchitectureSemanticPatch.replace(source, null, view(id, definition.elementIds(), fields));
        commands.validateReconciledSource(source, next);
        return next;
    }

    static Published read(BlockAst view) {
        requireView(view, DEFINITION, definitionViewId(view.property(ID), view.property(VERSION)));
        var publication = new Published(view.property(ID), view.property(VERSION), view.property("title"), view.property("description"),
                view.property(GRAPH), lines(view.property(INTERFACES)), view.property(DIGEST));
        var graph = graph(publication.graphDsl(), publication.interfaceElementIds());
        if (view.propertyValues("include").size() != graph.elements().size()
                || !Set.copyOf(view.propertyValues("include")).equals(graph.elements().keySet())
                || !lines(view.property(RELATIONS)).equals(graph.relations().keySet()))
            throw problem("INVALID_BUILDING_BLOCK", "Published view membership differs from its frozen graph");
        return publication;
    }

    static Graph graph(String source, Set<String> interfaces) {
        text(source, MAX_GRAPH_CHARS, false);
        var elements = new TreeMap<String, BlockAst>();
        var relations = new TreeMap<String, BlockAst>();
        var blocks = ArchitectureSemanticPatch.index(source);
        if (!new TaxDslSerializer().serialize(new DocumentAst(null, List.copyOf(blocks.values()))).equals(source))
            throw problem("INVALID_BUILDING_BLOCK", "Published graph data must be complete canonical DSL");
        for (var block : blocks.values()) {
            if (!block.getChildren().isEmpty()) throw problem("INVALID_BUILDING_BLOCK", "Nested graph members are not supported");
            if ("element".equals(block.getKind())) {
                if (block.getHeaderTokens().size() != 3 || !"type".equals(block.getHeaderTokens().get(1)))
                    throw problem("INVALID_BUILDING_BLOCK", "A graph element needs one exact type");
                String id = block.getHeaderTokens().getFirst();
                identifier(id, 128); identifier(block.getHeaderTokens().get(2), 128);
                if (!properties(block).equals(portable(block))) throw problem("INVALID_BUILDING_BLOCK", "Publication contains nonportable element fields");
                elements.put(id, block);
            } else if ("relation".equals(block.getKind())) {
                if (block.getHeaderTokens().size() != 3) throw problem("INVALID_BUILDING_BLOCK", "Invalid graph relationship");
                block.getHeaderTokens().forEach(id -> identifier(id, 128));
                var fields = properties(block);
                if (!Set.of("status", "provenance").containsAll(fields.keySet()) || !"proposed".equals(fields.get("status")))
                    throw problem("INVALID_BUILDING_BLOCK", "Publication relationships are proposals, without project evidence");
                fields.values().forEach(value -> text(value, 8000, true));
                relations.put(String.join(" ", block.getHeaderTokens()), block);
            } else throw problem("INVALID_BUILDING_BLOCK", "A published graph may contain only elements and relationships");
        }
        if (elements.isEmpty() || elements.size() > MAX_ELEMENTS || relations.size() > MAX_RELATIONS)
            throw problem("BLOCK_LIMIT", "Publication graph exceeds its bounded size");
        if (!elements.keySet().containsAll(interfaces)) throw problem("BLOCK_INTERFACE_BINDINGS", "Unknown published interface");
        for (var edge : relations.values()) {
            if (!elements.containsKey(edge.getHeaderTokens().get(0)) || !elements.containsKey(edge.getHeaderTokens().get(2)))
                throw problem("BLOCK_OPEN_GRAPH", "A published relationship has an endpoint outside the graph");
        }
        return new Graph(Map.copyOf(elements), Map.copyOf(relations));
    }

    private static Map<String, String> portable(BlockAst element) {
        var fields = properties(element);
        fields.keySet().retainAll(ELEMENT_FIELDS);
        text(fields.get("title"), 8000, false);
        fields.forEach((key, value) -> text(value, CatalogueReference.TERM.equals(key) ? 128 * 1024 : 8000, true));
        return fields;
    }
    private static BlockAst require(Map<String, BlockAst> blocks, String key) {
        var block = blocks.get(key);
        if (block == null) throw problem("BLOCK_MEMBER_NOT_FOUND", "The selected graph member is not present: " + key);
        return block;
    }
}

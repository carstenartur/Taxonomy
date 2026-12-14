package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.dsl.model.CatalogueDefinition;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Project-authored retrieval hints. Publication digests and node identities bind them to a frozen source. */
public final class CatalogueSearchVocabulary {
    public record Fields(List<String> aliases, List<String> usage, String distinction) {
        public Fields {
            aliases = List.copyOf(aliases);
            usage = List.copyOf(usage);
            Objects.requireNonNull(distinction);
        }
    }

    /** The figure identifies its functions by name. The compound locator retains both figure and box label. */
    public record Reference(String kind, String edition, String sourceUrl, String parentId, String parentLabel,
                            String id, String label, String targetCode, List<String> english, List<String> german) {
        public Reference {
            english = List.copyOf(english);
            german = List.copyOf(german);
        }
    }

    public record Entry(String source, Fields english, Fields german, List<Reference> references) {
        public Entry { references = List.copyOf(references); }
    }

    private record Row(String code, String uuid, String title, Fields english, Fields german) {}
    private record Child(String label, List<String> english, List<String> german) {}
    private record Branch(String kind, String edition, String sourceUrl, String parentId, String parentLabel,
                          String targetCode, List<Child> children) {}
    private record File(String source, Set<String> workbookSha256, List<Row> entries, List<Branch> branches) {}
    private record Target(String uuid, String title, Entry entry) {}
    private record Pack(Set<String> digests, Map<String, Target> targets) {}

    private static final Pack PACK = load();
    private CatalogueSearchVocabulary() {}

    public static Optional<Entry> lookup(RootCatalogueSnapshot snapshot, RootCatalogueSnapshot.Node node) {
        return lookup(snapshot, node.code(), node.uuid(), node.nameEn(), node.taxonomyRoot());
    }

    public static Optional<Entry> lookup(RootCatalogueSnapshot snapshot, com.taxonomy.dto.TaxonomyNodeDto row) {
        return lookup(snapshot, row.getCode(), row.getUuid(), row.getNameEn(), row.getTaxonomyRoot());
    }

    private static Optional<Entry> lookup(RootCatalogueSnapshot snapshot, String code, String uuid, String title, String root) {
        if (snapshot == null || code == null) return Optional.empty();
        return combined(base(snapshot, code, uuid, title, root), CatalogueSearchContext.lookup(snapshot, code, uuid, title, root));
    }

    static Optional<Entry> combined(Optional<Entry> base, CatalogueSearchContext.Row context) {
        if (context == null) return base;
        var source = CatalogueSearchContext.source();
        return Optional.of(base.map(original -> new Entry(original.source() + " / " + source,
                combined(original.english(), context.english()), combined(original.german(), context.german()),
                original.references())).orElseGet(() -> new Entry(source, context.english(), context.german(), List.of())));
    }

    private static Fields combined(Fields base, Fields context) {
        return new Fields(java.util.stream.Stream.concat(base.aliases().stream(), context.aliases().stream()).distinct().toList(),
                java.util.stream.Stream.concat(base.usage().stream(), context.usage().stream()).distinct().toList(), context.distinction());
    }

    static Optional<Entry> base(RootCatalogueSnapshot snapshot, String code, String uuid, String title, String root) {
        var target = PACK.targets().get(code);
        if (target == null || !target.uuid().equals(uuid) || !target.title().equals(title)
                || !pinned(snapshot, code, root, PACK.digests())) return Optional.empty();
        return Optional.of(target.entry());
    }

    static boolean pinned(RootCatalogueSnapshot snapshot, String code, String root, Set<String> digests) {
        if (!snapshot.rootCode().equals(root) || !code.startsWith(snapshot.rootCode() + "-")) return false;
        var publication = snapshot.catalogueProvenance().workbook();
        return publication.use() == Use.APPLIED && digests.contains(publication.sha256())
                && (snapshot.catalogueDefinition() == null
                    || CatalogueDefinition.standard().spec().equals(snapshot.catalogueDefinition()));
    }

    private static Pack load() {
        try (InputStream stream = Objects.requireNonNull(CatalogueSearchVocabulary.class
                .getResourceAsStream("/data/catalogue-search-vocabulary-v3.json"))) {
            var file = new ObjectMapper().readValue(stream, File.class);
            var references = new HashMap<String, List<Reference>>();
            for (var branch : file.branches()) {
                var siblings = references.computeIfAbsent(branch.targetCode(), ignored -> new ArrayList<>());
                for (var child : branch.children()) {
                    String locator = branch.parentId() + " / " + child.label();
                    siblings.add(new Reference(branch.kind(), branch.edition(), branch.sourceUrl(), branch.parentId(),
                            branch.parentLabel(), locator, child.label(), branch.targetCode(), child.english(), child.german()));
                }
            }
            var targets = new HashMap<String, Target>();
            for (var row : file.entries()) {
                var entry = new Entry(file.source(), row.english(), row.german(), references.getOrDefault(row.code(), List.of()));
                if (targets.putIfAbsent(row.code(), new Target(row.uuid(), row.title(), entry)) != null)
                    throw new IllegalStateException("Duplicate catalogue search target " + row.code());
            }
            if (!targets.keySet().containsAll(references.keySet()))
                throw new IllegalStateException("Reference branch lacks a catalogue search target");
            return new Pack(Set.copyOf(file.workbookSha256()), Map.copyOf(targets));
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }
}

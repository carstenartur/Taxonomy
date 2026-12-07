package com.taxonomy.extension.api.integration;

import com.taxonomy.extension.api.integration.IntegrationContracts.ExchangeFile;
import com.taxonomy.extension.api.plugin.ExtensionKey;
import com.taxonomy.shared.extension.ExtensionKind;

import java.util.List;
import java.util.Map;

/** Optional native delivery from the host's checked FFFmLV checkpoint, using a supplied QEA copy basis. */
public interface AdmbwQeaExport extends IntegrationConnectorExtension {
    ExtensionKey KEY = new ExtensionKey(ExtensionKind.INTEGRATION_CONNECTOR, "sparx-qea@2");
    String MEDIA_TYPE = "application/vnd.sparx.qea";
    int MAX_BASIS_BYTES = 32 * 1024 * 1024;

    ExchangeFile exportAdmbw(Delivery delivery, String rootPackageGuid, byte[] basis);

    /** Preflight checks the same native serialization constraints without publishing or returning a file. */
    default boolean supportsDeliveryPreflight() { return false; }
    default void preflightAdmbw(Delivery delivery, String rootPackageGuid, byte[] basis) {
        throw new UnsupportedOperationException("Native delivery preflight is unavailable");
    }

    /** Older plugins still support export without exposing a native reference inventory. */
    default boolean supportsBasisInspection() { return false; }
    default Basis inspectAdmbwBasis(byte[] basis) {
        throw new UnsupportedOperationException("Native basis inspection is unavailable");
    }

    record Basis(String sha256, String projectGuid, List<Root> roots, List<Reference> references,
                 List<ServiceSpecification> serviceSpecifications) {
        public Basis {
            roots = List.copyOf(roots);
            references = List.copyOf(references);
            serviceSpecifications = serviceSpecifications == null ? List.of() : List.copyOf(serviceSpecifications);
        }
        public Basis(String sha256, String projectGuid, List<Root> roots, List<Reference> references) {
            this(sha256, projectGuid, roots, references, List.of());
        }
    }

    record Root(String guid, String name) { }

    record Reference(String guid, String stereotype, String name, String notes, List<String> packagePath,
                     String rootGuid, String ownerGuid) {
        public Reference { packagePath = List.copyOf(packagePath); }
    }

    /** An inspected object can support a type decision without establishing a native identity binding. */
    record ServiceSpecification(String guid, String name, List<String> packagePath, String rootGuid, String source) {
        public ServiceSpecification { packagePath = List.copyOf(packagePath); }
    }

    /** Older plugins must not silently discard a host's delivery-scope disclosure. */
    default boolean supportsCoverageNotes() { return false; }

    /** Set when the writer preserves reviewed BWRequirement tagged values. */
    default boolean supportsAssessedRequirementTags() { return false; }

    default boolean supportsCatalogueOrigins() { return false; }
    default boolean supportsGlossary() { return false; }

    record Delivery(String projectCode, String commit, List<View> views, String coverageNotes) {
        public Delivery { views = List.copyOf(views); }
        public Delivery(String projectCode, String commit, List<View> views) {
            this(projectCode, commit, views, null);
        }
    }

    record View(String viewpoint, String name, List<String> packagePath, List<Element> elements, List<Connector> connectors) {
        public View {
            packagePath = List.copyOf(packagePath);
            elements = List.copyOf(elements);
            connectors = List.copyOf(connectors);
        }

        /** Printable, element-keyed evidence for native diagram Notes, including reused unmodified EA objects. */
        public String catalogueNotes() {
            var notes = new StringBuilder();
            for (var element : elements) {
                if (element.catalogueOrigin() == null && element.catalogueBinding() == null) continue;
                notes.append("\n").append(element.ref()).append(" · ").append(element.name());
                if (element.catalogueGuid() != null) notes.append(" · ").append(element.catalogueGuid());
                if (element.catalogueBinding() != null) notes.append("\nEA catalogue binding: ").append(element.catalogueBinding());
                var origin = element.catalogueOrigin();
                if (origin == null) continue;
                if (origin.source() != null) notes.append("\nOriginal catalogue source: ").append(origin.source());
                if (origin.reference() != null) notes.append("\nOriginal catalogue reference: ").append(origin.reference());
                if (origin.edition() != null) notes.append("\nCatalogue edition or revision: ").append(origin.edition());
            }
            return notes.isEmpty() ? "" : "\nCatalogue sources · " + name + "\n" + notes;
        }

        /** Printable glossary for already-bound EA objects that the exporter must preserve. */
        public String glossaryNotes() {
            var notes = new StringBuilder();
            for (var element : elements) {
                var term = element.glossaryProperties();
                if (term.isEmpty()) continue;
                notes.append("\n").append(element.ref()).append(" · ").append(element.name());
                for (String lang : List.of("En", "De")) {
                    String name = term.get("taxonomy.catalogueName" + lang);
                    String description = term.get("taxonomy.catalogueDescription" + lang);
                    String aliases = term.get("taxonomy.catalogueAliases" + lang);
                    if (name != null) notes.append("\n").append(lang).append(" · ").append(name);
                    if (description != null) notes.append("\n").append(description);
                    if (aliases != null) notes.append("\n").append(lang.equals("De") ? "Suchbegriffe: " : "Search terms: ").append(aliases);
                }
            }
            return notes.isEmpty() ? "" : "\nGlossary / Glossar · " + name + "\n" + notes;
        }
    }

    record CatalogueOrigin(String source, String reference, String edition) { }

    record Element(String ref, String stereotype, String name, String notes, String catalogueGuid,
                   Integer requirementVersion, String requirementContentHash, Map<String, String> assessedTags,
                   String catalogueBinding, CatalogueOrigin catalogueOrigin, Map<String, String> glossaryProperties) {
        public Element(String ref, String stereotype, String name, String notes, String catalogueGuid,
                       Integer requirementVersion, String requirementContentHash, Map<String, String> assessedTags,
                       String catalogueBinding, CatalogueOrigin catalogueOrigin) {
            this(ref, stereotype, name, notes, catalogueGuid, requirementVersion, requirementContentHash, assessedTags,
                    catalogueBinding, catalogueOrigin, Map.of());
        }
        public Element(String ref, String stereotype, String name, String notes, String catalogueGuid,
                       Integer requirementVersion, String requirementContentHash, Map<String, String> assessedTags) {
            this(ref, stereotype, name, notes, catalogueGuid, requirementVersion, requirementContentHash, assessedTags, null, null);
        }
        public Element {
            assessedTags = assessedTags == null ? Map.of() : Map.copyOf(assessedTags);
            glossaryProperties = glossaryProperties == null ? Map.of() : Map.copyOf(glossaryProperties);
            if (!java.util.Set.of("taxonomy.catalogueNameEn", "taxonomy.catalogueNameDe",
                    "taxonomy.catalogueDescriptionEn", "taxonomy.catalogueDescriptionDe",
                    "taxonomy.catalogueAliasesEn", "taxonomy.catalogueAliasesDe").containsAll(glossaryProperties.keySet()))
                throw new IllegalArgumentException("Unknown glossary field");
        }
        public Element(String ref, String stereotype, String name, String notes, String catalogueGuid,
                       Integer requirementVersion, String requirementContentHash) {
            this(ref, stereotype, name, notes, catalogueGuid, requirementVersion, requirementContentHash, Map.of());
        }
    }

    record Connector(String stereotype, String client, String supplier) { }
}

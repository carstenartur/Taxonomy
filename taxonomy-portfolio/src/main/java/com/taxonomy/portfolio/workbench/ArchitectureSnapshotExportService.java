package com.taxonomy.portfolio.workbench;

import com.taxonomy.export.FunctionalExchange;
import com.taxonomy.archimate.exchange.ArchiMateExchangeProfile;
import com.taxonomy.archimate.ArchiMateModel;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.export.VisioHandoffProfile;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.architecture.export.CanonicalDiagramExportService;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Authorizes an immutable architecture snapshot and exports its persisted
 * canonical graph without running analysis or applying current preferences.
 */
@Service
public class ArchitectureSnapshotExportService {

    private static final String FINGERPRINT_VERSION =
            "taxonomy-canonical-graph-v1";

    private final ArchitectureWorkbenchService workbenchService;
    private final CanonicalDiagramExportService diagramExportService;
    private final VisioExportContextService visioExportContextService;

    public ArchitectureSnapshotExportService(
            ArchitectureWorkbenchService workbenchService,
            CanonicalDiagramExportService diagramExportService) {
        this(workbenchService, diagramExportService,
                new VisioExportContextService(null, "unknown", "", Clock.systemUTC()));
    }

    @Autowired
    public ArchitectureSnapshotExportService(ArchitectureWorkbenchService workbenchService,
            CanonicalDiagramExportService diagramExportService, VisioExportContextService visioExportContextService) {
        this.visioExportContextService = Objects.requireNonNull(visioExportContextService);
        this.workbenchService = workbenchService;
        this.diagramExportService = diagramExportService;
    }

    @Transactional(readOnly = true)
    public Artifact exportArchiMate(
            Long projectId,
            String snapshotId,
            String username,
            WorkspaceContext context) {
        return export(
                projectId,
                snapshotId,
                username,
                context,
                Format.ARCHIMATE_XML);
    }

    @Transactional(readOnly = true)
    public Artifact exportArchiMateBundle(Long projectId, String snapshotId, String username, WorkspaceContext context) {
        return export(projectId, snapshotId, username, context, Format.ARCHIMATE_BUNDLE);
    }

    @Transactional(readOnly = true)
    public Artifact exportArchiMate(Long projectId, String snapshotId, String username, WorkspaceContext context,
                                    java.util.Locale language) {
        return export(projectId, snapshotId, username, context, Format.ARCHIMATE_XML, language);
    }

    @Transactional(readOnly = true)
    public Artifact exportArchiMateBundle(Long projectId, String snapshotId, String username, WorkspaceContext context,
                                          java.util.Locale language) {
        return export(projectId, snapshotId, username, context, Format.ARCHIMATE_BUNDLE, language);
    }

    @Transactional(readOnly = true)
    public Artifact exportVisio(
            Long projectId,
            String snapshotId,
            String username,
            WorkspaceContext context) {
        return export(projectId, snapshotId, username, context, Format.VISIO_VSDX);
    }

    @Transactional(readOnly = true)
    public Artifact exportVisio(Long projectId, String snapshotId, String username, WorkspaceContext context,
                                java.util.Locale language) {
        return export(projectId, snapshotId, username, context, Format.VISIO_VSDX, language);
    }

    @Transactional(readOnly = true)
    public Artifact exportVisioBundle(Long projectId, String snapshotId, String username, WorkspaceContext context) {
        return export(projectId, snapshotId, username, context, Format.VISIO_BUNDLE);
    }

    @Transactional(readOnly = true)
    public Artifact exportVisioBundle(Long projectId, String snapshotId, String username, WorkspaceContext context,
                                      java.util.Locale language) {
        return export(projectId, snapshotId, username, context, Format.VISIO_BUNDLE, language);
    }

    private Artifact export(
            Long projectId,
            String snapshotId,
            String username,
            WorkspaceContext context,
            Format format) {
        return export(projectId, snapshotId, username, context, format, null);
    }

    private Artifact export(Long projectId, String snapshotId, String username, WorkspaceContext context,
                            Format format, java.util.Locale language) {
        if (projectId == null) {
            throw PortfolioException.validation("projectId is required");
        }
        String requestedSnapshotId = requireSnapshotId(snapshotId);
        Projection projection = workbenchService.load(
                projectId,
                requestedSnapshotId,
                username,
                context);
        verifyExactCoordinates(projectId, requestedSnapshotId, projection);

        DiagramModel canonicalDiagram = freeze(projection, ArchitectureWorkbenchService.diagramLocale(projection, language));
        String graphFingerprint = fingerprint(canonicalDiagram);
        byte[] content = serialize(canonicalDiagram, format, projection, graphFingerprint, username, language);
        if (content == null || content.length == 0) {
            throw PortfolioException.conflict(
                    "The canonical diagram exporter returned no content");
        }
        return new Artifact(
                format,
                projection.exportLabel().fileName(fileName(projection, format)),
                format.mediaType(),
                format.profile(),
                projection.projectId(),
                projection.requirementId(),
                projection.snapshotId(),
                projection.snapshotStatus(),
                projection.workspaceId(),
                projection.branchName(),
                projection.commitSha(),
                projection.provider(),
                projection.modelName(),
                graphFingerprint,
                sha256(content),
                content);
    }

    private byte[] serialize(DiagramModel canonicalDiagram, Format format, Projection projection, String graphFingerprint,
                             String username, java.util.Locale language) {
        try {
            return switch (format) {
                case ARCHIMATE_XML ->
                        diagramExportService.exportAsArchiMate(canonicalDiagram, ArchiMateSnapshotMetadata.from(projection, canonicalDiagram, graphFingerprint, language));
                case ARCHIMATE_BUNDLE -> bundle(diagramExportService.prepareArchiMate(canonicalDiagram,
                        ArchiMateSnapshotMetadata.from(projection, canonicalDiagram, graphFingerprint, language)),
                        companion(projection, language, FunctionalExchange.Target.ARCHIMATE));
                case VISIO_VSDX ->
                        diagramExportService.exportAsVisio(canonicalDiagram, VisioSnapshotMetadata.from(projection, canonicalDiagram, graphFingerprint,
                                visioExportContextService.create(projection.projectId(), projection.requirementId(), username), language));
                case VISIO_BUNDLE ->
                        diagramExportService.exportAsVisioBundle(canonicalDiagram, VisioSnapshotMetadata.from(projection, canonicalDiagram, graphFingerprint,
                                visioExportContextService.create(projection.projectId(), projection.requirementId(), username), language),
                                companion(projection, language, FunctionalExchange.Target.VISIO));
            };
        } catch (IllegalArgumentException exception) {
            throw new PortfolioException(
                    PortfolioException.Kind.CONFLICT,
                    "The selected snapshot violates the canonical export contract",
                    exception);
        }
    }

    private static FunctionalExchange companion(Projection projection, java.util.Locale language, FunctionalExchange.Target target) {
        var design = projection.functionalDesign();
        if (!FunctionalExchange.available(design, projection.requirementText())) return null;
        var dsl = FunctionalDesignDsl.render(design, projection.requirementText(), projection.snapshotId(),
                projection.requirementKey(), projection.requirementTitle());
        return FunctionalExchange.create(target, dsl, design, projection.requirementText(),
                projection.assessmentSource() == null ? null : projection.assessmentSource().requirementEvidence(),
                projection.requirementKey(), projection.requirementTitle(), projection.snapshotId(),
                projection.exportProvenance() != null && projection.exportProvenance().recordedReplay(),
                ArchitectureWorkbenchService.diagramLocale(projection, language));
    }

    private byte[] bundle(ArchiMateModel model, FunctionalExchange companion) {
        byte[] xml = diagramExportService.serializeArchiMate(model);
        var manifest = new java.util.LinkedHashMap<String, Object>();
        manifest.put("manifestVersion", "taxonomy-architecture-exchange-v1");
        manifest.put("format", "ArchiMate Exchange 3.1");
        manifest.put("profile", ArchiMateExchangeProfile.VERSION);
        manifest.put("experimental", true);
        manifest.put("xmlSha256", sha256(xml));
        manifest.put("mappingProfileSha256", sha256(ArchiMateExchangeProfile.resourceBytes()));
        manifest.put("provenance", model.properties());
        manifest.put("elements", model.elements().stream().map(element -> element.id()).toList());
        manifest.put("relationships", model.relationships().stream().map(relation -> relation.id()).toList());
        manifest.put("views", model.views().stream().map(view -> java.util.Map.of(
                "id", view.id(), "notes", view.notes().stream().map(note -> note.id()).toList(),
                "elements", view.nodes().stream().map(node -> node.elementId()).toList(),
                "relationships", view.connections().stream().map(connection -> connection.relationshipId()).toList())).toList());
        manifest.put("losses", model.losses());
        if (companion != null) manifest.put("functionalDesign", companion.manifest());
        manifest.put("propertyPolicy", java.util.Map.of(
                "taxonomy.*", "Typed extensions retain original identities, graph semantics and authorized decision data.",
                "layout", "Generated layered coordinates; view membership is preserved independently of coordinates.",
                "canonicalPersistence", "Exchange is a projection, not Taxonomy's canonical persistence format."));
        manifest.put("consumerAcceptance", "Pending Archi and an independent consumer; no interoperability certification claimed.");
        try {
            var output = new java.io.ByteArrayOutputStream();
            try (var zip = new java.util.zip.ZipOutputStream(output, StandardCharsets.UTF_8)) {
                zipEntry(zip, "model.archimate.xml", xml);
                if (companion != null) companion.writeTo(zip);
                zipEntry(zip, "manifest.json", tools.jackson.databind.json.JsonMapper.builder()
                        .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build()
                        .writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
                zipEntry(zip, "mapping-profile.tsv", ArchiMateExchangeProfile.resourceBytes());
                for (String name : java.util.List.of("ORIGIN.md", "LICENSE-EPL-2.0.txt")) {
                    try (var resource = ArchiMateExchangeProfile.class.getResourceAsStream("/archimate/" + name)) {
                        if (resource == null) throw new java.io.IOException("Missing ArchiMate profile notice " + name);
                        zipEntry(zip, name, resource.readAllBytes());
                    }
                }
            }
            return output.toByteArray();
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }

    private static void zipEntry(java.util.zip.ZipOutputStream zip, String name, byte[] bytes) throws java.io.IOException {
        var entry = new java.util.zip.ZipEntry(name);
        // Match the VSDX epoch inside the DOS range; Jan 1 triggers extended timestamps.
        entry.setTimeLocal(java.time.LocalDateTime.of(1980, 1, 2, 0, 0));
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void verifyExactCoordinates(
            Long projectId,
            String snapshotId,
            Projection projection) {
        if (projection == null
                || !Objects.equals(projectId, projection.projectId())
                || !snapshotId.equals(projection.snapshotId())) {
            throw PortfolioException.conflict(
                    "The resolved architecture snapshot does not match "
                            + "the explicitly requested coordinates");
        }
        requireAuthority(projection.workspaceId(), "workspaceId");
        requireAuthority(projection.branchName(), "branchName");
        requireAuthority(projection.commitSha(), "commitSha");
    }

    private static String requireSnapshotId(String snapshotId) {
        if (snapshotId == null || snapshotId.isBlank()) {
            throw PortfolioException.validation("snapshotId is required");
        }
        if (snapshotId.indexOf('\r') >= 0 || snapshotId.indexOf('\n') >= 0) {
            throw PortfolioException.validation(
                    "snapshotId contains unsafe control characters");
        }
        return snapshotId.strip();
    }

    private static void requireAuthority(String value, String field) {
        if (value == null
                || value.isBlank()
                || value.indexOf('\r') >= 0
                || value.indexOf('\n') >= 0) {
            throw PortfolioException.conflict(
                    "The selected snapshot has no safe immutable "
                            + field + " authority");
        }
    }

    private static DiagramModel freeze(Projection projection, java.util.Locale locale) {
        DiagramModel diagram = projection.diagram();
        if (diagram == null
                || diagram.nodes() == null
                || diagram.edges() == null
                || diagram.layout() == null) {
            throw PortfolioException.conflict(
                    "The selected snapshot has no complete canonical diagram");
        }
        if (diagram.nodes().isEmpty() && !FunctionalExchange.available(projection.functionalDesign(), projection.requirementText())) {
            throw PortfolioException.conflict(
                    "The selected snapshot has no exportable architecture elements");
        }
        if (diagram.nodes().stream().anyMatch(Objects::isNull)
                || diagram.edges().stream().anyMatch(Objects::isNull)) {
            throw PortfolioException.conflict(
                    "The selected snapshot contains an incomplete canonical graph");
        }
        return new DiagramModel(
                projection.displayTitle(diagram.title(), locale),
                List.copyOf(diagram.nodes()),
                List.copyOf(diagram.edges()),
                diagram.layout());
    }

    private static String fileName(Projection projection, Format format) {
        return "architecture-"
                + safeFileToken(projection.snapshotId(), 48)
                + "-"
                + safeFileToken(projection.commitSha(), 12)
                + "."
                + format.extension();
    }

    private static String safeFileToken(String value, int maximumLength) {
        String normalized = value.replaceAll("[^A-Za-z0-9._-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^[.-]+|[.-]+$", "");
        if (normalized.isBlank()) {
            normalized = "snapshot";
        }
        return normalized.substring(
                0,
                Math.min(maximumLength, normalized.length()));
    }

    /**
     * Fingerprints the semantic graph subset independently of display title,
     * layout options and collection order. Container-only nodes, relationships
     * touching them, visual container-parent references and node layer positions
     * are presentation data and are therefore excluded. Format bytes retain
     * their own independent artifact hash and HTTP ETag.
     */
    private static String fingerprint(DiagramModel diagram) {
        MessageDigest digest = sha256Digest();
        putText(digest, FINGERPRINT_VERSION);

        Set<String> semanticNodeIds = diagram.nodes().stream()
                .filter(node -> !node.container())
                .map(DiagramNode::id)
                .collect(Collectors.toUnmodifiableSet());
        List<DiagramNode> nodes = diagram.nodes().stream()
                .filter(node -> semanticNodeIds.contains(node.id()))
                .sorted(Comparator.comparing(DiagramNode::id))
                .toList();
        putInt(digest, nodes.size());
        for (DiagramNode node : nodes) {
            putText(digest, node.id());
            putText(digest, node.label());
            putText(digest, node.type());
            putDouble(digest, node.relevance());
            if (!node.relevanceRecorded()) putText(digest, "unrecorded-node-relevance-v1");
            putBoolean(digest, node.anchor());
            putInt(digest, node.depth());
            putBoolean(digest, node.selectedForImpact());
            String parentId = node.parentId();
            putText(
                    digest,
                    parentId != null && semanticNodeIds.contains(parentId)
                            ? parentId
                            : null);
            if (node.catalogueUuid() != null) {
                putText(digest, "catalogue-uuid-v1");
                putText(digest, node.catalogueUuid());
            }
            if (node.catalogueTerm() != null) {
                putText(digest, "catalogue-glossary-v1");
                putText(digest, com.taxonomy.export.CatalogueTermJson.write(node.catalogueTerm()));
            }
            if (node.catalogueOrigin() != null) {
                putText(digest, "catalogue-origin-v1");
                putText(digest, node.catalogueOrigin().source());
                putText(digest, node.catalogueOrigin().reference());
                putText(digest, node.catalogueOrigin().edition());
            }
        }

        List<DiagramEdge> edges = diagram.edges().stream()
                .filter(edge -> semanticNodeIds.contains(edge.sourceId())
                        && semanticNodeIds.contains(edge.targetId()))
                .sorted(Comparator.comparing(DiagramEdge::id))
                .toList();
        putInt(digest, edges.size());
        for (DiagramEdge edge : edges) {
            putText(digest, edge.id());
            putText(digest, edge.sourceId());
            putText(digest, edge.targetId());
            putText(digest, edge.relationType());
            putDouble(digest, edge.relevance());
            putText(digest, edge.relationCategory());
            if (!edge.relevanceRecorded()) putText(digest, "unrecorded-relationship-relevance-v1");
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256(byte[] content) {
        MessageDigest digest = sha256Digest();
        return HexFormat.of().formatHex(digest.digest(content));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception);
        }
    }

    private static void putText(MessageDigest digest, String value) {
        if (value == null) {
            putInt(digest, -1);
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        putInt(digest, bytes.length);
        digest.update(bytes);
    }

    private static void putBoolean(MessageDigest digest, boolean value) {
        digest.update((byte) (value ? 1 : 0));
    }

    private static void putInt(MessageDigest digest, int value) {
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    private static void putDouble(MessageDigest digest, double value) {
        putLong(digest, Double.doubleToLongBits(value));
    }

    private static void putLong(MessageDigest digest, long value) {
        digest.update((byte) (value >>> 56));
        digest.update((byte) (value >>> 48));
        digest.update((byte) (value >>> 40));
        digest.update((byte) (value >>> 32));
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    public enum Format {
        ARCHIMATE_XML(
                "application/xml",
                "archimate.xml",
                ArchiMateExchangeProfile.VERSION),
        ARCHIMATE_BUNDLE(
                "application/zip",
                "archimate.zip",
                ArchiMateExchangeProfile.VERSION),
        VISIO_VSDX(
                "application/vnd.ms-visio.drawing",
                "vsdx",
                VisioHandoffProfile.ID),
        VISIO_BUNDLE("application/zip", "visio.zip", VisioHandoffProfile.ID);

        private final String mediaType;
        private final String extension;
        private final String profile;

        Format(String mediaType, String extension, String profile) {
            this.mediaType = mediaType;
            this.extension = extension;
            this.profile = profile;
        }

        public String mediaType() {
            return mediaType;
        }

        public String extension() {
            return extension;
        }

        public String profile() {
            return profile;
        }
    }

    public record Artifact(
            Format format,
            String fileName,
            String mediaType,
            String exporterProfile,
            Long projectId,
            Long requirementId,
            String snapshotId,
            AnalysisStatus snapshotStatus,
            String workspaceId,
            String branchName,
            String commitSha,
            String provider,
            String modelName,
            String canonicalGraphSha256,
            String artifactSha256,
            byte[] content) {

        public Artifact {
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(fileName, "fileName");
            Objects.requireNonNull(mediaType, "mediaType");
            Objects.requireNonNull(exporterProfile, "exporterProfile");
            Objects.requireNonNull(snapshotId, "snapshotId");
            Objects.requireNonNull(snapshotStatus, "snapshotStatus");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(branchName, "branchName");
            Objects.requireNonNull(commitSha, "commitSha");
            Objects.requireNonNull(
                    canonicalGraphSha256,
                    "canonicalGraphSha256");
            Objects.requireNonNull(artifactSha256, "artifactSha256");
            Objects.requireNonNull(content, "content");
            content = content.clone();
        }

        @Override
        public byte[] content() {
            return content.clone();
        }
    }
}

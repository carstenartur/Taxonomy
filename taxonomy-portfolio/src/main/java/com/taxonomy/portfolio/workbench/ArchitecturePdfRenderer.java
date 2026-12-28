package com.taxonomy.portfolio.workbench;

import com.taxonomy.diagram.DiagramSceneNode;
import com.taxonomy.export.ArchitecturePdfRenderer.DocumentSource;
import com.taxonomy.export.ArchitecturePdfRenderer.SnapshotMetadata;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Objects;

/** Adapts portfolio snapshot metadata to the framework-neutral PDF export renderer. */
@Component
public class ArchitecturePdfRenderer {

    private final com.taxonomy.export.ArchitecturePdfRenderer delegate;

    public ArchitecturePdfRenderer(com.taxonomy.export.ArchitecturePdfRenderer delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    public byte[] render(Projection projection) {
        return render(projection, Locale.ENGLISH);
    }

    public byte[] render(Projection projection, Locale locale) {
        return render(projection, locale, null);
    }

    public byte[] render(Projection projection, Locale locale, String exportedBy) {
        return render(projection, locale, exportedBy, com.taxonomy.export.FunctionalDesignSections.Profile.FULL);
    }

    public byte[] render(Projection projection, Locale locale, String exportedBy, com.taxonomy.export.FunctionalDesignSections.Profile profile) {
        if (projection == null || projection.scene() == null || projection.scene().isEmpty() && projection.functionalDesign() == null) {
            throw new IllegalArgumentException("Architecture projection must contain a renderable scene");
        }
        return delegate.render(projection.displayScene(locale), metadata(projection, documentSource(projection, exportedBy, profile)),
                projection.nodeReasons(), projection.relationReasons(), locale);
    }

    /** Both standalone formats use the same frozen snapshot fields, never the current editor state. */
    static SnapshotMetadata metadata(Projection projection) {
        return metadata(projection, documentSource(projection, null, com.taxonomy.export.FunctionalDesignSections.Profile.FULL));
    }

    private static DocumentSource documentSource(Projection projection, String exportedBy, com.taxonomy.export.FunctionalDesignSections.Profile profile) {
        var source = projection.exportProvenance();
        var assessment = projection.assessmentSource();
        var ids = projection.scene().nodes().stream().map(DiagramSceneNode::id).collect(Collectors.toSet());
        return new DocumentSource(projection.projectTitle(), projection.requirementTitle(),
                source == null ? null : source.requirementVersionNumber(),
                source == null ? null : source.requirementVersionCreatedBy(),
                source == null ? null : source.requirementVersionCreatedAt(), projection.snapshotCreatedAt(),
                source == null ? null : source.snapshotCreatedBy(), exportedBy, source != null && source.recordedReplay(),
                source == null || source.analysisLanguage() == null ? null : source.analysisLanguage().value(),
                DocumentSource.index(assessment == null ? null : assessment.relationSearch(), projection.requirementText(), ids),
                DocumentSource.select(assessment == null ? null : assessment.requirementEvidence(), projection.requirementText(), ids),
                projection.functionalDesign(), profile,
                projection.diagram() == null ? null : ArchitectureReportDocument.graphSha256(projection.diagram()),
                assessment == null ? null : assessment.guidanceFor(projection.requirementText(), projection.scene()));
    }

    private static SnapshotMetadata metadata(Projection projection, DocumentSource document) {
        return new SnapshotMetadata(
                projection.projectKey(),
                projection.requirementKey(),
                projection.snapshotId(),
                projection.provider(),
                projection.branchName(),
                projection.commitSha(),
                projection.warnings(),
                projection.snapshotStatus() == null ? null : projection.snapshotStatus().name(),
                projection.requirementText(), projection.modelName(), document);
    }
}

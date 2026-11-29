package com.taxonomy.export.service;

import com.taxonomy.dto.DocumentLanguage;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.export.DiagramExportContext;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.export.spi.ExportContext;
import com.taxonomy.export.spi.ExportFormatDescriptor;
import com.taxonomy.export.spi.ExportFormatExtension;
import com.taxonomy.export.spi.ExportResult;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deterministic full-model SVG export using the neutral diagram scene. */
@Component
public class SvgExportExtension implements ExportFormatExtension {

    public static final String FORMAT_ID = "svg";

    private static final ExportFormatDescriptor DESCRIPTOR = new ExportFormatDescriptor(
            FORMAT_ID, "SVG", "svg", "image/svg+xml", true);

    private final LayeredDiagramLayoutService layoutService;
    private final SvgDiagramRenderer renderer;

    public SvgExportExtension(LayeredDiagramLayoutService layoutService,
                              SvgDiagramRenderer renderer) {
        this.layoutService = layoutService;
        this.renderer = renderer;
    }

    @Override
    public ExportFormatDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ExportResult export(ExportContext context) {
        var nodeReasons = new LinkedHashMap<String, String>();
        if (context.options().get("elementReasons") instanceof Map<?, ?> reasons) {
            reasons.forEach((key, value) -> {
                if (key instanceof String id && value instanceof String reason && !reason.isBlank()) {
                    nodeReasons.put(id, reason);
                }
            });
        }
        var options = context.options();
        var locale = DocumentLanguage.resolve(DocumentLanguage.optionalOverride(
                options.get("locale") instanceof String value ? value : null), null,
                org.springframework.context.i18n.LocaleContextHolder.getLocale());
        var requirement = options.get("originalRequirementText") instanceof String value ? value : null;
        var source = options.get("analysisSource") instanceof AnalysisDiagramSource analysis
                ? DiagramExportContext.analysis(analysis, requirement, locale)
                : options.get("diagramContext") instanceof DiagramExportContext working ? working
                : new DiagramExportContext(java.util.List.of(), java.util.List.of());
        String svg = renderer.render(layoutService.layout(context.diagram()), source, nodeReasons, Map.of(), locale);
        return new ExportResult(svg.getBytes(StandardCharsets.UTF_8));
    }
}

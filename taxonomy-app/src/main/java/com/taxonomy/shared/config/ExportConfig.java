package com.taxonomy.shared.config;

import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.export.ArchitecturePdfRenderer;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.export.ConfigurableDiagramSelectionPolicy;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.DiagramSelectionConfig;
import com.taxonomy.export.DiagramSelectionPolicy;
import com.taxonomy.export.DiagramViewMetadata;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.MermaidExportService;
import com.taxonomy.export.StructurizrExportService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.export.ExportThemeProvider;
import org.springframework.beans.factory.ObjectProvider;
import com.taxonomy.preferences.PreferencesService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers export-module classes as Spring beans.
 * <p>The taxonomy-export module is framework-free; this configuration
 * wires its classes into the Spring application context.</p>
 */
@Configuration
public class ExportConfig {

    private static final Logger log = LoggerFactory.getLogger(ExportConfig.class);

    // The shared extension catalog and workspace editor use these even when the
    // optional architecture feature is not installed.
    @Bean
    public LayeredDiagramLayoutService layeredDiagramLayoutService() {
        return new LayeredDiagramLayoutService();
    }

    @Bean
    public SvgDiagramRenderer svgDiagramRenderer(ObjectProvider<ExportThemeProvider> themes) {
        return new SvgDiagramRenderer(themes.getIfAvailable(ExportThemeProvider::defaults));
    }

    @Bean
    public ArchitecturePdfRenderer neutralArchitecturePdfRenderer(ObjectProvider<ExportThemeProvider> themes,
            ObjectProvider<org.springframework.boot.info.BuildProperties> builds,
            @org.springframework.beans.factory.annotation.Value("${app.display-version:${info.app.version:}}") String fallback) {
        var build = builds.getIfAvailable();
        return new ArchitecturePdfRenderer(themes.getIfAvailable(ExportThemeProvider::defaults), java.time.Clock.systemUTC(),
                build == null || build.getVersion() == null ? fallback : build.getVersion());
    }

    @Bean
    public ArchiMateDiagramService archiMateDiagramService() {
        return new ArchiMateDiagramService();
    }

    @Bean
    public ArchiMateXmlExporter archiMateXmlExporter() {
        return new ArchiMateXmlExporter();
    }

    @Bean
    public DiagramSelectionPolicy diagramSelectionPolicy(PreferencesService preferencesService) {
        // Delegating policy: reads the preference on each apply() call
        return rawModel -> resolvePolicy(preferencesService).apply(rawModel);
    }

    @Bean
    public DiagramProjectionService diagramProjectionService(DiagramSelectionPolicy policy) {
        var service = new DiagramProjectionService();
        service.setPolicy(policy);
        return service;
    }

    @Bean
    public MermaidExportService mermaidExportService() {
        return new MermaidExportService();
    }

    @Bean
    public StructurizrExportService structurizrExportService() {
        return new StructurizrExportService();
    }

    @Bean
    public VisioDiagramService visioDiagramService() {
        return new VisioDiagramService();
    }

    @Bean
    public VisioPackageBuilder visioPackageBuilder(ObjectProvider<ExportThemeProvider> themes) {
        return new VisioPackageBuilder(themes.getIfAvailable(ExportThemeProvider::defaults));
    }

    /**
     * Resolves the active {@link DiagramSelectionPolicy} from the current
     * {@code diagram.policy} preference value.
     *
     * @param prefs the preferences service providing the current setting
     * @return the resolved policy (never {@code null}; defaults to {@code defaultImpact})
     */
    static DiagramSelectionPolicy resolvePolicy(PreferencesService prefs) {
        String policyName = prefs.getString("diagram.policy", "defaultImpact");
        DiagramSelectionConfig config = switch (policyName) {
            case "leafOnly" -> DiagramSelectionConfig.leafOnly();
            case "clustering" -> DiagramSelectionConfig.clustering();
            case "trace" -> DiagramSelectionConfig.trace();
            case "defaultImpact" -> DiagramSelectionConfig.defaultImpact();
            default -> {
                log.warn("Unknown diagram.policy '{}', falling back to defaultImpact", policyName);
                yield DiagramSelectionConfig.defaultImpact();
            }
        };
        return new ConfigurableDiagramSelectionPolicy(config);
    }

    /**
     * Resolves human-readable view metadata for the active diagram policy.
     *
     * @param prefs the preferences service providing the current setting
     * @return view metadata generated from the active policy configuration
     */
    public static DiagramViewMetadata resolveViewMetadata(PreferencesService prefs) {
        String policyName = prefs.getString("diagram.policy", "defaultImpact");
        DiagramSelectionConfig config = switch (policyName) {
            case "leafOnly" -> DiagramSelectionConfig.leafOnly();
            case "clustering" -> DiagramSelectionConfig.clustering();
            case "trace" -> DiagramSelectionConfig.trace();
            default -> DiagramSelectionConfig.defaultImpact();
        };
        return DiagramViewMetadata.fromConfig(config, policyName);
    }
}

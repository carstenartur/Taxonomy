package com.taxonomy.reporting.render.document;

import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import org.springframework.stereotype.Component;
import com.taxonomy.reporting.api.document.SiblingAssessmentReviewSummary;
import com.taxonomy.reporting.render.decision.DecisionReportLanguage;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
public class MarkdownReportRendererExtension implements ReportRendererExtension {

    private static final ReportFormatDescriptor DESCRIPTOR = new ReportFormatDescriptor(
            "markdown", "Markdown", "md", "text/markdown; charset=UTF-8", false);

    private final ArchitectureReportTextRenderer reportService;

    public MarkdownReportRendererExtension(ArchitectureReportTextRenderer reportService) {
        this.reportService = reportService;
    }

    @Override
    public ReportFormatDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ReportRenderResult render(ReportRenderContext context) {
        String language = DecisionReportLanguage.rendererLanguage(context);
        var reasons = DecisionReportLanguage.rendererReasons(context);
        var reviews = context.report().getSiblingAssessmentReviews();
        String markdown = Boolean.FALSE.equals(context.options().get("retainedAnalysis")) && !reviews.isEmpty()
                ? reportService.renderMarkdown(context.report(), language, reasons,
                        SiblingAssessmentReviewSummary.lines(reviews,
                                Locale.GERMAN.getLanguage().equals(Locale.forLanguageTag(language).getLanguage())))
                : reportService.renderMarkdown(context.report(), language, reasons);
        return new ReportRenderResult(markdown.getBytes(StandardCharsets.UTF_8));
    }
}

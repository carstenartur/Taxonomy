/* The same evidence can be shown independently or inline with its saved view. */
(function () {
    'use strict';

    function relationSearchReportFrom(evidence) {
        if (!evidence || typeof evidence !== 'object') return null;
        // An explicit null is authoritative. Only older records may fall back to a nested report.
        var report = Object.prototype.hasOwnProperty.call(evidence, 'relationSearchReport')
            ? evidence.relationSearchReport : evidence.architectureView?.relationSearchReport;
        return report && typeof report === 'object' && !Array.isArray(report) ? report : null;
    }

    function createRenderer({translate:t, escapeHtml}) {
        function renderRelationSearchReport(report) {
            if (!report) return '';
            var result = report.result || {};
            var budget = report.budget;
            var hasBudget = budget && [budget.callsPerSlice, budget.maxTotalCalls, budget.newCalls, budget.spentCalls]
                .every(function (value) { return Number.isSafeInteger(value) && value >= 0; })
                && typeof budget.automatic === 'boolean';
            var html = '<details class="relation-search-report border rounded p-2 mb-2"><summary>'
                + escapeHtml(t('relation.search.title')) + ' · '
                + escapeHtml(hasBudget ? t('relation.search.budget.total', budget.spentCalls, budget.maxTotalCalls)
                    : t('relation.search.budget', report.totalCalls, report.maxCalls)) + '</summary>';
            if (hasBudget) {
                html += '<p class="small mt-2">' + escapeHtml(t('relation.search.budget.new', budget.newCalls)) + ' · '
                    + escapeHtml(t('relation.search.budget.initial', budget.callsPerSlice)) + '<br>'
                    + escapeHtml(t('relation.search.budget.automatic.' + (budget.automatic ? 'enabled' : 'disabled'))) + '</p>';
            }
            html += '<p class="small mt-2">' + escapeHtml(t(report.searchExhausted
                ? 'relation.search.exhausted' : 'relation.search.partial')) + '</p>';
            if (report.progress) {
                var p = report.progress;
                html += '<p class="fw-bold">' + escapeHtml(t('relation.search.progress', p.completedSearches,
                    p.totalSearches, p.unresolvedSearches, p.pendingSearches)) + '</p>';
            }
            function section(label, items, format, questionSection) {
                if (!Array.isArray(items) || !items.length) return;
                html += (questionSection ? '<h6 class="mt-2 relation-open-questions" tabindex="-1">' : '<h6 class="mt-2">')
                    + escapeHtml(t(label)) + '</h6>';
                items.slice(0, 30).forEach(function (item) {
                    html += '<div class="small border-bottom py-1">' + format(item) + '</div>';
                });
                if (items.length > 30) html += '<p class="small">'
                    + escapeHtml(t('relation.search.omitted', 30, items.length)) + '</p>';
            }
            var warnings = Array.isArray(report.warnings) ? report.warnings.slice() : [];
            var tasks = Array.isArray(report.tasks) ? report.tasks : [];
            var states = { PENDING: 'pending', RUNNING: 'running', COMPLETED: 'completed', UNRESOLVED: 'unresolved' };
            section('relation.search.tasks', tasks.filter(function (task) { return task.state !== 'COMPLETED'; }), function (task) {
                return escapeHtml(task.sourceId + ' → ' + task.targetRoot) + ' · '
                    + escapeHtml(t('relation.search.task.' + (states[task.state] || 'unresolved')));
            });
            if (report.stopReason) warnings.push(report.stopReason);
            section('relation.search.warnings', warnings, function (warning) { return escapeHtml(warning); });
            const unfinished = (result.unfinished || []).slice();
            const hasQuestion = item => item.reason === 'UNRESOLVED' && Boolean(item.question?.trim());
            unfinished.sort((left, right) => Number(hasQuestion(right)) - Number(hasQuestion(left)));
            section('relation.search.questions', unfinished, function (item) {
                const peers = (item.targets || []).join(', ');
                const endpoints = peers && item.direction ? (item.direction === 'INCOMING'
                    ? peers + ' → ' + item.sourceId : item.sourceId + ' → ' + peers) : item.sourceId;
                return escapeHtml([endpoints, item.type, item.reason, item.question].filter(Boolean).join(' · '));
            }, true);
            section('relation.search.sources', report.sources, function (source) {
                var node = source.node || {};
                var parts = Array.isArray(source.contributions) ? source.contributions : [];
                var sourceHtml = '<strong>' + escapeHtml(node.id || '') + '</strong><br>'
                    + escapeHtml(source.rationale || '') + '<br>' + escapeHtml(source.question || '');
                parts.slice(0, 4).forEach(function (part) {
                    sourceHtml += '<div>' + escapeHtml(part.text || '') + '<br><q>'
                        + escapeHtml(part.quote || '') + '</q><br>'
                        + escapeHtml(t('relation.search.conditions')) + ': ' + escapeHtml(part.condition || '') + '</div>';
                });
                if (parts.length > 4) sourceHtml += '<p>'
                    + escapeHtml(t('relation.search.omitted', 4, parts.length)) + '</p>';
                return sourceHtml;
            });
            section('relation.search.evidence', result.edges, function (edge) {
                var part = edge.contribution || {}, node = part.source || {}, target = edge.target || {}, evidence = edge.evidence || {};
                var from = edge.direction === 'INCOMING' ? target.id : node.id;
                var to = edge.direction === 'INCOMING' ? node.id : target.id;
                return '<strong>' + escapeHtml((from || '') + ' → ' + (to || '') + ' · '
                        + (edge.type || '') + ' · ' + (evidence.necessity || '')) + '</strong><br>'
                    + escapeHtml((part.text || '') + ' / ' + (evidence.contribution || '')) + '<br>'
                    + escapeHtml(evidence.rationale || '') + '<br>'
                    + '<q>' + escapeHtml(part.quote || '') + '</q> / <q>' + escapeHtml(evidence.quote || '') + '</q><br>'
                    + escapeHtml(t('relation.search.conditions')) + ': '
                    + escapeHtml([part.condition, evidence.condition, evidence.alternativeGroup].filter(Boolean).join(' / '));
            });
            return html + '</details>';
        }
        return renderRelationSearchReport;
    }

    function create(options) {
        const {state, find, refreshEvidence = () => window.TaxonomyRequirementEvidence?.refresh()} = options;
        const renderRelationSearchReport = createRenderer(options);
        // Bind an independent report (including explicit null) only to its own working view.
        const relationReportsByView = new WeakMap();
        const relationReportRenderings = new WeakMap();

        function inlineReport(view) {
            if (find('relationSearchReportPanel')) return '';
            const report = relationReportsByView.has(view) ? relationReportsByView.get(view) : view.relationSearchReport;
            return renderRelationSearchReport(report);
        }

        function renderIndependentRelationSearchReport(report) {
            var panel = find('relationSearchReportPanel');
            if (!panel) return;
            panel.hidden = !report;
            if (!report) {
                panel.innerHTML = '';
                relationReportRenderings.delete(panel);
                return;
            }
            var json = JSON.stringify(report);
            var html = renderRelationSearchReport(report);
            var previous = relationReportRenderings.get(panel);
            // A passive observation must not close the reader's details or detach focus.
            // Compare generated markup, since opening native details changes innerHTML.
            if (previous && previous.json === json && previous.html === html) return;
            panel.innerHTML = html;
            relationReportRenderings.set(panel, { json: json, html: html });
        }

        function acceptRelationSearchReport(evidence, workingView) {
            state.currentCandidateCohortSize = evidence?.candidateCohortSize ?? null;
            state.currentRelationSearchReport = relationSearchReportFrom(evidence);
            if (evidence?.architectureView && typeof evidence.architectureView === 'object'
                    && Object.prototype.hasOwnProperty.call(evidence, 'relationSearchReport')) {
                relationReportsByView.set(workingView || evidence.architectureView, state.currentRelationSearchReport);
            }
            renderIndependentRelationSearchReport(state.currentRelationSearchReport);
            refreshEvidence();
        }

        return {inlineReport, renderRelationSearchReport, renderIndependentRelationSearchReport, acceptRelationSearchReport};
    }

    window.TaxonomyAssessmentReports = Object.freeze({create, createRenderer, relationSearchReportFrom});
}());

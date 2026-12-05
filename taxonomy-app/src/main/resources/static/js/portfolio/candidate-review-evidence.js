/* Retained source assessments are independent of numeric taxonomy scoring. */
(function () {
    'use strict';
    function reportOf(analysis) {
        return analysis?.relationSearchReport ?? analysis?.architectureView?.relationSearchReport;
    }

    function isCandidate(analysis) {
        return analysis?.architectureView?.candidateReview === true || Number.isInteger(analysis?.candidateCohortSize)
            || ['candidate-review-v1', 'candidate-review-v2/source-passages-v1', 'candidate-review-v3/source-duties-v2'].includes(reportOf(analysis)?.policy);
    }

    // Keep availability on the exact working view that is rendered, saved as a draft or downloaded.
    function workingView(result) {
        const view = result?.architectureView;
        if (!view || isCandidate({architectureView: view}) || !isCandidate(result)) return view;
        return {...view, candidateReview: true};
    }

    const labels = {
        en: {
            title: 'Provisional candidate review', admitted: 'Admitted', reviewed: 'Reviewed', unreviewed: 'Unreviewed',
            questions: 'Questions', contributions: 'Contributions', rejected: 'No contribution',
            undecided: 'No decision recorded', stopped: 'Stopped', unscored: 'No numeric scores'
        },
        de: {
            title: 'Vorläufige Kandidatenprüfung', admitted: 'Aufgenommen', reviewed: 'Geprüft', unreviewed: 'Ungeprüft',
            questions: 'Fragen', contributions: 'Beiträge', rejected: 'Kein Beitrag',
            undecided: 'Keine Entscheidung dokumentiert', stopped: 'Gestoppt', unscored: 'Ohne numerische Bewertung'
        }
    };

    function render(analysis, locale, escape) {
        if (!isCandidate(analysis)) return '';
        const text = labels[locale] || labels.en;
        const report = reportOf(analysis);
        const sources = report?.sources || [];
        const count = analysis.candidateCohortSize;
        const stopReason = report?.stopReason || analysis.errorMessage;
        const counts = [[text.admitted, count ?? '—'], [text.reviewed, sources.length],
            [text.unreviewed, Number.isInteger(count) ? Math.max(0, count - sources.length) : '—'],
            [text.questions, sources.filter(source => source.question?.trim()).length],
            [text.contributions, sources.reduce((total, source) => total + (source.contributions?.length || 0), 0)]];
        const rows = sources.map(source => {
            const details = [];
            if (source.question?.trim()) details.push(escape(source.question));
            for (const part of source.contributions || []) {
                details.push(escape(part.text) + ' <q>' + escape(part.quote) + '</q>'
                    + (part.condition ? ' (' + escape(part.condition) + ')' : ''));
            }
            if (!details.length) details.push(source.rationale?.trim() ? text.rejected + ' · ' + escape(source.rationale) : text.undecided);
            return '<li><code>' + escape(source.node.id) + '</code> ' + escape(source.node.name)
                + ' · ' + details.join(' · ') + '</li>';
        });
        return '<section class="candidate-review-evidence border rounded p-3 mt-3"><h3 class="h6">'
            + text.title + '</h3><p>' + text.unscored + '</p><p>'
            + counts.map(([label, value]) => label + ': ' + escape(String(value))).join(' · ') + '</p>'
            + (rows.length ? '<ul>' + rows.join('') + '</ul>' : '')
            + (stopReason ? '<p class="alert alert-warning">' + text.stopped + ': ' + escape(stopReason) + '</p>' : '')
            + '</section>';
    }
    window.TaxonomyCandidateEvidence = Object.freeze({workingView, isCandidate, render});
})();

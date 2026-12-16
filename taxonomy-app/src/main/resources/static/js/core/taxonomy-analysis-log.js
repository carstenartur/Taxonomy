/* Localised diagnostics and analysis history, independent of the run lifecycle. */
'use strict';
window.TaxonomyAnalysisLog = Object.freeze({
    create({state:S, translate:t, escapeHtml, isGermanLocale, scoreLabel, effectiveProductScore}) {
        const {isProductScore} = window.TaxonomyScoreState;
        // Historical runs retain the original server diagnostic. Explain only known
        // contracts in the interface language; never rewrite or guess at the evidence.
        var quotationFailures = new Set([
            'The extracted duty must occur in the assessment quotation',
            'Assessment quotation does not enclose the selected duty occurrence',
            'Assessment quotation has multiple source occurrences around the selected duty',
            'Requirement quote must occur verbatim in the original analysed text',
            'Duty fields must identify the original requirement'
        ]);
        function explainDiagnostic(message) {
            if (typeof message !== 'string') return null;
            var parse = message.match(/^(?:Incomplete analysis for [A-Za-z0-9_-]+: )?Failed to parse LLM response: ([^.;]+)(?:$|[.;])/);
            if (parse) return t(quotationFailures.has(parse[1]) ? 'analysis.failure.quotation' : 'analysis.failure.format');
            if (/\btimed out after \d+s\b/i.test(message)) return t('analysis.failure.timeout');
            return null;
        }

        function clearAnalysisLog(preserveArchitecture) {
            const log = document.getElementById('analysisLog');
            if (log) { log.style.display = 'none'; }
            const logContent = document.getElementById('analysisLogContent');
            if (logContent) { logContent.innerHTML = ''; }
            if (!preserveArchitecture) {
                const archPanel = document.getElementById('architectureViewPanel');
                if (archPanel) { archPanel.style.display = 'none'; }
                const sugPanel = document.getElementById('suggestedRelationsPanel');
                if (sugPanel) { sugPanel.style.display = 'none'; }
                const reviewEmpty = document.getElementById('relationshipReviewAnalysisEmpty');
                if (reviewEmpty) reviewEmpty.hidden = false;
            }
        }

        function updateAnalysisLog(info) {
            const logEl = document.getElementById('analysisLog');
            const logContent = document.getElementById('analysisLogContent');
            if (!logEl || !logContent) { return; }

            const timeStr = info.timestamp.toLocaleTimeString();
            const matchedList = info.matchedEntries.length > 0
                ? info.matchedEntries.map(([k, v]) => {
                    var detail = S.currentScoreDetails ? S.currentScoreDetails[k] : null;
                    var raw = S.currentRawScores && S.currentRawScores[k] !== undefined
                        ? S.currentRawScores[k] : v;
                    return escapeHtml(k) + ': ' + escapeHtml(scoreLabel(k, v, raw, detail));
                }).join(', ')
                : t('analysis.log.none');
            const warnHtml = info.warnings.length > 0
                ? '<div class="text-warning mt-1"><strong>' + escapeHtml(t('analysis.log.warnings')) + ':</strong><ul class="mb-0 ps-3">' +
                  info.warnings.map(w => '<li>' + escapeHtml(w) + '</li>').join('') + '</ul></div>'
                : '';
            const statusKey = 'analysis.log.state.' + (info.status || 'UNKNOWN');
            const statusText = t(statusKey);

            logContent.innerHTML =
                '<div><strong>' + escapeHtml(t('analysis.log.time')) + ':</strong> ' + timeStr + '</div>' +
                '<div><strong>' + escapeHtml(t('analysis.log.nodes')) + ':</strong> ' + info.totalNodes + '</div>' +
                '<div><strong>' + escapeHtml(t('analysis.log.status')) + ':</strong> '
                    + escapeHtml(statusText !== statusKey ? statusText : info.status || t('analysis.log.unknown')) + '</div>' +
                '<div><strong>' + (isGermanLocale() ? 'Analysedauer:' : 'Analysis duration:') + '</strong> '
                    + (Number.isSafeInteger(S.lastAnalysisDurationMillis) && S.lastAnalysisDurationMillis >= 0
                        ? Math.floor(S.lastAnalysisDurationMillis / 60000) + ' min '
                            + String(Math.floor(S.lastAnalysisDurationMillis / 1000) % 60).padStart(2, '0') + ' s'
                        : (isGermanLocale() ? 'Nicht aufgezeichnet' : 'Not recorded')) + '</div>' +
                '<div><strong>' + escapeHtml(t('analysis.log.matches', info.matchedEntries.length)) + ':</strong> ' + matchedList + '</div>' +
                warnHtml;
            logEl.style.display = '';
        }

        function llmLogDiagnosticField(label, value, className) {
            const section = document.createElement('div');
            section.className = 'mt-1';

            const heading = document.createElement('div');
            heading.className = 'd-flex align-items-center justify-content-between gap-2';
            const title = document.createElement('strong');
            title.textContent = label;
            const copy = document.createElement('button');
            copy.type = 'button';
            copy.className = 'btn btn-sm btn-outline-secondary ms-2 llm-log-copy';
            copy.textContent = isGermanLocale() ? 'Kopieren' : 'Copy';
            copy.setAttribute('aria-label', (isGermanLocale() ? 'Kopieren: ' : 'Copy: ') + label);
            copy.disabled = !value;
            copy.addEventListener('click', async function () {
                if (!value) return;
                try {
                    await TaxonomyUtils.copyText(value);
                    copy.textContent = isGermanLocale() ? 'Kopiert' : 'Copied';
                } catch (_) {
                    copy.textContent = isGermanLocale() ? 'Kopieren fehlgeschlagen' : 'Copy failed';
                }
            });
            heading.appendChild(title);
            heading.appendChild(copy);

            const text = document.createElement('div');
            text.className = className;
            text.textContent = value;
            section.appendChild(heading);
            section.appendChild(text);
            return section;
        }

        function clearPrompts() {
            var llmCommLogEl = document.getElementById('llmCommLogContent');
            if (llmCommLogEl) {
                llmCommLogEl.innerHTML = '';
            }
        }

        function recordPrompt(data) {
            if (data.prompt !== undefined || data.rawResponse !== undefined) {
                appendLlmLogEntry(
                    data.message || data.description || 'streaming',
                    data.scores,
                    {
                        prompt: data.prompt || '',
                        rawResponse: data.rawResponse || '',
                        provider: data.provider || '',
                        durationMs: data.durationMs || 0,
                        reasons: data.reasons || {},
                        rootAssessments: data.rootAssessments || {},
                        scoreDetails: data.scoreDetails || {},
                        error: data.error || null
                    }
                );
            }
        }

        function appendLlmLogEntry(parentCode, scores, detail) {
            const content = document.getElementById('llmCommLogContent');
            if (!content) { return; }

            // Remove the placeholder message on first entry
            const placeholder = content.querySelector('.text-muted.p-2');
            if (placeholder) { placeholder.remove(); }

            const now = new Date();
            const timeStr = now.toLocaleTimeString();
            const nodeCount = scores ? Object.keys(scores).length : 0;
            const matchCount = scores ? Object.values(scores).filter(v => v > 0).length : 0;
            const provider = (detail && detail.provider) ? detail.provider.toUpperCase() : t('analysis.log.unknown');
            const durationSec = (detail && detail.durationMs) ? (detail.durationMs / 1000).toFixed(1) : '?';
            const prompt = (detail && detail.prompt) ? detail.prompt : '';
            const rawResponse = (detail && detail.rawResponse) ? detail.rawResponse : '';
            const errorMsg = (detail && detail.error) ? detail.error : null;
            const rootClarification = typeof errorMsg === 'string' && errorMsg.startsWith('ROOT_UNRESOLVED:');
            const reasons = (detail && detail.reasons) ? detail.reasons : {};

            const entry = document.createElement('details');
            entry.className = 'llm-log-entry' + (errorMsg && !rootClarification ? ' llm-log-error' : '');

            const summary = document.createElement('summary');
            summary.style.cursor = 'pointer';
            const statusBadge = rootClarification
                ? '<span>' + escapeHtml(t('browse.container.area.clarification')) + '</span>' : errorMsg
                ? '<span class="llm-log-error-badge">&#10060; ' + escapeHtml(t('analysis.log.error')) + '</span>'
                : '<span class="text-success">&#10003; ' + escapeHtml(t('analysis.log.matches', matchCount)) + '</span>';
            summary.innerHTML =
                '&#128100; <strong>' + escapeHtml(timeStr) + '</strong> — ' +
                '<code>' + escapeHtml(parentCode) + '</code> ' +
                '(' + escapeHtml(t('analysis.log.nodeCount', nodeCount)) + ') · <strong>' + escapeHtml(provider) + '</strong> ' +
                '[' + durationSec + 's] ' +
                statusBadge;
            entry.appendChild(summary);

            const body = document.createElement('div');
            body.className = 'px-2 pb-2';

            const errorHtml = rootClarification
                ? '<div class="mt-1"><strong>' + escapeHtml(t('browse.container.area.clarification')) + ':</strong> '
                    + escapeHtml(errorMsg.substring('ROOT_UNRESOLVED:'.length).trim()) + '</div>' : errorMsg
                ? '<div class="mt-1 llm-log-error-detail"><strong>&#9888; ' + escapeHtml(t('analysis.log.error')) + ':</strong> '
                    + escapeHtml(explainDiagnostic(errorMsg) || errorMsg) + '</div>'
                : '';

            // Build reasons HTML if any reasons were returned
            const reasonEntries = Object.entries(reasons).filter(([, r]) => r);
            let reasonsHtml = '';
            if (reasonEntries.length > 0) {
                const reasonLines = reasonEntries.map(([code, reason]) => {
                    const raw = scores && scores[code];
                    const scoreDetail = detail && detail.scoreDetails
                        ? detail.scoreDetails[code] : (S.currentScoreDetails || {})[code];
                    const effective = !Number.isFinite(raw) ? null : S.currentScores && S.currentScores[code] !== undefined
                        ? S.currentScores[code]
                        : (isProductScore(scoreDetail)
                            ? effectiveProductScore(raw, scoreDetail) : raw);
                    const unresolvedRoot = detail && detail.rootAssessments && detail.rootAssessments[code]
                        && detail.rootAssessments[code].status === 'UNRESOLVED';
                    const label = Number.isFinite(raw) ? scoreLabel(code, effective, raw, scoreDetail)
                        : t(unresolvedRoot ? 'browse.container.area.clarification' : 'browse.container.area.unassessed');
                    return '<div class="llm-log-reason-entry"><code>' + escapeHtml(code) + '</code> '
                        + '(' + escapeHtml(label) + '): '
                        + escapeHtml(reason) + '</div>';
                }).join('');
                reasonsHtml = '<div class="mt-1"><strong>&#128172; ' + escapeHtml(t('analysis.log.reasons')) + ':</strong>'
                    + '<div class="llm-log-reasons">' + reasonLines + '</div></div>';
            }

            body.innerHTML = errorHtml;
            if (errorMsg && explainDiagnostic(errorMsg)) {
                const diagnostic = document.createElement('details');
                const diagnosticTitle = document.createElement('summary');
                diagnosticTitle.textContent = t('analysis.evidence.originalErrors');
                const original = document.createElement('p'); original.textContent = errorMsg;
                diagnostic.append(diagnosticTitle, original); body.append(diagnostic);
            }
            body.appendChild(window.TaxonomyPromptDisplay.render(prompt, { originalLength: detail?.promptLength }));
            body.appendChild(llmLogDiagnosticField('\u{1F4E5} ' + t('analysis.log.response') + ':', rawResponse, 'llm-log-response'));
            if (reasonsHtml) {
                const reasonsContainer = document.createElement('div');
                reasonsContainer.innerHTML = reasonsHtml;
                body.appendChild(reasonsContainer);
            }

            entry.appendChild(body);

            // Prepend so newest entries appear at top
            content.insertBefore(entry, content.firstChild);
        }

        function renderAnalysisFeedback(result) {
            var host = document.getElementById('statusArea');
            if (!host || !result) return;
            document.getElementById('analysisResultFeedback')?.remove();
            var feedback = document.createElement('section');
            feedback.id = 'analysisResultFeedback';
            feedback.className = 'mt-2';
            function recorded(value) {
                return typeof value === 'string' && value.trim() ? value.trim() : null;
            }
            var identity = document.createElement('p');
            identity.id = 'analysisResultIdentity';
            identity.className = 'small text-break mb-2';
            // The current selection and server defaults do not identify a past execution.
            identity.textContent = t('analysis.run.identity',
                recorded(result.analysisProviderId) || recorded(result.provider) || t('analysis.run.notRecorded'),
                recorded(result.analysisModelName) || t('analysis.run.notRecorded'));
            feedback.append(identity);
            if (explainDiagnostic(result.errorMessage)) {
                var diagnostic = document.createElement('details');
                diagnostic.id = 'analysisRunDiagnostic';
                diagnostic.className = 'mb-2';
                var diagnosticTitle = document.createElement('summary');
                diagnosticTitle.textContent = t('analysis.evidence.originalErrors');
                var diagnosticBody = document.createElement('p');
                diagnosticBody.className = 'small text-break';
                diagnosticBody.textContent = result.errorMessage;
                diagnostic.append(diagnosticTitle, diagnosticBody);
                feedback.append(diagnostic);
            }

            var evidenceWarnings = [], otherWarnings = [], affected = new Set();
            (Array.isArray(result.warnings) ? result.warnings : []).forEach(function (warning) {
                var message = String(warning);
                var match = message.match(/^Incomplete analysis for ([A-Za-z0-9_-]+): Failed to parse LLM response: ([^.;]+)(?:$|[.;])/);
                if (match && quotationFailures.has(match[2])) {
                    affected.add(match[1]);
                    evidenceWarnings.push(message);
                } else otherWarnings.push(message);
            });
            function warningList(messages, id) {
                var list = document.createElement('ul');
                if (id) list.id = id;
                list.className = 'mb-0 mt-1 ps-3 small text-break';
                messages.forEach(function (message) {
                    var item = document.createElement('li');
                    item.textContent = message;
                    list.append(item);
                });
                return list;
            }
            if (evidenceWarnings.length) {
                var explanation = document.createElement('p');
                explanation.id = 'analysisEvidenceWarning';
                explanation.className = 'mb-2';
                explanation.textContent = t('analysis.evidence.quotationMismatch', Array.from(affected).join(', '));
                var details = document.createElement('details');
                details.id = 'analysisEvidenceDetails';
                details.className = 'mb-2';
                var summary = document.createElement('summary');
                summary.textContent = t('analysis.evidence.originalErrors');
                details.append(summary, warningList(evidenceWarnings));
                feedback.append(explanation, details);
            }
            if (otherWarnings.length) feedback.append(warningList(otherWarnings, 'analysisOtherWarnings'));
            host.append(feedback);
        }

        return Object.freeze({
            explainDiagnostic, renderAnalysisFeedback, clearAnalysisLog, updateAnalysisLog, appendLlmLogEntry, clearPrompts, recordPrompt
        });
    }
});

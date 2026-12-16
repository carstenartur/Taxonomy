/* Suggested relationships and the proposal commands used before the Git adapter loads. */
(function () {
    'use strict';

    const highConfidence = 0.8;
    const pending = status => !status || status === 'PROVISIONAL' || status === 'PROPOSED';

    function createRenderer({translate:t, escapeHtml}) {
        function suggestedRelationsBulkActionsHtml(relations) {
            const eligible = (relations || []).some(h => pending(h.status) && h.appliedInCurrentAnalysis !== true
                && h.confidence >= highConfidence && Number.isSafeInteger(Number(h.hypothesisId)) && Number(h.hypothesisId) > 0);
            if (!eligible) return '';
            return '<button class="btn btn-sm btn-outline-success" onclick="window._acceptAllHighConfidence()" title="'
                + escapeHtml(t('scoring.ui.bulkTitle')) + '" aria-label="' + escapeHtml(t('scoring.ui.bulkAria'))
                + '">✅ ' + escapeHtml(t('scoring.ui.bulk')) + '</button>';
        }

        function actionsHtml(h, index) {
            if (h.status === 'ACCEPTED' || h.status === 'REJECTED') {
                const accepted = h.status === 'ACCEPTED';
                return '<span class="badge bg-' + (accepted ? 'success' : 'danger') + '">'
                    + escapeHtml(t(accepted ? 'scoring.badge.accepted' : 'scoring.badge.dismissed')) + '</span>';
            }
            if (!pending(h.status)) return '<span class="badge bg-secondary">' + escapeHtml(h.status) + '</span>';
            if (h.appliedInCurrentAnalysis === true) {
                return '<span class="badge bg-info">' + escapeHtml(t('scoring.badge.session.only')) + '</span>';
            }

            // Resolve the command at click time so the Git adapter can take over existing rows.
            function button(command, style, title, label, icon) {
                return '<button class="btn btn-sm btn-outline-' + style + '" onclick="window.' + command + '('
                    + index + ')" title="' + escapeHtml(t(title)) + '" aria-label="'
                    + escapeHtml(t(label, h.sourceCode, h.targetCode)) + '">' + icon + '</button>';
            }
            return button('_acceptHypothesis', 'success me-1', 'scoring.ui.accept', 'scoring.ui.acceptAria', '✅')
                + button('_applyForSession', 'info me-1', 'scoring.ui.session', 'scoring.ui.sessionAria', '📌')
                + button('_rejectHypothesis', 'danger', 'scoring.ui.dismiss', 'scoring.ui.dismissAria', '❌');
        }

        function endpoint(code, name) {
            return '<td>' + escapeHtml(code)
                + (name ? '<br><small class="text-muted">' + escapeHtml(name) + '</small>' : '') + '</td>';
        }

        function suggestionsHtml(relations) {
            const columns = ['scoring.ui.source', null, 'scoring.ui.target', 'scoring.ui.type', 'scoring.ui.confidence',
                'scoring.ui.reasoning', 'scoring.ui.actions'];
            let html = '<div class="d-flex justify-content-between align-items-center mb-2">'
                + '<small class="text-muted">' + escapeHtml(t('scoring.ui.hint')) + '</small>'
                + '<span id="suggestedRelationsBulkActions">' + suggestedRelationsBulkActionsHtml(relations)
                + '</span></div>'
                + '<div class="table-responsive"><table class="table table-sm table-hover proposal-table mb-0">'
                + '<thead><tr>' + columns.map(key => '<th>' + (key ? escapeHtml(t(key)) : '→') + '</th>').join('')
                + '</tr></thead><tbody>';
            relations.forEach(function (h, idx) {
                const style = h.confidence >= highConfidence ? 'text-success fw-bold'
                    : (h.confidence >= 0.5 ? 'text-warning' : 'text-danger');
                html += '<tr id="suggested-row-' + idx + '">'
                    + endpoint(h.sourceCode, h.sourceName) + '<td>→</td>' + endpoint(h.targetCode, h.targetName)
                    + '<td><span class="badge bg-secondary">' + escapeHtml(h.relationType) + '</span></td>'
                    + '<td class="' + style + '">' + (h.confidence * 100).toFixed(0) + '%</td>'
                    + '<td><small>' + escapeHtml(h.reasoning || '') + '</small></td>'
                    + '<td class="text-nowrap">' + actionsHtml(h, idx) + '</td></tr>';
            });
            return html + '</tbody></table></div>';
        }

        return {suggestionsHtml, suggestedRelationsBulkActionsHtml};
    }

    function createPanel(options) {
        const {find, readRelations, writeRelations,
            onRendered = () => window.TaxonomyHypothesisReview?.renderRestoredState()} = options;
        const {suggestionsHtml, suggestedRelationsBulkActionsHtml} = createRenderer(options);

        function refreshSuggestedRelationsBulkActions() {
            var actions = find('suggestedRelationsBulkActions');
            if (actions) actions.innerHTML = suggestedRelationsBulkActionsHtml(readRelations());
        }

        /**
         * Renders the Suggested Relationships panel from provisional relation hypotheses.
         */
        function renderSuggestedRelations(provisionalRelations) {
            provisionalRelations = Array.isArray(provisionalRelations) ? provisionalRelations : [];
            // This is also the canonical state saved by the draft lifecycle. Empty
            // accepted evidence replaces the old array even when its panel is absent.
            writeRelations(provisionalRelations);
            var panel = find('suggestedRelationsPanel');
            var content = find('suggestedRelationsContent');
            var badge = find('suggestedRelationsBadge');
            if (!panel || !content) return;
            var empty = find('relationshipReviewAnalysisEmpty');
            if (empty) empty.hidden = provisionalRelations.length > 0;

            if (provisionalRelations.length === 0) {
                panel.style.display = 'none';
                content.innerHTML = '';
                if (badge) badge.textContent = '0';
                return;
            }

            if (badge) badge.textContent = provisionalRelations.length;

            content.innerHTML = suggestionsHtml(provisionalRelations);
            panel.style.display = '';

            // The Git adapter owns Undo commands and reinstalls them on restored rows.
            onRendered();
        }

        return {renderSuggestedRelations, refreshSuggestedRelationsBulkActions};
    }

    // Only the application shell installs the legacy command names. The Git adapter
    // can replace them without changing panel rendering or the saved draft.
    function installCommands(target, {translate:t, escapeHtml, isGermanLocale, browse, find, readRelations,
            captureContext = () => window.TaxonomyApiClient.captureContext(),
            proposals = () => window.TaxonomyProposalsApi,
            hypotheses = () => window.TaxonomyHypothesesApi}) {
        /**
         * Accept a single hypothesis: create proposal and auto-accept.
         */
        function acceptHypothesis(idx) {
            var h = readRelations()?.[idx];
            if (!h) return;
            var row = find('suggested-row-' + idx);
            if (row) row.style.opacity = '0.5';

            var isCurrent = captureContext();
            return proposals().fromHypothesis({
                sourceCode: h.sourceCode,
                targetCode: h.targetCode,
                relationType: h.relationType,
                confidence: h.confidence,
                rationale: h.reasoning
            }).then(async function (response) {
                if (response.status === 409) {
                    await response.text();
                    if (!isCurrent()) return;
                    if (row) { row.classList.add('table-info'); row.style.opacity = '1'; }
                    var actions = row && row.querySelector('td:last-child');
                    if (actions) actions.innerHTML = '<span class="badge bg-info">' + escapeHtml(t('scoring.badge.already.exists')) + '</span>';
                    browse().showStatus('info', t('analyze.proposal.exists', h.sourceCode, h.targetCode));
                    return;
                }
                if (!response.ok) throw new Error('HTTP ' + response.status);
                var proposal = await response.json();
                if (!isCurrent()) return;
                if (!proposal || !proposal.id) throw new Error('Proposal identity is missing');
                var accepted = await proposals().review(proposal.id, 'accept');
                await accepted.text();
                if (!isCurrent()) return;
                if (!accepted.ok) throw new Error('HTTP ' + accepted.status);
                var pending = accepted.status === 202;
                if (row) { row.classList.add(pending ? 'table-warning' : 'table-success'); row.style.opacity = '1'; }
                var actions = row && row.querySelector('td:last-child');
                if (pending) {
                    var message = isGermanLocale() ? 'Git-Entscheidung gespeichert; die lesbare Projektion muss noch wiederhergestellt werden.'
                        : 'Git decision recorded; the readable projection still requires recovery.';
                    if (actions) actions.textContent = message;
                    browse().showStatus('warning', message);
                } else {
                    if (actions) actions.innerHTML = '<span class="badge bg-success">' + escapeHtml(t('scoring.badge.accepted')) + '</span>';
                    browse().showStatus('success', t('scoring.relation.accepted', h.sourceCode, h.targetCode));
                }
            }).catch(function (err) {
                if (!isCurrent() || err.code === 'ABORTED') return;
                if (row) row.style.opacity = '1';
                browse().showStatus('danger', t('scoring.relation.accept.failed', err.message));
            });
        }

        /**
         * Dismiss a hypothesis (just hides the row — no server action needed).
         */
        function rejectHypothesis(idx) {
            var row = find('suggested-row-' + idx);
            if (row) { row.classList.add('table-danger'); row.style.opacity = '0.4'; }
            var actions = row && row.querySelector('td:last-child');
            if (actions) actions.innerHTML = '<span class="badge bg-secondary">' + escapeHtml(t('scoring.badge.dismissed')) + '</span>';
        }

        /**
         * Apply a hypothesis for the current analysis session only.
         * Marks the hypothesis as "applied in current analysis" without permanently
         * accepting it. The relationship is used in the current Architecture View
         * and exports but is not persisted as a TaxonomyRelation.
         */
        function applyForSession(idx) {
            var h = readRelations()?.[idx];
            if (!h) return;
            var row = find('suggested-row-' + idx);

            // Mark as applied in current analysis via API
            if (h.hypothesisId) {
                hypotheses().applyForSession(h.hypothesisId)
                    .catch(function () { /* best effort */ });
            }

            // Mark in UI
            if (row) { row.classList.add('table-info'); }
            var actions = row && row.querySelector('td:last-child');
            if (actions) actions.innerHTML = '<span class="badge bg-info">' + escapeHtml(t('scoring.badge.session.only')) + '</span>';
            h.appliedInCurrentAnalysis = true;
            browse().showStatus('info', '📌 Applied for this session: ' + h.sourceCode + ' → ' + h.targetCode);
        }

        /**
         * Accept all hypotheses with confidence >= 80%.
         */
        function acceptAllHighConfidence() {
            var relations = readRelations();
            if (!relations) return;
            relations.forEach(function (h, idx) {
                if (h.confidence >= highConfidence) {
                    target._acceptHypothesis(idx);
                }
            });
        }

        target._acceptHypothesis = acceptHypothesis;
        target._rejectHypothesis = rejectHypothesis;
        target._applyForSession = applyForSession;
        target._acceptAllHighConfidence = acceptAllHighConfidence;
    }

    function create(options) {
        const settings = {
            readRelations: () => window._currentProvisionalRelations,
            writeRelations: relations => { window._currentProvisionalRelations = relations; },
            ...options
        };
        return {...createPanel(settings), installHypothesisCommands: (target = window) => installCommands(target, settings)};
    }

    window.TaxonomyAssessmentRelations = Object.freeze({create, createRenderer});
}());

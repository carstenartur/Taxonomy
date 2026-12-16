/* Score labels, tree updates and controls for a single analysis surface. */
'use strict';
window.TaxonomyScoreView = Object.freeze({
    create({state:S, browse:B, translate:t, scores, isGermanLocale}) {
        const {isProductScore, scoreText} = window.TaxonomyScoreState;
        const {productRelevancePending, productWeightUnknown} = scores;

        function scoreLabel(code, effective, raw, detail) {
            if (isProductScore(detail)) {
                if (productRelevancePending(detail)) {
                    return isGermanLocale()
                        ? 'Eignung ' + scoreText(raw) + '% · effektive Relevanz ausstehend'
                        : 'Suitability ' + scoreText(raw) + '% · effective relevance pending';
                }
                if (productWeightUnknown(detail)) {
                    return isGermanLocale()
                        ? 'Eignung ' + scoreText(raw) + '% · effektive Relevanz offen (Familienbewertung fehlt)'
                        : 'Suitability ' + scoreText(raw) + '% · effective relevance unknown (family score missing)';
                }
                return isGermanLocale()
                    ? 'Eignung ' + scoreText(raw) + '% · effektiv ' + scoreText(effective) + '/100'
                    : 'Suitability ' + scoreText(raw) + '% · effective ' + scoreText(effective) + '/100';
            }
            return scoreText(effective) + '%';
        }

        function scoreAriaLabel(code, effective, raw, detail) {
            if (isProductScore(detail)) {
                if (productRelevancePending(detail)) {
                    return isGermanLocale()
                        ? 'Produkteignung: ' + scoreText(raw) + ' Prozent, effektive Relevanz ausstehend'
                        : 'Product suitability: ' + scoreText(raw) + ' percent, effective relevance pending';
                }
                if (productWeightUnknown(detail)) {
                    return scoreLabel(code, effective, raw, detail);
                }
                return isGermanLocale()
                    ? 'Produkteignung: ' + scoreText(raw)
                        + ' Prozent, effektive Relevanz: ' + scoreText(effective) + ' von 100'
                    : 'Product suitability: ' + scoreText(raw)
                        + ' percent, effective relevance: ' + scoreText(effective) + ' of 100';
            }
            return isGermanLocale()
                ? 'Bewertung: ' + scoreText(effective) + ' Prozent'
                : 'Score: ' + scoreText(effective) + ' percent';
        }

        function refreshScoreStatistics() {
            var statistics = window.TaxonomyResultStatistics;
            if (statistics && typeof statistics.refresh === 'function') statistics.refresh();
            window.TaxonomyRequirementEvidence?.refresh();
        }

        function describeScore(code, effective) {
            var detail = (S.currentScoreDetails || {})[code];
            var raw = (S.currentRawScores || {})[code] ?? effective;
            return {
                visible: Number.isFinite(effective) && (effective > 0 || isProductScore(detail)),
                label: scoreLabel(code, effective, raw, detail),
                ariaLabel: scoreAriaLabel(code, effective, raw, detail),
                tooltip: t(isProductScore(detail)
                    ? 'scoring.score.tooltip.product' : 'scoring.score.tooltip.relevance')
            };
        }

        function scoresChanged() {
            B().refreshAnalysisDuration?.();
            refreshScoreStatistics();
        }

        function renderChanges(changed) {
            if (!changed.length) return;
            if (scoreUpdatesRequireRender() || changed.some(code => !Object.prototype.hasOwnProperty.call(S.currentScores, code))) {
                B().renderView(S.taxonomyData, S.currentScores);
                return;
            }
            withScoreNodeUpdates(() => {
                for (const code of changed) {
                    applyScoreToNode(code, S.currentScores[code], S.currentReasons[code],
                        S.currentScoreDetails[code], S.currentRawScores[code], true);
                }
            });
            B().refreshContainerSummaries?.(S.currentScores);
        }

        function showInteractiveTree() {
            document.getElementById('businessText').classList.remove('stale-results');

            // Render the tree without scores; mark all expandable nodes as unevaluated
            B().renderView(S.taxonomyData, null);
            document.querySelectorAll('.tax-node, .tax-container').forEach(function (el) {
                if (el.querySelector(':scope > .tax-children')) {
                    el.classList.add('tax-has-unevaluated');
                }
            });

            B().showStatus('info', t('analyze.interactive.info'));
        }

        function setAnalyzing(on) {
            const btn = document.getElementById('analyzeBtn');
            if (!btn) { return; }

            let spinner = document.getElementById('analyzeSpinner');
            if (!spinner) {
                spinner = document.createElement('span');
                spinner.id = 'analyzeSpinner';
                spinner.className = 'spinner-border spinner-border-sm me-1';
                spinner.setAttribute('role', 'status');
                spinner.setAttribute('aria-hidden', 'true');
            }

            btn.disabled = on || window.TaxonomyStartupProgress?.analysisReady() === false;
            spinner.classList.toggle('d-none', !on);
            const label = on ? t('scoring.analyzing') : t('scoring.analyze.btn');
            btn.replaceChildren(spinner, document.createTextNode(' ' + label));
        }

        function withScoreNodeUpdates(update) {
            if (B().withTreeUpdateBatch) return B().withTreeUpdateBatch(update);
            return update();
        }

        function scoreUpdatesRequireRender() {
            return B().isRelevanceFilterActive?.() || S.currentView && S.currentView !== 'list' && S.currentView !== 'tabs';
        }

        function scoreViewEvidence() {
            var scores = S.currentScores || {}, raw = S.currentRawScores || {}, reasons = S.currentReasons || {};
            var codes = new Set(Object.keys(scores).concat(Object.keys(raw), Object.keys(reasons)));
            return JSON.stringify(Array.from(codes).sort().map(function (code) {
                return [code, scores[code], raw[code], describeScore(code, scores[code]).label, reasons[code]];
            }));
        }

        function syncVisibleScoreNodes(previousEvidence) {
            if (scoreUpdatesRequireRender()) {
                if (previousEvidence !== scoreViewEvidence()) B().renderView(S.taxonomyData, S.currentScores);
                // Root clarification coverage can change without new scores or reasons.
                else if (B().refreshContainerSummaries) B().refreshContainerSummaries(S.currentScores);
                refreshScoreStatistics();
                return;
            }
            // Reconcile terminal evidence without rebuilding the tree or losing focus/scroll.
            withScoreNodeUpdates(function () {
                document.querySelectorAll('.tax-node[data-code], [data-taxonomy-container]').forEach(function (node) {
                    var code = node.getAttribute('data-code') || node.getAttribute('data-taxonomy-container');
                    applyScoreToNode(code, (S.currentScores || {})[code],
                        (S.currentReasons || {})[code], (S.currentScoreDetails || {})[code],
                        (S.currentRawScores || {})[code], true);
                });
            });
            if (B().refreshContainerSummaries) B().refreshContainerSummaries(S.currentScores);
            refreshScoreStatistics();
        }

        function renderedScoreNode(code, scores) {
            return B().ensureNodeRendered(code, scores, true)
                || (B().findRenderedNode && B().findRenderedNode(code))
                || document.querySelector('.tax-node[data-code="' + CSS.escape(code) + '"]')
                || document.querySelector('[data-taxonomy-container="' + CSS.escape(code) + '"]');
        }

        /** Apply a score (and optional reason) to a node already in the DOM without re-rendering. */
        function applyScoreToNode(code, pct, reason, detail, rawScore, deferContainerRefresh) {
            if (!deferContainerRefresh && B().refreshContainerSummaries) {
                B().refreshContainerSummaries(S.currentScores);
            }
            const el = renderedScoreNode(code, S.currentScores);
            if (!el) return;
            // Remove evaluating animation
            el.classList.remove('tax-evaluating');

            if (el.getAttribute('data-taxonomy-container')) { return; }

            const header = el.querySelector(':scope > .tax-node-header');
            if (!header) return;

            var raw = rawScore === undefined
                ? ((S.currentRawScores || {})[code] ?? pct) : rawScore;
            var scoreDetail = detail || (S.currentScoreDetails || {})[code];
            // Highlight comparable relevance only; pending suitability is not global relevance.
            window.TaxonomyMatchScale.apply(header, pct);

            if (Number.isFinite(pct) || isProductScore(scoreDetail)) {
                let badge = header.querySelector('.tax-pct');
                if (!badge) {
                    badge = document.createElement('span');
                    badge.className = 'tax-pct';
                    badge.id = header.id + '-score';
                    header.appendChild(document.createTextNode(' '));
                    header.appendChild(badge);
                }
                badge.textContent = scoreLabel(code, pct, raw, scoreDetail);
                badge.title = isProductScore(scoreDetail)
                    ? t('scoring.score.tooltip.product')
                    : t('scoring.score.tooltip.relevance');

                // Add/update reason icon
                if (reason) {
                    let reasonIcon = header.querySelector('.tax-reason-icon');
                    if (!reasonIcon) {
                        reasonIcon = document.createElement('span');
                        reasonIcon.className = 'tax-reason-icon';
                        header.appendChild(reasonIcon);
                    }
                    reasonIcon.textContent = '💬';
                    reasonIcon.title = reason;
                }
            } else {
                // Missing evidence remains unassessed; a recorded zero keeps its badge.
                var previousBadge = header.querySelector('.tax-pct');
                if (previousBadge) previousBadge.remove();
                const previousReason = header.querySelector('.tax-reason-icon');
                if (previousReason) previousReason.remove();
            }

            if (Number.isFinite(pct) && pct > 0) {
                expandRenderedAncestors(el, S.currentScores);
            }

            // Keep the visible score in the header's name and its explanation in
            // the associated description, without renaming descendants or definitions.
            var rawForAria = rawScore === undefined
                ? ((S.currentRawScores || {})[code] ?? pct) : rawScore;
            var detailForAria = detail || (S.currentScoreDetails || {})[code];
            if (Number.isFinite(pct) || isProductScore(detailForAria)) {
                header.dataset.scoreDescription = scoreAriaLabel(code, pct, rawForAria, detailForAria);
            } else { delete header.dataset.scoreDescription; }
            window.TaxonomyUtils.syncTreeItemAccessibility?.(header);
        }

        function expandRenderedNode(el, scores, userInitiated) {
            if (B().setNodeExpanded) {
                B().setNodeExpanded(el, true, !userInitiated);
                return;
            }
            const children = el.querySelector(':scope > .tax-children');
            if (children) {
                B().materializeChildren(el, scores);
                children.style.display = '';
                const toggle = el.querySelector(':scope > .tax-node-header > .tax-toggle');
                if (toggle) toggle.textContent = '▼';
                el.querySelector(':scope > .tax-node-header')?.setAttribute('aria-expanded', 'true');
            }
        }

        function expandRenderedAncestors(el, scores, userInitiated) {
            let parent = el.parentElement;
            while (parent) {
                if (parent.classList.contains('tax-children')) {
                    const pNode = parent.parentElement;
                    if (pNode) expandRenderedNode(pNode, scores, userInitiated);
                }
                parent = parent.parentElement;
            }
        }

        /** Expand a catalogue node or subtaxonomy group and all of its ancestors. */
        function expandNodeByCode(code, userInitiated) {
            const el = userInitiated ? B().ensureNodeRendered(code, S.currentScores)
                : renderedScoreNode(code, S.currentScores);
            if (!el) return;
            expandRenderedNode(el, S.currentScores, userInitiated);
            expandRenderedAncestors(el, S.currentScores, userInitiated);
        }

        /** Add a pulsing CSS class to indicate a node is currently being evaluated. */
        function markNodeAsEvaluating(code) {
            const el = renderedScoreNode(code, S.currentScores);
            if (el) el.classList.add('tax-evaluating');
        }

        /** Reveal assessed positive paths without opening every positive node's unassessed children. */
        function expandMatched(scores) {
            Object.entries(scores).forEach(([code, pct]) => {
                if (pct > 0) {
                    const el = renderedScoreNode(code, scores);
                    if (!el) return;
                    expandRenderedAncestors(el, scores);
                }
            });
            highlightScoringPaths(scores);
        }

        /**
         * Highlight the scoring path from root through intermediate nodes to
         * scored leaves.  Any ancestor of a scored node that itself has a score
         * receives the CSS class {@code tax-scoring-path}, which renders a
         * coloured left-border so readers can trace the hierarchical narrowing.
         */
        function highlightScoringPaths(scores) {
            // Remove previous highlights
            document.querySelectorAll('.tax-scoring-path').forEach(function (el) {
                el.classList.remove('tax-scoring-path');
            });
            if (!scores) return;

            // Build a local index of taxonomy nodes by data-code to avoid
            // repeated global querySelector calls per scored entry.
            var codeToNode = {};
            document.querySelectorAll('.tax-node[data-code]').forEach(function (node) {
                var code = node.dataset.code;
                if (code) {
                    codeToNode[code] = node;
                }
            });

            // For every scored leaf (code containing '-'), walk up to root and
            // mark each ancestor that also carries a score.
            Object.entries(scores).forEach(function (entry) {
                var code = entry[0];
                var pct  = entry[1];
                if (pct <= 0 || !code.includes('-')) return;

                var el = codeToNode[code];
                if (!el) return;

                var parent = el.parentElement;
                while (parent) {
                    if (parent.classList.contains('tax-node')) {
                        var parentCode = parent.dataset.code;
                        if (parentCode && scores[parentCode] > 0) {
                            parent.classList.add('tax-scoring-path');
                        }
                    }
                    parent = parent.parentElement;
                }
            });
        }

        function showLeafJustificationModal(nodeCode, justification) {
            const modal = document.getElementById('leafJustificationModal');
            const titleEl = document.getElementById('leafJustificationModalTitle');
            const bodyEl = document.getElementById('leafJustificationModalBody');
            if (!modal || !titleEl || !bodyEl) return;
            titleEl.textContent = t('scoring.justification.title', nodeCode);
            bodyEl.textContent = justification;
            bodyEl.setAttribute('data-modal-loaded', 'true');
            const bsModal = new bootstrap.Modal(modal);
            bsModal.show();
        }

        return Object.freeze({
            field: () => document.getElementById('businessText'),
            requirement: () => document.getElementById('businessText').value.trim(),
            provider: () => document.getElementById('providerSelect')?.value || '',
            includeArchitecture: () => document.getElementById('includeArchitectureView').checked,
            setAnalyzing, showInteractiveTree, scoresChanged, renderChanges, scoreLabel, describeScore,
            scoreViewEvidence, syncVisibleScoreNodes, applyScoreToNode, markNodeAsEvaluating,
            expandMatched, highlightScoringPaths, expandNodeByCode, showLeafJustificationModal
        });
    }
});

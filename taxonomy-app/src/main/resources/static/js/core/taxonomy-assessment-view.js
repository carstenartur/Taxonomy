/* Assessment rendering for the architecture panel and the filtered taxonomy summary. */
(function () {
    'use strict';

    /** Returns a Bootstrap badge color class for a NodeOrigin or RelationOrigin enum name. */
    function originBadgeColor(origin) {
        if (!origin) return 'light';
        switch (origin) {
            case 'FRAGMENT_PROPOSAL':
            case 'CONDITIONAL_CONTRIBUTION': return 'warning';
            case 'DIRECT_SCORED': return 'success';
            case 'TRACE_INTERMEDIATE': return 'secondary';
            case 'PROPAGATED': return 'info';
            case 'SEED_CONTEXT': return 'warning';
            case 'ENRICHED_LEAF': return 'primary';
            case 'IMPACT_PROMOTED': return 'danger';
            case 'TAXONOMY_SEED': return 'warning';
            case 'PROPAGATED_TRACE': return 'secondary';
            case 'IMPACT_DERIVED': return 'danger';
            case 'SUGGESTED_CANDIDATE': return 'info';
            case 'LLM_SUPPORTED': return 'primary';
            default: return 'light';
        }
    }

    function architectureEmptyReason(status) {
        switch (status) {
        case 'PARTIAL': return 'impactmap.empty.partial';
        case 'CANCELLED': return 'impactmap.empty.cancelled';
        case 'ERROR':
        case 'FAILED': return 'impactmap.empty.failed';
        case 'IN_PROGRESS': return 'impactmap.empty.running';
        default: return 'impactmap.empty.assessments';
        }
    }

    // Both surfaces consume the same projected model and score formatting.
    // Markup generation has no dependency on the active page or mutable analysis state.
    function createRenderer({translate:t, escapeHtml, scoreText, architectureTitleWithOriginal, projection,
            responsibleUnit = assignment => window.TaxonomyResponsibilityDisplay?.unit(assignment)}) {
        function catalogueOriginDetails(origin) {
            if (!origin) return '';
            const lines = ['source', 'reference', 'edition'].filter(field => origin[field]).map(field =>
                '<dt>' + escapeHtml(t('catalogue.origin.' + field)) + '</dt><dd class="text-break">'
                + escapeHtml(origin[field]) + '</dd>').join('');
            return lines ? '<details><summary>' + escapeHtml(t('catalogue.origin.title'))
                + '</summary><dl>' + lines + '</dl></details>' : '';
        }

        function recordedScore(item, relevance = item.relevance) {
            return item.relevanceUnrecorded ? t('graph.evidence.notRecorded') : scoreText(relevance * 100) + '%';
        }

        function renderElementsTable(elems, hotspotCodes, {layerConfig}) {
            var tbl = '';
            tbl += '<div class="table-responsive"><table class="table table-sm table-bordered small mb-2">';
            const columns = ['analyze.table.code','analyze.table.title','archview.col.scoring.path','analyze.table.sheet',
                'analyze.table.relevance','archview.col.llm.score','archview.col.origin','archview.col.impact'];
            tbl += '<thead><tr>' + columns.map(key => '<th>' + escapeHtml(t(key)) + '</th>').join('') + '</tr></thead><tbody>';
            elems.forEach(function(e) {
                var rowClass = e.selectedForImpact ? 'table-warning' : (e.anchor ? 'table-success' : '');
                var sheetCfg = layerConfig[e.taxonomySheet];
                var sheetLabel = sheetCfg ? sheetCfg.label : (e.taxonomySheet || '');
                var pathLabel = e.scoringPath || e.hierarchyPath || e.nodeCode;
                var originKey = e.origin ? 'node.origin.' + e.origin.replace(/_/g, '.').toLowerCase() : '';
                var originLabel = originKey ? t(originKey) : (e.includedBecause || '');
                var originBadge = e.origin ? '<span class="badge bg-' + originBadgeColor(e.origin) + ' text-dark">' + escapeHtml(originLabel) + '</span>' : escapeHtml(e.includedBecause || '');
                tbl += '<tr class="' + rowClass + '"' +
                    (e.presenceReason ? ' title="' + escapeHtml(e.presenceReason) + '"' : '') + '>' +
                    '<td>' + escapeHtml(e.nodeCode) + '</td>' +
                    '<td>' + escapeHtml(e.title || '') + responsibilityLabel(e) + catalogueOriginDetails(e.catalogueOrigin) + '</td>' +
                    '<td class="text-muted small">' + escapeHtml(pathLabel) + '</td>' +
                    '<td>' + escapeHtml(sheetLabel) + '</td>' +
                    '<td>' + (e.effectiveAssessment === null ? '—' : escapeHtml(scoreText(e.effectiveAssessment)) + '%') + '</td>' +
                    '<td>' + escapeHtml(String(e.rawAssessment ?? '—')) + '</td>' +
                    '<td>' + originBadge + '</td>' +
                    '<td>' + (e.selectedForImpact ? '🎯' : '') +
                    (e.anchor ? ' ★' : '') +
                    (hotspotCodes.has(e.nodeCode) ? ' ⚠️' : '') + '</td>' +
                    '</tr>';
            });
            tbl += '</tbody></table></div>';
            return tbl;
        }

        function responsibilityLabel(element) {
            const assignment = element.responsibility;
            if (!assignment?.name) return '';
            const unit = responsibleUnit(assignment);
            return '<span class="taxonomy-responsibility-label ms-1" style="--responsible-unit-color:' + (unit?.color || 'currentColor')
                + '" title="' + escapeHtml(t('responsibility.source', assignment.sourceId)) + '">'
                + escapeHtml(t('views.diagram.responsibleUnit', assignment.name)) + '</span>';
        }

        /**
         * Renders a single swimlane node (used by both flat and containment rendering).
         */
        function renderSwimNode(el, hotspotCodes, hotspotReasons) {
            var score = escapeHtml(recordedScore(el));
            var nodeClasses = 'impact-node';
            if (el.anchor) nodeClasses += ' impact-node-anchor';
            if (hotspotCodes.has(el.nodeCode)) nodeClasses += ' impact-node-hotspot';
            var opacity = el.relevanceUnrecorded ? 1 : 0.6 + (el.relevance * 0.4);
            var titleParts = el.nodeCode + ' ' + architectureTitleWithOriginal(el) + ' — ' + el.includedBecause;
            if (hotspotCodes.has(el.nodeCode)) {
                titleParts += ' | ⚠️ ' + hotspotReasons[el.nodeCode];
            }
            var h = '<span class="' + nodeClasses + '" style="opacity:' + opacity.toFixed(2) + '"' +
                ' title="' + escapeHtml(titleParts) + '">';
            if (el.title) {
                h += '<strong>' + escapeHtml(el.title.substring(0, 40)) + '</strong>';
                h += ' <span class="impact-node-code">' + escapeHtml(el.nodeCode) + '</span>';
            } else {
                h += escapeHtml(el.nodeCode);
            }
            if (el.anchor) {
                h += ' <span class="impact-badge">★ ' + score + '</span>';
            } else {
                h += ' <span class="impact-badge">' + score + '</span>';
            }
            if (hotspotCodes.has(el.nodeCode)) {
                h += ' <span class="impact-badge impact-badge-hotspot">⚠️ ' +
                    escapeHtml(hotspotReasons[el.nodeCode].substring(0, 40)) + '</span>';
            }
            if (el.origin === 'CONDITIONAL_CONTRIBUTION' || el.origin === 'FRAGMENT_PROPOSAL') {
                h += ' <span class="badge bg-warning text-dark">' + escapeHtml(t('node.origin.' + el.origin.replace(/_/g, '.').toLowerCase())) + '</span>';
            }
            h += responsibilityLabel(el) + '</span>';
            return h;
        }

        function renderSwimlaneRelations({incoming, outgoing}) {
            function labels(types, arrow) {
                return Array.from(types, type =>
                    '<span class="impact-edge-label">' + arrow + ' ' + escapeHtml(type) + '</span>');
            }
            const captions = labels(incoming, '↓').concat(labels(outgoing, '↑'));
            return captions.length ? '<div class="impact-edge">' + captions.join(' ') + '</div>' : '';
        }

        function displayArchitectureNote(note) {
            switch (note) {
            case 'Review the stated conditions before selecting any conditional component proposal.':
                return t('impactmap.note.conditional');
            case 'Requirement-scoped relation proposals; not accepted into the active architecture. Confidence has not been calibrated.':
                return t('impactmap.note.proposals');
            case 'No verified required relationships available; no score-product or catalogue-seed fallback was used.':
                return t('impactmap.note.noRelations');
            case 'RELATION_SEARCH_PARTIAL: see the analysis report for unassessed work, questions and budget limits.':
                return t('impactmap.note.partial');
            default: return note;
            }
        }

        function architectureEvidenceHtml(view, compact, reportHtml) {
            let html = reportHtml;
            if (Array.isArray(view.notes) && view.notes.length) {
                var notes = view.notes.map(note => escapeHtml(displayArchitectureNote(note))).join('<br>');
                html += compact ? '<details class="small mb-2"><summary>' + escapeHtml(t('impactmap.empty.notes'))
                        + '</summary><div>' + notes + '</div></details>'
                    : '<div class="alert alert-info py-1 px-2 small mb-2">' + notes + '</div>';
            }
            return html;
        }

        // The impact, trace and seed tables differ only in presentation and one optional column.
        const relationTables = {
            impact: {name:'impact', columns:'impact', row:'table-info', badge:'primary',
                reason:'archview.col.derivation', extra:'archview.col.confidence',
                value:r => r.confidence ? (r.confidence * 100).toFixed(0) + '%' : ''},
            trace: {name:'trace', columns:'trace', row:'', badge:'secondary',
                reason:'archview.trace.col.reason', extra:'archview.trace.col.hops', value:r => String(r.hopDistance ?? '')},
            seed: {name:'seed', columns:'trace', row:'table-warning', badge:'warning text-dark',
                reason:'archview.trace.col.reason', collapsed:true}
        };

        function renderRelationshipTable(rows, profile) {
            if (!rows.length) return '';
            const heading = t('archview.' + profile.name + '.relations.title')
                + ' <span class="badge bg-' + profile.badge + '">' + rows.length + '</span>';
            let html = profile.collapsed ? '<details class="mt-2"><summary class="small text-muted">' + heading + '</summary>'
                : '<h6 class="mb-1">' + heading + '</h6>';
            const style = profile.columns === 'impact' ? 'table-bordered small mb-2' : 'table-hover proposal-table mb-0';
            const column = key => 'archview.' + profile.columns + '.col.' + key;
            const columns = [column('source'), null, column('target'), column('type'), column('relevance')];
            if (profile.extra) columns.push(profile.extra);
            columns.push('archview.col.origin', profile.reason);
            html += '<div class="table-responsive"><table class="table table-sm ' + style + '"><thead><tr>'
                + columns.map(key => '<th>' + (key ? escapeHtml(t(key)) : '→') + '</th>').join('') + '</tr></thead><tbody>';
            for (const r of rows) {
                const origin = r.origin ? '<span class="badge bg-' + originBadgeColor(r.origin) + ' text-dark">'
                    + escapeHtml(t('relation.origin.' + r.origin.replace(/_/g, '.').toLowerCase())) + '</span>' : '';
                const relevance = recordedScore(r, r.propagatedRelevance);
                html += (profile.row ? '<tr class="' + profile.row + '">' : '<tr>')
                    + '<td>' + escapeHtml(r.sourceCode) + '</td><td>→</td><td>' + escapeHtml(r.targetCode) + '</td>'
                    + '<td>' + escapeHtml(r.relationType) + '</td><td>' + escapeHtml(relevance) + '</td>'
                    + (profile.extra ? '<td>' + escapeHtml(profile.value(r)) + '</td>' : '')
                    + '<td>' + origin + '</td><td class="small text-muted">' + escapeHtml(r.includedBecause) + '</td></tr>';
            }
            return html + '</tbody></table></div>' + (profile.collapsed ? '</details>' : '');
        }

        function renderArchitectureTables(model, hotspotCodes) {
            const rows = {impact:[], trace:[], seed:[]};
            for (const r of model.relationships) {
                if (Object.prototype.hasOwnProperty.call(rows, r.relationCategory)) rows[r.relationCategory].push(r);
            }
            function section(name, selected, groups) {
                const count = groups.reduce((sum, group) => sum + rows[group].length, 0);
                if (!selected.length && !count) return '';
                let html = name === 'impact' ? '<details class="impact-details" open><summary>🎯 '
                    : '<details class="impact-details mt-2"><summary>🔍 ';
                html += t('archview.section.' + name) + ': ' + selected.length + ' ' + t('archview.section.elements')
                    + ', ' + count + ' ' + t('archview.section.relations') + '</summary>';
                if (selected.length) {
                    html += '<h6 class="mb-1 mt-2">' + t('archview.' + name + '.elements.title') + '</h6>'
                        + renderElementsTable(selected, hotspotCodes, model);
                }
                for (const group of groups) html += renderRelationshipTable(rows[group], relationTables[group]);
                return html + '</details>';
            }
            return section('impact', model.elements.filter(e => e.selectedForImpact), ['impact'])
                + section('trace', model.elements.filter(e => !e.selectedForImpact), ['trace', 'seed']);
        }

        function renderImpactSummary(view, {anchors, elements, relationships, layers, byCode}, hotspotCodes, savedEvidence) {
            let html = '';

            // ── View title + legend (generated from the active policy) ──
            if (view.viewTitle) {
                html += '<div class="archview-header mb-2">';
                html += '<h6 class="archview-title mb-1">' + escapeHtml(t(view.viewTitle)) + '</h6>';
                if (view.viewDescription) {
                    html += '<p class="archview-description text-muted small mb-1">' + escapeHtml(t(view.viewDescription)) + '</p>';
                }
                if (view.activeRules && view.activeRules.length > 0) {
                    html += '<div class="archview-legend small">';
                    view.activeRules.forEach(function (rule) {
                        html += '<span class="badge bg-light text-dark border me-1 mb-1">' + escapeHtml(t(rule)) + '</span>';
                    });
                    html += '</div>';
                }
                html += '</div>';
            }

            html += savedEvidence;

            // ── Part 1: Impact Summary Bar ──
            html += '<div class="impact-summary-bar">';
            html += '<span class="impact-kpi">🎯 ' + anchors.length + ' ' + t('archview.kpi.direct.matches') + '</span>';
            html += '<span class="impact-kpi">📦 ' + elements.length + ' ' + t('archview.kpi.affected.elements') + '</span>';
            html += '<span class="impact-kpi">🔗 ' + relationships.length + ' ' + t('archview.kpi.relations') + '</span>';
            html += '<span class="impact-kpi">🏗️ ' + layers.length + ' ' + t('archview.kpi.layers') + '</span>';
            if (hotspotCodes.size > 0) {
                const names = Array.from(hotspotCodes, code => byCode.get(code)?.title || code);
                html += '<span class="impact-kpi impact-kpi-hotspot">⚠️ '
                    + escapeHtml(t('archview.hotspot.names', names.join(', '))) + '</span>';
            }
            html += '</div>';

            return html;
        }

        function renderImpactLayers(model, {hotspotCodes, hotspotReasons}, containment) {
            if (!model.elements.length) return '';
            const lanes = projection().swimlanes(model, {containment, translate:t});
            let html = '';

            // Toggle buttons
            html += '<div class="impact-graph-toggle">';
            html += '<button type="button" class="btn btn-sm btn-primary impact-view-btn" aria-pressed="true" aria-controls="impactGraphView" data-mode="graph">🔗 ' + escapeHtml(t('scoring.ui.network')) + '</button>';
            html += '<button type="button" class="btn btn-sm btn-outline-secondary impact-view-btn" aria-pressed="false" aria-controls="impactSwimView" data-mode="swimlane">🏗️ ' + escapeHtml(t('scoring.ui.layers')) + '</button>';
            html += '</div>';

            // Graph container (shown by default)
            html += '<div id="impactGraphView"></div>';

            // Swimlane fallback (hidden by default)
            html += '<div id="impactSwimView" style="display:none;">';
            html += '<div class="impact-map">';

            for (const lane of lanes) {
                const {config:cfg, count} = lane;
                html += renderSwimlaneRelations(lane);
                html += '<div class="impact-swimlane ' + cfg.cls + '">';
                html += '<div class="impact-swimlane-title">' + cfg.icon + ' ' + escapeHtml(cfg.label) +
                    ' <span class="badge bg-secondary" style="font-size:0.7rem;">' + count + '</span></div>';

                html += '<div class="impact-swimlane-nodes">';
                for (const {element:el, children} of lane.groups) {
                    if (children.length) {
                        html += '<div class="impact-container">';
                        html += '<div class="impact-container-label">' + escapeHtml(el.title || el.nodeCode) +
                            ' <span class="impact-node-code">' + escapeHtml(el.nodeCode) + '</span>' + responsibilityLabel(el) + '</div>';
                        html += '<div class="impact-container-children">';
                        for (const child of children) html += renderSwimNode(child, hotspotCodes, hotspotReasons);
                        html += '</div></div>';
                    } else {
                        html += renderSwimNode(el, hotspotCodes, hotspotReasons);
                    }
                }
                html += '</div></div>';
            }
            html += '</div>';
            html += '</div>'; // end impactSwimView
            return html;
        }

        function summaryHtml({elements:displayElements, anchors:displayAnchors, relationships:displayRelationships, layers}, requirement) {
            var html = '<div class="summary-view">';
            html += '<div class="summary-header">📋 ' + escapeHtml(t('scoring.ui.summary')) + '</div>';
            if (requirement) {
                html += '<div class="summary-requirement">"' + escapeHtml(requirement.substring(0, 200)) +
                    (requirement.length > 200 ? '…' : '') + '"</div>';
            }

            for (const {config:cfg, elements} of layers) {
                html += '<div class="summary-layer ' + cfg.cls + '">';
                html += '<div class="summary-layer-title">' + cfg.icon + ' ' + escapeHtml(cfg.label) +
                    ' <span class="badge bg-secondary" style="font-size:0.7rem;">' + elements.length + '</span></div>';

                elements.slice().sort((a, b) => b.relevance - a.relevance).forEach(function (el) {
                    var score = recordedScore(el);
                    if (el.origin === 'FRAGMENT_PROPOSAL') score = t('node.origin.fragment.proposal');
                    // Use full hierarchy path from backend (e.g. "CP > CP-1000 > CP-1023")
                    var path = el.hierarchyPath || el.nodeCode;
                    var titleParts = [path, architectureTitleWithOriginal(el), el.includedBecause]
                        .filter(function (p) { return p.length > 0; });
                    html += '<button type="button" class="summary-layer-element" aria-pressed="false" aria-controls="summarySelectionDetails" data-code="' + escapeHtml(el.nodeCode) +
                        '" title="' + escapeHtml(titleParts.join(' — ')) + '">';
                    html += escapeHtml(el.nodeCode);
                    if (el.title) html += ' \u2013 ' + escapeHtml(el.title.substring(0, 50));
                    html += ' <span class="summary-pct">[' + escapeHtml(score) + ']</span>';
                    if (el.anchor) html += ' ★';
                    html += '</button>';
                });

                html += '</div>';
            }

            if (displayRelationships.length) {
                html += '<div class="table-responsive"><table class="table table-sm small caption-top summary-relations">';
                html += '<caption>' + escapeHtml(t('scoring.ui.summary.relationships')) + '</caption><thead><tr>';
                ['scoring.ui.source', 'scoring.ui.type', 'scoring.ui.target'].forEach(function (key) {
                    html += '<th scope="col">' + escapeHtml(t(key)) + '</th>';
                });
                html += '</tr></thead><tbody>';
                displayRelationships.forEach(function (relation) {
                    html += '<tr><td>' + escapeHtml(relation.sourceCode) + '</td><td>' + escapeHtml(relation.relationType || '')
                        + (relation.origin === 'FRAGMENT_PROPOSAL' ? ' · ' + escapeHtml(t('relation.origin.fragment.proposal')) : '')
                        + '</td><td>' + escapeHtml(relation.targetCode) + '</td></tr>';
                });
                html += '</tbody></table></div>';
            }

            // Stats footer
            var anchorCount = displayAnchors.length;
            var elemCount = displayElements.length;
            var relCount = displayRelationships.length;
            html += '<div class="summary-stats">';
            html += escapeHtml(t('scoring.ui.stats', anchorCount, elemCount, relCount, layers.length));
            html += '</div>';
            html += '</div>';
            return html;
        }

        return {recordedScore, summaryHtml, architectureEvidenceHtml,
            renderImpactLayers, renderImpactSummary, renderArchitectureTables};
    }

    function createPanel({state, translate:t, escapeHtml, browse, find, createElement, projection,
            impactMap = () => typeof TaxonomyImpactMap === 'undefined' ? null : TaxonomyImpactMap},
            projectDisplay, renderer, reports) {
        const {architectureEvidenceHtml, renderImpactLayers, renderImpactSummary, renderArchitectureTables} = renderer;

        function renderArchitectureView(view, analysis) {
            var summaryButton = find('viewSummary');
            if (summaryButton) summaryButton.style.display = view ? '' : 'none';
            if (!view && state.currentView === 'summary') {
                if (typeof browse().switchView === 'function') browse().switchView('list');
                else state.currentView = 'list';
            }
            const panel = find('architectureViewPanel');
            const content = find('architectureViewContent');
            const placeholder = find('architecturePlaceholder');
            if (!panel || !content) return;

            // Replacing the container bypasses the adapter's normal in-place cleanup.
            // Dispose its observer and document listeners before detaching the old graph.
            const oldGraph = find('impactGraphView');
            if (typeof oldGraph?.__taxonomyImpactMapCleanup === 'function') oldGraph.__taxonomyImpactMapCleanup();

            const model = view && projectDisplay(view, analysis);
            const empty = Array.isArray(view?.includedElements) && !model.elements.length && !model.relationships.length
                && !(view.totalElements > 0 || view.totalRelationships > 0);
            const navigation = find('architectureOverviewNavigation');
            const action = find('architectureNextStepsAction');
            find('architectureViewHeader')?.classList.toggle('d-none', empty);
            if (navigation && action) {
                // Preserve the existing keyboard/focus handler when the result changes.
                if (action.parentElement !== navigation) navigation.appendChild(action);
                navigation.hidden = empty;
                action.classList.toggle('btn-primary', empty);
                action.classList.toggle('btn-outline-secondary', !empty);
            }

            if (!view) {
                panel.style.display = 'none';
                if (placeholder) { placeholder.style.display = ''; }
                return;
            }

            panel.style.display = '';
            if (placeholder) placeholder.style.display = 'none';
            const savedEvidence = architectureEvidenceHtml(view, empty, reports.inlineReport(view));
            if (empty) {
                const reason = architectureEmptyReason(view.analysisStatus);
                content.innerHTML = '<h3 class="h5">' + escapeHtml(t('impactmap.empty.title')) + '</h3>'
                    + '<p class="small text-muted mb-2">' + escapeHtml(t('impactmap.empty.counts')) + '</p>'
                    + '<p>' + escapeHtml(t(reason)) + '</p>' + savedEvidence;
                if (action) content.appendChild(action);
                return;
            }

            const {elements, relationships, anchors} = model;
            const hotspots = projection().hotspots(model, t);
            const {hotspotCodes, hotspotReasons} = hotspots;
            // Keep the diagram next to its lens, even with multi-line notes and hotspot names.
            content.innerHTML = renderImpactLayers(model, hotspots, view.containmentEnabled)
                + renderImpactSummary(view, model, hotspotCodes, savedEvidence)
                + renderArchitectureTables(model, hotspotCodes);
            if (content.ownerDocument && !model.candidate && !view.candidateReview && elements.length
                    && view.guidance?.findings?.length) {
                const doc = content.ownerDocument;
                const de = doc.documentElement.lang?.startsWith('de');
                const details = doc.createElement('details');
                details.className = 'my-3';
                const summary = doc.createElement('summary');
                const profile = view.guidance.profileId === 'naf41' ? 'NAF 4.1' : view.guidance.profileId;
                summary.textContent = (de ? 'Gespeicherte Sichtenprüfung' : 'Saved viewpoint review') + ' · ' + profile;
                details.appendChild(summary);
                content.appendChild(details);
                const body = doc.createElement('div');
                body.setAttribute('aria-live', 'polite');
                details.appendChild(body);
                let loading = false;
                details.addEventListener('toggle', async () => {
                    if (!details.open || loading) return;
                    loading = true;
                    body.textContent = de ? 'Prüfergebnis wird geladen …' : 'Loading guidance…';
                    try {
                        const guidance = await import('../../architecture-guidance/panel.js');
                        await guidance.show(body, view, de);
                    } catch {
                        loading = false;
                        if (details.isConnected) body.textContent = de
                            ? 'Prüfung nicht verfügbar. Zum Wiederholen schließen und öffnen.'
                            : 'Review unavailable. Close and reopen to retry.';
                    }
                });
            }

            const graphContainer = find('impactGraphView');
            const graphReady = Boolean(graphContainer && elements.length && impactMap()?.render?.(
                graphContainer, elements, relationships, {
                    profile: 'analysis',
                    anchorCodes: new Set(anchors.map(a => a.nodeCode)),
                    hotspotCodes, hotspotReasons, layerConfig:model.layerConfig,
                    fullscreenSurface: panel,
                    policyTitle: view.viewTitle ? t(view.viewTitle) : ''
                }));
            const modeButtons = content.querySelectorAll('.impact-view-btn');
            const swimView = find('impactSwimView');
            function showMode(mode) {
                graphContainer.style.display = mode === 'graph' ? '' : 'none';
                swimView.style.display = mode === 'swimlane' ? '' : 'none';
                modeButtons.forEach(function (button) {
                    const active = button.dataset.mode === mode;
                    button.setAttribute('aria-pressed', String(active));
                    button.classList.toggle('btn-primary', active);
                    button.classList.toggle('btn-outline-secondary', !active);
                });
            }
            if (graphContainer && elements.length > 0 && !graphReady) {
                // Keep the layer view available when the shared diagram cannot be loaded.
                showMode('swimlane');
                var notice = createElement('p');
                notice.className = 'small text-muted';
                notice.setAttribute('role', 'status');
                notice.textContent = t('scoring.ui.network.unavailable');
                graphContainer.before(notice);
            }
            modeButtons.forEach(function (button) {
                button.disabled = button.dataset.mode === 'graph' && !graphReady;
                button.addEventListener('click', function () { showMode(button.dataset.mode); });
            });
        }

        function clearDerivedAnalysisView() {
            state.currentCopilot = null;
            state.currentModelBinding = null;
            reports.acceptRelationSearchReport(null);
            state.currentArchView = null;
            // renderArchitectureView owns the summary-to-list fallback.
            renderArchitectureView(null);
            const content = find('architectureViewContent');
            if (content) content.innerHTML = '';
        }

        return {renderArchitectureView, clearDerivedAnalysisView};
    }

    function createSummary({state, translate:t, escapeHtml, browse, find, createElement,
            expandNodeByCode, architectureTitleWithOriginal, isGermanLocale,
            selectGraphNode = code => window.TaxonomyGraph?.selectNode?.(code)}, projectDisplay, {summaryHtml}) {
        var summarySelection = null;

        function renderSummaryView(data, scores) {
            var container = find('taxonomyTree');
            if (!container) return;

            var view = state.currentArchView;
            if (!view || !view.includedElements || view.includedElements.length === 0) {
                container.innerHTML = '<div class="summary-view"><p class="text-muted">' + escapeHtml(t('scoring.no.archview')) + '</p></div>';
                return;
            }

            // Project the display only; the saved architecture remains authoritative for exports.
            // "All" also preserves external/legacy elements absent from the current catalogue.
            const visibleCodes = browse().isRelevanceFilterActive?.() ? new Set() : null;
            if (visibleCodes) {
                function retain(node) {
                    visibleCodes.add(node.code);
                    (node.children || []).forEach(retain);
                }
                (data || []).forEach(retain);
            }
            const model = projectDisplay(view, null, {visibleCodes, requireEndpoints:true});
            const {elements:displayElements, byCode} = model;
            if (displayElements.length === 0) {
                if (summarySelection && summarySelection.view === view) summarySelection = null;
                container.innerHTML = '<div class="summary-view"><p class="text-muted" role="status">' + escapeHtml(t('view.relevance.empty')) + '</p></div>';
                return;
            }

            var bt = find('businessText');
            var requirement = bt ? bt.value.trim() : '';

            container.innerHTML = summaryHtml(model, requirement);

            var details = createElement('section');
            details.id = 'summarySelectionDetails';
            details.setAttribute('aria-live', 'polite');
            details.hidden = true;
            container.querySelector('.summary-view').appendChild(details);

            function select(code) {
                var selected = byCode.get(code);
                if (!selected) {
                    summarySelection = null;
                    return;
                }
                summarySelection = { view: view, code: code };
                container.querySelectorAll('.summary-layer-element').forEach(function (button) {
                    button.setAttribute('aria-pressed', String(button.dataset.code === code));
                });
                details.replaceChildren();
                details.hidden = false;
                var heading = createElement('h3');
                heading.className = 'h6';
                heading.textContent = code + (selected.title ? ' — ' + architectureTitleWithOriginal(selected) : '');
                details.appendChild(heading);
                [selected.hierarchyPath, selected.includedBecause, (state.currentReasons || {})[code]].forEach(function (value) {
                    if (!value) return;
                    var paragraph = createElement('p');
                    paragraph.textContent = value;
                    details.appendChild(paragraph);
                });
                var navigate = createElement('button');
                navigate.type = 'button';
                navigate.className = 'btn btn-sm btn-outline-primary';
                navigate.textContent = isGermanLocale() ? 'Im Taxonomiebaum anzeigen' : 'Show in taxonomy tree';
                navigate.addEventListener('click', function () {
                    browse().switchView('list');
                    expandNodeByCode(code, true);
                    var node = browse().ensureNodeRendered(code, state.currentScores);
                    if (node) {
                        var target = node.querySelector(':scope > .tax-node-header[role="treeitem"]')
                            || node.querySelector(':scope > .tax-container-heading > .tax-container-toggle');
                        if (!target) return;
                        target.scrollIntoView({ block: 'center' });
                        target.focus({ preventScroll: true });
                    }
                });
                details.appendChild(navigate);
            }
            container.querySelectorAll('.summary-layer-element').forEach(function (button) {
                button.addEventListener('click', function () {
                    select(this.dataset.code);
                    selectGraphNode(this.dataset.code);
                });
            });
            if (summarySelection && summarySelection.view === view) select(summarySelection.code);
        }

        return renderSummaryView;
    }

    function create(options) {
        const settings = {
            find: id => document.getElementById(id),
            createElement: tag => document.createElement(tag),
            // Score-only consumers can start before these optional diagram services.
            projection: () => window.TaxonomyArchitectureProjection,
            isCandidate: analysis => window.TaxonomyCandidateEvidence?.isCandidate(analysis),
            ...options
        };
        const {projection, isCandidate, translate, isGermanLocale} = settings;
        function projectArchitecture(view, filters) {
            return projection().projectArchitecture(view, filters);
        }
        function projectDisplay(view, analysis, filters) {
            return projectArchitecture(view, {...filters, german:isGermanLocale(), translate,
                candidate:isCandidate(analysis || {architectureView:view})});
        }

        const reports = window.TaxonomyAssessmentReports.create(settings);
        const renderer = createRenderer(settings);
        return Object.freeze({
            projectArchitecture,
            ...createPanel(settings, projectDisplay, renderer, reports),
            renderSummaryView: createSummary(settings, projectDisplay, renderer),
            relationSearchReportFrom: window.TaxonomyAssessmentReports.relationSearchReportFrom,
            acceptRelationSearchReport: reports.acceptRelationSearchReport,
            renderRelationSearchReport: reports.renderRelationSearchReport,
            renderIndependentRelationSearchReport: reports.renderIndependentRelationSearchReport,
            ...window.TaxonomyAssessmentRelations.create(settings)
        });
    }

    window.TaxonomyAssessmentView = Object.freeze({create, createRenderer});
}());

/* taxonomy-graph.js – Graph Explorer UI for NATO NC3T Taxonomy Browser */

(function () {
    'use strict';

    var t = TaxonomyI18n.t;

    // ── Helpers ────────────────────────────────────────────────────────────────

    var MAX_AUTOCOMPLETE_SUGGESTIONS = 200;
    var resultSequence = 0;
    var nodeQuery = 'upstream';
    var selectionPending = false;
    var selectedNodeCode = null;
    var resultContext = null;
    var viewer = null;
    var diagramVisible = false;
    var opening = null;
    var returnSource = null;
    var urlEntry = readUrlEntry();

    var escapeHtml = TaxonomyUtils.escapeHtml;

    function safeLen(arr) {
        return Array.isArray(arr) ? arr.length : 0;
    }

    function getNodeCode() {
        var input = document.getElementById('graphNodeInput');
        return input ? input.value.trim() : '';
    }

    function getMaxHops() {
        var select = document.getElementById('graphMaxHops');
        return select ? parseInt(select.value, 10) : 2;
    }

    // Node, requirement and hierarchy queries share one visible result. A token
    // also prevents an older response from restoring a result after switching.
    function clearResults() {
        resultSequence += 1;
        resultContext = null;
        viewer?.destroy();
        viewer = null;
        diagramVisible = false;
        selectedNodeCode = null;
        selectionPending = false;
        ['graphResultsArea', 'requirementImpactResults', 'graphResultContext'].forEach(function (id) {
            var area = document.getElementById(id);
            if (area) area.style.display = 'none';
        });
        ['graphResultsContent', 'requirementImpactResults', 'graphResultContext'].forEach(function (id) {
            var content = document.getElementById(id);
            if (content) content.innerHTML = '';
        });
    }

    function beginResult(kind, code, queryMode) {
        clearResults();
        if (kind === 'node') {
            selectedNodeCode = code;
            if (queryMode) nodeQuery = queryMode;
        }
        var area = document.getElementById(kind === 'requirement'
            ? 'requirementImpactResults' : 'graphResultsArea');
        if (area) area.style.display = '';
        var context = document.getElementById('graphResultContext');
        if (context) {
            var label = kind === 'requirement' ? t('graph.result.requirement')
                : kind === 'apqc' ? t('graph.apqc.title') : t('graph.result.node', code || '—');
            context.innerHTML = '<strong>' + escapeHtml(label) + '</strong>';
            context.style.display = '';
        }
        var apqc = document.getElementById('graphApqcFilter');
        if (apqc) apqc.checked = kind === 'apqc';
        return resultSequence;
    }

    function isCurrentResult(sequence) {
        return sequence === resultSequence;
    }

    function setResultContext(sequence, context) {
        if (!isCurrentResult(sequence)) return false;
        resultContext = context;
        return true;
    }

    function showGraphLoading() {
        var area = document.getElementById('graphResultsArea');
        var content = document.getElementById('graphResultsContent');
        if (area) area.style.display = '';
        if (content) {
            content.innerHTML =
                '<div class="text-center text-muted py-2">' +
                '<div class="spinner-border spinner-border-sm me-1" role="status"></div> ' +
                escapeHtml(t('graph.loading')) + '</div>';
        }
    }

    function showGraphError(msg) {
        var content = document.getElementById('graphResultsContent');
        if (content) {
            content.innerHTML = '<div class="alert alert-warning py-1 px-2 small mb-0" role="alert">' +
                escapeHtml(msg) + '</div>';
        }
    }

    // ── Render helpers ────────────────────────────────────────────────────────

    function evidenceTuple(value) {
        if (!value) return null;
        var workspace = Object.hasOwn(value, 'workspaceId')
            ? value.workspaceId ?? '' : value.workspaceScopeKey === '__shared__' ? '' : value.workspaceScopeKey;
        if (value.workspaceScopeKey && value.workspaceScopeKey !== (workspace || '__shared__')) return null;
        return [value.repositoryId, workspace, value.branch, value.commitId || value.commit];
    }

    function sameEvidenceContext(expected, actual) {
        var first = evidenceTuple(expected), second = evidenceTuple(actual);
        return Boolean(first && second && first.every(function (value, index) {
            return typeof value === 'string' && (index === 1 || value.length > 0) && value === second[index];
        }));
    }

    async function isCurrentEvidence(context, evidence) {
        try {
            return sameEvidenceContext(context, evidence) && sameEvidenceContext(context, await AnalysisApi.captureContext());
        } catch (error) { return false; }
    }

    function renderEvidence(evidence) {
        if (!evidence || !evidence.commitId) return '<div class="alert alert-warning small" role="status">'
            + escapeHtml(t('graph.evidence.unavailable')) + '</div>';
        var structural = evidence.queryPolicy === 'git-present-structure-v1';
        var bounds = structural ? '<p class="mb-1">' + escapeHtml(t('graph.structure.bounds', evidence.effectiveMaxHops)) + '</p>'
            : evidence.effectiveMaxHops > 0 ? '<p class="mb-1">' + escapeHtml(t('graph.evidence.bounds',
            evidence.effectiveMaxHops, evidence.requestedMaxHops, Math.round(evidence.minimumRelevance * 100), evidence.hopDecay)) + '</p>' : '';
        var weights = Object.entries(evidence.relationTypeWeights || {}).map(function (entry) {
            return escapeHtml(entry[0]) + ': ' + escapeHtml(entry[1]);
        }).join(' · ');
        var details = '<details><summary>' + escapeHtml(t('graph.evidence.details')) + '</summary><p class="mb-1">'
            + escapeHtml(t('graph.evidence.policy', evidence.queryPolicy, evidence.readAuthority)) + '</p><p class="mb-1">'
            + escapeHtml(t('graph.evidence.readiness', evidence.readinessState, evidence.snapshotRelationCount)) + '</p>'
            + (!structural && evidence.effectiveMaxHops > 0 ? '<p class="mb-1">' + escapeHtml(t('graph.evidence.anchors',
                evidence.anchorHighThreshold, evidence.anchorLowThreshold, evidence.minimumAnchors)) + '</p>' : '')
            + (weights ? '<p class="mb-1">' + escapeHtml(t('graph.evidence.weights')) + ': ' + weights + '</p>' : '') + '</details>';
        return '<section class="graph-evidence border rounded p-2 mb-2 small" aria-label="' + escapeHtml(t('graph.evidence.title')) + '">'
            + '<strong>' + escapeHtml(t('graph.evidence.title')) + '</strong><p class="mb-1 text-break">'
            + escapeHtml(t('graph.evidence.scope', evidence.repositoryId, evidence.workspaceId || evidence.workspaceScopeKey,
                evidence.branch, evidence.commitId)) + '</p>' + bounds + '<p class="mb-1">'
            + escapeHtml(t('graph.evidence.state.' + evidence.completeness)) + '</p><p class="mb-1">'
            + escapeHtml(t('graph.evidence.scopeLimit')) + '</p>' + details + '</section>';
    }

    function renderEdgeEvidence(evidence) {
        if (!evidence) return escapeHtml(t('graph.evidence.notRecorded'));
        return '<details class="small"><summary>' + escapeHtml(t('graph.evidence.edge')) + '</summary><dl>'
            + ['provenance', 'status', 'causation', 'commit', 'confidence'].map(function (field) {
                var value = evidence[{causation:'causationId', commit:'commitId'}[field] || field];
                if (field === 'confidence' && typeof value === 'number') value = Math.round(value * 100) + '%';
                return '<dt>' + escapeHtml(t('graph.evidence.' + field)) + '</dt><dd>'
                    + escapeHtml(value === null || value === undefined || value === '' ? t('graph.evidence.notRecorded') : value) + '</dd>';
            }).join('') + (evidence.rationale ? '<dt>' + escapeHtml(t('impactmap.reason'))
                + '</dt><dd>' + escapeHtml(evidence.rationale) + '</dd>' : '') + '</dl></details>';
    }

    function relevanceBadge(relevance) {
        if (!Number.isFinite(relevance)) return escapeHtml(t('graph.evidence.notRecorded'));
        var pct = (relevance * 100).toFixed(0);
        var cls = 'bg-secondary';
        if (relevance >= 0.7) cls = 'bg-success';
        else if (relevance >= 0.4) cls = 'bg-primary';
        return '<span class="badge ' + cls + ' graph-relevance-badge">' + pct + '%</span>';
    }

    function hopBadge(hop) {
        if (!Number.isFinite(hop)) return escapeHtml(t('graph.evidence.notRecorded'));
        if (hop === 0) return '<span class="badge bg-dark">' + escapeHtml(t('graph.badge.origin')) + '</span>';
        return '<span class="badge bg-light text-dark border">' + escapeHtml(t('graph.badge.hop', hop)) + '</span>';
    }

    function renderElementsTable(elements, title, symbol) {
        if (!elements || elements.length === 0) return '';
        var decoration = symbol ? '<span aria-hidden="true">' + escapeHtml(symbol) + '</span> ' : '';
        var html = '<h6 class="graph-section-title">' + decoration + escapeHtml(title) +
            ' <span class="badge bg-secondary">' + elements.length + '</span></h6>';
        html += '<div class="table-responsive"><table class="table table-sm table-hover graph-table mb-2">';
        html += '<thead><tr><th>' + escapeHtml(t('graph.header.code')) + '</th><th>' + escapeHtml(t('graph.header.title')) + '</th><th>' + escapeHtml(t('graph.header.sheet')) + '</th><th>' + escapeHtml(t('graph.header.relevance')) + '</th><th>' + escapeHtml(t('graph.header.hop')) + '</th><th>' + escapeHtml(t('graph.header.reason')) + '</th></tr></thead><tbody>';
        elements.forEach(function (e) {
            html += '<tr class="graph-element-row" data-code="' + escapeHtml(e.nodeCode) + '">' +
                '<td><a href="#" class="graph-node-link" data-code="' + escapeHtml(e.nodeCode) + '">' +
                escapeHtml(e.nodeCode) + '</a></td>' +
                '<td>' + escapeHtml(e.title || '') + (e.nodeEvidence ? '<small class="d-block text-muted">' + escapeHtml(t('graph.node.source.' + e.nodeEvidence.source)) + '</small>' : '') + '</td>' +
                '<td><span class="badge bg-light text-dark border">' + escapeHtml(e.taxonomySheet || '') + '</span></td>' +
                '<td>' + relevanceBadge(e.relevance) + '</td>' +
                '<td>' + hopBadge(e.hopDistance) + '</td>' +
                '<td class="small text-muted">' + escapeHtml(e.includedBecause || '') + '</td>' +
                '</tr>';
        });
        html += '</tbody></table></div>';
        return html;
    }

    function renderRelationshipsTable(rels) {
        if (!rels || rels.length === 0) return '';
        var html = '<h6 class="graph-section-title">' + escapeHtml(t('graph.section.relationships')) +
            ' <span class="badge bg-secondary">' + rels.length + '</span></h6>';
        html += '<div class="table-responsive"><table class="table table-sm table-hover graph-table mb-0">';
        html += '<thead><tr><th>' + escapeHtml(t('graph.header.source')) + '</th><th></th><th>' + escapeHtml(t('graph.header.target')) + '</th><th>' + escapeHtml(t('graph.header.type')) + '</th><th>' + escapeHtml(t('graph.header.relevance')) + '</th><th>' + escapeHtml(t('graph.header.hop')) + '</th><th>' + escapeHtml(t('graph.evidence.edge')) + '</th></tr></thead><tbody>';
        rels.forEach(function (r) {
            html += '<tr>' +
                '<td>' + escapeHtml(r.sourceCode) + '</td>' +
                '<td class="text-center">&rarr;</td>' +
                '<td>' + escapeHtml(r.targetCode) + '</td>' +
                '<td><span class="badge bg-info text-dark">' + escapeHtml(r.relationType) + '</span></td>' +
                '<td>' + relevanceBadge(r.propagatedRelevance) + '</td>' +
                '<td>' + hopBadge(r.hopDistance) + '</td><td>' + renderEdgeEvidence(r.evidence) + '</td>' +
                '</tr>';
        });
        html += '</tbody></table></div>';
        return html;
    }

    // ── Summary cards ─────────────────────────────────────────────────────────

    function summaryCard(icon, label, value, color) {
        return '<div class="graph-stat-card">' +
            '<span class="graph-stat-icon">' + icon + '</span>' +
            '<div><div class="graph-stat-value text-' + (color || 'dark') + '">' + escapeHtml(String(value)) + '</div>' +
            '<div class="graph-stat-label">' + escapeHtml(label) + '</div></div></div>';
    }

    // ── Shared Graph Explorer surface ────────────────────────────────────────

    function isGraphPageVisible() {
        var pane = document.getElementById('tab-graph');
        return Boolean(pane && !pane.hidden && !pane.classList.contains('d-none'));
    }

    function setQueryOrigin(code) {
        var input = document.getElementById('graphNodeInput');
        if (input) input.value = code;
    }

    function explorerNodes(nodes, originCode) {
        // The traversal excludes the origin from its counts. Keep the endpoint
        // in the picture with no invented catalogue metadata or relevance.
        if (!originCode || nodes.some(function (node) { return node.nodeCode === originCode; })) return nodes;
        return nodes.concat({nodeCode:originCode, hopDistance:0, relevance:null, displayOnlyOrigin:true});
    }

    function wrapWithGraphToggle(nodes, edges, originCode, tableHtml, evidence) {
        var content = document.getElementById('graphResultsContent');
        if (!content) return;

        var hasNodes = nodes.length > 0;
        var canDraw = hasNodes && typeof window.TaxonomyImpactMap?.render === 'function';
        var evidenceHtml = renderEvidence(evidence);
        var emptyHtml = !hasNodes ? '<div class="alert alert-info py-1 px-2 small" role="status">' +
            escapeHtml(t('graph.empty')) + '</div>' : '';
        var toggleHtml = canDraw ? '<div class="graph-view-toggle">' +
            '<button type="button" aria-pressed="true" aria-controls="graphViewGraph" class="btn btn-sm btn-primary graph-toggle-btn" data-mode="graph">' +
            escapeHtml(t('graph.view.diagram')) + '</button>' +
            '<button type="button" aria-pressed="false" aria-controls="graphViewTable" class="btn btn-sm btn-outline-secondary graph-toggle-btn" data-mode="table">' +
            escapeHtml(t('graph.view.table')) + '</button></div><div id="graphViewGraph"></div>' : '';
        var table = '<div id="graphViewTable">' + tableHtml + '</div>';
        content.innerHTML = evidenceHtml + emptyHtml + toggleHtml + (canDraw
            ? '<div id="graphViewTable" style="display:none;">' + tableHtml + '</div>' : table);

        if (canDraw) {
            var graphDiv = document.getElementById('graphViewGraph');
            var sequence = resultSequence;
            viewer = window.TaxonomyImpactMap.render(graphDiv, explorerNodes(nodes, originCode), edges, {
                profile:'explorer', originCode:originCode, active:isGraphPageVisible(),
                onUseAsOrigin:function (code) { if (isCurrentResult(sequence)) setQueryOrigin(code); }
            });
            diagramVisible = Boolean(viewer);
            if (viewer) {
                var tableDiv = document.getElementById('graphViewTable');
                var buttons = content.querySelectorAll('.graph-toggle-btn');
                buttons.forEach(function (btn) {
                    btn.addEventListener('click', function () {
                        diagramVisible = btn.dataset.mode === 'graph';
                        graphDiv.style.display = diagramVisible ? '' : 'none';
                        tableDiv.style.display = diagramVisible ? 'none' : '';
                        viewer.setActive(diagramVisible && isGraphPageVisible());
                        buttons.forEach(function (button) {
                            var active = button === btn;
                            button.setAttribute('aria-pressed', String(active));
                            button.classList.toggle('btn-primary', active);
                            button.classList.toggle('btn-outline-secondary', !active);
                        });
                    });
                });
            } else {
                content.innerHTML = evidenceHtml + table;
            }
        }
        attachNodeLinks();
    }

    // ── Upstream / Downstream renderer ────────────────────────────────────────

    function renderNeighborhoodResult(data, inline) {
        var html = inline ? '' : renderEvidence(data.evidence);

        // Summary stats
        var dirIcon = data.direction === 'UPSTREAM' ? '&#11014;&#65039;' : '&#11015;&#65039;';
        html += '<div class="graph-stats-row">';
        html += summaryCard(dirIcon, t('graph.summary.direction'), data.direction, 'primary');
        html += summaryCard('&#128205;', t('graph.summary.origin'), data.originNodeCode, 'dark');
        html += summaryCard('&#128101;', t('graph.summary.neighbors'), data.totalNeighbors, 'secondary');
        html += summaryCard('&#128279;', t('graph.summary.relations'), data.totalRelationships, 'info');
        html += summaryCard('&#128218;', t('graph.summary.maxhops'), data.maxHops, 'secondary');
        html += '</div>';

        // Notes
        if (data.notes && data.notes.length > 0) {
            html += '<div class="alert alert-info py-1 px-2 small mb-2">' +
                data.notes.map(function (n) { return escapeHtml(n); }).join('<br>') + '</div>';
        }

        html += renderElementsTable(data.neighbors, data.direction === 'UPSTREAM' ? t('graph.summary.upstream.elements') : t('graph.summary.downstream.elements'));
        html += renderRelationshipsTable(data.traversedRelationships);

        return html;
    }

    // ── Failure Impact renderer ───────────────────────────────────────────────

    function renderFailureResult(data, inline) {
        var html = inline ? '' : renderEvidence(data.evidence);

        // Summary stats
        html += '<div class="graph-stats-row">';
        html += summaryCard('&#9888;&#65039;', t('graph.summary.failed.node'), data.failedNodeCode, 'danger');
        html += summaryCard('&#128308;', t('graph.summary.direct.impact'), safeLen(data.directlyAffected), 'danger');
        html += summaryCard('&#128992;', t('graph.summary.indirect.impact'), safeLen(data.indirectlyAffected), 'warning');
        html += summaryCard('&#128101;', t('graph.summary.total.affected'), data.totalAffected, 'dark');
        html += summaryCard('&#128218;', t('graph.summary.maxhops'), data.maxHops, 'secondary');
        html += '</div>';

        // Notes
        if (data.notes && data.notes.length > 0) {
            html += '<div class="alert alert-info py-1 px-2 small mb-2">' +
                data.notes.map(function (n) { return escapeHtml(n); }).join('<br>') + '</div>';
        }

        html += renderElementsTable(data.directlyAffected, t('graph.section.directly.affected'), '🔴');
        html += renderElementsTable(data.indirectlyAffected, t('graph.section.indirectly.affected'), '🟠');
        html += renderRelationshipsTable(data.traversedRelationships);

        return html;
    }

    // ── API calls ─────────────────────────────────────────────────────────────

    async function fetchGraphData(request, label, callback, expectedContext) {
        var sequence = resultSequence;
        try {
            var context = await AnalysisApi.captureContext();
            if (!isCurrentResult(sequence)) return;
            if (expectedContext && !sameEvidenceContext(expectedContext, context)) {
                showGraphError(t('graph.evidence.changed'));
                return;
            }
            if (!setResultContext(sequence, context)) return;
            var data = await request(context);
            if (!isCurrentResult(sequence)) return;
            var current = await isCurrentEvidence(context, data.evidence);
            if (!isCurrentResult(sequence)) return;
            if (current) callback(data);
            else showGraphError(t('graph.evidence.changed'));
        } catch (error) {
            if (isCurrentResult(sequence)) showGraphError(t('graph.query.failed', label, error.message));
        }
    }

    function fetchUpstream(nodeCode, maxHops, callback, expectedContext) {
        var structural = document.getElementById('graphAllRelationTypes')?.checked;
        return fetchGraphData(function (context) {
            return structural ? AnalysisApi.graphStructure('UPSTREAM', nodeCode, maxHops, context)
                : AnalysisApi.graphUpstream(nodeCode, maxHops, context);
        },
            t('graph.label.upstream'), callback, expectedContext);
    }
    function fetchDownstream(nodeCode, maxHops, callback, expectedContext) {
        var structural = document.getElementById('graphAllRelationTypes')?.checked;
        return fetchGraphData(function (context) {
            return structural ? AnalysisApi.graphStructure('DOWNSTREAM', nodeCode, maxHops, context)
                : AnalysisApi.graphDownstream(nodeCode, maxHops, context);
        },
            t('graph.label.downstream'), callback, expectedContext);
    }
    function fetchFailureImpact(nodeCode, maxHops, callback, expectedContext) {
        return fetchGraphData(function (context) { return AnalysisApi.graphFailureImpact(nodeCode, maxHops, context); },
            t('graph.label.failure'), callback, expectedContext);
    }

    // ── Event handlers ────────────────────────────────────────────────────────

    function onUpstreamClick(event, expectedContext) {
        nodeQuery = 'upstream';
        selectionPending = false;
        var code = getNodeCode();
        beginResult('node', code);
        if (!code) { showGraphError(t('graph.enter.code')); return; }
        showGraphLoading();
        fetchUpstream(code, getMaxHops(), function (data) {
            var tableHtml = renderNeighborhoodResult(data, true);
            var allNodes = data.neighbors || [];
            var edges = data.traversedRelationships || [];
            wrapWithGraphToggle(allNodes, edges, data.originNodeCode, tableHtml, data.evidence);
        }, expectedContext);
    }

    function onDownstreamClick(event, expectedContext) {
        nodeQuery = 'downstream';
        selectionPending = false;
        var code = getNodeCode();
        beginResult('node', code);
        if (!code) { showGraphError(t('graph.enter.code')); return; }
        showGraphLoading();
        fetchDownstream(code, getMaxHops(), function (data) {
            var tableHtml = renderNeighborhoodResult(data, true);
            var allNodes = data.neighbors || [];
            var edges = data.traversedRelationships || [];
            wrapWithGraphToggle(allNodes, edges, data.originNodeCode, tableHtml, data.evidence);
        }, expectedContext);
    }

    function onFailureClick(event, expectedContext) {
        nodeQuery = 'failure';
        selectionPending = false;
        var code = getNodeCode();
        beginResult('node', code);
        if (!code) { showGraphError(t('graph.enter.code')); return; }
        showGraphLoading();
        fetchFailureImpact(code, getMaxHops(), function (data) {
            var tableHtml = renderFailureResult(data, true);
            var allNodes = (data.directlyAffected || []).concat(data.indirectlyAffected || []);
            var edges = data.traversedRelationships || [];
            wrapWithGraphToggle(allNodes, edges, data.failedNodeCode, tableHtml, data.evidence);
        }, expectedContext);
    }

    function attachNodeLinks() {
        document.querySelectorAll('.graph-node-link').forEach(function (link) {
            link.addEventListener('click', function (e) {
                e.preventDefault();
                setQueryOrigin(this.dataset.code);
            });
        });
    }

    // Intentional selections share the graph's current query without navigating,
    // scrolling, or moving keyboard focus away from the taxonomy diagram.
    function refreshSelectedNode() {
        if (!selectionPending) return;
        queryFor(nodeQuery)?.();
    }

    function selectNode(code) {
        code = typeof code === 'string' ? code.trim() : '';
        var input = document.getElementById('graphNodeInput');
        if (!code || !input) return;
        input.value = code;
        if (selectedNodeCode === code) return;
        clearResults();
        selectedNodeCode = code;
        selectionPending = true;
        if (isGraphPageVisible() && !opening) refreshSelectedNode();
    }

    // ── Explicit Graph entry and source return ────────────────────────────────

    function queryFor(mode) {
        switch (mode) {
            case 'upstream': return onUpstreamClick;
            case 'downstream': return onDownstreamClick;
            case 'failure': return onFailureClick;
            case 'enriched': return window.TaxonomyAnalysis?.runEnrichedFailureImpact;
            default: return null;
        }
    }

    function showSourceReturn(source) {
        returnSource = source;
        var container = document.getElementById('graphSourceReturn');
        if (!container) return;
        container.replaceChildren();
        container.hidden = !source;
        if (!source) return;
        var action = document.createElement(source.href ? 'a' : 'button');
        action.className = 'btn btn-sm btn-outline-secondary';
        action.textContent = t('graph.entry.return');
        if (source.href) action.href = source.href;
        else {
            action.type = 'button';
            action.addEventListener('click', async function () {
                var accepted = await window.navigateToPage?.(source.page);
                if (accepted !== true || returnSource !== source) return;
                showSourceReturn(null);
                if (window.TaxonomyAppChrome?.restoreFocus) window.TaxonomyAppChrome.restoreFocus(source.trigger);
                else source.trigger?.focus();
            });
        }
        container.appendChild(action);
    }

    async function openForNode(nodeCode, options) {
        options = options || {};
        var mode = options.mode ?? 'upstream', query = queryFor(mode);
        var code = typeof nodeCode === 'string' ? nodeCode.trim() : '';
        var input = document.getElementById('graphNodeInput');
        if (!input || !query) return false;
        var page = window.location?.hash.slice(1) || 'analyze';
        var trigger = options.trigger || document.activeElement;
        var ticket = {};
        opening = ticket;
        try {
            // Capture before an asynchronous editor guard can change the scope.
            var pin = options.expectedContext;
            if (code && !pin) {
                try { pin = await AnalysisApi.captureContext(); } catch (error) { pin = null; }
                if (opening !== ticket || (window.location?.hash.slice(1) || 'analyze') !== page) return false;
            }
            if (page !== 'graph') {
                var accepted = await window.navigateToPage?.('graph');
                if (accepted !== true || opening !== ticket) return false;
                showSourceReturn({page:page, trigger:trigger});
            }
            if (!isGraphPageVisible()) return false;
            var sequence = resultSequence;
            selectionPending = false;
            setQueryOrigin(code);
            var panel = document.getElementById('graphExplorerPanel');
            if (panel) panel.scrollIntoView({behavior:'smooth', block:'start'});
            input.focus({preventScroll:true});
            if (!code) {
                beginResult('node', code, mode);
                showGraphError(t('graph.enter.code'));
                return false;
            }
            if (!pin || !await isCurrentEvidence(pin, pin)) {
                if (opening === ticket && isCurrentResult(sequence) && isGraphPageVisible()) {
                    beginResult('node', code, mode);
                    showGraphError(t(pin ? 'graph.evidence.changed' : 'analysis.evidence.selectVersion'));
                }
                return false;
            }
            if (opening !== ticket || !isCurrentResult(sequence) || !isGraphPageVisible()) return false;
            query(null, pin);
            return true;
        } catch (error) {
            return false;
        } finally {
            if (opening === ticket) opening = null;
        }
    }

    function openGraphExplorer(nodeCode) {
        return openForNode(nodeCode);
    }

    function exactUrlScope(query) {
        if (['repositoryId','workspaceId','workspaceScopeKey','branch'].some(function (key) {
            return query.getAll(key).length > 1;
        })) return null;
        var repositoryId = query.get('repositoryId'), workspaceId = query.get('workspaceId'), branch = query.get('branch');
        var workspaceScopeKey = query.get('workspaceScopeKey');
        if (!repositoryId || repositoryId !== repositoryId.trim() || workspaceId === null || workspaceId !== workspaceId.trim()
                || !branch || branch !== branch.trim() || (workspaceScopeKey !== null && workspaceScopeKey !== (workspaceId || '__shared__'))) return null;
        return {repositoryId:repositoryId, workspaceId:workspaceId, branch:branch};
    }

    function readUrlEntry() {
        if (window.location?.hash !== '#graph') return null;
        var url = new URL(window.location.href), query = url.searchParams;
        if (!query.has('graphNode') && !query.has('graphMode') && !query.has('graphReturn')) return null;
        var expected = exactUrlScope(query), code = query.get('graphNode')?.trim(), mode = query.get('graphMode');
        var commit = query.get('commit');
        if (!expected || !code || query.get('architectureSource') !== 'working' || query.has('revision') || !/^[a-f0-9]{40}$/.test(commit || '')
                || ['commit','graphNode','graphMode','graphReturn','architectureSource'].some(function (key) {
                    return query.getAll(key).length > 1;
                })) return {};
        expected.commit = commit;
        var href;
        if (query.get('graphReturn')) {
            try {
                var target = new URL(query.get('graphReturn'), url);
                var base = window.TaxonomyI18n?.getBasePath?.() || '';
                var detailPath = target.pathname.startsWith(base + '/') && target.pathname.slice(base.length);
                var returnScope = exactUrlScope(target.searchParams);
                if (target.origin === url.origin && /^\/projects\/\d+\/requirements\/\d+$/.test(detailPath)
                        && returnScope?.repositoryId === expected.repositoryId && returnScope.workspaceId === expected.workspaceId
                        && returnScope.branch === expected.branch) href = target.pathname + target.search + target.hash;
            } catch (error) { /* Invalid return URL. */ }
        }
        return {code:code, mode:mode, expectedContext:expected, href:href};
    }

    async function openUrlEntry() {
        if (!urlEntry || !isGraphPageVisible()) return;
        var entry = urlEntry;
        urlEntry = null;
        if (entry.href) showSourceReturn({href:entry.href});
        var sequence = resultSequence;
        try {
            var ready = await window.TaxonomyArchitectureWorkspace?.ready();
            if (!isGraphPageVisible() || !isCurrentResult(sequence)) return;
            if (ready !== false && entry.expectedContext && queryFor(entry.mode)) {
                await openForNode(entry.code, entry);
                return;
            }
        } catch (error) {
            if (!isGraphPageVisible() || !isCurrentResult(sequence)) return;
        }
        beginResult('node', entry.code);
        showGraphError(t('graph.evidence.changed'));
    }

    // ── Full-detail modal ─────────────────────────────────────────────────────

    function showInModal(title, bodyHtml) {
        var modalLabel = document.getElementById('graphDetailModalLabel');
        var modalBody = document.getElementById('graphDetailModalBody');
        if (modalLabel) modalLabel.textContent = title;
        if (modalBody) modalBody.innerHTML = bodyHtml;
        var modalEl = document.getElementById('graphDetailModal');
        if (modalEl && window.bootstrap) {
            new window.bootstrap.Modal(modalEl).show();
        }
        // Attach links inside modal too
        if (modalBody) {
            modalBody.querySelectorAll('.graph-node-link').forEach(function (link) {
                link.addEventListener('click', function (e) {
                    e.preventDefault();
                    var code = this.dataset.code;
                    var input = document.getElementById('graphNodeInput');
                    if (input) input.value = code;
                });
            });
        }
    }

    // ── Populate datalist suggestions from taxonomy data ──────────────────────

    function populateNodeSuggestions(taxonomyData) {
        var datalist = document.getElementById('graphNodeSuggestions');
        if (!datalist || !taxonomyData) return;
        datalist.innerHTML = '';
        var codes = [];
        function walk(node) {
            if (node.code) {
                codes.push({ code: node.code, name: node.name || '' });
            }
            if (node.children) {
                node.children.forEach(walk);
            }
        }
        taxonomyData.forEach(walk);
        codes.slice(0, MAX_AUTOCOMPLETE_SUGGESTIONS).forEach(function (item) {
            var option = document.createElement('option');
            option.value = item.code;
            option.textContent = item.code + ' — ' + item.name;
            datalist.appendChild(option);
        });
    }

    // ── APQC Hierarchy ───────────────────────────────────────────────────────

    var APQC_LEVEL_COLORS = {
        'Category':     '#1B4F72',
        'ProcessGroup': '#2E86C1',
        'Process':      '#5DADE2',
        'Activity':     '#AED6F1',
        'Task':         '#D6EAF8'
    };

    function getApqcLevelColor(level) {
        return APQC_LEVEL_COLORS[level] || '#6c757d';
    }

    /**
     * Render an APQC hierarchy tree using D3.
     * @param {HTMLElement} container - DOM element to render into
     * @param {Array} roots - Array of ApqcHierarchyNode trees
     */
    function renderApqcTree(container, roots) {
        if (typeof d3 === 'undefined' || !roots || roots.length === 0) {
            container.innerHTML = '<div class="alert alert-info py-1 px-2 small mb-0">' +
                t('graph.apqc.no.data') + '</div>';
            return;
        }

        container.innerHTML = '';
        var syntheticRoot = { name: t('graph.apqc.title'), level: '', children: roots };
        var root = d3.hierarchy(syntheticRoot);

        var marginLeft = 30;
        var marginRight = 200;
        var marginTop = 10;
        var marginBottom = 10;
        var nodeRadius = 6;
        var dy = 200;
        var dx = 24;

        root.sort(function (a, b) { return d3.ascending(a.data.pcfId || '', b.data.pcfId || ''); });
        var treeLayout = d3.tree().nodeSize([dx, dy]);
        treeLayout(root);

        var x0 = Infinity, x1 = -Infinity;
        root.each(function (d) {
            if (d.x > x1) x1 = d.x;
            if (d.x < x0) x0 = d.x;
        });

        var width = container.clientWidth || 600;
        var height = x1 - x0 + marginTop + marginBottom + dx;

        var svg = d3.select(container).append('svg')
            .attr('width', width)
            .attr('height', height)
            .attr('viewBox', [-marginLeft, x0 - marginTop, width, height])
            .style('font', '12px sans-serif');

        // Links
        svg.append('g')
            .attr('fill', 'none')
            .attr('stroke', '#ccc')
            .attr('stroke-width', 1.5)
            .selectAll('path')
            .data(root.links())
            .join('path')
            .attr('d', d3.linkHorizontal()
                .x(function (d) { return d.y; })
                .y(function (d) { return d.x; }));

        // Nodes
        var node = svg.append('g')
            .selectAll('g')
            .data(root.descendants())
            .join('g')
            .attr('transform', function (d) { return 'translate(' + d.y + ',' + d.x + ')'; });

        node.append('circle')
            .attr('r', nodeRadius)
            .attr('fill', function (d) { return d.data.level ? getApqcLevelColor(d.data.level) : '#333'; })
            .attr('stroke', '#fff')
            .attr('stroke-width', 1.5);

        node.append('text')
            .attr('dy', '0.32em')
            .attr('x', function (d) { return d.children ? -10 : 10; })
            .attr('text-anchor', function (d) { return d.children ? 'end' : 'start'; })
            .text(function (d) {
                var label = d.data.name || d.data.id || '';
                return label.length > 40 ? label.substring(0, 37) + '...' : label;
            });

        node.append('title')
            .text(function (d) {
                var parts = [];
                if (d.data.id) parts.push('ID: ' + d.data.id);
                if (d.data.pcfId) parts.push('PCF: ' + d.data.pcfId);
                if (d.data.level) parts.push('Level: ' + d.data.level);
                if (d.data.taxonomyRoot) parts.push('Root: ' + d.data.taxonomyRoot);
                return parts.join('\n');
            });

        // Legend
        var legendDiv = d3.select(container).append('div')
            .attr('class', 'force-graph-legend mt-1');
        Object.keys(APQC_LEVEL_COLORS).forEach(function (level) {
            legendDiv.append('span').attr('class', 'force-graph-legend-item')
                .html('<span class="force-graph-legend-dot" style="background:' +
                    APQC_LEVEL_COLORS[level] + '"></span> ' + level);
        });
    }

    function onApqcFilterChange() {
        var checkbox = document.getElementById('graphApqcFilter');
        if (!checkbox) return;

        var area = document.getElementById('graphResultsArea');
        var content = document.getElementById('graphResultsContent');

        if (checkbox.checked) {
            var sequence = beginResult('apqc');
            if (area) area.style.display = '';
            if (content) {
                content.innerHTML =
                    '<div class="text-center text-muted py-2">' +
                    '<div class="spinner-border spinner-border-sm me-1" role="status"></div> ' +
                    'Loading APQC hierarchy&hellip;</div>';
            }
            fetchGraphData(function (context) { return AnalysisApi.apqcHierarchy(context); }, t('graph.apqc.title'), function (data) {
                if (!content || !isCurrentResult(sequence)) return;
                var nodes = data.nodes || [];
                content.innerHTML = renderEvidence(data.evidence) + '<div class="mb-1"><strong>' + escapeHtml(t('graph.apqc.title')) + '</strong> '
                    + '<span class="badge bg-secondary">' + escapeHtml(t('graph.apqc.processes', countNodes(nodes))) + '</span></div>'
                    + (nodes.length ? '<div id="apqcTreeContainer"></div>' : '<p role="status">' + escapeHtml(t('graph.apqc.no.data')) + '</p>');
                var treeContainer = document.getElementById('apqcTreeContainer');
                if (treeContainer) renderApqcTree(treeContainer, nodes);
            });
        } else {
            clearResults();
        }
    }

    function countNodes(nodes) {
        var count = 0;
        if (!nodes) return count;
        for (var i = 0; i < nodes.length; i++) {
            count++;
            if (nodes[i].children) count += countNodes(nodes[i].children);
        }
        return count;
    }

    // ── Bootstrap initialization ──────────────────────────────────────────────

    document.addEventListener('DOMContentLoaded', function () {
        var upBtn = document.getElementById('graphUpstreamBtn');
        var downBtn = document.getElementById('graphDownstreamBtn');
        var failBtn = document.getElementById('graphFailureBtn');
        var apqcCheckbox = document.getElementById('graphApqcFilter');

        document.getElementById('graphAllRelationTypes')?.addEventListener('change', function () {
            if (nodeQuery === 'upstream' || nodeQuery === 'downstream') clearResults();
        });
        if (upBtn) upBtn.addEventListener('click', onUpstreamClick);
        if (downBtn) downBtn.addEventListener('click', onDownstreamClick);
        if (failBtn) failBtn.addEventListener('click', onFailureClick);
        if (apqcCheckbox) apqcCheckbox.addEventListener('change', onApqcFilterChange);
        openUrlEntry();
    });
    ['taxonomy:analysis-invalidated', 'taxonomy:lifecycle-changed', 'taxonomy:architecture-reconciled'].forEach(function (event) {
        document.addEventListener(event, clearResults);
    });
    document.addEventListener('taxonomy:architecture-source-changed', function (event) {
        if (!sameEvidenceContext(resultContext, event.detail?.source)) clearResults();
    });
    document.addEventListener('taxonomy:entity-context-changed', function (event) {
        if (resultContext && !sameEvidenceContext(resultContext, event.detail?.architecture)) clearResults();
    });
    document.addEventListener('taxonomy:repository-context-changed', function (event) {
        if (event.detail?.selectionChanged) clearResults();
    });
    document.addEventListener('taxonomy:page-activated', function (event) {
        var visible = event.detail?.page === 'graph';
        viewer?.setActive(visible && diagramVisible);
        if (visible && !opening) refreshSelectedNode();
    });

    // ── Public API ────────────────────────────────────────────────────────────
    window.TaxonomyGraph = {
        renderEvidence: renderEvidence,
        isCurrentEvidence: isCurrentEvidence,
        sameEvidenceContext: sameEvidenceContext,
        beginResult: beginResult,
        isCurrentResult: isCurrentResult,
        setResultContext: setResultContext,
        clearResults: clearResults,
        openGraphExplorer: openGraphExplorer,
        openForNode: openForNode,
        selectNode: selectNode,
        populateNodeSuggestions: populateNodeSuggestions,
        fetchUpstream: fetchUpstream,
        fetchDownstream: fetchDownstream,
        fetchFailureImpact: fetchFailureImpact,
        showInModal: showInModal,
        renderNeighborhoodResult: renderNeighborhoodResult,
        renderFailureResult: renderFailureResult,
        renderElementsTable: renderElementsTable,
        renderRelationshipsTable: renderRelationshipsTable,
        attachNodeLinks: attachNodeLinks
    };

})();

/**
 * taxonomy-search.js — Search Panel module
 *
 * Exposes full-text, semantic, hybrid, and graph-semantic search
 * via the right-panel Search card. Also provides a "Find Similar"
 * action that can be triggered from any taxonomy node.
 */
(function () {
    'use strict';
    var t = TaxonomyI18n.t;

    const RESULT_WINDOW_SIZE = 50;
    const RELATION_BATCH_SIZE = 5;
    const NAVIGATION_COMPLETE_EVENT = 'taxonomy:search-navigation-complete';
    const MAX_FOCUS_ATTEMPTS = 4;
    let embeddingAvailable = false;
    let graphAvailable = false;
    let readinessGeneration = 0;
    let resultState = emptyResultState();
    let searchGeneration = 0;
    let activeSearchController = null;
    let architecture = null;

    const orientationMessages = {
        en: {
            summary: function (total, from, to) {
                return total + ' results. Showing ' + from + '–' + to + '.';
            },
            active: function (query, mode) {
                return 'Active search: “' + query + '” · Mode: ' + mode;
            },
            pathNone: 'Current taxonomy path: no result selected.',
            path: function (path) { return 'Current taxonomy path: ' + path; },
            previous: 'Previous relevant result',
            next: 'Next relevant result',
            back: 'Return to result summary',
            navigation: 'Search result navigation',
            results: 'Search results',
            position: function (position, total) {
                return 'Result ' + position + ' of ' + total + '.';
            },
            similar: 'similar nodes'
        },
        de: {
            summary: function (total, from, to) {
                return total + ' Ergebnisse. Angezeigt werden ' + from + '–' + to + '.';
            },
            active: function (query, mode) {
                return 'Aktive Suche: „' + query + '“ · Modus: ' + mode;
            },
            pathNone: 'Aktueller Taxonomiepfad: kein Ergebnis ausgewählt.',
            path: function (path) { return 'Aktueller Taxonomiepfad: ' + path; },
            previous: 'Vorheriges relevantes Ergebnis',
            next: 'Nächstes relevantes Ergebnis',
            back: 'Zur Ergebniszusammenfassung zurückkehren',
            navigation: 'Navigation der Suchergebnisse',
            results: 'Suchergebnisse',
            position: function (position, total) {
                return 'Ergebnis ' + position + ' von ' + total + '.';
            },
            similar: 'ähnliche Knoten'
        }
    };

    document.addEventListener('DOMContentLoaded', function () {
        const searchInput = document.getElementById('searchInput');
        const searchBtn = document.getElementById('searchBtn');
        const searchMode = document.getElementById('searchModeSelect');
        const searchMax = document.getElementById('searchMaxResults');
        const resultArea = document.getElementById('searchResultsArea');

        if (!searchBtn) return;

        searchBtn.addEventListener('click', function () {
            performSearch(
                searchInput.value.trim(),
                searchMode.value,
                parseInt(searchMax.value, 10));
        });
        searchInput.addEventListener('keydown', function (event) {
            if (event.key === 'Enter') {
                event.preventDefault();
                searchBtn.click();
            }
        });
        searchInput.addEventListener('input', function () {
            if (!searchInput.value.trim()) clearSearch();
            updateClearControl();
        });
        searchMode.addEventListener('change', updateSearchInputHelp);
        updateSearchInputHelp();
        const clearButton = document.getElementById('searchClearBtn');
        if (clearButton) clearButton.addEventListener('click', function () {
            clearSearch();
            searchInput.focus();
        });
        updateClearControl();
        if (resultArea) {
            resultArea.addEventListener('click', onResultAreaClick);
        }
        const dialog = document.getElementById('searchArchitectureDialog');
        dialog?.addEventListener('close', () => { if (!dialog.open) closeArchitecture(); });
        document.getElementById('searchArchitectureMore')?.addEventListener('click', loadRelationships);

        checkEmbeddingStatus();
    });
    document.addEventListener('taxonomy-i18n-loaded', updateSearchInputHelp);
    for (const event of ['taxonomy:architecture-scope-changed', 'taxonomy:architecture-source-changed',
            'taxonomy-api-auth-failure']) document.addEventListener(event, closeArchitecture);
    document.addEventListener('taxonomy:entity-context-changed', () => {
        if (architecture && architecture.selection !== selectedArchitecture()) closeArchitecture();
    });
    document.addEventListener('taxonomy:repository-context-changed', function (event) {
        if (event.detail?.selectionChanged === false || !document.getElementById('searchModeSelect')) return;
        discardResults();
        graphAvailable = false;
        updateSearchModes();
        checkEmbeddingStatus();
    });

    function emptyResultState() {
        return {
            nodes: [],
            query: '',
            mode: '',
            currentIndex: -1,
            windowStart: 0,
            prefixHtml: '',
            suffixHtml: '',
            currentPath: null,
            originWindowY: null,
            focusRequestId: 0
        };
    }

    function orientationText(key) {
        var language = String(document.documentElement.lang || 'en').toLowerCase();
        var messages = language.startsWith('de')
            ? orientationMessages.de
            : orientationMessages.en;
        var value = messages[key];
        var args = Array.prototype.slice.call(arguments, 1);
        return typeof value === 'function' ? value.apply(null, args) : value;
    }

    function beginSearchRequest(mode) {
        searchGeneration += 1;
        if (activeSearchController) {
            activeSearchController.abort();
        }
        activeSearchController = typeof AbortController === 'function'
            ? new AbortController()
            : null;
        // Only graph results come from the selected repository. Reference catalogue
        // reads still stop on logout, page exit, a new search or an explicit selection change.
        const options = { contextSensitive: mode === 'graph' };
        if (activeSearchController) options.signal = activeSearchController.signal;
        return {
            current: window.TaxonomyApiClient.captureContext(options),
            options: options,
            generation: searchGeneration
        };
    }

    function isCurrentSearch(request) {
        return request.generation === searchGeneration && request.current();
    }

    function shouldIgnoreSearchError(error, request) {
        return !isCurrentSearch(request)
            || (error && (error.name === 'AbortError' || error.code === 'ABORTED'));
    }

    function openSearchWorkspace() {
        var panel = document.getElementById('searchPanel');
        var catalogue = document.getElementById('leftPanel');
        if (catalogue && catalogue.classList.contains('d-none')
                && typeof window.navigateToPage === 'function') {
            window.navigateToPage('analyze');
        }
        // Open only disclosures that actually contain the search. This also
        // supports older embedding templates without opening unrelated tools.
        var ancestor = panel;
        while (ancestor) {
            if (String(ancestor.tagName).toLowerCase() === 'details') ancestor.open = true;
            ancestor = ancestor.parentElement;
        }
        return panel;
    }

    function checkEmbeddingStatus() {
        var generation = ++readinessGeneration;
        return window.TaxonomySearchApi.status()
            .then(function (response) {
                if (!response.ok) throw new Error('Embedding status is unavailable');
                return response.json();
            })
            .then(async function (data) {
                if (generation !== readinessGeneration) return;
                embeddingAvailable = data.available === true;
                updateEmbeddingBadge(data);
                var ready = false;
                if (data.modelAvailable === true || embeddingAvailable) {
                    try {
                        var response = await window.TaxonomySearchApi.graphReadiness();
                        ready = response.ok && (await response.json()).ready === true;
                    } catch (unavailable) { /* The selected source cannot currently be searched. */ }
                }
                if (generation !== readinessGeneration) return;
                graphAvailable = ready;
                updateSearchModes();
            })
            .catch(function () {
                if (generation !== readinessGeneration) return;
                embeddingAvailable = false;
                graphAvailable = false;
                updateEmbeddingBadge({ available: false });
                updateSearchModes();
            });
    }

    function updateEmbeddingBadge(data) {
        var badge = document.getElementById('embeddingStatusBadge');
        if (!badge) return;
        badge.classList.remove('d-none');
        if (data.available) {
            badge.classList.remove('bg-secondary');
            badge.classList.add('bg-info', 'text-dark');
            badge.textContent = t('search.embeddings.available', data.indexedNodes);
            badge.title = t(
                'search.embeddings.available.title',
                data.modelUrl || 'unknown');
        } else {
            badge.classList.remove('bg-info', 'text-dark');
            badge.classList.add('bg-secondary');
            badge.textContent = t('search.embeddings.unavailable');
            badge.title = t('search.embeddings.unavailable.title');
        }
    }

    function updateSearchModes() {
        var select = document.getElementById('searchModeSelect');
        if (!select) return;
        Array.from(select.options).forEach(function (option) {
            if (option.value === 'semantic'
                    || option.value === 'hybrid'
                    || option.value === 'graph') {
                var available = option.value === 'graph' ? graphAvailable : embeddingAvailable;
                option.disabled = !available;
                if (!available && option.selected) {
                    select.value = 'fulltext';
                }
            }
        });
        updateSearchInputHelp();
    }

    function updateSearchInputHelp() {
        var select = document.getElementById('searchModeSelect');
        var input = document.getElementById('searchInput');
        var help = document.getElementById('searchInputHelp');
        if (!select || !input || !help) return;
        var mode = ['semantic', 'hybrid', 'graph'].includes(select.value)
            ? select.value : 'fulltext';
        input.placeholder = t('search.input.' + mode + '.placeholder');
        help.textContent = t('search.input.' + mode + '.help');
    }

    function performSearch(query, mode, maxResults) {
        if (!query) { clearSearch(); return; }

        openSearchWorkspace();
        var request = beginSearchRequest(mode);
        var area = document.getElementById('searchResultsArea');
        resetResultState();
        area.style.display = 'block';
        area.innerHTML = '<div class="text-center text-muted py-2">'
            + '<div class="spinner-border spinner-border-sm" role="status"></div> '
            + t('search.searching') + '</div>';
        updateClearControl();

        window.TaxonomySearchApi.search(query, mode, maxResults, request.options)
            .then(function (response) {
                if (!response.ok) {
                    throw new Error('Search failed (' + response.status + ')');
                }
                return response.json();
            })
            .then(function (data) {
                if (!isCurrentSearch(request)) return;
                var context = { query: query, mode: mode, maxResults: maxResults };
                if (mode === 'graph') {
                    renderGraphSearchResults(data, context);
                } else {
                    renderSearchResults(data, context);
                }
            })
            .catch(function (error) {
                if (shouldIgnoreSearchError(error, request)) return;
                resetResultState();
                area.innerHTML = '<div class="text-danger small p-2" role="alert">⚠️ '
                    + escapeHtml(t('search.failed')) + '</div>';
            });
    }

    function renderSearchResults(nodes, context) {
        var area = document.getElementById('searchResultsArea');
        if (!nodes || nodes.length === 0) {
            resetResultState();
            area.innerHTML = '<div class="text-muted small p-2" role="status">'
                + t('search.no.results') + '</div>';
            return;
        }
        renderResultWorkspace(nodes, context || {}, '', '');
    }

    function renderGraphSearchResults(data, context) {
        var area = document.getElementById('searchResultsArea');
        var prefix = '';
        var suffix = '';
        if (data.summary) {
            prefix += '<div class="small fst-italic mb-2">'
                + escapeHtml(data.summary) + '</div>';
        }
        if (data.topRelationTypes
                && Object.keys(data.topRelationTypes).length > 0) {
            suffix += '<div class="small text-muted mt-2 mb-1">'
                + t('search.top.relation.types') + '</div>';
            suffix += '<div class="d-flex gap-1 flex-wrap">';
            Object.entries(data.topRelationTypes).forEach(function (entry) {
                suffix += '<span class="badge bg-secondary">'
                    + escapeHtml(entry[0]) + ' (' + entry[1] + ')</span>';
            });
            suffix += '</div>';
        }
        if (!data.matchedNodes || data.matchedNodes.length === 0) {
            resetResultState();
            area.innerHTML = prefix + suffix
                || '<div class="text-muted small p-2" role="status">'
                    + t('search.no.graph.results') + '</div>';
            return;
        }
        renderResultWorkspace(data.matchedNodes, context || {}, prefix, suffix);
    }

    function renderResultWorkspace(nodes, context, prefixHtml, suffixHtml) {
        resultState = {
            nodes: nodes.slice(),
            query: String(context.query || ''),
            mode: String(context.mode || 'fulltext'),
            currentIndex: -1,
            windowStart: 0,
            prefixHtml: prefixHtml || '',
            suffixHtml: suffixHtml || '',
            currentPath: null,
            originWindowY: null,
            focusRequestId: 0
        };
        renderResultWindow();
    }

    function renderResultWindow() {
        var area = document.getElementById('searchResultsArea');
        var total = resultState.nodes.length;
        if (!area || total === 0) return;

        var maximumStart = Math.max(0,
            Math.floor((total - 1) / RESULT_WINDOW_SIZE) * RESULT_WINDOW_SIZE);
        resultState.windowStart = Math.min(
            Math.max(0, resultState.windowStart), maximumStart);
        var end = Math.min(total, resultState.windowStart + RESULT_WINDOW_SIZE);
        var filters = orientationText(
            'active',
            resultState.query,
            resultState.mode === 'similar'
                ? orientationText('similar')
                : t('search.mode.' + resultState.mode));
        var path = resultState.currentPath
            ? orientationText('path', resultState.currentPath)
            : orientationText('pathNone');

        var html = resultState.prefixHtml;
        html += '<div class="search-result-orientation border rounded bg-body-tertiary p-2 mb-2">';
        html += '<div id="searchResultSummary" class="fw-semibold small" role="status" '
            + 'tabindex="-1">'
            + escapeHtml(orientationText(
                'summary', total, resultState.windowStart + 1, end)) + '</div>';
        html += '<div id="searchActiveFilters" class="small text-body-secondary">'
            + escapeHtml(filters) + '</div>';
        html += '<div id="searchCurrentPath" class="small text-body-secondary" '
            + 'aria-live="polite">' + escapeHtml(path) + '</div>';
        html += '<div class="d-flex flex-wrap gap-1 mt-2" role="group" '
            + 'aria-label="' + escapeHtml(orientationText('navigation')) + '">';
        html += navigationButton('previous', orientationText('previous'), '←');
        html += navigationButton('next', orientationText('next'), '→');
        html += navigationButton('summary', orientationText('back'), '↩');
        if (resultState.mode === 'hybrid' && document.getElementById('searchArchitectureDialog')?.showModal
                && window.d3 && window.TaxonomyPreviewModel && window.TaxonomyImpactMap?.render) {
            html += '<button type="button" class="btn btn-sm btn-outline-primary" id="searchArchitectureBtn" '
                + 'aria-haspopup="dialog" aria-controls="searchArchitectureDialog">'
                + escapeHtml(t('search.architecture.open')) + '</button>';
        }
        html += '</div></div>';
        html += '<div class="list-group list-group-flush search-results-list" '
            + 'role="list" aria-label="' + escapeHtml(orientationText('results')) + '">';

        for (var index = resultState.windowStart; index < end; index += 1) {
            var node = resultState.nodes[index];
            var percentage = typeof node.matchPercentage === 'number'
                ? node.matchPercentage
                : '';
            var percentageBadge = percentage !== ''
                ? '<span class="badge bg-success ms-auto">'
                    + percentage + '%</span>'
                : '';
            var current = index === resultState.currentIndex;
            html += '<div class="search-result-position" role="listitem" '
                + 'aria-posinset="' + (index + 1) + '" aria-setsize="' + total + '">';
            html += '<a href="#" class="list-group-item list-group-item-action '
                + 'py-1 px-2 d-flex align-items-center search-result-item" data-code="'
                + escapeHtml(node.code) + '" data-result-index="' + index + '"'
                + (current ? ' aria-current="true"' : '') + '>';
            html += '<span class="search-result-code fw-semibold me-1">'
                + escapeHtml(node.code) + '</span> ';
            html += '<span class="search-result-name text-truncate flex-grow-1">'
                + escapeHtml((document.documentElement.lang?.toLowerCase().startsWith('de') && node.nameDe) || node.nameEn || node.name || '') + '</span>';
            html += percentageBadge;
            html += '</a></div>';
        }
        html += '</div>' + resultState.suffixHtml;
        area.innerHTML = html;
        area.dataset.totalResults = String(total);
        area.dataset.renderedResults = String(end - resultState.windowStart);
        area.dataset.windowSize = String(RESULT_WINDOW_SIZE);
        area.dataset.currentIndex = String(resultState.currentIndex);
        delete area.dataset.navigationAction;
        delete area.dataset.navigationFocusTarget;
        delete area.dataset.navigationFocusConfirmed;
        updateNavigationButtons();
    }

    function navigationButton(action, label, symbol) {
        return '<button type="button" class="btn btn-sm btn-outline-secondary" '
            + 'data-search-result-nav="' + action + '" aria-label="'
            + escapeHtml(label) + '" title="' + escapeHtml(label) + '">'
            + symbol + ' <span class="d-none d-sm-inline">'
            + escapeHtml(label) + '</span></button>';
    }

    function updateNavigationButtons() {
        var area = document.getElementById('searchResultsArea');
        if (!area) return;
        var total = resultState.nodes.length;
        var previous = area.querySelector('[data-search-result-nav="previous"]');
        var next = area.querySelector('[data-search-result-nav="next"]');
        var summary = area.querySelector('[data-search-result-nav="summary"]');
        if (previous) {
            previous.disabled = total === 0 || resultState.currentIndex <= 0;
        }
        if (next) {
            next.disabled = total === 0 || resultState.currentIndex >= total - 1;
        }
        if (summary) summary.disabled = resultState.currentIndex < 0;
    }

    function onResultAreaClick(event) {
        if (event.target.closest('#searchArchitectureBtn')) {
            openArchitecture();
            return;
        }
        var navigation = event.target.closest('[data-search-result-nav]');
        if (navigation) {
            event.preventDefault();
            navigateByAction(navigation.dataset.searchResultNav);
            return;
        }
        var item = event.target.closest('.search-result-item[data-result-index]');
        if (!item) return;
        event.preventDefault();
        navigateToResult(
            parseInt(item.dataset.resultIndex, 10),
            false,
            'select');
    }

    function closeArchitecture() {
        if (!architecture) return;
        const {controller, viewer, dialog} = architecture;
        architecture = null;
        controller.abort();
        viewer?.destroy();
        if (dialog.open) dialog.close();
    }

    function selectedArchitecture() {
        const source = window.TaxonomyAppChrome?.getContext?.()?.architecture;
        return JSON.stringify([source?.repositoryId, source?.workspaceId, source?.workspaceScopeKey,
            source?.branch, source?.commit, source?.commitId, source?.revision]);
    }

    function openArchitecture() {
        if (resultState.mode !== 'hybrid' || !resultState.nodes.length || architecture?.dialog.open) return;
        closeArchitecture();
        const dialog = document.getElementById('searchArchitectureDialog');
        architecture = {dialog, controller:new AbortController(), checked:0, relationships:new Map(),
            selection:selectedArchitecture()};
        document.getElementById('searchArchitectureQuery').textContent = t('search.architecture.query', resultState.query);
        document.getElementById('searchArchitectureMore').hidden = true;
        dialog.showModal();
        renderArchitecture(architecture, resultState.nodes);
        loadRelationships();
    }

    async function loadRelationships() {
        const view = architecture;
        if (!view || view.loading) return;
        const more = document.getElementById('searchArchitectureMore');
        const status = document.getElementById('searchArchitectureStatus');
        const hits = resultState.nodes;
        const batch = hits.slice(view.checked, view.checked + RELATION_BATCH_SIZE);
        if (!batch.length) return;
        const restoreFocus = document.activeElement === more;
        view.loading = more.disabled = true;
        const previousSize = view.relationships.size;
        status.textContent = t('search.architecture.loading', view.checked + 1, view.checked + batch.length, hits.length);
        try {
            const {source, edges, truncated} = await window.TaxonomySearchApi.hybridRelationships(
                batch.map(node => node.code), view.source, view.controller.signal);
            if (view !== architecture || !view.dialog.open) return;
            if (view.selection !== selectedArchitecture()) return closeArchitecture();
            view.source = source;
            view.checked += batch.length;
            view.truncated ||= truncated;
            for (const edge of edges) {
                if (!edge.sourceCode || !edge.targetCode || edge.sourceCode === edge.targetCode || !edge.relationType) continue;
                const key = JSON.stringify([edge.sourceCode, edge.targetCode, edge.relationType, edge.bidirectional === true]);
                view.relationships.set(key, edge);
            }
            status.textContent = t('search.architecture.source', view.checked, hits.length, source.repositoryId,
                source.workspaceId || t('relations.projection.central'), source.branch, source.commit.slice(0, 12));
            if (view.truncated) status.textContent += ' ' + t('search.architecture.truncated');
            more.hidden = view.checked === hits.length;
        } catch (error) {
            if (view !== architecture || !view.dialog.open) return;
            view.controller.abort();
            view.relationships.clear();
            more.hidden = true;
            status.textContent = t('search.architecture.unavailable');
        }
        view.loading = more.disabled = false;
        if (previousSize !== view.relationships.size) renderArchitecture(view, hits);
        if (restoreFocus && document.activeElement === document.body) {
            (more.hidden ? view.dialog.querySelector('form button') : more).focus({preventScroll:true});
        }
    }

    // Keep rank separate from percentages. A hit stays direct even when it is also
    // another hit's neighbour. Only the original search rows can anchor a lookup.
    function renderArchitecture(view, hits) {
        const nodes = new Map();
        hits.forEach((hit, index) => {
            if (!hit.code || nodes.has(hit.code)) return;
            nodes.set(hit.code, {code:hit.code, nameEn:hit.nameEn || hit.name, nameDe:hit.nameDe,
                taxonomyRoot:hit.taxonomyRoot, architectureCandidate:true, retrievalProvenance:'DIRECT',
                searchRank:index + 1, sourceOrder:index});
        });
        const relationships = [...view.relationships.values()];
        function addNeighbor(code, name) {
            if (!nodes.has(code)) nodes.set(code, {code, nameEn:name, architectureCandidate:true,
                retrievalProvenance:'RECORDED_RELATION', sourceOrder:hits.length + nodes.size});
        }
        for (const edge of relationships) {
            addNeighbor(edge.sourceCode, edge.sourceName);
            addNeighbor(edge.targetCode, edge.targetName);
        }
        // The relation DTO has English display names only. Resolve translated
        // titles and layers from the browser's existing reference catalogue.
        function localize(entries) {
            for (const entry of entries || []) {
                const node = nodes.get(entry.code);
                if (node) {
                    node.taxonomyRoot ||= entry.taxonomyRoot;
                    node.nameDe ||= entry.nameDe;
                    node.nameEn ||= entry.nameEn || entry.name;
                }
                if (entry.children) localize(entry.children);
            }
        }
        if (relationships.length) localize(window.TaxonomyState?.taxonomyData);
        const model = window.TaxonomyPreviewModel.create({method:'CATALOGUE_HYBRID', nodes:[...nodes.values()], relationships},
            {language:document.documentElement.lang, sourceKey:view.source?.commit});
        const graph = document.getElementById('searchArchitectureGraph');
        if (!view.viewer) {
            view.viewer = window.TaxonomyImpactMap.render(graph, model.includedElements,
                model.includedRelationships, {preview:true, hybrid:true});
        } else {
            view.viewer.update(model.includedElements, model.includedRelationships);
            const state = view.viewer.diagram.getState();
            if (!state.selectedNodeId && !state.selectedEdgeId && state.mode === 'overview'
                    && graph.querySelector('.impact-map-workbench')?.dataset.fitState !== 'user-controlled') {
                view.viewer.diagram.fit({initial:true});
            }
        }
    }

    function navigateByAction(action) {
        if (action === 'summary') {
            returnToSummary();
            return;
        }
        var total = resultState.nodes.length;
        if (total === 0) return;
        var index;
        if (resultState.currentIndex < 0) {
            index = action === 'previous' ? total - 1 : 0;
        } else {
            index = action === 'previous'
                ? Math.max(0, resultState.currentIndex - 1)
                : Math.min(total - 1, resultState.currentIndex + 1);
        }
        navigateToResult(index, true, action);
    }

    function navigateToResult(index, restoreResultFocus, action) {
        if (!Number.isInteger(index)
                || index < 0
                || index >= resultState.nodes.length) return;
        var area = document.getElementById('searchResultsArea');
        if (resultState.originWindowY === null) {
            resultState.originWindowY = window.scrollY;
        }
        var focusRequestId = ++resultState.focusRequestId;
        resultState.currentIndex = index;
        var requiredStart = Math.floor(index / RESULT_WINDOW_SIZE) * RESULT_WINDOW_SIZE;
        if (requiredStart !== resultState.windowStart) {
            resultState.windowStart = requiredStart;
            renderResultWindow();
        } else {
            area.querySelectorAll('.search-result-item[aria-current]')
                .forEach(function (element) { element.removeAttribute('aria-current'); });
            var current = area.querySelector(
                '.search-result-item[data-result-index="' + index + '"]');
            if (current) current.setAttribute('aria-current', 'true');
            area.dataset.currentIndex = String(index);
            updateNavigationButtons();
        }

        var node = resultState.nodes[index];
        window.TaxonomyGraph?.selectNode?.(node.code);
        announceResultPosition(index);
        highlightNodeInTree(node.code, function (treeNode) {
            updateCurrentPath(treeNode, node.code);
            var focusTarget = restoreResultFocus ? 'result' : 'tree';
            completeNavigationFocus({
                requestId: focusRequestId,
                action: action || 'select',
                index: index,
                code: node.code,
                focusTarget: focusTarget,
                scrollBlock: restoreResultFocus ? 'nearest' : 'center',
                resolveTarget: restoreResultFocus
                    ? function () {
                        return area.querySelector(
                            '.search-result-item[data-result-index="'
                                + index + '"]');
                    }
                    : function () { return findTreeFocusTarget(node.code); }
            });
        });
    }

    function completeNavigationFocus(options) {
        var attempts = 0;

        function publish(target, confirmed) {
            if (resultState.focusRequestId !== options.requestId) return;
            var area = document.getElementById('searchResultsArea');
            var active = document.activeElement;
            var detail = {
                action: options.action,
                index: options.index,
                code: options.code,
                focusTarget: options.focusTarget,
                focusConfirmed: confirmed,
                activeElementId: active && active.id ? active.id : '',
                activeElementClass: active && active.className
                    ? String(active.className)
                    : '',
                activeElementTag: active && active.tagName
                    ? active.tagName.toLowerCase()
                    : ''
            };
            if (area) {
                area.dataset.navigationAction = detail.action;
                area.dataset.navigationFocusTarget = detail.focusTarget;
                area.dataset.navigationFocusConfirmed = String(confirmed);
            }
            document.dispatchEvent(new CustomEvent(
                NAVIGATION_COMPLETE_EVENT,
                { detail: detail }));
        }

        function attempt() {
            if (resultState.focusRequestId !== options.requestId) return;
            var target = options.resolveTarget();
            if (!target || !target.isConnected) {
                attempts += 1;
                if (attempts < MAX_FOCUS_ATTEMPTS) {
                    requestAnimationFrame(attempt);
                } else {
                    publish(target, false);
                }
                return;
            }

            target.scrollIntoView({
                behavior: 'auto',
                block: options.scrollBlock || 'nearest'
            });
            target.focus({ preventScroll: true });
            requestAnimationFrame(function () {
                if (resultState.focusRequestId !== options.requestId) return;
                var stableTarget = options.resolveTarget();
                if (stableTarget && document.activeElement === stableTarget) {
                    publish(stableTarget, true);
                    return;
                }
                attempts += 1;
                if (attempts < MAX_FOCUS_ATTEMPTS) {
                    requestAnimationFrame(attempt);
                } else {
                    publish(stableTarget, false);
                }
            });
        }

        requestAnimationFrame(attempt);
    }

    function announceResultPosition(index) {
        var message = orientationText(
            'position', index + 1, resultState.nodes.length);
        var status = document.getElementById('a11yStatus');
        if (status) {
            status.textContent = '';
            requestAnimationFrame(function () { status.textContent = message; });
        }
    }

    function updateCurrentPath(node, fallbackCode) {
        var segments = [];
        var current = node && node.closest('.tax-node');
        while (current) {
            if (current.dataset && current.dataset.code) {
                segments.unshift(current.dataset.code);
            }
            var parent = current.parentElement;
            current = parent ? parent.closest('.tax-node') : null;
        }
        resultState.currentPath = segments.length > 0
            ? segments.join(' › ')
            : fallbackCode;
        var target = document.getElementById('searchCurrentPath');
        if (target) {
            target.textContent = orientationText('path', resultState.currentPath);
        }
    }

    function returnToSummary() {
        var area = document.getElementById('searchResultsArea');
        var summary = document.getElementById('searchResultSummary');
        if (!area || !summary) return;
        var focusRequestId = ++resultState.focusRequestId;
        area.scrollTop = 0;
        if (resultState.originWindowY !== null) {
            window.scrollTo({ top: resultState.originWindowY, behavior: 'auto' });
        }
        completeNavigationFocus({
            requestId: focusRequestId,
            action: 'summary',
            index: resultState.currentIndex,
            code: resultState.currentIndex >= 0
                ? resultState.nodes[resultState.currentIndex].code
                : '',
            focusTarget: 'summary',
            scrollBlock: 'nearest',
            resolveTarget: function () {
                return document.getElementById('searchResultSummary');
            }
        });
    }

    function highlightNodeInTree(code, completed) {
        document.querySelectorAll('.search-highlight').forEach(function (element) {
            element.classList.remove('search-highlight');
        });

        var currentView = window.TaxonomyState
            ? window.TaxonomyState.currentView
            : null;
        if (currentView !== 'list'
                && window.TaxonomyBrowse
                && window.TaxonomyBrowse.switchView) {
            var completedOnce = false;
            var tree = document.getElementById('taxonomyTree');
            var finish = function () {
                if (completedOnce) return;
                completedOnce = true;
                document.removeEventListener(
                    'taxonomy:view-rendered', onViewRendered);
                completed(revealNodeInTree(code));
            };
            var onViewRendered = function (event) {
                if (event.detail && event.detail.view === 'list') {
                    finish();
                }
            };
            document.addEventListener(
                'taxonomy:view-rendered', onViewRendered);
            window.TaxonomyBrowse.switchView('list');
            if (tree && tree.dataset.viewRendered === 'list') {
                finish();
            }
            return;
        }
        completed(revealNodeInTree(code));
    }

    function findTreeNode(code) {
        if (window.TaxonomyBrowse && window.TaxonomyBrowse.findRenderedNode) {
            return window.TaxonomyBrowse.findRenderedNode(code);
        }
        return Array.from(document.querySelectorAll('.tax-node'))
            .find(function (candidate) {
                return candidate.dataset && candidate.dataset.code === code;
            }) || null;
    }

    function findTreeFocusTarget(code) {
        var node = findTreeNode(code);
        if (!node) return null;
        if (!node.getAttribute('data-taxonomy-container')) return node.querySelector(':scope > .tax-node-header[role="treeitem"]');
        return node.querySelector(':scope > .tax-container-heading > .tax-container-toggle')
            || node.querySelector(':scope > .tax-container-heading');
    }

    function revealNodeInTree(code) {
        if (window.TaxonomyBrowse && window.TaxonomyBrowse.ensureNodeRendered) {
            window.TaxonomyBrowse.ensureNodeRendered(
                code,
                window.TaxonomyState ? window.TaxonomyState.currentScores : null);
        }
        var node = findTreeNode(code);
        var filter = document.getElementById('diagramRelevanceFilter');
        var state = window.TaxonomyState;
        function containsCode(nodes) {
            return (nodes || []).some(function (entry) {
                return entry.code === code || containsCode(entry.children);
            });
        }
        if (!node && filter && filter.value !== 'all' && state
                && containsCode(state.taxonomyData) && window.TaxonomyBrowse?.renderView) {
            // A deliberate search selection may reveal an unassessed/zero node.
            // Keep the displayed filter honest instead of adding hidden exceptions.
            filter.value = 'all';
            window.TaxonomyBrowse.renderView(state.taxonomyData, state.currentScores);
            window.TaxonomyBrowse.ensureNodeRendered?.(code, state.currentScores);
            node = findTreeNode(code);
        }
        if (!node) return null;

        var ancestor = node.parentElement;
        while (ancestor) {
            if (ancestor.classList
                    && ancestor.classList.contains('tax-children')) {
                var parentNode = ancestor.parentElement;
                if (parentNode) {
                    if (window.TaxonomyBrowse && window.TaxonomyBrowse.setNodeExpanded) {
                        window.TaxonomyBrowse.setNodeExpanded(parentNode, true);
                    } else {
                        ancestor.style.display = '';
                        parentNode.querySelector(':scope > .tax-node-header')?.setAttribute('aria-expanded', 'true');
                        var toggle = parentNode.querySelector(
                            ':scope > .tax-node-header > .tax-toggle');
                        if (toggle) toggle.textContent = '▼';
                    }
                }
            }
            ancestor = ancestor.parentElement;
        }

        var header = node.querySelector(':scope > .tax-node-header')
            || node.querySelector(':scope > .tax-container-heading');
        if (!header) return node;
        header.classList.add('search-highlight');
        if (node.getAttribute('data-taxonomy-container')) {
            header.scrollIntoView({ behavior: 'auto', block: 'center' });
            var focusTarget = findTreeFocusTarget(code);
            if (focusTarget === header) header.setAttribute('tabindex', '-1');
            return focusTarget;
        }
        var tree = node.closest('[role="tree"]') || document.getElementById('taxonomyTree');
        tree.querySelectorAll('[role="treeitem"][tabindex="0"]')
            .forEach(function (item) { item.setAttribute('tabindex', '-1'); });
        header.setAttribute('tabindex', '0');
        header.scrollIntoView({ behavior: 'auto', block: 'center' });
        return header;
    }

    function findSimilar(code) {
        var request = beginSearchRequest('similar');
        var area = document.getElementById('searchResultsArea');
        var panel = openSearchWorkspace();
        if (panel) {
            panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }
        if (area) {
            resetResultState();
            area.style.display = 'block';
            area.innerHTML = '<div class="text-center text-muted py-2">'
                + '<div class="spinner-border spinner-border-sm" role="status"></div> '
                + t('search.finding.similar') + '</div>';
            updateClearControl();
        }

        window.TaxonomySearchApi.similar(code, 10, request.options)
            .then(function (response) {
                if (!response.ok) throw new Error('Failed (' + response.status + ')');
                return response.json();
            })
            .then(function (nodes) {
                if (!isCurrentSearch(request)) return;
                renderSearchResults(nodes, {
                    query: code,
                    mode: 'similar',
                    maxResults: 10
                });
            })
            .catch(function (error) {
                if (shouldIgnoreSearchError(error, request)) return;
                resetResultState();
                if (area) {
                    area.innerHTML = '<div class="text-danger small p-2" role="alert">⚠️ '
                        + escapeHtml(t('search.similar.failed')) + '</div>';
                }
            });
    }

    function resetResultState() {
        closeArchitecture();
        resultState = emptyResultState();
        document.querySelectorAll('.search-highlight').forEach(function (element) {
            element.classList.remove('search-highlight');
        });
        var area = document.getElementById('searchResultsArea');
        if (area) {
            delete area.dataset.totalResults;
            delete area.dataset.renderedResults;
            delete area.dataset.windowSize;
            delete area.dataset.currentIndex;
            delete area.dataset.navigationAction;
            delete area.dataset.navigationFocusTarget;
            delete area.dataset.navigationFocusConfirmed;
        }
    }

    var escapeHtml = TaxonomyUtils.escapeHtml;

    function updateClearControl() {
        var control = document.getElementById('searchClearBtn');
        var input = document.getElementById('searchInput');
        var area = document.getElementById('searchResultsArea');
        if (control) control.hidden = !(input && input.value.trim())
            && !(area && area.style.display === 'block');
    }

    function discardResults() {
        searchGeneration += 1;
        if (activeSearchController) activeSearchController.abort();
        activeSearchController = null;
        resetResultState();
        var area = document.getElementById('searchResultsArea');
        if (area) { area.innerHTML = ''; area.style.display = 'none'; }
        updateClearControl();
    }

    function clearSearch() {
        var input = document.getElementById('searchInput');
        if (input) input.value = '';
        discardResults();
    }

    window.TaxonomySearch = {
        findSimilar: findSimilar,
        performSearch: performSearch,
        clearSearch: clearSearch,
        checkEmbeddingStatus: checkEmbeddingStatus,
        isEmbeddingAvailable: function () { return embeddingAvailable; },
        resultWindowSize: RESULT_WINDOW_SIZE,
        resultDiagnostics: function () {
            var area = document.getElementById('searchResultsArea');
            return {
                total: resultState.nodes.length,
                rendered: area
                    ? area.querySelectorAll('.search-result-item').length
                    : 0,
                currentIndex: resultState.currentIndex,
                windowStart: resultState.windowStart,
                navigationAction: area
                    ? area.dataset.navigationAction || ''
                    : '',
                navigationFocusTarget: area
                    ? area.dataset.navigationFocusTarget || ''
                    : '',
                navigationFocusConfirmed: area
                    ? area.dataset.navigationFocusConfirmed === 'true'
                    : false
            };
        }
    };
})();

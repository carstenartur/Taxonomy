/* Read-only catalogue preview. The full analysis and its saved scores have their own lifecycle. */
(function () {
    'use strict';
    const byId = id => document.getElementById(id);
    const panel = byId('analysisPreview');
    if (!panel) return;
    const input = byId('businessText');
    const live = byId('analysisPreviewLive');
    if (live) live.checked = panel.open;
    const status = byId('analysisPreviewStatus');
    const results = byId('analysisPreviewResults');
    const tree = byId('analysisPreviewTree');
    const associations = byId('analysisPreviewAssociations');
    const relationships = byId('analysisPreviewRelationships');
    const preparedRelationships = byId('analysisPreviewPreparedRelationships');
    const retry = byId('analysisPreviewRetry');
    const t = (key, ...args) => window.TaxonomyI18n.t('analysis.preview.' + key, ...args);
    let page = window.location.hash.slice(1) || 'analyze';
    let timer, pendingRun, controller, requestKey, admittedContext;
    let lastStarted = -Infinity, composing = false;
    let generation = 0, basis, owner, confirmed, localStatus, accountAllowed = false;
    const action = byId('analysisPreviewRefine'), refinement = byId('analysisPreviewRefinement');
    const autoRefine = byId('analysisPreviewAutoRefine');
    let automatic, attemptedBasis;
    const architectureLink = byId('analysisPreviewArchitectureLink');
    const components = byId('analysisPreviewComponents');
    const graph = byId('analysisPreviewGraph'), graphButton = byId('analysisPreviewGraphButton');
    const layersButton = byId('analysisPreviewLayersButton'), treeButton = byId('analysisPreviewTreeButton');
    const graphFallback = byId('analysisPreviewGraphFallback');
    let previewModel, graphOwner, graphSource, graphModel, graphActive = false, architectureMode = 'graph';
    const assessedLabels = new Map();
    const componentGroups = new Map();
    const pendingImports = new Set();
    let layoutSource;
    const decimal = new Intl.NumberFormat(document.documentElement.lang, {maximumFractionDigits:1});

    function assessmentLabel(code) {
        const span = element('span', '', 'analysis-preview-assessed d-inline-block ms-2');
        if (!assessedLabels.has(code)) assessedLabels.set(code, []);
        assessedLabels.get(code).push(span);
        return span;
    }

    function position(parent, child, index) {
        if (parent.children[index] === child) return;
        const before = parent.children[index];
        if (before) parent.insertBefore(child, before);
        else parent.append(child);
    }

    function componentLayout(nodes, byCode, source) {
        if (!components) return;
        const groups = new Map();
        const candidates = nodes.filter(node => node.architectureCandidate === true);
        candidates.sort((a,b) => a.taxonomyRoot.localeCompare(b.taxonomyRoot)
            || (a.sourceOrder ?? Infinity) - (b.sourceOrder ?? Infinity) || a.code.localeCompare(b.code));
        for (const node of candidates) {
            if (!groups.has(node.taxonomyRoot)) groups.set(node.taxonomyRoot, []);
            groups.get(node.taxonomyRoot).push(node);
        }
        const selected = JSON.stringify([window.TaxonomyArchitectureWorkflow?.getScope?.(),
            source.catalogueRevision, source.commit, source.semanticRevision]);
        if (selected !== layoutSource) {
            components.replaceChildren();
            componentGroups.clear();
            layoutSource = selected;
        }
        for (const [root, group] of componentGroups) {
            if (!groups.has(root)) { group.section.remove(); componentGroups.delete(root); }
        }
        if (!groups.size) { components.textContent = t('noComponents'); return; }
        if (!componentGroups.size) components.replaceChildren();
        let column = 0;
        for (const [root, entries] of groups) {
            let group = componentGroups.get(root);
            if (!group) {
                group = {section:element('section'), list:element('ul'), cards:new Map()};
                group.section.append(element('h3', byCode.has(root) ? label(byCode.get(root)) : root, 'h6'), group.list);
                componentGroups.set(root, group);
            }
            position(components, group.section, column++);
            const retained = new Set(entries.map(node => node.code));
            for (const [code, card] of group.cards) {
                if (!retained.has(code)) { card.row.remove(); group.cards.delete(code); }
            }
            entries.forEach((node, index) => {
                let card = group.cards.get(node.code);
                if (!card) {
                    card = {row:element('li'), local:element('small'), assessed:element('small', '', 'analysis-preview-assessed')};
                    card.row.dataset.code = node.code;
                    card.row.append(element('span',label(node),'d-block'), card.local, card.assessed);
                    group.cards.set(node.code,card);
                }
                card.local.textContent = node.retrievalProvenance === 'PREPARED_RELATION'
                    ? t('preparedOrigin') : node.score == null ? '' : t('localScore', decimal.format(node.score));
                card.assessed.textContent = '';
                assessedLabels.get(node.code).push(card.assessed);
                position(group.list, card.row, index);
            });
        }
    }

    function destroyGraph() {
        graphOwner?.destroy();
        graphOwner = graphSource = graphModel = null;
        graphActive = false;
        graph?.replaceChildren();
    }

    function presentArchitecture() {
        const available = Boolean(graph && window.d3 && window.TaxonomyImpactMap?.render);
        const showGraph = available && architectureMode === 'graph';
        const visible = showGraph && !results.hidden;
        const showTree = architectureMode === 'tree';
        if (graph) graph.hidden = !visible;
        if (components) components.hidden = showGraph || showTree;
        tree.hidden = Boolean(treeButton) && !showTree;
        if (byId('analysisPreviewTreeHeading')) byId('analysisPreviewTreeHeading').hidden = !showTree;
        if (byId('analysisPreviewComponentsHeading')) byId('analysisPreviewComponentsHeading').hidden = showTree;
        if (graphButton) {
            graphButton.disabled = !available;
            graphButton.setAttribute('aria-pressed', String(showGraph));
        }
        layersButton?.setAttribute('aria-pressed', String(!showGraph && !showTree));
        treeButton?.setAttribute('aria-pressed', String(showTree));
        for (const button of [graphButton,layersButton,treeButton]) {
            const selected = button?.getAttribute('aria-pressed') === 'true';
            button?.classList.toggle('btn-primary', selected);
            button?.classList.toggle('btn-outline-secondary', !selected);
        }
        if (graphFallback) graphFallback.hidden = available || showTree;
        if (!previewModel) return;
        if (graphOwner && graphSource !== previewModel.sourceKey) destroyGraph();
        if (!graphOwner && visible) {
            graphOwner = window.TaxonomyImpactMap.render(graph, previewModel.includedElements,
                previewModel.includedRelationships, {preview:true});
            graphSource = previewModel.sourceKey;
            graphModel = previewModel;
            graphActive = true;
        }
        if (!graphOwner) return;
        if (graphActive && !visible) { graphOwner.setActive(false); graphActive = false; }
        if (graphModel !== previewModel) {
            graphOwner.update(previewModel.includedElements, previewModel.includedRelationships);
            graphModel = previewModel;
        }
        if (!graphActive && visible) { graphOwner.setActive(true); graphActive = true; }
    }

    function currentContext() {
        const account = window.TaxonomyRoleSurface?.getContext?.();
        return JSON.stringify([window.TaxonomyAnalysisScope.read(),
            window.TaxonomyAnalysisSession?.state?.().workspaceId, account?.username, account?.analysisExecutionAllowed,
            account?.architectureMutationAllowed,
            window.TaxonomyArchitectureWorkflow?.getScope?.(), window.location.search,
            window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.(), byId('providerSelect')?.value,
            Boolean(byId('interactiveMode')?.checked), Boolean(byId('includeArchitectureView')?.checked),
            window.TaxonomyContentLanguage?.analysis?.()]);
    }

    function currentBasis() {
        return JSON.stringify([input.value.trim(), currentContext()]);
    }

    function clearDetail() {
        cancelAutomatic();
        const prior = owner; owner = null; prior?.abort();
        for (const pending of pendingImports) pending.abort();
        pendingImports.clear();
        confirmed = null;
        for (const labels of assessedLabels.values()) for (const span of labels) span.textContent = '';
        assessedLabels.clear();
        if (previewModel?.includedElements.some(node => node.assessmentLabel != null || node.assessedRelevance != null)) {
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, {});
            presentArchitecture();
        }
        for (const button of preparedRelationships?.querySelectorAll('button') || []) button.disabled = true;
        if (action) { action.disabled = true; action.hidden = true; }
        if (architectureLink) architectureLink.hidden = true;
        if (refinement) refinement.textContent = '';
    }

    function providerLabel() {
        const picker = byId('providerSelect');
        return picker?.selectedOptions?.[0]?.textContent?.trim() || picker?.value || t('serverDefault');
    }

    function basisMatches(selected) {
        try { return selected === currentBasis(); } catch (_) { return false; }
    }

    function cancelAutomatic() {
        if (!automatic) return;
        clearTimeout(automatic.timer);
        automatic = null;
    }

    function scheduleAutomatic() {
        const provider = byId('providerSelect')?.value;
        if (!autoRefine?.checked || !panel.open || page !== 'analyze' || automatic || attemptedBasis === basis
            || !provider || ['LOCAL_ONNX','MANUAL'].includes(provider) || !window.TaxonomyReferenceApi?.aiStatus) return;
        const pending = {}, selected = basis, source = confirmed;
        automatic = pending;
        const current = () => automatic === pending && autoRefine.checked && panel.open && page === 'analyze'
            && source === confirmed && selected === basis && basisMatches(selected) && !owner && !action.disabled;
        pending.timer = setTimeout(async () => {
            if (!current()) {
                if (automatic === pending) cancelAutomatic();
                return;
            }
            attemptedBasis = selected;
            let configured = false;
            try {
                const response = await window.TaxonomyReferenceApi.aiStatus(provider);
                if (response.ok) {
                    const state = await response.json();
                    configured = state.availableProviders?.includes(provider)
                        && (provider !== 'CUSTOM_OPENAI' || state.available && state.connectionStatus === 'REACHABLE');
                }
            } catch (_) {
                // Preserve the explicit action when the automatic preflight fails.
            }
            if (current()) {
                if (configured) beginDetail();
                else refinement.textContent = t('autoUnavailable', providerLabel());
            }
            if (automatic === pending) cancelAutomatic();
        }, 1500);
    }

    function widensScope(plan, state) {
        if (!['EXTEND','REUSE'].includes(plan?.kind)) return false;
        const requested = plan.request?.analysisScope?.taxonomyRoots;
        if (requested?.length === 0) return false;
        const retained = state?.lastAnalysisScope || state?.recoveryContext?.acceptedAnalysisScope
            || state?.recoveryContext?.request?.analysisScope;
        const priorRoots = retained?.taxonomyRoots;
        return !requested || !priorRoots?.length || priorRoots.some(root => !requested.includes(root));
    }

    function changesCandidateScope(plan, state) {
        if (!['EXTEND','RELATIONS'].includes(plan?.kind)) return false;
        const prior = state?.lastAnalysisScope || state?.recoveryContext?.acceptedAnalysisScope
            || state?.recoveryContext?.request?.analysisScope;
        return JSON.stringify((prior?.taxonomyRoots || []).slice().sort())
            !== JSON.stringify((plan.request?.analysisScope?.taxonomyRoots || []).slice().sort());
    }

    function actionStatus() {
        if (!action || !confirmed || owner) return;
        const session = window.TaxonomyAnalysisSession?.state?.();
        const standard = byId('analyzeBtn'), recovery = window.TaxonomyAnalysisRecovery;
        const needsProvider = ['MANUAL','LOCAL_ONNX'].includes(byId('providerSelect')?.value) || byId('interactiveMode')?.checked;
        const available = accountAllowed && session?.ready && session.workspaceId
            && !session.conflict && !session.restoring && recovery?.startManagedAnalysis && standard && !standard.disabled
            && window.TaxonomyStartupProgress?.analysisReady?.() !== false;
        const plan = available && !needsProvider ? recovery.startPlan(true, false, true) : null;
        const state = window.TaxonomyState;
        const priorCandidate = state?.currentRelationSearchReport?.policy === 'candidate-review-v1'
            && recovery.canReplaceGeneratedCandidate?.() === true;
        // A new run clears the previous display. Keep that choice in the ordinary review workflow.
        const visibleEvidence = ['currentScores','currentRawScores','currentEffectiveScores','currentReasons',
            'currentNodeAssessments'].some(key => Object.keys(state?.[key] || {}).length > 0)
            || state?.currentRelationSearchReport?.sources?.length > 0;
        const replaces = plan?.kind === 'NEW' && visibleEvidence && !priorCandidate;
        const widened = widensScope(plan, state) || changesCandidateScope(plan, state);
        const legacyExtension = ['EXTEND','RELATIONS'].includes(plan?.kind) && !priorCandidate;
        const hasCandidates = confirmed.nodes.some(node => node.architectureCandidate === true && node.score != null);
        const admitted = hasCandidates && plan && ['NEW','EXTEND','RELATIONS'].includes(plan.kind)
            && !replaces && !widened && !legacyExtension;
        action.hidden = false;
        action.disabled = !admitted;
        refinement.textContent = t(!hasCandidates ? 'noComponents' : needsProvider ? 'manual' : !available ? 'unavailableRun'
            : replaces ? 'retained' : widened ? 'exactScope' : admitted ? 'ready' : 'review', providerLabel());
        if (admitted) scheduleAutomatic();
        else cancelAutomatic();
    }

    function beginDetail() {
        actionStatus();
        if (action.disabled || owner || !confirmed || !basisMatches(basis)) return;
        cancelAutomatic();
        attemptedBasis = basis;
        const source = confirmed, selected = basis, lifetime = new AbortController();
        const candidates = source.nodes.map(node => ({node, labels:assessedLabels.get(node.code) || []}));
        let operation, cancelRun, finishRecovered, canonicalView, accepted = false, terminal = false, awaitingReview = false;
        const job = {
            signal:lifetime.signal,
            pins:{expectedCommit:source.commit, expectedSemanticRevision:source.semanticRevision,
                expectedCatalogueRevision:source.catalogueRevision, candidateReview:true},
            current() {
                return !lifetime.signal.aborted && owner === job && selected === basis && basisMatches(selected);
            },
            canOpenArchitecture() { return job.current() && terminal && canonicalView
                    && canonicalView === window.TaxonomyState?.currentArchView; },
            bind(id, cancel, finish) {
                if (!job.current() || operation) return false;
                operation = id; cancelRun = cancel; finishRecovered = finish;
                return true;
            },
            hasAcceptedResult() { return accepted; },
            rejected() {
                if (!job.current() || terminal) return;
                terminal = true;
                refinement.textContent = t('failed');
                finishRecovered?.('REJECTED');
            },
            retainLocalEvidence(status) {
                if (!job.current() || terminal || awaitingReview) return;
                awaitingReview = true;
                finishRecovered?.(status);
                refinement.textContent = t('review');
                architectureLink.hidden = true;
            },
            acceptsRecovered(result) {
                return job.current() && Boolean(operation) && (!result?.analysisOperationId || result.analysisOperationId === operation);
            },
            reconcile(result) {
                if (!job.acceptsRecovered(result) || terminal) return;
                // The authenticated continuation journal has already admitted and hydrated this result.
                job.present(operation, {status:result.status, scores:result.effectiveScores || result.scores,
                    architecture:Boolean(result.architectureView),
                    relationSearchReport:window.TaxonomyScoring?.relationSearchReportFrom(result)});
                finishRecovered?.(result.status);
            },
            // A scoped presentation callback. Only the managed scorer that bound this operation may publish.
            present(id, update) {
                if (!job.current() || id !== operation || terminal) return;
                if (awaitingReview && ['IN_PROGRESS','CHECKING'].includes(update.status)) return;
                if (update.status === 'CHECKING') { refinement.textContent = t('checking'); return; }
                const report = update.relationSearchReport;
                const reviewed = report?.policy === 'candidate-review-v1'
                    ? new Map(report.sources.map(source => [source.node.id, source])) : null;
                let reviewedCount = 0;
                const assessments = {};
                if (update.status === 'IN_PROGRESS') refinement.textContent = t('running', providerLabel());
                for (const {node, labels} of candidates) {
                    if (reviewed) {
                        const review = node.architectureCandidate && reviewed.get(node.code);
                        if (review) reviewedCount++;
                        const caption = review ? t(review.question?.trim() ? 'reviewQuestioned'
                            : review.contributions.length ? 'reviewSupported' : 'reviewRejected')
                            : node.architectureCandidate ? t('reviewUnassessed') : '';
                        for (const span of labels) span.textContent = caption;
                        assessments[node.code] = {label:caption};
                        continue;
                    }
                    let score = update.scores?.[node.code];
                    if (update.status === 'IN_PROGRESS') {
                        const detail = update.details?.[node.code];
                        const kind = node.analysisRole === 'PRODUCT' ? 'PRODUCT_SUITABILITY'
                            : node.parentCode ? 'HIERARCHICAL_RELEVANCE' : 'ROOT_RELEVANCE';
                        // A previous draft can have a different catalogue. Only present live interpretations
                        // matching the role and direct parent of this exact preview; final scores are server-typed.
                        if (detail?.kind !== kind || (detail.parentCode ?? null) !== (node.parentCode ?? null)
                            || detail.effectiveRelevance !== score) score = null;
                    }
                    for (const span of labels) span.textContent = Number.isFinite(score) ? t('assessed',decimal.format(score)) : '';
                    if (Number.isFinite(score)) assessments[node.code] = {relevance:score / 100};
                }
                if (previewModel) {
                    previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, assessments);
                    presentArchitecture();
                }
                if (update.status === 'IN_PROGRESS') return;
                terminal = true; accepted = true;
                canonicalView = update.architecture ? window.TaxonomyState?.currentArchView : null;
                const statusKey = {SUCCESS:reviewed ? 'reviewedSuccess' : 'success',
                    PARTIAL:reviewed ? 'reviewedPartial' : 'partial', CANCELLED:'cancelled'}[update.status] || 'failed';
                refinement.textContent = (reviewed ? t(statusKey, reviewedCount) : t(statusKey))
                    + (update.architecture ? ' ' + t('relationships') : '');
                architectureLink.hidden = !canonicalView;
            },
            abort() {
                lifetime.abort();
                if (!terminal && !awaitingReview) cancelRun?.();
            }
        };
        owner = job; action.disabled = true; retry.hidden = true; refinement.textContent = t('running', providerLabel());
        const start = window.TaxonomyAnalysisRecovery.startManagedAnalysis(job);
        function settled() {
            if (!job.current() || terminal) return;
            // A bound operation may still be running after a lost START response.
            if (operation) return;
            owner = null;
            actionStatus();
            refinement.textContent = t('review');
        }
        Promise.resolve(start).then(settled, settled);
    }

    function element(tag, text, className) {
        const node = document.createElement(tag);
        if (text != null) node.textContent = text;
        if (className) node.className = className;
        return node;
    }

    function label(node) {
        const german = document.documentElement.lang.toLowerCase().startsWith('de');
        const name = german ? node.nameDe || node.nameEn : node.nameEn || node.nameDe;
        return name && name !== node.code ? name + ' (' + node.code + ')' : node.code;
    }

    function renderTree(nodes) {
        const points = new Intl.NumberFormat(document.documentElement.lang, {maximumFractionDigits:1});
        const byCode = new Map(nodes.map(node => [node.code, node]));
        const children = new Map();
        for (const node of nodes) {
            const parent = byCode.has(node.parentCode) ? node.parentCode : null;
            if (!children.has(parent)) children.set(parent, []);
            children.get(parent).push(node);
        }
        // Put the path to the strongest match first at every level of a wide catalogue.
        const strongest = new Map();
        for (const hit of nodes) {
            let node = hit;
            while (node && hit.score != null && (strongest.get(node.code) ?? -1) < hit.score) {
                strongest.set(node.code, hit.score);
                node = byCode.get(node.parentCode);
            }
        }
        for (const group of children.values()) group.sort((a,b) => strongest.get(b.code) - strongest.get(a.code));
        function list(parent) {
            const group = element('ul');
            for (const node of children.get(parent) || []) {
                const item = element('li');
                item.append(element('span', label(node)));
                if (node.score != null) {
                    const score = node.score > 0 && node.score < 0.1 ? '<' + points.format(0.1) : points.format(node.score);
                    item.append(element('span', ' ' + t('localScore',score), 'analysis-preview-score'));
                } else if (node.retrievalProvenance === 'PREPARED_RELATION') {
                    item.append(element('small', ' ' + t('preparedOrigin'), 'text-body-secondary'));
                }
                item.append(assessmentLabel(node.code));
                if (children.has(node.code)) item.append(list(node.code));
                group.append(item);
            }
            return group;
        }
        tree.replaceChildren(list(null));
        return byCode;
    }

    function render(data, roots) {
        const methods = {CATALOGUE_LEXICAL:'lexical',CATALOGUE_ONNX:'semantic',CATALOGUE_HYBRID:'hybrid'};
        if (!Object.hasOwn(methods, data.method) || !Array.isArray(data.nodes) || !Array.isArray(data.associations)) {
            throw new Error('Unsupported catalogue preview');
        }
        previewModel = window.TaxonomyPreviewModel.create(data, {roots, textVersion:generation,
            sourceKey:JSON.stringify([currentContext(),data.catalogueRevision,data.commit,data.semanticRevision]),
            language:document.documentElement.lang});
        const nodes = previewModel.nodes;
        const count = nodes.filter(node => node.score != null || node.architectureCandidate === true).length;
        retry.hidden = data.method !== 'CATALOGUE_LEXICAL';
        status.textContent = t(methods[data.method]) + ' ' + (count ? t('matched', count) : t('noMatches'));
        localStatus = status.textContent;
        results.hidden = !count;
        results.setAttribute('aria-busy', 'false');
        confirmed = count ? previewModel : null;
        assessedLabels.clear();
        if (!count) {
            clearResultRegions();
            presentArchitecture();
            return;
        }
        actionStatus();
        const scroll = [tree, components].filter(Boolean).map(region => [region, region.scrollTop, region.scrollLeft]);
        const byCode = renderTree(nodes);
        componentLayout(nodes, byCode, data);
        renderRelationships(previewModel.relationships, byCode);
        renderPreparedRelationships(previewModel.preparedFocus, byCode, confirmed);
        presentArchitecture();
        associations.replaceChildren();
        const pairs = previewModel.associations;
        if (pairs.length) {
            const list = element('ul', null, 'ps-3 mb-0');
            for (const pair of pairs) {
                const source = byCode.get(pair.sourceCode), target = byCode.get(pair.targetCode);
                const item = element('li', t('pair', label(source), label(target)));
                item.append(element('small', t('sharedTerms', pair.sharedTerms.join(', ')), 'd-block text-body-secondary'));
                list.append(item);
            }
            associations.append(list);
        } else {
            associations.textContent = t(roots.length === 1 ? 'singleRoot' : 'noAssociations');
        }
        const revision = data.catalogueRevision;
        const source = [t('catalogue', /^[0-9a-f]{64}$/.test(revision) ? revision.slice(0,12) : revision)];
        if (data.commit) source.push(t('commit', data.commit.slice(0, 12)));
        if (data.semanticRevision != null) source.push(t('revision', data.semanticRevision));
        byId('analysisPreviewSource').textContent = source.join(' · ');
        byId('analysisPreviewSource').title = [revision,data.commit].filter(Boolean).join(' · ');
        for (const [region, top, left] of scroll) {
            if (top != null) region.scrollTop = top;
            if (left != null) region.scrollLeft = left;
        }
    }

    function renderRelationships(edges, byCode) {
        if (!relationships) return;
        relationships.replaceChildren();
        const list = element('ul', null, 'ps-3 mb-0');
        const knownStatuses = {accepted:'linkAccepted',proposed:'linkProposed',provisional:'linkProvisional'};
        for (const edge of edges) {
            const source = byCode.get(edge.sourceCode), target = byCode.get(edge.targetCode);
            if (!source || !target || !edge.relationType) continue;
            const key = 'mermaid.relation.' + edge.relationType.toLowerCase().replaceAll('_', '.');
            const translated = window.TaxonomyI18n.t(key);
            const type = translated && translated !== key ? translated : edge.relationType;
            const item = element('li', t('recordedLink', label(source), type, edge.bidirectional ? '↔' : '→', label(target)));
            const evidence = [];
            if (edge.provenance) evidence.push(t('linkSource', edge.provenance));
            if (edge.status) {
                const statusKey = edge.status.toLowerCase();
                evidence.push(t('linkStatus', Object.hasOwn(knownStatuses, statusKey) ? t(knownStatuses[statusKey]) : edge.status));
            }
            if (evidence.length) item.append(element('small', evidence.join(' · '), 'd-block text-body-secondary text-break'));
            list.append(item);
        }
        if (list.children.length) relationships.append(list);
        else relationships.textContent = t('noRecordedLinks');
    }

    function renderPreparedRelationships(focus, byCode, source) {
        if (!preparedRelationships) return;
        preparedRelationships.replaceChildren();
        const hypotheses = focus?.hypotheses?.filter(edge => byCode.has(edge.sourceCode) && byCode.has(edge.targetCode)) || [];
        if (!hypotheses.length) {preparedRelationships.textContent = t('noPreparedLinks'); return;}
        preparedRelationships.append(element('p', t(focus.complete ? 'preparedComplete' : 'preparedPartial'), 'form-text'));
        for (const hypothesis of hypotheses) {
            const details = element('details', null, 'border rounded p-2 mb-2');
            const key = 'mermaid.relation.' + hypothesis.relationType.toLowerCase().replaceAll('_','.');
            const translated = window.TaxonomyI18n.t(key);
            const type = translated && translated !== key ? translated : hypothesis.relationType;
            details.append(element('summary', t('recordedLink', label(byCode.get(hypothesis.sourceCode)), type, '→',
                label(byCode.get(hypothesis.targetCode)))));
            details.append(element('p', hypothesis.rationale, 'small mt-2 mb-1'));
            if (hypothesis.conditions?.length) {
                details.append(element('strong', t('preparedConditions'), 'small'));
                const conditions = element('ul', null, 'small');
                hypothesis.conditions.forEach(condition => conditions.append(element('li', condition)));
                details.append(conditions);
            }
            for (const evidence of hypothesis.evidence || []) {
                details.append(element('small', evidence.code + ' · ' + t('evidenceField.' + evidence.field), 'text-body-secondary'));
                details.append(element('blockquote', evidence.quote, 'small border-start ps-2 text-break'));
            }
            details.append(element('small', t('preparedRequirementCheck'), 'd-block text-body-secondary'));
            if (window.TaxonomyRoleSurface?.getContext?.()?.architectureMutationAllowed === true && window.TaxonomyProposalsApi?.fromPrepared) {
                const button = element('button', t('preparedImport'), 'btn btn-sm btn-outline-primary mt-2');
                button.type = 'button'; button.dataset.preparedHypothesis = hypothesis.id;
                const feedback = element('p', '', 'small mt-1 mb-0'); feedback.setAttribute('role','status');
                button.addEventListener('click', async () => {
                    if (button.disabled || source !== confirmed || !basisMatches(basis)) return;
                    button.disabled = true;
                    const lifetime = new AbortController(); pendingImports.add(lifetime);
                    try {
                        const response = await window.TaxonomyProposalsApi.fromPrepared({preparationId:hypothesis.preparationId,
                            hypothesisId:hypothesis.id,catalogueRevision:hypothesis.catalogueRevision}, {signal:lifetime.signal});
                        if (!response.ok) throw new Error('HTTP ' + response.status);
                        if (source === confirmed) feedback.textContent = t('preparedImported');
                    } catch (_) {
                        if (source === confirmed) {button.disabled = false; feedback.textContent = t('preparedImportFailed');}
                    } finally {pendingImports.delete(lifetime);}
                });
                details.append(button, feedback);
            }
            preparedRelationships.append(details);
        }
    }

    function clearResultRegions() {
        for (const region of [tree, components, associations, relationships, preparedRelationships, byId('analysisPreviewSource')])
            region?.replaceChildren();
        if (byId('analysisPreviewSource')) byId('analysisPreviewSource').title = '';
        componentGroups.clear();
        layoutSource = null;
    }

    function clearDisplay() {
        destroyGraph();
        previewModel = admittedContext = null;
        results.hidden = true;
        results.setAttribute('aria-busy', 'false');
        clearResultRegions();
    }

    function cancel(retain) {
        clearDetail();
        generation++;
        clearTimeout(timer);
        timer = pendingRun = null;
        controller?.abort();
        controller = null;
        requestKey = null;
        if (!retain) clearDisplay();
        retry.hidden = true;
        status.textContent = '';
    }

    function queuePending(delay) {
        clearTimeout(timer);
        timer = setTimeout(pendingRun, Math.max(delay, lastStarted + 150 - Date.now()));
    }

    function refresh(force, immediate) {
        const text = input.value.trim();
        let nextBasis, context;
        try { context = currentContext(); nextBasis = JSON.stringify([text, context]); } catch (_) { nextBasis = null; }
        if (nextBasis !== basis) { clearDetail(); basis = nextBasis; }
        if (!panel.open || page !== 'analyze') {
            cancel();
            return;
        }
        if (owner && confirmed && accountAllowed && !composing) {
            status.textContent = localStatus;
            results.hidden = !confirmed.nodes.some(node => node.score != null || node.architectureCandidate === true);
            return;
        }
        let scope;
        try {
            scope = window.TaxonomyAnalysisScope.read();
        } catch (failure) {
            cancel();
            status.textContent = failure.message;
            return;
        }
        const retain = Boolean(text && context && context === admittedContext);
        const updating = retain && !results.hidden;
        if (composing) {
            cancel(retain);
            status.textContent = t(updating ? 'updating' : text ? 'loading' : 'empty');
            results.setAttribute('aria-busy', String(Boolean(text)));
            return;
        }
        const lifecycle = window.TaxonomyArchitectureLifecycle;
        const selection = () => JSON.stringify([window.TaxonomyArchitectureWorkflow?.getScope?.(),
            window.location.search, lifecycle?.selectedAnalysisModel?.()]);
        const selectedQuery = window.location.search;
        const requestedModel = lifecycle?.selectedAnalysisModel?.() || {};
        const key = JSON.stringify([basis, selection()]);
        if (key === requestKey && !force) {
            // A boundary can finish a word without changing its trimmed request identity.
            if (immediate && pendingRun) queuePending(0);
            return;
        }
        cancel(retain);
        requestKey = key;
        const ticket = generation, selectedBasis = basis;
        status.textContent = t(updating ? 'updating' : text ? 'loading' : 'empty');
        results.setAttribute('aria-busy', String(Boolean(text)));
        pendingRun = async function () {
            timer = pendingRun = null;
            const lifetime = new AbortController();
            controller = lifetime;
            try {
                const roles = window.TaxonomyRoleSurface;
                if (roles) await roles.ready;
                const account = roles ? roles.getContext() : await window.TaxonomyApiClient.getAccountContext();
                if (ticket !== generation || composing) return;
                accountAllowed = account?.analysisExecutionAllowed === true;
                if (!accountAllowed) {
                    cancel();
                    status.textContent = t('permission');
                    return;
                }
                if (!basisMatches(selectedBasis)) { refresh(true); return; }
                if (!lifecycle?.ready || !window.TaxonomyArchitectureWorkspace?.ready || !window.TaxonomyArchitectureWorkflow?.getScope) {
                    throw Object.assign(new Error('Catalogue selection is initializing'), {status:409});
                }
                const overview = await lifecycle.ready();
                if (ticket !== generation || composing) return;
                const source = selection();
                const model = lifecycle?.selectedAnalysisModel?.() || {};
                const pin = new URLSearchParams(selectedQuery);
                if (pin.has('commit') && pin.get('commit') !== model.expectedCommit
                    || pin.has('revision') && pin.get('revision') !== String(model.expectedSemanticRevision)
                    || requestedModel.expectedCommit && requestedModel.expectedCommit !== model.expectedCommit
                    || requestedModel.expectedSemanticRevision != null && requestedModel.expectedSemanticRevision !== model.expectedSemanticRevision) {
                    throw Object.assign(new Error('Selected model unavailable'), {status:409});
                }
                if (!basisMatches(selectedBasis)) { refresh(true); return; }
                if (!overview && !model.expectedCommit && model.expectedSemanticRevision == null) {
                    // The Analyze tab suspends the editor lifecycle. Only its own confirmed
                    // repository, workspace and branch may then select the current catalogue.
                    const workspace = window.TaxonomyArchitectureWorkspace;
                    const ready = await workspace?.ready?.();
                    const retained = ready && await workspace.analysisScope();
                    if (ticket !== generation || composing) return;
                    const visible = window.TaxonomyArchitectureWorkflow?.getScope?.();
                    if (!retained?.repositoryId || retained.workspaceId == null || !retained.branch
                        || ['repositoryId','workspaceId','branch'].some(key => retained[key] !== visible?.[key])
                        || source !== selection()) {
                        throw Object.assign(new Error('Analysis selection unavailable'), {status:409});
                    }
                }
                const payload = Object.assign({taxonomyRoots:scope.taxonomyRoots}, model);
                if (!text) {
                    // An empty, open preview can prepare catalogue vectors while the user writes.
                    await window.AnalysisApi.preparePreview(payload, lifetime.signal);
                    return;
                }
                // Readiness can resolve long after the debounce, so rate-limit the actual API start too.
                const wait = lastStarted + 150 - Date.now();
                if (wait > 0) await new Promise(resolve => {
                    const waiting = setTimeout(finish, wait);
                    timer = waiting;
                    lifetime.signal.addEventListener('abort', finish, {once:true});
                    function finish() {
                        clearTimeout(waiting);
                        if (timer === waiting) timer = null;
                        lifetime.signal.removeEventListener('abort', finish);
                        resolve();
                    }
                });
                if (ticket !== generation || composing) return;
                if (source !== selection() || !basisMatches(selectedBasis)) { refresh(true); return; }
                payload.businessText = text;
                lastStarted = Date.now();
                const data = await window.AnalysisApi.preview(payload, lifetime.signal);
                if (ticket !== generation || composing) return;
                if (source !== selection() || !basisMatches(selectedBasis)) { refresh(true); return; }
                if (model.expectedCommit && model.expectedCommit !== data.commit
                    || model.expectedSemanticRevision != null && model.expectedSemanticRevision !== data.semanticRevision) {
                    throw Object.assign(new Error('Preview source changed'), {status:409});
                }
                render(data, scope.taxonomyRoots);
                admittedContext = context;
            } catch (failure) {
                if (ticket !== generation || !text) return;
                clearDetail();
                clearDisplay();
                const reason = failure.status === 400 ? 'invalid' : failure.status === 401 || failure.status === 403
                    ? (failure.status === 401 ? 'signedOut' : 'denied') : [404,409,503].includes(failure.status) ? 'unavailable' : 'error';
                status.textContent = t(reason);
                retry.hidden = false;
            } finally {
                if (ticket === generation) controller = null;
            }
        };
        queuePending(text && !immediate ? 300 : 0);
    }

    function committedBoundary(event) {
        if (event.inputType?.startsWith('delete')) return false;
        if (['insertLineBreak', 'insertParagraph', 'insertFromPaste', 'insertFromDrop'].includes(event.inputType)) return true;
        return typeof event.data === 'string' ? /[\s.!?。！？…؟۔]/u.test(event.data) : /[\s.!?。！？…؟۔]$/u.test(input.value);
    }

    graphButton?.addEventListener('click', () => {
        if (!graphButton.disabled) { architectureMode = 'graph'; presentArchitecture(); }
    });
    treeButton?.addEventListener('click', () => { architectureMode = 'tree'; presentArchitecture(); });
    layersButton?.addEventListener('click', () => { architectureMode = 'layers'; presentArchitecture(); });
    action?.addEventListener('click', beginDetail);
    autoRefine?.addEventListener('change', () => {
        if (autoRefine.checked) actionStatus();
        else cancelAutomatic();
    });
    architectureLink?.addEventListener('click', () => {
        if (!owner?.canOpenArchitecture() || architectureLink.hidden) return;
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        const workspace = window.TaxonomyArchitectureWorkspace;
        workspace?.open?.('analysis', {source:scope}).catch(() => {
            if (owner?.current()) refinement.textContent = t('openFailed');
        });
    });
    for (const id of ['providerSelect','interactiveMode','includeArchitectureView']) byId(id)?.addEventListener('change', () => refresh());
    if (action && byId('analyzeBtn') && typeof MutationObserver !== 'undefined')
        new MutationObserver(actionStatus).observe(byId('analyzeBtn'), {attributes:true, attributeFilter:['disabled']});
    document.addEventListener('taxonomy:content-language-changed', () => refresh());
    document.addEventListener('taxonomy:analysis-recovery-updated', () => {
        actionStatus();
        if (owner && architectureLink && !owner.canOpenArchitecture()) architectureLink.hidden = true;
    });
    for (const event of ['taxonomy:analysis-evidence-imported','taxonomy:analysis-invalidated','taxonomy:analysis-draft-reset',
        'taxonomy:analysis-manual-edit']) document.addEventListener(event, () => { clearDetail(); refresh(true); });
    input.addEventListener('compositionstart', () => { composing = true; refresh(); });
    input.addEventListener('compositionend', () => { composing = false; refresh(false, true); });
    input.addEventListener('input', event => {
        if (event.isComposing) composing = true;
        refresh(false, !composing && committedBoundary(event));
    });
    live?.addEventListener('change', () => { panel.open = live.checked; refresh(false, true); });
    panel.addEventListener('toggle', () => {
        // The checkbox already handled this state; its delayed native notification must not flush later typing.
        if (live && live.checked === panel.open) return;
        if (live) live.checked = panel.open;
        refresh(false, true);
    });
    retry.addEventListener('click', () => refresh(true));
    document.addEventListener('taxonomy:page-activated', event => { page = event.detail.page; refresh(); });
    for (const name of ['taxonomy:analysis-selection-changed', 'taxonomy:analysis-draft-restored',
        'taxonomy:analysis-source-ready', 'taxonomy:repository-context-changed']) {
        document.addEventListener(name, () => refresh());
    }
    document.addEventListener('taxonomy:entity-context-changed', () => refresh());
    window.addEventListener?.('pagehide', () => cancel());

    document.addEventListener('taxonomy:roles-ready', () => {
        if (window.TaxonomyRoleSurface?.getContext?.()?.analysisExecutionAllowed !== true) { accountAllowed = false; clearDetail(); }
        refresh(true);
    });
    document.addEventListener('DOMContentLoaded', () => {
        window.TaxonomyArchitectureLifecycle?.onStandChange?.(() => refresh());
        refresh();
    });
}());

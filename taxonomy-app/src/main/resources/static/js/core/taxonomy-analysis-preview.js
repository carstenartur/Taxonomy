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
    const emptyActions = byId('analysisPreviewEmptyActions');
    const fullAnalysisJump = byId('analysisPreviewGoToAnalysis');
    const tree = byId('analysisPreviewTree');
    const associations = byId('analysisPreviewAssociations');
    const relationships = byId('analysisPreviewRelationships');
    const preparedRelationships = byId('analysisPreviewPreparedRelationships');
    const retry = byId('analysisPreviewRetry');
    const t = (key, ...args) => window.TaxonomyI18n.t('analysis.preview.' + key, ...args);
    const candidatePolicy = policy => {
        const completeRoutes = '/complete-prepared-routes-v1';
        if (typeof policy === 'string' && policy.endsWith(completeRoutes)) policy = policy.slice(0, -completeRoutes.length);
        return ['candidate-review-v1', 'candidate-review-v2/source-passages-v1', 'candidate-review-v3/source-duties-v2', 'candidate-review-v4/source-duties-v3',
            'candidate-review-v5/source-ranked-targets-v1', 'candidate-review-v6/bounded-single-target-v1',
            'candidate-review-v7/adjacent-source-targets-v1', 'candidate-review-v8/operational-design-v1',
            'candidate-review-v9/decision-polarity-v1'].includes(policy);
    };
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
    const question = byId('analysisPreviewQuestion'), questionStatus = byId('analysisPreviewQuestionStatus');
    const impactNode = byId('analysisPreviewImpactNode'), impactAction = byId('analysisPreviewImpact');
    let chosenQuestion = false;
    let displayedModel, displayedBasis, displayedQuestion, activeRoots = [];
    const previewHome = panel.parentElement, previewNext = panel.nextSibling, workspaceHost = byId('analysisPreviewHost');
    const inlineHost = byId('analysisInlinePreviewHost');
    const cataloguePane = workspaceHost?.closest('.taxonomy-browser-body');
    let catalogueScrollAtOpen = 0;
    const pairedColumns = window.matchMedia?.('(min-width: 992px)');
    const shortEditor = window.matchMedia?.('(max-width: 991.98px) and (max-height: 38rem)');
    const advanced = byId('analysisAdvancedControls');
    let workspaceActive = false, writing = false;
    const assessedLabels = new Map();
    const reasonDisclosures = new Map();
    const branchLabels = new Map();
    const explanationRequests = new Map();
    let refinementStart;
    const decisionLink = byId('analysisPreviewDecision');
    let completedReview, importedReview, restoreCanonicalReview = true;
    const componentGroups = new Map();
    const pendingImports = new Set();
    const preparedImportStates = new Map();
    let layoutSource;
    const decimal = new Intl.NumberFormat(document.documentElement.lang, {maximumFractionDigits:1});
    const localScore = value => t('localScore', window.TaxonomyPreviewModel.formatLocalScore(value, decimal));
    const unreviewed = node => node.architectureCandidate === true ? t('reviewUnassessed') : '';

    function assessmentLabelText(node, span, assessed = node.architectureCandidate && previewModel?.includedElements.find(item => item.nodeCode === node.code)) {
        const label = assessed?.assessmentLabel || (assessed?.assessedRelevance != null
            ? t('assessed', decimal.format(assessed.assessedRelevance * 100)) : unreviewed(node));
        span.textContent = assessed?.reviewProvisional ? t('reviewProvisional', label) : label;
    }

    function assessmentLabel(node, span = element('span', '', 'analysis-preview-assessed d-inline-block ms-2')) {
        assessmentLabelText(node, span);
        if (!assessedLabels.has(node.code)) assessedLabels.set(node.code, []);
        assessedLabels.get(node.code).push(span);
        return span;
    }

    function nodeReasons(code, details = element('details', null, 'analysis-preview-node-reasons')) {
        let body;
        if (!details.children.length) {
            const summary = element('summary', t('reason.show'), 'small');
            summary.setAttribute('aria-label', t('reason.showFor', code));
            body = element('dl', null, 'small mb-1');
            const generate = element('button', t('reason.generate'), 'btn btn-sm btn-outline-secondary');
            generate.type = 'button';
            const progress = element('p', '', 'small mb-1');
            progress.setAttribute('role','status');
            generate.addEventListener('click', () => requestExplanation(code, generate, progress));
            details.append(summary, body, generate, progress);
            details.addEventListener('toggle', () => { if (details.open) fillReasons(code, body); });
        }
        if (!reasonDisclosures.has(code)) reasonDisclosures.set(code, []);
        reasonDisclosures.get(code).push(details);
        if (details.open) fillReasons(code, details.children[1]);
        return details;
    }

    function fillReasons(code, body) {
        const node = confirmed && basisMatches(basis) && previewModel?.includedElements.find(item => item.nodeCode === code);
        body.replaceChildren();
        if (!node) return;
        for (const [heading, value] of window.TaxonomyPreviewModel.reasonRows(node, t)) {
            body.append(element('dt', heading), element('dd', value));
        }
    }

    function updateReasons() {
        for (const [code, disclosures] of reasonDisclosures) {
            for (const details of disclosures) if (details.open) fillReasons(code, details.children[1]);
        }
    }

    async function requestExplanation(code, button, progress) {
        const source = confirmed, selected = basis;
        const provider = byId('providerSelect')?.value;
        if (!source || !basisMatches(selected) || !accountAllowed
            || !source.nodes.some(node => node.code === code && node.architectureCandidate)) return;
        if (['MANUAL','LOCAL_ONNX'].includes(provider) || !window.AnalysisApi?.justifyPreview) {
            if (progress) progress.textContent = t('reason.unavailable');
            return;
        }
        if (explanationRequests.has(code)) return;
        const lifetime = new AbortController();
        const current = () => explanationRequests.get(code) === lifetime && !lifetime.signal.aborted
            && selected === basis && basisMatches(selected) && confirmed?.sourceKey === source.sourceKey;
        explanationRequests.set(code,lifetime);
        button.disabled = true;
        button.setAttribute('aria-busy','true');
        if (progress) progress.textContent = t('reason.generating');
        try {
            const result = await window.AnalysisApi.justifyPreview({
                preview:{businessText:input.value.trim(),taxonomyRoots:activeRoots,expectedCommit:source.commit,
                    expectedSemanticRevision:source.semanticRevision,architectureFragments:Boolean(byId('analysisArchitectureFragments')?.checked)},
                nodeCode:code,expectedCatalogueRevision:source.catalogueRevision,provider:provider || null,
                analysisLanguage:window.TaxonomyContentLanguage?.analysis?.()
            },lifetime.signal);
            if (!current()) return;
            if (result?.nodeCode !== code || typeof result.justification !== 'string' || !result.justification.trim())
                throw new Error('Empty preview explanation');
            previewModel = window.TaxonomyPreviewModel.withExplanation(previewModel,code,result.justification);
            updateReasons();
            presentArchitecture();
            if (progress) progress.textContent = '';
        } catch (failure) {
            if (current() && progress) progress.textContent = t(failure.status === 409 ? 'reason.changed' : 'reason.failed');
        } finally {
            if (explanationRequests.get(code) === lifetime) {
                explanationRequests.delete(code);
                button.disabled = false;
                button.removeAttribute('aria-busy');
            }
        }
    }

    function responsibility(node, existing = element('small', '', 'taxonomy-responsibility-label d-block')) {
        const assignment = node.responsibility;
        existing.textContent = assignment?.name
            ? window.TaxonomyI18n.t('views.diagram.responsibleUnit', assignment.name) : t('reason.noUnit');
        existing.title = assignment?.sourceId ? window.TaxonomyI18n.t('responsibility.source', assignment.sourceId) : '';
        const unit = window.TaxonomyResponsibilityDisplay?.unit?.(assignment);
        if (unit) existing.style.setProperty('--responsible-unit-color',unit.color);
        return existing;
    }

    function currentEntity() {
        const entity = window.TaxonomyAppChrome?.getContext?.();
        return JSON.stringify([entity?.project?.id,entity?.requirement?.id,entity?.requirement?.versionId,
            entity?.source?.snapshotId,entity?.source?.requirementVersionId]);
    }

    function currentReview() {
        return completedReview && completedReview.basis === basis && basisMatches(basis) && completedReview.entity === currentEntity()
            && completedReview.report === window.TaxonomyState?.currentRelationSearchReport
            && window.__TaxonomyAnalysisSessionContext?.isStale?.() !== true;
    }

    function candidateAssessment(node, review) {
        const state = !review ? 'UNREVIEWED' : review.question?.trim() ? 'QUESTIONED'
            : review.contributions?.length ? 'SUPPORTED' : review.rationale?.trim() ? 'REJECTED' : 'UNREVIEWED';
        const caption = {QUESTIONED:'reviewQuestioned',SUPPORTED:'reviewSupported',REJECTED:'reviewRejected'}[state];
        return {state, label:caption ? t(caption) : unreviewed(node), reason:review?.rationale,
            contributions:review?.contributions, question:review?.question};
    }

    function restoredReview(model) {
        if (!restoreCanonicalReview) return null;
        const state = window.TaxonomyState, context = state?.recoveryContext, request = context?.request;
        const report = state?.currentRelationSearchReport, recovery = window.TaxonomyAnalysisRecovery;
        if (!candidatePolicy(report?.policy) || !Array.isArray(report.sources)
            || context?.confirmed !== true || request?.candidateReview !== true
            || !request.expectedCatalogueRevision || request.expectedCatalogueRevision !== model.catalogueRevision
            || request.expectedCommit == null && request.expectedSemanticRevision == null
            || request.expectedCommit != null && request.expectedCommit !== model.commit
            || request.expectedSemanticRevision != null && request.expectedSemanticRevision !== model.semanticRevision
            || context.workspaceId !== window.TaxonomyAnalysisSession?.state?.().workspaceId
            || state.lastAnalyzedText !== input.value.trim() || request.businessText !== state.lastAnalyzedText
            || window.__TaxonomyAnalysisSessionContext?.matchesAnalysisReference?.() !== true) return null;
        const plan = recovery?.startPlan?.(true,false,true);
        if (!plan?.request || !['REUSE','EXTEND','RELATIONS'].includes(plan.kind) || changesCandidateScope(plan,state)
            || (plan.request.analysisScope?.mode || 'FULL') !== (request.analysisScope?.mode || 'FULL')) return null;
        const reviewed = new Map(report.sources.map(source => [source.node.id,source]));
        const assessments = Object.fromEntries(model.nodes.filter(node => node.architectureCandidate)
            .map(node => [node.code,candidateAssessment(node,reviewed.get(node.code))]));
        restoreCanonicalReview = false;
        attemptedBasis = basis;
        return {basis,entity:currentEntity(),sourceKey:model.sourceKey,report,assessments};
    }

    function importContext() {
        const source = window.TaxonomyArchitectureWorkflow?.getScope?.();
        return JSON.stringify([window.TaxonomyRoleSurface?.getContext?.()?.username,
            window.TaxonomyAnalysisSession?.state?.().workspaceId, currentEntity(),
            source?.repositoryId, source?.workspaceScopeKey ?? source?.workspaceId, source?.branch]);
    }

    function importedCatalogue(model) {
        return JSON.stringify([model.catalogueRevision, model.commit, model.semanticRevision]);
    }

    function currentImport() {
        if (!importedReview) return false;
        const state = window.TaxonomyState;
        if (importedReview.report !== state?.currentRelationSearchReport || importedReview.binding !== state.currentModelBinding
            || importedReview.text !== state.lastAnalyzedText || importedReview.text !== input.value
            || importedReview.context !== importContext()) {
            importedReview = null;
            return false;
        }
        return true;
    }

    function updateDecisionLink() {
        if (!decisionLink) return;
        const fromFile = currentImport();
        decisionLink.hidden = !accountAllowed || !(fromFile || currentReview());
        decisionLink.textContent = t(fromFile ? 'openImportedDecision' : 'openDecision');
    }

    function revealCatalogueSurface(target) {
        if (!cataloguePane || !target || panel.parentElement !== workspaceHost) return;
        const offset = target.getBoundingClientRect().top - cataloguePane.getBoundingClientRect().top - cataloguePane.clientTop;
        // A live preview may open above a scrolled catalogue. A chosen catalogue
        // view may already have restored a deeper reading position of its own.
        if (target === workspaceHost ? offset < 0 : offset > 0) cataloguePane.scrollTop += offset;
    }

    function syncWorkspace() {
        if (!workspaceHost || !previewHome) return;
        const enabled = panel.open && !panel.hidden && page === 'analyze';
        const host = enabled && (pairedColumns?.matches === false && inlineHost ? inlineHost : workspaceHost);
        // Move the same view on a breakpoint change. Keep its selection, camera and input caret.
        if (enabled === workspaceActive && (!enabled || panel.parentElement === host)) return;
        const focused = panel.contains(document.activeElement) ? document.activeElement : null;
        const leavingCatalogue = cataloguePane && panel.parentElement === workspaceHost;
        const catalogueTree = byId('taxonomyTree');
        const treeTop = () => catalogueTree.getBoundingClientRect().top - cataloguePane.getBoundingClientRect().top;
        const previousTreeTop = leavingCatalogue ? treeTop() : null;
        if (cataloguePane && host === workspaceHost) catalogueScrollAtOpen = cataloguePane.scrollTop;
        workspaceActive = enabled;
        document.body.classList.toggle('analysis-live-workspace', enabled);
        workspaceHost.hidden = host !== workspaceHost;
        if (inlineHost) inlineHost.hidden = host !== inlineHost;
        if (enabled) {
            host.append(panel);
            if (host === workspaceHost) revealCatalogueSurface(workspaceHost);
        } else previewHome.insertBefore(panel, previewNext?.parentNode === previewHome ? previewNext : null);
        if (leavingCatalogue) {
            if (previousTreeTop > cataloguePane.clientTop + 1) cataloguePane.scrollTop = catalogueScrollAtOpen;
            else cataloguePane.scrollTop += treeTop() - previousTreeTop;
        }
        focused?.focus({preventScroll:true});
    }

    function revealLiveWorkspace() {
        if (!workspaceActive) return;
        const start = pairedColumns?.matches ? workspaceHost : shortEditor?.matches ? input : byId('analysisLiveWorkspace');
        start?.scrollIntoView?.({block:'start', behavior:'instant'});
    }

    function fitVisibleEditor() {
        const viewport = window.visualViewport;
        if (!viewport) return;
        const occluded = workspaceActive && pairedColumns?.matches === false && viewport.scale === 1
            && window.innerHeight - viewport.height > 1 && document.activeElement === input;
        const style = document.body.style;
        if (!occluded) {
            style.removeProperty('--analysis-visual-height');
            return;
        }
        style.setProperty('--analysis-visual-height', viewport.height + 'px');
        const editor = input.getBoundingClientRect();
        const canvas = !graph?.hidden && graph?.querySelector('svg')?.getBoundingClientRect();
        const visible = box => box.top >= viewport.offsetTop && box.bottom <= viewport.offsetTop + viewport.height;
        if (visible(editor) && (!canvas || visible(canvas))) return;
        const top = editor.top - viewport.offsetTop - 8;
        if (Math.abs(top) > 1) window.scrollBy({top, behavior:'instant'});
    }

    function returnToWriting() {
        input.focus({preventScroll:true});
        // This link explicitly brings the editor and diagram back into view.
        input.scrollIntoView({block:'nearest', behavior:'instant'});
        revealLiveWorkspace();
        fitVisibleEditor();
    }

    function projection() {
        if (!previewModel) return null;
        const selected = question?.value || 'overview';
        if (displayedBasis !== previewModel || displayedQuestion !== selected) {
            displayedModel = window.TaxonomyPreviewModel.perspective(previewModel, selected);
            displayedBasis = previewModel; displayedQuestion = selected;
        }
        const counts = displayedModel.perspective;
        if (questionStatus) questionStatus.textContent = t('questionCounts', counts.nodes, counts.totalNodes,
            counts.relationships, counts.totalRelationships)
            + (selected === 'open' && counts.unknownAssessments ? ' ' + t('unknownAssessments', counts.unknownAssessments) : '')
            + (selected === 'conditions' && counts.unknownConditions ? ' ' + t('unknownConditions', counts.unknownConditions) : '')
            + (selected === 'conditions' && !counts.complete ? ' ' + t('conditionsPartial') : '')
            + (selected !== 'overview' && !counts.nodes ? ' ' + t('questionEmpty') : '');
        return displayedModel;
    }

    function updateImpactAction() {
        if (impactAction) impactAction.disabled = confirmed?.publishedCheckpoint !== true || !confirmed.commit || !basisMatches(basis) || !impactNode?.value
            || !window.TaxonomyGraph?.openForNode;
    }

    function renderOtherQuestions(model) {
        if (impactNode) {
            const selected = impactNode.value;
            impactNode.replaceChildren();
            const empty = element('option', t('chooseImpactOrigin')); empty.value = '';
            impactNode.append(empty);
            for (const node of model.includedElements) {
                const option = element('option', node.title + ' (' + node.nodeCode + ')'); option.value = node.nodeCode;
                impactNode.append(option);
            }
            impactNode.value = model.includedElements.some(node => node.nodeCode === selected) ? selected : '';
            updateImpactAction();
            const status = byId('analysisPreviewImpactStatus');
            if (status) status.textContent = (confirmed?.publishedCheckpoint !== true || !confirmed.commit) ? t('impactNeedsVersion') : '';
        }
        updateSavedLink();
    }

    function updateSavedLink() {
        const saved = byId('analysisPreviewSavedChanges');
        if (saved) {
            const context = window.TaxonomyAppChrome?.getContext?.();
            const project = context?.project?.id, requirement = context?.requirement?.id;
            const path = /^\d+$/.test(String(project)) && /^\d+$/.test(String(requirement))
                ? '/projects/' + project + '/requirements/' + requirement : '/projects';
            const url = new URL(window.TaxonomyI18n.resolveUrl?.(path) || path, window.location.href);
            url.searchParams.set('lang', window.TaxonomyI18n.getLocale?.() || document.documentElement.lang || 'en');
            saved.href = window.TaxonomyArchitectureWorkflow?.scopeUrl?.(url.href) || url.href;
        }
    }

    function position(parent, child, index) {
        if (parent.children[index] === child) return;
        const before = parent.children[index];
        if (before) parent.insertBefore(child, before);
        else parent.append(child);
    }

    function matchCaption(node) {
        const kind = window.TaxonomyPreviewModel.hitKind(node);
        const description = node.retrievalProvenance === 'PREPARED_RELATION' ? t('preparedOrigin')
            : node.retrievalProvenance === 'ARCHITECTURE_FRAGMENT' ? t('fragments.origin')
            : node.score == null ? '' : localScore(node.score);
        return [kind && t('hit.' + kind), description].filter(Boolean).join(' · ');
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
                    card = {row:element('li'), local:element('small'), assessed:element('small', '', 'analysis-preview-assessed'),
                        responsibility:element('small', '', 'taxonomy-responsibility-label d-block')};
                    card.row.dataset.code = node.code;
                    card.row.append(element('span',label(node),'d-block'), card.local, card.assessed, card.responsibility);
                    card.reasons = element('details', null, 'analysis-preview-node-reasons');
                    card.row.append(card.reasons);
                    group.cards.set(node.code,card);
                }
                card.local.textContent = matchCaption(node);
                assessmentLabel(node, card.assessed);
                responsibility(node,card.responsibility);
                nodeReasons(node.code, card.reasons);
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
        const view = projection();
        if (!view) return;
        const branches = window.TaxonomyPreviewModel.previewShares(view);
        for (const [code,label] of branchLabels) {
            const share = branches.shares.get(code);
            label.textContent = share > 0 ? t('share.' + branches.kind,decimal.format(share)) : '';
        }
        if (graphOwner && graphSource !== view.sourceKey) destroyGraph();
        if (!graphOwner && visible) {
            graphOwner = window.TaxonomyImpactMap.render(graph, view.includedElements,
                view.includedRelationships, {preview:true, layoutNodes:previewModel.includedElements, onExplain:requestExplanation});
            graphSource = view.sourceKey;
            graphModel = view;
            graphActive = true;
        }
        if (!graphOwner) return;
        if (graphActive && !visible) { graphOwner.setActive(false); graphActive = false; }
        if (graphModel !== view) {
            graphOwner.update(view.includedElements, view.includedRelationships, {layoutNodes:previewModel.includedElements});
            graphModel = view;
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
            byId('analysisExecutionMode')?.value,
            window.TaxonomyContentLanguage?.analysis?.()]);
    }

    function currentBasis() {
        return JSON.stringify([input.value.trim(), currentContext()]);
    }

    function clearDetail() {
        cancelAutomatic();
        const prior = owner; owner = null; prior?.abort();
        for (const request of explanationRequests.values()) request.abort();
        explanationRequests.clear();
        for (const disclosures of reasonDisclosures.values()) for (const details of disclosures) {
            const button = details.children[2];
            if (button) { button.disabled = false; button.removeAttribute('aria-busy'); }
            if (details.children[3]) details.children[3].textContent = '';
        }
        const hadExplanation = previewModel?.includedElements.some(node => node.llmExplanation);
        if (hadExplanation)
            previewModel = window.TaxonomyPreviewModel.withExplanation(previewModel,null,null);
        for (const pending of pendingImports) pending.abort();
        pendingImports.clear();
        for (const [key, state] of preparedImportStates) {
            if (state.phase === 'pending') preparedImportStates.delete(key);
        }
        confirmed = null;
        updateReasons();
        reasonDisclosures.clear();
        updateDecisionLink();
        updateImpactAction();
        for (const node of previewModel?.nodes || []) {
            for (const span of assessedLabels.get(node.code) || []) span.textContent = unreviewed(node);
        }
        assessedLabels.clear();
        if (hadExplanation || previewModel?.includedElements.some(node => node.assessmentState !== 'UNREVIEWED')
            || previewModel?.includedRelationships.some(edge => edge.previewEvidence.some(item => item.kind === 'REVIEWED'))) {
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, {});
            if (question?.value && question.value !== 'overview') renderProjection();
            else presentArchitecture();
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
        if (!['REUSE','EXTEND','RELATIONS'].includes(plan?.kind)) return false;
        const prior = state?.lastAnalysisScope || state?.recoveryContext?.acceptedAnalysisScope
            || state?.recoveryContext?.request?.analysisScope;
        return JSON.stringify((prior?.taxonomyRoots || []).slice().sort())
            !== JSON.stringify((plan.request?.analysisScope?.taxonomyRoots || []).slice().sort());
    }

    function actionStatus(forceNew = false, manual = true) {
        if (!action || !confirmed || owner) return;
        const session = window.TaxonomyAnalysisSession?.state?.();
        const standard = byId('analyzeBtn'), recovery = window.TaxonomyAnalysisRecovery;
        const needsProvider = ['MANUAL','LOCAL_ONNX'].includes(byId('providerSelect')?.value)
            || manual !== false && byId('interactiveMode')?.checked;
        const available = accountAllowed && session?.ready && session.workspaceId
            && !session.conflict && !session.restoring && recovery?.startManagedAnalysis && standard && !standard.disabled
            && window.TaxonomyStartupProgress?.analysisReady?.() !== false;
        const plan = available && !needsProvider ? recovery.startPlan(manual, forceNew === true, true) : null;
        const state = window.TaxonomyState;
        const priorCandidate = candidatePolicy(state?.currentRelationSearchReport?.policy)
            && recovery.canReplaceGeneratedCandidate?.() === true;
        // A new run clears the previous display. Keep that choice in the ordinary review workflow.
        const visibleEvidence = ['currentScores','currentRawScores','currentEffectiveScores','currentReasons',
            'currentNodeAssessments'].some(key => Object.keys(state?.[key] || {}).length > 0)
            || state?.currentRelationSearchReport?.sources?.length > 0;
        const replaces = plan?.kind === 'NEW' && visibleEvidence && !priorCandidate && forceNew !== true;
        const widened = widensScope(plan, state) || changesCandidateScope(plan, state);
        const legacyExtension = ['EXTEND','RELATIONS'].includes(plan?.kind) && !priorCandidate;
        const hasCandidates = confirmed.nodes.some(node => node.architectureCandidate === true);
        const admitted = hasCandidates && plan && ['NEW','EXTEND','RELATIONS'].includes(plan.kind)
            && !replaces && !widened && !legacyExtension;
        action.hidden = false;
        action.disabled = !admitted;
        refinement.textContent = t(!hasCandidates ? 'noComponents' : needsProvider ? 'manual' : !available ? 'unavailableRun'
            : replaces ? 'retained' : widened ? 'exactScope' : admitted ? 'ready' : 'review', providerLabel());
        if (admitted) scheduleAutomatic();
        else cancelAutomatic();
    }

    function beginDetail(options = {}) {
        const forceNew = options.forceNew === true;
        const manual = options.manual !== false;
        actionStatus(forceNew,manual);
        if (action.disabled || owner || !confirmed || !basisMatches(basis)) return false;
        cancelAutomatic();
        attemptedBasis = basis;
        const source = confirmed, selected = basis, entity = currentEntity(), lifetime = new AbortController();
        const candidates = source.nodes;
        const scope = window.TaxonomyArchitectureWorkflow.getScope();
        let lastSequence = -1, lastReview;
        function applyReview(assessments, report, provisional) {
            if (!previewModel) return;
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, assessments, report?.result?.edges, provisional);
            const assessed = new Map(previewModel.includedElements.map(item => [item.nodeCode,item]));
            for (const node of candidates) {
                for (const span of assessedLabels.get(node.code) || []) assessmentLabelText(node, span, assessed.get(node.code) || null);
            }
            updateReasons();
            if (question?.value && question.value !== 'overview') renderProjection();
            else presentArchitecture();
        }
        function withdrawPending() {
            const retained = currentReview() && source.sourceKey === completedReview.sourceKey ? completedReview : null;
            applyReview(retained?.assessments || {}, retained?.report, false);
        }
        let operation, cancelRun, finishRecovered, canonicalView, accepted = false, terminal = false, awaitingReview = false;
        const job = {
            signal:lifetime.signal,
            forceNew,
            manual,
            expectedScope:{repositoryId:scope?.repositoryId, branch:scope?.branch, sourceCommit:source.commit},
            pins:{expectedCommit:source.commit, expectedSemanticRevision:source.semanticRevision,
                expectedCatalogueRevision:source.catalogueRevision, candidateReview:true},
            current() {
                return !lifetime.signal.aborted && owner === job && source === confirmed
                    && selected === basis && basisMatches(selected) && entity === currentEntity();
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
                withdrawPending();
                refinement.textContent = t('failed');
                finishRecovered?.('REJECTED');
            },
            retainLocalEvidence(status) {
                if (!job.current() || terminal || awaitingReview) return;
                awaitingReview = true;
                withdrawPending();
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
                job.present(operation, {status:result.status, scores:result.effectiveScores || result.scores, reasons:result.reasons,
                    architecture:Boolean(result.architectureView),
                    relationSearchReport:window.TaxonomyScoring?.relationSearchReportFrom(result)});
                finishRecovered?.(result.status);
            },
            // A scoped presentation callback. Only the managed scorer that bound this operation may publish.
            present(id, update) {
                if (!job.current() || !operation || id !== operation || terminal) return;
                if (awaitingReview && ['IN_PROGRESS','CHECKING'].includes(update.status)) return;
                if (update.status === 'CHECKING') { refinement.textContent = t('checking'); return; }
                const provisional = update.status === 'IN_PROGRESS';
                const usable = provisional || ['SUCCESS','PARTIAL'].includes(update.status);
                const report = usable ? update.relationSearchReport : null;
                if (provisional) {
                    if (Number.isSafeInteger(update.sequence)) {
                        if (update.sequence <= lastSequence) return;
                        lastSequence = update.sequence;
                    }
                    // Calls, timers and diagnostic counters also advance the monitor sequence.
                    // Keep the open explanation and reader's focus if its evidence did not change.
                    const key = report && JSON.stringify(report);
                    if (key && key === lastReview) return;
                    lastReview = key;
                }
                const reviewed = candidatePolicy(report?.policy) && Array.isArray(report.sources)
                    ? new Map(report.sources.map(source => [source.node.id, source])) : null;
                let reviewedCount = 0;
                const assessments = Object.create(null);
                for (const node of candidates) {
                    if (reviewed) {
                        const review = node.architectureCandidate && reviewed.get(node.code);
                        if (review) reviewedCount++;
                        assessments[node.code] = candidateAssessment(node,review);
                        continue;
                    }
                    let score = usable ? update.scores?.[node.code] : null;
                    if (provisional) {
                        const detail = update.details?.[node.code];
                        const kind = node.analysisRole === 'PRODUCT' ? 'PRODUCT_SUITABILITY'
                            : node.parentCode ? 'HIERARCHICAL_RELEVANCE' : 'ROOT_RELEVANCE';
                        // A previous draft can have a different catalogue. Only present live interpretations
                        // matching the role and direct parent of this exact preview; final scores are server-typed.
                        if (detail?.kind !== kind || (detail.parentCode ?? null) !== (node.parentCode ?? null)
                            || detail.effectiveRelevance !== score) score = null;
                    }
                    const validScore = Number.isFinite(score) && score >= 0 && score <= 100;
                    if (validScore) assessments[node.code] = {relevance:score / 100,state:'ASSESSED',reason:update.reasons?.[node.code]};
                }
                applyReview(assessments, reviewed ? report : null, provisional);
                if (provisional) {
                    const verified = previewModel.includedRelationships.filter(edge =>
                        edge.previewEvidence.some(item => item.kind === 'REVIEWED')).length;
                    refinement.textContent = reviewed ? t('runningReview', reviewedCount, verified) : t('running', providerLabel());
                    return;
                }
                terminal = true; accepted = true;
                if (reviewed && ['SUCCESS','PARTIAL'].includes(update.status) && report === window.TaxonomyState?.currentRelationSearchReport) {
                    completedReview = {basis:selected, entity, sourceKey:source.sourceKey, report, assessments};
                    updateDecisionLink();
                }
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
        return true;
    }

    function settleRefinementStart(failure) {
        const pending = refinementStart;
        if (!pending) return;
        refinementStart = null;
        clearTimeout(pending.timeout);
        if (failure) pending.reject(failure);
        else if (!basisMatches(pending.basis)) pending.reject(new Error(t('reason.changed')));
        else {
            try {
                if (beginDetail({forceNew:pending.forceNew,manual:pending.manual})) pending.resolve({started:true});
                else pending.reject(new Error(refinement?.textContent || t('review')));
            } catch (rejected) { pending.reject(rejected); }
        }
    }

    // The main action shares the same admission and replacement guards as the live refinement button.
    function prepareAndRefine(options = {}) {
        const forceNew = options.forceNew === true;
        const manual = options.manual !== false;
        if (refinementStart) return refinementStart.promise;
        if (!input.value.trim()) return Promise.reject(new Error(window.TaxonomyI18n.t('analyze.no.text')));
        try { window.TaxonomyAnalysisScope.read(); }
        catch (failure) { return Promise.reject(failure); }
        if (owner?.current?.()) {
            const recovery = window.TaxonomyAnalysisRecovery;
            const plan = recovery?.startPlan(manual, forceNew, true);
            const continuation = ['EXTEND','RELATIONS'].includes(plan?.kind)
                && recovery.canReplaceGeneratedCandidate?.() === true
                && !widensScope(plan,window.TaxonomyState) && !changesCandidateScope(plan,window.TaxonomyState);
            if (owner.hasAcceptedResult?.() && (forceNew || continuation)) clearDetail();
            else return Promise.reject(new Error(owner.hasAcceptedResult?.() ? t('review') : t('running',providerLabel())));
        }
        // The visible draft already carries all admission pins. A forced replacement or
        // a continuation still refreshes the catalogue before accepting its new cohort.
        if (!forceNew && panel.open && page === 'analyze' && confirmed && !composing && basisMatches(basis)) {
            return beginDetail({forceNew, manual}) ? Promise.resolve({started:true})
                : Promise.reject(new Error(refinement?.textContent || t('review')));
        }
        panel.open = true;
        if (live) live.checked = true;
        refresh(true,true);
        let resolve, reject;
        const promise = new Promise((accept,decline) => { resolve = accept; reject = decline; });
        refinementStart = {promise,resolve,reject,basis:currentBasis(),forceNew,manual,
            timeout:setTimeout(() => settleRefinementStart(new Error(t('unavailableRun'))),30000)};
        return promise;
    }

    function element(tag, text, className) {
        const node = document.createElement(tag);
        if (text != null) node.textContent = text;
        if (className) node.className = className;
        return node;
    }

    function label(node) {
        const german = (window.TaxonomyContentLanguage?.uiLanguage?.() || document.documentElement.lang).toLowerCase().startsWith('de');
        const name = german ? node.nameDe || node.nameEn : node.nameEn || node.nameDe;
        return name && name !== node.code ? name + ' (' + node.code + ')' : node.code;
    }

    function renderTree(nodes) {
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
        const shares = window.TaxonomyPreviewModel.previewShares(projection());
        function list(parent) {
            const group = element('ul');
            for (const node of children.get(parent) || []) {
                const item = element('li');
                item.append(element('span', label(node)));
                const hit = matchCaption(node);
                if (hit) item.append(element('small', ' ' + hit, node.score == null ? 'text-body-secondary' : 'analysis-preview-score'));
                item.append(assessmentLabel(node));
                const share = shares.shares.get(node.code);
                const branch = element('small',share > 0 ? t('share.' + shares.kind,decimal.format(share)) : '', 'd-block text-body-secondary');
                branchLabels.set(node.code,branch);
                item.append(branch);
                if (node.architectureCandidate || node.responsibility) item.append(responsibility(node));
                if (node.architectureCandidate) item.append(nodeReasons(node.code));
                if (children.has(node.code)) item.append(list(node.code));
                group.append(item);
            }
            return group;
        }
        tree.replaceChildren(element('p', t('share.help'), 'small text-body-secondary'), list(null));
        return byCode;
    }

    function fragmentSourceButton(span, submittedText, roleName) {
        if (!Number.isInteger(span.start) || !Number.isInteger(span.end) || span.start < 0
                || span.end <= span.start || span.end > submittedText.length
                || submittedText.slice(span.start, span.end) !== span.exactText) return null;
        const button = element('button', t('fragments.showSource'), 'btn btn-link btn-sm px-0');
        button.type = 'button';
        button.setAttribute('aria-label', t('fragments.showRoleSource', roleName));
        button.addEventListener('click', () => {
            const current = input.value;
            if (current.trim() !== submittedText) {
                status.textContent = t('fragments.sourceChanged');
                return;
            }
            // Preview offsets refer to the trimmed request. DOM selections use UTF-16 too.
            const leading = current.length - current.trimStart().length;
            returnToWriting();
            input.setSelectionRange(leading + span.start, leading + span.end);
        });
        return button;
    }

    const v2ReferenceModels = ['APPLICATION_DECISION', 'EVIDENCE_ASSIGNMENT', 'WAITLIST_OFFER', 'RESOURCE_BOOKING'];
    const v3ReferenceModels = [...v2ReferenceModels, 'ARCHIVE_TRANSFER', 'PROCUREMENT_AWARD', 'DATA_CATALOGUE', 'ATTRIBUTE_ACCESS_DECISION'];
    const v4RevisedModels = ['PROCUREMENT_AWARD', 'BACKGROUND_JOB'];
    const v4ReferenceModels = [...v3ReferenceModels, 'BACKGROUND_JOB'];
    const v5RevisedModels = ['CONTINUITY_ACCESS', 'PROTECTED_COLLABORATION', 'SERVICE_RECOVERY'];
    const referenceModels = new Map([
        ['c3-fragments-v2', v2ReferenceModels],
        ['c3-fragments-v3', v3ReferenceModels],
        ['c3-fragments-v4', v4ReferenceModels],
        ['c3-fragments-v5', [...v4ReferenceModels, ...v5RevisedModels]]
    ]);

    function catalogueStateLabel(state) {
        return state === 'draft' || state === 'approved' ? t('fragments.catalogueState.' + state) : state;
    }

    function renderReferenceKnowledge(details, match) {
        const german = (window.TaxonomyI18n.getLocale?.() || document.documentElement.lang).toLowerCase().startsWith('de');
        const sections = [
            ['referenceKnowledge', match.references, reference => {
                const item = element('li', t('fragments.role.' + reference.role) + ' · '
                    + (german ? reference.statementDe : reference.statementEn));
                const citation = [reference.title, reference.edition, reference.locator].filter(Boolean).join(' · ');
                const linked = /^https:\/\/[a-z0-9]/i.test(reference.url);
                const source = element(linked ? 'a' : 'span', citation);
                if (linked) source.href = reference.url;
                item.append(element('br'), source);
                return item;
            }],
            ['checks', match.checks, text => element('li', german ? text.de : text.en)],
            ['questions', match.questions, text => element('li', german ? text.de : text.en)]
        ];
        for (const [key, records, renderItem] of sections) {
            if (!records?.length) continue;
            details.append(element('h3', t('fragments.' + key), 'h6 mt-2'));
            const list = element('ul', null, 'small');
            records.forEach(record => list.append(renderItem(record)));
            details.append(list);
        }
    }

    function renderReusableDesign(design, blocks, submittedText) {
        const region = byId('analysisPreviewFragments');
        if (!region || region.hidden) return;
        function itemWithSource(label, span) {
            const item = element('li', label + ' ');
            const button = span && fragmentSourceButton(span, submittedText, label);
            if (button) item.append(button);
            return item;
        }
        for (const block of blocks || []) {
            const details = element('details', null, 'mb-2');
            const title = block.title + ' · ' + block.version;
            details.append(element('summary', title), element('p',
                t('fragments.org.' + block.policy, block.targetOrgId, block.ruleOrgId), 'small mb-1'));
            const list = element('ul', null, 'small');
            list.append(itemWithSource(block.evidence.exactText, block.evidence));
            for (const node of block.elements) list.append(element('li', node.code + ' · ' + node.title));
            for (const edge of block.relations) {
                list.append(element('li', [edge.sourceCode, edge.type, edge.targetCode].join(' → ')));
            }
            details.append(list);
            region.append(details);
        }
        if (!design?.steps?.length) return;
        const details = element('details', null, 'mb-2');
        details.append(element('summary', t('fragments.workflow', design.steps.length, design.transfers.length)),
            element('p', t('fragments.workflowReview'), 'small mb-1'));
        const list = element('ol', null, 'small');
        for (const step of design.steps) {
            const label = [step.role, step.action, step.object, step.condition].filter(Boolean).join(' · ');
            const item = itemWithSource(label, step.source);
            for (const edge of design.transfers.filter(link => link.fromStep === step.id)) {
                const next = design.steps.find(target => target.id === edge.toStep);
                if (next) item.append(element('div', edge.state + ' → ' + next.action, 'text-body-secondary'));
            }
            list.append(item);
        }
        details.append(list);
        region.append(details);
    }

    function renderFragments(matches, nodes, submittedText, hasLocalBlocks) {
        const region = byId('analysisPreviewFragments');
        if (!region) return;
        region.replaceChildren();
        region.hidden = !byId('analysisArchitectureFragments')?.checked;
        if (region.hidden) return;
        region.append(element('h2', t('fragments.heading'), 'h6'));
        if (!matches?.length) {
            if (!hasLocalBlocks) region.append(element('p', t('fragments.empty'), 'small'));
            return;
        }
        const catalogue = new Map(nodes.map(node => [node.code, node]));
        const ordered = [...matches].sort((left, right) => Number(right.status === 'SUGGESTED') - Number(left.status === 'SUGGESTED'));
        for (const match of ordered) {
            const details = element('details', null, 'mb-2');
            details.append(element('summary', t('fragments.' + match.id) + ' · ' + t('fragments.' + match.status)));
            if (match.localImplementation) {
                const use = match.localImplementation;
                details.append(element('p', t('fragments.localUse', use.elementTitle, use.elementId,
                    use.targetOrgTitle, use.ruleOrgTitle), 'small'));
            }
            const list = element('ul', null, 'small mt-1');
            for (const role of match.roles || []) {
                if (!role.required && !role.evidence) continue;
                const roleName = t('fragments.role.' + role.id);
                const item = element('li', roleName + ' · ' + t(role.reviewRole ? 'fragments.specified' : 'fragments.' + role.finding));
                if (role.evidence) {
                    item.append(element('q', role.evidence.exactText.trim(), 'd-block'));
                    const source = fragmentSourceButton(role.evidence, submittedText, roleName);
                    if (source) item.append(source);
                }
                list.append(item);
            }
            if (list.childElementCount) details.append(element('h3', t('fragments.projectEvidence'), 'h6 mt-2'), list);
            if (match.status === 'SUGGESTED' || match.status === 'INCOMPLETE') renderReferenceKnowledge(details, match);
            if (match.candidates?.length) {
                details.append(element('p', t('fragments.catalogue'), 'small mb-0'));
                const bindings = element('ul', null, 'small');
                for (const candidate of match.candidates) {
                    const node = catalogue.get(candidate.code);
                    bindings.append(element('li', t('fragments.role.' + candidate.role) + ' · '
                        + (node ? label(node) : candidate.code)
                        + (candidate.catalogueState ? ' · ' + catalogueStateLabel(candidate.catalogueState) : '')));
                }
                details.append(bindings);
            }
            for (const edge of match.recordedRelationships || []) {
                details.append(element('p', edge.sourceCode + ' ' + edge.relationType
                    + (edge.bidirectional ? ' ↔ ' : ' → ') + edge.targetCode, 'small'));
            }
            // Both service editions continue to use the published reference models.
            let edition = ['c3-fragments-v6', 'c3-fragments-v7'].includes(match.version) ? 'c3-fragments-v5' : match.version;
            if (match.status === 'SUGGESTED' && referenceModels.get(edition)?.includes(match.id)) {
                if (edition === 'c3-fragments-v5' && !v5RevisedModels.includes(match.id)) edition = 'c3-fragments-v4';
                if (edition === 'c3-fragments-v4' && !v4RevisedModels.includes(match.id)) edition = 'c3-fragments-v3';
                const path = '/architecture-fragments/' + edition + '/' + match.id + '.xml';
                const link = element('a', t('fragments.downloadReference'), 'small');
                link.href = window.TaxonomyI18n.resolveUrl?.(path) || path;
                link.download = match.id + '.xml';
                details.append(link);
            }
            region.append(details);
        }
    }

    function matchSummary(displayed, recordedCount) {
        let direct = 0, fragments = 0, prepared = 0, other = 0;
        for (const node of displayed) {
            if (node.retrievalProvenance === 'ARCHITECTURE_FRAGMENT') fragments++;
            else if (node.retrievalProvenance === 'PREPARED_RELATION') prepared++;
            else if (node.score != null && (!node.retrievalProvenance || node.retrievalProvenance === 'DIRECT')) direct++;
            else other++;
        }
        const parts = [t('directMatches', direct)];
        if (fragments) parts.push(t('fragmentElements', fragments));
        if (prepared) parts.push(t('preparedNeighbors', prepared));
        if (other) parts.push(t('otherSuggestions', other));
        if (recordedCount != null) parts.push(t('recordedCount', recordedCount));
        return parts.join(' · ');
    }

    function render(data, roots, submittedText) {
        const methods = {CATALOGUE_LEXICAL:'lexical',CATALOGUE_ONNX:'semantic',CATALOGUE_HYBRID:'hybrid'};
        if (!Object.hasOwn(methods, data.method) || !Array.isArray(data.nodes) || !Array.isArray(data.associations)) {
            throw new Error('Unsupported catalogue preview');
        }
        const fragmentQuestion = byId('analysisPreviewFragmentQuestion');
        if (fragmentQuestion && question) {
            const hasFragment = data.architectureFragments?.some(f => f.status === 'SUGGESTED' && f.candidates?.length);
            fragmentQuestion.hidden = fragmentQuestion.disabled = !hasFragment;
            if (!hasFragment && question.value === 'fragments') question.value = 'overview';
            if (hasFragment && !chosenQuestion && question.value === 'overview') question.value = 'fragments';
        }
        previewModel = window.TaxonomyPreviewModel.create(data, {roots, requirement:submittedText, textVersion:generation,
            sourceKey:JSON.stringify([currentContext(),data.catalogueRevision,data.commit,data.semanticRevision]),
            language:document.documentElement.lang});
        // A portable report opens its own decision tree. Never project its findings onto a local hit.
        if (currentImport()) {
            const catalogue = importedCatalogue(previewModel);
            if (importedReview.catalogue && importedReview.catalogue !== catalogue) importedReview = null;
            else importedReview.catalogue = catalogue;
        }
        if (!completedReview) completedReview = restoredReview(previewModel);
        if (currentReview() && completedReview.sourceKey === previewModel.sourceKey) {
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, completedReview.assessments, completedReview.report.result?.edges);
        } else {
            completedReview = null;
        }
        updateDecisionLink();
        activeRoots = roots;
        const displayed = previewModel.nodes.filter(node => node.score != null || node.architectureCandidate === true);
        const count = displayed.length;
        retry.hidden = data.method !== 'CATALOGUE_LEXICAL';
        const recordedCount = Array.isArray(data.relationships) ? previewModel.relationships.length : null;
        status.textContent = t('method.' + methods[data.method]) + ' · '
            + (count ? matchSummary(displayed, recordedCount) : t('noMatches'));
        localStatus = status.textContent;
        const firstResults = results.hidden;
        results.hidden = !count;
        if (emptyActions) emptyActions.hidden = Boolean(count);
        updateFullAnalysisJump();
        results.setAttribute('aria-busy', 'false');
        confirmed = count ? previewModel : null;
        assessedLabels.clear();
        window.TaxonomyAdministrativeCatalogue?.render(data.publicAdministrationRevision, data.administrativeSources);
        renderFragments(data.architectureFragments, data.nodes, submittedText, data.organizationBlocks?.length);
        renderReusableDesign(data.functionalPreview, data.organizationBlocks, submittedText);
        if (!count) {
            clearResultRegions();
            presentArchitecture();
            settleRefinementStart(new Error(t('noComponents')));
            return;
        }
        actionStatus();
        renderProjection();
        settleRefinementStart();
        // Bring the first diagram into reach while writing. A toggle, an ordinary
        // focus change, later result updates and deliberate panning keep their viewport.
        if (firstResults && workspaceActive && document.activeElement === input && writing
                && (!window.visualViewport || window.visualViewport.scale === 1)) {
            const viewport = window.visualViewport;
            const canvas = !graph?.hidden && graph?.querySelector('svg')?.getBoundingClientRect();
            const editor = input.getBoundingClientRect();
            const top = viewport?.offsetTop ?? 0, bottom = top + (viewport?.height ?? window.innerHeight);
            if (canvas && (editor.top < top || editor.bottom > bottom || canvas.top < top || canvas.bottom > bottom)) {
                if (pairedColumns?.matches === false && window.innerHeight - viewport?.height > 1) fitVisibleEditor();
                else revealLiveWorkspace();
            }
        }
    }

    function renderProjection() {
        const view = projection();
        if (!view) return;
        reasonDisclosures.clear();
        branchLabels.clear();
        assessedLabels.clear();
        const scroll = [tree, components].filter(Boolean).map(region => [region, region.scrollTop, region.scrollLeft]);
        const byCode = renderTree(view.nodes);
        componentLayout(view.nodes, byCode, view);
        renderRelationships(view.relationships, byCode);
        renderPreparedRelationships(view.preparedFocus, byCode, confirmed);
        renderOtherQuestions(view);
        presentArchitecture();
        associations.replaceChildren();
        const pairs = view.associations;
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
            associations.textContent = t(activeRoots.length === 1 ? 'singleRoot' : 'noAssociations');
        }
        const revision = view.catalogueRevision;
        const source = [t('catalogue', /^[0-9a-f]{64}$/.test(revision) ? revision.slice(0,12) : revision)];
        if (view.commit) source.push(t('commit', view.commit.slice(0, 12)));
        if (view.semanticRevision != null) source.push(t('revision', view.semanticRevision));
        byId('analysisPreviewSource').textContent = source.join(' · ');
        byId('analysisPreviewSource').title = [revision,view.commit].filter(Boolean).join(' · ');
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
        const importKey = hypothesis => JSON.stringify([previewModel?.sourceKey,
            hypothesis.preparationId, hypothesis.id, hypothesis.catalogueRevision]);
        const displayedImports = new Set(hypotheses.map(importKey));
        for (const [key, state] of preparedImportStates) {
            if (displayedImports.has(key)) continue;
            if (state.phase === 'idle') preparedImportStates.delete(key);
            else state.present = null;
        }
        if (!hypotheses.length) {preparedRelationships.textContent = t('noPreparedLinks'); return;}
        const bundledOnly = hypotheses.every(h => h.preparationId === focus.preparationId
            && window.TaxonomyPreviewModel.preparedSourceKey(h) === 'analysis.preview.bundledSource');
        const coverage = bundledOnly ? 'bundledSelection' : focus.complete ? 'preparedComplete' : 'preparedPartial';
        preparedRelationships.append(element('p', t(coverage), 'form-text'));
        for (const hypothesis of hypotheses) {
            const details = element('details', null, 'border rounded p-2 mb-2');
            const key = 'mermaid.relation.' + hypothesis.relationType.toLowerCase().replaceAll('_','.');
            const translated = window.TaxonomyI18n.t(key);
            const type = translated && translated !== key ? translated : hypothesis.relationType;
            details.append(element('summary', t('recordedLink', label(byCode.get(hypothesis.sourceCode)), type, '→',
                label(byCode.get(hypothesis.targetCode)))));
            details.append(element('small', window.TaxonomyI18n.t(window.TaxonomyPreviewModel.preparedSourceKey(hypothesis)),
                'd-block text-body-secondary mt-2'));
            const content = window.TaxonomyContentLanguage?.preparedText?.(hypothesis) || hypothesis;
            details.append(element('p', content.rationale, 'small mt-2 mb-1'));
            if (content.conditions?.length) {
                details.append(element('strong', t('preparedConditions'), 'small'));
                const conditions = element('ul', null, 'small');
                content.conditions.forEach(condition => conditions.append(element('li', condition)));
                details.append(conditions);
            }
            for (const evidence of hypothesis.evidence || []) {
                details.append(element('small', evidence.code + ' · ' + t('evidenceField.' + evidence.field), 'text-body-secondary'));
                details.append(element('blockquote', evidence.quote, 'small border-start ps-2 text-break'));
            }
            const publications = window.TaxonomyCataloguePublications?.list(hypothesis);
            if (publications) details.append(publications);
            details.append(element('small', t('preparedRequirementCheck'), 'd-block text-body-secondary'));
            if (window.TaxonomyRoleSurface?.getContext?.()?.architectureMutationAllowed === true && window.TaxonomyProposalsApi?.fromPrepared) {
                const button = element('button', t('preparedImport'), 'btn btn-sm btn-outline-primary mt-2');
                button.type = 'button'; button.dataset.preparedHypothesis = hypothesis.id; button.disabled = !source;
                const feedback = element('p', '', 'small mt-1 mb-0'); feedback.setAttribute('role','status');
                const key = importKey(hypothesis);
                let state = preparedImportStates.get(key);
                if (!state) { state = {phase:'idle'}; preparedImportStates.set(key, state); }
                // A perspective can replace the controls while the same import is
                // pending. The request publishes to the currently mounted controls.
                state.present = () => {
                    button.disabled = !source || source !== confirmed || !basisMatches(basis)
                        || state.phase === 'pending' || state.phase === 'done';
                    feedback.textContent = state.phase === 'done' ? t('preparedImported')
                        : state.phase === 'pending' ? t('preparedImporting')
                        : state.phase === 'failed' ? t('preparedImportFailed') : '';
                };
                state.present();
                button.addEventListener('click', async () => {
                    if (!source || button.disabled || source !== confirmed || !basisMatches(basis)
                        || preparedImportStates.get(key) !== state || state.phase === 'pending' || state.phase === 'done') return;
                    state.phase = 'pending'; state.present();
                    const lifetime = new AbortController(); pendingImports.add(lifetime);
                    const current = () => !lifetime.signal.aborted && preparedImportStates.get(key) === state
                        && source === confirmed && basisMatches(basis);
                    try {
                        const response = await window.TaxonomyProposalsApi.fromPrepared({preparationId:hypothesis.preparationId,
                            hypothesisId:hypothesis.id,catalogueRevision:hypothesis.catalogueRevision}, {signal:lifetime.signal});
                        if (!response.ok) throw new Error('HTTP ' + response.status);
                        if (current()) { state.phase = 'done'; state.present?.(); }
                    } catch (_) {
                        if (current()) { state.phase = 'failed'; state.present?.(); }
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
        if (questionStatus) questionStatus.textContent = '';
        impactNode?.replaceChildren();
        if (byId('analysisPreviewImpactStatus')) byId('analysisPreviewImpactStatus').textContent = '';
        updateImpactAction();
    }

    function clearDisplay() {
        window.TaxonomyAdministrativeCatalogue?.render(null, []);
        const fragments = byId('analysisPreviewFragments');
        if (fragments) { fragments.hidden = true; fragments.replaceChildren(); }
        destroyGraph();
        preparedImportStates.clear();
        previewModel = displayedModel = displayedBasis = displayedQuestion = admittedContext = null;
        results.hidden = true;
        results.setAttribute('aria-busy', 'false');
        clearResultRegions();
    }

    function cancel(retain) {
        clearDetail();
        if (emptyActions) emptyActions.hidden = true;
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

    function keepOptionInPlace(update) {
        const option = document.activeElement;
        if (!workspaceActive || panel.parentElement !== inlineHost || !option?.matches?.('#analysisRequirementCard input[type="checkbox"]')
                || !(inlineHost.compareDocumentPosition(option) & Node.DOCUMENT_POSITION_FOLLOWING)) return update();
        const before = option.getBoundingClientRect();
        if (before.bottom <= 0 || before.top >= window.innerHeight) return update();
        // Measure each synchronous update separately. Native scroll anchoring can
        // absorb part of it; scrolling while waiting for the server stays untouched.
        try {
            return update();
        } finally {
            const delta = option.getBoundingClientRect().top - before.top;
            if (document.activeElement === option && Math.abs(delta) >= 1) window.scrollBy({top:delta, behavior:'instant'});
        }
    }

    function refresh(force, immediate) {
        keepOptionInPlace(() => schedulePreview(force, immediate));
    }

    function schedulePreview(force, immediate) {
        syncWorkspace();
        const text = input.value.trim();
        let nextBasis, context;
        try { context = currentContext(); nextBasis = JSON.stringify([text, context]); } catch (_) { nextBasis = null; }
        if (refinementStart && (nextBasis !== refinementStart.basis || !panel.open || page !== 'analyze'))
            settleRefinementStart(new Error(t('reason.changed')));
        const sourceChanged = nextBasis !== basis;
        if (sourceChanged) { completedReview = null; clearDetail(); basis = nextBasis; }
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
        const retain = Boolean(text && context && context === admittedContext && !(scope.architectureFragments && sourceChanged));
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
                if (scope.architectureFragments) payload.architectureFragments = true;
                if (scope.publicAdministrationRevision) payload.publicAdministrationRevision = scope.publicAdministrationRevision;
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
                keepOptionInPlace(() => render(data, scope.taxonomyRoots, text));
                admittedContext = context;
            } catch (failure) {
                if (ticket !== generation || !text) return;
                keepOptionInPlace(() => {
                    clearDetail();
                    clearDisplay();
                    const reason = failure.status === 400 ? 'invalid' : failure.status === 401 || failure.status === 403
                        ? (failure.status === 401 ? 'signedOut' : 'denied') : [404,409,503].includes(failure.status) ? 'unavailable' : 'error';
                    status.textContent = t(reason);
                    settleRefinementStart(new Error(status.textContent));
                    retry.hidden = false;
                });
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
    question?.addEventListener('change', () => { chosenQuestion = true; renderProjection(); });
    byId('analysisArchitectureFragments')?.addEventListener('change', () => { chosenQuestion = false; });
    impactNode?.addEventListener('change', updateImpactAction);
    impactAction?.addEventListener('click', async () => {
        updateImpactAction();
        if (impactAction.disabled) return;
        const selected = basis, code = impactNode.value;
        const expectedContext = {...window.TaxonomyArchitectureWorkflow.getScope(), commit:confirmed.commit};
        impactAction.disabled = true;
        try {
            await window.TaxonomyGraph.openForNode(code, {mode:'enriched',expectedContext,trigger:impactAction});
        } catch (_) {
            if (basisMatches(selected)) byId('analysisPreviewImpactStatus').textContent = t('impactFailed');
        } finally { updateImpactAction(); }
    });
    panel.querySelector?.('.analysis-preview-input-link')?.addEventListener('click', event => {
        event.preventDefault(); returnToWriting();
    });
    byId('diagramViewSelector')?.addEventListener('click', event => {
        if (event.target.closest('button[data-view]')) revealCatalogueSurface(byId('taxonomyTree'));
    });
    byId('analysisWorkspacePreviewJump')?.addEventListener('click', () => {
        const region = architectureMode === 'tree' ? tree : graph && !graph.hidden ? graph : components;
        const target = emptyActions && !emptyActions.hidden ? status : region?.querySelector('svg') || region;
        target?.focus({preventScroll:true});
        target?.scrollIntoView({block:'nearest', behavior:'instant'});
    });
    byId('analysisPreviewChooseSources')?.addEventListener('click', () => {
        advanced.open = true;
        byId('analysisAdministrativeCatalogue').focus();
    });
    function updateFullAnalysisJump() {
        const standard = byId('analyzeBtn');
        if (fullAnalysisJump) fullAnalysisJump.disabled = !standard || standard.disabled || standard.hidden;
    }
    fullAnalysisJump?.addEventListener('click', () => {
        const mode = byId('analysisExecutionMode');
        if (mode) { mode.value = 'EXHAUSTIVE'; mode.dispatchEvent(new Event('change',{bubbles:true})); }
        byId('analyzeBtn')?.focus();
    });
    decisionLink?.addEventListener('click', () => {
        if (!accountAllowed || !(currentReview() || currentImport())) { updateDecisionLink(); return; }
        const decision = byId('viewDecision');
        if (!decision || decision.disabled) return;
        panel.open = false;
        if (live) live.checked = false;
        refresh();
        decision.click();
        decision.focus();
        decision.scrollIntoView({block:'nearest'});
    });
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
    for (const id of ['providerSelect','interactiveMode','includeArchitectureView','analysisExecutionMode']) byId(id)?.addEventListener('change', () => refresh());
    if (action && byId('analyzeBtn') && typeof MutationObserver !== 'undefined')
        new MutationObserver(() => { actionStatus(); updateFullAnalysisJump(); })
            .observe(byId('analyzeBtn'), {attributes:true, attributeFilter:['disabled','hidden']});
    document.addEventListener('taxonomy:content-language-changed', () => refresh());
    document.addEventListener('taxonomy:analysis-recovery-updated', () => {
        if (restoreCanonicalReview && !owner && !completedReview && confirmed && basisMatches(basis)) {
            completedReview = restoredReview(previewModel);
            if (completedReview && currentReview()) {
                previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, completedReview.assessments, completedReview.report.result?.edges);
                renderProjection();
            }
        }
        actionStatus();
        updateDecisionLink();
        if (owner && architectureLink && !owner.canOpenArchitecture()) architectureLink.hidden = true;
    });
    for (const event of ['taxonomy:analysis-evidence-imported','taxonomy:analysis-invalidated','taxonomy:analysis-draft-reset',
        'taxonomy:analysis-manual-edit', 'taxonomy:analysis-draft-restored']) document.addEventListener(event, change => {
        restoreCanonicalReview = event === 'taxonomy:analysis-draft-restored';
        importedReview = null;
        const state = window.TaxonomyState, text = change?.detail?.requirement;
        if (event === 'taxonomy:analysis-evidence-imported' && typeof text === 'string' && text.trim()
            && text === state?.lastAnalyzedText && text === input.value
            && candidatePolicy(state.currentRelationSearchReport?.policy)
            && Array.isArray(state.currentRelationSearchReport.sources)) {
            importedReview = {report:state.currentRelationSearchReport, binding:state.currentModelBinding,
                text, context:importContext(), catalogue:confirmed && importedCatalogue(confirmed)};
        }
        completedReview = null; clearDetail(); refresh(true);
    });
    document.addEventListener('taxonomy:analysis-text-restored', () => {
        restoreCanonicalReview = true;
        refresh(true, true);
    });
    input.addEventListener('compositionstart', () => { composing = true; refresh(); });
    input.addEventListener('compositionend', () => { composing = false; refresh(false, true); });
    input.addEventListener('input', event => {
        writing = true;
        if (importedReview) updateDecisionLink();
        if (!basisMatches(basis)) restoreCanonicalReview = false;
        if (event.isComposing) composing = true;
        refresh(false, !composing && committedBoundary(event));
    });
    // A native caret or scroll anchor can change scrollY after input. Only user
    // interaction cancels bringing the first result into reach while typing.
    for (const event of ['pointerdown', 'wheel', 'touchmove']) {
        window.addEventListener?.(event, () => { writing = false; }, {capture:true, passive:true});
    }
    // Pinch zoom and deliberate page panning remain under the reader's control.
    window.visualViewport?.addEventListener('resize', fitVisibleEditor);
    input.addEventListener('focus', fitVisibleEditor);
    input.addEventListener('blur', () => {
        writing = false;
        document.body.style.removeProperty('--analysis-visual-height');
    });
    pairedColumns?.addEventListener?.('change', syncWorkspace);
    shortEditor?.addEventListener?.('change', event => {
        if (event.matches && workspaceActive && document.activeElement === input) {
            input.scrollIntoView({block:'start', behavior:'instant'});
        }
    });
    live?.addEventListener('change', () => {
        panel.open = live.checked;
        refresh(false, true);
    });
    panel.addEventListener('toggle', () => {
        syncWorkspace();
        // The checkbox already handled this state; its delayed native notification must not flush later typing.
        if (live && live.checked === panel.open) return;
        if (live) live.checked = panel.open;
        refresh(false, true);
        if (panel.open) revealLiveWorkspace();
    });
    retry.addEventListener('click', () => refresh(true));
    document.addEventListener('taxonomy:page-activated', event => { page = event.detail.page; updateSavedLink(); refresh(); });
    for (const name of ['taxonomy:analysis-selection-changed',
        'taxonomy:analysis-source-ready', 'taxonomy:repository-context-changed', 'taxonomy:architecture-scope-changed']) {
        document.addEventListener(name, () => refresh());
    }
    let presentedEntity = currentEntity();
    document.addEventListener('taxonomy:entity-context-changed', () => {
        const next = currentEntity();
        if (next !== presentedEntity) restoreCanonicalReview = false;
        if (next !== presentedEntity && (owner || completedReview)) {
            // The local query uses text and catalogue scope. Only the review belongs to a requirement.
            const hadPreview = Boolean(confirmed);
            completedReview = null;
            clearDetail();
            if (hadPreview && basisMatches(basis)) {
                confirmed = previewModel;
                renderProjection();
                actionStatus();
            }
        }
        presentedEntity = next;
        updateSavedLink();
        refresh();
    });
    window.addEventListener?.('pagehide', () => cancel());

    document.addEventListener('taxonomy:roles-ready', () => {
        if (window.TaxonomyRoleSurface?.getContext?.()?.analysisExecutionAllowed !== true) { accountAllowed = false; completedReview = null; importedReview = null; clearDetail(); }
        refresh(true);
    });
    document.addEventListener('DOMContentLoaded', () => {
        window.TaxonomyArchitectureLifecycle?.onStandChange?.(() => refresh());
        refresh();
    });
    window.TaxonomyAnalysisPreview = Object.freeze({prepareAndRefine});
}());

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
    const retry = byId('analysisPreviewRetry');
    const t = (key, ...args) => window.TaxonomyI18n.t('analysis.preview.' + key, ...args);
    const candidatePolicy = policy => window.TaxonomyCandidateEvidence?.isReviewPolicy(policy) === true;
    const reviewLabels = {QUESTIONED:'reviewQuestioned', SUPPORTED:'reviewSupported',
        REJECTED:'reviewRejected', UNREVIEWED:'reviewUnassessed'};
    const projectCandidates = (nodes, report) =>
        window.TaxonomyCandidateEvidence?.projectCandidates(nodes, report, state => t(reviewLabels[state]));
    const action = byId('analysisPreviewRefine'), refinement = byId('analysisPreviewRefinement');
    const autoRefine = byId('analysisPreviewAutoRefine');
    const architectureLink = byId('analysisPreviewArchitectureLink');
    const advanced = byId('analysisAdvancedControls');
    const decisionLink = byId('analysisPreviewDecision');
    let page = window.location.hash.slice(1) || 'analyze';
    let composing = false, suspended = false, accountAllowed = false;

    const {syncWorkspace, revealLiveWorkspace, returnToWriting, revealResults, keepOptionInPlace} =
        window.TaxonomyPreviewWorkspace.create({byId, panel, input, active:() => page === 'analyze'});
    const selection = window.TaxonomyPreviewQuery.createSelection({readText:() => input.value, readContext:currentContext});
    const isCurrent = source => source === selection.confirmed && selection.matches(selection.basis);
    const imports = window.TaxonomyPreviewQuery.createImports({
        submit:(payload, options) => window.TaxonomyProposalsApi.fromPrepared(payload, options),
        isCurrent
    });
    const explanations = window.TaxonomyPreviewQuery.createExplanations({
        isCurrent:source => accountAllowed && isCurrent(source),
        api:() => window.AnalysisApi,
        options:() => ({
            provider:byId('providerSelect')?.value, language:window.TaxonomyContentLanguage?.analysis?.(),
            text:input.value.trim(), roots:selection.roots, fragments:Boolean(byId('analysisArchitectureFragments')?.checked)
        }),
        onResult:(code, result) => view.explain(code, result)
    });
    const view = window.TaxonomyPreviewView.create({
        byId, t, imports, selection, explainNode:explanations.request, selectFragmentSource,
        rememberPreviewMode:mode => review.rememberPreviewMode(mode),
        canImport:() => window.TaxonomyRoleSurface?.getContext?.()?.architectureMutationAllowed === true
            && Boolean(window.TaxonomyProposalsApi?.fromPrepared)
    });
    const editor = {
        get basis() { return selection.basis; }, matches:selection.matches,
        get active() { return !suspended && page === 'analyze' && !panel.hidden; },
        get open() { return panel.open; },
        get canReview() { return Boolean(action); },
        get loading() { return query.loading(); },
        get text() { return input.value; },
        get entity() { return currentEntity(); },
        get mode() { return view.mode; },
        get scope() { return window.TaxonomyArchitectureWorkflow.getScope(); },
        get confirmed() { return selection.confirmed; },
        get importContext() { return importContext(); },
        get composing() { return composing; },
        readBasis:selection.readBasis
    };
    const review = window.TaxonomyPreviewReview.create({
        source:editor,
        session:{
            get state() { return window.TaxonomyState; },
            get account() { return window.TaxonomyRoleSurface?.getContext?.(); },
            get workspace() { return window.TaxonomyAnalysisSession?.state?.(); },
            get context() { return window.__TaxonomyAnalysisSessionContext; },
            get recovery() { return window.TaxonomyAnalysisRecovery; },
            reportFrom:result => window.TaxonomyScoring?.relationSearchReportFrom(result)
        },
        projectCandidates, candidatePolicy, applyReview:view.applyReview, onDecision:updateDecisionLink,
        onStatus:showReviewStatus, onUnbound:actionStatus,
        onOpen(mode) {
            view.mode = mode;
            panel.open = true;
            if (live) live.checked = true;
            refresh(false,true);
        },
        onProgressStart() {
            cancelAutomatic();
            if (action) action.disabled = true;
            retry.hidden = true;
        }
    });
    const {prepareAndRefine, settle:settleRefinementStart, selectionChanged, scheduleAutomatic, cancelAutomatic} =
        window.TaxonomyPreviewRefinement.create({
            source:editor, review, clear:clearDetail, begin:beginDetail,
            validate() {
                if (!input.value.trim()) throw new Error(window.TaxonomyI18n.t('analyze.no.text'));
                window.TaxonomyAnalysisScope.read();
            },
            open() {
                panel.open = true;
                if (live) live.checked = true;
                refresh(true, true);
            },
            message(key) {
                if (key === 'declined') return refinement?.textContent || t('review');
                return key === 'running' ? t(key, providerLabel()) : t(key);
            },
            autoEnabled:() => autoRefine?.checked && !action.disabled
                && !window.TaxonomyAnalysisRecovery?.isRestoring?.() && window.TaxonomyReferenceApi?.aiStatus,
            checkProvider:provider => window.TaxonomyReferenceApi.aiStatus(provider),
            onUnavailable:() => { refinement.textContent = t('autoUnavailable', providerLabel()); }
        });
    const query = window.TaxonomyPreviewQuery.create({
        source:{
            scope:() => window.TaxonomyArchitectureWorkflow?.getScope?.(),
            hasScope:() => Boolean(window.TaxonomyArchitectureWorkflow?.getScope),
            search:() => window.location.search,
            model:() => window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.(),
            lifecycle:() => window.TaxonomyArchitectureLifecycle,
            workspace:() => window.TaxonomyArchitectureWorkspace
        },
        api:() => window.AnalysisApi,
        async authorize() {
            const roles = window.TaxonomyRoleSurface;
            if (roles) await roles.ready;
            const account = roles ? roles.getContext() : await window.TaxonomyApiClient.getAccountContext();
            return account?.analysisExecutionAllowed === true;
        },
        isCurrent:selection.matches,
        onPermission(allowed) {
            accountAllowed = allowed;
            if (!allowed) {
                cancel();
                status.textContent = t('permission');
                settleRefinementStart(new Error(status.textContent));
            }
        },
        onChange:() => refresh(true),
        onResult(data, roots, text, ticket, context) {
            keepOptionInPlace(() => render(data, roots, text, ticket, context));
        },
        onFailure(failure) {
            keepOptionInPlace(() => {
                clearDetail();
                clearDisplay();
                const reason = failure.status === 400 ? 'invalid' : failure.status === 401 || failure.status === 403
                    ? (failure.status === 401 ? 'signedOut' : 'denied') : [404,409,503].includes(failure.status) ? 'unavailable' : 'error';
                status.textContent = t(reason);
                settleRefinementStart(new Error(status.textContent));
                retry.hidden = false;
            });
        }
    });

    function currentEntity() {
        const entity = window.TaxonomyAppChrome?.getContext?.();
        return JSON.stringify([entity?.project?.id,entity?.requirement?.id,entity?.requirement?.versionId,
            entity?.source?.snapshotId,entity?.source?.requirementVersionId]);
    }

    function importContext() {
        const source = window.TaxonomyArchitectureWorkflow?.getScope?.();
        return JSON.stringify([window.TaxonomyRoleSurface?.getContext?.()?.username,
            window.TaxonomyAnalysisSession?.state?.().workspaceId, currentEntity(),
            source?.repositoryId, source?.workspaceScopeKey ?? source?.workspaceId, source?.branch]);
    }

    function updateDecisionLink() {
        if (!decisionLink) return;
        const fromFile = review.currentImport();
        decisionLink.hidden = !accountAllowed || !(fromFile || review.currentReview());
        decisionLink.textContent = t(fromFile ? 'openImportedDecision' : 'openDecision');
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

    function clearDetail() {
        cancelAutomatic();
        review.detach();
        explanations.cancel();
        imports.cancel();
        selection.withdraw();
        view.clearDetail();
        updateDecisionLink();
        if (action) { action.disabled = true; action.hidden = true; }
        if (architectureLink) architectureLink.hidden = true;
        if (refinement) refinement.textContent = '';
    }

    function providerLabel() {
        const picker = byId('providerSelect');
        return picker?.selectedOptions?.[0]?.textContent?.trim() || picker?.value || t('serverDefault');
    }

    function showReviewStatus({key, reviewedCount, architecture, relationships}) {
        if (key === 'runningReview') refinement.textContent = t(key, reviewedCount, view.verifiedCount());
        else if (key === 'running') refinement.textContent = t(key, providerLabel());
        else if (Number.isInteger(reviewedCount)) refinement.textContent = view.reviewSummary(key, reviewedCount);
        else refinement.textContent = t(key) + (relationships ? ' ' + t('relationships') : '');
        if (architectureLink && architecture !== undefined) architectureLink.hidden = !architecture;
    }

    function actionStatus(forceNew = false, manual = true) {
        if (!action) return;
        const session = window.TaxonomyAnalysisSession?.state?.();
        const standard = byId('analyzeBtn'), recovery = window.TaxonomyAnalysisRecovery;
        const needsProvider = ['MANUAL','LOCAL_ONNX'].includes(byId('providerSelect')?.value)
            || manual !== false && byId('interactiveMode')?.checked;
        const available = !suspended && accountAllowed && session?.ready && session.workspaceId && !recovery?.isRestoring?.()
            && !session.conflict && !session.restoring && recovery?.startManagedAnalysis && standard && !standard.disabled
            && window.TaxonomyStartupProgress?.analysisReady?.() !== false;
        const decision = review.actionState({forceNew, manual, available, needsProvider});
        if (!decision) return;
        action.hidden = false;
        action.disabled = !decision.admitted;
        if (Number.isInteger(decision.reviewedCount)) showReviewStatus({...decision, architecture:review.canOpenReview()});
        else refinement.textContent = t(decision.key, providerLabel());
        if (decision.admitted) scheduleAutomatic(byId('providerSelect')?.value);
        else cancelAutomatic();
        return decision.admitted;
    }

    function beginDetail(options = {}) {
        const forceNew = options.forceNew === true;
        const manual = options.manual !== false;
        return Boolean(actionStatus(forceNew,manual) && review.begin({manual, forceNew}));
    }

    function selectFragmentSource(span, submittedText) {
        const current = input.value;
        if (current.trim() !== submittedText) {
            status.textContent = t('fragments.sourceChanged');
            return;
        }
        // The model's offsets refer to the trimmed request. DOM selections also use UTF-16.
        const leading = current.length - current.trimStart().length;
        returnToWriting();
        input.setSelectionRange(leading + span.start, leading + span.end);
    }

    function render(data, roots, submittedText, generation, context) {
        const model = window.TaxonomyPreviewModel.create(data, {roots, requirement:submittedText, textVersion:generation,
            sourceKey:JSON.stringify([context,data.catalogueRevision,data.commit,data.semanticRevision]),
            language:document.documentElement.lang});
        const retained = review.reviewFor(model);
        const initial = retained ? window.TaxonomyPreviewModel.withAssessments(model, retained.assessments, retained.report.result?.edges) : model;
        const displayed = selection.accept(model, roots, context);
        const firstResults = view.render(data, initial, submittedText, displayed);
        updateDecisionLink();
        updateFullAnalysisJump();
        if (!selection.confirmed) {
            settleRefinementStart(new Error(t('noComponents')));
            return;
        }
        actionStatus();
        review.reconcileProgress();
        settleRefinementStart();
        revealResults(firstResults);
    }

    function clearDisplay() {
        imports.cancel(true);
        selection.clear();
        view.clearDisplay();
    }

    function cancel(retain) {
        query.cancel();
        clearPreview(retain);
    }

    function clearPreview(retain) {
        clearDetail();
        if (emptyActions) emptyActions.hidden = true;
        if (!retain) clearDisplay();
        retry.hidden = true;
        status.textContent = '';
    }

    function refresh(force, immediate) {
        keepOptionInPlace(() => schedulePreview(force, immediate));
    }

    function schedulePreview(force, immediate) {
        if (suspended) return;
        syncWorkspace();
        const {text, basis, context, changed, canRetain} = selection.select();
        selectionChanged(basis, panel.open && page === 'analyze');
        if (changed) {
            review.invalidate();
            clearDetail();
        }
        if (!panel.open || page !== 'analyze') {
            cancel();
            return;
        }
        if (review.hasOwner && selection.confirmed && accountAllowed && !composing) {
            view.showConfirmed();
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
        const retain = canRetain(scope.architectureFragments);
        const updating = retain && !results.hidden;
        function showPending() {
            status.textContent = t(updating ? 'updating' : text ? 'loading' : 'empty');
            results.setAttribute('aria-busy', String(Boolean(text)));
        }
        if (composing) {
            cancel(retain);
            showPending();
            return;
        }
        query.schedule({text, scope, basis, context, force, immediate, onStart() {
            clearPreview(retain);
            showPending();
        }});
    }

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
        if (!accountAllowed || !(review.currentReview() || review.currentImport())) { updateDecisionLink(); return; }
        const decision = byId('viewDecision');
        if (!decision || decision.disabled) return;
        review.rememberPreviewMode('closed');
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
        if (!review.canOpenReview() || architectureLink.hidden) return;
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        const workspace = window.TaxonomyArchitectureWorkspace;
        workspace?.open?.('analysis', {source:scope}).catch(() => {
            if (review.isCurrentOwner()) refinement.textContent = t('openFailed');
        });
    });
    for (const id of ['providerSelect','interactiveMode','includeArchitectureView','analysisExecutionMode']) byId(id)?.addEventListener('change', () => refresh());
    if (action && byId('analyzeBtn') && typeof MutationObserver !== 'undefined')
        new MutationObserver(() => { actionStatus(); updateFullAnalysisJump(); })
            .observe(byId('analyzeBtn'), {attributes:true, attributeFilter:['disabled','hidden']});
    document.addEventListener('taxonomy:content-language-changed', () => refresh());
    document.addEventListener('taxonomy:analysis-recovery-updated', () => {
        const retained = review.recover();
        if (retained) view.restoreReview(retained);
        actionStatus();
        updateDecisionLink();
        if (architectureLink && !review.canOpenReview()) architectureLink.hidden = true;
    });
    for (const event of ['taxonomy:analysis-evidence-imported','taxonomy:analysis-invalidated','taxonomy:analysis-draft-reset',
        'taxonomy:analysis-manual-edit', 'taxonomy:analysis-draft-restored']) document.addEventListener(event, change => {
        review.reset(event, change?.detail?.requirement);
        clearDetail();
        refresh(true);
    });
    document.addEventListener('taxonomy:analysis-text-restored', () => {
        review.allowRestore(true);
        refresh(true, true);
    });
    input.addEventListener('compositionstart', () => { composing = true; refresh(); });
    input.addEventListener('compositionend', () => { composing = false; refresh(false, true); });
    input.addEventListener('input', event => {
        updateDecisionLink();
        if (!selection.matches(selection.basis)) review.allowRestore(false);
        if (event.isComposing) composing = true;
        refresh(false, !composing && window.TaxonomyPreviewQuery.committedBoundary(event,input.value));
    });
    live?.addEventListener('change', () => {
        panel.open = live.checked;
        review.rememberPreviewMode(panel.open ? view.mode : 'closed');
        refresh(false, true);
    });
    panel.addEventListener('toggle', () => {
        syncWorkspace();
        // The checkbox already handled this state; its delayed native notification must not flush later typing.
        if (live && live.checked === panel.open) return;
        if (live) live.checked = panel.open;
        review.rememberPreviewMode(panel.open ? view.mode : 'closed');
        refresh(false, true);
        if (panel.open) revealLiveWorkspace();
    });
    retry.addEventListener('click', () => refresh(true));
    document.addEventListener('taxonomy:page-activated', event => { page = event.detail.page; view.updateSavedLink(); review.restoreLiveReview(); refresh(); });
    for (const name of ['taxonomy:analysis-selection-changed',
        'taxonomy:analysis-source-ready', 'taxonomy:repository-context-changed', 'taxonomy:architecture-scope-changed']) {
        document.addEventListener(name, () => refresh());
    }
    let presentedEntity = currentEntity();
    document.addEventListener('taxonomy:entity-context-changed', () => {
        const next = currentEntity();
        if (next !== presentedEntity) review.allowRestore(false);
        if (next !== presentedEntity && review.hasEvidence) {
            // The local query uses text and catalogue scope. Only the review belongs to a requirement.
            const hadPreview = Boolean(selection.confirmed);
            review.invalidate();
            clearDetail();
            if (hadPreview && selection.reattach()) {
                view.renderProjection();
                actionStatus();
            }
        }
        presentedEntity = next;
        view.updateSavedLink();
        refresh();
    });
    window.addEventListener?.('pagehide', () => {
        // Releasing an active owner also cancels its server operation. Navigation
        // only suspends this page; a back-forward cache return can reuse the owner.
        suspended = true;
        cancelAutomatic();
        if (!review.hasOwner) cancel();
    });
    window.addEventListener?.('pageshow', event => {
        if (!event.persisted) return;
        suspended = false;
        review.restoreLiveReview();
        refresh();
    });

    document.addEventListener('taxonomy:roles-ready', () => {
        if (window.TaxonomyRoleSurface?.getContext?.()?.analysisExecutionAllowed !== true) {
            accountAllowed = false;
            review.invalidate(true);
            clearDetail();
        }
        review.restoreLiveReview();
        refresh(true);
    });
    document.addEventListener('DOMContentLoaded', () => {
        window.TaxonomyArchitectureLifecycle?.onStandChange?.(() => refresh());
        review.restoreLiveReview();
        refresh();
    });
    window.TaxonomyAnalysisPreview = Object.freeze({prepareAndRefine,presentRecoveredProgress:review.presentRecoveredProgress});
}());

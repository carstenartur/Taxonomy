/* Read-only progress for the exact persisted Portfolio worker claim. */
window.TaxonomyCopilotProgress = (function () {
    'use strict';

    const terminal = new Set(['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']);
    const labels = {
        en: {
            unavailable: 'Detailed progress is not available for this execution.',
            loading: 'Reading detailed progress…', last: 'Last observed progress',
            phase: 'Current step', node: 'Current node', sources: 'sources assessed',
            assessed: 'assessed', excluded: 'excluded', open: 'open', completed: 'completed',
            unresolved: 'unresolved', searches: 'Relationship searches',
            calls: 'assessment calls recorded', active: 'active', proposals: 'relationship proposals checked',
            duration: 'Observed elapsed time', waiting: 'Waiting for a model response',
            QUEUED: 'Waiting for analysis capacity', PREPARING: 'Preparing the retained input',
            LLM_PREPARING: 'Preparing a model request', LLM_REQUEST: 'Waiting for a model response',
            WAITING_PROVIDER_CAPACITY: 'Waiting for provider capacity', WAITING_RATE_LIMIT: 'Waiting for the provider rate limit',
            SCORING: 'Assessing catalogue nodes', LLM_FAILED: 'The last model request failed',
            RELATIONS: 'Assessing relationships', STOPPING: 'Stopping the analysis', FINISHED: 'Analysis ended',
            SOURCES: 'Assessing source contributions', NAVIGATE: 'Finding relationship targets',
            VERIFY: 'Checking relationships', PAUSED: 'Relationship assessment paused',
            relationsFinished: 'Relationship search ended',
            observing: 'Observing the analysis'
        },
        de: {
            unavailable: 'Detaillierter Fortschritt ist für diese Ausführung nicht verfügbar.',
            loading: 'Detaillierter Fortschritt wird gelesen…', last: 'Zuletzt beobachteter Fortschritt',
            phase: 'Aktueller Schritt', node: 'Aktueller Knoten', sources: 'Quellen bewertet',
            assessed: 'bewertet', excluded: 'ausgeschlossen', open: 'offen', completed: 'abgeschlossen',
            unresolved: 'ungeklärt', searches: 'Beziehungssuchen',
            calls: 'Bewertungsaufrufe erfasst', active: 'aktiv', proposals: 'Beziehungsvorschläge geprüft',
            duration: 'Beobachtete Laufzeit', waiting: 'Antwort des Modells wird erwartet',
            QUEUED: 'Warten auf Analysekapazität', PREPARING: 'Gespeicherte Eingabe vorbereiten',
            LLM_PREPARING: 'Modellanfrage vorbereiten', LLM_REQUEST: 'Antwort des Modells wird erwartet',
            WAITING_PROVIDER_CAPACITY: 'Warten auf Kapazität des Anbieters', WAITING_RATE_LIMIT: 'Warten auf das Aufruflimit des Anbieters',
            SCORING: 'Katalogknoten bewerten', LLM_FAILED: 'Letzte Modellanfrage fehlgeschlagen',
            RELATIONS: 'Beziehungen bewerten', STOPPING: 'Analyse wird beendet', FINISHED: 'Analyse beendet',
            SOURCES: 'Quellenbeiträge bewerten', NAVIGATE: 'Beziehungsziele suchen',
            VERIFY: 'Beziehungen prüfen', PAUSED: 'Beziehungsprüfung pausiert',
            relationsFinished: 'Beziehungssuche beendet',
            observing: 'Analyse beobachten'
        }
    };
    let current = null;

    function positive(value) { return Number.isSafeInteger(value) && value > 0; }
    function number(value) { return Number.isSafeInteger(value) && value >= 0 ? String(value) : '—'; }
    function text(value) { return typeof value === 'string' ? value.trim() : ''; }

    function claims(operation) {
        if (!positive(operation?.projectId) || !positive(operation?.requirementId)) return [];
        return (Array.isArray(operation.jobs) ? operation.jobs : []).flatMap(job =>
            (Array.isArray(job.items) ? job.items : []).filter(item =>
                job.projectId === operation.projectId && item.requirementId === operation.requirementId
                && text(job.id) && positive(item.id) && positive(item.requirementVersionId) && positive(item.attempt))
                .map(item => ({projectId: operation.projectId, requirementId: operation.requirementId,
                    requirementVersionId: item.requirementVersionId, portfolioJobId: job.id,
                    portfolioItemId: item.id, portfolioAttempt: item.attempt,
                    repositoryId: job.repositoryId, workspaceId: job.workspaceId, branch: job.branch,
                    running: job.status === 'RUNNING' && item.status === 'RUNNING'})));
    }

    function claimKey(claim) {
        return claim ? JSON.stringify([claim.projectId, claim.requirementId, claim.requirementVersionId,
            claim.portfolioJobId, claim.portfolioItemId, claim.portfolioAttempt,
            claim.repositoryId, claim.workspaceId, claim.branch]) : '';
    }

    function matches(snapshot, claim) {
        const provenance = snapshot?.provenance;
        return Boolean(provenance && text(snapshot.operationId)
            && ['projectId', 'requirementId', 'requirementVersionId', 'portfolioJobId', 'portfolioItemId', 'portfolioAttempt']
                .every(field => provenance[field] === claim[field]));
    }

    function line(state, value, strong) {
        const item = document.createElement(strong ? 'strong' : 'div');
        item.className = strong ? 'd-block text-break' : 'text-break';
        item.textContent = value;
        state.element.appendChild(item);
    }

    function duration(milliseconds) {
        const seconds = Math.floor(milliseconds / 1000);
        if (seconds < 60) return seconds + ' s';
        const minutes = Math.floor(seconds / 60);
        if (minutes < 60) return minutes + ' min ' + seconds % 60 + ' s';
        return Math.floor(minutes / 60) + ' h ' + minutes % 60 + ' min ' + seconds % 60 + ' s';
    }

    function render(state) {
        const t = labels[state.locale];
        state.element.replaceChildren();
        const snapshot = state.snapshot;
        if (!snapshot) {
            line(state, state.loading ? t.loading : t.unavailable);
            return;
        }
        const relation = snapshot.relationProgress;
        const relationStep = relation?.step && ['SCORING', 'RELATIONS', 'LLM_PREPARING', 'LLM_REQUEST'].includes(snapshot.phase);
        const phase = relationStep
            ? relation.step === 'FINISHED' ? 'relationsFinished' : relation.step : snapshot.phase;
        line(state, (state.terminal ? t.last : t.phase) + ': ' + (t[phase] || t.observing), true);
        if (text(snapshot.node) && snapshot.node !== 'RELATION_SEARCH') line(state, t.node + ': ' + snapshot.node);
        if (relation?.current) {
            const source = text(relation.current.sourceId), target = text(relation.current.targetRoot);
            if (source || target) line(state, source && target ? source + ' → ' + target : source || target);
        }
        const nodes = snapshot.nodeProgress;
        if (nodes) {
            line(state, number(nodes.assessed) + ' ' + t.assessed + ' · ' + number(nodes.excluded)
                + ' ' + t.excluded + ' · ' + number(nodes.open) + ' ' + t.open);
        }
        if (relation) {
            line(state, number(relation.assessedSources) + ' / ' + number(relation.totalSources) + ' ' + t.sources);
            line(state, t.searches + ': ' + number(relation.completedSearches) + ' ' + t.completed + ' · '
                + number(relation.unresolvedSearches) + ' ' + t.unresolved + ' · '
                + number(relation.pendingSearches) + ' ' + t.open);
            line(state, number(relation.verifiedRelations) + ' ' + t.proposals);
        }
        if (Array.isArray(snapshot.calls)) {
            // These are logical assessment calls, including retained diagnostics.
            // Provider transport usage is a separate measurement, never inferred here.
            const total = Number.isSafeInteger(snapshot.omittedCalls) && snapshot.omittedCalls >= 0
                ? snapshot.calls.length + snapshot.omittedCalls : null;
            const active = snapshot.calls.filter(call => call.status === 'STARTED').length;
            line(state, number(total) + ' ' + t.calls + ' · ' + active + ' ' + t.active);
            if (relation && snapshot.phase === 'LLM_REQUEST') line(state, t.waiting);
        }
        if (Number.isFinite(snapshot.elapsedMillis) && snapshot.elapsedMillis >= 0) {
            line(state, t.duration + ': ' + duration(snapshot.elapsedMillis));
        }
    }

    function halt(state) {
        state.timer?.cancel();
        state.controller?.abort();
        state.controller = null;
        state.loading = false;
        state.stopped = true;
    }

    function stop() {
        if (current) halt(current);
        current = null;
    }

    function sourceRequest(operation) {
        const url = '/api/analysis-runs?projectId=' + operation.projectId + '&requirementId=' + operation.requirementId;
        const target = new URL(url, window.location.href);
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.() || {};
        // This endpoint is outside scopeUrl's route families. Carry the same
        // canonical source explicitly, including the empty shared workspace.
        for (const field of ['repositoryId', 'workspaceId', 'workspaceScopeKey', 'branch']) {
            if (typeof scope[field] === 'string') target.searchParams.set(field, scope[field]);
        }
        return {url: target.pathname + target.search, options: target.searchParams.has('workspaceId')
            ? {pinnedWorkspaceId: target.searchParams.get('workspaceId')} : {}};
    }

    function visible(state) {
        return current === state && !state.stopped && state.element.isConnected !== false && state.contextCurrent();
    }

    async function observe(state) {
        if (!visible(state) || state.inflight) return;
        state.inflight = true;
        const controller = new AbortController();
        state.controller = controller;
        let failure;
        try {
            const rows = await state.client.requestJson(state.source.url,
                {method: 'GET', cache: 'no-store', headers: {Accept: 'application/json'}},
                Object.assign({}, state.source.options, {signal: controller.signal}));
            if (!visible(state)) return;
            const matching = (Array.isArray(rows) ? rows : []).map(row => row?.snapshot || row)
                .filter(row => matches(row, state.claim));
            // Missing legacy provenance and duplicate claims have no safe association.
            const next = matching.length === 1 ? matching[0] : null;
            if (!next || !Number.isSafeInteger(next.sequence) || next.sequence < 0) state.snapshot = null;
            else {
                const previous = state.sequences.get(next.operationId);
                if (previous === undefined || next.sequence >= previous) {
                    state.sequences.set(next.operationId, next.sequence);
                    state.snapshot = next;
                }
            }
            state.loading = false;
            render(state);
        } catch (error) {
            failure = error;
            if (current === state) {
                state.authorizationBlocked ||= error?.status === 401 || error?.status === 403;
                // A terminal update already retained and labelled its last
                // observation; its deliberate abort must not erase that evidence.
                if (state.stopped) return;
                if (!state.contextCurrent() || error?.code === 'ABORTED' || state.authorizationBlocked) halt(state);
                state.snapshot = null;
                state.loading = false;
                render(state);
            }
        } finally {
            state.inflight = false;
            if (state.controller === controller) state.controller = null;
            if (visible(state)) state.timer.schedule({error: failure});
        }
    }

    function update({operation, element, locale} = {}) {
        if (!element || !text(operation?.operationId)) { stop(); return; }
        const ended = terminal.has(operation.status);
        const available = claims(operation);
        const running = available.filter(claim => claim.running);
        const claim = !ended && running.length === 1 ? running[0]
            : ended && current?.operationId === operation.operationId
                ? available.find(item => claimKey(item) === claimKey(current.claim)) || null : null;
        const source = sourceRequest(operation);
        const key = JSON.stringify([operation.operationId, claimKey(claim), source.url]);
        if (current && current.key === key && current.element === element
                && (current.contextCurrent() || current.authorizationBlocked)) {
            current.locale = locale === 'de' ? 'de' : 'en';
            current.terminal = ended;
            if (ended) halt(current);
            render(current);
            return;
        }
        stop();
        const client = window.TaxonomyApiClient;
        const state = {key, operationId: operation.operationId, claim, source, element, client,
            locale: locale === 'de' ? 'de' : 'en', terminal: ended, snapshot: null,
            sequences: new Map(),
            loading: Boolean(claim && !ended && client), stopped: false, inflight: false,
            contextCurrent: client?.captureContext?.() || (() => false)};
        current = state;
        render(state);
        if (!claim || ended || !client?.createPollTimer || !client?.requestJson) return;
        state.timer = client.createPollTimer(3000, () => observe(state));
        observe(state);
    }

    window.addEventListener?.('pagehide', stop);
    for (const event of ['taxonomy:entity-context-changed', 'taxonomy:portfolio-project-selecting',
        'taxonomy:repository-context-changed', 'taxonomy-api-auth-failure']) {
        document.addEventListener?.(event, () => {
            if (current && (event === 'taxonomy-api-auth-failure' || !current.contextCurrent())) {
                if (event === 'taxonomy-api-auth-failure') current.authorizationBlocked = true;
                current.snapshot = null;
                halt(current);
                render(current);
            }
        });
    }
    return {update, stop};
}());

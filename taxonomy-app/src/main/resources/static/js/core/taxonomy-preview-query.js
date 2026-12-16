/* Cancellable catalogue, explanation and proposal requests. No UI or server-job ownership. */
(function () {
    'use strict';

    function committedBoundary(event, value) {
        if (event.inputType?.startsWith('delete')) return false;
        if (['insertLineBreak', 'insertParagraph', 'insertFromPaste', 'insertFromDrop'].includes(event.inputType)) return true;
        return typeof event.data === 'string' ? /[\s.!?。！？…؟۔]/u.test(event.data) : /[\s.!?。！？…؟۔]$/u.test(value);
    }

    function conflict(reason) { return Object.assign(new Error(reason), {status:409}); }

    function requireModel(query, requested, model) {
        const pin = new URLSearchParams(query);
        if (pin.has('commit') && pin.get('commit') !== model.expectedCommit
            || pin.has('revision') && pin.get('revision') !== String(model.expectedSemanticRevision)
            || requested.expectedCommit && requested.expectedCommit !== model.expectedCommit
            || requested.expectedSemanticRevision != null && requested.expectedSemanticRevision !== model.expectedSemanticRevision)
            throw conflict('Selected model unavailable');
    }

    // The disabled editor can provide a catalogue only for its own confirmed scope.
    async function verifyWorkspace(workspace, matches, readScope) {
        const ready = await workspace.ready();
        const retained = ready && await workspace.analysisScope();
        const visible = readScope();
        if (!retained?.repositoryId || retained.workspaceId == null || !retained.branch
            || ['repositoryId','workspaceId','branch'].some(key => retained[key] !== visible?.[key]) || !matches())
            throw conflict('Analysis selection unavailable');
    }

    // Keep catalogue identity independent of the currently displayed perspective and
    // of temporary overlays (review scores and generated explanations).
    function createSelection({readText, readContext}) {
        let basis, admitted, confirmed;
        const readBasis = () => JSON.stringify([readText().trim(), readContext()]);
        function matches(selected) {
            try { return selected === readBasis(); } catch (_) { return false; }
        }

        function select() {
            const text = readText().trim(), previous = basis;
            let context;
            try {
                context = readContext();
                basis = JSON.stringify([text, context]);
            } catch (_) { basis = null; }
            const changed = previous !== basis;
            const canRetain = fragments => Boolean(text && context && context === admitted?.context && !(fragments && changed));
            return {text, basis, context, changed, canRetain};
        }

        function accept(model, roots, context) {
            const displayed = model.nodes.filter(node => node.score != null || node.architectureCandidate === true);
            confirmed = displayed.length ? model : null;
            admitted = {context, roots, model:confirmed, basis};
            return displayed;
        }

        function reattach() {
            if (!admitted?.model || !matches(admitted.basis) || admitted.basis !== basis) return false;
            confirmed = admitted.model;
            return true;
        }

        return Object.freeze({
            readBasis, matches, select, accept, reattach,
            withdraw() { confirmed = null; },
            clear() { admitted = confirmed = null; },
            get basis() { return basis; },
            get confirmed() { return confirmed; },
            get roots() { return admitted?.roots || []; }
        });
    }

    function create({source, authorize, api, isCurrent, onPermission, onChange, onResult, onFailure,
                     debounce = 300, interval = 150}) {
        let timer, pending, controller, requestKey;
        let generation = 0, lastStarted = -Infinity;
        const selection = () => JSON.stringify([source.scope(), source.search(), source.model()]);

        function cancel() {
            generation++;
            clearTimeout(timer);
            timer = pending = requestKey = null;
            controller?.abort();
            controller = null;
        }

        function queue(delay) {
            clearTimeout(timer);
            timer = setTimeout(pending, Math.max(delay, lastStarted + interval - Date.now()));
        }

        // Readiness can resolve long after the debounce, so space the actual starts too.
        function waitToStart(signal, delay) {
            return new Promise(resolve => {
                const waiting = setTimeout(finish, delay);
                signal.addEventListener('abort', finish, {once:true});
                function finish() {
                    clearTimeout(waiting);
                    signal.removeEventListener('abort', finish);
                    resolve();
                }
            });
        }

        function schedule({text, scope, basis, context, force, immediate, onStart}) {
            const query = source.search(), requested = source.model() || {};
            const key = JSON.stringify([basis, selection()]);
            if (key === requestKey && !force) {
                if (immediate && pending) queue(0);
                return;
            }
            cancel();
            requestKey = key;
            const ticket = generation;
            const active = () => ticket === generation;
            onStart();
            if (!active()) return;
            pending = async () => {
                if (!active()) return;
                timer = pending = null;
                const lifetime = new AbortController();
                controller = lifetime;
                try {
                    const allowed = await authorize();
                    if (!active()) return;
                    onPermission(allowed);
                    if (!allowed) return;
                    if (!isCurrent(basis)) return onChange();

                    const lifecycle = source.lifecycle(), workspace = source.workspace();
                    if (!lifecycle?.ready || !workspace?.ready || !source.hasScope())
                        throw conflict('Catalogue selection is initializing');
                    const overview = await lifecycle.ready();
                    if (!active()) return;
                    const selected = selection();
                    const matches = () => selected === selection();
                    const model = source.model() || {};
                    requireModel(query, requested, model);
                    if (!isCurrent(basis)) return onChange();
                    if (!overview && !model.expectedCommit && model.expectedSemanticRevision == null) {
                        await verifyWorkspace(workspace, matches, source.scope);
                        if (!active()) return;
                    }
                    const payload = Object.assign({taxonomyRoots:scope.taxonomyRoots}, model);
                    if (scope.architectureFragments) payload.architectureFragments = true;
                    if (scope.publicAdministrationRevision) payload.publicAdministrationRevision = scope.publicAdministrationRevision;
                    if (!text) {
                        await api().preparePreview(payload, lifetime.signal);
                        return;
                    }
                    const wait = lastStarted + interval - Date.now();
                    if (wait > 0) await waitToStart(lifetime.signal, wait);
                    if (!active()) return;
                    if (!matches() || !isCurrent(basis)) return onChange();
                    payload.businessText = text;
                    lastStarted = Date.now();
                    const data = await api().preview(payload, lifetime.signal);
                    if (!active()) return;
                    if (!matches() || !isCurrent(basis)) return onChange();
                    if (model.expectedCommit && model.expectedCommit !== data.commit
                        || model.expectedSemanticRevision != null && model.expectedSemanticRevision !== data.semanticRevision)
                        throw conflict('Preview source changed');
                    onResult(data, scope.taxonomyRoots, text, ticket, context);
                } catch (failure) {
                    if (active() && text) onFailure(failure);
                } finally {
                    if (active()) controller = null;
                }
            };
            queue(text && !immediate ? debounce : 0);
        }

        return Object.freeze({schedule, cancel, loading:() => Boolean(pending || controller)});
    }

    function createExplanations({isCurrent, api, options, onResult}) {
        const requests = new Map();

        function cancel() {
            for (const request of requests.values()) request.abort();
            requests.clear();
        }

        async function request(source, code, present) {
            if (!source || !isCurrent(source) || requests.has(code)
                || !source.nodes.some(node => node.code === code && node.architectureCandidate)) return;
            const {provider, language, text, roots, fragments} = options();
            if (['MANUAL','LOCAL_ONNX'].includes(provider) || !api()?.justifyPreview) return present('reason.unavailable');

            const lifetime = new AbortController();
            requests.set(code, lifetime);
            const current = () => requests.get(code) === lifetime && !lifetime.signal.aborted && isCurrent(source);
            present('reason.generating');
            try {
                const result = await api().justifyPreview({
                    preview:{businessText:text, taxonomyRoots:roots, expectedCommit:source.commit,
                        expectedSemanticRevision:source.semanticRevision, architectureFragments:fragments},
                    nodeCode:code, expectedCatalogueRevision:source.catalogueRevision, provider:provider || null,
                    analysisLanguage:language
                }, lifetime.signal);
                if (!current()) return;
                if (result?.nodeCode !== code || typeof result.justification !== 'string' || !result.justification.trim())
                    throw new Error('Empty preview explanation');
                onResult(code, result.justification);
                present(null);
            } catch (failure) {
                if (current()) present(failure.status === 409 ? 'reason.changed' : 'reason.failed');
            } finally {
                if (requests.get(code) === lifetime) requests.delete(code);
            }
        }

        return Object.freeze({request, cancel});
    }

    // Perspective changes rebind the feedback without submitting a proposal twice.
    function createImports({submit, isCurrent}) {
        const states = new Map();

        function retain(keys) {
            for (const [key, state] of states) {
                if (keys.has(key)) continue;
                if (state.phase === 'idle') states.delete(key);
                else state.present = null;
            }
        }

        function bind(key, source, hypothesis, present) {
            const state = states.get(key) || {phase:'idle'};
            states.set(key, state);
            const current = () => states.get(key) === state && source && isCurrent(source);
            const disabled = () => !current() || state.phase === 'pending' || state.phase === 'done';
            state.present = () => present(state.phase, disabled());
            state.present();
            return async () => {
                if (disabled()) return;
                state.phase = 'pending';
                state.request = new AbortController();
                state.present?.();
                try {
                    const response = await submit({preparationId:hypothesis.preparationId,
                        hypothesisId:hypothesis.id,catalogueRevision:hypothesis.catalogueRevision}, {signal:state.request.signal});
                    if (!response.ok) throw new Error('HTTP ' + response.status);
                    if (current()) state.phase = 'done';
                } catch (_) {
                    if (current()) state.phase = 'failed';
                } finally {
                    state.request = null;
                    if (current()) state.present?.();
                }
            };
        }

        function cancel(clear = false) {
            for (const [key, state] of states) {
                if (state.phase === 'pending') {
                    states.delete(key);
                    state.request?.abort();
                }
            }
            if (clear) states.clear();
        }

        return Object.freeze({bind, retain, cancel});
    }

    window.TaxonomyPreviewQuery = Object.freeze({create, createSelection, createExplanations, createImports, committedBoundary});
}());

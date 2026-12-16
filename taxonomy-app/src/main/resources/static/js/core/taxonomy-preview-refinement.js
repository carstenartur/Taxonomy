/* Coalesce explicit starts while the catalogue loads and gate optional automatic starts. */
(function () {
    'use strict';

    function create({source, review, validate, open, clear, begin, message, autoEnabled, checkProvider,
                     onUnavailable, delay = 1500, timeout = 30000}) {
        let automatic, pending;

        function cancelAutomatic() {
            if (!automatic) return;
            clearTimeout(automatic.timer);
            automatic = null;
        }

        function scheduleAutomatic(provider) {
            if (automatic || review.attempted() || !autoEnabled() || !provider || ['LOCAL_ONNX','MANUAL'].includes(provider)) return;
            const candidate = source.confirmed, selected = source.basis, attempt = {};
            automatic = attempt;
            const current = () => automatic === attempt && autoEnabled() && source.active && source.open
                && candidate === source.confirmed && selected === source.basis && source.matches(selected) && !review.hasOwner;
            attempt.timer = setTimeout(async () => {
                try {
                    if (!current()) return;
                    review.markAttempt();
                    let configured = false;
                    try {
                        const response = await checkProvider(provider);
                        if (response.ok) {
                            const state = await response.json();
                            configured = state.availableProviders?.includes(provider)
                                && (provider !== 'CUSTOM_OPENAI' || state.available && state.connectionStatus === 'REACHABLE');
                        }
                    } catch (_) {
                        // Preserve the explicit action when the automatic preflight fails.
                    }
                    if (!current()) return;
                    if (configured) begin();
                    else onUnavailable();
                } finally {
                    if (automatic === attempt) cancelAutomatic();
                }
            }, delay);
        }

        function start(options) {
            if (!begin(options)) throw new Error(message('declined'));
            return {started:true};
        }

        function settle(failure) {
            if (!pending) return;
            const request = pending;
            pending = null;
            clearTimeout(request.timer);
            if (failure) request.reject(failure);
            else if (!source.matches(request.basis)) request.reject(new Error(message('reason.changed')));
            else {
                try { request.resolve(start(request.options)); }
                catch (rejected) { request.reject(rejected); }
            }
        }

        function selectionChanged(nextBasis, visible) {
            if (pending && (pending.basis !== nextBasis || !visible)) settle(new Error(message('reason.changed')));
        }

        function prepareAndRefine(options = {}) {
            if (pending) return pending.promise;
            const forceNew = options.forceNew === true, manual = options.manual !== false;
            const request = {forceNew, manual};
            try {
                validate();
                if (review.isCurrentOwner()) {
                    if (!review.accepted()) throw new Error(message('running'));
                    if (!forceNew && !review.canContinue(manual, forceNew)) throw new Error(message('review'));
                    clear();
                }
                // A forced replacement or continuation requires a fresh catalogue cohort.
                if (!forceNew && source.active && source.open && !source.composing && source.confirmed && source.matches(source.basis))
                    return Promise.resolve(start(request));
                // Register first so even a synchronous rejection while opening settles this request.
                const basis = source.readBasis();
                let resolve, reject;
                const promise = new Promise((accept, decline) => { resolve = accept; reject = decline; });
                pending = {promise, resolve, reject, basis, options:request,
                    timer:setTimeout(() => settle(new Error(message('unavailableRun'))), timeout)};
                try { open(); } catch (failure) { settle(failure); }
                return promise;
            } catch (failure) { return Promise.reject(failure); }
        }

        return Object.freeze({prepareAndRefine, settle, selectionChanged, scheduleAutomatic, cancelAutomatic});
    }

    window.TaxonomyPreviewRefinement = Object.freeze({create});
}());

/* One operation's polling, event stream, explicit reads and cancellation. No DOM or application state. */
(function () {
    'use strict';
    function isTerminal(status) {
        return ['COMPLETED', 'PARTIAL', 'ERROR', 'CANCELLED'].includes(status);
    }

    function cannotReadAgain(status, seen) {
        return [400, 401, 403, 410].includes(status) || (status === 404 && seen);
    }

    const defaults = Object.freeze({
        intervalMillis: 1000, timeoutMillis: 5000, cleanupMillis: 30000, now: () => Date.now()
    });

    // A replacement panel can dispose its transport while the cancellation is awaiting
    // registration. This controller only retains the pinned run and its own write state.
    function createCancellation(options, run, current, stop) {
        const {id, lifecycle, now, timeoutMillis, intervalMillis, cleanupMillis} = options;
        let state = 'IDLE', cleanupStarted = false, reportCleanup, cleanupState;
        function cleanupOutcome(status) {
            cleanupState = status;
            if (reportCleanup) reportCleanup(status);
        }
        function retryPending(status) {
            if (state !== 'PENDING' || (status !== 'RUNNING' && status !== 'QUEUED')) return;
            state = 'IDLE';
            return cancel();
        }

        async function cancel() {
            if (options.observer || run.stopped || run.terminalStatus || (state !== 'IDLE' && state !== 'UNCERTAIN')) {
                return false;
            }
            state = 'SENDING';
            try {
                await options.api.cancelRun(id, { workspaceId: run.workspaceId });
                state = 'ACCEPTED';
                if (cleanupStarted) cleanupOutcome('REQUEST_ACCEPTED');
                if (current() && options.onCancelling) options.onCancelling();
            } catch (error) {
                if (error.status === 410) {
                    state = 'UNCERTAIN';
                    if (cleanupStarted) cleanupOutcome('UNCONFIRMED');
                    if (current()) options.onUnavailable('ANALYSIS_EXPIRED', true);
                    stop();
                } else if (error.status === 404 && !run.seen) {
                    // Only a later observed registration permits retrying a rejected write.
                    state = 'PENDING';
                    if (current() && options.onCancelling) options.onCancelling();
                } else {
                    // A lost write response is ambiguous. Only an explicit user click may retry.
                    state = 'UNCERTAIN';
                    if (cleanupStarted) cleanupOutcome('UNCONFIRMED');
                    if (current()) options.onUnavailable('CANCELLATION_UNCONFIRMED', false, error.message);
                }
            }
        }

        async function cancelRegistered() {
            state = 'SENDING';
            const controller = new AbortController();
            const deadline = options.setTimeout(() => controller.abort(), timeoutMillis);
            try {
                await options.api.cancelRun(id, { workspaceId: run.workspaceId, signal: controller.signal });
                state = 'ACCEPTED';
                cleanupOutcome('REQUEST_ACCEPTED');
            } catch (_) {
                state = 'UNCERTAIN';
                cleanupOutcome('UNCONFIRMED');
            } finally {
                options.clearTimeout(deadline);
            }
        }

        // UI invalidation must not erase a pending cancellation. A separate, bounded
        // observer retains the original identity without touching old or new UI state.
        function cancelAndStop(report) {
            // A reattached page only owns its subscription. Closing or replacing it
            // cannot revoke another browser's server operation.
            if (options.observer) { stop(); return false; }
            if (typeof report === 'function') {
                reportCleanup = report;
                if (cleanupState) report(cleanupState);
                else if (run.terminalStatus) report(run.terminalStatus);
                else if (run.stopped) report('UNCONFIRMED');
            }
            // Polling may have ended while an explicit final read still belongs to
            // this panel. Retire that request without writing to a finished job.
            if (run.stopped || run.terminalStatus) { stop(); return false; }
            if (cleanupStarted) return false;
            cleanupStarted = true;
            cleanupOutcome(state === 'UNCERTAIN' ? 'UNCONFIRMED' : state === 'ACCEPTED' ? 'REQUEST_ACCEPTED' : 'DETACHED');
            stop();
            if (run.clusterScope) {
                // Durable registration is already known. Departure needs one pinned
                // cancel write, never a second status-polling lifecycle.
                if (state === 'IDLE' || state === 'PENDING') cancelRegistered();
            } else {
                awaitRegistration();
            }
            return true;
        }

        function awaitRegistration() {
            var done = false, cleanupTimer = null, cleanupRequest = null, readTimeout = null;
            var paused = false, writing = false;
            var cleanupSeen = run.seen;
            var expiresAt = now() + cleanupMillis;
            var deadline = options.setTimeout(function () { endCleanup('UNCONFIRMED'); }, cleanupMillis);
            // This detached observer outlives the displayed monitor, but not its
            // document. WebKit rejects reads started between beforeunload and
            // pagehide. Only an actual bfcache return can resume these reads;
            // a delayed pagehide cannot prove that navigation was cancelled.
            // Otherwise the original deadline reports the cancellation unconfirmed.
            function pauseCleanup() {
                paused = true;
                if (cleanupTimer !== null) options.clearTimeout(cleanupTimer);
                cleanupTimer = null;
                if (cleanupRequest && !writing) cleanupRequest.abort();
            }
            function leavePage(event) {
                pauseCleanup();
                if (!event.persisted) endCleanup('UNCONFIRMED');
            }
            function returnToPage(event) {
                if (!event.persisted || done) return;
                if (now() >= expiresAt) { endCleanup('UNCONFIRMED'); return; }
                paused = false;
                if (!cleanupRequest && cleanupTimer === null) cleanupTimer = options.setTimeout(cleanupPoll, 0);
            }
            lifecycle?.addEventListener?.('beforeunload', pauseCleanup);
            lifecycle?.addEventListener?.('pagehide', leavePage);
            lifecycle?.addEventListener?.('pageshow', returnToPage);
            function endCleanup(status) {
                if (done) return;
                done = true;
                if (status) cleanupOutcome(status);
                lifecycle?.removeEventListener?.('beforeunload', pauseCleanup);
                lifecycle?.removeEventListener?.('pagehide', leavePage);
                lifecycle?.removeEventListener?.('pageshow', returnToPage);
                options.clearTimeout(deadline);
                if (cleanupTimer !== null) options.clearTimeout(cleanupTimer);
                if (readTimeout !== null) options.clearTimeout(readTimeout);
                // A keepalive cancellation may already have reached the server;
                // departure must not revoke delivery or trigger another write.
                if (cleanupRequest && !writing) cleanupRequest.abort();
                cleanupTimer = readTimeout = cleanupRequest = null;
            }
            async function cleanupPoll() {
                cleanupTimer = null;
                if (done || paused) return;
                if (state === 'ACCEPTED' || state === 'UNCERTAIN') { endCleanup(); return; }
                if (state === 'SENDING') {
                    cleanupTimer = options.setTimeout(cleanupPoll, intervalMillis);
                    return;
                }
                writing = false;
                cleanupRequest = new AbortController();
                readTimeout = options.setTimeout(function () {
                    if (cleanupRequest) cleanupRequest.abort();
                }, timeoutMillis);
                try {
                    var response = await options.api.getRunStatus(id, {
                        workspaceId: run.workspaceId, waitForRegistration: !cleanupSeen,
                        signal: cleanupRequest.signal
                    });
                    if (done || paused) return;
                    if (response.status === 202 && !cleanupSeen) return;
                    var data = await response.json();
                    if (done || paused || data.operationId !== id) return;
                    cleanupSeen = true;
                    if (isTerminal(data.status) || data.status === 'CANCELLING') {
                        endCleanup(data.status); return;
                    }
                    if (data.status !== 'RUNNING' && data.status !== 'QUEUED') return;
                    writing = true;
                    await options.api.cancelRun(id, {
                        workspaceId: run.workspaceId, signal: cleanupRequest.signal
                    });
                    state = 'ACCEPTED';
                    endCleanup('REQUEST_ACCEPTED');
                } catch (error) {
                    // Never retry a write whose delivery is ambiguous. The bounded server
                    // operation deadline remains the final safeguard when transport is lost.
                    if (writing || cannotReadAgain(error.status, cleanupSeen)) endCleanup('UNCONFIRMED');
                } finally {
                    if (readTimeout !== null) options.clearTimeout(readTimeout);
                    readTimeout = null;
                    cleanupRequest = null;
                    writing = false;
                    if (!done && !paused) cleanupTimer = options.setTimeout(cleanupPoll, intervalMillis);
                }
            }
            cleanupTimer = options.setTimeout(cleanupPoll, 0);
        }
        return {cancel, cancelAndStop, retryPending};
    }

    // context() returns the live source. Keep a value snapshot even if a caller reuses its object.
    function createMonitor(settings) {
        const options = {...defaults, ...settings};
        const {id, timeoutMillis, intervalMillis} = options;
        const initial = {...options.context()};
        const run = {workspaceId: initial.workspaceId, stopped: false, seen: false, terminalStatus: null, clusterScope: null};
        const {cancel, cancelAndStop, retryPending} = createCancellation(options, run, current, stop);
        const finalRequests = new Set();
        let timer = null, request = null, sequence = 0, stream = null, finalRead = null, resultRead = null;

        function sameContext() {
            var now = options.context();
            return now.workspaceId === run.workspaceId
                && now.generation === initial.generation && !now.invalidating;
        }
        function current() { return !run.stopped && sameContext(); }
        function stop() {
            run.stopped = true;
            if (timer !== null) options.clearTimeout(timer);
            timer = null;
            if (request) request.abort();
            for (const controller of finalRequests) controller.abort();
            if (stream) stream.close();
            stream = null;
            request = null;
        }

        function matchesAuthority(scope) {
            if (!scope || typeof scope.repositoryId !== 'string' || !scope.repositoryId
                    || !Object.prototype.hasOwnProperty.call(scope, 'branch')
                    || !Object.prototype.hasOwnProperty.call(scope, 'sourceCommit')
                    || (scope.workspaceId || '') !== (run.workspaceId || '')) return false;
            return ['workspaceId', 'repositoryId', 'branch', 'sourceCommit'].every(function (key) {
                if (run.clusterScope) return scope[key] === run.clusterScope[key];
                return initial[key] === undefined || key === 'workspaceId' || scope[key] === initial[key];
            });
        }

        // Diagnostics and the final result are both explicit reads that may outlive polling.
        // Another operation can still retire the panel, aborting both reads together.
        async function readFinal(load, accept) {
            const controller = new AbortController();
            finalRequests.add(controller);
            const deadline = options.setTimeout(() => controller.abort(), timeoutMillis);
            try {
                const response = await load({workspaceId: run.workspaceId, signal: controller.signal});
                const data = await response.json();
                if (!sameContext() || controller.signal.aborted) return null;
                return accept(data);
            } finally {
                options.clearTimeout(deadline);
                finalRequests.delete(controller);
            }
        }

        function recoverResult() {
            if (resultRead) return resultRead;
            if (!run.clusterScope || !run.terminalStatus || !sameContext()) return Promise.resolve(null);
            resultRead = readFinal(params => options.api.getRunResult(id, params), result => {
                if (options.onResult) options.onResult(result);
                return result;
            }).catch(function (error) {
                // Retrying this explicit read is safe; it never starts another run.
                resultRead = null;
                throw error;
            });
            return resultRead;
        }

        async function acceptSnapshot(data, eventId, fromStream) {
            if (!current()) { if (!run.stopped) cancelAndStop(); return false; }
            if (!data || data.operationId !== id || !Number.isSafeInteger(data.sequence)
                    || data.sequence < sequence || (fromStream && data.sequence === sequence)) return false;
            if (fromStream && (data.transport !== 'artemis'
                    || !/^[0-9]+$/.test(eventId) || Number(eventId) !== data.sequence)) return false;
            if (data.transport === 'artemis') {
                if (!matchesAuthority(data.scope)) return false;
                if (!run.clusterScope) run.clusterScope = Object.assign({}, data.scope);
            } else if (run.clusterScope) return false;
            var changed = data.sequence > sequence;
            sequence = data.sequence;
            run.seen = true;
            run.terminalStatus = isTerminal(data.status) ? data.status : null;
            options.onSnapshot(data, changed);
            if (!current()) return true;
            if (run.terminalStatus) {
                stop();
                if (run.clusterScope && options.onResult) {
                    try { await recoverResult(); }
                    catch (error) { if (sameContext()) options.onUnavailable('RESULT_UNAVAILABLE'); }
                }
            } else {
                if (run.clusterScope && !stream) openStream();
                await retryPending(data.status);
            }
            return true;
        }

        function openStream() {
            if (timer !== null) options.clearTimeout(timer);
            timer = null;
            stream = options.api.openRunEvents(id, { workspaceId: run.workspaceId, afterSequence: sequence });
            function receive(event) {
                if (!current()) { if (!run.stopped) cancelAndStop(); return; }
                var data;
                try { data = JSON.parse(event.data); }
                catch (_) { return; }
                acceptSnapshot(data, event.lastEventId, true).catch(function () {
                    if (current()) options.onUnavailable('CONNECTION_LOST');
                });
            }
            stream.addEventListener('snapshot', receive);
            stream.addEventListener('progress', receive);
            stream.addEventListener('error', function () {
                if (!current()) { if (!run.stopped) cancelAndStop(); return; }
                // The native EventSource reconnects with Last-Event-ID. A closed
                // connection remains explicit; neither state resumes DB polling.
                options.onUnavailable('CONNECTION_LOST', stream.readyState === 2);
                if (stream.readyState === 2) stop();
            });
        }
        async function poll() {
            if (!current()) { if (!run.stopped) cancelAndStop(); return; }
            request = new AbortController();
            var timeout = options.setTimeout(function () { if (request) request.abort(); }, timeoutMillis);
            try {
                var response = await options.api.getRunStatus(id, {
                    workspaceId: run.workspaceId, waitForRegistration: !run.seen, signal: request.signal
                });
                if (response.status === 202 && !run.seen) {
                    if (current()) options.onUnavailable('WAITING_FOR_RUN');
                    return;
                }
                var data = await response.json();
                if (!current()) return;
                await acceptSnapshot(data, null, false);
            } catch (error) {
                if (current()) {
                    var reason = error.status === 410 ? 'ANALYSIS_EXPIRED' : error.status === 404 && !run.seen ? 'WAITING_FOR_RUN'
                        : error.name === 'AbortError' || error.code === 'ABORTED' || error.code === 'TIMEOUT'
                            ? 'CONNECTION_TIMEOUT' : error.message;
                    var terminal = cannotReadAgain(error.status, run.seen);
                    options.onUnavailable(reason, terminal);
                    if (terminal) stop();
                }
            } finally {
                options.clearTimeout(timeout);
                request = null;
                if (current() && !run.clusterScope) timer = options.setTimeout(poll, intervalMillis);
            }
        }
        // The authoritative HTTP result stops score polling immediately. Retrieve the
        // final diagnostic metadata once, without feeding bounded preview scores back
        // into the already complete analysis envelope or restarting observation/work.
        function finalSnapshot() {
            if (finalRead) return finalRead;
            stop();
            if (run.terminalStatus || !sameContext()) return Promise.resolve(null);
            finalRead = readFinal(params => options.api.getRunStatus(id, params), data => {
                if (data.operationId !== id || !Number.isSafeInteger(data.sequence)
                        || (run.clusterScope && !matchesAuthority(data.scope))
                        || data.sequence < sequence
                        || !isTerminal(data.status)) {
                    throw new Error('FINAL_STATUS_UNAVAILABLE');
                }
                run.terminalStatus = data.status;
                return data;
            });
            return finalRead;
        }
        async function detail(callId) {
            if (!sameContext()) throw new Error('STALE_ANALYSIS');
            var response = await options.api.getRunCallDetail(id, callId, { workspaceId: run.workspaceId });
            var data = await response.json();
            if (!sameContext()) throw new Error('STALE_ANALYSIS');
            return data;
        }
        timer = options.setTimeout(poll, 0);
        return { stop: stop, cancel: cancel, cancelAndStop: cancelAndStop, detail: detail,
            isCurrent: current, finalSnapshot: finalSnapshot, recoverResult: recoverResult, isInScope: sameContext };
    }

    window.TaxonomyProgressMonitor = Object.freeze({create: createMonitor, isTerminal});
}());

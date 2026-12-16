/* Read a server-owned continuation, coalescing concurrent reads and subscribing to its progress. */
(function () {
    'use strict';
    function connectionFailure(error, status) {
        return ['NETWORK_ERROR', 'TIMEOUT'].includes(error.code)
            || !status && /failed to fetch|network request failed|networkerror|load failed/i.test(error.message || '');
    }

    function create({state: S, text, read, accept, inScope, statusKnown, isBusy, draft, progress,
            feedback: {ui, update, open}, errorStatus}) {
        let reading = null, subscription = null, poll = null;
        function clearTimer() {
            clearTimeout(poll);
            poll = null;
        }
        function isReading(context) {
            return Boolean(reading && (!context || reading.context === context));
        }
        function refresh(options) {
            options = options || {};
            var c = S.recoveryContext;
            if (!inScope(c)) return Promise.resolve(false);
            if (reading?.context === c) {
                // A read sent before a rejected/lost write cannot confirm its outcome.
                return options.afterDecision ? reading.promise.then(function () {
                    return inScope(c) ? refresh(Object.assign({}, options, { afterDecision: false })) : false;
                }) : reading.promise;
            }
            var observation = { context: c, version: S.analysisRecovery?.version, installedVersion: null };
            var acceptedEvidence = options.acceptSavedResult ? draft.evidence() : null;
            var wasOpen = Boolean(ui.isOpen?.()), recovering = Boolean(c.syncState || c.observationError);
            var reopen = wasOpen || Boolean(options.afterDecision && !options.deferDialog);
            reading = observation;
            if (recovering || options.afterDecision || wasOpen && !options.background) {
                draft.observe(function () { c.syncState = 'CHECKING'; }); update();
                if (wasOpen) open();
            }
            observation.promise = Promise.resolve().then(async function () {
                try {
                    var snapshot = options.snapshot || await read(c);
                    if (!inScope(c)) return false;
                    if (snapshot.recovery?.id !== c.id || !Number.isSafeInteger(snapshot.recovery?.version)
                            || snapshot.request?.businessText !== c.request.businessText) throw new Error(text(
                        'Keine bestätigte Statusantwort für diese Analyse.', 'No confirmed status response for this analysis.'));
                    if (snapshot.recovery.version < (S.analysisRecovery?.version || 0)) {
                        // A completed write may have overtaken this older observation.
                        if ((S.analysisRecovery?.version || 0) > observation.version) return false;
                        throw new Error(text('Die Statusantwort ist veraltet. Lade den aktuellen Stand erneut.',
                            'The status response is outdated. Load the current state again.'));
                    }
                    var previousState = S.analysisRecovery?.state, previousVersion = S.analysisRecovery?.version;
                    observation.installedVersion = snapshot.recovery.version;
                    var applySnapshot = function () {
                        c.confirmed = true; c.syncState = null;
                        if (recovering && !c.recoveryEvent) c.recoveryEvent = 'RECONNECTED';
                        S.analysisRecovery = snapshot.recovery;
                        if (snapshot.clusterOperationId) { c.distributed = true; c.operationId = snapshot.clusterOperationId; }
                        c.observationError = null; c.observationStatus = null; c.observationKind = null;
                        // A running new attempt can still carry an older paused result.
                        if (!isBusy() && snapshot.recovery.state !== 'RUNNING') {
                            accept(c, snapshot.result, options.acceptSavedResult && acceptedEvidence === draft.evidence());
                            if (c.evidenceConflict) reopen = true;
                        }
                        c.request = snapshot.request;
                        if (snapshot.request.relationSourceContinuationId) c.noFollowups = true;
                    };
                    // Reading a durable operation in a second tab must not turn that
                    // observer into a competing draft writer. Explicit result adoption
                    // and existing local edits still require normal optimistic saving.
                    const readOnlyObservation = !options.acceptSavedResult && !options.afterDecision && draft.isClean();
                    if (options.acceptSavedResult) applySnapshot();
                    else draft.observe(applySnapshot);
                    if (!isBusy() && !progress.owned(c)) observeProgress(c, snapshot);
                    if (options.background && !c.evidenceConflict && previousState === snapshot.recovery.state && previousVersion === snapshot.recovery.version && !recovering)
                        reopen = false; // Progress heartbeats do not rebuild an open dialog.
                    if (!isBusy() && snapshot.recovery.state !== 'RUNNING') {
                        // A newly hydrated reference stays dirty until an explicit
                        // save (including source focus); ordinary observation stays read-only.
                        if (readOnlyObservation) draft.remember();
                        else await draft.save();
                        if (snapshot.recovery.state === 'PAUSED' && !ui.isDismissed?.()) reopen = true;
                    }
                    return true;
                } catch (error) {
                    if (!inScope(c) || (S.analysisRecovery?.version || 0) > (observation.installedVersion ?? observation.version)) return false;
                    draft.observe(function () {
                        c.syncState = 'UNAVAILABLE'; c.observationError = error.message;
                        c.observationStatus = errorStatus(error); c.observationKind = connectionFailure(error, c.observationStatus) ? 'CONNECTION' : 'STATUS';
                    });
                    return false;
                } finally {
                    if (reading === observation) reading = null;
                    if (inScope(c)) {
                        update();
                        if (reopen && !isBusy()) open();
                        if (S.analysisRecovery?.state === 'RUNNING' && statusKnown()) scheduleRead();
                    }
                }
            });
            return observation.promise;
        }
        function stopObservation() {
            subscription?.monitor.stop();
            subscription = null;
        }
        function observeProgress(context, snapshot) {
            const id = snapshot.progressOperationId || snapshot.clusterOperationId;
            if (snapshot.recovery.state !== 'RUNNING') {
                if (subscription?.context === context) {
                    subscription.monitor.finish(snapshot.result?.status || snapshot.recovery.state, false,
                        snapshot.result?.analysisDurationMillis, snapshot.result);
                    subscription = null;
                }
                return;
            }
            if (!id || subscription?.id === id && subscription.context === context) return;
            stopObservation();
            const active = () => inScope(context) && !isBusy() && S.analysisRecovery?.state === 'RUNNING';
            const monitor = progress.observe(id, {
                current:active, cancel:() => { if (active()) progress.cancel(); },
                terminal:() => { if (active()) refresh({background:true}); },
                scores: snapshot => {
                    if (active()) progress.project(context, snapshot);
                }
            });
            if (monitor) subscription = {id, context, monitor};
        }
        function scheduleRead() {
            var context = S.recoveryContext;
            // A distributed stream belongs to the originating page. A new browser has
            // no such stream and follows the same confirmed journal as a local run.
            if (context?.confirmed !== true || isBusy() && context.distributed || !statusKnown()) return;
            clearTimeout(poll);
            const observing = subscription?.context === context && subscription.monitor.isCurrent();
            poll = setTimeout(function () { poll = null; refresh({ background: true }); }, observing ? 8000 : 1200);
        }

        return Object.freeze({refresh, stopObservation, observeProgress, scheduleRead, clearTimer, isReading});
    }

    window.TaxonomyRecoveryObserver = Object.freeze({create});
}());

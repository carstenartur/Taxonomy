/* One read per active draft. This component can observe work, never start or cancel it. */
(function () {
    'use strict';
    function create({runtime, read, captureEvidence, available, canApply, apply, offer, onSettled, onFailure}) {
        let pending, offered;
        function invalidate() { pending = offered = null; }
        async function discover() {
            if (!available()) return;
            const workspace = runtime.workspaceId;
            const generation = runtime.analysisGeneration;
            const revision = runtime.confirmedDraftRevision;
            const source = window.TaxonomyApiClient?.captureWorkspaceSource?.();
            const evidence = captureEvidence();
            const valid = () => available() && source?.() !== false && workspace === runtime.workspaceId
                && generation === runtime.analysisGeneration && revision === runtime.confirmedDraftRevision
                && evidence === captureEvidence();
            if (pending?.valid()) return;
            offered = null;
            const observation = pending = {valid};
            try {
                const snapshot = await read(workspace, runtime.confirmedDraftUpdatedAt);
                if (pending !== observation || !valid() || !snapshot) return;
                const {recovery, request, result} = snapshot;
                if (!recovery?.id || !Number.isSafeInteger(recovery.version) || !request?.businessText?.trim()
                        || result?.recovery && result.recovery.id !== recovery.id) return;
                if (canApply(snapshot)) await apply(snapshot, workspace);
                else if (runtime.confirmedDraftUpdatedAt) {
                    // A different, newer run can arrive before its first draft write.
                    // Keep the draft intact and fence any later user choice against edits.
                    offered = observation;
                    offer(snapshot, () => {
                        if (offered !== observation || !valid()) return false;
                        offered = null;
                        return true;
                    });
                }
            } catch (error) {
                if (pending === observation && valid()) onFailure(error);
            } finally {
                if (pending === observation) {
                    pending = null;
                    onSettled();
                }
            }
        }
        return {discover, invalidate, pending: () => Boolean(pending)};
    }
    window.TaxonomyContinuationDiscovery = Object.freeze({create});
}());

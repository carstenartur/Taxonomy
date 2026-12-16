/* Evidence compatibility and state adoption for a single analysis session. */
(function () {
    'use strict';
    // Presentation compatibility only. The server independently loads and authorizes the durable evidence.
    function evidenceChecksum(value) {
        // Keep persisted baselines bounded even for long explanations. These independent
        // integer checksums are presentation metadata, never server evidence or authorization.
        var hashes = [0x811c9dc5, 0x9e3779b9, 0x85ebca6b, 0xc2b2ae35];
        var primes = [0x01000193, 0x27d4eb2f, 0x165667b1, 0x5bd1e995];
        for (var at = 0; at < value.length; at++) {
            var code = value.charCodeAt(at);
            for (var lane = 0; lane < hashes.length; lane++) hashes[lane] = Math.imul(hashes[lane] ^ code, primes[lane]);
        }
        return 'v1:' + value.length + ':' + hashes.map(function (hash) {
            return (hash >>> 0).toString(16).padStart(8, '0');
        }).join('');
    }
    function nodeEvidence(raw, effective, displayed, reasons, assessments, siblingReviews) {
        var fields = [raw || {}, effective || {}, displayed || {}, reasons || {}];
        if (Object.keys(assessments || {}).length) fields.push(assessments);
        if (siblingReviews?.length) fields.push(siblingReviews);
        return evidenceChecksum(JSON.stringify(fields.map(function (values) {
            return Object.keys(values).sort().map(function (key) { return [key, values[key]]; });
        })));
    }
    function resultNodeEvidence(result) {
        var effective = result.effectiveScores || result.scores || {};
        return nodeEvidence(result.rawScores || result.scores, effective, result.scores || effective, result.reasons, result.nodeAssessments, result.siblingAssessmentReviews);
    }
    function requestedScope(request) { return request.taxonomyRequestedScope || request.analysisScope; }
    function evidenceScope(context) {
        var request = context.request, scope = requestedScope(request);
        return evidenceChecksum(JSON.stringify([context.id, context.workspaceId, request.businessText,
            scope?.mode || null, (scope?.taxonomyRoots || []).slice().sort(), ...(scope?.architectureFragments ? [true] : []), ...(scope?.publicAdministrationRevision ? [scope.publicAdministrationRevision] : [])]));
    }
    function acceptedNodeEvidence(context) {
        var baseline = context?.nodeEvidenceBaseline;
        return baseline && baseline.scope === evidenceScope(context) && Number.isSafeInteger(baseline.version)
            && typeof baseline.evidence === 'string' ? baseline : null;
    }
    function recordedPauseReason(result) {
        if (!['PAUSED', 'STOPPED'].includes(result.recovery?.state)) return null;
        var report = Object.prototype.hasOwnProperty.call(result, 'relationSearchReport')
            ? result.relationSearchReport : result.architectureView?.relationSearchReport;
        // Budget exhaustion can be recorded only in the relation report, while
        // errorMessage contains a partial-result summary or is absent entirely.
        var budget = /^(CALL_BUDGET|TOTAL_CALL_BUDGET|SOURCE_LIMIT|WORK_LIMIT)(:|$)/;
        var summary = result.errorMessage?.startsWith('RELATION_SEARCH_PARTIAL:');
        var reasons = [report?.stopReason, summary ? null : result.errorMessage]
            .concat((report?.warnings || []).filter(function (warning) { return budget.test(warning); }))
            .concat((report?.result?.unfinished || []).map(function (work) { return work.reason; })
                .filter(function (reason) { return budget.test(reason); }));
        return Array.from(new Set(reasons.filter(function (reason) {
            return typeof reason === 'string' && reason.trim();
        }))).join('\n') || null;
    }

    function create({state: S, runtime, canHydrate, acceptResult, sameScope}) {
        // A preview replaces score maps, but merges reasons and node claims in place.
        // Capture those two maps by value before an extension can update them.
        function captureProgress() {
            const saved = {};
            for (const key of ['currentRawScores','currentEffectiveScores','currentScores','currentScoreDetails',
                'currentProductSuitabilityScores','scoreSemanticsVersion','currentScoreSemanticsWarnings','lastAnalysisDurationMillis',
                'lastAnalysisStatus','activeAnalysisLanguage','currentRequirementEvidence','currentFunctionalDesign','currentSiblingAssessmentReviews']) saved[key] = S[key];
            saved.currentReasons = Object.assign({}, S.currentReasons);
            saved.currentNodeAssessments = Object.assign({}, S.currentNodeAssessments);
            return () => Object.assign(S, saved);
        }

        function currentNodeEvidence() {
            var effective = S.currentEffectiveScores || S.currentScores || {};
            return nodeEvidence(S.currentRawScores, effective, S.currentScores || effective, S.currentReasons, S.currentNodeAssessments, S.currentSiblingAssessmentReviews);
        }
        function rememberNodeEvidence(result, context) {
            if (result.recovery?.id !== context.id || !Number.isSafeInteger(result.recovery?.version)) return;
            // recoveryContext is already saved/restored by the versioned draft lifecycle.
            // Retain the last accepted server evidence separately from editable score/reason maps.
            context.nodeEvidenceBaseline = { scope: evidenceScope(context), version: result.recovery.version,
                evidence: resultNodeEvidence(result) };
            context.acceptedAnalysisScope = result.analysisScope || context.request.analysisScope || null;
            context.acceptedProviderId = result.analysisProviderId || S.analysisProviderId || context.request.provider || null;
            var catalogue = Array.isArray(result.tree) && result.tree.length ? result.tree : S.taxonomyData || [];
            context.catalogueRootCodes = catalogue.map(function (root) { return root.code; }).sort();
        }
        function nodeEvidenceMatches(context) {
            var baseline = acceptedNodeEvidence(context);
            return Boolean(baseline && S.analysisRecovery?.id === context.id && baseline.version === S.analysisRecovery.version
                && baseline.evidence === currentNodeEvidence());
        }
        function hasDisplayedEvidence() {
            return ['currentScores','currentRawScores','currentEffectiveScores','currentReasons','currentNodeAssessments']
                .some(key => Object.keys(S[key] || {}).length > 0)
                || S.currentRelationSearchReport?.sources?.length > 0;
        }

        // Call only after validating the continuation's workspace, generation and wording.
        // The local baseline must be checked before either the score maps or view change.
        function install(result, context, {acceptSavedResult, projectedEvidence, workingView}) {
            const localEvidence = currentNodeEvidence();
            const projected = projectedEvidence ?? context.pendingNodeEvidence;
            const pendingEvidenceMatches = projected === localEvidence;
            if (!acceptSavedResult && projected != null && !pendingEvidenceMatches) {
                context.evidenceConflict = true; return false;
            }
            if (!acceptSavedResult && context.request.analysisScope?.mode !== 'TAXONOMIES_ONLY'
                    && !pendingEvidenceMatches && !canHydrate(result)) {
                context.evidenceConflict = true; return false;
            }
            var baseline = acceptedNodeEvidence(context);
            var completedSource = context.request.analysisScope?.mode === 'TAXONOMIES_ONLY'
                && ['COMPLETED', 'COMPLETED_WITH_GAPS'].includes(result.recovery?.state);
            if (!acceptSavedResult && completedSource && S.lastAnalyzedText === context.request.businessText
                    && !pendingEvidenceMatches
                    && (baseline ? baseline.evidence !== localEvidence : localEvidence !== resultNodeEvidence(result))) {
                // Refreshing a journal must not erase manual edits or independent assessment additions.
                // Legacy drafts without a baseline can only establish one from an exact evidence match.
                context.evidenceConflict = true; return false;
            }
            context.evidenceConflict = false;
            if (acceptSavedResult) {
                runtime.preserveRestoredEvidence = false;
                runtime.analysisReference = null; runtime.analysisEvidence = null;
                context.followups = {}; context.followupState = null;
                S.evaluatedNodes = new Set();
            }

            const previousText = S.lastAnalyzedText;
            var previousScope = S.lastAnalysisScope;
            rememberNodeEvidence(result, context);
            delete context.pendingNodeEvidence;
            context.pauseReason = recordedPauseReason(result);
            acceptResult(S, result, {
                businessText: context.request.businessText, provider: context.request.provider,
                operationId: context.operationId, analysisScope: context.request.analysisScope, recovery: S.analysisRecovery
            });
            // A temporary response without a view does not erase the accepted same-scope
            // architecture. An explicit replacement accepts only the saved server evidence.
            var sameEvidenceScope = !acceptSavedResult && !context.request.taxonomySourceContinuationId
                && context.request.includeArchitectureView !== false
                && previousText === context.request.businessText && sameScope(previousScope, S.lastAnalysisScope);
            S.currentArchView = workingView || (sameEvidenceScope ? S.currentArchView : null);
            var hasRelationEvidence = Object.prototype.hasOwnProperty.call(result, 'relationSearchReport')
                || (result.architectureView && Object.prototype.hasOwnProperty.call(
                    result.architectureView, 'relationSearchReport'));
            return {replaceReport: Boolean(hasRelationEvidence || result.candidateCohortSize != null || !sameEvidenceScope)};
        }

        return Object.freeze({install, captureProgress, currentNodeEvidence, rememberNodeEvidence, nodeEvidenceMatches,
            hasDisplayedEvidence, requestedScope, recordedPauseReason});
    }

    window.TaxonomyRecoveryEvidence = Object.freeze({create});
}());

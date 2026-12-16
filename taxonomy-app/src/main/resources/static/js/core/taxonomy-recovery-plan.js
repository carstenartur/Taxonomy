/* Read-only analysis admission decisions, shared by manual analysis, review and Copilot. */
(function () {
    'use strict';

    function create({state: S, text, resolveRoots}) {
        function scopeRoots(scope) {
            const resolved = resolveRoots?.(scope);
            if (resolved) return resolved;
            var roots = scope?.taxonomyRoots || [];
            if (!roots.length) roots = (S.taxonomyData || []).map(function (root) { return root.code; });
            return Array.from(new Set(roots)).sort();
        }
        function sameScope(left, right) {
            return (left?.mode || 'FULL') === (right?.mode || 'FULL')
                && (left?.publicAdministrationRevision || null) === (right?.publicAdministrationRevision || null)
                && Boolean(left?.architectureFragments) === Boolean(right?.architectureFragments)
                && JSON.stringify(scopeRoots(left)) === JSON.stringify(scopeRoots(right));
        }
        function coversRoots(accepted, desired) {
            if (!(accepted?.taxonomyRoots || []).length) return true;
            var selected = scopeRoots(desired), retained = scopeRoots(accepted);
            return selected.length > 0 && selected.every(function (code) { return retained.includes(code); });
        }
        function providerId(value) { return typeof value === 'string' && value.trim() ? value.trim().toUpperCase() : null; }
        function sameBasis(source, desired) {
            var saved = source.request, binding = S.currentModelBinding;
            if (source.catalogueRootCodes?.length && (S.taxonomyData || []).length
                    && JSON.stringify(source.catalogueRootCodes) !== JSON.stringify(scopeRoots({taxonomyRoots:[]}))) return false;
            var selectedProvider = providerId(desired.provider);
            var acceptedProvider = providerId(source.acceptedProviderId || S.analysisProviderId || saved.provider);
            // A blank picker still means Server Default after GET freezes a concrete
            // provider. New admission checks its current identity on the server.
            if (Boolean(saved.analysisScope?.architectureFragments) !== Boolean(desired.analysisScope?.architectureFragments)
                    || (saved.analysisScope?.publicAdministrationRevision || null) !== (desired.analysisScope?.publicAdministrationRevision || null)
                    || Boolean(saved.candidateReview) !== Boolean(desired.candidateReview)
                    || saved.businessText !== desired.businessText || (selectedProvider && selectedProvider !== acceptedProvider)
                    || (saved.analysisLanguage || S.lastAnalysisLanguage || null) !== (desired.analysisLanguage || null)) return false;
            return ['expectedCommit', 'expectedSemanticRevision'].every(function (key) {
                var expected = desired[key];
                if (expected == null) return true; // omitted and explicit null make no model assertion
                var recorded = (key === 'expectedCommit' ? binding?.commit : binding?.semanticRevision) ?? saved[key];
                return expected === recorded;
            });
        }
        function extensionIntent(request, source, recovery) {
            return JSON.stringify([source.id, recovery.version, request.businessText, providerId(request.provider),
                request.analysisLanguage || null, request.analysisScope?.mode || 'FULL', scopeRoots(request.analysisScope),
                Boolean(request.includeArchitectureView), Boolean(request.candidateReview), request.maxArchitectureNodes ?? null,
                request.expectedCommit ?? null, request.expectedSemanticRevision ?? null, ...(request.analysisScope?.architectureFragments ? [true] : []),
                ...(request.analysisScope?.publicAdministrationRevision ? [request.analysisScope.publicAdministrationRevision] : [])]);
        }

        function startPlan({pending, inScope, ready, reviewCancellation, forceNew, businessText, nodeEvidenceMatches, readRequest}) {
            var source = S.recoveryContext, recovery = S.analysisRecovery;
            if (pending || inScope && (!ready
                    || ['RUNNING', 'PAUSED', 'STOPPED'].includes(recovery?.state)
                    || recovery?.state !== 'CANCELLED' && recovery?.openQuestions?.some(function (question) {
                        return question.outcomeUncertain && !question.skipped;
                    })))
                return {kind:'OBSERVE', message:text('Der bisherige Lauf ist noch aktiv oder offen. Die neue Auswahl bleibt für den nächsten Start erhalten.',
                    'The current run is still active or unresolved. Your selection is kept for the next start.')};
            if (!forceNew && reviewCancellation) return {kind:'OBSERVE', message:text(
                'Der Lauf wurde abgebrochen. Im Analyse-Status kannst du ausdrücklich eine neue Analyse starten; bis dahin bleibt das Teilergebnis erhalten.',
                'The run was cancelled. Analysis status lets you explicitly start a new analysis; the partial result is retained until then.')};
            if (!businessText) return {kind:'INVALID', message:text('Bitte eine Anforderung eingeben.', 'Enter a requirement.')};
            var desired;
            try { desired = readRequest(); }
            catch (invalidScope) { return {kind:'INVALID', message:invalidScope.message}; }
            var fresh = {kind:'NEW', request:desired, message:text('Der nächste Start erzeugt eine neue Analyse für die aktuelle Bewertungsgrundlage.',
                'The next start creates a new analysis for the current assessment basis.')};
            if (forceNew) return fresh;
            if (!inScope) {
                if (!source && S.lastAnalyzedText === desired.businessText && Object.keys(S.currentRawScores || S.currentScores || {}).length)
                    return {kind:'UNBOUND', request:desired, message:text('Für diese Bewertungen fehlt eine gespeicherte Ausführungsquelle. Eine neue Analyse ersetzt die sichtbaren Ergebnisse.',
                        'These assessments have no retained execution source. A new analysis replaces the visible results.')};
                return fresh;
            }
            if (!['COMPLETED', 'COMPLETED_WITH_GAPS'].includes(recovery?.state))
                return {kind:'OBSERVE', message:text('Öffne zuerst den gespeicherten Analyse-Status.', 'Open the saved analysis status first.')};
            if (!nodeEvidenceMatches(source)) return {kind:'CONFLICT', message:text(
                'Bewertungen oder Begründungen wurden bearbeitet. Lade den gespeicherten Stand, um diese Analyse zu ergänzen.',
                'Assessments or explanations have been edited. Load the saved result to extend this analysis.')};
            if (!sameBasis(source, desired)) return fresh;
            if (source.extensionRejection?.intent === extensionIntent(desired, source, recovery)) return {kind:'REVIEW', message:text(
                'Die Ergänzung wurde abgewiesen. Im Analyse-Status kannst du eine neue Analyse mit der aktuellen Auswahl starten.',
                'The extension was rejected. Analysis status offers a new analysis with the current selection.')};
            var accepted = S.lastAnalysisScope || source.acceptedAnalysisScope || source.request.analysisScope;
            var covered = coversRoots(accepted, desired.analysisScope);
            if (covered && JSON.stringify(scopeRoots(accepted)) === JSON.stringify(scopeRoots(desired.analysisScope))
                    && accepted?.mode === 'TAXONOMIES_ONLY' && desired.analysisScope.mode === 'FULL'
                    && desired.includeArchitectureView && providerId(desired.provider))
                return {kind:'RELATIONS', request:desired, message:text('Die vorhandenen Bewertungen bleiben erhalten. Die Relationssuche wird ergänzt.',
                    'Existing assessments are retained. Relationship search will be added.')};
            if (covered && (accepted?.mode || 'FULL') === desired.analysisScope.mode
                    && desired.includeArchitectureView === Boolean(source.request.includeArchitectureView)
                    && recovery.state === 'COMPLETED' && !recovery.openQuestions?.length && !S.analysisCoverage?.failedOrBlockedNodes)
                return {kind:'REUSE', request:desired, message:text('Analyse abgeschlossen: Die gewählten Teiltaxonomien sind bereits vollständig bewertet.',
                    'Analysis complete: the selected taxonomies are already fully assessed.')};
            return {kind:'EXTEND', request:desired, message:text(
                'Vorhandene Bewertungen bleiben erhalten. Die gewählten neuen und offenen Bereiche werden ergänzt.',
                'Existing assessments are retained. New and unfinished selected areas will be added.')};
        }
        function changesCandidateCohort(plan) {
            if (!S.recoveryContext?.request.candidateReview || !['EXTEND','RELATIONS'].includes(plan.kind)) return false;
            var accepted = S.lastAnalysisScope || S.recoveryContext.acceptedAnalysisScope || S.recoveryContext.request.analysisScope;
            return JSON.stringify((accepted?.taxonomyRoots || []).slice().sort())
                !== JSON.stringify((plan.request?.analysisScope?.taxonomyRoots || []).slice().sort());
        }

        return Object.freeze({startPlan, sameScope, sameBasis, extensionIntent, changesCandidateCohort});
    }

    window.TaxonomyRecoveryPlan = Object.freeze({create});
}());

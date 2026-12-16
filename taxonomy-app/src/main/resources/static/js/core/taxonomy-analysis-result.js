/* Project interim and authoritative results onto the active surface. */
'use strict';
window.TaxonomyAnalysisResult = Object.freeze({
    create({state:S, browse:B, translate:t, scores, view, assessment, log}) {

        const {acceptRelationSearchReport, relationSearchReportFrom, renderArchitectureView, renderSuggestedRelations} = assessment;
        const {explainDiagnostic, renderAnalysisFeedback, updateAnalysisLog} = log;

        function showOutcome(result, analysisStart) {
            const entries = Object.entries(result.scores || S.currentScores || {});
            const matchedEntries = entries.filter(([, value]) => value > 0);
            const matchedCount = matchedEntries.length;
            const failureExplanation = explainDiagnostic(result.errorMessage) || result.errorMessage;
            const candidateReview = window.TaxonomyCandidateEvidence?.isCandidate(result) === true;
            const reviewedSources = relationSearchReportFrom(result)?.sources?.length || 0;

            if (result.status === 'SUCCESS') {
                if (candidateReview) {
                    B().showStatus('success', t('analyze.candidate.complete', reviewedSources));
                } else if (matchedCount === 0) {
                    B().showStatus('warning', t('analyze.zero.matches'));
                } else {
                    B().showStatus('success', t('analyze.complete', matchedCount));
                }
            } else if (result.status === 'PARTIAL') {
                B().showStatus('warning',
                    candidateReview
                        ? t('analyze.candidate.partial', reviewedSources, failureExplanation || t('analyze.incomplete'))
                        : t('analyze.partial', (failureExplanation || t('analyze.incomplete')), matchedCount));
            } else if (result.status === 'CANCELLED') {
                B().showStatus('warning', failureExplanation || t('analysis.failure.cancelled'));
            } else if (result.status === 'ERROR') {
                B().showStatus('danger',
                    t('scoring.analysis.failed', failureExplanation || t('analysis.failure.unknown')));
            } else {
                if (matchedCount === 0) {
                    B().showStatus('warning', t('analyze.zero.matches'));
                } else {
                    B().showStatus('success', t('analyze.complete', matchedCount));
                }
            }

            renderAnalysisFeedback(result);

            const analysisFindings = [];
            if (S.currentDiscrepancies.length > 0) {
                analysisFindings.push(t(
                    'analyze.discrepancies', S.currentDiscrepancies.length));
            }
            if (S.currentProductCoverageGaps.length > 0) {
                analysisFindings.push(t(
                    'analyze.product.coverage.gaps',
                    S.currentProductCoverageGaps.length));
            }
            if (analysisFindings.length > 0) {
                const findings = document.createElement('div');
                findings.className = 'mt-1';
                findings.textContent = analysisFindings.join(' ');
                document.getElementById('statusArea')?.appendChild(findings);
            }

            // Update analysis log panel
            updateAnalysisLog({
                timestamp: analysisStart,
                totalNodes: entries.length,
                matchedEntries: matchedEntries,
                warnings: result.warnings || [],
                status: result.status
            });
        }

        function showArchitecture(result, workingView, replace) {
            // Render architecture view if present
            if (result.architectureView) {
                renderArchitectureView(workingView, result);
            } else if (replace) {
                renderArchitectureView(null);
            }
            // Render suggested relationships from provisional relations
            renderSuggestedRelations(result.provisionalRelations);

            // Render ViewContext provenance info
            if (window.TaxonomyViewContext) {
                window.TaxonomyViewContext.renderFromResponse('analyzeViewContext', result);
            }

            // Store architecture view and show summary button
            if (result.architectureView) {
                var summaryBtn = document.getElementById('viewSummary');
                if (summaryBtn) summaryBtn.style.display = '';
                // Add quick action to navigate to Architecture tab
                var statusArea = document.getElementById('statusArea');
                if (statusArea && window.navigateToPage) {
                    var archLink = document.createElement('div');
                    archLink.className = 'mt-2';
                    var archBtn = document.createElement('button');
                    archBtn.className = 'btn btn-sm btn-outline-primary';
                    archBtn.textContent = '\uD83C\uDFDB\uFE0F ' + t('scoring.view.architecture');
                    archBtn.addEventListener('click', function () {
                        window.navigateToPage('architecture');
                    });
                    archLink.appendChild(archBtn);
                    statusArea.appendChild(archLink);
                }
            }
        }

        function applyAnalysisResult(result, settings) {
            const workingView = window.TaxonomyCandidateEvidence?.workingView?.(result) || result?.architectureView;
            var text = settings.text, requestedScope = settings.requestedScope, provider = settings.provider;
            var options = settings.options || {}, analysisStart = settings.analysisStart || new Date();
            var replacesDerivedEvidence = Boolean(options.continuation?.taxonomySourceContinuationId);
            view.setAnalyzing(false);
            if (window.__TaxonomyAnalysisSessionContext) window.__TaxonomyAnalysisSessionContext.runtime.preserveRestoredEvidence = false;
            scores.acceptResult(result, {businessText:text, provider, operationId:settings.operationId, analysisScope:requestedScope});
            view.scoresChanged();
            window.TaxonomyAnalysisScope?.acceptResult?.(S.lastAnalysisScope);
            const replace = !options.recoveryManaged || replacesDerivedEvidence;
            if (result.architectureView || replace) S.currentArchView = workingView || null;
            window.TaxonomyExport?.retainArchitectureCatalogue?.(workingView, result.tree, result.modelBinding);
            // Relation evidence is a result in its own right, not an optional diagram attachment.
            var hasRelationEvidence = Object.prototype.hasOwnProperty.call(result, 'relationSearchReport')
                || (result.architectureView && Object.prototype.hasOwnProperty.call(
                    result.architectureView, 'relationSearchReport'));
            if (replace || hasRelationEvidence) {
                acceptRelationSearchReport(result, workingView);
            }

            B().renderView(S.taxonomyData, S.currentScores);
            showOutcome(result, analysisStart);
            showArchitecture(result, workingView, replace);
            window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);
            window.__TaxonomyAnalysisSessionContext?.retainAnalysisReference?.(result, {
                businessText:text,provider:provider,analysisScope:requestedScope,durable:settings.durable === true
            });
            return result;
        }

        // Originating requests and reattached pages use the same incremental renderer.
        // The caller owns identity, evidence protection and the final durable result.
        function projectProgress(snapshot, accumulate, present, remember) {
            const changed = scores.projectProgress(snapshot, accumulate);
            view.scoresChanged();
            // Keep bounded candidate reviews out of the saved analysis. A terminal poll can
            // precede the authoritative POST/result response and must not blank the draft.
            if (!['COMPLETED','PARTIAL'].includes(snapshot.status)) {
                present?.({status:'IN_PROGRESS', scores:S.currentEffectiveScores,
                    details:S.currentScoreDetails, reasons:snapshot.reasons || {}, sequence:snapshot.sequence,
                    relationSearchReport:snapshot.relationProgress?.review});
            }
            remember?.();
            view.renderChanges(changed);
        }

        function finishStream(data, text, failed) {
            const previousEvidence = view.scoreViewEvidence();
            scores.finishStream(data, text, failed);
            view.scoresChanged();
            view.syncVisibleScoreNodes(previousEvidence);
            const entries = Object.entries(S.currentScores || {});
            const matchedEntries = entries.filter(([, value]) => value > 0);
            updateAnalysisLog({ timestamp: new Date(), totalNodes: entries.length, matchedEntries,
                warnings: data.warnings || [], status: S.lastAnalysisStatus });
            if (S.currentModelBinding) window.TaxonomyResponsibilityDisplay?.bindAnalysis(true);
            if (failed) {
                B().showStatus('warning', '⚠️ ' + data.errorMessage);
                return;
            }
            const matchedCount = matchedEntries.length;
            const partial = data.status === 'PARTIAL' || data.status === 'CANCELLED';
            let statusMsg = partial
                ? t('analyze.partial', (data.warnings || []).join(' ') || t('analyze.incomplete'), matchedCount)
                : t('analyze.complete', matchedCount);
            if (S.currentDiscrepancies.length > 0) {
                statusMsg += ' ' + t('analyze.discrepancies', S.currentDiscrepancies.length);
            }
            if (S.currentProductCoverageGaps.length > 0) {
                statusMsg += ' ' + t(
                    'analyze.product.coverage.gaps', S.currentProductCoverageGaps.length);
            }
            B().showStatus(partial ? 'warning' : data.status === 'ERROR' ? 'danger' : 'success', statusMsg);
            B().updateExportGroupVisibility();
        }

        function applyLocalRawScores(...args) {
            const result = scores.applyLocalRawScores(...args);
            view.scoresChanged();
            return result;
        }

        return Object.freeze({
            applyAnalysisResult, projectProgress, applyLocalRawScores, finishStream
        });
    }
});

/* taxonomy-browse.js – Tree rendering, navigation & UI for the Taxonomy Browser */

(function () {
    'use strict';
    var t = TaxonomyI18n.t;

    var S = window.TaxonomyState;
    var diagramContextGeneration = 0;
    var STARTUP_POLL_INTERVAL = 5000;
    // SC (scoring functions) resolved lazily — script may load before taxonomy-scoring.js
    function SC() { return window.TaxonomyScoring || {}; }

    // ── Accessibility helpers (WCAG 4.1.3) ────────────────────────────────────
    function announceStatus(message) {
        var el = document.getElementById('a11yStatus');
        if (el) { el.textContent = ''; requestAnimationFrame(function () { el.textContent = message; }); }
    }
    function announceAlert(message) {
        var el = document.getElementById('a11yAlert');
        if (el) { el.textContent = ''; requestAnimationFrame(function () { el.textContent = message; }); }
    }

    // ── Bootstrap ─────────────────────────────────────────────────────────────
    document.addEventListener('DOMContentLoaded', function () {
        startupRetry = window.TaxonomyApiClient.createPollTimer(STARTUP_POLL_INTERVAL, readStartupStatus);
        loadTaxonomy();
        checkAiStatus();
        // Poll AI status every 30 seconds to keep the indicator current
        setInterval(checkAiStatus, 30000);
        document.getElementById('providerSelect')?.addEventListener('change', checkAiStatus);
        document.getElementById('analyzeBtn').addEventListener('click', function () {
            // Check if Manual Scoring is selected
            var providerSelect = document.getElementById('providerSelect');
            var selectedProvider = providerSelect ? providerSelect.value : '';
            if (selectedProvider === 'MANUAL') {
                enterManualScoringMode();
                return;
            }

            const interactiveCb = document.getElementById('interactiveMode');
            S.interactiveMode = interactiveCb ? interactiveCb.checked : false;
            if (S.interactiveMode) {
                // Switch to list view automatically so interactive expand/collapse works
                if (S.currentView !== 'list' && S.currentView !== 'tabs') {
                    switchView('list');
                }
                SC().runInteractiveAnalysis();
            } else {
                // Visualization never selects a different analysis algorithm or loses architecture options.
                SC().runAnalysis();
            }
        });

        // Sync interactive mode checkbox state
        const interactiveCb = document.getElementById('interactiveMode');
        if (interactiveCb) {
            interactiveCb.addEventListener('change', function () {
                S.interactiveMode = interactiveCb.checked;
                explainExecutionMode();
            });
        }

        const executionMode = document.getElementById('analysisExecutionMode');
        function explainExecutionMode() {
            const hint = document.getElementById('analysisExecutionHint');
            if (executionMode) executionMode.disabled = interactiveCb?.checked === true;
            if (hint && executionMode) hint.textContent = t(interactiveCb?.checked ? 'analysis.execution.interactiveHint'
                : executionMode.value === 'EXHAUSTIVE' ? 'analysis.execution.exhaustiveHint' : 'analysis.execution.targetedHint');
        }
        executionMode?.addEventListener('change', explainExecutionMode);
        document.addEventListener('taxonomy:analysis-draft-restored', function () {
            // The dynamically loaded transport restores these controls in a later listener.
            Promise.resolve().then(explainExecutionMode);
        });
        explainExecutionMode();

        document.getElementById('expandAll').addEventListener('click', expandAll);
        document.getElementById('collapseAll').addEventListener('click', collapseAll);

        // Description visibility toggle
        const showDescriptionsChk = document.getElementById('showDescriptions');
        if (showDescriptionsChk) {
            applyDescriptionVisibility(showDescriptionsChk.checked);
            showDescriptionsChk.addEventListener('change', function () {
                applyDescriptionVisibility(this.checked);
            });
        }

        // Taxonomy root selector (tree view)
        const treeRootSelect = document.getElementById('treeRootSelect');
        if (treeRootSelect) {
            treeRootSelect.addEventListener('change', function () {
                S.currentTreeRoot = this.value;
                renderView(S.taxonomyData, S.currentScores);
            });
        }

        const relevanceFilter = document.getElementById('diagramRelevanceFilter');
        if (relevanceFilter) {
            relevanceFilter.addEventListener('change', function () {
                renderView(S.taxonomyData, S.currentScores);
            });
        }

        document.getElementById('decisionReviewFilter')?.addEventListener('change', function () {
            renderView(S.taxonomyData, S.currentScores);
        });

        // View switcher buttons
        ['viewList', 'viewTabs', 'viewSunburst', 'viewTree', 'viewDecision', 'viewSummary'].forEach(function (id) {
            const btn = document.getElementById(id);
            if (btn) {
                btn.addEventListener('click', function () {
                    switchView(btn.dataset.view);
                });
            }
        });

        // Administrative tools are initialized only after account capabilities resolve.

        // Clear LLM communication log
        const clearLlmLogBtn = document.getElementById('clearLlmLog');
        if (clearLlmLogBtn) {
            clearLlmLogBtn.addEventListener('click', function () {
                const content = document.getElementById('llmCommLogContent');
                if (content) {
                    content.innerHTML = '<div class="text-muted p-2">' + t('browse.llm.log.empty') + '</div>';
                }
            });
        }

        // Export buttons
        ['exportSvg', 'exportPng', 'exportPdf', 'exportCsv', 'exportJson', 'exportVisio', 'exportArchiMate', 'exportMermaid',
         'exportStructurizr', 'exportDot', 'exportMermaidTree',
         'exportReportMd', 'exportReportHtml', 'exportReportDocx', 'exportReportCsv', 'exportReportExcel',
         'exportDecisionReportDocx', 'exportDecisionReportHtml',
         'exportDecisionReportJson'].forEach(function (id) {
            const btn = document.getElementById(id);
            if (btn) {
                btn.addEventListener('click', function () { handleExport(id); });
            }
        });

        // Import JSON button
        const importJsonBtn = document.getElementById('importJson');
        const importJsonFile = document.getElementById('importJsonFile');
        if (importJsonBtn && importJsonFile) {
            let selectionEpoch = 0;
            function importGeneration() {
                if (window.TaxonomyAnalysisSession?.state?.().ready !== true) return null;
                return window.TaxonomyArchitectureWorkspace?.confirmedSourceGeneration?.('analysis') ?? null;
            }
            function syncImportControl() {
                const disabled = importGeneration() === null;
                // A draft can become ready again without changing workspace or repository.
                if (disabled) selectionEpoch++;
                importJsonBtn.disabled = disabled;
                importJsonFile.disabled = disabled;
            }
            function captureImportSource() {
                const generation = importGeneration();
                const selectedAt = selectionEpoch;
                const current = window.TaxonomyApiClient?.captureContext?.();
                return generation !== null && current
                    ? () => selectedAt === selectionEpoch && importGeneration() === generation && current() : null;
            }
            ['taxonomy:analysis-source-ready', 'taxonomy:analysis-draft-state-changed',
                'taxonomy:architecture-source-activation'].forEach(name => document.addEventListener(name, syncImportControl));
            syncImportControl();
            let pickerSource = null;
            importJsonBtn.addEventListener('click', function () {
                pickerSource = captureImportSource();
                if (!pickerSource) { syncImportControl(); return; }
                importJsonFile.value = '';
                importJsonFile.click();
            });
            importJsonFile.addEventListener('change', function () {
                const file = importJsonFile.files && importJsonFile.files[0];
                const current = pickerSource || captureImportSource();
                pickerSource = null;
                if (!file || !current?.()) { syncImportControl(); return; }
                const reader = new FileReader();
                reader.onload = function (e) {
                    if (!current()) return;
                    const jsonText = e.target.result;
                    window.AnalysisApi.importScores(jsonText)
                    .then(function (resp) { return resp.json(); })
                    .then(function (data) {
                        if (!current()) return;
                        if (data.error) {
                            showStatus('danger', t('browse.import.failed', data.error));
                            return;
                        }
                        resetDiagramContext();
                        S.recoveryContext = null;
                        const previousView = S.currentView;
                        if (SC().clearDerivedAnalysisView) {
                            SC().clearDerivedAnalysisView();
                        } else {
                            S.currentArchView = null;
                            S.currentView = 'list';
                            const architecturePanel = document.getElementById('architectureViewPanel');
                            if (architecturePanel) architecturePanel.style.display = 'none';
                            const architectureContent = document.getElementById('architectureViewContent');
                            if (architectureContent) architectureContent.innerHTML = '';
                            const summaryButton = document.getElementById('viewSummary');
                            if (summaryButton) summaryButton.style.display = 'none';
                        }
                        window.TaxonomyScoring?.acceptRelationSearchReport?.(data);
                        S.currentArchView = data.architectureView || null;
                        if (S.currentArchView) {
                            SC().renderArchitectureView?.(S.currentArchView);
                            const summaryButton = document.getElementById('viewSummary');
                            if (summaryButton) summaryButton.style.display = '';
                            switchView(previousView || 'list');
                        } else {
                            switchView(previousView === 'decision' && window.TaxonomyDecisionReviewTree?.current(S) ? 'decision' : 'list');
                        }
                        S.analysisRecovery = null;
                        S.analysisCoverage = data.analysisCoverage || null;
                        S.lastAnalysisScope = data.analysisScope || null;
                        S.lastAnalysisReasonLength = data.analysisReasonLength || null;
                        S.lastAnalysisLanguage = data.analysisLanguage || null;
                        S.activeAnalysisLanguage = S.lastAnalysisLanguage;
                        window.TaxonomyAnalysisScope?.acceptResult?.(S.lastAnalysisScope);
                        if (window.TaxonomyScoring?.applyLocalRawScores) {
                            // Portable evidence can legitimately refer to a retired catalogue node.
                            // The server reports that identity in warnings; retain its measured value
                            // without treating it as a new expert-entered score for the live catalogue.
                            window.TaxonomyScoring.applyLocalRawScores(
                                data.rawScores || data.scores || {}, true, true);
                        } else S.currentScores = data.scores || {};
                        S.currentReasons = data.reasons || {};
                        S.currentRequirementEvidence = data.requirementEvidence || null;
                        S.currentFunctionalDesign = data.functionalDesign || null;
                        S.currentNodeAssessments = data.nodeAssessments || {};
                        S.currentSiblingAssessmentReviews = data.siblingAssessmentReviews || [];
                        // Portable reports remain display evidence, not an owned execution reference.
                        S.currentCopilot = data.copilot || null;
                        S.currentModelBinding = data.modelBinding || null;
                        const sessionRuntime = window.__TaxonomyAnalysisSessionContext?.runtime;
                        if (sessionRuntime) { sessionRuntime.analysisReference = null; sessionRuntime.analysisEvidence = null; }
                        window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);
                        S.lastAnalysisProvider = data.provider || 'IMPORTED';
                        S.analysisProviderId = data.analysisProviderId || null;
                        S.analysisOperationId = data.analysisOperationId || null;
                        S.lastAnalysisDurationMillis = null; // imported scores have no verified run timing
                        S.lastAnalysisStatus = data.analysisStatus || 'IMPORTED';
                        // Update business text field if present in the imported data
                        if (data.requirement) {
                            const btEl = document.getElementById('businessText');
                            if (btEl) { btEl.value = data.requirement; }
                            S.storedBusinessText = data.requirement;
                            S.lastAnalyzedText   = data.requirement;
                        }
                        document.dispatchEvent(new CustomEvent('taxonomy:analysis-evidence-imported', {detail:{requirement:data.requirement}}));
                        // Render tree with imported scores
                        renderView(S.taxonomyData, S.currentScores);
                        updateExportGroupVisibility();
                        const scored = Object.keys(S.currentScores).length;
                        const review = window.TaxonomyDecisionReviewTree?.current(S);
                        let msg = review ? t('views.review.imported', review.relationSearchReport?.sources?.length || 0) : t('browse.import.loaded', scored);
                        if (data.warnings && data.warnings.length > 0) {
                            msg += ' ⚠️ ' + data.warnings.join('; ');
                        }
                        showStatus(data.warnings && data.warnings.length > 0 ? 'warning' : 'success', msg);
                    })
                    .catch(function (err) {
                        if (!current() || err?.code === 'ABORTED') return;
                        showStatus('danger', t('browse.import.failed', err.message));
                    });
                };
                reader.readAsText(file);
            });
        }

        // Diagnostics panel
        checkAdminStatus();
        const refreshDiagBtn = document.getElementById('refreshDiagnostics');
        if (refreshDiagBtn) {
            refreshDiagBtn.addEventListener('click', loadDiagnostics);
        }
        const testLlmBtn = document.getElementById('testLlmConnection');
        if (testLlmBtn) {
            testLlmBtn.addEventListener('click', testLlmConnection);
        }

        // Proposal review panel — load on page start
        loadProposals('PENDING');
        ['taxonomy:entity-context-changed', 'taxonomy:repository-context-changed', 'taxonomy:architecture-source-changed'].forEach(function (event) {
            document.addEventListener(event, function () {
                if (!proposalRead || proposalRead.authorizationCurrent?.() === false) return;
                if (proposalSource === currentProposalSource() && proposalRead.contextCurrent?.() !== false) return;
                document.getElementById('undoToast')?.remove();
                loadProposals(S.currentProposalFilter);
            });
        });
        ['filterPending', 'filterAll', 'filterAccepted', 'filterRejected'].forEach(function (id) {
            const btn = document.getElementById(id);
            if (btn) {
                btn.addEventListener('click', function () {
                    const filter = btn.dataset.filter;
                    S.currentProposalFilter = filter;
                    // Update active button styling
                    ['filterPending', 'filterAll', 'filterAccepted', 'filterRejected'].forEach(function (bid) {
                        const b = document.getElementById(bid);
                        if (!b) return;
                        const isPending   = bid === 'filterPending';
                        const isAccepted  = bid === 'filterAccepted';
                        const isRejected  = bid === 'filterRejected';
                        const isActive    = bid === id;
                        b.setAttribute('aria-pressed', isActive ? 'true' : 'false');
                        if (isPending) {
                            b.className = isActive ? 'btn btn-warning' : 'btn btn-outline-warning';
                        } else if (isAccepted) {
                            b.className = isActive ? 'btn btn-success' : 'btn btn-outline-success';
                        } else if (isRejected) {
                            b.className = isActive ? 'btn btn-danger' : 'btn btn-outline-danger';
                        } else {
                            b.className = isActive ? 'btn btn-secondary' : 'btn btn-outline-secondary';
                        }
                    });
                    loadProposals(filter);
                });
            }
        });

        // Propose Relations modal submit
        const proposeSubmitBtn = document.getElementById('proposeRelationsSubmit');
        if (proposeSubmitBtn) {
            proposeSubmitBtn.addEventListener('click', function () {
                const relationType = document.getElementById('proposeRelationType').value;
                if (S.pendingProposalNodeCode && relationType) {
                    proposeRelationsForNode(S.pendingProposalNodeCode, relationType);
                }
            });
        }

        // Warn when business text changes after analysis results are displayed
        let staleDebounceTimer = null;
        const businessTextEl = document.getElementById('businessText');
        if (businessTextEl) {
            businessTextEl.addEventListener('input', function () {
                refreshDecisionValidity();
                clearTimeout(staleDebounceTimer);
                staleDebounceTimer = setTimeout(function () {
                    const hasScores = S.currentScores !== null &&
                        typeof S.currentScores === 'object' &&
                        Object.keys(S.currentScores).length > 0;
                    const hasEvidence = window.__TaxonomyAnalysisSessionContext?.hasDerivedAnalysis?.()
                        ?? (hasScores || Object.values(S.currentNodeAssessments || {})
                            .some(claims => Array.isArray(claims) && claims.length > 0));
                    if (!hasEvidence) {
                        businessTextEl.classList.remove('stale-results');
                        return;
                    }
                    const statusArea = document.getElementById('statusArea');
                    if (window.__TaxonomyAnalysisSessionContext?.isStale?.()
                            ?? (S.lastAnalyzedText !== null && businessTextEl.value !== S.lastAnalyzedText)) {
                        businessTextEl.classList.add('stale-results');
                        if (!canShowStaleStatus()) return;
                        // Keep the session's existing stale action controls and listeners.
                        if (statusArea && statusArea.dataset.analysisSessionMessage === 'stale') return;
                        showStatus('warning', t('browse.stale.warning'));
                        if (statusArea) {
                            statusArea.dataset.analysisSessionMessage = 'stale';
                            const alertEl = statusArea.querySelector('.alert');
                            if (alertEl && !alertEl.querySelector('.btn-warning')) {
                                const resetBtn = document.createElement('button');
                                resetBtn.className = 'btn btn-sm btn-warning ms-2';
                                resetBtn.textContent = t('browse.stale.reset');
                                resetBtn.addEventListener('click', resetStaleResults);
                                alertEl.appendChild(resetBtn);
                            }
                        }
                    } else {
                        businessTextEl.classList.remove('stale-results');
                        // This delayed check owns stale feedback, not newer analysis results.
                        if (statusArea && statusArea.dataset.analysisSessionMessage === 'stale') clearStatus();
                    }
                }, 300);
            });
        }
    });

    function applyDescriptionVisibility(show) {
        const tree = document.getElementById('taxonomyTree');
        if (!tree) { return; }
        tree.classList.toggle('hide-descriptions', !show);
    }

    // ── Administration follows the authenticated account, never a browser token ──
    let administrator = false;

    function isAdminMode() {
        return window.TaxonomyRoleSurface
            ? window.TaxonomyRoleSurface.isAdministrator() : administrator;
    }

    function updateAdminVisibility() {
        const allowed = isAdminMode();
        document.body.classList.toggle('admin-unlocked', allowed);
        document.querySelectorAll('.admin-only').forEach(function (element) {
            element.style.display = '';
        });
        if (!allowed && window.navigateToPage && ['admin', 'preferences'].some(function (page) {
            const pane = document.getElementById('tab-' + page);
            return pane && !pane.classList.contains('d-none');
        })) window.navigateToPage('analyze');
    }

    function checkAdminStatus() {
        // Pending authority is not a denial: retain deep links until the account read settles.
        const account = window.TaxonomyRoleSurface
            ? window.TaxonomyRoleSurface.ready
            : window.TaxonomyApiClient.getAccountContext();
        function applyAccount(data) {
            administrator = data && data.administrator === true;
            updateAdminVisibility();
            if (isAdminMode()) { initPromptEditor(); loadDiagnostics(); }
        }
        function applyAuthoritativeAccount(data) {
            // The dynamically loaded surface can arrive after this check chose
            // its fallback fetch. Its pending default is not a settled denial,
            // including when that older fallback request has failed.
            const surface = window.TaxonomyRoleSurface;
            return surface ? surface.ready.then(applyAccount) : applyAccount(data);
        }
        return account.then(applyAuthoritativeAccount, function () {
            return applyAuthoritativeAccount(null);
        }).catch(function () {
            administrator = false;
            updateAdminVisibility();
        });
    }

    document.addEventListener('taxonomy:roles-ready', function (event) {
        administrator = event.detail?.administrator === true;
        updateAdminVisibility();
        if (isAdminMode()) initPromptEditor();
    });

    // ── Check AI availability ─────────────────────────────────────────────────
    function populateProviderDropdown(aiStatus) {
        var select = document.getElementById('providerSelect');
        if (!select || !aiStatus.availableProviders) return;
        var selectedProvider = select.value;

        // Keep the first static option (Server Default)
        while (select.options.length > 1) select.remove(1);

        aiStatus.availableProviders.forEach(function(p) {
            var opt = document.createElement('option');
            opt.value = p;
            var icon = (p === 'LOCAL_ONNX') ? '💻' : '☁️';
            opt.textContent = icon + ' ' + p;
            select.appendChild(opt);
        });

        // Manual scoring option
        var manualOpt = document.createElement('option');
        manualOpt.value = 'MANUAL';
        manualOpt.textContent = '✏️ ' + t('browse.manual.scoring');
        select.appendChild(manualOpt);
        if (Array.from(select.options).some(function (option) { return option.value === selectedProvider; })) {
            select.value = selectedProvider;
        }
    }

    let aiStatusRequestId = 0;
    function checkAiStatus() {
        const requestId = ++aiStatusRequestId;
        const selectedProvider = document.getElementById('providerSelect')?.value || '';
        window.TaxonomyReferenceApi.aiStatus(selectedProvider)
            .then(r => { if (!r.ok) throw new Error('AI status request failed'); return r.json(); })
            .then(status => {
                if (requestId !== aiStatusRequestId || (document.getElementById('providerSelect')?.value || '') !== selectedProvider) return;
                const infoEl = document.getElementById('aiProviderInfo');
                const badge = document.getElementById('aiStatusBadge');
                const connectionWarning = document.getElementById('aiConnectionWarning');

                // Populate provider dropdown
                populateProviderDropdown(status);
                if ((document.getElementById('providerSelect')?.value || '') !== selectedProvider) {
                    checkAiStatus();
                    return;
                }

                if (['UNREACHABLE', 'AUTHENTICATION_FAILED', 'UNKNOWN'].includes(status.connectionStatus)) {
                    const key = status.connectionStatus === 'UNREACHABLE' ? 'unreachable'
                        : status.connectionStatus === 'AUTHENTICATION_FAILED' ? 'authentication' : 'unknown';
                    infoEl.classList.add('d-none');
                    const aiWarn = document.getElementById('aiUnavailableWarning');
                    if (aiWarn) aiWarn.classList.add('d-none');
                    if (connectionWarning) {
                        connectionWarning.textContent = t('browse.ai.connection.' + key);
                        connectionWarning.hidden = false;
                    }
                    if (badge) {
                        badge.textContent = t('browse.ai.badge.connection.' + key);
                        badge.title = t('browse.ai.connection.' + key);
                        badge.className = key === 'unknown' ? 'badge bg-warning text-dark ms-auto me-2 fs-6'
                            : 'badge bg-danger ms-auto me-2 fs-6';
                    }
                    return;
                }
                if (connectionWarning) connectionWarning.hidden = true;

                if (status.available) {
                    const aiWarn = document.getElementById('aiUnavailableWarning');
                    if (aiWarn) aiWarn.classList.add('d-none');
                    if (isAdminMode()) {
                        infoEl.textContent = t('browse.ai.using', status.provider);
                        infoEl.classList.remove('d-none');
                    } else {
                        infoEl.classList.add('d-none');
                    }
                    if (badge) {
                        if (status.connectionStatus === 'REACHABLE') {
                            badge.textContent = t('browse.ai.badge.connection.reachable');
                            badge.title = t('browse.ai.connection.reachable');
                            badge.className = 'badge bg-success ms-auto me-2 fs-6';
                        } else if (status.limited) {
                            badge.textContent = t('browse.ai.badge.limited', status.provider);
                            badge.title = t('browse.ai.badge.limited.title', status.provider);
                            badge.className = 'badge bg-warning text-dark ms-auto me-2 fs-6';
                        } else if (isAdminMode()) {
                            badge.textContent = t('browse.ai.badge.provider', status.provider);
                            badge.title = t('browse.ai.badge.available.title', status.provider);
                            badge.className = 'badge bg-success ms-auto me-2 fs-6';
                        } else {
                            badge.textContent = t('browse.ai.badge.ready');
                            badge.title = t('browse.ai.badge.ready.title');
                            badge.className = 'badge bg-success ms-auto me-2 fs-6';
                        }
                    }
                } else {
                    // LOCAL_ONNX and MANUAL remain independent of cloud availability.
                    infoEl.classList.add('d-none');
                    const aiWarn = document.getElementById('aiUnavailableWarning');
                    if (aiWarn) aiWarn.classList.remove('d-none');
                    if (badge) {
                        badge.textContent = t('browse.ai.badge.unavailable');
                        badge.className = 'badge bg-danger ms-auto me-2 fs-6';
                        badge.title = t('browse.ai.badge.unavailable.title');
                    }
                    showStatus('warning', t('browse.ai.unavailable.detail'));
                }
            })
            .catch(() => {
                if (requestId !== aiStatusRequestId || (document.getElementById('providerSelect')?.value || '') !== selectedProvider) return;
                // If the status check fails, reset to a neutral unknown state.
                const aiWarn = document.getElementById('aiUnavailableWarning');
                if (aiWarn) aiWarn.classList.add('d-none');
                const connectionWarning = document.getElementById('aiConnectionWarning');
                if (connectionWarning) {
                    connectionWarning.textContent = t('browse.ai.badge.unknown.title');
                    connectionWarning.hidden = false;
                }
                const badge = document.getElementById('aiStatusBadge');
                if (badge) {
                    badge.textContent = t('browse.ai.badge.unknown');
                    badge.className = 'badge bg-warning text-dark ms-auto me-2 fs-6';
                    badge.title = t('browse.ai.badge.unknown.title');
                }
            });
    }

    // ── LLM Diagnostics ───────────────────────────────────────────────────────
    function loadDiagnostics() {
        if (!isAdminMode()) { return; }
        const content = document.getElementById('diagnosticsContent');
        if (!content) { return; }
        content.innerHTML = '<div class="text-muted">' + t('status.loading') + '</div>';
        const headers = { 'Accept': 'application/json' };
        window.TaxonomyReferenceApi.diagnostics(headers)
            .then(r => {
                if (r.status === 401) {
                    if (content) { content.innerHTML = '<div class="text-muted">' + t('browse.diagnostics.auth.required') + '</div>'; }
                    return null;
                }
                return r.json();
            })
            .then(d => {
                if (!d) { return; }
                console.log('[Taxonomy] Diagnostics:', d);
                const keyStatus = d.apiKeyConfigured
                    ? '<span class="diag-status-ok">&#9989; ' + t('browse.diagnostics.configured') + '</span>' +
                      (d.apiKeyPrefix ? ' (<code>' + escapeHtml(d.apiKeyPrefix) + '</code>)' : '')
                    : '<span class="diag-status-err">&#10060; ' + t('browse.diagnostics.not.configured') + '</span>';
                const lastCallHtml = d.lastCallTime
                    ? escapeHtml(d.lastCallTime) + ' — ' +
                      (d.lastCallSuccess
                          ? '<span class="diag-status-ok">&#9989; ' + t('browse.diagnostics.success') + '</span>'
                          : '<span class="diag-status-err">&#10060; ' + t('browse.diagnostics.failed.label') + '</span>')
                    : '<span class="text-muted">' + t('browse.diagnostics.no.calls') + '</span>';
                const lastErrorHtml = d.lastError
                    ? '<div class="mt-1 llm-log-error-detail"><strong>' + t('browse.diagnostics.last.error') + '</strong> ' +
                      escapeHtml(d.lastError) + '</div>'
                    : '';
                content.innerHTML =
                    '<table class="table table-sm table-borderless mb-0" style="font-size:0.9em;">' +
                    '<tr><td class="fw-semibold" style="width:140px">' + t('browse.diagnostics.provider') + '</td><td>' + escapeHtml(d.provider || '—') + '</td></tr>' +
                    '<tr><td class="fw-semibold">' + t('browse.diagnostics.api.key') + '</td><td>' + keyStatus + '</td></tr>' +
                    '<tr><td class="fw-semibold">' + t('browse.diagnostics.last.call') + '</td><td>' + lastCallHtml + '</td></tr>' +
                    '<tr><td class="fw-semibold">' + t('browse.diagnostics.stats') + '</td><td>' +
                        escapeHtml(String(d.totalCalls)) + ' total / ' +
                        '<span class="diag-status-ok">' + escapeHtml(String(d.successfulCalls)) + ' ok</span> / ' +
                        '<span class="diag-status-err">' + escapeHtml(String(d.failedCalls)) + ' failed</span>' +
                    '</td></tr>' +
                    '<tr><td class="fw-semibold">' + t('browse.diagnostics.server.time') + '</td><td>' + escapeHtml(d.serverTime || '—') + '</td></tr>' +
                    '</table>' +
                    lastErrorHtml;
            })
            .catch(err => {
                if (err?.code === 'ABORTED') return;
                console.error('[Taxonomy] Failed to load diagnostics', err);
                if (content) { content.innerHTML = '<div class="text-danger">' + t('browse.diagnostics.load.failed', escapeHtml(err.message)) + '</div>'; }
            });
    }

    var connectionTestGeneration = 0;
    function testLlmConnection() {
        const generation = ++connectionTestGeneration;
        const current = window.TaxonomyApiClient.captureContext();
        const btn = document.getElementById('testLlmConnection');
        if (btn) { btn.disabled = true; btn.textContent = t('browse.test.testing'); }
        const testText = 'Test connection: business process management';
        window.AnalysisApi.analyzeNode({parentCode:'BP', businessText:testText})
            .then(r => r.json())
            .then(result => {
                if (generation !== connectionTestGeneration || !current()) return;
                console.log('[Taxonomy] Test connection result:', result);
                if (result.error) {
                    showStatus('warning', t('browse.test.error', result.error));
                } else {
                    showStatus('success', t('browse.test.success', (result.provider || 'unknown provider')));
                }
                loadDiagnostics();
            })
            .catch(err => {
                if (generation !== connectionTestGeneration || !current() || err?.code === 'ABORTED') return;
                console.error('[Taxonomy] Test connection failed', err);
                showStatus('danger', t('browse.test.failed', err.message));
            })
            .finally(() => {
                if (btn && generation === connectionTestGeneration) { btn.disabled = false; btn.textContent = t('browse.test.btn'); }
            });
    }

    // ── Load taxonomy tree from API ───────────────────────────────────────────
    var LOADING_MSG = t('browse.loading.message');
    var startupPageActive = true;
    var startupRead = null;
    var proposalRead = null;
    var proposalSource = null;
    var startupRetry = null;
    var taxonomyLoading = false;
    var taxonomyLoaded = false;
    var startupMonitoring = false;

    var startupResumeTimer = null;

    function pausePageReads() {
        startupPageActive = false;
        clearTimeout(startupResumeTimer);
        startupRetry?.cancel();
        startupRead?.abort();
        proposalRead?.abort();
    }

    function resumePageReads() {
        if (startupPageActive) return;
        startupPageActive = true;
        if (taxonomyLoading) loadTaxonomy();
        else if (startupMonitoring) pollStartupStatus();
    }

    // Browsers can reject a fetch or its response body while leaving the page,
    // before pagehide. A cancelled navigation must restore the current inbox.
    window.addEventListener('beforeunload', function () {
        if (!startupPageActive) return;
        pausePageReads();
        startupResumeTimer = setTimeout(function () {
            resumePageReads();
            if (proposalRead && proposalRead.authorizationCurrent?.() !== false) {
                loadProposals(S.currentProposalFilter);
            }
        }, STARTUP_POLL_INTERVAL);
    });
    window.addEventListener('pagehide', pausePageReads);
    window.addEventListener('pageshow', function (event) {
        if (!event.persisted || startupPageActive) return;
        clearTimeout(startupResumeTimer);
        resumePageReads();
        loadProposals(S.currentProposalFilter);
    });

    function beginStartupRead() {
        if (startupRead) startupRead.abort();
        startupRead = new AbortController();
        return startupRead;
    }

    function currentStartupRead(controller) {
        return startupPageActive && startupRead === controller && !controller.signal.aborted;
    }

    /** Shows or hides the global startup banner and disables/enables interactive elements. */
    function setStartupBanner(show, statusText) {
        if (window.TaxonomyStartupProgress) {
            window.TaxonomyStartupProgress.render({initialized: !show, phaseMessage: statusText || ''});
            return;
        }
        var banner = document.getElementById('startupBanner');
        var statusSpan = document.getElementById('startupBannerStatus');
        var analyzeBtn = document.getElementById('analyzeBtn');
        if (banner) {
            banner.classList.toggle('d-none', !show);
        }
        if (statusSpan) {
            statusSpan.textContent = statusText || '';
        }
        if (analyzeBtn) {
            analyzeBtn.disabled = show;
            analyzeBtn.title = show
                ? t('browse.loading.wait')
                : t('browse.analyze.btn.title');
        }
    }

    function loadTaxonomy() {
        if (!startupPageActive || startupRetry.isStopped()) return;
        startupRetry.cancel();
        taxonomyLoading = true;
        taxonomyLoaded = false;
        setStartupBanner(true);
        var controller = beginStartupRead();
        window.TaxonomyReferenceApi.taxonomy(controller.signal)
            .then(function (r) {
                if (!currentStartupRead(controller)) return null;
                if (r.status === 503) {
                    // Taxonomy is still loading — show global banner and poll until ready
                    setStartupBanner(true);
                    document.getElementById('taxonomyTree').innerHTML =
                        '<div class="alert alert-info">' + LOADING_MSG + '</div>';
                    pollStartupStatus();
                    return null;
                }
                return r.json();
            })
            .then(function (data) {
                if (!currentStartupRead(controller) || !data) return; // 503 branch already handled
                taxonomyLoading = false;
                taxonomyLoaded = true;
                setStartupBanner(false);
                S.taxonomyData = data;
                window.TaxonomyAnalysisScope?.render(S.taxonomyData);
                populateTreeRootSelect(S.taxonomyData);
                renderView(S.taxonomyData, null);
                // Populate Graph Explorer node suggestions
                if (window.TaxonomyGraph) {
                    window.TaxonomyGraph.populateNodeSuggestions(S.taxonomyData);
                }
                // Optional vectors can still be building after full-text/catalogue readiness.
                // Keep their progress visible without holding the catalogue or analysis button.
                pollStartupStatus();
            })
            .catch(function (err) {
                if (!currentStartupRead(controller)) return;
                if (err.code !== 'ABORTED' && err.status !== 401 && err.status !== 403) {
                    var message = err.status === 409 && (err.detail || err.title)
                        || t('startup.ui.connectionRetry');
                    setStartupBanner(true, message);
                    document.getElementById('taxonomyTree').textContent = message;
                }
                pollStartupStatus({error: err});
            });
    }

    /** Polls measured catalogue/vector progress; terminal failures remain visible. */
    function pollStartupStatus(options) {
        if (!startupPageActive) return;
        startupRetry.schedule(options);
        startupMonitoring = !startupRetry.isStopped();
        if (!startupMonitoring) taxonomyLoading = false;
    }

    function readStartupStatus() {
        if (!startupPageActive) return;
        var controller = beginStartupRead();
        window.TaxonomyReferenceApi.startup(controller.signal)
            .then(function (r) { return currentStartupRead(controller) ? r.json() : null; })
            .then(function (s) {
                if (!currentStartupRead(controller)) return;
                var presentation = s?.initialized && !taxonomyLoaded ? null
                    : window.TaxonomyStartupProgress?.render(s || {initialized: false});
                if (s?.phase === 'FAILED') {
                    startupMonitoring = false;
                    taxonomyLoading = false;
                    document.getElementById('taxonomyTree').textContent = t('startup.ui.failedHelp');
                    return;
                }
                if (s?.initialized) {
                    if (!taxonomyLoaded) {
                        loadTaxonomy();
                    } else if (presentation?.pending) {
                        pollStartupStatus();
                    } else {
                        startupMonitoring = false;
                    }
                } else {
                    var statusMsg = s?.phaseMessage ? ' — ' + s.phaseMessage
                        : (s?.status ? ' (status: ' + s.status + ')' : '');
                    if (!presentation) setStartupBanner(true, statusMsg.trim());
                    document.getElementById('taxonomyTree').textContent = LOADING_MSG + statusMsg;
                    pollStartupStatus();
                }
            })
            .catch(function (error) {
                if (currentStartupRead(controller)) pollStartupStatus({error: error});
            });
    }

    function populateTreeRootSelect(data) {
        const sel = document.getElementById('treeRootSelect');
        if (!sel || !data || data.length === 0) { return; }
        sel.innerHTML = '';
        data.forEach(function (root) {
            const opt = document.createElement('option');
            opt.value = root.code;
            opt.textContent = root.name || root.code;
            sel.appendChild(opt);
        });
        // Ensure currentTreeRoot is valid; if not, default to first root
        if (data.some(r => r.code === S.currentTreeRoot)) {
            sel.value = S.currentTreeRoot;
        } else {
            S.currentTreeRoot = data[0].code;
            sel.value = S.currentTreeRoot;
        }
    }

    // ── View switching ────────────────────────────────────────────────────────
    function switchView(view) {
        if (view !== S.currentView) {
            const container = document.getElementById('taxonomyTree');
            if (container) {
                // Save the outgoing diagram before resetting the shared scroll area.
                // A previously visited diagram restores its own position during render.
                window.TaxonomyViews?.prepareDiagramContext?.(container, {
                    analysisKey: diagramContextGeneration, view: S.currentView, treeRoot: S.currentTreeRoot
                });
                const viewport = container.closest('.taxonomy-browser-body');
                if (viewport) { viewport.scrollTop = 0; viewport.scrollLeft = 0; }
            }
        }
        S.currentView = view;

        // Update button active states
        const viewIds = { list: 'viewList', tabs: 'viewTabs', sunburst: 'viewSunburst', tree: 'viewTree', decision: 'viewDecision', summary: 'viewSummary' };
        Object.entries(viewIds).forEach(([v, id]) => {
            const btn = document.getElementById(id);
            if (!btn) { return; }
            btn.classList.toggle('btn-primary', v === view);
            btn.classList.toggle('btn-outline-secondary', v !== view);
            btn.setAttribute('aria-pressed', String(v === view));
        });

        // Show/hide Expand All / Collapse All only for list & tabs views
        const ecGroup = document.getElementById('expandCollapseGroup');
        if (ecGroup) {
            ecGroup.style.display = (view === 'list' || view === 'tabs') ? '' : 'none';
        }

        // Show taxonomy root selector only in tree view
        const treeRootGroup = document.getElementById('treeRootGroup');
        if (treeRootGroup) {
            treeRootGroup.style.display = (view === 'tree') ? '' : 'none';
        }

        renderView(S.taxonomyData, S.currentScores);
    }

    // ── Master render dispatcher ──────────────────────────────────────────────
    // Metadata-only refresh must not rebuild a live diagram or disturb its reading context.
    function refreshAnalysisDuration() {
        var durationDisplay = document.getElementById('analysisDurationDisplay');
        if (durationDisplay) {
            var duration = S.lastAnalysisDurationMillis;
            var known = Number.isSafeInteger(duration) && duration >= 0;
            durationDisplay.hidden = !known && !S.lastAnalyzedText;
            durationDisplay.textContent = t('analysis.duration.label') + ': ' + (known
                ? Math.floor(duration / 60000) + ' min ' + String(Math.floor(duration / 1000) % 60).padStart(2, '0') + ' s'
                : t('analysis.duration.unknown'));
        }
    }

    // A reviewed relation report belongs to the entity/version in which it was accepted.
    // Keep its evidence intact, but do not make it actionable for another requirement.
    function decisionEntity() {
        const entity = window.TaxonomyAppChrome?.getContext?.();
        return JSON.stringify([entity?.project?.id, entity?.requirement?.id, entity?.requirement?.versionId,
            entity?.source?.snapshotId, entity?.source?.requirementVersionId]);
    }

    function decisionEvidence() {
        return S.currentRelationSearchReport ?? S.currentArchView?.relationSearchReport
            ?? (Number.isInteger(S.currentCandidateCohortSize) ? S.currentNodeAssessments : null);
    }

    let presentedDecisionEntity = decisionEntity();
    let boundDecisionEntity = presentedDecisionEntity;
    let boundDecisionEvidence = decisionEvidence();
    function decisionContextStale() {
        const evidence = decisionEvidence();
        if (evidence !== boundDecisionEvidence) {
            boundDecisionEvidence = evidence;
            boundDecisionEntity = presentedDecisionEntity;
        }
        return Boolean(evidence && boundDecisionEntity !== decisionEntity());
    }

    function refreshDecisionValidity() {
        const warning = document.getElementById('decisionTreeStale');
        const tree = document.getElementById('taxonomyTree');
        if (!warning || !tree) return;
        const contextStale = decisionContextStale();
        const stale = S.currentView === 'decision' && (contextStale
            || window.__TaxonomyAnalysisSessionContext?.isStale?.() === true);
        warning.textContent = t(contextStale ? 'views.review.context.stale' : 'views.review.stale');
        warning.hidden = !stale;
        tree.inert = stale;
        if (stale) document.getElementById('decisionReasonDialog')?.close();
    }

    function resetDiagramContext() {
        diagramContextGeneration++;
        document.getElementById('decisionReasonDialog')?.close();
    }

    function isRelevanceFilterActive() {
        const filter = document.getElementById('diagramRelevanceFilter');
        return !!filter && filter.value !== 'all';
    }

    function responsibilityViewVisible() {
        return !document.getElementById('leftPanel')?.classList?.contains('d-none');
    }

    var responsibilityFrame = null;
    function refreshResponsibilities() {
        if (!window.TaxonomyResponsibilityDisplay || !responsibilityViewVisible() || responsibilityFrame !== null) return;
        responsibilityFrame = requestAnimationFrame(function () {
            responsibilityFrame = null;
            if (responsibilityViewVisible()) renderView(S.taxonomyData, S.currentScores);
        });
    }
    document.addEventListener('taxonomy:responsibility-display-changed', refreshResponsibilities);
    document.addEventListener('taxonomy:page-activated', refreshResponsibilities);
    document.addEventListener('taxonomy:entity-context-changed', function () {
        // Bind any retained report to the previous entity before advancing the context.
        decisionContextStale();
        presentedDecisionEntity = decisionEntity();
        refreshDecisionValidity();
        if (window.TaxonomyResponsibilityDisplay?.enabled() || S.currentModelBinding) refreshResponsibilities();
    });

    function renderResponsibilitySummary(display, data, scores) {
        const summary = document.getElementById('taxonomyResponsibilitySummary');
        if (!summary) return;
        const units = [...display.matched(data, scores).values()].sort((a, b) => a.name.localeCompare(b.name));
        summary.hidden = !units.length;
        summary.replaceChildren();
        if (!units.length) return;
        const heading = document.createElement('h2');
        heading.className = 'h6 mb-1';
        heading.textContent = t('responsibility.affected');
        const list = document.createElement('ul');
        list.className = 'list-unstyled d-flex flex-wrap gap-2 mb-0';
        for (const unit of units) {
            const item = document.createElement('li');
            item.className = 'taxonomy-responsibility-label';
            item.textContent = t('responsibility.affected.count', unit.name, unit.count);
            item.style.setProperty('--responsible-unit-color', unit.color);
            list.append(item);
        }
        summary.append(heading, list);
    }

    function renderView(data, scores) {
        refreshAnalysisDuration();
        refreshDecisionValidity();
        if (!data || data.length === 0) { return; }
        const container = document.getElementById('taxonomyTree');
        const focused = document.activeElement;
        const focusedCode = container.contains(focused) && focused.getAttribute('role') === 'treeitem'
            ? focused.dataset.code : null;
        window.TaxonomyViews?.prepareDiagramContext?.(container, {
            analysisKey: diagramContextGeneration, view: S.currentView, treeRoot: S.currentTreeRoot
        });
        container.removeAttribute('data-view-rendered');
        const filter = document.getElementById('diagramRelevanceFilter');
        const review = S.currentView === 'decision' && window.TaxonomyDecisionReviewTree?.current(S);
        const reviewFilter = document.getElementById('decisionReviewFilter');
        const reviewGroup = document.getElementById('decisionReviewFilterGroup');
        if (reviewGroup) reviewGroup.hidden = !review;
        const relevanceGroup = document.getElementById('diagramRelevanceFilterGroup');
        if (relevanceGroup) relevanceGroup.hidden = Boolean(review);
        const reviewProjection = review && window.TaxonomyDecisionReviewTree.project(data, review, reviewFilter?.value);
        let diagramData = data;
        if (window.TaxonomyViews) {
            // Select the original taxonomy before projecting; an empty root must not switch to another taxonomy.
            if (S.currentView === 'tree') diagramData = [data.find(r => r.code === S.currentTreeRoot) || data[0]];
            diagramData = reviewProjection ? reviewProjection.nodes
                : window.TaxonomyViews.filterRelevance(diagramData, scores, S.currentScoreDetails, filter ? filter.value : 'all', S.currentView === 'decision');
        }
        const responsibilities = window.TaxonomyResponsibilityDisplay;
        if (responsibilities && responsibilityViewVisible()) {
            responsibilities.bindAnalysis(Boolean(S.currentModelBinding && scores && Object.keys(scores).length));
            renderResponsibilitySummary(responsibilities, data, scores);
            const control = document.getElementById('taxonomyResponsibilityControl');
            if (control) {
                const diagramControls = diagramData.length > 0 && ['sunburst', 'tree', 'decision'].includes(S.currentView);
                if (!control.firstChild && !diagramControls) control.appendChild(responsibilities.control());
                control.hidden = diagramControls;
            }
        }
        if (diagramData.length === 0 && !reviewProjection) {
            cleanupD3(container);
            container.innerHTML = '<p class="text-muted p-3" role="status">' + t('view.relevance.empty') + '</p>';
            window.TaxonomyViews?.restoreDiagramControlFocus?.(container);
            container.setAttribute('data-view-rendered', S.currentView);
        } else {
        switch (S.currentView) {
            case 'list':
                renderTree(diagramData, scores);
                if (scores) {
                    materializeScoredPaths(scores);
                    SC().expandMatched(scores);
                }
                document.getElementById('taxonomyTree').setAttribute('data-view-rendered', 'list');
                break;
            case 'tabs':
                renderTabsView(diagramData, scores);
                if (scores) {
                    materializeScoredPaths(scores);
                    SC().expandMatched(scores);
                }
                document.getElementById('taxonomyTree').setAttribute('data-view-rendered', 'tabs');
                break;
            case 'sunburst':
                if (window.TaxonomyViews) {
                    window.TaxonomyViews.renderSunburst(
                        container, diagramData, scores, data);
                }
                break;
            case 'tree':
                if (window.TaxonomyViews) {
                    const treeRoot = diagramData[0];
                    const canUseCanvas = window.TaxonomyViews.countNodes
                        && window.TaxonomyViews.renderTreeCanvas
                        && window.TaxonomyViews.countNodes(treeRoot) > 500;
                    if (canUseCanvas) {
                        window.TaxonomyViews.renderTreeCanvas(container, diagramData, scores);
                    } else {
                        window.TaxonomyViews.renderTreeDiagram(container, diagramData, scores);
                    }
                }
                break;
            case 'decision':
                if (window.TaxonomyViews) {
                    window.TaxonomyViews.renderDecisionMap(
                        container, diagramData, scores, reviewProjection);
                }
                break;
            case 'summary':
                cleanupD3(container);
                SC().renderSummaryView(diagramData, scores);
                document.getElementById('taxonomyTree').setAttribute('data-view-rendered', 'summary');
                break;
        }
        }
        // Deferred page/draft refreshes replace rows while the user can already be navigating them.
        if (focusedCode) {
            const replacement = treeItemForNode(findRenderedNode(focusedCode));
            if (replacement?.getAttribute('role') === 'treeitem' && isVisibleTreeElement(replacement)) {
                replacement.focus({preventScroll: true});
            }
        }
        document.dispatchEvent(new CustomEvent('taxonomy:view-rendered', {
            detail: { view: S.currentView }
        }));
        updateExportGroupVisibility();
    }

    // ── Export group visibility ───────────────────────────────────────────────
    function updateExportGroupVisibility() {
        const exportGroup = document.getElementById('exportGroup');
        const exportHint = document.getElementById('exportHint');
        if (!exportGroup) { return; }
        const hasScores = S.currentScores && Object.values(S.currentScores)
            .some(v => typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= 100);
        const hasAssessments = Object.values(S.currentNodeAssessments || {})
            .some(claims => Array.isArray(claims) && claims.length > 0);
        const hasEvidence = Boolean(hasScores || hasAssessments || S.currentRequirementEvidence || S.currentFunctionalDesign || window.TaxonomyDecisionReviewTree?.current(S));
        exportGroup.style.display = hasEvidence ? '' : 'none';
        if (exportHint) {
            exportHint.classList.toggle('d-none', hasEvidence);
        }
        // These formats carry numeric/legacy content; evidence-only reports use HTML, Word or JSON.
        ['exportCsv', 'exportReportMd'].forEach(function (id) {
            const button = document.getElementById(id);
            if (button) button.disabled = !hasScores || Boolean(window.__TaxonomyAnalysisSessionContext?.isStale?.());
        });
        // Share scores with other modules (e.g. taxonomy-analysis.js)
        window._taxonomyCurrentScores = S.currentScores;
    }

    // ── Export handler ────────────────────────────────────────────────────────
    function treeExportData() {
        const review = S.currentView === 'decision' && window.TaxonomyDecisionReviewTree?.current(S);
        return review ? window.TaxonomyDecisionReviewTree.project(S.taxonomyData, review,
            document.getElementById('decisionReviewFilter')?.value).nodes : S.taxonomyData;
    }

    function handleExport(btnId) {
        if (decisionContextStale()) {
            showStatus('warning', t('views.review.context.stale'));
            return;
        }
        if (btnId === 'exportCsv') {
            if (window.TaxonomyExport) {
                window.TaxonomyExport.exportCsv(S.currentScores, S.taxonomyData);
            }
            return;
        }
        if (btnId === 'exportPdf') {
            if (window.TaxonomyExport && window.TaxonomyExport.exportPdf) {
                window.TaxonomyExport.exportPdf();
            } else {
                window.print();
            }
            return;
        }
        if (btnId === 'exportSvg') {
            if (window.TaxonomyExport) {
                window.TaxonomyExport.exportSvg();
            }
            return;
        }
        if (btnId === 'exportPng') {
            if (window.TaxonomyExport) {
                window.TaxonomyExport.exportPng();
            }
            return;
        }
        if (btnId === 'exportVisio') {
            if (window.TaxonomyExport) {
                var bt = document.getElementById('businessText');
                window.TaxonomyExport.exportVisio(bt ? bt.value : '');
            }
            return;
        }
        if (btnId === 'exportArchiMate') {
            if (window.TaxonomyExport) {
                var bt = document.getElementById('businessText');
                window.TaxonomyExport.exportArchiMate(bt ? bt.value : '');
            }
            return;
        }
        if (btnId === 'exportJson') {
            if (window.TaxonomyExport) {
                var bt = document.getElementById('businessText');
                var recordedProvider = S.lastAnalysisProvider === 'IMPORTED' ? null : S.lastAnalysisProvider;
                window.TaxonomyExport.exportJson(S.currentScores, S.currentReasons, bt ? bt.value : '', recordedProvider);
            }
            return;
        }
        if (btnId === 'exportMermaid') {
            if (window.TaxonomyExport) {
                var bt = document.getElementById('businessText');
                window.TaxonomyExport.exportMermaid(bt ? bt.value : '');
            }
            return;
        }
        if (btnId === 'exportStructurizr') {
            if (window.TaxonomyExport) {
                var bt = document.getElementById('businessText');
                window.TaxonomyExport.exportStructurizrDsl(bt ? bt.value : '');
            }
            return;
        }
        if (btnId === 'exportDot') {
            if (window.TaxonomyExport) {
                window.TaxonomyExport.exportDot(S.currentScores, treeExportData());
            }
            return;
        }
        if (btnId === 'exportMermaidTree') {
            if (window.TaxonomyExport) {
                window.TaxonomyExport.exportMermaidTree(S.currentScores, treeExportData());
            }
            return;
        }
        if (btnId === 'exportDecisionReportDocx') {
            var decisionTextElement = document.getElementById('businessText');
            var decisionText = S.lastAnalyzedText ?? (decisionTextElement ? decisionTextElement.value : '');
            var selectedProvider = document.getElementById('providerSelect');
            var decisionProvider = S.lastAnalysisProvider
                || (selectedProvider ? selectedProvider.value : '')
                || 'unknown';
            var request = {
                scores: S.currentScores,
                rawScores: S.currentRawScores || {},
                effectiveScores: S.currentEffectiveScores || S.currentScores || {},
                scoreDetails: S.currentScoreDetails || {},
                productSuitabilityScores: S.currentProductSuitabilityScores || {},
                scoreSemanticsVersion: S.scoreSemanticsVersion || 0,
                requirementEvidence: S.currentRequirementEvidence || null,
                siblingAssessmentReviews: S.currentSiblingAssessmentReviews || [],
                reasons: S.currentReasons || {}, nodeAssessments: S.currentNodeAssessments || {},
                businessText: decisionText,
                provider: decisionProvider,
                analysisStatus: S.lastAnalysisStatus || 'UNKNOWN',
                analysisDurationMillis: S.lastAnalysisDurationMillis,
                analysisCoverage: S.analysisCoverage || null,
                analysisScope: S.lastAnalysisScope || null,
                analysisReasonLength: S.lastAnalysisReasonLength || null,
                analysisLanguage: S.lastAnalysisLanguage || null,
                discrepancies: S.currentDiscrepancies || [],
                productCoverageGaps: S.currentProductCoverageGaps || [],
                language: window.TaxonomyI18n
                    ? window.TaxonomyI18n.getLocale() : document.documentElement.lang
            };
            const review = window.TaxonomyDecisionReviewTree?.current(S);
            if (review) {
                request.candidateCohortSize = review.candidateCohortSize ?? null;
                request.relationSearchReport = review.relationSearchReport ?? review.architectureView?.relationSearchReport ?? null;
            }
            var frozenRequest = JSON.parse(JSON.stringify(request));
            var reportModel = S.currentModelBinding ? JSON.parse(JSON.stringify(S.currentModelBinding)) : null;
            var exportContext = window.TaxonomyApiClient.captureContext();
            async function requestReport(selection) {
                var scope = await window.TaxonomyArchitectureWorkspace.analysisScope();
                if (!exportContext() || !scope?.repositoryId || !scope.branch || scope.workspaceId === undefined) {
                    throw new Error(t('sourceLens.unavailable'));
                }
                var query = new URLSearchParams({repositoryId:scope.repositoryId, workspaceId:scope.workspaceId, branch:scope.branch});
                return window.TaxonomyApiClient.requestBlob('/api/decision-report/' + selection.format + '?' + query, {
                    method: 'POST', headers: {'Content-Type': 'application/json'},
                    body: JSON.stringify(Object.assign({}, frozenRequest, {exportOptions: selection.options, language: selection.language,
                        modelBinding: selection.options.showResponsibilities && reportModel ? reportModel : undefined}))
                }, { signal: selection.signal, pinnedWorkspaceId: scope.workspaceId,
                    timeoutMillis: selection.timeoutMillis });
            }
            window.TaxonomyDecisionExport.open({
                source: decisionText,
                language: request.language,
                roots: (S.taxonomyData || []).map(function (root) { return {code: root.code, title: root.name || root.nameEn || root.code}; }),
                analysisScope: S.lastAnalysisScope,
                analysisLanguage: S.lastAnalysisLanguage,
                selectedRoots: S.currentView === 'tree' ? [S.currentTreeRoot] : [],
                requestReport: requestReport,
                submit: async function (selection) {
                    var report = await requestReport(selection);
                    await window.TaxonomyDecisionExport.download(report.response, selection.format, null, selection.signal, report.blob, selection.descriptor);
                }
            });
            return;
        }
        var reportFormats = { exportReportMd: 'markdown', exportReportHtml: 'html', exportReportDocx: 'docx',
            exportReportCsv: 'csv', exportReportExcel: 'xlsx' };
        if (Object.prototype.hasOwnProperty.call(reportFormats, btnId)) {
            var format = reportFormats[btnId];
            var ext = format === 'markdown' ? '.md' : '.' + format;
            var bt = document.getElementById('businessText');
            var businessText = S.lastAnalyzedText ?? (bt ? bt.value : '');
            var session = window.__TaxonomyAnalysisSessionContext;
            var reference = session?.matchesAnalysisReference?.() ? session.runtime.analysisReference : null;
            var reportRequest = reference ? { analysisReference: reference } : {
                scores: S.currentScores, businessText: businessText, minScore: 20,
                requirementEvidence: S.currentRequirementEvidence || null,
                functionalDesign: S.currentFunctionalDesign || null,
                siblingAssessmentReviews: S.currentSiblingAssessmentReviews || [],
                reasons: S.currentReasons || {}, nodeAssessments: S.currentNodeAssessments || {}, analysisLanguage: S.lastAnalysisLanguage || null
            };
            reportRequest.language = window.TaxonomyContentLanguage?.documentLanguage(S.lastAnalysisLanguage);
            window.ExportApi.report(format, reportRequest, reference ? {pinnedWorkspaceId:reference.workspaceId} : {})
            .then(function (resp) {
                if (!resp.ok) return resp.json().catch(function () { return {}; }).then(function (problem) {
                    throw new Error(problem.detail || problem.message || 'Report generation failed (HTTP ' + resp.status + ')');
                });
                return resp.blob();
            })
            .then(function (blob) {
                var url = URL.createObjectURL(blob);
                var a = document.createElement('a');
                a.href = url;
                a.download = 'architecture-report' + ext;
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
                URL.revokeObjectURL(url);
            })
            .catch(function (err) {
                if (err?.code === 'ABORTED') return; alert(t('browse.report.export.failed', err.message)); });
            return;
        }
    }

    // Retain one explicit evidence snapshot while the user reads it. No provider call is made.
    function showNodeActions(node, actions, trigger) {
        const previous = document.getElementById('taxonomyActionsDialog');
        if (previous) previous.close();
        const origin = actions.parentElement;
        const dialog = document.createElement('dialog');
        dialog.id = 'taxonomyActionsDialog';
        dialog.className = 'tax-reason-dialog tax-actions-dialog';
        dialog.setAttribute('aria-labelledby', 'taxonomyActionsTitle');
        const heading = document.createElement('h2');
        heading.id = 'taxonomyActionsTitle';
        heading.className = 'h5';
        heading.textContent = node.code + ' — ' + node.name;
        const close = document.createElement('button');
        close.type = 'button';
        close.className = 'btn btn-sm btn-outline-secondary';
        close.textContent = t('browse.reason.close');
        close.addEventListener('click', function () { dialog.close(); });
        const header = document.createElement('div');
        header.className = 'tax-reason-dialog-head';
        header.append(heading, close);
        actions.hidden = false;
        dialog.append(header, actions);
        // Close the native modal before a chosen action opens its own dialog or view.
        dialog.addEventListener('click', function (event) {
            const action = event.target.closest('button');
            if (action && actions.contains(action) && !action.disabled) dialog.close('action');
        }, true);
        dialog.addEventListener('close', function () {
            actions.hidden = true;
            if (origin && origin.isConnected) origin.appendChild(actions);
            dialog.remove();
            if (dialog.returnValue !== 'action' && trigger.isConnected) trigger.focus();
        }, { once: true });
        document.body.appendChild(dialog);
        dialog.showModal();
    }

    function showNodeReason(node, reason, trigger) {
        var previous = document.getElementById('taxonomyReasonDialog');
        if (previous) previous.remove();
        var dialog = document.createElement('dialog');
        dialog.id = 'taxonomyReasonDialog'; dialog.className = 'tax-reason-dialog';
        dialog.setAttribute('aria-labelledby', 'taxonomyReasonTitle');
        var heading = document.createElement('div'); heading.className = 'tax-reason-heading';
        var title = document.createElement('h2'); title.id = 'taxonomyReasonTitle';
        title.textContent = node.code + ' — ' + (node.name || node.nameEn || node.code);
        var close = document.createElement('button'); close.type = 'button';
        close.className = 'btn btn-sm btn-outline-secondary';
        close.textContent = t('browse.reason.close');
        close.addEventListener('click', function () { dialog.close(); });
        var content = document.createElement('p'); content.className = 'tax-reason-text';
        content.textContent = reason;
        heading.append(title, close); dialog.append(heading, content);
        dialog.addEventListener('close', function () {
            dialog.remove();
            if (trigger.isConnected) trigger.focus();
        }, { once: true });
        document.body.append(dialog); dialog.showModal();
    }

    // ── Render tree (list view) ───────────────────────────────────────────────
    function renderTree(nodes, scores) {
        const container = document.getElementById('taxonomyTree');
        cleanupD3(container);
        container.innerHTML = '';
        const hasContainers = nodes.some(window.TaxonomyUtils.isTaxonomyContainer);
        container.setAttribute('role', hasContainers ? 'region' : 'tree');
        nodes.forEach(node => container.appendChild(hasContainers && !window.TaxonomyUtils.isTaxonomyContainer(node)
            ? buildOriginalTree(node, scores) : buildNodeEl(node, scores)));
        initTreeKeyboardNavigation(container);
    }

    function buildOriginalTree(node, scores, labelledBy) {
        const tree = document.createElement('div');
        tree.className = 'tax-content-tree';
        tree.setAttribute('role', 'tree');
        if (labelledBy) {
            tree.setAttribute('aria-labelledby', labelledBy);
        } else {
            tree.setAttribute('aria-label', node.code + ' ' + (node.name || node.nameEn || ''));
        }
        tree.appendChild(buildNodeEl(node, scores));
        return tree;
    }

    function isVisibleTreeElement(element) {
        if (!element || !element.isConnected) return false;
        for (var parent = element; parent; parent = parent.parentElement) {
            if (parent.hidden || (parent.style && parent.style.display === 'none')) return false;
            if (parent.classList && parent.classList.contains('tab-pane') && !parent.classList.contains('active')) return false;
        }
        return true;
    }

    function treeItemForNode(wrapper) {
        return wrapper && wrapper.querySelector(':scope > .tax-node-header[role="treeitem"]');
    }

    function parentTreeItem(item) {
        const wrapper = item && item.closest('.tax-node');
        const parent = wrapper && wrapper.parentElement && wrapper.parentElement.closest('.tax-node');
        const candidate = treeItemForNode(parent);
        return candidate && candidate.closest('[role="tree"]') === item.closest('[role="tree"]') ? candidate : null;
    }

    // Each actual tree owns its one roving tab stop. Area headings are outside
    // these widgets, so their native buttons keep their independent tab behavior.
    function syncTreeTabStops(container) {
        // A bulk reading action synchronizes once after all branches and focus settle.
        if (!container || materializationBatchDepth > 0) return;
        var trees = Array.from(container.querySelectorAll('[role="tree"]'));
        if (container.getAttribute('role') === 'tree') trees.unshift(container);
        trees.forEach(function (tree) {
            var items = Array.from(tree.querySelectorAll('[role="treeitem"]')).filter(function (item) {
                return item.closest('[role="tree"]') === tree;
            });
            var visibleItems = items.filter(isVisibleTreeElement);
            var focused = document.activeElement && document.activeElement.closest
                ? document.activeElement.closest('[role="treeitem"]') : null;
            var candidate = items.indexOf(focused) >= 0 ? focused
                : items.find(function (item) { return item.getAttribute('tabindex') === '0'; });
            while (candidate && visibleItems.indexOf(candidate) < 0) {
                candidate = parentTreeItem(candidate);
            }
            var selected = candidate || visibleItems[0];
            items.forEach(function (item) {
                var tabIndex = item === selected ? '0' : '-1';
                if (item.getAttribute('tabindex') !== tabIndex) item.setAttribute('tabindex', tabIndex);
            });
        });
    }

    // ── Keyboard navigation for treeview (WCAG 2.1.1, 2.4.3) ─────────────────
    function initTreeKeyboardNavigation(tree) {
        if (!tree) return;
        // Renders replace the content, while the shared tree keeps its one listener.
        syncTreeTabStops(tree);
        if (tree._taxonomyKeyboardBound) return;
        tree._taxonomyKeyboardBound = true;
        function selectGraphNode(event) {
            var item = event.target.closest?.('.tax-node, .tax-container');
            if (item && tree.contains(item)) {
                window.TaxonomyGraph?.selectNode?.(item.dataset.code || item.dataset.taxonomyContainer);
            }
        }
        tree.addEventListener('click', selectGraphNode);
        tree.addEventListener('focusin', function (event) { syncTreeTabStops(tree); selectGraphNode(event); });
        tree.addEventListener('shown.bs.tab', function () { syncTreeTabStops(tree); });
        tree.addEventListener('keydown', function (e) {
            var current = document.activeElement;
            if (!current || current.getAttribute('role') !== 'treeitem') return;
            var widget = current.closest('[role="tree"]');
            if (!widget) return;
            var allItems = Array.from(widget.querySelectorAll('[role="treeitem"]')).filter(function (el) {
                return el.closest('[role="tree"]') === widget && isVisibleTreeElement(el);
            });
            var idx = allItems.indexOf(current);
            if (idx < 0) return;
            var wrapper = current.closest('.tax-node');

            switch (e.key) {
                case 'ArrowDown':
                    e.preventDefault();
                    if (idx < allItems.length - 1) allItems[idx + 1].focus();
                    break;
                case 'ArrowUp':
                    e.preventDefault();
                    if (idx > 0) allItems[idx - 1].focus();
                    break;
                case 'ArrowRight':
                    e.preventDefault();
                    if (current.getAttribute('aria-expanded') === 'false') {
                        var toggle = current.querySelector(':scope > .tax-toggle');
                        if (toggle) { toggle.click(); }
                    } else {
                        var firstChild = wrapper.querySelector(':scope > .tax-children > .tax-node > .tax-node-header[role="treeitem"]');
                        if (firstChild) firstChild.focus();
                    }
                    break;
                case 'ArrowLeft':
                    e.preventDefault();
                    if (current.getAttribute('aria-expanded') === 'true') {
                        var collapseToggle = current.querySelector(':scope > .tax-toggle');
                        if (collapseToggle) { collapseToggle.click(); }
                    } else {
                        var parent = parentTreeItem(current);
                        if (parent) parent.focus();
                    }
                    break;
                case 'Enter':
                case ' ':
                    e.preventDefault();
                    current.click();
                    break;
                case 'Home':
                    e.preventDefault();
                    if (allItems.length > 0) allItems[0].focus();
                    break;
                case 'End':
                    e.preventDefault();
                    if (allItems.length > 0) allItems[allItems.length - 1].focus();
                    break;
            }
        });
    }

    // ── Render tabbed list view ────────────────────────────────────────────────
    function renderTabsView(data, scores) {
        const container = document.getElementById('taxonomyTree');
        const previousTab = container.querySelector('#taxonomyTabsNav .nav-link.active');
        if (previousTab) { S.activeTaxonomyTab = previousTab.dataset.taxonomyRoot; }
        const selectedRoot = data.some(root => root.code === S.activeTaxonomyTab)
            ? S.activeTaxonomyTab : data[0].code;
        S.activeTaxonomyTab = selectedRoot;
        cleanupD3(container);
        container.innerHTML = '';
        container.setAttribute('role', 'region');

        const navUl = document.createElement('ul');
        navUl.className = 'nav nav-tabs tax-tabs mb-2';
        navUl.id = 'taxonomyTabsNav';
        navUl.setAttribute('role', 'tablist');

        const tabContent = document.createElement('div');
        tabContent.className = 'tab-content';

        data.forEach(rootNode => {
            const paneId = 'tax-pane-' + rootNode.code;
            const tabId  = 'tax-tab-'  + rootNode.code;
            const isFirst = rootNode.code === selectedRoot;

            // Tab button
            const li = document.createElement('li');
            li.className = 'nav-item';
            li.setAttribute('role', 'presentation');

            const btn = document.createElement('button');
            btn.id = tabId;
            btn.dataset.taxonomyRoot = rootNode.code;
            btn.className = 'nav-link' + (isFirst ? ' active' : '');
            btn.setAttribute('data-bs-toggle', 'tab');
            btn.setAttribute('data-bs-target', '#' + paneId);
            btn.setAttribute('type', 'button');
            btn.setAttribute('role', 'tab');
            btn.setAttribute('aria-controls', paneId);
            btn.setAttribute('aria-selected', isFirst ? 'true' : 'false');
            btn.textContent = rootNode.code + ' ' + rootNode.name;

            // Green underline when scored
            if (window.TaxonomyMatchScale.positive(scores?.[rootNode.code])) {
                btn.style.borderBottom = '3px solid ' + window.TaxonomyMatchScale.background(scores[rootNode.code]);
            }

            li.appendChild(btn);
            navUl.appendChild(li);

            // Containers remain headings; original top-level entries remain treeitems.
            const pane = document.createElement('div');
            pane.id = paneId;
            pane.className = 'tab-pane fade' + (isFirst ? ' show active' : '');
            pane.setAttribute('role', 'tabpanel');
            pane.setAttribute('aria-labelledby', tabId);

            pane.appendChild(window.TaxonomyUtils.isTaxonomyContainer(rootNode)
                ? buildNodeEl(rootNode, scores) : buildOriginalTree(rootNode, scores, tabId));
            tabContent.appendChild(pane);
        });

        container.appendChild(navUl);
        container.appendChild(tabContent);
        initTreeKeyboardNavigation(container);

        navUl.addEventListener('shown.bs.tab', function (event) {
            if (event.target.dataset.taxonomyRoot) {
                S.activeTaxonomyTab = event.target.dataset.taxonomyRoot;
            }
        });
        // Fallback tab switching – works even when Bootstrap JS is not available
        navUl.addEventListener('click', function (e) {
            const clickedBtn = e.target.closest('[data-bs-toggle="tab"]');
            if (!clickedBtn) { return; }
            e.preventDefault();
            S.activeTaxonomyTab = clickedBtn.dataset.taxonomyRoot;
            navUl.querySelectorAll('.nav-link').forEach(b => {
                b.classList.remove('active');
                b.setAttribute('aria-selected', 'false');
            });
            tabContent.querySelectorAll('.tab-pane').forEach(p => p.classList.remove('show', 'active'));
            clickedBtn.classList.add('active');
            clickedBtn.setAttribute('aria-selected', 'true');
            const targetPane = tabContent.querySelector(clickedBtn.getAttribute('data-bs-target'));
            if (targetPane) { targetPane.classList.add('show', 'active'); }
            syncTreeTabStops(container);
            if (tabContent.contains(document.activeElement) && !isVisibleTreeElement(document.activeElement)) {
                clickedBtn.focus();
            }
        });
    }

    // ── Cleanup D3 resize observers ───────────────────────────────────────────
    function cleanupD3(container) {
        if (container._taxObserver) {
            container._taxObserver.disconnect();
            container._taxObserver = null;
        }
        delete container._canvasRenderer;
        delete container._canvasData;
        delete container._canvasScores;
    }

    // ── Incremental tree materialization ─────────────────────────────────────
    // Collapsed descendants are represented by their source node, not thousands
    // of hidden DOM elements. A subtree is materialized only when the user opens
    // it or a scored path needs to become visible.
    function findNodePath(code) {
        const path = [];
        let found = null;
        function visit(nodes) {
            for (const node of (nodes || [])) {
                path.push(node);
                if (node.code === code) {
                    found = path.slice();
                    return true;
                }
                if (visit(node.children || [])) { return true; }
                path.pop();
            }
            return false;
        }
        visit(S.taxonomyData || []);
        return found || [];
    }

    let materializationBatchDepth = 0;

    /** Apply synchronous tree updates before reconciling their shared keyboard state. */
    function withTreeUpdateBatch(update) {
        materializationBatchDepth++;
        try {
            return update();
        } finally {
            materializationBatchDepth--;
            if (materializationBatchDepth === 0) {
                syncTreeTabStops(document.getElementById('taxonomyTree'));
            }
        }
    }

    function materializeChildren(wrapper, scores) {
        if (!wrapper) { return null; }
        const childContainer = wrapper.querySelector(':scope > .tax-children');
        if (!childContainer) { return null; }
        if (childContainer.dataset.renderState !== 'deferred') { return childContainer; }

        const sourceNode = wrapper._taxonomyNode;
        const children = sourceNode && Array.isArray(sourceNode.children)
            ? sourceNode.children : [];
        childContainer.dataset.renderState = 'materializing';
        const fragment = document.createDocumentFragment();
        children.forEach(child => fragment.appendChild(buildNodeEl(child, scores)));
        childContainer.appendChild(fragment);
        childContainer.dataset.renderState = 'ready';
        if (wrapper.classList.contains('tax-container')) {
            childContainer.setAttribute('role', 'tree');
        }
        if (wrapper.isConnected && materializationBatchDepth === 0) {
            syncTreeTabStops(childContainer.closest('[role="tree"]'));
        }
        return childContainer;
    }

    function findRenderedNode(code) {
        const tree = document.getElementById('taxonomyTree');
        if (!tree || !code) { return null; }
        const escaped = CSS.escape(code);
        return tree.querySelector('.tax-node[data-code="' + escaped + '"]')
            || tree.querySelector('[data-taxonomy-container="' + escaped + '"]');
    }

    function ensureNodeRendered(code, scores, respectClosedBranches) {
        const tree = document.getElementById('taxonomyTree');
        if (!tree || !code) { return null; }
        let target = findRenderedNode(code);
        if (target) { return target; }

        const path = findNodePath(code);
        if (path.length === 0) { return null; }
        if (respectClosedBranches && path.slice(0, -1).some(node => expansionPreference(node.code) === false)) {
            return null;
        }
        let parentEl = null;
        for (let i = 0; i < path.length; i++) {
            const current = path[i];
            let currentEl = findRenderedNode(current.code);
            if (!currentEl && parentEl) {
                materializeChildren(parentEl, scores);
                currentEl = findRenderedNode(current.code);
            }
            if (!currentEl) { return null; }
            parentEl = currentEl;
        }
        return findRenderedNode(code);
    }

    function materializeScoredPaths(scores) {
        if (!scores) { return; }
        Object.entries(scores).forEach(function (entry) {
            if (entry[1] > 0) { ensureNodeRendered(entry[0], scores, true); }
        });
    }

    function materializeAllTaxonomyNodes(scores) {
        const tree = document.getElementById('taxonomyTree');
        if (!tree) { return; }
        materializationBatchDepth++;
        try {
            let deferred = Array.from(
                tree.querySelectorAll('.tax-children[data-render-state="deferred"]'));
            while (deferred.length > 0) {
                deferred.forEach(function (group) {
                    const wrapper = group.parentElement;
                    if (wrapper && wrapper._taxonomyNode) {
                        materializeChildren(wrapper, scores);
                    }
                });
                deferred = Array.from(
                    tree.querySelectorAll('.tax-children[data-render-state="deferred"]'));
            }
        } finally {
            materializationBatchDepth--;
            if (materializationBatchDepth === 0) { syncTreeTabStops(tree); }
        }
    }

    function expansionPreference(code) {
        if (!S.browseExpansion) { S.browseExpansion = new Map(); }
        return S.browseExpansion.has(code) ? S.browseExpansion.get(code) : S.browseExpansionDefault;
    }

    /** Summarize actual source descendants, including branches absent from the lazy DOM. */
    function descendantAssessment(node, scores) {
        const result = { total: 0, assessed: 0, positive: 0, highest: null };
        function visit(children) {
            (children || []).forEach(function (child) {
                if (!window.TaxonomyUtils.isTaxonomyContainer(child)) {
                    result.total++;
                    const value = scores && scores[child.code];
                    const detail = (S.currentScoreDetails || {})[child.code];
                    const parentRaw = detail && detail.parentCode
                        ? (S.currentRawScores || {})[detail.parentCode] : null;
                    const pendingProduct = detail && detail.kind === 'PRODUCT_SUITABILITY'
                        && !Number.isFinite(parentRaw) && !Number.isFinite(detail.parentScore)
                        && !Number.isFinite(detail.effectiveRelevance);
                    if (Number.isFinite(value) && value >= 0 && value <= 100 && !pendingProduct) {
                        result.assessed++;
                        if (value > 0) { result.positive++; }
                        result.highest = result.highest === null ? value : Math.max(result.highest, value);
                    }
                }
                visit(child.children);
            });
        }
        visit(node.children);
        return result;
    }

    function updateContainerResult(wrapper, scores) {
        const node = wrapper._taxonomyNode;
        const heading = wrapper.querySelector(':scope > .tax-container-heading');
        if (!node || !heading) { return; }
        let area = heading.querySelector('.tax-container-score, .tax-container-area-state');
        if (!area) { area = document.createElement('span'); heading.appendChild(area); }
        const recorded = scores && Object.prototype.hasOwnProperty.call(scores, node.code)
            ? scores[node.code] : null;
        const assessedArea = Number.isFinite(recorded) && recorded >= 0 && recorded <= 100;
        const rootAssessment = S.analysisCoverage && S.analysisCoverage.nodes && S.analysisCoverage.nodes[node.code];
        const clarification = !assessedArea && rootAssessment && rootAssessment.state === 'UNKNOWN'
            && typeof rootAssessment.reason === 'string' && rootAssessment.reason.startsWith('CLARIFICATION:')
            ? rootAssessment.reason.substring('CLARIFICATION:'.length).trim() : '';
        area.className = assessedArea ? 'tax-container-score' : 'tax-container-area-state';
        area.classList.toggle('tax-container-score-positive', assessedArea && recorded > 0);
        window.TaxonomyMatchScale.apply(area, recorded);
        area.classList.toggle('tax-container-area-clarification', Boolean(clarification));
        area.textContent = assessedArea
            ? t('browse.container.relevance', recorded) : t(clarification
                ? 'browse.container.area.clarification' : 'browse.container.area.unassessed');
        area.title = assessedArea ? ((S.currentReasons || {})[node.code] || '') : '';

        const clarificationId = 'tax-container-clarification-' + node.code;
        let explanation = wrapper.querySelector(':scope > .tax-container-clarification');
        if (clarification) {
            if (!explanation) {
                explanation = document.createElement('p');
                explanation.className = 'tax-container-clarification';
                explanation.id = clarificationId;
                wrapper.insertBefore(explanation, heading.nextSibling);
            }
            if (explanation.textContent !== clarification) explanation.textContent = clarification;
        } else if (explanation) explanation.remove();
        [wrapper, heading.querySelector('.tax-container-toggle')].forEach(function (element) {
            if (!element) return;
            const described = (element.getAttribute('aria-describedby') || '').split(/\s+/)
                .filter(function (id) { return id && id !== clarificationId; });
            if (clarification) described.push(clarificationId);
            const next = described.join(' ');
            if ((element.getAttribute('aria-describedby') || '') !== next) {
                if (next) element.setAttribute('aria-describedby', next); else element.removeAttribute('aria-describedby');
            }
        });

        let summary = heading.querySelector('.tax-container-summary');
        if (!summary) {
            summary = document.createElement('span');
            summary.className = 'tax-container-summary';
            heading.appendChild(summary);
        }
        const assessment = descendantAssessment(node, scores);
        summary.dataset.assessedCount = String(assessment.assessed);
        summary.dataset.totalCount = String(assessment.total);
        summary.dataset.positiveCount = String(assessment.positive);
        summary.dataset.highestEffectiveRelevance = assessment.highest === null ? '' : String(assessment.highest);
        summary.dataset.assessmentState = assessment.assessed === 0 ? 'unassessed'
            : assessment.assessed < assessment.total ? 'partial' : 'assessed';
        if (assessment.total === 0) {
            summary.textContent = t('browse.container.empty');
        } else if (assessment.assessed === 0) {
            summary.textContent = t(S.interactiveMode && S.storedBusinessText
                ? 'browse.container.interactive.unassessed' : 'browse.container.unassessed');
        } else {
            summary.textContent = t('browse.container.assessed', assessment.assessed,
                assessment.total, assessment.positive, assessment.highest);
        }
    }

    function refreshContainerSummaries(scores) {
        document.querySelectorAll('#taxonomyTree [data-taxonomy-container]').forEach(function (wrapper) {
            updateContainerResult(wrapper, scores);
        });
    }

    function buildContainerEl(node, scores) {
        const hasChildren = Array.isArray(node.children) && node.children.length > 0;
        const wrapper = document.createElement('section');
        wrapper.className = 'tax-container';
        wrapper.dataset.taxonomyContainer = node.code;
        wrapper._taxonomyNode = node;
        wrapper.setAttribute('role', 'group');

        const heading = document.createElement('h3');
        heading.className = 'tax-container-heading';
        heading.id = 'tax-container-heading-' + node.code;
        wrapper.setAttribute('aria-labelledby', heading.id);
        const title = node.code + ' ' + (node.name || node.nameEn || '');

        if (hasChildren) {
            const button = document.createElement('button');
            button.className = 'tax-container-toggle';
            button.setAttribute('type', 'button');
            button.setAttribute('aria-controls', 'tax-container-children-' + node.code);
            const arrow = document.createElement('span');
            arrow.className = 'tax-container-arrow';
            arrow.setAttribute('aria-hidden', 'true');
            button.appendChild(arrow);
            const label = document.createElement('span');
            label.className = 'tax-container-title';
            label.textContent = title;
            const sourceTitle = originalTitle(node);
            if (sourceTitle) {
                label.title = sourceTitle;
                button.setAttribute('aria-description', sourceTitle);
            }
            button.appendChild(label);
            button.addEventListener('click', function () { toggleNode(wrapper); });
            heading.appendChild(button);
        } else {
            heading.textContent = title;
        }

        wrapper.appendChild(heading);
        updateContainerResult(wrapper, scores);

        if (hasChildren) {
            const children = document.createElement('div');
            children.className = 'tax-children';
            children.id = 'tax-container-children-' + node.code;
            children.setAttribute('aria-labelledby', heading.id);
            children.dataset.renderState = 'deferred';
            wrapper.appendChild(children);
            // Interactive analysis still evaluates the container's actual children
            // when its heading is opened. Passive browsing shows that first level.
            const needsEvaluation = S.interactiveMode && S.storedBusinessText
                && !S.evaluatedNodes.has(node.code);
            const remembered = expansionPreference(node.code);
            const expanded = typeof remembered === 'boolean' ? remembered : !needsEvaluation;
            if (expanded) { materializeChildren(wrapper, scores); }
            setNodeExpanded(wrapper, expanded, true);
        } else {
            const empty = document.createElement('p');
            empty.className = 'tax-container-empty text-muted small';
            empty.textContent = t('browse.container.empty');
            wrapper.appendChild(empty);
        }
        return wrapper;
    }

    function originalTitle(node) {
        return node.nameEn && node.name === node.nameDe && node.nameEn !== node.name ? node.nameEn : '';
    }

    function buildNodeEl(node, scores) {
        if (window.TaxonomyUtils.isTaxonomyContainer(node)) {
            return buildContainerEl(node, scores);
        }
        const hasChildren = node.children && node.children.length > 0;
        const pct = scores ? (scores[node.code] !== undefined ? scores[node.code] : null) : null;
        const reason = S.currentReasons ? (S.currentReasons[node.code] || null) : null;
        const unit = window.TaxonomyResponsibilityDisplay?.entry(node.code);
        const presentation = pct !== null && SC().describeScore
            ? SC().describeScore(node.code, pct) : null;

        const wrapper = document.createElement('div');
        wrapper.className = 'tax-node tax-level-' + node.level;
        wrapper.dataset.code = node.code;
        wrapper._taxonomyNode = node;

        // The interactive label is the visible header. Definitions and child
        // labels are separate content, not part of this item's accessible name.
        wrapper.setAttribute('role', 'none');
        const sourceTitle = originalTitle(node);
        const nodeId = 'tax-node-' + encodeURIComponent(node.code);

        // Header row
        const header = document.createElement('div');
        header.className = 'tax-node-header';
        header.id = nodeId;
        header.dataset.code = node.code;
        header.setAttribute('role', 'treeitem');
        header.setAttribute('tabindex', '-1');
        if (hasChildren) header.setAttribute('aria-expanded', 'false');
        if (sourceTitle) header.dataset.originalTitle = sourceTitle;
        if (unit) header.dataset.responsibilityDescription = t('views.diagram.responsibleUnit', unit.name);
        if (pct !== null) header.dataset.scoreDescription = presentation ? presentation.ariaLabel : t('browse.node.score', pct);
        const nameIds = [];

        window.TaxonomyMatchScale.apply(header, pct);

        // Toggle arrow
        const toggle = document.createElement('span');
        toggle.className = 'tax-toggle';
        toggle.setAttribute('aria-hidden', 'true');
        if (hasChildren) {
            toggle.textContent = '▶';
            toggle.addEventListener('click', function (e) {
                e.stopPropagation();
                toggleNode(wrapper);
            });
        }
        header.appendChild(toggle);

        // Code badge
        const code = document.createElement('span');
        code.className = 'tax-code';
        code.id = nodeId + '-code';
        nameIds.push(code.id);
        code.textContent = node.code;
        header.appendChild(code);
        header.appendChild(document.createTextNode(' '));

        // Name
        const name = document.createElement('span');
        name.className = 'tax-name';
        name.id = nodeId + '-name';
        nameIds.push(name.id);
        name.textContent = node.name;
        const tooltip = [sourceTitle, node.description].filter(Boolean).join('\n\n');
        if (tooltip) name.title = tooltip;
        header.appendChild(name);

        if (unit) {
            const responsibility = document.createElement('span');
            responsibility.className = 'taxonomy-responsibility-label';
            responsibility.id = nodeId + '-unit';
            nameIds.push(responsibility.id);
            responsibility.textContent = unit.name;
            responsibility.title = t('responsibility.source', unit.sourceId);
            responsibility.style.setProperty('--responsible-unit-color', unit.color);
            header.appendChild(document.createTextNode(' '));
            header.appendChild(responsibility);
        }

        // Percentage badge (if analysed)
        if (pct !== null) {
            const badge = document.createElement('span');
            badge.className = 'tax-pct';
            badge.id = nodeId + '-score';
            nameIds.push(badge.id);
            badge.textContent = presentation ? presentation.label : pct + '%';
            if (presentation) badge.title = presentation.tooltip;
            header.appendChild(document.createTextNode(' '));
            header.appendChild(badge);
        }

        // A zero assessment still has evidence worth inspecting.
        if (Number.isFinite(pct) && pct >= 0 && reason) {
            const reasonIcon = document.createElement('button');
            reasonIcon.type = 'button';
            reasonIcon.className = 'tax-reason-icon';
            reasonIcon.setAttribute('aria-haspopup', 'dialog');
            reasonIcon.addEventListener('click', function (event) {
                event.stopPropagation(); showNodeReason(node, reason, reasonIcon);
            });
            reasonIcon.textContent = '💬';
            reasonIcon.title = reason;
            reasonIcon.setAttribute('aria-label', t('browse.node.reason', reason));
            header.appendChild(reasonIcon);
        }

        // Keep one stable action target; full action labels belong in the on-demand dialog.
        const actions = document.createElement('span');
        actions.className = 'tax-node-actions';
        actions.hidden = true;

        // Leaf justification button (leaf node with score > 0)
        if (!hasChildren && pct !== null && pct > 0 && S.storedBusinessText) {
            const justifyBtn = document.createElement('button');
            justifyBtn.className = 'btn btn-sm btn-outline-info tax-justify-btn';
            justifyBtn.textContent = t('browse.btn.justify');
            justifyBtn.dataset.code = node.code;
            justifyBtn.addEventListener('click', function (e) {
                e.stopPropagation();
                SC().requestLeafJustification(node.code, justifyBtn);
            });
            actions.appendChild(justifyBtn);
        }

        // Propose Relations button
        const proposeBtn = document.createElement('button');
        proposeBtn.className = 'btn btn-sm btn-outline-secondary tax-justify-btn proposal-btn';
        proposeBtn.textContent = t('browse.btn.propose.relations');
        proposeBtn.title = t('browse.btn.propose.relations.title', node.code);
        proposeBtn.setAttribute('aria-label', t('browse.btn.propose.relations.aria', node.code));
        proposeBtn.dataset.code = node.code;
        proposeBtn.addEventListener('click', function (e) {
            e.stopPropagation();
            S.pendingProposalNodeCode = node.code;
            const codeEl = document.getElementById('proposeNodeCode');
            if (codeEl) { codeEl.textContent = node.code + ' — ' + node.name; }
            const modal = document.getElementById('proposeRelationsModal');
            if (modal) {
                modal.setAttribute('data-content-ready', 'true');
                if (window.bootstrap) {
                    new window.bootstrap.Modal(modal).show();
                }
            }
        });
        actions.appendChild(proposeBtn);

        // Graph Explorer button
        const graphBtn = document.createElement('button');
        graphBtn.className = 'btn btn-sm btn-outline-secondary tax-justify-btn graph-explore-btn';
        graphBtn.textContent = t('browse.btn.graph');
        graphBtn.title = t('browse.btn.graph.title', node.code);
        graphBtn.setAttribute('aria-label', t('browse.btn.graph.aria', node.code));
        graphBtn.dataset.code = node.code;
        graphBtn.addEventListener('click', function (e) {
            e.stopPropagation();
            if (window.TaxonomyGraph) {
                window.TaxonomyGraph.openGraphExplorer(node.code);
            }
        });
        actions.appendChild(graphBtn);

        // Find Similar button
        const similarBtn = document.createElement('button');
        similarBtn.className = 'btn btn-sm btn-outline-secondary tax-justify-btn search-similar-btn';
        similarBtn.textContent = t('browse.btn.similar');
        similarBtn.title = t('browse.btn.similar.title', node.code);
        similarBtn.setAttribute('aria-label', t('browse.btn.similar.aria', node.code));
        similarBtn.dataset.code = node.code;
        similarBtn.addEventListener('click', function (e) {
            e.stopPropagation();
            if (window.TaxonomySearch) {
                window.TaxonomySearch.findSimilar(node.code);
            }
        });
        actions.appendChild(similarBtn);

        const actionsToggle = document.createElement('button');
        actionsToggle.type = 'button';
        actionsToggle.className = 'tax-node-actions-toggle btn btn-sm btn-outline-secondary';
        actionsToggle.textContent = '⋯';
        actionsToggle.setAttribute('aria-label', t('browse.node.actions', node.code));
        actionsToggle.setAttribute('aria-haspopup', 'dialog');
        actionsToggle.addEventListener('click', function (event) {
            event.stopPropagation();
            showNodeActions(node, actions, actionsToggle);
        });
        header.append(actionsToggle, actions);
        header.setAttribute('aria-labelledby', nameIds.join(' '));
        wrapper.appendChild(header);

        const details = document.createElement('span');
        details.className = 'tax-node-details';
        details.id = nodeId + '-details';
        details.hidden = true;
        details.textContent = [sourceTitle, header.dataset.responsibilityDescription, header.dataset.scoreDescription,
            Number.isFinite(pct) && reason ? t('browse.node.reason', reason) : ''].filter(Boolean).join(', ');
        wrapper.appendChild(details);
        const descriptionIds = details.textContent ? [details.id] : [];

        // Visible description below the header row
        if (node.description) {
            const desc = document.createElement('div');
            desc.className = 'tax-description';
            desc.id = nodeId + '-description';
            descriptionIds.push(desc.id);
            desc.innerHTML = escapeHtml(node.description).replace(/\n/g, '<br>');
            wrapper.appendChild(desc);
        }
        if (descriptionIds.length) header.setAttribute('aria-describedby', descriptionIds.join(' '));

        // Children container. Descendants remain deferred while collapsed;
        // materializeChildren() creates only the next requested level.
        if (hasChildren) {
            const childContainer = document.createElement('div');
            childContainer.className = 'tax-children';
            childContainer.id = nodeId + '-children';
            childContainer.setAttribute('role', 'group');
            header.setAttribute('aria-owns', childContainer.id);
            childContainer.dataset.renderState = 'deferred';
            childContainer.style.display = 'none'; // collapsed by default
            wrapper.appendChild(childContainer);
            if (expansionPreference(node.code) === true) {
                materializeChildren(wrapper, scores);
                setNodeExpanded(wrapper, true, true);
            }
        }

        return wrapper;
    }

    function setNodeExpanded(wrapper, expanded, automatic) {
        if (!wrapper) { return; }
        const children = wrapper.querySelector(':scope > .tax-children');
        if (!children) { return; }
        const code = wrapper.dataset.taxonomyContainer || wrapper.dataset.code;
        if (automatic && expansionPreference(code) === false) {
            expanded = false;
        } else if (!automatic && code) {
            expansionPreference(code); // initialize reading preferences when needed
            S.browseExpansion.set(code, expanded);
        }
        if (expanded) { materializeChildren(wrapper, S.currentScores); }
        children.style.display = expanded ? '' : 'none';
        const containerToggle = wrapper.querySelector(':scope > .tax-container-heading > .tax-container-toggle');
        if (containerToggle) {
            containerToggle.setAttribute('aria-expanded', expanded ? 'true' : 'false');
            containerToggle.querySelector('.tax-container-arrow').textContent = expanded ? '▼' : '▶';
        } else {
            treeItemForNode(wrapper)?.setAttribute('aria-expanded', expanded ? 'true' : 'false');
            const toggle = wrapper.querySelector(':scope > .tax-node-header > .tax-toggle');
            if (toggle) { toggle.textContent = expanded ? '▼' : '▶'; }
        }
        if (wrapper.isConnected) {
            if (!expanded && children.contains(document.activeElement)) {
                const focusTarget = containerToggle || treeItemForNode(wrapper);
                if (isVisibleTreeElement(focusTarget)) { focusTarget.focus(); }
            }
            if (materializationBatchDepth === 0) {
                syncTreeTabStops(wrapper.closest('[role="tree"]') || wrapper);
            }
        }
    }

    function toggleNode(wrapper) {
        let children = wrapper.querySelector(':scope > .tax-children');
        if (!children) return;
        const isHidden = children.style.display === 'none';
        const code = wrapper.dataset.taxonomyContainer || wrapper.dataset.code;
        expansionPreference(code);
        S.browseExpansion.set(code, isHidden);
        if (isHidden) {
            children = materializeChildren(wrapper, S.currentScores) || children;
        }

        if (isHidden && S.interactiveMode && S.storedBusinessText) {
            if (!S.evaluatedNodes.has(code)
                    && (!SC().canRequestFollowUp || SC().canRequestFollowUp())) {
                S.evaluatedNodes.add(code);
                evaluateNodeChildren(code, wrapper);
                return; // don't toggle yet — wait for API response
            }
        }

        setNodeExpanded(wrapper, isHidden);
    }

    function evaluateNodeChildren(parentCode, wrapper) {
        if (SC().canRequestFollowUp && !SC().canRequestFollowUp()) {
            S.evaluatedNodes.delete(parentCode);
            return;
        }
        const ownsView = window.TaxonomyApiClient.captureContext();
        const activityTarget = treeItemForNode(wrapper) || wrapper;
        activityTarget.setAttribute('aria-busy','true');
        wrapper.classList.add('tax-evaluating');
        console.log('[Taxonomy] evaluateNodeChildren: parentCode=' + parentCode
            + ', businessText=' + (S.storedBusinessText ? S.storedBusinessText.substring(0, 80) : ''));

        const parentScore = (S.currentScores && S.currentScores[parentCode] != null)
            ? S.currentScores[parentCode] : 100;
        window.AnalysisApi.analyzeNode({parentCode:parentCode, businessText:S.storedBusinessText, parentScore:parentScore,
            analysisLanguage:S.activeAnalysisLanguage || S.lastAnalysisLanguage || window.TaxonomyContentLanguage?.analysis() || document.documentElement.lang,
            provider:S.analysisProviderId || undefined, operationId:S.analysisOperationId || undefined},
            {isCurrent: ownsView, onPending: window.AnalysisAdapterApi?.pendingButton(wrapper.querySelector('.tax-node-header') || wrapper)})
            .then(r => {
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return r.json();
            })
            .then(result => {
                if (!ownsView()) return;
                activityTarget.removeAttribute('aria-busy');
                console.log('[Taxonomy] analyze-node response for', parentCode, result);
                if (result.analysisOperationId) S.analysisOperationId = result.analysisOperationId;
                if (result.analysisProviderId) S.analysisProviderId = result.analysisProviderId;
                wrapper.classList.remove('tax-evaluating');
                wrapper.classList.remove('tax-has-unevaluated');

                const rawScores = result.scores || {};
                SC().applyLocalRawScores(rawScores);
                const scores = Object.fromEntries(Object.keys(rawScores)
                    .map(code => [code, S.currentScores[code]]));
                const reasons = result.reasons || {};
                SC().acceptAnalysisReasonLength?.(result, false);
                if (result.provider) { S.lastAnalysisProvider = result.provider; }
                S.lastAnalysisStatus = result.error ? 'PARTIAL' : 'IN_PROGRESS';

                // Show error in status area if present
                if (result.error) {
                    // A failed or partial batch is still open work, not an evaluated zero.
                    S.evaluatedNodes.delete(parentCode);
                    wrapper.classList.add('tax-has-unevaluated');
                    console.warn('[Taxonomy] LLM error for', parentCode, ':', result.error);
                    showStatus('warning', t('browse.eval.llm.issue', parentCode, result.error));
                }

                // Update global reasons
                Object.assign(S.currentReasons, reasons);
                S.currentNodeAssessments = Object.assign({}, S.currentNodeAssessments || {}, result.nodeAssessments || {});
                SC().mergeSiblingAssessmentReviews(result.siblingAssessmentReviews);
                window.TaxonomyRequirementEvidence?.refresh();

                // Append entry to LLM communication log
                SC().appendLlmLogEntry(parentCode, rawScores, result);

                // Apply scores to children
                Object.entries(scores).forEach(([code, pct]) => {
                    const childEl = wrapper.querySelector('.tax-node[data-code="' + CSS.escape(code) + '"]');
                    if (childEl) {
                        const childHeader = childEl.querySelector(':scope > .tax-node-header');
                        window.TaxonomyMatchScale.apply(childHeader, pct);

                        // Add/update percentage badge
                        let badge = childHeader.querySelector('.tax-pct');
                        if (!badge) {
                            badge = document.createElement('span');
                            badge.className = 'tax-pct';
                            badge.id = childHeader.id + '-score';
                            childHeader.appendChild(document.createTextNode(' '));
                            childHeader.appendChild(badge);
                        }
                        const scorePresentation = SC().describeScore(code, pct);
                        badge.textContent = scorePresentation.label;
                        childHeader.dataset.scoreDescription = scorePresentation.ariaLabel;

                        // Add/update reason icon
                        const reason = reasons[code];
                        let reasonIcon = childHeader.querySelector('.tax-reason-icon');
                        if (pct > 0 && reason) {
                            if (!reasonIcon) {
                                reasonIcon = document.createElement('span');
                                reasonIcon.className = 'tax-reason-icon';
                                childHeader.appendChild(reasonIcon);
                            }
                            reasonIcon.textContent = '💬';
                            reasonIcon.title = reason;
                        } else if (reasonIcon) {
                            reasonIcon.remove();
                        }

                        // Mark children that have their own children as "expandable for evaluation"
                        const grandchildren = childEl.querySelector(':scope > .tax-children');
                        if (grandchildren && pct > 0) {
                            childEl.classList.add('tax-has-unevaluated');
                        }

                        // Add justify button for leaf nodes with score > 0
                        if (!grandchildren && pct > 0 && S.storedBusinessText) {
                            let justifyBtn = childEl.querySelector('.tax-justify-btn');
                            if (!justifyBtn) {
                                justifyBtn = document.createElement('button');
                                justifyBtn.className = 'btn btn-sm btn-outline-info tax-justify-btn';
                                justifyBtn.textContent = t('browse.btn.justify');
                                justifyBtn.dataset.code = code;
                                justifyBtn.addEventListener('click', function (e) {
                                    e.stopPropagation();
                                    SC().requestLeafJustification(code, justifyBtn);
                                });
                                childHeader.appendChild(document.createTextNode(' '));
                                childHeader.appendChild(justifyBtn);
                            }
                        }

                        // Add manual score edit button
                        if (!childEl.querySelector('.tax-manual-btn')) {
                            var manualBtn = document.createElement('button');
                            manualBtn.className = 'btn btn-sm btn-outline-secondary tax-manual-btn ms-1';
                            manualBtn.textContent = '✏️';
                            manualBtn.title = t('browse.manual.score.title');
                            manualBtn.addEventListener('click', function (e) {
                                e.stopPropagation();
                                var score = prompt(t('browse.manual.score.prompt', code));
                                if (score !== null) {
                                    var val = score.trim() === "" ? NaN : Number(score);
                                    if (Number.isFinite(val) && val >= 0 && val <= 100) {
                                        document.dispatchEvent(new CustomEvent('taxonomy:analysis-manual-edit'));
                                        SC().applyLocalRawScores({ [code]: val });
                                        S.currentReasons[code] = t('browse.manual.reason');
                                        if (S.currentNodeAssessments) delete S.currentNodeAssessments[code];
                                        S.lastAnalysisReasonLength = null;
                                        S.lastAnalysisLanguage = null;
                                        SC().syncVisibleScoreNodes();
                                        updateExportGroupVisibility();
                                    }
                                }
                            });
                            childHeader.appendChild(manualBtn);
                        }
                    }
                });

                // The response is automatic; retain any explicit close made while it was pending.
                setNodeExpanded(wrapper, true, true);

                // Reconcile family corrections in previously evaluated product rows as well.
                SC().syncVisibleScoreNodes();
                updateExportGroupVisibility();

                // Log to console
                const matched = Object.entries(scores).filter(([k, v]) => v > 0);
                console.log('[Taxonomy] Interactive eval of', parentCode, ':', matched.length, 'matches', scores);
            })
            .catch(err => {
                if (!ownsView()) return;
                activityTarget.removeAttribute('aria-busy');
                wrapper.classList.remove('tax-evaluating');
                if (err?.code === 'ABORTED') { S.evaluatedNodes.delete(parentCode); return; }
                S.evaluatedNodes.delete(parentCode); // allow retry
                console.error('[Taxonomy] Failed to evaluate', parentCode, err);
                showStatus('danger', t('browse.eval.failed', parentCode, err.message));
                // A failed response must also respect a newer explicit close.
                setNodeExpanded(wrapper, true, true);
            });
    }

    function expandAll() {
        S.browseExpansion = new Map();
        S.browseExpansionDefault = true;
        materializationBatchDepth++;
        try {
            materializeAllTaxonomyNodes(S.currentScores);
            document.querySelectorAll('#taxonomyTree .tax-node, #taxonomyTree .tax-container').forEach(el => setNodeExpanded(el, true));
        } finally {
            materializationBatchDepth--;
            if (materializationBatchDepth === 0) { syncTreeTabStops(document.getElementById('taxonomyTree')); }
        }
    }

    function collapseAll() {
        const focused = document.activeElement;
        const container = document.getElementById('taxonomyTree');
        S.browseExpansion = new Map();
        S.browseExpansionDefault = false;
        materializationBatchDepth++;
        try {
            document.querySelectorAll('#taxonomyTree .tax-node, #taxonomyTree .tax-container').forEach(el => setNodeExpanded(el, false));
        } finally {
            materializationBatchDepth--;
            if (materializationBatchDepth === 0) { syncTreeTabStops(container); }
        }
        if (container && container.contains(focused) && !isVisibleTreeElement(focused)) {
            const tree = focused.closest('[role="tree"]');
            const visibleItem = tree && tree.querySelector('[role="treeitem"][tabindex="0"]');
            if (visibleItem) { visibleItem.focus(); }
        }
    }

    // ── UI helpers ────────────────────────────────────────────────────────────
    let latestStatusFeedback = null;

    function rememberStatusFeedback() {
        const area = document.getElementById('statusArea');
        const input = document.getElementById('businessText');
        latestStatusFeedback = area && input ? { node: area.firstChild, text: input.value } : null;
    }

    function canShowStaleStatus() {
        const session = window.TaxonomyAnalysisSession?.state?.();
        if (session?.restoring || session?.conflict) return false;
        const area = document.getElementById('statusArea');
        const input = document.getElementById('businessText');
        // Feedback belongs to the text for which it was published. Observer requeues
        // cannot make it older; a subsequent text edit allows stale actions again.
        return !latestStatusFeedback || !area || !input
            || area.dataset.analysisSessionMessage === 'stale'
            || area.firstChild !== latestStatusFeedback.node
            || input.value !== latestStatusFeedback.text;
    }

    function showStatus(type, msg) {
        const statusArea = document.getElementById('statusArea');
        delete statusArea.dataset.analysisSessionMessage;
        statusArea.innerHTML =
            '<div class="alert alert-' + type + ' py-2">' + escapeHtml(msg) + '</div>';
        rememberStatusFeedback();
        // Announce status to screen readers (WCAG 4.1.3)
        if (type === 'danger') { announceAlert(msg); }
        else { announceStatus(msg); }
    }

    function clearStatus() {
        const statusArea = document.getElementById('statusArea');
        delete statusArea.dataset.analysisSessionMessage;
        statusArea.innerHTML = '';
        latestStatusFeedback = null;
    }

    function resetStaleResults() {
        resetDiagramContext();
        if (SC().clearDerivedAnalysisView) SC().clearDerivedAnalysisView();
        else SC().acceptRelationSearchReport?.(null);
        S.currentArchView = null;
        S.currentView = 'list';
        S.currentScores = null;
        S.analysisOperationId = null;
        S.analysisProviderId = null;
        S.currentReasons = {};
        S.currentRequirementEvidence = null;
        S.currentFunctionalDesign = null;
        S.currentNodeAssessments = {};
        S.currentSiblingAssessmentReviews = [];
        S.lastAnalysisReasonLength = null;
        S.lastAnalysisLanguage = null;
        S.activeAnalysisLanguage = null;
        S.storedBusinessText = null;
        S.evaluatedNodes = new Set();
        S.lastAnalyzedText = null;
        renderView(S.taxonomyData, null);
        clearStatus();
        const businessTextEl = document.getElementById('businessText');
        if (businessTextEl) { businessTextEl.classList.remove('stale-results'); }
        const content = document.getElementById('llmCommLogContent');
        if (content) {
            content.innerHTML = '<div class="text-muted p-2">' + t('browse.llm.log.empty') + '</div>';
        }
    }

    var escapeHtml = TaxonomyUtils.escapeHtml;

    // ── Relation Proposal Review ──────────────────────────────────────────────

    function currentProposalRead(controller) {
        return startupPageActive && proposalRead === controller && !controller.signal.aborted
            && controller.contextCurrent?.() !== false;
    }

    function currentProposalSource() {
        const source = window.TaxonomyArchitectureWorkflow?.getScope?.();
        const displayed = window.TaxonomyArchitectureWorkspace?.getSource?.();
        return JSON.stringify([source?.repositoryId, source?.workspaceId, source?.branch, displayed?.kind, displayed?.snapshotId,
            window.TaxonomyContextBar?.getSelectionGeneration?.(), window.TaxonomyContextBar?.getCurrentContext?.()?.mode]);
    }

    function loadProposals(statusFilter) {
        const container = document.getElementById('proposalsTableContainer');
        if (!container || !startupPageActive) return;
        if (proposalRead) proposalRead.abort();
        const controller = new AbortController();
        // Match the canonical transport's complete navigation identity, including
        // model revision and frozen source evidence within the same repository.
        // Authentication/page ownership is independent: a context event cannot
        // revive a read after access was lost or the page departed.
        controller.contextCurrent = window.TaxonomyApiClient?.captureContext?.();
        controller.authorizationCurrent = window.TaxonomyApiClient?.captureContext?.({contextSensitive:false});
        proposalRead = controller;
        proposalSource = currentProposalSource();
        const badge = document.getElementById('proposalPendingBadge');
        const adoptionSection = document.getElementById('proposalAdoptionSection');
        const adoptionTable = document.getElementById('proposalAdoptionTable');
        const kind = window.TaxonomyArchitectureWorkspace?.getSource?.()?.kind;
        const working = kind === 'working';
        const showCentralAcceptances = working && statusFilter === 'PENDING' && adoptionSection && adoptionTable;
        const listFilter = showCentralAcceptances ? 'ALL' : statusFilter;
        if (badge) badge.textContent = '';
        if (adoptionSection && adoptionTable) {
            adoptionSection.hidden = true;
            adoptionTable.textContent = '';
        }
        if (kind === 'snapshot') {
            container.replaceChildren();
            return;
        }
        container.innerHTML = '<div class="text-muted small p-2" role="status" aria-live="polite">' + t('browse.proposals.loading') + '</div>';
        // The working inbox uses the same authorized list for pending decisions and central acceptances.
        window.TaxonomyProposalsApi.list(listFilter, { signal: controller.signal })
            .then(function (r) {
                if (!currentProposalRead(controller)) return null;
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return r.json();
            })
            .then(function (proposals) {
                if (!currentProposalRead(controller)) return;
                let filtered = proposals;
                if (statusFilter !== 'ALL') {
                    filtered = proposals.filter(function (p) { return p.status === statusFilter; });
                }
                let autoPreview = null;
                if (statusFilter === 'ACCEPTED') autoPreview = 'central';
                else if (working && statusFilter === 'ALL') autoPreview = 'central';
                renderProposalTable(filtered, autoPreview, controller.signal, container);
                if (showCentralAcceptances) {
                    const accepted = proposals.filter(p => p.central === true && p.status === 'ACCEPTED');
                    if (accepted.length) {
                        adoptionSection.hidden = false;
                        renderProposalTable(accepted, 'all', controller.signal, adoptionTable);
                    }
                }
                updateProposalBadge(proposals, listFilter);
            })
            .catch(function (err) {
                if (!currentProposalRead(controller) || err?.code === 'ABORTED') return;
                if (err?.code === 'SOURCE_UNAVAILABLE') {
                    container.innerHTML = '<div class="text-muted small p-2" role="status">' + t('browse.proposals.repository.required') + '</div>';
                    return;
                }
                console.error('[Taxonomy] Failed to load proposals', err);
                if (container) {
                    container.innerHTML = '<div class="text-danger small p-2">' + t('browse.proposals.load.failed', escapeHtml(err.message)) + '</div>';
                }
            });
    }

    function renderProposalTable(proposals, autoPreview, signal, container) {
        if (!proposals || proposals.length === 0) {
            container.innerHTML = '<div class="text-muted small p-2">' + t('browse.proposals.none') + '</div>';
            return;
        }

        const pendingCount = proposals.reduce((count, p) => p.status === 'PENDING' ? count + 1 : count, 0);
        const hasPending = pendingCount > 0;

        let html = '';

        // Bulk actions bar (only for pending proposals)
        if (hasPending) {
            html += '<div class="bulk-actions-bar" id="bulkActionsBar">' +
                '<span class="bulk-count" data-count-capacity="' + escapeHtml(t('browse.proposals.selected', pendingCount)) + '">' +
                '<output id="bulkCount">' + escapeHtml(t('browse.proposals.selected', 0)) + '</output></span>' +
                '<button class="btn btn-sm btn-accept" id="bulkAcceptBtn" disabled>' + t('browse.proposals.accept.selected') + '</button>' +
                '<button class="btn btn-sm btn-reject" id="bulkRejectBtn" disabled>' + t('browse.proposals.reject.selected') + '</button>' +
                '</div>';
        }

        html += '<table class="table table-sm table-hover proposal-table mb-0">' +
            '<thead><tr>';

        if (hasPending) {
            html += '<th scope="col"><input type="checkbox" id="proposalSelectAll" aria-label="' + t('browse.proposals.select.all') + '" title="' + t('browse.proposals.select.all') + '"></th>';
        }

        html += '<th scope="col">' + t('browse.proposals.table.source') + '</th>' +
            '<th scope="col" aria-label="arrow">\u2192</th>' +
            '<th scope="col">' + t('browse.proposals.table.target') + '</th>' +
            '<th scope="col">' + t('browse.proposals.table.type') + '</th>' +
            '<th scope="col">' + t('browse.proposals.table.confidence') + '</th>' +
            '<th scope="col">' + t('browse.proposals.table.rationale') + '</th>' +
            '<th scope="col">' + t('browse.proposals.table.actions') + '</th>' +
            '</tr></thead><tbody>';

        proposals.forEach(function (p) {
            const confPct = !p.preparedHypothesis && p.confidence !== null && p.confidence !== undefined
                ? Math.round(p.confidence * 100) : null;
            let confClass = '';
            let confLabel = p.preparedHypothesis ? escapeHtml(t('browse.proposals.preparedUnscored')) : '—';
            if (confPct !== null) {
                confLabel = confPct + '%';
                if (confPct >= 80) confClass = 'proposal-conf-high';
                else if (confPct >= 50) confClass = 'proposal-conf-mid';
                else confClass = 'proposal-conf-low';
            }

            const sourceLabel = escapeHtml(p.sourceCode || '') +
                (p.sourceName ? ' <span class="text-muted">' + escapeHtml(p.sourceName) + '</span>' : '');
            const targetLabel = escapeHtml(p.targetCode || '') +
                (p.targetName ? ' <span class="text-muted">' + escapeHtml(p.targetName) + '</span>' : '');

            const rationale = p.rationale ? escapeHtml(p.rationale) : '—';
            const rationaleTrunc = p.rationale && p.rationale.length > 60
                ? escapeHtml(p.rationale.substring(0, 60)) + '…'
                : rationale;
            let evidenceHtml = '<span class="proposal-rationale" title="' + rationale + '">' + rationaleTrunc + '</span>';
            if (p.preparedHypothesis) {
                const hypothesis = p.preparedHypothesis;
                const content = window.TaxonomyContentLanguage?.preparedText?.(hypothesis) || hypothesis;
                evidenceHtml = '<details><summary>' + escapeHtml(t('analysis.preview.preparedLinks')) + '</summary><small>'
                    + escapeHtml(t(window.TaxonomyPreviewModel.preparedSourceKey(hypothesis))) + '</small><p>'
                    + escapeHtml(content.rationale || p.rationale || '—') + '</p>';
                if (content.conditions?.length) {
                    evidenceHtml += '<strong>' + escapeHtml(t('analysis.preview.preparedConditions')) + '</strong><ul>'
                        + content.conditions.map(condition => '<li>' + escapeHtml(condition) + '</li>').join('') + '</ul>';
                }
                for (const evidence of hypothesis.evidence || []) {
                    evidenceHtml += '<small>' + escapeHtml(evidence.code) + ' · '
                        + escapeHtml(t('analysis.preview.evidenceField.' + evidence.field)) + '</small>'
                        + '<blockquote class="small border-start ps-2 text-break">' + escapeHtml(evidence.quote) + '</blockquote>';
                }
                evidenceHtml += window.TaxonomyCataloguePublications?.list(hypothesis)?.outerHTML || '';
                evidenceHtml += '<small>' + escapeHtml(t('analysis.preview.preparedRequirementCheck')) + '</small></details>';
            }

            const isPending = p.status === 'PENDING';
            const adoptionEligible = p.central === true && Number.isSafeInteger(p.id) && p.id > 0;
            const actionHtml = isPending
                ? '<button class="btn btn-accept btn-sm me-1" ' +
                    'aria-label="Accept proposal ' + p.id + '" ' +
                    'onclick="window._proposalAccept(' + p.id + ')">&#9989; Accept</button>' +
                  '<button class="btn btn-reject btn-sm" ' +
                    'aria-label="Reject proposal ' + p.id + '" ' +
                    'onclick="window._proposalReject(' + p.id + ')">&#10060; Reject</button>'
                : p.status === 'ACCEPTED'
                    ? '<span class="badge bg-success proposal-accepted-status">' + t('quality.accepted') + '</span>' +
                        (adoptionEligible ? ' <button type="button" class="btn btn-sm btn-outline-primary proposal-adoption-preview" data-id="' +
                        p.id + '" data-central="true"' +
                        ' data-source-element="' + escapeHtml(p.sourceCode || '') + '"' +
                        ' data-target-element="' + escapeHtml(p.targetCode || '') + '"' +
                        ' data-relation-type="' + escapeHtml(p.relationType || '') + '"' +
                        ' aria-controls="proposal-adoption-' + p.id + '">' +
                        t('browse.proposals.adoption.inspect') + '</button><div class="text-wrap small" role="status" id="proposal-adoption-' +
                        p.id + '"></div>' : '')
                    : '<span class="badge bg-secondary">' + escapeHtml(p.status) + '</span>';

            html += '<tr data-proposal-id="' + escapeHtml(String(p.id)) + '" data-status="' + escapeHtml(p.status) + '">';

            if (hasPending) {
                html += '<td>';
                if (isPending) {
                    html += '<input type="checkbox" class="proposal-select" data-id="' + p.id + '" aria-label="' +
                        escapeHtml(t('browse.proposals.select.row', p.id)) + '">';
                }
                html += '</td>';
            }

            html += '<td>' + sourceLabel + '</td>' +
                '<td>→</td>' +
                '<td>' + targetLabel + '</td>' +
                '<td><span class="badge bg-light text-dark border">' + escapeHtml(p.relationType || '') + '</span></td>' +
                '<td><span class="proposal-conf ' + confClass + '" aria-label="Confidence ' + confLabel + '">' + confLabel + '</span></td>' +
                '<td>' + evidenceHtml + '</td>' +
                '<td class="text-nowrap">' + actionHtml + '</td>' +
                '</tr>';
        });

        html += '</tbody></table>';
        container.innerHTML = html;

        bindProposalAdoptionPreviews(container.querySelectorAll('.proposal-adoption-preview'), autoPreview, signal);

        // Attach bulk action event listeners
        if (hasPending) {
            attachBulkListeners(container);
        }
    }

    function bindProposalAdoptionPreviews(buttons, autoPreview, signal) {
        // Branch adoption reads central provenance. A local acceptance is already
        // a workspace decision and is not a source for this endpoint.
        buttons = Array.from(buttons).filter(button => button.dataset.central === 'true');
        if (!buttons.length) return;
        const selected = window.TaxonomyApiClient.captureContext();
        const visible = new Set();
        let observer;
        let active = 0;
        function inspect(button, moveFocus) {
            observer?.unobserve(button);
            visible.delete(button);
            if (signal.aborted || !selected() || !button.isConnected) return;
            const details = document.getElementById(button.getAttribute('aria-controls'));
            return previewProposalAdoption(Number(button.dataset.id), button, details, {signal, moveFocus});
        }
        function readVisibleRows() {
            while (active < 3 && visible.size && !signal.aborted && selected()) {
                const button = visible.values().next().value;
                active++;
                Promise.resolve(inspect(button, false)).finally(() => {
                    active--;
                    readVisibleRows();
                });
            }
        }
        if (autoPreview && window.IntersectionObserver) {
            observer = new window.IntersectionObserver(entries => {
                for (const entry of entries) {
                    if (entry.isIntersecting) visible.add(entry.target);
                    else visible.delete(entry.target);
                }
                readVisibleRows();
            });
            signal.addEventListener('abort', () => {
                observer.disconnect();
                visible.clear();
            }, {once: true});
        }
        buttons.forEach(button => {
            if (autoPreview === 'all' || button.dataset.central === 'true') observer?.observe(button);
            button.addEventListener('click', () => inspect(button, true));
        });
    }

    async function previewProposalAdoption(id, button, details, {signal = proposalRead?.signal, moveFocus = true} = {}) {
        if (button.dataset.central !== 'true' || button.disabled || button.getAttribute('aria-busy') === 'true' || !details) return;
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        if (!scope?.repositoryId || !scope.branch || scope.workspaceId === undefined) return;
        const current = window.TaxonomyApiClient.captureContext();
        const stillSelected = () => details.isConnected && !signal?.aborted && current();
        const readOnly = () => window.TaxonomyContextBar?.getCurrentContext?.()?.mode === 'READ_ONLY'
            || window.TaxonomyArchitectureWorkspace?.getSource?.()?.kind === 'snapshot';
        const validCommit = value => typeof value === 'string' && /^[0-9a-f]{40}$/.test(value);
        const sameTarget = value => value?.proposalId === id && value.targetRepositoryId === scope.repositoryId
            && value.targetBranch === scope.branch && (value.targetWorkspaceId || '') === (scope.workspaceId || '');
        function failure(error) {
            if (!details.isConnected || signal?.aborted || error?.code === 'ABORTED') return;
            // Authentication changes invalidate captureContext even for the request that observed the denial.
            if (!current() && ![401, 403].includes(error.status)) return;
            const key = [409, 412, 428].includes(error.status) ? 'changed'
                : [401, 403, 404].includes(error.status) ? 'unavailable' : 'failed';
            details.textContent = t('browse.proposals.adoption.' + key);
            delete details.dataset.state;
        }
        button.setAttribute('aria-busy', 'true');
        details.textContent = t('browse.proposals.adoption.loading');
        delete details.dataset.state;
        try {
            const response = await window.TaxonomyProposalsApi.previewAdoption(id, scope, {signal});
            if (!response.ok) throw response;
            const preview = await response.json();
            if (!stillSelected()) return;
            const state = preview.state;
            const missingTarget = state === 'CONFLICT' && preview.targetCommit === null;
            if (!sameTarget(preview) || !['UNVERIFIED_SOURCE', 'CONFLICT', 'AVAILABLE', 'ALREADY_PRESENT'].includes(state)
                    || state !== 'UNVERIFIED_SOURCE' && (!preview.sourceBranch || !validCommit(preview.sourceCommit)
                        || (!missingTarget && !validCommit(preview.targetCommit)))) throw new Error('Invalid proposal preview');

            details.dataset.state = state;
            if (state === 'UNVERIFIED_SOURCE') {
                details.textContent = t('browse.proposals.adoption.unverified', scope.branch);
                return;
            }
            const source = document.createElement('div');
            const sourceText = t(preview.reviewedOnSourceBranch === true
                ? 'browse.proposals.adoption.reviewed' : 'browse.proposals.adoption.recorded',
                preview.sourceBranch, preview.sourceCommit.slice(0, 8));
            source.title = preview.sourceCommit;
            const {sourceElement, targetElement, relationType} = button.dataset;
            const sourceUrl = window.TaxonomyArchitectureWorkflow?.checkpointUrl?.({
                repositoryId: preview.targetRepositoryId, workspaceScopeKey: '__shared__',
                branch: preview.sourceBranch, commit: preview.sourceCommit
            }, sourceElement);
            if (sourceUrl) {
                const link = document.createElement('a');
                link.className = 'proposal-adoption-source-link';
                link.href = sourceUrl;
                link.target = '_blank';
                link.rel = 'noopener';
                link.textContent = sourceText;
                source.appendChild(link);
            } else source.textContent = sourceText;
            const target = document.createElement('div');
            if (missingTarget) {
                target.textContent = t('browse.proposals.adoption.missingHead', preview.targetBranch);
            } else {
                target.textContent = t('browse.proposals.adoption.target', preview.targetBranch, preview.targetCommit.slice(0, 8));
                target.title = preview.targetCommit;
            }
            const relation = document.createElement('div');
            relation.className = 'proposal-adoption-relation';
            relation.textContent = t('browse.proposals.adoption.relation', sourceElement, relationType, targetElement);
            details.textContent = '';
            details.append(source, target, relation);
            if (missingTarget) return;
            const canApply = state === 'AVAILABLE' && preview.writable === true && !readOnly();
            if (!canApply) {
                const status = document.createElement('div');
                const reason = state === 'ALREADY_PRESENT' ? 'present' : state === 'CONFLICT' ? 'conflict' : 'readOnly';
                status.textContent = t('browse.proposals.adoption.' + reason);
                details.appendChild(status);
                return;
            }
            const apply = document.createElement('button');
            apply.type = 'button';
            apply.className = 'btn btn-sm btn-primary proposal-adoption-apply';
            apply.textContent = t('browse.proposals.adoption.apply', preview.targetBranch);
            details.appendChild(apply);
            apply.addEventListener('click', async function () {
                if (apply.disabled || !apply.isConnected || !stillSelected() || readOnly()) return;
                apply.disabled = button.disabled = true;
                try {
                    const key = window.crypto?.randomUUID?.()
                        || 'adopt-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2);
                    const result = await window.TaxonomyProposalsApi.adopt(preview, key, {signal});
                    if (!result.ok) throw result;
                    if (!stillSelected()) return;
                    const pending = result.status === 202;
                    if (!pending) {
                        const receipt = await result.json();
                        if (!stillSelected()) return;
                        if (!sameTarget(receipt) || receipt.state !== 'ALREADY_PRESENT'
                                || receipt.sourceCommit !== preview.sourceCommit || receipt.sourceBranch !== preview.sourceBranch
                                || !validCommit(receipt.targetCommit)) throw new Error('Invalid adoption receipt');
                    }
                    const message = t('browse.proposals.adoption.' + (pending ? 'pending' : 'adopted'), preview.targetBranch);
                    details.textContent = message;
                    showStatus(pending ? 'warning' : 'success', message);
                    loadProposals(S.currentProposalFilter);
                } catch (error) {
                    failure(error);
                } finally {
                    if (stillSelected()) button.disabled = false;
                }
            });
            if (moveFocus && document.activeElement === button) apply.focus();
        } catch (error) {
            failure(error);
        } finally {
            button.removeAttribute('aria-busy');
        }
    }

    function attachBulkListeners(container) {
        const selectAll = container.querySelector('#proposalSelectAll');
        if (!selectAll) return;
        const bulkAccept = container.querySelector('#bulkAcceptBtn');
        const bulkReject = container.querySelector('#bulkRejectBtn');
        const countEl = container.querySelector('#bulkCount');
        const boxes = container.querySelectorAll('.proposal-select');

        function updateBulkCount() {
            const count = container.querySelectorAll('.proposal-select:checked').length;
            selectAll.checked = count === boxes.length;
            selectAll.indeterminate = count > 0 && count < boxes.length;
            countEl.textContent = t('browse.proposals.selected', count);
            bulkAccept.disabled = count === 0;
            bulkReject.disabled = count === 0;
        }

        selectAll.addEventListener('change', function () {
            boxes.forEach(function (cb) {
                cb.checked = selectAll.checked;
            });
            updateBulkCount();
        });

        boxes.forEach(function (cb) {
            cb.addEventListener('change', updateBulkCount);
        });

        if (bulkAccept) {
            bulkAccept.addEventListener('click', function () {
                var ids = getSelectedProposalIds();
                if (ids.length === 0) return;
                bulkAction(ids, 'ACCEPT');
            });
        }

        if (bulkReject) {
            bulkReject.addEventListener('click', function () {
                var ids = getSelectedProposalIds();
                if (ids.length === 0) return;
                bulkAction(ids, 'REJECT');
            });
        }
    }

    function getSelectedProposalIds() {
        var ids = [];
        document.querySelectorAll('.proposal-select:checked').forEach(function (cb) {
            ids.push(parseInt(cb.dataset.id, 10));
        });
        return ids;
    }

    function bulkAction(ids, action) {
        window.TaxonomyProposalsApi.bulk({ids:ids, action:action})
        .then(function (r) {
            if (!r.ok) throw new Error('HTTP ' + r.status);
            return r.json();
        })
        .then(function (result) {
            showStatus('success', action === 'ACCEPT'
                ? t('browse.proposals.accepted', result.success)
                : t('browse.proposals.rejected', result.success));
            loadProposals(S.currentProposalFilter);
            // Show undo toast
            showUndoToast(ids, action);
        })
        .catch(function (err) {
                if (err?.code === 'ABORTED') return;
            showStatus('danger', t('browse.proposals.bulk.failed', err.message));
        });
    }

    function acceptProposal(id) {
        window.TaxonomyProposalsApi.review(id, 'accept')
            .then(function (r) {
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return r.json();
            })
            .then(function () {
                showStatus('success', t('browse.proposals.accept.success'));
                loadProposals(S.currentProposalFilter);
                showUndoToast([id], 'ACCEPT');
            })
            .catch(function (err) {
                if (err?.code === 'ABORTED') return;
                console.error('[Taxonomy] Accept proposal failed', err);
                showStatus('danger', t('browse.proposals.accept.failed', err.message));
            });
    }

    function rejectProposal(id) {
        window.TaxonomyProposalsApi.review(id, 'reject')
            .then(function (r) {
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return r.json();
            })
            .then(function () {
                showStatus('success', t('browse.proposals.reject.success'));
                loadProposals(S.currentProposalFilter);
                showUndoToast([id], 'REJECT');
            })
            .catch(function (err) {
                if (err?.code === 'ABORTED') return;
                console.error('[Taxonomy] Reject proposal failed', err);
                showStatus('danger', t('browse.proposals.reject.failed', err.message));
            });
    }

    // ── Undo Toast ────────────────────────────────────────────────────────────
    var undoTimeout = null;
    var UNDO_TOAST_DURATION_MS = 8000;
    var UNDO_FADE_DURATION_MS = 300;

    function showUndoToast(ids, action) {
        // Remove existing toast
        var existing = document.getElementById('undoToast');
        if (existing) existing.remove();
        if (undoTimeout) clearTimeout(undoTimeout);

        var label = action === 'ACCEPT'
            ? t('browse.proposals.undo.accepted', ids.length)
            : t('browse.proposals.undo.rejected', ids.length);

        var toast = document.createElement('div');
        toast.className = 'undo-toast';
        toast.id = 'undoToast';
        toast.innerHTML = '<span>' + label + '</span>' +
            '<button class="undo-btn" id="undoBtn">' + t('browse.proposals.undo.btn') + '</button>';

        document.body.appendChild(toast);

        var undoBtn = document.getElementById('undoBtn');
        if (undoBtn) {
            undoBtn.addEventListener('click', function () {
                revertProposals(ids);
                toast.remove();
                if (undoTimeout) clearTimeout(undoTimeout);
            });
        }

        // Auto-dismiss after configured duration
        undoTimeout = setTimeout(function () {
            if (toast.parentNode) {
                toast.style.opacity = '0';
                toast.style.transition = 'opacity ' + UNDO_FADE_DURATION_MS + 'ms ease';
                setTimeout(function () { if (toast.parentNode) toast.remove(); }, UNDO_FADE_DURATION_MS);
            }
        }, UNDO_TOAST_DURATION_MS);
    }

    function revertProposals(ids) {
        var promises = ids.map(function (id) {
            return window.TaxonomyProposalsApi.review(id, 'revert')
                .then(function (r) {
                    if (!r.ok) throw new Error('HTTP ' + r.status);
                    return r.json();
                });
        });

        Promise.all(promises)
            .then(function () {
                showStatus('info', t('browse.proposals.reverted', ids.length));
                loadProposals(S.currentProposalFilter);
            })
            .catch(function (err) {
                if (err?.code === 'ABORTED') return;
                showStatus('danger', t('browse.proposals.undo.failed', err.message));
            });
    }

    var proposalGeneration = 0;
    function proposeRelationsForNode(nodeCode, relationType) {
        const generation = ++proposalGeneration;
        const current = window.TaxonomyApiClient.captureContext();
        const spinner = document.getElementById('proposeSpinner');
        const submitBtn = document.getElementById('proposeRelationsSubmit');
        if (spinner) spinner.classList.remove('d-none');
        if (submitBtn) submitBtn.disabled = true;

        window.TaxonomyProposalsApi.propose({sourceCode:nodeCode, relationType:relationType, limit:10})
            .then(function (r) {
                if (!r.ok) throw new Error('HTTP ' + r.status);
                return r.json();
            })
            .then(function (proposals) {
                if (generation !== proposalGeneration || !current()) return;
                // Close modal
                const modalEl = document.getElementById('proposeRelationsModal');
                if (modalEl && window.bootstrap) {
                    const modal = window.bootstrap.Modal.getInstance(modalEl);
                    if (modal) modal.hide();
                }
                const count = Array.isArray(proposals) ? proposals.length : 0;
                showStatus('success', t('browse.proposals.generated', count, nodeCode, relationType));
                loadProposals(S.currentProposalFilter);
            })
            .catch(function (err) {
                if (generation !== proposalGeneration || !current() || err?.code === 'ABORTED') return;
                console.error('[Taxonomy] Propose relations failed', err);
                showStatus('danger', t('browse.proposals.generate.failed', err.message));
            })
            .finally(function () {
                if (generation !== proposalGeneration) return;
                if (spinner) spinner.classList.add('d-none');
                if (submitBtn) submitBtn.disabled = window.TaxonomyRoleSurface?.canMutateArchitecture?.() === false;
            });
    }

    function updateProposalBadge(proposals, statusFilter) {
        // Reuse the authoritative list from this same guarded request. A second
        // /pending read may outlive Firefox navigation and turn a harmless
        // cancelled page read into a console error.
        const badge = document.getElementById('proposalPendingBadge');
        if (!badge || !Array.isArray(proposals)) return;
        const count = statusFilter === 'PENDING'
            ? proposals.length
            : proposals.filter(function (proposal) { return proposal.status === 'PENDING'; }).length;
        badge.textContent = t('browse.proposals.pending', count);
        badge.className = count > 0
            ? 'badge bg-warning text-dark proposal-pending-badge'
            : 'badge bg-secondary proposal-pending-badge';
    }

    // Expose accept/reject as global helpers for onclick handlers in rendered table
    window._proposalAccept = acceptProposal;
    window._proposalReject = rejectProposal;

    // Expose current scores for Requirement Impact Analysis
    window._getCurrentScores = function () { return S.currentScores; };
    // Test helpers (screenshot tests only — not for production use): allow Selenium tests to set
    // storedBusinessText and re-render the list view so that leaf justify buttons appear without
    // relying on the interactive expansion flow.
    window._setStoredBusinessText = function (text) { S.storedBusinessText = text; };
    window._renderViewWithCurrentScores = function () { renderView(S.taxonomyData, S.currentScores); };

    // ── Prompt template editor ────────────────────────────────────────────────

    let promptEditorInitialized = false;
    function initPromptEditor() {
        if (promptEditorInitialized || !isAdminMode()) return;
        const select = document.getElementById('promptSelect');
        const textarea = document.getElementById('promptTextarea');
        const save = document.getElementById('promptSaveBtn');
        const reset = document.getElementById('promptResetBtn');
        const retry = document.getElementById('promptRetryBtn');
        if (!select || !textarea || !save || !reset || !retry) return;
        promptEditorInitialized = true;

        const api = window.TaxonomyReferenceApi;
        const writes = new Map();
        let selection = null;

        function renderControls() {
            const loaded = selection?.loaded;
            const writable = loaded && loaded.editable !== false && !writes.has(selection.code);
            textarea.disabled = !writable;
            save.disabled = !writable || !textarea.value.trim() || textarea.value === loaded.template;
            reset.disabled = !writable || !loaded.overridden;
            document.getElementById('promptOverrideBadge').classList.toggle('d-none', !loaded?.overridden);
            document.getElementById('promptDefaultBadge').classList.toggle('d-none', !loaded || loaded.overridden);
        }

        function readResponse(response) {
            if (!response.ok) {
                const error = new Error('HTTP ' + response.status);
                error.status = response.status;
                throw error;
            }
            return response.json();
        }

        function errorMessage(error, fallback) {
            if (error.status === 503) return t('browse.prompt.store.unavailable');
            if (error.status === 401 || error.status === 403) return t('browse.prompt.access');
            return fallback;
        }

        async function loadPrompt(code, successMessage) {
            const current = {code, loaded: null};
            selection = current;
            textarea.value = '';
            retry.hidden = true;
            renderControls();
            setPromptStatus('secondary', t('browse.prompt.loading'));
            try {
                // A new visit to this code must observe the result of its outstanding write.
                const pending = writes.get(code);
                if (pending) await pending.catch(() => {});
                if (selection !== current) return;
                const data = await api.prompt(code).then(readResponse);
                if (selection !== current) return;
                if (data.code !== code || typeof data.template !== 'string') throw new Error('Unexpected template');
                current.loaded = data;
                textarea.value = data.template;
                renderControls();
                setPromptStatus(successMessage ? 'success' : 'secondary',
                    successMessage || t('browse.prompt.edit.help'));
            } catch (error) {
                if (selection !== current) return;
                retry.hidden = false;
                setPromptStatus('danger', errorMessage(error, t('browse.prompt.load.template.failed', code)));
            }
        }

        async function loadChoices() {
            retry.hidden = true;
            select.disabled = true;
            renderControls();
            setPromptStatus('secondary', t('browse.prompt.loading'));
            try {
                const response = await api.promptCategories();
                const groups = response.status === 404
                    ? {'': await api.prompts().then(readResponse)} : await readResponse(response);
                select.replaceChildren();
                let firstCode;
                const labels = {
                    SCORING: '📊 Scoring', EXTRACTION: '📄 Extraction',
                    REGULATION_MAPPING: '🏛️ Regulation Mapping', JUSTIFICATION: '📋 Justification'
                };
                for (const [category, entries] of Object.entries(groups)) {
                    if (!entries.length) continue;
                    let group = select;
                    if (category) {
                        group = document.createElement('optgroup');
                        group.label = labels[category] || category;
                        select.appendChild(group);
                    }
                    for (const entry of entries) {
                        const option = document.createElement('option');
                        option.value = entry.code;
                        option.textContent = entry.code + ' — ' + entry.name;
                        group.appendChild(option);
                        firstCode ??= entry.code;
                    }
                }
                if (!firstCode) {
                    setPromptStatus('secondary', t('browse.prompt.empty'));
                    return;
                }
                select.disabled = false;
                select.value = firstCode;
                await loadPrompt(firstCode);
            } catch (error) {
                retry.hidden = false;
                setPromptStatus('danger', errorMessage(error, t('browse.prompt.load.failed')));
            }
        }

        async function changePrompt(isReset) {
            const current = selection;
            if (!current?.loaded || current.code !== select.value || (isReset ? reset.disabled : save.disabled)) return;
            const text = textarea.value;
            const operation = (isReset ? api.deletePrompt(current.code) : api.savePrompt(current.code, text))
                .then(readResponse);
            writes.set(current.code, operation);
            renderControls();
            setPromptStatus('secondary', t('browse.prompt.updating'));
            let reload = false;
            try {
                await operation;
                if (selection !== current) return;
                if (isReset) {
                    reload = true;
                } else {
                    current.loaded = {...current.loaded, template: text, overridden: true};
                    setPromptStatus('success', t('browse.prompt.saved'));
                }
            } catch (error) {
                if (selection === current) {
                    setPromptStatus('danger', errorMessage(error,
                        t(isReset ? 'browse.prompt.reset.failed' : 'browse.prompt.save.failed', error.message)));
                }
            } finally {
                writes.delete(current.code);
                if (selection === current) renderControls();
            }
            if (reload) await loadPrompt(current.code, t('browse.prompt.reset.success'));
        }

        select.addEventListener('change', () => loadPrompt(select.value));
        retry.addEventListener('click', () => selection ? loadPrompt(select.value) : loadChoices());
        textarea.addEventListener('input', () => {
            renderControls();
            setPromptStatus('secondary', t(textarea.value.trim() ? 'browse.prompt.edit.help' : 'browse.prompt.blank'));
        });
        save.addEventListener('click', () => changePrompt(false));
        reset.addEventListener('click', () => changePrompt(true));
        loadChoices();
    }

    function setPromptStatus(type, msg) {
        const el = document.getElementById('promptStatusMsg');
        if (!el) return;
        if (!type || !msg) { el.innerHTML = ''; return; }
        el.innerHTML = '<span class="text-' + type + '">' + escapeHtml(msg) + '</span>';
    }

    // ── Manual Scoring Mode ───────────────────────────────────────────────────

    function enterManualScoringMode() {
        var text = document.getElementById('businessText').value.trim();
        if (!text) {
            showStatus('warning', t('browse.manual.enter.text'));
            return;
        }

        resetDiagramContext();
        // A new manual assessment must expose unassessed entries for editing.
        const relevanceFilter = document.getElementById('diagramRelevanceFilter');
        if (relevanceFilter) relevanceFilter.value = 'all';

        S.lastAnalysisScope = null;
        S.lastAnalysisReasonLength = null;
        S.lastAnalysisLanguage = null;
        S.activeAnalysisLanguage = null;
        S.analysisOperationId = null;
        S.analysisProviderId = null;
        window.TaxonomyAnalysisScope?.acceptResult?.(null);
        S.storedBusinessText = text;
        S.lastAnalyzedText = text;
        if (SC().clearDerivedAnalysisView) SC().clearDerivedAnalysisView();
        else SC().acceptRelationSearchReport?.(null);
        S.currentArchView = null;
        S.currentView = 'list';
        SC().applyLocalRawScores({}, true);
        S.currentReasons = {};
        S.currentRequirementEvidence = null;
        S.currentFunctionalDesign = null;
        S.currentNodeAssessments = {};
        S.currentSiblingAssessmentReviews = [];

        renderView(S.taxonomyData, null);
        // Manual scoring is an explicit expert action over the complete taxonomy.
        materializeAllTaxonomyNodes(null);
        addManualScoreInputs();

        showStatus('info', t('browse.manual.mode.info'));
        showManualApplyButton();
    }

    function addManualScoreInputs() {
        document.querySelectorAll('.tax-node').forEach(function(node) {
            var code = node.dataset ? node.dataset.code : null;
            if (!code) return;
            var header = node.querySelector(':scope > .tax-node-header');
            if (!header) return;

            var input = document.createElement('input');
            input.type = 'number';
            input.min = '0';
            input.max = '100';
            input.step = 'any';
            input.className = 'form-control form-control-sm manual-score-input';
            input.dataset.code = code;
            input.style.cssText = 'width:60px; display:inline-block; margin-left:8px;';
            input.title = t('browse.manual.score.input.title', code);
            input.addEventListener('click', function(e) { e.stopPropagation(); });
            header.appendChild(input);
        });
    }

    function showManualApplyButton() {
        var existing = document.getElementById('manualApplyBtn');
        if (existing) existing.remove();

        var container = document.getElementById('statusArea');
        if (!container) return;

        var btn = document.createElement('button');
        btn.id = 'manualApplyBtn';
        btn.className = 'btn btn-success btn-sm mt-2';
        btn.textContent = t('browse.manual.apply.btn');
        btn.addEventListener('click', applyManualScores);
        container.parentNode.insertBefore(btn, container.nextSibling);
    }

    function applyManualScores() {
        var scores = {};
        var reasons = {};
        for (const input of document.querySelectorAll('.manual-score-input')) {
            if (input.validity?.badInput || input.validity?.rangeUnderflow || input.validity?.rangeOverflow) {
                input.reportValidity();
                return;
            }
            if (!String(input.value).trim()) continue;
            const value = Number(input.value);
            if (!Number.isFinite(value) || value < 0 || value > 100) return;
            scores[input.dataset.code] = value;
            reasons[input.dataset.code] = t('browse.manual.reason');
        }

        if (Object.keys(scores).length === 0) {
            showStatus('warning', t('browse.manual.no.scores'));
            return;
        }

        document.dispatchEvent(new CustomEvent('taxonomy:analysis-manual-edit'));
        SC().applyLocalRawScores(scores, true);
        S.lastAnalysisScope = null;
        S.lastAnalysisReasonLength = null;
        S.lastAnalysisLanguage = null;
        S.activeAnalysisLanguage = null;
        window.TaxonomyAnalysisScope?.acceptResult?.(null);
        S.currentReasons = reasons;
        S.currentRequirementEvidence = null;
        S.currentFunctionalDesign = null;
        S.currentNodeAssessments = {};
        S.currentSiblingAssessmentReviews = [];
        window._taxonomyCurrentScores = S.currentScores;

        renderView(S.taxonomyData, S.currentScores);

        var exportGroup = document.getElementById('exportGroup');
        if (exportGroup) exportGroup.style.display = '';
        var exportHint = document.getElementById('exportHint');
        if (exportHint) exportHint.style.display = 'none';

        showStatus('success', t('browse.manual.applied', Object.keys(scores).length));

        // Remove score inputs and apply button
        document.querySelectorAll('.manual-score-input').forEach(function(el) {
            el.remove();
        });
        var applyBtn = document.getElementById('manualApplyBtn');
        if (applyBtn) applyBtn.remove();
    }

    // ── Public API for cross-module use ──────────────────────────────────────
    window.TaxonomyBrowse = {
        refreshDecisionValidity: refreshDecisionValidity,
        renderView: renderView,
        resetDiagramContext: resetDiagramContext,
        isRelevanceFilterActive: isRelevanceFilterActive,
        refreshContainerSummaries: refreshContainerSummaries,
        refreshAnalysisDuration: refreshAnalysisDuration,
        switchView: switchView,
        showStatus: showStatus,
        clearStatus: clearStatus,
        rememberStatusFeedback: rememberStatusFeedback,
        canShowStaleStatus: canShowStaleStatus,
        escapeHtml: escapeHtml,
        updateExportGroupVisibility: updateExportGroupVisibility,
        ensureNodeRendered: ensureNodeRendered,
        findRenderedNode: findRenderedNode,
        setNodeExpanded: setNodeExpanded,
        withTreeUpdateBatch: withTreeUpdateBatch,
        materializeChildren: materializeChildren,
        materializeAllTaxonomyNodes: materializeAllTaxonomyNodes
    };

})();

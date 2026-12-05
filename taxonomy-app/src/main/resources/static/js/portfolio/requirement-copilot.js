/* requirement-copilot.js – resilient, resumable full-analysis UI for saved requirements. */
(function () {
    'use strict';

    const match = window.location.pathname.match(/(?:^|\/)projects\/(\d+)\/requirements\/(\d+)$/);
    if (!match) return;

    const projectId = Number(match[1]);
    const requirementId = Number(match[2]);
    const locale = (new URLSearchParams(window.location.search).get('lang')
        || document.documentElement.lang || 'en').toLowerCase().startsWith('de') ? 'de' : 'en';
    const terminal = new Set(['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']);
    const active = new Set(['PENDING', 'RUNNING', 'RECONNECTING', 'CANCELLING']);

    let activeOperationId = null;
    let activeOperation = null;
    let pollingGeneration = 0;
    let manualCopilotReady = false;
    let architectureMutationAllowed = false;
    let analysisExecutionAllowed = false;
    let resuming = false;
    let cancelling = false;
    let statusUncertain = false;
    let controlsBusy = false;
    let lastAnnouncement = null;
    let lastServerContact = null;
    let consecutivePollFailures = 0;
    let continuationGeneration = 0;
    let decisionExportGeneration = 0;
    let journalRecovery = null;

    const copy = {
        en: {
            PENDING: 'Pending', RUNNING: 'Running', SUCCESS: 'Successful', PARTIAL: 'Partial result',
            FAILED: 'Failed', CANCELLED: 'Cancelled', CANCELLING: 'Cancelling', RECONNECTING: 'Reconnecting',
            title: 'Copilot full analysis', run: 'Run full analysis', cancel: 'Cancel', resume: 'Resume processing',
            newRun: 'Start a new full analysis',
            newRunHint: 'Starts a new analysis with the selected profile. This requires new AI calls and may incur additional costs and processing time.',
            resumeHint: 'Resume interrupted processing with this operation’s saved settings.',
            recovery: 'Processing interrupted?',
            recoveryHint: 'During normal processing, wait for the result. After an interruption, the saved status may still show pending or running. Resume only to recover that same operation with its saved settings. Status observation continues automatically.',
            permission: 'Business editing and analysis execution permissions are required.',
            manualUnavailable: 'Manual full analysis is not ready. Check the configured AI provider and its availability.',
            autopilotDisabled: 'Autopilot is disabled. Automatic execution must be enabled explicitly in the deployment configuration.',
            automationHelp: 'Copilot and Autopilot setup',
            profile: 'Profile', standard: 'Standard', full: 'Full', exhaustive: 'Exhaustive',
            force: 'Force a new run even when the current state was already analysed',
            autopilotReady: 'Autopilot active: new requirement versions are analysed automatically.',
            autopilotOff: 'Autopilot is not active',
            review: 'Human review remains required for mappings, responsibilities, solution/product selection, procurement and branch merge.',
            failed: 'Copilot operation failed', completed: 'Copilot completed. Opening the selected immutable snapshot…',
            pass: 'passes complete', provider: 'AI target', operation: 'Operation', phase: 'Phase',
            snapshot: 'Selected snapshot',
            lastContact: 'Last server contact', queued: 'Waiting for analysis capacity',
            scoring: 'The current verification pass is being evaluated', finalizing: 'Selecting and enriching the best immutable result',
            completedPhase: 'Completed and ready for review',
            partialPhase: 'Completed with partial results', failedPhase: 'Failed', cancelledPhase: 'Cancelled',
            queuedMessage: 'Copilot is queued ({completed}/{total} passes complete).',
            scoringMessage: 'Copilot is analyzing the requirement ({completed}/{total} passes complete).',
            runningReturnHint: 'You can leave this page and return later.',
            runningRecoveryHint: 'If processing was interrupted, use “Processing interrupted?” to review the recovery options.',
            finalizingMessage: 'Copilot is finalizing the recorded analysis results.',
            successMessage: 'Full analysis is complete and ready for human review.',
            partialMessage: 'Analysis completed with partial results; review warnings and failed passes.',
            failedMessage: 'All Copilot passes failed. The persisted jobs can be retried safely.',
            cancelledMessage: 'Copilot was cancelled. Completed immutable snapshots remain available.',
            reconnecting: 'The server status cannot currently be reached. The analysis has not been declared failed; Taxonomy is reconnecting.',
            reconnectAttempt: 'Reconnect attempt', cancelling: 'Cancellation requested. Waiting for the authoritative terminal state…',
            retryStatus: 'Retry status connection now', openResult: 'Open result',
            continueAnalysis: 'Continue', continuePass: 'verification pass',
            continueHint: 'Continue reuses saved answers within the remaining total relationship budget. Automatic continuation may extend the initial budget in the same operation. Open domain questions remain open.',
            continuePending: 'Continuing the selected analysis pass…',
            continueUnavailable: 'Continuation unavailable',
            exportTitle: 'Report export', exportRunning: 'Generating and validating the requested export…',
            exportSuccess: 'Export created', exportFailed: 'Export failed', exportCancelled: 'Export cancelled', bytes: 'bytes'
        },
        de: {
            PENDING: 'Ausstehend', RUNNING: 'Wird ausgeführt', SUCCESS: 'Erfolgreich', PARTIAL: 'Teilergebnis',
            FAILED: 'Fehlgeschlagen', CANCELLED: 'Abgebrochen', CANCELLING: 'Wird abgebrochen',
            RECONNECTING: 'Verbindung wird wiederhergestellt',
            title: 'Copilot-Vollanalyse', run: 'Vollanalyse starten', cancel: 'Abbrechen', resume: 'Verarbeitung fortsetzen',
            newRun: 'Neue Vollanalyse starten',
            newRunHint: 'Startet eine neue Analyse mit dem gewählten Profil. Dafür sind erneute KI-Aufrufe erforderlich; zusätzliche Kosten und Bearbeitungszeit können entstehen.',
            resumeHint: 'Unterbrochene Verarbeitung mit den gespeicherten Einstellungen dieses Vorgangs fortsetzen.',
            recovery: 'Verarbeitung unterbrochen?',
            recoveryHint: 'Warten Sie bei laufender Verarbeitung auf das Ergebnis. Nach einer Unterbrechung kann der gespeicherte Status weiterhin ausstehend oder laufend anzeigen. Setzen Sie nur zur Wiederherstellung denselben Vorgang mit seinen gespeicherten Einstellungen fort. Der Status wird weiterhin automatisch abgefragt.',
            permission: 'Berechtigungen für fachliche Bearbeitung und Analyseausführung sind erforderlich.',
            manualUnavailable: 'Die manuelle Vollanalyse ist nicht bereit. Prüfen Sie das konfigurierte KI-Ziel und seine Verfügbarkeit.',
            autopilotDisabled: 'Autopilot ist deaktiviert. Automatische Ausführung muss in der Bereitstellungskonfiguration ausdrücklich aktiviert werden.',
            automationHelp: 'Copilot und Autopilot einrichten',
            profile: 'Profil', standard: 'Standard', full: 'Vollständig', exhaustive: 'Umfassend',
            force: 'Neuen Lauf erzwingen, auch wenn dieser Stand bereits analysiert wurde',
            autopilotReady: 'Autopilot aktiv: Neue Anforderungsversionen werden automatisch analysiert.',
            autopilotOff: 'Autopilot ist nicht aktiv',
            review: 'Menschliche Prüfung bleibt erforderlich für Zuordnungen, Zuständigkeiten, Lösungs-/Produktauswahl, Beschaffung und Branch-Merge.',
            failed: 'Die Copilot-Operation ist fehlgeschlagen', completed: 'Copilot abgeschlossen. Der ausgewählte unveränderliche Snapshot wird geöffnet…',
            pass: 'Durchläufe abgeschlossen', provider: 'KI-Ziel', operation: 'Vorgang', phase: 'Phase',
            snapshot: 'Ausgewählter Snapshot',
            lastContact: 'Letzter Serverkontakt', queued: 'Warten auf freie Analysekapazität',
            scoring: 'Der aktuelle Prüfdurchlauf wird bewertet', finalizing: 'Das beste unveränderliche Ergebnis wird ausgewählt und ergänzt',
            completedPhase: 'Abgeschlossen und zur Prüfung bereit',
            partialPhase: 'Mit Teilergebnissen abgeschlossen', failedPhase: 'Fehlgeschlagen', cancelledPhase: 'Abgebrochen',
            queuedMessage: 'Copilot wartet auf die Analyse ({completed}/{total} Durchläufe abgeschlossen).',
            scoringMessage: 'Copilot analysiert die Anforderung ({completed}/{total} Durchläufe abgeschlossen).',
            runningReturnHint: 'Sie können diese Seite verlassen und später zurückkehren.',
            runningRecoveryHint: 'Bei einer Unterbrechung prüfen Sie die Wiederherstellungsoptionen unter „Verarbeitung unterbrochen?“.',
            finalizingMessage: 'Copilot schließt die Verarbeitung der gespeicherten Analyseergebnisse ab.',
            successMessage: 'Die Vollanalyse ist abgeschlossen und zur menschlichen Prüfung bereit.',
            partialMessage: 'Die Analyse wurde mit Teilergebnissen abgeschlossen. Prüfen Sie Warnungen und fehlgeschlagene Durchläufe.',
            failedMessage: 'Alle Copilot-Durchläufe sind fehlgeschlagen. Die gespeicherten Aufträge können sicher erneut versucht werden.',
            cancelledMessage: 'Copilot wurde abgebrochen. Abgeschlossene unveränderliche Snapshots bleiben verfügbar.',
            reconnecting: 'Der Serverstatus ist momentan nicht erreichbar. Die Analyse wurde nicht als fehlgeschlagen erklärt; Taxonomy stellt die Verbindung wieder her.',
            reconnectAttempt: 'Wiederverbindungsversuch', cancelling: 'Abbruch angefordert. Warten auf den autoritativen Endzustand…',
            retryStatus: 'Statusverbindung jetzt erneut versuchen', openResult: 'Ergebnis öffnen',
            continueAnalysis: 'Fortsetzen', continuePass: 'Prüfdurchlauf',
            continueHint: 'Fortsetzen nutzt gespeicherte Antworten und das verbleibende Gesamtbudget der Relationssuche. Automatisches Fortsetzen kann das Startbudget im selben Vorgang erweitern. Offene fachliche Fragen bleiben offen.',
            continuePending: 'Der ausgewählte Prüfdurchlauf wird fortgesetzt…',
            continueUnavailable: 'Fortsetzung nicht verfügbar',
            exportTitle: 'Berichtsexport', exportRunning: 'Der angeforderte Export wird erzeugt und geprüft…',
            exportSuccess: 'Export erstellt', exportFailed: 'Export fehlgeschlagen', exportCancelled: 'Export abgebrochen', bytes: 'Bytes'
        }
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initialize);
    } else {
        initialize();
    }

    function t(key) { return copy[locale][key] || copy.en[key] || key; }

    async function initialize() {
        ensureSurface();
        translate();
        installControlInventory();
        setControls(false);
        document.getElementById('copilotRun')?.addEventListener('click', start);
        document.getElementById('copilotCancel')?.addEventListener('click', cancel);
        document.getElementById('copilotResume')?.addEventListener('click', resume);
        document.getElementById('copilotRecovery')?.addEventListener('toggle', updateRecoveryControls);
        document.getElementById('copilotRetryStatus')?.addEventListener('click', retryStatusConnection);
        document.addEventListener('click', interceptDecisionReportExport, true);

        let detailReady = false;
        try {
            if (window.TaxonomyRequirementDetail?.whenReady) await window.TaxonomyRequirementDetail.whenReady();
            detailReady = true;
            const recoverySurface = document.getElementById('copilotJournalRecovery');
            if (recoverySurface) journalRecovery = window.TaxonomyPortfolioRecovery?.attach({
                element: recoverySurface, projectId, requirementId, locale, api: window.TaxonomyPortfolioApi,
                allowed: () => architectureMutationAllowed && analysisExecutionAllowed
                    && !resuming && !cancelling && !statusUncertain
                    && !['CANCELLED', 'CANCELLING'].includes(activeOperation?.status),
                onRecovered: () => resume(true),
                onObserved: observeRecoveredOperation
            });
            const [status, latest, account] = await Promise.all([
                api().status(),
                api().latest(projectId, requirementId),
                Promise.resolve(window.TaxonomyPortfolioApi?.getAccount?.()).catch(() => null)
            ]);
            architectureMutationAllowed = account?.architectureMutationAllowed === true;
            analysisExecutionAllowed = account?.analysisExecutionAllowed === true;
            renderPolicy(status);
            if (latest) {
                lastServerContact = new Date();
                renderOperation(latest);
                if (!terminal.has(latest.status)) startPolling(latest.operationId);
            }
        } catch (error) {
            if (error?.code === 'ABORTED') return;
            // The requirement has already focused its own error when initial source loading fails.
            showError(error, detailReady);
        }
    }

    function ensureSurface() {
        if (document.getElementById('requirementCopilotCard')) return;
        const main = document.getElementById('requirementMain');
        const anchor = main?.querySelector('section.card');
        if (!main || !anchor) return;

        const section = document.createElement('section');
        section.id = 'requirementCopilotCard';
        section.className = 'card shadow-sm mb-3 border-primary';
        section.setAttribute('aria-labelledby', 'copilotHeading');
        section.innerHTML = `
            <div class="card-header d-flex flex-wrap justify-content-between gap-2 align-items-center">
                <h2 id="copilotHeading" class="h5 mb-0">Copilot full analysis</h2>
                <div id="copilotPolicy"></div>
            </div>
            <div class="card-body">
                <div id="copilotError" class="alert alert-danger d-none" role="alert" tabindex="-1"></div>
                <div class="row g-3 align-items-end">
                    <div class="col-12 col-md-3">
                        <label id="copilotProfileLabel" for="copilotProfile" class="form-label">Profile</label>
                        <select id="copilotProfile" class="form-select">
                            <option id="copilotProfileStandard" value="STANDARD">Standard</option>
                            <option id="copilotProfileFull" value="FULL" selected>Full</option>
                            <option id="copilotProfileExhaustive" value="EXHAUSTIVE">Exhaustive</option>
                        </select>
                    </div>
                    <div class="col-12 col-md-5">
                        <div class="form-check">
                            <input id="copilotForce" class="form-check-input" type="checkbox">
                            <label id="copilotForceLabel" class="form-check-label" for="copilotForce">
                                Force a new run even when the current state was already analysed
                            </label>
                        </div>
                    </div>
                    <div class="col-12 col-md-4 d-flex gap-2 flex-wrap">
                        <button id="copilotRun" type="button" class="btn btn-primary">
                            <span id="copilotRunSpinner" class="spinner-border spinner-border-sm d-none" aria-hidden="true"></span>
                            <span id="copilotRunLabel">Run full analysis</span>
                        </button>
                        <button id="copilotCancel" type="button" class="btn btn-outline-danger" disabled>Cancel</button>
                    </div>
                </div>
                <p id="copilotNewRunHint" class="small text-body-secondary mt-2 mb-0 d-none"></p>
                <details id="copilotRecovery" class="mt-3 d-none">
                    <summary id="copilotRecoveryHeading">Processing interrupted?</summary>
                    <p id="copilotRecoveryHint" class="small text-body-secondary mt-2 mb-2"></p>
                    <button id="copilotResume" type="button" class="btn btn-outline-primary" disabled
                            aria-describedby="copilotRecoveryHint">Resume processing</button>
                    <div id="copilotJournalRecovery"></div>
                </details>
                <p id="copilotReviewBoundary" class="small text-body-secondary mt-3 mb-0"></p>
                <div id="copilotOperation" class="border rounded p-3 mt-3 d-none" role="status" aria-live="polite"
                     data-operation-surface="copilot">
                    <div class="d-flex flex-wrap justify-content-between gap-2 align-items-start">
                        <div>
                            <strong id="copilotOperationStatus"></strong>
                            <div id="copilotOperationPhase" class="small text-body-secondary"></div>
                        </div>
                        <span id="copilotOperationProvider" class="small text-body-secondary"></span>
                    </div>
                    <p id="copilotOperationMessage" class="mb-2 mt-2"></p>
                    <div id="copilotProgress" class="progress" role="progressbar" aria-label="Copilot progress">
                        <div id="copilotProgressBar" class="progress-bar progress-bar-striped progress-bar-animated"></div>
                    </div>
                    <div id="copilotOperationProgress" class="small text-body-secondary mt-1"></div>
                    <div id="copilotDetailedProgress" class="small mt-2" aria-live="polite"></div>
                    <div id="copilotResultActions"
                         class="d-none flex-wrap justify-content-between align-items-center gap-2 mt-3 p-2 border rounded bg-body-tertiary">
                        <span id="copilotSelectedSnapshot" class="small text-body-secondary"></span>
                        <a id="copilotOpenResult" class="btn btn-sm btn-outline-primary" href="#">Open result</a>
                    </div>
                    <div id="copilotContinuationActions" class="d-none mt-3 border rounded p-2"
                         aria-live="polite"></div>
                    <div class="d-flex flex-wrap justify-content-between gap-2 mt-2 small text-body-secondary">
                        <span id="copilotOperationId"></span>
                        <span id="copilotLastContact"></span>
                    </div>
                    <div id="copilotReconnect" class="alert alert-warning py-2 px-3 mt-3 mb-0 d-none" role="status">
                        <span id="copilotReconnectMessage"></span>
                        <button id="copilotRetryStatus" type="button" class="btn btn-sm btn-outline-warning ms-2"></button>
                    </div>
                </div>
            </div>`;
        anchor.insertAdjacentElement('afterend', section);
    }

    function translate() {
        setText('copilotHeading', t('title'));
        setText('copilotRunLabel', t('run'));
        setText('copilotNewRunHint', t('newRunHint'));
        setText('copilotCancel', t('cancel'));
        setText('copilotResume', t('resume'));
        setText('copilotRecoveryHeading', t('recovery'));
        setText('copilotRecoveryHint', t('recoveryHint'));
        document.getElementById('copilotResume')?.setAttribute('title', t('resumeHint'));
        setText('copilotProfileLabel', t('profile'));
        setText('copilotProfileStandard', t('standard'));
        setText('copilotProfileFull', t('full'));
        setText('copilotProfileExhaustive', t('exhaustive'));
        setText('copilotForceLabel', t('force'));
        setText('copilotReviewBoundary', t('review'));
        setText('copilotRetryStatus', t('retryStatus'));
        setText('copilotOpenResult', t('openResult'));
    }

    function installControlInventory() {
        markControl('copilotProfile', 'profile', 'toggle');
        markControl('copilotForce', 'force-new-run', 'toggle');
        markControl('copilotRun', 'run-full-analysis', 'operation');
        markControl('copilotCancel', 'cancel-full-analysis', 'cancel');
        markControl('copilotResume', 'resume-full-analysis', 'operation');
        markControl('copilotRecovery', 'recover-interrupted-operation', 'toggle');
        markControl('copilotRetryStatus', 'retry-status-connection', 'operation');
        markControl('copilotOpenResult', 'open-selected-result', 'navigation');
    }

    function markControl(id, control, outcome) {
        const element = document.getElementById(id);
        if (!element) return;
        element.dataset.sessionControl = control;
        element.dataset.sessionTestOutcome = outcome;
    }

    async function start() {
        if (!manualCopilotReady || controlsBusy) return;
        const recovery = document.getElementById('copilotRecovery');
        if (recovery) recovery.open = false;
        stopPolling();
        setControls(true);
        clearError();
        hideReconnect();
        try {
            const profile = document.getElementById('copilotProfile')?.value || 'FULL';
            const operation = await api().start(projectId, requirementId, {
                profile: profile,
                verificationPasses: profile === 'EXHAUSTIVE' ? 2 : 1,
                force: newRunRequired() || Boolean(document.getElementById('copilotForce')?.checked),
                proposeSolutions: profile !== 'STANDARD',
                proposeProducts: profile !== 'STANDARD'
            });
            lastServerContact = new Date();
            activeOperation = operation;
            renderOperation(operation);
            if (!terminal.has(operation.status)) startPolling(operation.operationId);
            else handleTerminal(operation);
        } catch (error) {
            if (error?.code === 'ABORTED') return;
            showError(error);
            setControls(false);
        }
    }

    async function cancel() {
        if (!activeOperationId || !analysisExecutionAllowed || resuming || cancelling || statusUncertain
                || !activeOperation || terminal.has(activeOperation.status)) return;
        cancelling = true;
        let superseded = false;
        clearError();
        renderOperation(activeOperation, false);
        setControls(true);
        try {
            const operation = await api().cancel(projectId, activeOperationId);
            lastServerContact = new Date();
            activeOperation = operation;
            renderOperation(operation);
            if (terminal.has(operation.status)) {
                stopPolling();
                handleTerminal(operation);
            } else {
                startPolling(activeOperationId);
            }
        } catch (error) {
            if (error?.code === 'ABORTED') {superseded = true; return;}
            showError(error);
            // A lost response may already have cancelled work. Reconcile without repeating the command.
            try {
                const current = await api().get(projectId, activeOperationId);
                lastServerContact = new Date();
                renderOperation(current);
                if (terminal.has(current.status)) {
                    stopPolling();
                    handleTerminal(current);
                } else startPolling(current.operationId);
            } catch (statusError) {
                if (statusError?.code === 'ABORTED') {superseded = true; return;}
                renderReconnect(statusError, ++consecutivePollFailures);
                startPolling(activeOperationId);
            }
        } finally {
            cancelling = false;
            if (!superseded) {
                if (!statusUncertain) renderOperation(activeOperation, false);
                else setControls(Boolean(activeOperation && !terminal.has(activeOperation.status)));
            }
        }
    }

    async function resume(recovered = false) {
        const admittedRecovery = recovered === true && architectureMutationAllowed && analysisExecutionAllowed
            && !resuming && !cancelling && !statusUncertain;
        if (!activeOperationId || !(admittedRecovery || resumeAllowed())) return;
        stopPolling();
        resuming = true;
        let superseded = false;
        setControls(true);
        clearError();
        hideReconnect();
        try {
            const operation = await api().resume(projectId, activeOperationId);
            lastServerContact = new Date();
            const recovery = document.getElementById('copilotRecovery');
            if (recovery) recovery.open = false;
            renderOperation(operation);
            if (terminal.has(operation.status)) handleTerminal(operation);
            else startPolling(operation.operationId);
        } catch (error) {
            if (error?.code === 'ABORTED') {superseded = true; return;}
            showError(error);
            // An uncertain response can already have resumed work. Only observe it.
            try {
                const current = await api().get(projectId, activeOperationId);
                lastServerContact = new Date();
                renderOperation(current);
                if (terminal.has(current.status)) handleTerminal(current);
                else startPolling(current.operationId);
            } catch (statusError) {
                if (statusError?.code === 'ABORTED') {superseded = true; return;}
                renderReconnect(statusError, ++consecutivePollFailures);
                startPolling(activeOperationId);
            }
        } finally {
            resuming = false;
            if (!superseded) setControls(Boolean(activeOperation && !terminal.has(activeOperation.status)));
        }
    }

    async function observeRecoveredOperation() {
        const operationId = activeOperationId;
        if (!operationId) return;
        try {
            const operation = await api().get(projectId, operationId);
            if (activeOperationId !== operationId) return;
            lastServerContact = new Date();
            renderOperation(operation);
            if (terminal.has(operation.status)) handleTerminal(operation);
            else startPolling(operationId);
        } catch (error) {
            if (error?.code === 'ABORTED' || activeOperationId !== operationId) return;
            renderReconnect(error, ++consecutivePollFailures);
            startPolling(operationId);
        }
    }

    function startPolling(operationId) {
        if (!operationId) return;
        pollingGeneration += 1;
        const generation = pollingGeneration;
        activeOperationId = operationId;
        poll(operationId, generation);
    }

    function stopPolling() {
        pollingGeneration += 1;
    }

    async function poll(operationId, generation) {
        while (generation === pollingGeneration) {
            await delay(consecutivePollFailures > 0
                ? Math.min(15000, 1500 * Math.pow(2, consecutivePollFailures - 1))
                : 1500);
            if (generation !== pollingGeneration) return;

            try {
                const operation = await api().get(projectId, operationId);
                if (generation !== pollingGeneration || operation.operationId !== operationId) return;
                consecutivePollFailures = 0;
                lastServerContact = new Date();
                activeOperation = operation;
                hideReconnect();
                renderOperation(operation);
                if (terminal.has(operation.status)) {
                    stopPolling();
                    handleTerminal(operation);
                    return;
                }
            } catch (error) {
                if (error?.code === 'ABORTED') return;
                if (generation !== pollingGeneration) return;
                consecutivePollFailures += 1;
                renderReconnect(error, consecutivePollFailures);
            }
        }
    }

    function retryStatusConnection() {
        if (!activeOperationId) return;
        consecutivePollFailures = 0;
        startPolling(activeOperationId);
    }

    function handleTerminal(operation) {
        setControls(false);
        if (operation.status === 'SUCCESS' && operation.selectedSnapshotId) {
            announce(t('completed'));
            window.setTimeout(function () {
                const url = new URL(window.location.href);
                url.searchParams.set('snapshot', operation.selectedSnapshotId);
                url.searchParams.set('lang', locale);
                window.location.replace(url);
            }, 600);
        }
    }

    function renderPolicy(status) {
        const target = document.getElementById('copilotPolicy');
        if (!target || !status) return;
        const cls = status.autopilotReady ? 'text-bg-success' : 'text-bg-secondary';
        const disabledInstruction = status.reason === 'Autopilot is disabled. Set TAXONOMY_AI_AUTOPILOT_ENABLED=true to opt in.';
        const reason = disabledInstruction ? t('autopilotDisabled') : (status.reason || '');
        const mayRun = architectureMutationAllowed && analysisExecutionAllowed;
        manualCopilotReady = Boolean(status.manualCopilotReady && mayRun);
        const unavailable = manualCopilotReady ? '' : mayRun ? t('manualUnavailable') : t('permission');
        const helpPath = '/?lang=' + locale + '#help/COPILOT_AUTOPILOT';
        const helpUrl = window.TaxonomyI18n?.resolveUrl?.(helpPath) || helpPath;
        target.innerHTML = '<span class="badge ' + cls + '">'
            + escapeHtml(status.autopilotReady ? t('autopilotReady') : t('autopilotOff'))
            + '</span><div class="small text-body-secondary mt-1">'
            + escapeHtml(reason) + (disabledInstruction ? ' <a href="' + escapeHtml(helpUrl)
                + '" target="_blank" rel="noopener noreferrer">' + escapeHtml(t('automationHelp')) + '</a>' : '') + '</div>'
            + (unavailable ? '<div id="copilotManualAvailability" class="small mt-1">' + escapeHtml(unavailable) + '</div>' : '');
        const button = document.getElementById('copilotRun');
        if (button) {
            button.title = unavailable;
            if (unavailable) button.setAttribute('aria-describedby', 'copilotManualAvailability');
            else button.removeAttribute('aria-describedby');
        }
        setControls(Boolean(activeOperation && !terminal.has(activeOperation.status)));
    }

    function primaryOperationMessage(operation) {
        if (!operation) return '';
        const status = String(operation.status || '').toUpperCase();
        if (status !== 'FAILED' && status !== 'PARTIAL') {
            return operation.message || '';
        }
        const evidence = [];
        (Array.isArray(operation.jobs) ? operation.jobs : []).forEach(job => {
            (Array.isArray(job.items) ? job.items : []).forEach(item => {
                if (item && item.errorMessage) evidence.push(String(item.errorMessage));
            });
            if (job && job.errorSummary) evidence.push(String(job.errorSummary));
        });
        if (operation.message) evidence.push(String(operation.message));
        const unique = evidence.map(value => value.trim()).filter(Boolean)
            .filter((value, index, values) => values.indexOf(value) === index);
        return unique.find(value => value.includes('PROMPT_BUDGET_EXCEEDED'))
            || unique[0] || t('failed');
    }

    function localizedOperationMessage(operation) {
        const message = primaryOperationMessage(operation);
        const counts = value => value.replace('{completed}', String(operation.completedPasses))
            .replace('{total}', String(operation.verificationPasses));
        // Only known routine messages are translated. Provider diagnostics and error codes stay verbatim.
        const recoverySuffix = " If execution was interrupted, check the item's journal recovery; "
            + 'a live claim must expire and uncertain provider attempts need an explicit decision.';
        if (message === counts(copy.en.scoringMessage) + recoverySuffix) {
            return counts(t('scoringMessage')) + ' ' + t('runningReturnHint')
                + (recoveryAvailable() ? ' ' + t('runningRecoveryHint') : '');
        }
        const key = ['queuedMessage', 'scoringMessage', 'finalizingMessage', 'successMessage',
            'partialMessage', 'failedMessage', 'cancelledMessage']
            .find(key => counts(copy.en[key]) === message);
        return key ? counts(t(key)) : message;
    }

    function renderOperation(operation, authoritative = true) {
        if (!operation) return;
        if (authoritative) {
            if (activeOperationId !== operation.operationId) {
                const recovery = document.getElementById('copilotRecovery');
                if (recovery) recovery.open = false;
            }
            activeOperationId = operation.operationId;
            activeOperation = operation;
            statusUncertain = false;
            hideReconnect();
        }
        const displayed = cancelling && !terminal.has(operation.status)
            ? Object.assign({}, operation, {status: 'CANCELLING', message: t('cancelling')}) : operation;
        const panel = document.getElementById('copilotOperation');
        panel?.classList.remove('d-none');
        panel?.setAttribute('data-operation-id', operation.operationId || '');
        panel?.setAttribute('data-operation-status', displayed.status || '');

        const status = String(displayed.status || '');
        const message = localizedOperationMessage(displayed);
        if (panel) {
            panel.setAttribute('role', status === 'FAILED' ? 'alert' : 'status');
            panel.setAttribute('aria-live', status === 'FAILED' ? 'assertive' : 'polite');
        }
        if (status === 'FAILED') clearError();
        setText('copilotOperationStatus', t(status) || '—');
        setText('copilotOperationMessage', message);
        setText('copilotOperationProvider', t('provider') + ': ' + (operation.provider || '—'));
        setText('copilotOperationId', t('operation') + ': ' + (operation.operationId || '—'));
        setText('copilotLastContact', t('lastContact') + ': ' + formatTime(lastServerContact));

        const phase = operationPhase(displayed);
        setText('copilotOperationPhase', t('phase') + ': ' + phase.label);
        renderProgress(displayed, phase);
        renderResultAction(operation);
        renderContinuationActions(operation);
        journalRecovery?.update(operation);

        setControls(!terminal.has(operation.status));
        announce(message + ' ' + operation.completedPasses
            + '/' + operation.verificationPasses);
        if (authoritative) window.TaxonomyCopilotProgress?.update?.({operation,
            element: document.getElementById('copilotDetailedProgress'), locale});
    }

    function renderResultAction(operation) {
        const surface = document.getElementById('copilotResultActions');
        const snapshot = document.getElementById('copilotSelectedSnapshot');
        const link = document.getElementById('copilotOpenResult');
        if (!surface || !snapshot || !link) return;

        const status = String(operation?.status || '').toUpperCase();
        const snapshotId = String(operation?.selectedSnapshotId || '').trim();
        const available = (status === 'SUCCESS' || status === 'PARTIAL')
            && snapshotId.length > 0;
        surface.classList.toggle('d-none', !available);
        surface.classList.toggle('d-flex', available);
        if (!available) {
            snapshot.textContent = '';
            link.removeAttribute('href');
            link.removeAttribute('aria-label');
            return;
        }

        snapshot.textContent = t('snapshot') + ': ' + snapshotId;
        const resultUrl = new URL(window.location.href);
        resultUrl.searchParams.set('snapshot', snapshotId);
        resultUrl.searchParams.set('lang', locale);
        link.href = resultUrl.pathname + resultUrl.search + resultUrl.hash;
        link.setAttribute('aria-label', t('openResult') + ': ' + snapshotId);
    }

    async function renderContinuationActions(operation) {
        const generation = ++continuationGeneration;
        const surface = document.getElementById('copilotContinuationActions');
        if (!surface) return;
        surface.replaceChildren();
        surface.classList.add('d-none');
        if (operation.status !== 'PARTIAL') return;
        const candidates = (operation.jobs || []).flatMap(function (job, index) {
            return (job.items || []).filter(item => item.status === 'PARTIAL' && item.snapshotId)
                .map(item => ({ job: job, item: item, pass: index + 1 }));
        });
        if (!candidates.length) return;
        const results = await Promise.allSettled(candidates.map(candidate =>
            window.TaxonomyPortfolioApi.getAnalysisContinuation(projectId, candidate.job.id, candidate.item.id)));
        if (generation !== continuationGeneration || activeOperation?.operationId !== operation.operationId) return;
        surface.classList.remove('d-none');
        if (results.some(result => result.status === 'fulfilled' && result.value?.available)) {
            const hint = document.createElement('p');
            hint.className = 'small mb-2';
            hint.textContent = t('continueHint');
            surface.appendChild(hint);
        }
        results.forEach(function (result, index) {
            const candidate = candidates[index];
            const decision = result.status === 'fulfilled' ? result.value : null;
            const row = document.createElement('div');
            row.className = 'd-flex flex-wrap align-items-center gap-2 mb-2';
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'btn btn-sm btn-outline-primary';
            button.textContent = t('continueAnalysis') + ' · ' + t('continuePass') + ' ' + candidate.pass;
            button.disabled = controlsBusy || !analysisExecutionAllowed || decision?.available !== true;
            button.dataset.sessionControl = 'continue-analysis-pass';
            button.dataset.continuationAvailable = decision?.available === true ? 'true' : 'false';
            button.dataset.sessionTestOutcome = 'operation';
            button.dataset.jobId = candidate.job.id;
            button.dataset.itemId = candidate.item.id;
            button.addEventListener('click', () => continueAnalysis(candidate, decision));
            row.appendChild(button);
            if (!decision?.available) {
                const reason = document.createElement('span');
                reason.className = 'small text-body-secondary';
                reason.textContent = decision?.reason || result.reason?.message || t('continueUnavailable');
                row.appendChild(reason);
            }
            surface.appendChild(row);
        });
    }

    async function continueAnalysis(candidate, decision) {
        if (controlsBusy || !analysisExecutionAllowed || !decision?.available || activeOperation?.status !== 'PARTIAL') return;
        ++continuationGeneration;
        document.getElementById('copilotContinuationActions')?.querySelectorAll('button')
            .forEach(button => { button.disabled = true; });
        setControls(true);
        clearError();
        announce(t('continuePending'));
        try {
            await window.TaxonomyPortfolioApi.continueAnalysis(projectId, candidate.job.id, candidate.item.id, decision);
            // The explicit pass command also admits retained-operation finalization for an authorized editor.
            // A status read never selects/enriches a result, and an analyst cannot borrow business-write authority.
            const operation = architectureMutationAllowed
                ? await api().resume(projectId, activeOperationId)
                : await api().get(projectId, activeOperationId);
            lastServerContact = new Date();
            renderOperation(operation);
            if (terminal.has(operation.status)) handleTerminal(operation);
            else startPolling(operation.operationId);
        } catch (error) {
            if (error?.code === 'ABORTED') return;
            showError(error);
            // A lost response may already have queued the cycle. Observe; never repeat the POST.
            try {
                const current = await api().get(projectId, activeOperationId);
                renderOperation(current);
                if (terminal.has(current.status)) handleTerminal(current);
                else startPolling(current.operationId);
            } catch (statusError) {
                if (statusError?.code === 'ABORTED') return;
                renderReconnect(statusError, ++consecutivePollFailures);
                startPolling(activeOperationId);
            }
        }
    }

    function operationPhase(operation) {
        const jobs = Array.isArray(operation.jobs) ? operation.jobs : [];
        const running = jobs.find(job => job.status === 'RUNNING');
        const pending = jobs.find(job => job.status === 'PENDING');
        const status = String(operation.status || '').toUpperCase();
        if (status === 'CANCELLING') return { key: 'CANCELLING', label: t('cancelling'), indeterminate: true };
        if (status === 'RECONNECTING') return { key: 'RECONNECTING', label: t('reconnecting'), indeterminate: true };
        if (status === 'SUCCESS') return { key: 'COMPLETED', label: t('completedPhase'), indeterminate: false };
        if (status === 'PARTIAL') return { key: 'PARTIAL', label: t('partialPhase'), indeterminate: false };
        if (status === 'FAILED') return { key: 'FAILED', label: t('failedPhase'), indeterminate: false };
        if (status === 'CANCELLED') return { key: 'CANCELLED', label: t('cancelledPhase'), indeterminate: false };
        if (status === 'PENDING') return { key: 'QUEUED', label: t('queued'), indeterminate: true };
        if (running) return { key: 'SCORING', label: t('scoring'), indeterminate: true };
        if (pending) return { key: 'QUEUED', label: t('queued'), indeterminate: true };
        if (status === 'RUNNING') return { key: 'FINALIZING', label: t('finalizing'), indeterminate: true };
        return { key: 'QUEUED', label: t('queued'), indeterminate: true };
    }

    function renderProgress(operation, phase) {
        const total = Math.max(1, Number(operation.verificationPasses) || 1);
        const completed = Math.max(0, Number(operation.completedPasses) || 0);
        const percentage = Math.max(0, Math.min(100, Math.round(100 * completed / total)));
        const progress = document.getElementById('copilotProgress');
        const bar = document.getElementById('copilotProgressBar');
        if (!progress || !bar) return;

        if (phase.indeterminate && !terminal.has(operation.status)) {
            progress.removeAttribute('aria-valuemin');
            progress.removeAttribute('aria-valuemax');
            progress.removeAttribute('aria-valuenow');
            progress.setAttribute('aria-valuetext', phase.label + '; ' + completed + ' / ' + total + ' ' + t('pass'));
            bar.className = 'progress-bar progress-bar-striped progress-bar-animated';
            bar.style.width = Math.max(12, percentage) + '%';
        } else {
            progress.setAttribute('aria-valuemin', '0');
            progress.setAttribute('aria-valuemax', '100');
            progress.setAttribute('aria-valuenow', String(percentage));
            progress.removeAttribute('aria-valuetext');
            bar.className = 'progress-bar';
            bar.style.width = percentage + '%';
        }
        setText('copilotOperationProgress', completed + ' / ' + total + ' ' + t('pass'));
    }

    function renderReconnect(error, attempt) {
        statusUncertain = true;
        const panel = document.getElementById('copilotOperation');
        panel?.classList.remove('d-none');
        panel?.setAttribute('data-operation-status', 'RECONNECTING');
        setText('copilotOperationStatus', t('RECONNECTING'));
        setText('copilotOperationPhase', t('phase') + ': ' + t('RECONNECTING'));
        setText('copilotOperationMessage', t('reconnecting'));
        setText('copilotLastContact', t('lastContact') + ': ' + formatTime(lastServerContact));
        const reconnect = document.getElementById('copilotReconnect');
        reconnect?.classList.remove('d-none');
        setText('copilotReconnectMessage', t('reconnectAttempt') + ' ' + attempt
            + (error?.message ? ': ' + error.message : ''));
        const phase = { label: t('reconnecting'), indeterminate: true };
        renderProgress(activeOperation || {
            status: 'RECONNECTING', completedPasses: 0, verificationPasses: 1
        }, phase);
        setControls(true);
        announce(t('reconnecting'));
    }

    function hideReconnect() {
        document.getElementById('copilotReconnect')?.classList.add('d-none');
    }

    function newRunRequired() {
        if (!activeOperation || !['FAILED', 'CANCELLED'].includes(activeOperation.status)
                || activeOperation.selectedSnapshotId) return false;
        return !(activeOperation.jobs || []).some(job =>
            (job.items || []).some(item => item.snapshotId));
    }

    function setControls(running) {
        const run = document.getElementById('copilotRun');
        const spinner = document.getElementById('copilotRunSpinner');
        const profile = document.getElementById('copilotProfile');
        const force = document.getElementById('copilotForce');
        const cancelButton = document.getElementById('copilotCancel');
        const busy = running || resuming || cancelling || statusUncertain;
        controlsBusy = busy;
        const newRun = newRunRequired() && !resuming && !cancelling && !statusUncertain;
        setText('copilotRunLabel', t(newRun ? 'newRun' : 'run'));
        document.getElementById('copilotNewRunHint')?.classList.toggle('d-none', !newRun);
        if (run) {
            run.disabled = busy || !manualCopilotReady;
            run.setAttribute('aria-busy', busy ? 'true' : 'false');
            const descriptions = (run.getAttribute?.('aria-describedby') || '').split(/\s+/)
                .filter(id => id && id !== 'copilotNewRunHint');
            if (newRun) descriptions.push('copilotNewRunHint');
            if (descriptions.length) run.setAttribute('aria-describedby', descriptions.join(' '));
            else run.removeAttribute('aria-describedby');
        }
        if (profile) profile.disabled = busy || !manualCopilotReady;
        if (force) force.disabled = busy || !manualCopilotReady;
        if (cancelButton) cancelButton.disabled = !analysisExecutionAllowed || !activeOperation
            || terminal.has(activeOperation.status) || resuming || cancelling || statusUncertain;
        document.getElementById('copilotContinuationActions')?.querySelectorAll('button').forEach(button => {
            button.disabled = busy || !analysisExecutionAllowed || button.dataset.continuationAvailable !== 'true';
        });
        updateRecoveryControls();
        journalRecovery?.update(activeOperation);
        window.TaxonomyRequirementDetail?.setCopilotBusy?.(busy);
        spinner?.classList.toggle('d-none', !busy);
    }

    function recoveryAvailable() {
        if (!architectureMutationAllowed || !analysisExecutionAllowed || !activeOperation || cancelling || statusUncertain) return false;
        if (newRunRequired() && (activeOperation.status === 'CANCELLED'
                || !(activeOperation.jobs || []).some(job => (job.items || []).some(item =>
                    item.requirementId === requirementId && !item.snapshotId
                        && ['RUNNING', 'PENDING', 'FAILED'].includes(item.status))))) return false;
        const status = activeOperation.status;
        return (active.has(status) && status !== 'CANCELLING') || status === 'FAILED' || status === 'PARTIAL'
            || (status === 'SUCCESS' && !activeOperation.selectedSnapshotId);
    }

    function resumeAllowed() {
        return recoveryAvailable() && !newRunRequired() && !resuming
            && !(controlsBusy && terminal.has(activeOperation.status))
            && document.getElementById('copilotRecovery')?.open === true;
    }

    function updateRecoveryControls() {
        const recovery = document.getElementById('copilotRecovery');
        const resumeButton = document.getElementById('copilotResume');
        const available = recoveryAvailable();
        recovery?.classList.toggle('d-none', !available);
        if (recovery && !available) recovery.open = false;
        if (resumeButton) {
            resumeButton.disabled = !resumeAllowed();
            resumeButton.setAttribute('aria-busy', resuming ? 'true' : 'false');
        }
    }

    function showError(error, focus = true) {
        const target = document.getElementById('copilotError');
        if (!target) return;
        target.textContent = error?.message || t('failed');
        target.classList.remove('d-none');
        if (focus) target.focus();
        announce(target.textContent);
    }

    function clearError() {
        const target = document.getElementById('copilotError');
        target?.classList.add('d-none');
        if (target) target.textContent = '';
    }

    async function interceptDecisionReportExport(event) {
        const button = event.target?.closest?.('[data-decision-report-format]');
        if (!button) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        const format = String(button.dataset.decisionReportFormat || '').toLowerCase();
        markExportControls();
        const snapshotId = new URLSearchParams(window.location.search).get('snapshot');
        if (!snapshotId) { await runDecisionReportExport(button, format); return; }
        window.TaxonomyDecisionExport.openSaved({projectId, snapshotId, language: locale, format,
            api: window.TaxonomyPortfolioApi,
            submit: selection => runDecisionReportExport(button, selection.format, selection, snapshotId)});
    }

    function markExportControls() {
        document.querySelectorAll('[data-decision-report-format]').forEach(button => {
            button.dataset.sessionControl = 'decision-report-' + button.dataset.decisionReportFormat;
            button.dataset.sessionTestOutcome = 'export';
        });
    }

    async function runDecisionReportExport(button, format, selection = {}, snapshotId) {
        const {options, signal, language, descriptor, timeoutMillis, scope} = selection;
        const extension = descriptor?.fileExtension || format;
        const surface = ensureExportSurface(button);
        const generation = ++decisionExportGeneration;
        const ownsExport = () => generation === decisionExportGeneration;
        const operationId = 'export-' + Date.now().toString(36) + '-' + generation + '-' + format;
        if (!snapshotId) {
            renderExportState(surface, operationId, 'FAILED', t('exportFailed'), 'No selected snapshot');
            return;
        }

        setExportControlsDisabled(true);
        renderExportState(surface, operationId, 'RUNNING', t('exportRunning'), '');
        dispatchExport(operationId, format, 'RUNNING');
        try {
            throwIfExportCancelled(signal);
            const response = await window.TaxonomyPortfolioApi.downloadDecisionReport(
                projectId, snapshotId, format, language || null, options, {signal, timeoutMillis, scope});
            if (!ownsExport()) return;
            throwIfExportCancelled(signal);
            if (options && (response.redirected || response.headers.get('X-Taxonomy-Snapshot-Id') !== snapshotId
                    || !response.headers.get('X-Taxonomy-Analysis-SHA256'))) throw new Error('Snapshot report provenance is missing or differs.');
            const blob = await response.blob();
            if (!ownsExport()) return;
            throwIfExportCancelled(signal);
            const disposition = response.headers.get('Content-Disposition') || '';
            const filenameMatch = disposition.match(/filename="?([^";]+)"?/i);
            const filename = filenameMatch ? filenameMatch[1]
                : `taxonomy-decision-rationale-report.${extension}`;
            validateExport(response, blob, format, filename, descriptor);
            downloadBlob(blob, filename, signal);
            renderExportState(surface, operationId, 'SUCCESS', t('exportSuccess'),
                filename + ' · ' + blob.size + ' ' + t('bytes'));
            dispatchExport(operationId, format, 'SUCCESS', {
                filename: filename,
                bytes: blob.size,
                contentType: response.headers.get('Content-Type') || blob.type || ''
            });
        } catch (error) {
            if (!ownsExport() || (error?.code === 'ABORTED' && !signal?.aborted)) return;
            if (signal?.aborted) {
                renderExportState(surface, operationId, 'CANCELLED', t('exportCancelled'), '');
                dispatchExport(operationId, format, 'CANCELLED');
            } else {
                renderExportState(surface, operationId, 'FAILED', t('exportFailed'), error?.message || String(error));
                dispatchExport(operationId, format, 'FAILED', { error: error?.message || String(error) });
            }
            if (options) throw error;
        } finally {
            // Source/page cancellation suppresses results, but the current local
            // owner must still release its controls for a restored page.
            if (ownsExport()) setExportControlsDisabled(false);
        }
    }

    function ensureExportSurface(button) {
        let surface = document.getElementById('requirementExportOperation');
        if (surface) return surface;
        surface = document.createElement('div');
        surface.id = 'requirementExportOperation';
        surface.className = 'alert alert-info mt-2 mb-0';
        surface.setAttribute('role', 'status');
        surface.setAttribute('aria-live', 'polite');
        surface.dataset.operationSurface = 'export';
        button.closest('.border.rounded')?.appendChild(surface);
        return surface;
    }

    function renderExportState(surface, operationId, status, title, detail) {
        if (!surface) return;
        surface.className = 'alert mt-2 mb-0 ' + (status === 'FAILED'
            ? 'alert-danger' : status === 'SUCCESS' ? 'alert-success' : 'alert-info');
        surface.dataset.operationId = operationId;
        surface.dataset.operationStatus = status;
        surface.textContent = '';
        const strong = document.createElement('strong');
        strong.textContent = t('exportTitle') + ': ' + title;
        surface.appendChild(strong);
        if (detail) surface.appendChild(document.createTextNode(' — ' + detail));
        if (status === 'RUNNING') {
            const spinner = document.createElement('span');
            spinner.className = 'spinner-border spinner-border-sm ms-2';
            spinner.setAttribute('aria-hidden', 'true');
            surface.appendChild(spinner);
        }
        announce(surface.textContent);
    }

    function validateExport(response, blob, format, filename, descriptor) {
        if (!response.ok) throw new Error('HTTP ' + response.status);
        if (!blob || blob.size < 1) throw new Error('The export response was empty');
        const type = String(response.headers.get('Content-Type') || blob.type || '').toLowerCase();
        const expected = {
            docx: ['application/vnd.openxmlformats-officedocument.wordprocessingml.document', 'application/octet-stream'],
            html: ['text/html', 'application/xhtml+xml'],
            json: ['application/json', 'application/problem+json']
        }[format] || (descriptor?.contentType ? [descriptor.contentType.split(';')[0].trim().toLowerCase()] : []);
        if (expected.length && !expected.some(candidate => type.includes(candidate))) {
            throw new Error('Unexpected content type for ' + format + ': ' + (type || 'missing'));
        }
        if (!filename.toLowerCase().endsWith('.' + (descriptor?.fileExtension || format))) {
            throw new Error('Unexpected export filename: ' + filename);
        }
    }

    function throwIfExportCancelled(signal) {
        if (signal?.aborted) throw new DOMException('Export cancelled', 'AbortError');
    }

    function downloadBlob(blob, filename, signal) {
        throwIfExportCancelled(signal);
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = filename;
        document.body.appendChild(link);
        link.click();
        link.remove();
        window.setTimeout(function () { URL.revokeObjectURL(url); }, 0);
    }

    function setExportControlsDisabled(disabled) {
        document.querySelectorAll('[data-decision-report-format]').forEach(button => {
            button.disabled = disabled;
            button.setAttribute('aria-busy', disabled ? 'true' : 'false');
        });
    }

    function dispatchExport(operationId, format, status, detail) {
        document.dispatchEvent(new CustomEvent('taxonomy:export-operation-state', {
            detail: Object.assign({
                operationId: operationId,
                operationType: 'EXPORT',
                format: format,
                status: status,
                updatedAt: new Date().toISOString()
            }, detail || {})
        }));
    }

    function announce(message) {
        const normalized = String(message || '').trim();
        if (!normalized || normalized === lastAnnouncement) return;
        const live = document.getElementById('requirementLive');
        if (live) {
            lastAnnouncement = normalized;
            live.textContent = normalized;
        }
    }

    function api() {
        if (!window.TaxonomyCopilotApi) {
            throw new Error('Copilot API boundary is not available');
        }
        return window.TaxonomyCopilotApi;
    }

    function setText(id, value) {
        const element = document.getElementById(id);
        if (element) element.textContent = value;
    }

    function formatTime(value) {
        if (!value) return '—';
        try { return value.toLocaleTimeString(locale); }
        catch (error) { return String(value); }
    }

    function delay(milliseconds) {
        return new Promise(resolve => window.setTimeout(resolve, milliseconds));
    }

    function escapeHtml(value) {
        return window.TaxonomyUtils.escapeHtml(value);
    }
}());

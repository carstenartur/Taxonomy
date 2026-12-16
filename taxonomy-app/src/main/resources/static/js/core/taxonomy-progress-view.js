/* Per-panel controls, diagnostics and recent-run presentation, independent of the transport. */
(function () {
    'use strict';

    function create({document, text, isTerminal, model, compactViewport, copyText, renderPrompt}) {
        const {workSummary} = model;
        function node(tag, value, className) {
            var element = document.createElement(tag);
            if (value !== undefined) element.textContent = value;
            if (className) element.className = className;
            return element;
        }
        function reportUnconfirmed(id) {
            const anchor = document.getElementById('statusArea');
            if (!anchor) return;
            let region = document.getElementById('analysisCancellationDiagnostics');
            if (!region) {
                region = node('section', '', 'alert alert-warning mt-2');
                region.id = 'analysisCancellationDiagnostics';
                region.setAttribute('role','status');
                anchor.insertAdjacentElement('afterend',region);
            }
            region.append(node('div', text('Abbruch unbestätigt. Prüfe den gespeicherten Status des Laufs ',
                'Cancellation unconfirmed. Check the saved status of run ') + id));
        }
        function diagnosticCopyButton(title, raw) {
            var button = node('button', text('Kopieren', 'Copy'),
                'btn btn-sm btn-outline-secondary ms-2 llm-log-copy');
            button.type = 'button';
            button.disabled = !raw;
            button.setAttribute('aria-label', text('Kopieren: ', 'Copy: ') + title);
            button.addEventListener('click', async function () {
                if (!raw) return;
                try {
                    await copyText(raw);
                    button.textContent = text('Kopiert', 'Copied');
                } catch (_) {
                    button.textContent = text('Kopieren fehlgeschlagen', 'Copy failed');
                }
            });
            return button;
        }
        function diagnosticField(container, title, value, className, originalLength, emptyMessage, formatJson) {
            var raw = typeof value === 'string' ? value : '';
            var section = node('div', undefined, 'mb-2');
            var heading = node('div', undefined, 'd-flex align-items-center justify-content-between gap-2');
            heading.append(node('strong', title), diagnosticCopyButton(title, raw));
            section.append(heading);
            if (Number.isSafeInteger(originalLength) && originalLength > raw.length) {
                section.append(node('div', text('Gekürzte Vorschau; ursprüngliche Länge: ',
                    'Truncated preview; original length: ') + originalLength + text(' Zeichen.', ' characters.'), 'text-muted'));
            }
            var formatted = raw, parsedJson = false;
            if (formatJson && raw) {
                try {
                    var parsed = JSON.parse(raw);
                    if (parsed !== null && typeof parsed === 'object') {
                        formatted = JSON.stringify(parsed, null, 2);
                        parsedJson = true;
                    }
                } catch (_) { /* Non-JSON and truncated replies remain readable, unchanged evidence. */ }
            }
            section.append(node('pre', raw ? formatted : emptyMessage, className));
            if (parsedJson) {
                var original = node('details');
                original.append(node('summary', text('Unveränderte Rohantwort', 'Unchanged raw response')),
                    node('pre', raw, className));
                section.append(original);
            }
            container.append(section);
        }
        function renderDiagnostic(body, detail) {
            body.replaceChildren();
            if (detail.error) {
                var clarification = typeof detail.error === 'string' && detail.error.startsWith('ROOT_UNRESOLVED:');
                body.append(node('strong', clarification ? text('Klärung erforderlich', 'Clarification needed') : text('Fehler', 'Error')),
                    node('div', clarification ? detail.error.substring('ROOT_UNRESOLVED:'.length).trim() : detail.error,
                        clarification ? 'mb-2' : 'llm-log-error-detail mb-2'));
            }
            if (detail.taskId) {
                body.append(node('div', text('Worker-Zustellung: ', 'Worker delivery: ') + detail.deliveryAttempt + ' · ' + detail.taskId, 'text-muted'));
            }
            if (Array.isArray(detail.attempts) && detail.attempts.length) {
                var attempts = node('section', undefined, 'mb-2');
                attempts.append(node('strong', text('Transportversuche', 'Transport attempts')));
                detail.attempts.forEach(function (attempt) {
                    var usage = attempt.usage || {};
                    function tokens(value) { return Number.isSafeInteger(value) && value >= 0 ? String(value) : 'UNKNOWN'; }
                    var caption = attempt.source + ' · #' + attempt.retryIndex + ' · ' + attempt.state;
                    if (attempt.httpStatus != null) caption += ' · HTTP ' + attempt.httpStatus;
                    if (attempt.outcome) caption += ' · ' + attempt.outcome;
                    if (attempt.source === 'RECORDING_REPLAY') {
                        caption += text(' · Replay, keine neue Provider-Nutzung', ' · Replay, no new provider usage');
                    } else {
                        caption += ' · input=' + tokens(usage.inputTokens) + ' · output=' + tokens(usage.outputTokens) + ' · total=' + tokens(usage.totalTokens);
                        if (usage.invalid) caption += text(' · ungültige Nutzungsangaben', ' · invalid usage report');
                    }
                    attempts.append(node('div', caption, 'small'));
                });
                body.append(attempts);
            }
            // Keep the answer visible independently of a potentially much longer prompt.
            // Preserve pre-wrap formatting without creating nested scrollports.
            diagnosticField(body, text('LLM-Antwort', 'LLM response'), detail.response, 'llm-log-response',
                detail.responseLength, text('Keine Antwort im Diagnosepuffer vorhanden.',
                    'No response retained in the diagnostic buffer.'), true);
            body.append(renderPrompt(detail.prompt, {
                originalLength: detail.promptLength,
                emptyMessage: text('Kein Prompt im Diagnosepuffer vorhanden.', 'No prompt retained in the diagnostic buffer.')
            }));
            if (detail.truncated) {
                body.append(node('div', text('Die Diagnosevorschau ist gekürzt; sie enthält nicht den vollständigen Austausch.',
                    'This diagnostic preview is truncated; it does not contain the complete exchange.'), 'text-muted'));
            }
        }

        function createLog(log, readDetail) {
            if (log) log.replaceChildren();
            var entries = new Map();
            var omitted = node('div', '', 'text-muted p-2');
            var operation = node('div', '', 'small p-2');
            if (log) log.append(operation, omitted);
            async function loadDetail(entry) {
                if (!entry.details.open || entry.loaded || entry.loading) return;
                var requestedSequence = entry.detailSequence;
                entry.loading = true;
                try {
                    var detail = await readDetail(entry.call.id);
                    if (!entry.details.isConnected || requestedSequence !== entry.detailSequence) return;
                    renderDiagnostic(entry.body, detail);
                    entry.loaded = true;
                } catch (error) {
                    if (entry.details.isConnected && requestedSequence === entry.detailSequence) {
                        entry.body.textContent = text('Details nicht verfügbar: ', 'Details unavailable: ') + error.message;
                    }
                } finally {
                    entry.loading = false;
                    // A newer durable hint can arrive during the explicit detail read.
                    if (entry.details.isConnected && entry.details.open && requestedSequence !== entry.detailSequence) loadDetail(entry);
                }
            }

            function render(snapshot) {
                operation.textContent = text('Vorgang: ', 'Operation: ') + snapshot.operationId;
                var kept = new Set();
                (snapshot.calls || []).forEach(function (call) {
                    kept.add(call.id);
                    var entry = entries.get(call.id);
                    if (!entry && log) {
                        var details = node('details', undefined, 'llm-log-entry');
                        var summary = node('summary');
                        var body = node('div', text('Details werden beim Öffnen geladen.', 'Details are loaded when opened.'), 'small');
                        details.append(summary, body);
                        entry = { details: details, summary: summary, body: body, loaded: false, loading: false, call: call };
                        entries.set(call.id, entry);
                        log.append(details);
                        details.addEventListener('toggle', function () {
                            // A deliberate reopening may inspect late durable completion after live observation ended.
                            if (details.open) entry.loaded = false;
                            loadDetail(entry);
                        });
                    }
                    if (entry) {
                        var becameReady = entry.call.status === 'STARTED' && call.status !== 'STARTED';
                        var changed = entry.detailSequence !== snapshot.sequence;
                        entry.detailSequence = snapshot.sequence;
                        if (changed || becameReady) entry.loaded = false;
                        entry.call = call;
                        entry.details.className = 'llm-log-entry' + (call.status === 'FAILED' ? ' llm-log-error' : '');
                        var seconds = call.status === 'STARTED'
                            ? Math.max(0, Math.floor((snapshot.serverTime - call.startedAt) / 1000))
                            : Math.floor(call.durationMillis / 1000);
                        entry.summary.replaceChildren(node('span', text('Aufruf #', 'Call #') + call.id
                            + ' · ' + call.provider + ' · ' + call.node + ' · '));
                        // Display the recorded server start, never a polling/browser reception time.
                        var started = Number.isSafeInteger(call.startedAt) ? new Date(call.startedAt) : null;
                        if (started && Number.isFinite(started.getTime())) {
                            var iso = started.toISOString();
                            var timestamp = node('time', iso.replace('T', ' ').replace('Z', ' UTC'));
                            timestamp.setAttribute('datetime', iso);
                            entry.summary.append(node('span', text('Start: ', 'Started: ')), timestamp);
                        } else {
                            entry.summary.append(node('span', text('Startzeit unbekannt', 'Start time unknown')));
                        }
                        entry.summary.append(node('span', ' · ' + (call.status === 'CLARIFICATION'
                            ? text('Klärung erforderlich', 'Clarification needed') : call.status) + ' · '
                            + (Number.isFinite(seconds) ? seconds + ' s' : '—')));
                        // An open pending row needs no second toggle when its response arrives.
                        if (changed || becameReady) loadDetail(entry);
                    }
                });
                entries.forEach(function (entry, key) { if (!kept.has(key)) { entry.details.remove(); entries.delete(key); } });
                omitted.textContent = (snapshot.omittedCalls
                    ? snapshot.omittedCalls + text(' ältere Diagnoseeinträge in dieser Ansicht ausgeblendet.', ' older diagnostic entries omitted from this view.') : '')
                    + (snapshot.scoresTruncated ? text(' Live-Bewertungen gekürzt; das Endergebnis bleibt vollständig.',
                        ' Live score preview truncated; the final result remains complete.') : '')
                    + (snapshot.relationProgress?.review?.truncated ? text(' Weitere Begründungen für Elemente und Beziehungen folgen im Ergebnis.',
                        ' Further explanations for elements and relationships follow in the result.') : '')
                    + (snapshot.reasonsTruncated ? text(' Weitere gespeicherte Begründungen sind im Endergebnis enthalten.',
                        ' Additional saved explanations are included in the final result.') : '');
            }
            return {omitted, render};
        }

        function presentation({valid, cancel, retry, readDetail}) {
            var previous = document.getElementById('analysisLiveProgress');
            if (previous) previous.remove();
            var panel = node('section', undefined, 'alert alert-info mt-2');
            panel.id = 'analysisLiveProgress';
            var announcement = node('div', undefined, 'visually-hidden');
            announcement.setAttribute('role', 'status');
            announcement.setAttribute('aria-live', 'polite');
            announcement.setAttribute('aria-atomic', 'true');
            var announcedState;
            function announce(status, message) {
                if (status === announcedState) return;
                announcedState = status;
                announcement.textContent = message;
            }
            var title = node('strong', text('Analyse wird gestartet', 'Starting analysis'));
            var state = node('div', text('Warte auf den Server …', 'Waiting for the server …'));
            var work = node('div', undefined, 'mt-2');
            work.id = 'analysisWorkProgress';
            work.setAttribute('aria-live', 'off');
            var assessmentNotice = node('div', '', 'small text-body-secondary mt-1');
            assessmentNotice.id = 'analysisRequirementEvidenceNotice';
            assessmentNotice.hidden = true;
            var hasFinalAssessments = false;
            var relationshipSearchStarted = false;
            const renderWork = model.mount(work, {document, node, compactViewport});
            var duration = node('div', text('Analysedauer: noch nicht verfügbar', 'Analysis duration: not yet available'));
            duration.id = 'analysisElapsed';
            var queueDuration = node('div');
            queueDuration.id = 'analysisQueueWait';
            queueDuration.hidden = true;
            var terminalDuration = null;
            function showDuration(millis) {
                var value = Number.isSafeInteger(millis) && millis >= 0 ? millis : null;
                duration.textContent = text('Analysedauer: ', 'Analysis duration: ') + (value === null
                    ? text('Nicht aufgezeichnet', 'Not recorded')
                    : Math.floor(value / 60000) + ' min ' + String(Math.floor(value / 1000) % 60).padStart(2, '0') + ' s');
            }
            var resources = node('div');
            var diagnostics = node('details', undefined, 'analysis-progress-diagnostics');
            diagnostics.id = 'analysisProgressDiagnostics'; diagnostics.open = false;
            diagnostics.setAttribute('aria-live', 'off');
            diagnostics.append(node('summary', text('Technische Details', 'Technical details')), resources);
            var warning = node('div', '', 'fw-bold');
            var button = node('button', text('Analyse abbrechen', 'Cancel analysis'), 'btn btn-sm btn-danger mt-2');
            button.type = 'button';
            var retryResult = node('button', text('Ergebnis erneut abrufen', 'Retry result'),
                'btn btn-sm btn-outline-primary mt-2 ms-2');
            retryResult.type = 'button';
            retryResult.hidden = true;
            function cancelState(disabled, label) {
                button.disabled = disabled;
                button.className = 'btn btn-sm mt-2 ' + (disabled ? 'btn-outline-secondary' : 'btn-danger');
                button.textContent = label;
            }
            panel.append(title, state, work, assessmentNotice, queueDuration, duration, diagnostics, warning, button, retryResult, announcement);
            var anchor = document.getElementById('statusArea') || document.getElementById('analyzeBtn');
            if (anchor) anchor.insertAdjacentElement('afterend', panel);
            const {omitted, render: renderLog} = createLog(document.getElementById('llmCommLogContent'), readDetail);
            var phases = {
                QUEUED: ['Wartet auf einen freien Analyseplatz', 'Waiting for an analysis slot'],
                WAITING_PROVIDER_CAPACITY: ['Warte auf freie LLM-Kapazität', 'Waiting for provider capacity'],
                PREPARING: ['Analyse vorbereiten', 'Preparing analysis'],
                LLM_PREPARING: ['LLM-Anfrage vorbereiten', 'Preparing LLM request'],
                WAITING_RATE_LIMIT: ['Warte auf das LLM-Ratenlimit', 'Waiting for LLM rate limit'],
                RETRY_WAIT: ['Warte vor erneutem Versuch', 'Waiting before retry'],
                LLM_REQUEST: ['Warte auf LLM-Antwort', 'Waiting for LLM response'],
                SCORING: ['Bewertungen auswerten', 'Processing scores'],
                RELATIONS: ['Relationshypothesen erstellen', 'Generating relation hypotheses'],
                ARCHITECTURE: ['Architekturansicht erstellen', 'Building architecture view'],
                FINALIZING: ['Analyse abschließen', 'Finalizing analysis'],
                STOPPING: ['Analyse wird kontrolliert gestoppt', 'Stopping analysis cooperatively'],
                FINISHED: ['Analyse beendet', 'Analysis finished']
            };
            function terminalPresentation(status) {
                var terminalStatus = status === 'SUCCESS' ? 'COMPLETED' : status === 'FAILED' ? 'ERROR' : status;
                return {
                    COMPLETED: { title: text('Analyse beendet', 'Analysis finished'), severity: 'success' },
                    PARTIAL: { title: text('Analyse unvollständig', 'Analysis incomplete'), severity: 'warning' },
                    ERROR: { title: text('Analyse fehlgeschlagen', 'Analysis failed'), severity: 'danger' },
                    CANCELLED: { title: text('Analyse abgebrochen', 'Analysis cancelled'), severity: 'warning' }
                }[terminalStatus];
            }
            const view = {
                finalDiagnosticsUnavailable: function () {
                    omitted.textContent += text(' Abschlussprotokoll nicht verfügbar; angezeigt bleibt der zuletzt beobachtete Stand.',
                        ' Final diagnostic status unavailable; showing the last observed state.');
                },
                finished: function (status, measuredDuration, finalAssessmentsComplete) {
                    retryResult.hidden = true;
                    if (finalAssessmentsComplete) {
                        hasFinalAssessments = true;
                        assessmentNotice.hidden = true;
                        assessmentNotice.textContent = '';
                    }
                    if (status === 'REJECTED') {
                        title.textContent = text('Analyse nicht gestartet', 'Analysis did not start');
                        state.textContent = text('Start abgewiesen. Es gibt keinen gespeicherten Lauf.',
                            'Start rejected. No saved execution was found.');
                        cancelState(true, text('Nicht gestartet', 'Not started'));
                        announce(status, state.textContent);
                        return;
                    }
                    if (Number.isSafeInteger(measuredDuration) && measuredDuration >= 0) terminalDuration = measuredDuration;
                    // A running estimate may include admission/connection time. Only an
                    // authoritative result or measured terminal snapshot can finalize it.
                    showDuration(terminalDuration);
                    var terminalStatus = status === 'SUCCESS' ? 'COMPLETED' : status === 'FAILED' ? 'ERROR' : status;
                    var terminal = terminalPresentation(terminalStatus);
                    title.textContent = terminal ? terminal.title : text('Analyse beendet', 'Analysis finished');
                    panel.className = 'alert mt-2 alert-' + (terminal ? terminal.severity : 'info');
                    var resultMessages = {
                        COMPLETED: text('Vollständiges Ergebnis empfangen.', 'Complete result received.'),
                        CANCELLED: text('Analyse abgebrochen.', 'Analysis cancelled.'),
                        ERROR: text('Analyse fehlgeschlagen.', 'Analysis failed.'),
                        PARTIAL: text('Teilergebnis empfangen.', 'Partial result received.')
                    };
                    state.textContent = resultMessages[terminalStatus] || text('Analyse beendet.', 'Analysis finished.');
                    if (terminalStatus !== 'COMPLETED') state.textContent += text(' Einzelheiten stehen im Analysestatus.',
                        ' See the analysis status for details.');
                    cancelState(true, text('Analyse beendet', 'Analysis finished'));
                    announce(terminalStatus, state.textContent);
                },
                unavailable: function (reason, terminal, detail) {
                    if (reason === 'CANCELLATION_UNCONFIRMED') {
                        var cancellation = text('Der Abbruch konnte nicht bestätigt werden. Der Analysestatus wird weiter beobachtet.',
                            'Cancellation could not be confirmed. Analysis status is still being monitored.');
                        state.textContent = cancellation + (detail ? ' ' + detail : '');
                        announce(reason, cancellation);
                        return;
                    }
                    if (reason === 'ANALYSIS_EXPIRED') {
                        title.textContent = text('Analyse abgelaufen', 'Analysis expired');
                        state.textContent = text('Die Aufbewahrungsfrist für diesen Lauf ist abgelaufen.', 'The retention period for this run has ended.');
                        retryResult.hidden = true;
                        cancelState(true, text('Abgelaufen', 'Expired'));
                        showDuration(terminalDuration);
                        announce(reason, state.textContent);
                        return;
                    }
                    if (reason === 'RESULT_UNAVAILABLE') {
                        retryResult.hidden = false;
                        retryResult.disabled = false;
                        state.textContent = text('Gespeichertes Ergebnis konnte nicht abgerufen werden. Erneut versuchen.',
                            'The saved result could not be retrieved. Try again.');
                        announce(reason, state.textContent);
                        return;
                    }
                    if (terminal) {
                        cancelState(true, text('Nicht verfügbar', 'Unavailable'));
                        showDuration(terminalDuration);
                    }
                    if (reason === 'WAITING_FOR_RUN') {
                        state.textContent = text('Warte auf Aufnahme des Laufs; noch keine LLM-Anfrage bestätigt.',
                            'Waiting for admission; no LLM request confirmed yet.');
                        announce(reason, state.textContent);
                        return;
                    }
                    var connection = terminal ? text('Analysestatus nicht verfügbar.', 'Analysis status unavailable.')
                        : text('Statusverbindung unterbrochen; letzter Stand bleibt sichtbar.', 'Status connection interrupted; retaining the last state.');
                    state.textContent = connection + ' ' + reason;
                    announce(terminal ? 'STATUS_UNAVAILABLE' : 'STATUS_INTERRUPTED', connection);
                },
                detached: function (id, outcome) {
                    const states = {
                        DETACHED: text('Beobachtung beendet. Der Abbruch wird geprüft.', 'Observation stopped. Checking cancellation.'),
                        REQUEST_ACCEPTED: text('Abbruchanforderung angenommen.', 'Cancellation request accepted.'),
                        CANCELLING: text('Abbruch wird verarbeitet.', 'Cancellation is in progress.'),
                        CANCELLED: text('Abbruch vom Server bestätigt.', 'Cancellation confirmed by the server.'),
                        UNCONFIRMED: text('Abbruch unbestätigt. Der Lauf kann weiterarbeiten. Prüfe den gespeicherten Analysestatus.',
                            'Cancellation unconfirmed. The run may still be working. Check its saved analysis status.')
                    };
                    title.textContent = text('Früherer Analyselauf', 'Previous analysis run');
                    state.textContent = id + ' · ' + (states[outcome] || text('Serverstatus', 'Server status') + ' ' + outcome);
                    cancelState(true, text('Beobachtung beendet', 'Observation stopped'));
                    if (outcome !== 'UNCONFIRMED') announce(outcome, states[outcome] || state.textContent);
                },
                cancelling: function () {
                    cancelState(true, text('Abbruch angefordert', 'Cancellation requested'));
                    state.textContent = text('Abbruch angefordert. Ein laufender HTTP-Aufruf kann noch bis zu seinem Timeout dauern.',
                        'Cancellation requested. An in-flight HTTP call may continue until its timeout.');
                    announce('CANCELLING', state.textContent);
                },
                render: function (snapshot, diagnosticsOnly) {
                    assessmentNotice.hidden = hasFinalAssessments || snapshot.nodeAssessmentsTruncated !== true;
                    assessmentNotice.textContent = assessmentNotice.hidden ? '' : text(
                        'Weitere erfasste Einordnungen sind im Endergebnis verfügbar.',
                        'More recorded assessments are available in the final result.');
                    renderWork(snapshot);
                    var phase = phases[snapshot.phase];
                    if (snapshot.phase === 'RELATIONS' && snapshot.relationProgress && ['SOURCES', 'NAVIGATE', 'VERIFY'].indexOf(snapshot.relationProgress.step) >= 0)
                        phase = ['Relationen bewerten', 'Assessing relationships'];
                    var terminal = terminalPresentation(snapshot.status);
                    title.textContent = terminal ? terminal.title
                        : phase ? text(phase[0], phase[1]) : text('Analyse läuft', 'Analysis running');
                    var terminalRun = isTerminal(snapshot.status);
                    var measuredExecution = Number.isSafeInteger(snapshot.executionMillis) && snapshot.executionMillis >= 0;
                    var elapsedMillis = measuredExecution ? snapshot.executionMillis : Number.isSafeInteger(snapshot.elapsedMillis) && snapshot.elapsedMillis >= 0
                        ? snapshot.elapsedMillis : !terminalRun && Number.isFinite(snapshot.startedAt) && Number.isFinite(snapshot.serverTime)
                            ? Math.max(0, snapshot.serverTime - snapshot.startedAt) : null;
                    if (terminalRun) terminalDuration = elapsedMillis;
                    showDuration(elapsedMillis);
                    var hasQueueTime = Number.isSafeInteger(snapshot.queueWaitMillis) && snapshot.queueWaitMillis >= 0;
                    queueDuration.hidden = !hasQueueTime;
                    queueDuration.textContent = hasQueueTime ? text('Wartezeit vor Analysebeginn: ', 'Queue time before analysis: ')
                        + Math.floor(snapshot.queueWaitMillis / 1000) + ' s' : '';
                    var elapsed = elapsedMillis === null ? '?' : Math.floor(elapsedMillis / 1000);
                    var quiet = Math.max(0, Math.floor((snapshot.serverTime - snapshot.lastActivityAt) / 1000));
                    var statuses = { RUNNING: ['Läuft', 'Running'], COMPLETED: ['Abgeschlossen', 'Completed'],
                        PARTIAL: ['Unvollständig', 'Incomplete'], ERROR: ['Fehlgeschlagen', 'Failed'],
                        CANCELLED: ['Abgebrochen', 'Cancelled'], CANCELLING: ['Abbruch angefordert', 'Cancellation requested'] };
                    var status = statuses[snapshot.status];
                    state.textContent = snapshot.status === 'QUEUED'
                        ? text('Auftrag angenommen; wartet auf freien Analyseplatz. Noch keine LLM-Anfrage gestartet.',
                            'Request accepted; waiting for an analysis slot. No LLM request started yet.')
                        : (status ? text(status[0], status[1]) : text('Status wird geprüft', 'Checking status')) + ' · '
                        + (snapshot.cluster || snapshot.nodeProgress || snapshot.relationProgress ? workSummary(snapshot)
                            : snapshot.evaluatedNodes + text(' Knoten bewertet', snapshot.evaluatedNodes === 1 ? ' node evaluated' : ' nodes evaluated'))
                        + (quiet >= 15 ? text(' · Letzte Aktivität vor ', ' · Last activity ') + quiet + ' s' : '');
                    var memory = snapshot.memory || {};
                    resources.textContent = snapshot.status + ' · Heap: ' + (memory.percent >= 0 ? memory.percent + '%' : text('unbekannt', 'unknown'))
                        + ' · DB: ' + snapshot.databaseStorage + ' · Index: ' + snapshot.indexStorage
                        + ' · ' + elapsed + ' s · ' + (snapshot.node || '')
                        + (snapshot.stopReason ? ' · ' + snapshot.stopReason : '')
                        + text(' · Server-Lebenszeichen empfangen', ' · server heartbeat received');
                    var stopMessages = {
                        CALL_BUDGET: ['Aufrufbudget erreicht. Erledigte Arbeit bleibt erhalten; die Relationssuche ist noch unvollständig.',
                            'Call budget reached. Completed work is retained; relationship search is incomplete.'],
                        TOTAL_CALL_BUDGET: ['Gesamtbudget der Relationssuche erreicht. Gespeicherte Antworten bleiben erhalten; weitere Sucharbeit ist offen. Für neue Prüfungen muss das Gesamtbudget erhöht werden.',
                            'Total relationship search budget reached. Saved answers are retained; further search work remains open. Increase the total budget before new evaluations can proceed.'],
                        SOURCE_LIMIT: ['Quellengrenze dieses Abschnitts erreicht. Erledigte Arbeit bleibt erhalten; weitere Quellen sind noch offen.',
                            'Source limit for this section reached. Completed work is retained; further sources remain open.'],
                        WORK_LIMIT: ['Arbeitsgrenze dieses Abschnitts erreicht. Erledigte Arbeit bleibt erhalten; weitere Prüfungen sind noch offen.',
                            'Work limit for this section reached. Completed work is retained; further assessments remain open.'],
                        TIME_LIMIT: ['Zeitlimit erreicht. Erledigte Arbeit bleibt erhalten; offene Prüfungen sind noch nicht abgeschlossen.',
                            'Time limit reached. Completed work is retained; open assessments have not completed.'],
                        MEMORY_PRESSURE: ['Zum Schutz vor Speichermangel angehalten. Erledigte Arbeit bleibt erhalten.',
                            'Stopped to prevent memory exhaustion. Completed work is retained.'],
                        CANCELLED: ['Abgebrochen. Erledigte Arbeit bleibt erhalten.', 'Cancelled. Completed work is retained.']
                    };
                    var stopMessage = stopMessages[snapshot.stopReason];
                    warning.textContent = snapshot.stopReason ? (stopMessage ? text(stopMessage[0], stopMessage[1]) : text(
                        'Analyse angehalten. Erledigte Arbeit bleibt erhalten; Details und offene Prüfungen stehen im Analysestatus.',
                        'Analysis stopped. Completed work is retained; details and open assessments are available in the analysis status.')) : (memory.warning
                        ? text('Speicherwarnung: ', 'Memory warning: ') + memory.percent + text(
                            '% belegt. Weitere Schritte werden bei anhaltendem Druck gestoppt.',
                            '% used. Further steps will stop if pressure persists.')
                        : snapshot.databaseStorage === 'IN_MEMORY' || snapshot.indexStorage === 'IN_MEMORY'
                            ? text('Ergebnisse liegen in flüchtigem Speicher und können bei einem Serverneustart verloren gehen.',
                                'Results use volatile storage and may be lost when the server restarts.') : '');
                    panel.className = 'alert mt-2 alert-' + (terminal ? terminal.severity
                        : memory.warning || snapshot.stopReason ? 'warning' : 'info');
                    var cancellable = snapshot.status === 'RUNNING' || snapshot.status === 'QUEUED';
                    var awaitingCancellation = cancellable && ['CANCELLING', 'CANCELLATION_UNCONFIRMED'].includes(announcedState);
                    if (!diagnosticsOnly && !awaitingCancellation) {
                        relationshipSearchStarted = relationshipSearchStarted || snapshot.phase === 'RELATIONS' || Boolean(snapshot.relationProgress);
                        var searching = snapshot.status === 'RUNNING' && relationshipSearchStarted;
                        var message = searching ? text('Relationssuche läuft.', 'Relationship search in progress.')
                            : snapshot.status === 'QUEUED' ? state.textContent
                            : snapshot.status === 'RUNNING' ? text('Analyse läuft.', 'Analysis running.')
                            : (status ? text(status[0], status[1]) : text('Status wird geprüft', 'Checking status')) + '.';
                        if (snapshot.stopReason && snapshot.stopReason !== 'CANCELLED') message += ' ' + warning.textContent;
                        announce(searching ? 'SEARCHING_RELATIONSHIPS' : snapshot.status, message);
                    }
                    cancelState(!cancellable, cancellable
                        ? text('Analyse abbrechen', 'Cancel analysis')
                        : snapshot.status === 'CANCELLING'
                            ? text('Abbruch angefordert', 'Cancellation requested')
                            : text('Analyse beendet', 'Analysis finished'));
                    renderLog(snapshot);
                }
            };
            button.addEventListener('click', () => { if (valid()) return cancel(); });
            retryResult.addEventListener('click', async function () {
                if (!valid() || retryResult.disabled) return;
                retryResult.disabled = true;
                try {
                    await retry();
                    if (valid()) retryResult.hidden = true;
                } catch (_) {
                    if (valid()) view.unavailable('RESULT_UNAVAILABLE');
                }
            });
            return view;
        }

        function showRecent(runs, valid, resume) {
            var previous = document.getElementById('analysisRecentRuns');
            if (previous) previous.remove();
            if (!runs.length) return false;
            var panel = node('section', undefined, 'alert alert-secondary mt-2'); panel.id = 'analysisRecentRuns';
            panel.append(node('strong', text('Gespeicherte Analyseläufe', 'Saved analysis runs')),
                node('div', text('Auswählen stellt die ursprüngliche Anforderung wieder her und ersetzt den aktuellen Arbeitsentwurf.',
                    'Choosing a run restores its original requirement and replaces the current working draft.'), 'small'));
            runs.forEach(function (run) {
                var terminal = isTerminal(run.status);
                var row = node('div', undefined, 'd-flex flex-wrap align-items-center gap-2 mt-2');
                row.append(node('span', run.status + ' · ' + workSummary(run) + ' · ' + run.operationId, 'small'));
                var button = node('button', terminal ? text('Ergebnis abrufen', 'Retrieve result')
                    : text('Beobachtung fortsetzen', 'Resume observation'), 'btn btn-sm btn-outline-primary');
                button.type = 'button';
                button.addEventListener('click', async function () {
                    if (!valid() || button.disabled) return;
                    button.disabled = true;
                    try {
                        if (await resume(run.operationId, run.scope)) panel.remove();
                    } catch (_) {
                        if (valid()) panel.append(node('div', text('Wiederherstellung nicht verfügbar. Erneut versuchen.',
                            'Recovery unavailable. Try again.'), 'small text-danger'));
                    } finally { button.disabled = false; }
                });
                row.append(button); panel.append(row);
            });
            var anchor = document.getElementById('statusArea') || document.getElementById('analyzeBtn');
            if (anchor) anchor.insertAdjacentElement('afterend', panel);
            return true;
        }

        return Object.freeze({presentation, showRecent, reportUnconfirmed});
    }

    window.TaxonomyProgressView = Object.freeze({create});
}());

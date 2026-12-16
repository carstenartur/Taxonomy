/* Render recovery feedback, coverage and user decisions. Actions are supplied by the session. */
(function () {
    'use strict';

    function create({state: S, document, services, ui, text, activity, input,
            policy: {inScope, ownsContext, canReviewCancellation, statusKnown, stopped, decisionsAvailable},
            actions: {refresh, run, startAnalysis, cancel, followups, readQuestion}}) {
        const current = () => S.recoveryContext;
        function recoveryGuidance(context) {
            if (context.evidenceConflict) return text(
                'Der Server hat einen anderen Ergebnisstand gespeichert. Die bisherige lokale Evidenz bleibt sichtbar. „Serverergebnis laden“ ersetzt sie durch den gespeicherten Stand, ohne neue KI-Anfrage.',
                'The server has saved a different result. The earlier local evidence remains visible. “Load saved server result” replaces it with the saved result without a new model request.');
            if (context.syncState === 'CHECKING') return text(
                'Der aktuelle Laufstatus wird geladen. Es wird keine weitere KI-Anfrage gesendet.',
                'Loading the current run status. No additional model request is being sent.');
            if (context.syncState === 'UNAVAILABLE') {
                if (context.observationStatus === 410) return text(
                    'Die Aufbewahrungsfrist für diesen Analyselauf ist abgelaufen. Gespeicherte Portfolio-Snapshots sind weiterhin abrufbar.',
                    'The retention period for this analysis run has ended. Saved portfolio snapshots remain available.');
                if ([401, 403].includes(context.observationStatus)) return text(
                    'Der Laufstatus kann mit den aktuellen Zugriffsrechten nicht geladen werden. Prüfe den Zugang zu diesem Arbeitsbereich. Weitere Bewertungen bleiben bis zur Statusklärung gesperrt.',
                    'The run status cannot be loaded with the current access rights. Check access to this workspace. Further assessments remain unavailable until the status is confirmed.');
                if (context.observationKind !== 'CONNECTION') return text(
                    'Die Statusantwort konnte nicht verarbeitet werden. Der zuletzt geladene Ergebnisstand bleibt sichtbar. Lade den Status erneut; weitere Bewertungen bleiben bis zur Statusklärung gesperrt. Die technischen Angaben enthalten den Fehler.',
                    'The status response could not be processed. The last loaded result remains visible. Load the status again; further assessments remain unavailable until it is confirmed. Technical details contain the error.');
                return text(
                    'Die Verbindung zur Anwendung ist gestört; der aktuelle Laufstatus ist unbekannt. Der Server könnte noch weiterarbeiten. Der zuletzt geladene Ergebnisstand bleibt sichtbar. Prüfe zuerst die Verbindung und lade den Status, bevor du weitere Bewertungen anforderst.',
                    'The connection to the application is interrupted; the current run status is unknown. The server may still be working. The last loaded result remains visible. Check the connection and load the status before requesting further assessments.');
            }
            if (context.recoveryEvent === 'CONFLICT') return text(
                'Die letzte Aktion wurde wegen eines Konflikts mit dem gespeicherten Lauf abgewiesen. Wir haben den aktuellen Stand geladen. Prüfe die aktualisierten Ergebnisse und offenen Bewertungen und wähle dann die passende Aktion. Die Aktion wurde nicht automatisch wiederholt.',
                'The last action was rejected because it conflicted with the saved run. We have loaded the current state. Review the updated results and open assessments before choosing the next action. The action was not repeated automatically.');
            if (context.recoveryEvent === 'UNCONFIRMED' || context.recoveryEvent === 'RECONNECTED') return text(
                'Der aktuelle Stand wurde vom Server geladen. Nach der Verbindungsunterbrechung wurde keine KI-Anfrage automatisch wiederholt. Richte die nächste Aktion nach dem angezeigten Laufstatus aus.',
                'The current state has been loaded from the server. No model request was repeated automatically after the connection interruption. Choose the next action according to the displayed run status.');
            if (context.recoveryEvent === 'REJECTED') return text(
                'Die letzte Aktion wurde vom Server abgewiesen. Der gespeicherte Laufstatus wurde neu geladen. Die technischen Angaben enthalten den Ablehnungsgrund.',
                'The server rejected the last action. The saved run status has been reloaded. Technical details contain the rejection reason.');
            if (S.analysisRecovery?.state === 'RUNNING') return text(
                'Die Analyse wird auf dem Server bearbeitet. Du kannst den Status aktualisieren oder den Lauf abbrechen.',
                'The analysis is being processed on the server. You can refresh its status or cancel the run.');
            return '';
        }
        function setBusy(value) {
            ['copilotBtn', 'analyzeBtn'].forEach(function (id) {
                var b = document.getElementById(id);
                if (b) {
                    b.disabled = value || (id === 'analyzeBtn' && services.analysisReady() === false);
                    b.setAttribute('aria-busy', String(value));
                }
            });
            var spinner = document.getElementById('copilotSpinner');
            if (spinner) spinner.classList.toggle('d-none', !value);
        }
        function partialResultMessage() {
            if (!S.currentArchView) return text(
                'Teilergebnis verfügbar. Für diesen Ergebnisstand liegt noch keine Architekturansicht vor. Offene Bewertungen bleiben erhalten.',
                'Partial result available. No architecture view is retained for this result yet. Unassessed areas remain open.');
            if (S.currentArchView && Array.isArray(S.currentArchView.includedElements) && !S.currentArchView.includedElements.length) {
                return text('Noch keine bewertete Architektur verfügbar. Auftrag und offene Prüfungen bleiben erhalten.',
                    'No assessed architecture is available yet. The requirement and open assessments are retained.');
            }
            return text(
                'Architektur-Teilergebnis verfügbar. Offene Bereiche sind nicht negativ bewertet. Globale Lücken-, Muster- und Empfehlungsaussagen bleiben bis zur Nachbewertung offen.',
                'Partial architecture available. Open areas are not negative assessments. Global gap, pattern and recommendation conclusions remain open until assessment completes.');
        }
        function relationBudget() {
            var b = S.currentRelationSearchReport?.budget;
            return b && [b.callsPerSlice, b.maxTotalCalls, b.newCalls, b.spentCalls]
                .every(function (value) { return Number.isSafeInteger(value) && value >= 0; }) ? b : null;
        }
        function relationBudgetTotal(b) {
            return text('Gesamtbudget der Relationssuche: ', 'Total budget for relationship search: ')
                + b.spentCalls + ' / ' + b.maxTotalCalls;
        }
        function memoryStop(context) {
            return /^MEMORY_PRESSURE(:|$)/m.test(context?.pauseReason || '');
        }
        function budgetStop(context) {
            if (memoryStop(context)) return null;
            return /^(CALL_BUDGET|TOTAL_CALL_BUDGET|SOURCE_LIMIT|WORK_LIMIT)(:|$)/m.exec(context?.pauseReason || '')?.[1];
        }
        function budgetStopGuidance(context) {
            var code = budgetStop(context);
            if (!code) return '';
            var reason = code === 'TOTAL_CALL_BUDGET' ? text('Das Gesamtbudget der Relationssuche ist erreicht. ',
                'The total relationship search budget has been reached. ')
                : code === 'CALL_BUDGET' ? text('Das Startbudget für neue Relationsprüfungen ist erreicht. ',
                    'The initial budget for new relationship evaluations has been reached. ')
                    : code === 'SOURCE_LIMIT' ? text('Die Quellengrenze dieses Abschnitts ist erreicht. ',
                        'The source limit for this section has been reached. ')
                        : text('Die Suchschrittgrenze dieses Abschnitts ist erreicht. ',
                            'The search-step limit for this section has been reached. ');
            return reason + text('Weitere Sucharbeit ist offen; gespeicherte Antworten bleiben erhalten. ',
                'Further search work remains open; saved answers are retained. ')
                + (code === 'TOTAL_CALL_BUDGET' ? text('Für neue Prüfungen muss das Gesamtbudget erhöht werden.',
                    'The total budget must be increased before new evaluations can proceed.')
                    : text('Fortsetzen nutzt das verbleibende Gesamtbudget. Die Grenzen stehen in den Servereinstellungen.',
                        'Continue uses the remaining total budget. Limits are available in Server settings.'));
        }
        function canOpenBudgetSettings(context) {
            return Boolean(budgetStop(context) && services.canConfigure() && document.getElementById('pref-relations-section'));
        }
        function message() {
            const {busy, liveWork} = activity();
            var r = S.analysisRecovery;
            if (!r) return '';
            var label = {
                RUNNING: text('Bewertung läuft', 'Assessment running'),
                PAUSED: text('Pausiert – Prüfung erforderlich', 'Paused – review required'),
                COMPLETED: text('Bewertung abgeschlossen', 'Assessment complete'),
                COMPLETED_WITH_GAPS: text('Teilergebnis – offene Bewertungsbereiche', 'Partial result – unassessed areas'),
                CANCELLED: text('Abgebrochen – gültige Ergebnisse erhalten', 'Cancelled – valid results retained'),
                STOPPED: text('Unterbrochen – gespeicherte Antworten erhalten', 'Interrupted – saved answers retained')
            }[r.state] || r.state;
            var c = current();
            if (c?.followupState === 'RUNNING') label = c.followupLabel;
            if (c?.followupState === 'PAUSED') label = text('Copilot-Folgeschritt fehlgeschlagen', 'Copilot follow-up failed');
            if (c?.followupState === 'CANCELLED') label = text('Abgebrochen – gültige Ergebnisse erhalten', 'Cancelled – valid results retained');
            if (c?.followupState === 'COMPLETED') label = text('Copilot abgeschlossen', 'Copilot complete');
            if (c?.followupState === 'COMPLETED_SCOPED') label = text('Gewählte Analyse abgeschlossen', 'Selected analysis complete');
            if (c?.followupState === 'COMPLETED_WITH_GAPS') label = text('Copilot beendet – Teilergebnis', 'Copilot finished – partial result');
            if (c?.evidenceConflict) label = text('Frühere lokale Evidenz – Serverergebnis verfügbar', 'Earlier local evidence – server result available');
            if (c?.syncState === 'CHECKING') label = text('Aktuellen Laufstatus laden', 'Loading current run status');
            if (c?.syncState === 'UNAVAILABLE') label = c.observationStatus === 410 ? text('Analyse abgelaufen', 'Analysis expired')
                : c.observationKind === 'CONNECTION'
                ? text('Verbindung gestört – Status unbekannt', 'Connection interrupted – status unknown')
                : text('Status unbekannt – erneute Prüfung erforderlich', 'Run status unknown – check again');
            var openCount = (r.openQuestions || []).length;
            var relations = S.currentRelationSearchReport?.progress?.verifiedRelations;
            var detail = (openCount ? ' · ' + openCount + text(' Prüfungen offen', ' assessments open') : '')
                + (Number.isFinite(relations) ? ' · ' + relations + text(' Beziehungen bestätigt', ' relations verified') : '');
            if (busy && liveWork && statusKnown()) return liveWork + detail;
            var budget = relationBudget();
            if (budget && r.state !== 'RUNNING') detail += ' · ' + relationBudgetTotal(budget);
            return label + ' · ' + (r.completedCalls || 0) + (c?.syncState
                ? text(' Abfragen zuletzt bestätigt', ' requests last confirmed') : text(' Abfragen abgeschlossen', ' requests complete')) + detail
                + (r.currentNode && r.state === 'RUNNING' && statusKnown() ? ' · ' + r.currentNode : '');
        }
        function update(restored) {
            const {busy} = activity();
            var r = S.analysisRecovery;
            var c = current();
            ui.update(message(), busy, Boolean(r && (['RUNNING', 'PAUSED', 'STOPPED'].includes(r.state)
                || c?.followupState === 'RUNNING' || c?.followupState === 'PAUSED')), restored);
            renderCoverage();
            if (typeof document.dispatchEvent === 'function') document.dispatchEvent(new CustomEvent('taxonomy:analysis-recovery-updated'));
        }
        // Capture presentation before scoring touches lastAnalyzedText or hides its panels.
        // Only the same continuation may retain this view; do not attach it to new evidence.
        function retainArchitecture(context, action) {
            var view = action !== 'START' && context.request.includeArchitectureView !== false
                && S.lastAnalyzedText === context.request.businessText ? S.currentArchView : null;
            var fields = view ? ['architectureViewPanel', 'architecturePlaceholder'].map(function (id) {
                var element = document.getElementById(id);
                return element ? { id: id, element: element, display: element.style.display } : null;
            }).filter(Boolean) : [];
            return function () {
                if (!view || !inScope(context) || S.currentArchView !== view) return;
                fields.forEach(function (field) {
                    if (document.getElementById(field.id) === field.element) field.element.style.display = field.display;
                });
            };
        }
        function nodeLabels() {
            // Resolve presentation names only from the retained snapshot, never from a newer catalogue.
            var names = new Map(), queue = Array.isArray(S.taxonomyData) ? S.taxonomyData.slice() : [], seen = new Set();
            for (var at = 0; at < queue.length && at < 100000; at++) {
                var node = queue[at]; if (!node || seen.has(node)) continue; seen.add(node);
                names.set(node.code, text(node.nameDe || node.nameEn, node.nameEn || node.nameDe));
                if (Array.isArray(node.children) && queue.length + node.children.length <= 100000) queue.push.apply(queue, node.children);
            }
            return function nodeLabel(q) { return (q.nodes || []).map(function (code) {
                var name = names.get(code); return name && name !== code ? name + ' (' + code + ')' : code;
            }).join(', '); };
        }
        function semanticClarification(q) {
            return typeof q?.error === 'string' && /^(ROOT|RELATION)_UNRESOLVED:/.test(q.error);
        }
        function explanation(q) {
            if (!q) return '';
            if (semanticClarification(q)) return q.error.replace(/^(ROOT|RELATION)_UNRESOLVED:/, '').trim();
            if (q.outcomeUncertain) return text('Der Ausgang dieser Anfrage ist unklar. Eine Wiederholung benötigt Ihre Entscheidung.',
                'The outcome of this request is uncertain. Repeating it requires your decision.');
            var diagnostic = services.diagnose(q.error);
            if (diagnostic) return diagnostic;
            return text('Diese Bewertung konnte nicht abgeschlossen werden. Andere verwertbare Ergebnisse bleiben erhalten.',
                'This assessment could not be completed. Other usable results are retained.');
        }

        function renderGuidance(body, el, c, r) {
            var guidance = recoveryGuidance(c);
            if (guidance) { var statusNote = el('p', guidance); statusNote.id = 'analysisRecoveryGuidance'; statusNote.setAttribute('role', 'status'); body.append(statusNote); }
            if (statusKnown() && ['PAUSED', 'STOPPED'].includes(r.state)) {
                var stopGuidance = memoryStop(c) ? text(
                    'Speicherschutz aktiv. Setzen Sie die Analyse fort, sobald wieder genügend Serverspeicher verfügbar ist. Gespeicherte Antworten bleiben erhalten.',
                    'The memory guard stopped this analysis. Continue when sufficient server memory is available. Saved answers are retained.')
                    : budgetStopGuidance(c);
                if (stopGuidance) body.append(el('p', stopGuidance));
                // A semantic question is independent of why execution stopped.
                // Always retain the actual stop diagnostics above the selection.
                var reason = el('p', text('Grund der Unterbrechung: ', 'Reason for interruption: ')
                    + (c.pauseReason || text('Kein konkreter Unterbrechungsgrund gespeichert.',
                        'No specific interruption reason was recorded.')));
                reason.id = 'analysisRecoveryStopReason';
                reason.style.whiteSpace = 'pre-wrap';
                body.append(reason);
            }
            var budget = relationBudget();
            if (budget && r.state !== 'RUNNING') {
                var budgetNote = el('p', relationBudgetTotal(budget) + ' · '
                    + text('Neue Prüfungen dieses Durchlaufs: ', 'New evaluations in this execution: ') + budget.newCalls
                    + ' · ' + text('Startbudget: ', 'Initial budget: ') + budget.callsPerSlice);
                budgetNote.id = 'analysisRecoveryRelationBudget';
                body.append(budgetNote);
            }
        }

        function dialogActions({c, r, selected, selectedKeys, matchesWording, ready}) {
            const {busy, reading, activeRead} = activity();
            const options = [];
            var version = r.version;
            function decide(action, keys) {
                if (!inScope(c)) return;
                if (S.analysisRecovery?.version !== version || !decisionsAvailable()) { open(); return; }
                return run(action, keys);
            }
            var refreshOption = { id: 'analysisRecoveryRefresh', shortLabel: text('Status laden', 'Load status'),
                label: c.syncState === 'UNAVAILABLE' ? text('Verbindung prüfen und Status laden', 'Check connection and load status')
                    : text('Status aktualisieren', 'Refresh status'),
                disabled: activeRead, handler: function () { return refresh(); } };
            if (!statusKnown()) options.push(refreshOption);
            if (matchesWording && c.evidenceConflict && statusKnown()) options.push({ id: 'analysisRecoveryLoadResult',
                label: text('Serverergebnis laden', 'Load saved server result'), disabled: Boolean(reading || busy),
                handler: function () { return refresh({ acceptSavedResult: true }); } });
            if ((c.extensionRejection || c.evidenceConflict || r.state === 'CANCELLED') && statusKnown()) options.push({ id: 'analysisRecoveryStartNew',
                label: text('Neue Analyse mit aktueller Auswahl starten (ersetzt sichtbare Ergebnisse)',
                    'Start a new analysis with the current selection (replaces visible results)'),
                disabled: Boolean(reading || busy || !input()), handler: function () {
                    if (!ownsContext(c) || !statusKnown() || S.analysisRecovery?.version !== version
                            || !matchesWording && !canReviewCancellation(c)) { open(); return; }
                    return startAnalysis(c.noFollowups, true);
                } });
            if (ready && r.state === 'STOPPED') {
                options.push({ id: 'analysisRecoveryContinue', shortLabel: text('Fortsetzen', 'Continue'),
                    label: text('Gespeicherten Stand fortsetzen', 'Continue saved progress'), handler: function () { return decide('CONTINUE'); } });
            } else if (!busy && !c.evidenceConflict && statusKnown() && r.state === 'COMPLETED' && !stopped()) {
                options.push({ id: 'analysisRecoveryRetryStage', label: text('Copilot fortsetzen', 'Continue Copilot'), handler: followups });
            }
            if (ready && canOpenBudgetSettings(c)) {
                options.push({ id: 'analysisRecoveryBudgetSettings', label: text('Budgeteinstellungen', 'Budget settings'),
                    handler: function () {
                        if (!inScope(c) || !decisionsAvailable() || !canOpenBudgetSettings(c)) return;
                        ui.close();
                        services.openSettings();
                        var section = document.getElementById('pref-relations-section');
                        section.scrollIntoView({ block: 'start' });
                        section.focus({ preventScroll: true });
                    } });
            }
            if (ready && !stopped() && selected) {
                options.push({ id: 'analysisRecoveryRetry', shortLabel: text('Neu bewerten', 'Reassess'), label: text('Neue KI-Bewertung anfordern', 'Request a new AI assessment'),
                    handler: function () { if (selectedKeys.size) return decide('RETRY', Array.from(selectedKeys)); } });
                if (!selected.skipped) options.push({ id: 'analysisRecoverySkip', shortLabel: text('Offenlassen', 'Leave open'), label: text('Bereich offenlassen und fortfahren', 'Leave area unassessed and continue'),
                    handler: function () { if (selectedKeys.size) return decide('SKIP', Array.from(selectedKeys)); } });
            }
            if (!stopped() && (['RUNNING', 'PAUSED', 'STOPPED'].includes(r.state) || ['RUNNING', 'PAUSED'].includes(c.followupState)))
                options.push({ id: 'analysisRecoveryCancelDialog', shortLabel: text('Abbrechen', 'Cancel'), label: text('Lauf abbrechen', 'Cancel run'), handler: cancel });
            if (matchesWording && statusKnown()) options.push(refreshOption);
            return options;
        }

        function multipleSelection(body, el, {questions, selectedKeys, nodeLabel, updateSelection, selectionSummary}) {
            var multiple, selectionPage, pageNumber = 0;
            function renderSelectionPage() {
                selectionPage.replaceChildren();
                questions.slice(pageNumber * 50, (pageNumber + 1) * 50).forEach(function (q) {
                    var label = el('label'); label.className = 'd-block';
                    var check = el('input'); check.type = 'checkbox'; check.checked = selectedKeys.has(q.key);
                    check.addEventListener('change', function () {
                        if (check.checked) selectedKeys.add(q.key); else selectedKeys.delete(q.key); updateSelection();
                    });
                    label.append(check, el('span', ' ' + nodeLabel(q))); selectionPage.append(label);
                });
                if (questions.length > 50) {
                    selectionPage.append(el('p', (pageNumber * 50 + 1) + '–' + Math.min((pageNumber + 1) * 50, questions.length) + ' / ' + questions.length));
                    [['analysisRecoveryPreviousPage', -1, text('Vorherige Seite', 'Previous page')],
                     ['analysisRecoveryNextPage', 1, text('Nächste Seite', 'Next page')]].forEach(function (entry) {
                        var button = el('button', entry[2]); button.type = 'button'; button.id = entry[0]; button.className = 'btn btn-sm btn-outline-secondary';
                        button.disabled = entry[1] < 0 ? pageNumber === 0 : (pageNumber + 1) * 50 >= questions.length;
                        button.addEventListener('click', function () { if (!button.disabled) { pageNumber += entry[1]; renderSelectionPage(); } }); selectionPage.append(button);
                    });
                }
            }
            if (questions.length > 1 && !activity().busy && !stopped()) {
                multiple = el('details'); multiple.id = 'analysisRecoveryMultiple';
                multiple.append(el('summary', text('Mehrere Prüfungen auswählen', 'Select multiple assessments')));
                selectionPage = el('div'); multiple.append(selectionSummary, selectionPage); body.append(multiple);
                multiple.addEventListener('toggle', function () { if (multiple.open) renderSelectionPage(); });
            }
            return () => { if (multiple?.open) renderSelectionPage(); };
        }

        function renderQuestions(body, el, {c, selected, selectedKeys, questions, options, ready, note}) {
            const nodeLabel = nodeLabels();
            if (!stopped() && ready) body.append(el('p', text(
                'Neu bewerten sendet eine neue KI-Anfrage für die gewählte Bewertung und setzt die Analyse fort. Offenlassen setzt die weitere Analyse fort; der betroffene Bereich bleibt nicht bewertet.',
                'Reassess sends a new AI request for the selected assessment and continues the analysis. Leave open continues the remaining analysis; the affected area stays unassessed.')));
            var assessmentState = el('p'), attempts = el('p'), uncertain = el('p'), clarification = el('p');
            function updateSelected() {
                note.textContent = explanation(selected);
                if (technical) technical.textContent = selected.error || '';
                assessmentState.textContent = selected.skipped
                    ? text('Bewertung offengelassen – betroffener Bereich nicht bewertet.', 'Assessment left unassessed – affected area remains open.')
                    : selected.error?.startsWith('ROOT_UNRESOLVED:')
                        ? text('Bereichsrelevanz erfordert Klärung.', 'Area relevance needs clarification.')
                    : selected.error?.startsWith('RELATION_UNRESOLVED:')
                        ? text('Beziehungsbewertung erfordert Klärung.', 'Relation assessment needs clarification.')
                        : text('LLM-Bewertung fehlgeschlagen.', 'LLM assessment failed.');
                attempts.textContent = text('Versuche: ', 'Attempts: ') + selected.attempts;
                uncertain.textContent = selected.outcomeUncertain ? text(
                    'Der Anbieter könnte die letzte Anfrage bereits verarbeitet oder berechnet haben. Nach einer Worker-Unterbrechung ist eine explizite Entscheidung erforderlich: wiederholen oder offenlassen. Gespeicherte gültige Antworten werden ohne erneute Anbieteranfrage wiederverwendet.',
                    'The provider may already have processed or billed the last request. After a worker interruption, an explicit decision is required: retry or leave open. Saved validated answers are reused without another provider request.') : '';
                uncertain.hidden = !selected.outcomeUncertain;
                var semantic = semanticClarification(selected);
                clarification.textContent = semantic ? text(
                    'Die fachliche Zuordnung ist offen. Du kannst den Bereich offenlassen und die übrige Analyse fortsetzen oder die Anforderung ergänzen und neu analysieren. Eine erneute KI-Bewertung kann ohne zusätzliche Informationen zur gleichen Unsicherheit führen.',
                    'The semantic assignment remains open. You can leave this area unassessed and continue the remaining analysis, or refine the requirement and start a new analysis. Another model assessment without additional information may lead to the same uncertainty.') : '';
                clarification.hidden = !semantic;
            }
            if (questions.length > 1) {
                var label = el('label', text('Offene LLM-Bewertung – betroffene Knoten: ', 'Open LLM assessment – affected nodes: '));
                var select = el('select'); select.id = 'analysisRecoveryQuestion'; select.className = 'form-select';
                questions.forEach(function (q) { var o = el('option', nodeLabel(q)); o.value = q.key; select.append(o); });
                select.value = selected.key;
                select.addEventListener('change', function () {
                    selected = questions.find(function (q) { return q.key === select.value; });
                    if (selectedKeys.size <= 1) { selectedKeys.clear(); selectedKeys.add(selected.key); }
                    updateSelected(); updateSelection();
                    refreshSelection();
                    details.open = false; detailBody.replaceChildren(); loadedKey = null;
                });
                label.append(select); body.append(label);
            }
            else body.append(el('p', text('Betroffene Knoten: ', 'Affected nodes: ') + nodeLabel(selected)));
            var selectionSummary = el('p'); selectionSummary.id = 'analysisRecoverySelectionCount';
            function updateSelection() {
                selectionSummary.textContent = selectedKeys.size + text(' Prüfungen für diese Aktion ausgewählt.', ' assessments selected for this action.');
                var retry = options.find(function (o) { return o.id === 'analysisRecoveryRetry'; });
                if (retry) {
                    retry.disabled = !selectedKeys.size;
                    retry.label = selectedKeys.size > 1 ? text('Ausgewählte Prüfungen wiederholen', 'Retry selected assessments')
                        : text('LLM-Anfrage wiederholen und fortsetzen', 'Retry LLM request and continue');
                    var button = document.getElementById(retry.id);
                    if (button) { button.disabled = retry.disabled; button.textContent = retry.label; button.setAttribute('aria-label', retry.label);
                        if (button.dataset) button.dataset.fullLabel = retry.label; }
                }
                var skip = options.find(function (o) { return o.id === 'analysisRecoverySkip'; });
                if (skip) {
                    skip.disabled = !selectedKeys.size || questions.some(function (q) { return selectedKeys.has(q.key) && q.skipped; });
                    var skipButton = document.getElementById(skip.id); if (skipButton) skipButton.disabled = skip.disabled;
                }
            }
            const refreshSelection = multipleSelection(body, el, {questions, selectedKeys, nodeLabel, updateSelection, selectionSummary});
            updateSelection(); updateSelected(); body.append(assessmentState, clarification, attempts, uncertain);
            var details = el('details'); details.append(el('summary', text('Prompt und Antwort anzeigen', 'Show prompt and response')),
                el('p', text('Die Auswahl bezeichnet eine interne LLM-Anfrage und ihre betroffenen Knoten. Prompt und Antwort enthalten die Bewertungsdetails.',
                    'The selection identifies an internal LLM request and its affected nodes. The prompt and response contain the assessment details.')),
                el('p', text('Technische Originaldaten bleiben unverändert und können in einer anderen Sprache vorliegen. Neue Begründungen verwenden die ausgewählte KI-Antwortsprache.',
                    'Original technical evidence is preserved and may use a different language. New explanations use the selected AI answer language.')));
            var technical = el('p', selected.error || '');
            var detailBody = el('div'); details.append(technical, detailBody); body.append(details); var loadedKey = null;
            details.addEventListener('toggle', async function () {
                if (!details.open || loadedKey === selected.key) return;
                var key = selected.key; loadedKey = key;
                try {
                    var evidence = await readQuestion(c, key);
                    if (!inScope(c) || key !== selected.key) return;
                    detailBody.replaceChildren(services.renderPrompt(evidence.prompt, {
                        headingTag: 'h3', originalLength: evidence.promptLength,
                        emptyMessage: text('Nicht gespeichert.', 'Not retained.')
                    }),
                        el('h3', text('Antwort', 'Response')), el('pre', evidence.rawResponse || text('Keine Antwort erhalten.', 'No response received.')));
                } catch (error) { if (!inScope(c) || key !== selected.key) return; loadedKey = null; detailBody.textContent = error.message; }
            });
        }

        function open() {
            var c = current(), r = S.analysisRecovery;
            var matchesWording = inScope(c);
            if (!r || !matchesWording && !canReviewCancellation(c)) return;
            var questions = r.openQuestions || [];
            var selected = questions.find(function (q) { return !q.skipped; }) || questions[0];
            var selectedKeys = new Set(selected ? [selected.key] : []);
            const ready = decisionsAvailable();
            const options = dialogActions({c, r, selected, selectedKeys, matchesWording, ready});
            ui.open('Copilot', message(), function (body, el) {
                renderGuidance(body, el, c, r);
                var note = el('p', explanation(selected));
                body.append(note);
                body.append(el('p', text('Gültige Bewertungen bleiben erhalten. Unbekannt bedeutet nicht „nicht relevant“.',
                    'Valid assessments are retained. Unknown does not mean irrelevant.')));
                if (c.observationError || c.decisionDiagnostic) {
                    var diagnostics = el('details'); diagnostics.id = 'analysisRecoveryTechnical';
                    diagnostics.append(el('summary', text('Technische Angaben', 'Technical details')),
                        el('pre', Array.from(new Set([c.decisionDiagnostic, c.observationError].filter(Boolean))).join('\n')));
                    body.append(diagnostics);
                }
                if (c.followupError) body.append(el('p', c.followupError));
                if (!selected) return;
                renderQuestions(body, el, {c, selected, selectedKeys, questions, options, ready, note});
            }, options);
        }
        function renderCoverage() {
            var tree = document.getElementById('taxonomyTree');
            if (!tree) return;
            services.refreshSummaries(S.currentScores);
            var coverage = S.analysisCoverage;
            var warning = document.getElementById('analysisCoverageWarning');
            var isOpen = Boolean(coverage?.failedOrBlockedNodes);
            if (!isOpen) {
                warning?.remove();
            } else {
                if (!warning) {
                    warning = document.createElement('div'); warning.id = 'analysisCoverageWarning';
                    warning.className = 'analysis-coverage-warning'; tree.parentNode.insertBefore(warning, tree);
                }
                var message = text('Teilergebnis: ', 'Partial result: ') + coverage.failedOrBlockedNodes
                    + text(' Knoten wegen offener Bewertung ungeklärt. Die übrigen Bewertungen bleiben gültig.',
                        ' nodes unresolved because assessment is open. Other assessments remain valid.');
                if (warning.textContent !== message) warning.textContent = message;
            }
            // Action buttons also carry data-code. Only actual catalogue rows get a badge.
            // Unchanged observations must not tear down/reinsert reading content on every heartbeat.
            tree.querySelectorAll('.tax-node[data-code]').forEach(function (node) {
                var code = node.getAttribute('data-code'), assessment = isOpen ? coverage.nodes?.[code] : null;
                var label = !assessment ? '' : assessment.reason && /^(FAILED|LEFT_OPEN|BLOCKED_BY|INTERRUPTED):/.test(assessment.reason)
                    ? text('Nicht bewertet', 'Unassessed') : assessment.descendants !== 'COMPLETE'
                        && assessment.state !== 'UNKNOWN' ? text('Unterbaum teilweise bewertet', 'Subtree partly assessed') : '';
                var row = node.querySelector(':scope > .tax-node-header') || node;
                var badge = row.querySelector(':scope > .analysis-coverage-node');
                var id = 'analysisCoverage-' + code;
                var described = (row.getAttribute('aria-describedby') || '').split(/\s+/).filter(function (value) { return value && value !== id; });
                if (!label) { badge?.remove(); }
                else {
                    if (!badge) {
                        badge = document.createElement('span'); badge.id = id;
                        badge.className = 'analysis-coverage-node';
                        row.append(document.createTextNode(' '), badge);
                    }
                    if (badge.textContent !== label) badge.textContent = label;
                }
                var next = described.join(' ');
                if ((row.getAttribute('aria-describedby') || '') !== next) {
                    if (next) row.setAttribute('aria-describedby', next); else row.removeAttribute('aria-describedby');
                }
                // The visible state belongs to this header's name; keep the full
                // definition and score explanation in its existing descriptions.
                services.syncTreeItem(row);
            });
        }

        return Object.freeze({setBusy, update, open, renderCoverage, partialResultMessage, retainArchitecture});
    }

    window.TaxonomyRecoveryPresentation = Object.freeze({create});
}());

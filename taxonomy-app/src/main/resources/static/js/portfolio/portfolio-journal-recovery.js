/* Explicit recovery of a saved analysis journal after a lost worker or a saved memory stop. */
(function () {
    'use strict';
    const words = {
        de: {
            inspect: 'Gespeicherten Analysestand prüfen', checking: 'Der gespeicherte Analysestand wird geprüft…',
            hint: 'Bereits gespeicherte Antworten werden weiterverwendet. Nur der Server entscheidet, ob der vorherige Lauf beendet ist.',
            questions: 'Wählen Sie die Modellfragen, für die Sie eine Entscheidung treffen möchten.',
            uncertain: 'Der Ausgang dieser Modellanfrage ist unbekannt.',
            cost: 'Wiederholen sendet die markierten Modellfragen erneut. Der Anbieter kann sie dadurch ein zweites Mal berechnen. Übersprungene Fragen bleiben als Lücken im Ergebnis.',
            CONTINUE: 'Gespeicherte Analyse fortsetzen', RETRY: 'Ausgewählte Fragen wiederholen', SKIP: 'Ausgewählte Fragen überspringen',
            queued: 'Die Fortsetzung wurde angenommen. Der Fortschritt wird im bestehenden Vorgang angezeigt.',
            empty: 'Für diese Anforderung gibt es keinen unterbrochenen Analyseschritt.',
            unavailable: 'Eine Fortsetzung ist für diesen gespeicherten Stand nicht verfügbar.',
            retainedClaimActive: 'Der Server hat den vorherigen Lauf noch nicht zur Wiederherstellung freigegeben. Prüfen Sie den gespeicherten Stand später erneut.',
            noRetainedJournal: 'Für diesen Versuch gibt es keinen gespeicherten lokalen Fragenstand. Prüfen Sie die normale Wiederholungsfunktion.',
            changedMemoryRevision: 'Das gespeicherte Ergebnis und das Fragenjournal haben inzwischen unterschiedliche Revisionen. Öffnen Sie den aktuellen Analysestand erneut.',
            changedRecoverySource: 'Der ausgewählte Analysestand wurde inzwischen ersetzt. Öffnen Sie den aktuellen Stand und prüfen Sie die Modellfragen erneut.',
            changedJournalRevision: 'Das Fragenjournal wurde inzwischen geändert. Prüfen Sie die aktuelle Revision, bevor Sie entscheiden.',
            changedRequirementVersion: 'Die Anforderung wurde geändert. Starten Sie für die aktuelle Version eine neue Analyse.',
            savedSnapshot: 'Für diesen Analyseschritt gibt es bereits ein gespeichertes Ergebnis. Prüfen Sie dort die angebotene Fortsetzung.',
            noNewerBudgetCycle: 'Das gespeicherte Fragenjournal enthält zu diesem Teilstand keinen neueren unterbrochenen Fortsetzungslauf.',
            cancelledJob: 'Der Analysejob wurde abgebrochen.',
            cancelledJournal: 'Der ursprüngliche Analysestand wurde abgebrochen.',
            recoveryDecisionQueued: 'Die geprüfte Wiederherstellung ist vorgemerkt und wurde noch nicht gestartet.',
            lost: 'Die Antwort auf die Fortsetzung ist ausgeblieben. Der gespeicherte Status wird geprüft; der Befehl wird nicht automatisch wiederholt.',
            pass: 'Prüfdurchlauf', attempts: 'Versuche', failed: 'Der Analysestand konnte nicht geprüft werden.'
        },
        en: {
            inspect: 'Check saved analysis state', checking: 'Checking the saved analysis state…',
            hint: 'Saved answers will be reused. The server determines whether the previous execution has ended.',
            questions: 'Select the model questions for which you want to make a recovery decision.',
            uncertain: 'The outcome of this model request is unknown.',
            cost: 'Retry sends the selected model questions again. The provider may charge for them a second time. Skipped questions remain recorded as gaps in the result.',
            CONTINUE: 'Continue saved analysis', RETRY: 'Retry selected questions', SKIP: 'Skip selected questions',
            queued: 'Continuation was accepted. Progress is shown in the existing operation.',
            empty: 'This requirement has no interrupted analysis step.',
            unavailable: 'Continuation is unavailable for this saved state.',
            lost: 'The continuation response was lost. Checking saved status without automatically repeating the command.',
            pass: 'Verification pass', attempts: 'Attempts', failed: 'The analysis state could not be checked.'
        }
    };

    function attach(options) {
        const text = words[options.locale === 'de' ? 'de' : 'en'];
        function recoveryReason(reason) {
            if (options.locale !== 'de') return reason || text.unavailable;
            const routineReasons = {
                'The retained worker claim has not expired; observe it and check recovery again after ordinary claim expiry': 'retainedClaimActive',
                'This attempt has no retained local question journal; ordinary retry remains available': 'noRetainedJournal',
                'This item has a saved snapshot; use its snapshot continuation decision': 'savedSnapshot',
                'The retained journal has no newer interrupted budget cycle for this snapshot': 'noNewerBudgetCycle',
                'The analysis job was cancelled': 'cancelledJob',
                'The memory-stopped snapshot and the retained journal no longer share the same revision': 'changedMemoryRevision',
                'The requirement version changed; start a new analysis for the current version': 'changedRequirementVersion',
                'The recovery source identity changed; refresh the original item before deciding': 'changedRecoverySource',
                'A newer journal revision exists; refresh before deciding': 'changedJournalRevision',
                'The original journal was cancelled': 'cancelledJournal',
                'A reviewed recovery decision is queued; no replacement worker has been admitted yet': 'recoveryDecisionQueued'
            };
            return text[routineReasons[reason]] || reason || text.unavailable;
        }
        const root = options.element;
        const lifecycle = new AbortController();
        const listenerOptions = {signal: lifecycle.signal};
        let current = null, identity = '', generation = 0, busy = false, departed = false, authenticationInvalidated = false;
        let candidates = [], actions = [], controller = null;
        function node(tag, content, className) {
            const result = document.createElement(tag);
            if (content) result.textContent = content;
            if (className) result.className = className;
            return result;
        }
        const inspect = node('button', text.inspect, 'btn btn-sm btn-outline-primary');
        inspect.type = 'button'; inspect.dataset.sessionControl = 'inspect-analysis-recovery';
        inspect.dataset.sessionTestOutcome = 'read';
        const status = node('p', '', 'small mt-2 mb-2'); status.setAttribute('role', 'status');
        const body = node('div', '', 'mt-2 text-break');
        root.append(node('p', text.hint, 'small mt-3 mb-2'), inspect, status, body);
        inspect.addEventListener('click', refresh);
        function allowed() { return !departed && options.allowed() === true; }
        function controls() {
            inspect.disabled = busy || departed || candidates.length === 0;
            for (const entry of actions) entry.button.disabled = busy || !allowed() || !entry.ready();
        }
        function owns(token) { return !departed && generation === token; }
        function update(operation) {
            current = operation;
            const next = (['CANCELLED', 'CANCELLING'].includes(operation?.status) ? [] : operation?.jobs || []).flatMap((job, index) => (job.items || [])
                // A later attempt can stop while still retaining the previous cycle's snapshot.
                .filter(item => item.requirementId === options.requirementId
                    && (['RUNNING', 'PENDING', 'FAILED'].includes(item.status) || item.status === 'PARTIAL' && item.snapshotId))
                .map(item => ({job, item, pass: index + 1})));
            const key = JSON.stringify([operation?.operationId, next.map(c =>
                [c.job.id, c.item.id, c.item.attempt, c.item.requirementVersionId, c.item.status, c.item.snapshotId])]);
            if (identity !== key) {
                identity = key; ++generation; controller?.abort(); busy = false;
                actions = []; body.replaceChildren(); status.textContent = '';
            }
            candidates = next; controls();
        }
        async function refresh() {
            if (busy || departed || !current) return;
            const token = ++generation, selected = candidates.slice();
            controller?.abort(); controller = new AbortController();
            busy = true; actions = []; body.replaceChildren(); status.textContent = text.checking; controls();
            const results = await Promise.allSettled(selected.map(c => options.api.getAnalysisRecovery(
                options.projectId, c.job.id, c.item.id, {...options.requestOptions, signal: controller.signal})));
            if (!owns(token)) return;
            busy = false; status.textContent = selected.length ? '' : text.empty;
            let queued = false;
            results.forEach((result, index) => {
                const c = selected[index];
                if (result.status !== 'fulfilled') {
                    body.append(node('p', recoveryReason(result.reason?.message || text.failed), 'text-danger small')); return;
                }
                queued = render(c, result.value, token) || queued;
            });
            controls();
            if (queued && owns(token)) await options.onObserved?.();
        }
        function render(candidate, decision, token) {
            const row = node('section', '', 'border rounded p-2 mb-2');
            row.append(node('h3', options.itemLabel || text.pass + ' ' + candidate.pass, 'h6'));
            body.append(row);
            const matches = decision?.itemId === candidate.item.id && decision?.attempt === candidate.item.attempt
                && decision?.requirementVersionId === candidate.item.requirementVersionId;
            if (!matches) {
                row.append(node('p', text.unavailable, 'small mb-0')); return false;
            }
            if (!decision.available || decision.queued) {
                row.append(node('p', decision?.queued ? text.queued : recoveryReason(decision?.reason), 'small mb-0'));
                return decision.queued === true;
            }
            const selected = new Map();
            const questions = (decision.questions || []).filter(q => !q.skipped);
            if (questions.length) {
                row.append(node('p', text.questions, 'small mb-2'), node('p', text.cost, 'small mb-2'));
                for (const q of questions) {
                    const label = node('label', '', 'd-block small mb-2');
                    const checkbox = node('input'); checkbox.type = 'checkbox'; checkbox.className = 'form-check-input me-2';
                    checkbox.checked = false; checkbox.addEventListener('change', controls);
                    selected.set(q.key, checkbox);
                    label.append(checkbox, node('span', (q.nodes || []).join(', ') || q.key));
                    label.append(node('span', ' · ' + text.attempts + ': ' + q.attempts));
                    if (q.outcomeUncertain) label.append(node('span', ' · ' + text.uncertain));
                    if (q.error) label.append(node('span', ' · ' + q.error));
                    row.append(label);
                }
            }
            const keys = () => [...selected].filter(([, checkbox]) => checkbox.checked).map(([key]) => key);
            const group = node('div', '', 'd-flex flex-wrap gap-2'); row.append(group);
            for (const action of (decision.actions || []).filter(a => ['CONTINUE', 'RETRY', 'SKIP'].includes(a))) {
                const button = node('button', text[action], 'btn btn-sm btn-outline-primary'); button.type = 'button';
                button.dataset.recoveryAction = action; button.dataset.sessionControl = 'recover-analysis-' + action.toLowerCase();
                button.dataset.sessionTestOutcome = 'operation';
                const ready = () => owns(token) && (action === 'CONTINUE' || keys().length > 0);
                actions.push({button, ready}); group.append(button);
                button.addEventListener('click', async () => {
                    if (busy || !allowed() || !ready()) return;
                    let completionToken = token;
                    busy = true; controls();
                    try {
                        await options.api.recoverAnalysis(options.projectId, candidate.job.id, candidate.item.id, {
                            attempt: decision.attempt, requirementVersionId: decision.requirementVersionId,
                            continuationId: decision.continuationId, continuationVersion: decision.continuationVersion,
                            action, questions: action === 'CONTINUE' ? [] : keys(), snapshotId: candidate.item.snapshotId || undefined
                        }, options.requestOptions);
                        if (!owns(token)) return;
                        completionToken = ++generation; actions = []; body.replaceChildren(); status.textContent = text.queued;
                        await options.onRecovered?.();
                    } catch (error) {
                        if (!owns(token) || error?.code === 'ABORTED') return;
                        busy = false;
                        const observationToken = generation + 1;
                        await refresh();
                        if (owns(observationToken)) {
                            status.textContent = (error?.status >= 400 && error?.status < 500 ? '' : text.lost + ' ') + (error?.message ? recoveryReason(error.message) : '');
                            await options.onObserved?.();
                        }
                    } finally { if (owns(completionToken)) {busy = false; controls();} }
                });
            }
        }
        function leave() { departed = true; ++generation; controller?.abort(); controls(); }
        window.addEventListener?.('pagehide', leave, listenerOptions);
        window.addEventListener?.('pageshow', event => {
            if (event.persisted && !authenticationInvalidated) {departed = false; identity = ''; update(current);}
        }, listenerOptions);
        document.addEventListener('taxonomy:repository-context-changed', leave, listenerOptions);
        document.addEventListener('taxonomy-api-auth-failure', () => {authenticationInvalidated = true; leave();}, listenerOptions);
        return {update, refresh, dispose() { leave(); lifecycle.abort(); }};
    }
    window.TaxonomyPortfolioRecovery = {attach};
}());

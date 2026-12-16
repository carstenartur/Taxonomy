/*
 * Non-blocking portfolio analysis jobs and cross-cutting GUI ergonomics.
 *
 * This adapter deliberately runs before taxonomy-portfolio.js. It keeps the
 * existing public REST contracts, but no longer blocks the entire page until a
 * queued analysis completes. It also adds capability-aware controls, accessible
 * job progress, guided evidence capture and translation of legacy hard-coded UI
 * fragments while the portfolio is incrementally decomposed into components.
 */
(function () {
    'use strict';

    const originalFetch = window.fetch.bind(window);
    const applicationBasePath = window.TaxonomyI18n?.getBasePath?.() || '';
    const terminalStatuses = new Set(['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']);
    const continuationDecisions = new Map();
    const pollIntervalMs = 1500;
    const storageKey = 'taxonomy.portfolio.analysisJobs.v2';
    const maximumRenderedItems = 100;
    const jobs = new Map();
    const jobPolls = new Map();
    const pendingRetries = new Set();
    const capabilityDisabledControls = new WeakSet();
    let pageActive = true;
    let mutationAccess = 'pending';
    let analysisExecutionAllowed = false;
    let jobRecovery = null;
    let locale = 'en';
    let dialogResolve = null;
    let mappingReviewPending = false;

    const messages = {
        en: {
            jobsTitle: 'Analysis jobs',
            jobsHelp: 'Analyses continue in the background. You can keep working and return after a reload.',
            jobsEmpty: 'No analysis jobs available.',
            jobsFilteredEmpty: 'No analysis jobs with this status.',
            filterLabel: 'Filter analysis jobs by status',
            filterAll: 'All statuses',
            jobProject: 'Project',
            jobId: 'Job ID', provider: 'AI target', version: 'Version', requirements: 'requirements',
            completionCount: '{completed} / {total} requirements with an analysis result', preparingJob: 'Preparing the analysis',
            resultCountUnavailable: 'Item result status unavailable',
            jobResponseInvalid: 'The response belongs to a different job or project.',
            retryFailed: 'Retry failed items',
            continueAnalysis: 'Continue analysis', reviewJournal: 'Review saved model questions', closeJournal: 'Close review',
            continueHint: 'Continue with saved answers and the remaining total relationship budget. Automatic continuation can extend the initial budget in the same operation. Open domain questions remain open.',
            continuationUnavailable: 'Continuation is currently unavailable.',
            continuationResponseInvalid: 'The continuation response did not contain a valid update for this analysis job.',
            openDetails: 'Show details',
            hideDetails: 'Hide details',
            analysisStarted: 'Analysis job started. Progress is available below.',
            jobCompleted: 'Analysis job completed.',
            jobPartial: 'Analysis job completed with partial results.',
            jobFailed: 'Analysis job failed. Review the affected requirements below.',
            queued: 'Queued',
            running: 'Running',
            successful: 'Successful',
            partial: 'Partial',
            failed: 'Failed',
            cancelled: 'Cancelled',
            requirement: 'Requirement',
            status: 'Status',
            attempts: 'Attempts',
            result: 'Result',
            moreItems: 'More items are available through the job resource.',
            permissionDenied: 'Your role can view this information but cannot change it.',
            permissionPending: 'Checking permission to edit the portfolio…',
            permissionUnavailable: 'Editing is unavailable because permissions could not be checked. Reload the page to try again.',
            evidenceTitle: 'Document review decision',
            evidence: 'Evidence or rationale',
            comment: 'Comment',
            evidenceHelp: 'Record what you actually verified. The application does not invent human evidence.',
            save: 'Save decision',
            cancel: 'Cancel',
            resolutionTitle: 'Resolve conflict',
            resolutionNote: 'Resolution note',
            evidenceRequired: 'Evidence is required for a confirmed decision.',
            requestFailed: 'The operation failed.',
            projectsNavigation: 'Projects',
            language: 'Language',
            close: 'Close',
            skip: 'Skip to project portfolio',
            title: 'Project, requirement, solution and product portfolio',
            unknownError: 'No additional error information is available.'
        },
        de: {
            jobsTitle: 'Analysejobs',
            jobsHelp: 'Analysen laufen im Hintergrund weiter. Sie können weiterarbeiten und nach einem Neuladen zurückkehren.',
            jobsEmpty: 'Keine Analysejobs vorhanden.',
            jobsFilteredEmpty: 'Keine Analysejobs mit diesem Status.',
            filterLabel: 'Analysejobs nach Status filtern',
            filterAll: 'Alle Status',
            jobProject: 'Projekt',
            jobId: 'Vorgangskennung', provider: 'KI-Ziel', version: 'Version', requirements: 'Anforderungen',
            completionCount: '{completed} / {total} Anforderungen mit Analyseergebnis', preparingJob: 'Analyse wird vorbereitet',
            resultCountUnavailable: 'Ergebnisstand der Einträge nicht verfügbar',
            jobResponseInvalid: 'Die Antwort gehört zu einem anderen Auftrag oder Projekt.',
            retryFailed: 'Fehlgeschlagene Einträge wiederholen',
            continueAnalysis: 'Analyse fortsetzen', reviewJournal: 'Gespeicherte Modellfragen prüfen', closeJournal: 'Prüfung schließen',
            continueHint: 'Mit gespeicherten Antworten und dem verbleibenden Gesamtbudget der Relationssuche fortsetzen. Automatisches Fortsetzen kann das Startbudget im selben Vorgang erweitern. Offene fachliche Fragen bleiben offen.',
            continuationUnavailable: 'Eine Fortsetzung ist momentan nicht verfügbar.',
            continuationResponseInvalid: 'Die Antwort auf die Fortsetzung enthält keinen gültigen Stand dieses Analysejobs.',
            openDetails: 'Details anzeigen',
            hideDetails: 'Details ausblenden',
            analysisStarted: 'Analysejob wurde gestartet. Der Fortschritt wird unten angezeigt.',
            jobCompleted: 'Analysejob wurde abgeschlossen.',
            jobPartial: 'Analysejob wurde mit Teilergebnissen abgeschlossen.',
            jobFailed: 'Analysejob ist fehlgeschlagen. Prüfen Sie unten die betroffenen Anforderungen.',
            queued: 'Wartend',
            running: 'Laufend',
            successful: 'Erfolgreich',
            partial: 'Teilweise',
            failed: 'Fehlgeschlagen',
            cancelled: 'Abgebrochen',
            requirement: 'Anforderung',
            status: 'Status',
            attempts: 'Versuche',
            result: 'Ergebnis',
            moreItems: 'Weitere Einträge sind über die Jobressource verfügbar.',
            permissionDenied: 'Ihre Rolle darf diese Information sehen, aber nicht verändern.',
            permissionPending: 'Die Berechtigung zum Bearbeiten des Portfolios wird geprüft…',
            permissionUnavailable: 'Das Bearbeiten ist nicht verfügbar, da die Berechtigungen nicht geprüft werden konnten. Laden Sie die Seite erneut.',
            evidenceTitle: 'Prüfentscheidung dokumentieren',
            evidence: 'Evidenz oder Begründung',
            comment: 'Kommentar',
            evidenceHelp: 'Dokumentieren Sie, was Sie tatsächlich geprüft haben. Die Anwendung erfindet keine menschliche Evidenz.',
            save: 'Entscheidung speichern',
            cancel: 'Abbrechen',
            resolutionTitle: 'Konflikt lösen',
            resolutionNote: 'Lösungsnotiz',
            evidenceRequired: 'Für eine bestätigte Entscheidung ist eine Evidenz erforderlich.',
            requestFailed: 'Die Operation ist fehlgeschlagen.',
            projectsNavigation: 'Projekte',
            language: 'Sprache',
            close: 'Schließen',
            skip: 'Zum Projektportfolio springen',
            title: 'Projekt-, Anforderungs-, Lösungs- und Produktportfolio',
            unknownError: 'Es sind keine weiteren Fehlerinformationen verfügbar.'
        }
    };

    restoreJobs();
    installFetchAdapter();
    installGuidedReviewHandlers();
    exposeJobRegistration();
    document.addEventListener('DOMContentLoaded', initializeEnhancements);
    window.addEventListener('pagehide', () => clearJobs(true));
    document.addEventListener('taxonomy:repository-context-changed', event => {
        if (event.detail?.selectionChanged !== false) clearJobs(false);
    });
    document.addEventListener('taxonomy-api-auth-failure', () => {
        clearJobs(true);
        persistJobs();
    });
    window.addEventListener('pageshow', function (event) {
        if (!event.persisted) return;
        if (!pageActive) restoreJobs();
        pageActive = true;
        pollActiveJobs();
    });

    function clearJobs(deactivate) {
        if (deactivate) pageActive = false;
        closeJobRecovery(false);
        jobPolls.forEach(function (poll) {
            if (poll.timer !== null) window.clearTimeout(poll.timer);
            if (poll.controller) poll.controller.abort();
        });
        jobPolls.clear();
        jobs.clear();
        continuationDecisions.clear();
        renderJobs();
    }

    /**
     * Stable entry point for the server-backed job synchronizer. Job storage,
     * polling and rendering stay private to this module; callers may only hand
     * over a canonical same-origin job resource and its server representation.
     */
    function exposeJobRegistration() {
        window.taxonomyPortfolioRegisterJob = function (jobUrl, job) {
            return registerJob(jobUrl, job);
        };
    }

    function m(key) {
        return (messages[locale] && messages[locale][key]) || messages.en[key] || key;
    }

    function createPortfolioFetchAdapter(nextFetch) {
        return async function portfolioAwareFetch(input, init) {
            const requestUrl = resolveUrl(input);
            const method = String((init && init.method)
                || (input instanceof Request ? input.method : 'GET')).toUpperCase();
            const sanitizedInit = sanitizeRequest(requestUrl, method, init);
            const response = await nextFetch(input, sanitizedInit);

            if (method !== 'POST' || response.status !== 202 || !isAnalysisSubmission(requestUrl)) {
                return response;
            }

            const initialJob = await response.clone().json().catch(function () { return null; });
            const location = response.headers.get('Location');
            if (!initialJob || !initialJob.id || !location) {
                return response;
            }

            if (!registerJob(location, initialJob)) return response;
            queueMicrotask(function () {
                announce(m('analysisStarted'));
                replacePrematureCompletionMessage();
            });

            // Existing page code expects a parsed JSON response and refreshes the
            // portfolio immediately. Return the accepted job without waiting; the
            // browser network contract remains the original HTTP 202.
            const headers = new Headers(response.headers);
            headers.set('Content-Type', 'application/json');
            return new Response(JSON.stringify(initialJob), {
                status: 200,
                statusText: 'Accepted for background processing',
                headers: headers
            });
        };
    }

    function installFetchAdapter() {
        window.TaxonomyApiClient?.installTransportAdapter?.('portfolio-background-jobs', createPortfolioFetchAdapter);
        if (window.fetch.__taxonomyPortfolioBackgroundJobs === true) return;
        const wrapped = createPortfolioFetchAdapter(originalFetch);
        Object.defineProperty(wrapped, '__taxonomyPortfolioBackgroundJobs', {value: true});
        window.fetch = wrapped;
    }

    function sanitizeRequest(url, method, init) {
        if (method === 'PATCH' && url.origin === window.location.origin
                && url.pathname.startsWith(applicationBasePath + '/api/projects/')
                && /^\/api\/projects\/\d+\/analysis-mappings\/elements\/\d+$/.test(url.pathname.slice(applicationBasePath.length))) {
            return init; // This endpoint receives text entered explicitly in the mapping review dialog.
        }
        if (!init || typeof init.body !== 'string'
                || !String(init.headers && (init.headers['Content-Type']
                    || init.headers.get && init.headers.get('Content-Type')) || '')
                    .toLowerCase().includes('application/json')) {
            return init;
        }
        let payload;
        try {
            payload = JSON.parse(init.body);
        } catch (error) {
            return init;
        }
        let changed = false;
        const fakeEvidence = new Set([
            'Reviewed in the project portfolio workspace',
            'Confirmed in the project portfolio workspace',
            'Recorded in the project portfolio workspace'
        ]);
        if (fakeEvidence.has(payload.actionEvidence)) {
            payload.actionEvidence = null;
            changed = true;
        }
        if (fakeEvidence.has(payload.evidence)) {
            payload.evidence = null;
            changed = true;
        }
        if (payload.comment === 'Human review completed') {
            payload.comment = null;
            changed = true;
        }
        if (payload.openEvidence === 'Human review required') {
            payload.openEvidence = null;
            changed = true;
        }
        if (!changed) return init;
        return Object.assign({}, init, { body: JSON.stringify(payload) });
    }

    function initializeEnhancements() {
        locale = resolveLocale();
        translateStaticSurface();
        normalizeProjectNavigation();
        ensureDecisionDialog();
        ensureJobCenter();
        applyCapabilities();
        loadAccountCapabilities();
        renderJobs();
        pollActiveJobs();

        const observer = new MutationObserver(function () {
            translateLegacyFragments(document.body);
            normalizeProjectNavigation();
            applyCapabilities();
            replacePrematureCompletionMessage();
        });
        observer.observe(document.body, { childList: true, subtree: true, characterData: true });
    }

    function resolveLocale() {
        const requested = new URLSearchParams(window.location.search).get('lang');
        const language = requested || document.documentElement.lang || navigator.language || 'en';
        return String(language).toLowerCase().startsWith('de') ? 'de' : 'en';
    }

    function translateStaticSurface() {
        document.title = m('title') + ' — Taxonomy';
        const skip = document.querySelector('.skip-link');
        if (skip) skip.textContent = m('skip');
        const projectList = document.getElementById('projectList');
        if (projectList) projectList.setAttribute('aria-label', m('projectsNavigation'));
        document.querySelectorAll('[aria-label="Language"]').forEach(function (element) {
            element.setAttribute('aria-label', m('language'));
        });
        document.querySelectorAll('.btn-close').forEach(function (button) {
            button.setAttribute('aria-label', m('close'));
        });
        translateLegacyFragments(document.body);
    }

    function translateLegacyFragments(root) {
        if (locale !== 'de' || !root) return;
        const replacements = new Map([
            ['Snapshot diff', 'Snapshot-Vergleich'],
            ['Added elements', 'Hinzugekommene Elemente'],
            ['Removed elements', 'Entfallene Elemente'],
            ['Score changes', 'Score-Änderungen'],
            ['Taxonomy changed:', 'Taxonomie geändert:'],
            ['Prompts changed:', 'Prompts geändert:'],
            ['Provider changed:', 'Provider geändert:'],
            ['Node', 'Knoten'],
            ['Proposed', 'Vorgeschlagen'],
            ['Confirmed', 'Bestätigt'],
            ['Functional', 'Funktional'],
            ['Non-functional', 'Nichtfunktional'],
            ['Organizational', 'Organisatorisch'],
            ['Technical', 'Technisch'],
            ['Legal', 'Rechtlich'],
            ['Process', 'Prozess'],
            ['Security', 'Sicherheit'],
            ['Data', 'Daten'],
            ['Other', 'Sonstige'],
            ['Unspecified', 'Nicht festgelegt'],
            ['On premises', 'On-Premises'],
            ['Private cloud', 'Private Cloud'],
            ['Public cloud', 'Public Cloud']
        ]);
        const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
        const nodes = [];
        while (walker.nextNode()) nodes.push(walker.currentNode);
        nodes.forEach(function (node) {
            const trimmed = node.nodeValue.trim();
            if (replacements.has(trimmed)) {
                node.nodeValue = node.nodeValue.replace(trimmed, replacements.get(trimmed));
            }
        });
    }

    function normalizeProjectNavigation() {
        const projectList = document.getElementById('projectList');
        if (!projectList) return;
        projectList.removeAttribute('role');
        projectList.setAttribute('aria-label', m('projectsNavigation'));
        projectList.querySelectorAll('.project-select').forEach(function (button) {
            button.removeAttribute('role');
            button.removeAttribute('aria-selected');
            if (button.classList.contains('active')) button.setAttribute('aria-current', 'page');
            else button.removeAttribute('aria-current');
        });
    }

    function durableJobOptions(job, extra) {
        const workspaceId = job.workspaceId || '';
        const options = {contextSensitive: false, pinnedWorkspaceId: workspaceId};
        if (job.repositoryId && job.branch) {
            options.scope = {repositoryId: job.repositoryId, workspaceId: workspaceId, branch: job.branch};
        }
        return Object.assign(options, extra);
    }

    async function loadAccountCapabilities() {
        try {
            const account = await window.TaxonomyPortfolioApi.getAccount();
            analysisExecutionAllowed = account?.analysisExecutionAllowed === true;
            if (account?.architectureMutationAllowed === true) mutationAccess = 'allowed';
            else if (account?.architectureMutationAllowed === false) mutationAccess = 'denied';
            else mutationAccess = 'unavailable';
        } catch (error) {
            mutationAccess = 'unavailable';
            analysisExecutionAllowed = false;
        }
        applyCapabilities();
    }

    function applyCapabilities() {
        const page = document.getElementById('portfolioMain');
        if (!page) return;
        const changed = page.dataset.mutationAccess !== mutationAccess;
        page.dataset.mutationAccess = mutationAccess;
        const reason = mutationAccess === 'pending' ? m('permissionPending')
            : mutationAccess === 'unavailable' ? m('permissionUnavailable') : m('permissionDenied');
        const notice = document.getElementById('portfolioMutationAccessMessage');
        if (notice) {
            notice.hidden = mutationAccess === 'allowed';
            if (!notice.hidden && notice.textContent !== reason) notice.textContent = reason;
        }

        document.querySelectorAll('.mapping-review, .add-solution-coverage, .add-product-candidate, .add-product-coverage, .product-candidate-review')
            .forEach(function (control) {
                applyMutationControl(control, reason);
                if (control.matches('form')) {
                    control.querySelectorAll('input, select, button').forEach(field => applyMutationControl(field, reason));
                }
            });
        if (changed) document.dispatchEvent(new CustomEvent('taxonomy:portfolio-mutation-access-changed'));
        if (mutationAccess !== 'denied') return;
        const selectors = [
            '[data-bs-target="#projectModal"]',
            '[data-bs-target="#requirementModal"]',
            '[data-bs-target="#solutionModal"]',
            '[data-bs-target="#productModal"]',
            '#proposeSolutionsBtn', '#detectConflictsBtn',
            '.requirement-confirm', '.save-solution-action', '.confirm-requirement-link',
            '.conflict-review'
        ];
        document.querySelectorAll(selectors.join(',')).forEach(function (control) {
            control.disabled = true;
            control.setAttribute('aria-disabled', 'true');
            control.setAttribute('title', m('permissionDenied'));
        });
    }

    function applyMutationControl(control, reason) {
        if (mutationAccess !== 'allowed') {
            capabilityDisabledControls.add(control);
            control.disabled = true;
            control.setAttribute('aria-disabled', 'true');
            control.setAttribute('title', reason);
        } else if (capabilityDisabledControls.delete(control)) {
            control.removeAttribute('aria-disabled');
            control.removeAttribute('title');
            // The main portfolio recomputes form submits and candidate reviews against its busy/source state.
            if (!control.matches('button[type="submit"], .product-candidate-review')) control.disabled = false;
        }
    }

    function ensureJobCenter() {
        if (document.getElementById('portfolioJobCenter')) return;
        const metrics = document.querySelector('[aria-labelledby="portfolioMetricsHeading"]');
        if (!metrics) return;
        const section = document.createElement('section');
        section.id = 'portfolioJobCenter';
        section.className = 'card shadow-sm mb-3 portfolio-job-center';
        section.setAttribute('aria-labelledby', 'portfolioJobCenterTitle');
        section.innerHTML = '<div class="card-header d-flex flex-wrap justify-content-between align-items-center gap-2">'
            + '<div><h2 id="portfolioJobCenterTitle" class="h5 mb-0"></h2>'
            + '<p id="portfolioJobCenterHelp" class="small text-body-secondary mt-1 mb-0"></p></div>'
            + '<select id="portfolioJobFilter" class="form-select form-select-sm w-auto"></select></div>'
            + '<div id="portfolioJobSummary" class="card-body border-bottom"></div>'
            + '<div id="portfolioJobList" class="list-group list-group-flush"></div>'
            + '<section id="portfolioJobRecovery" class="p-3 border-top" aria-labelledby="portfolioRecoveryHeading" hidden></section>';
        metrics.insertAdjacentElement('afterend', section);
        document.getElementById('portfolioJobCenterTitle').textContent = m('jobsTitle');
        document.getElementById('portfolioJobCenterHelp').textContent = m('jobsHelp');
        const filter = document.getElementById('portfolioJobFilter');
        filter.setAttribute('aria-label', m('filterLabel'));
        const options = [
            ['', m('filterAll')], ['PENDING', statusLabel('PENDING')],
            ['RUNNING', statusLabel('RUNNING')], ['SUCCESS', statusLabel('SUCCESS')],
            ['PARTIAL', statusLabel('PARTIAL')], ['FAILED', statusLabel('FAILED')],
            ['CANCELLED', statusLabel('CANCELLED')]
        ];
        options.forEach(function (option) {
            const element = document.createElement('option');
            element.value = option[0];
            element.textContent = option[1];
            filter.appendChild(element);
        });
        filter.addEventListener('change', renderJobs);
        document.getElementById('portfolioJobList').addEventListener('click', onJobAction);
    }

    function registerJob(url, job) {
        if (!pageActive || !job || !job.id) return false;
        url = window.TaxonomyPortfolioApi.analysisJobUrl(url, job.projectId, job.id);
        if (!url) return false;
        const projectMatch = new URL(url).pathname.slice(applicationBasePath.length)
            .match(/^\/api\/projects\/(\d+)\/analysis-jobs\//);
        const existing = jobs.get(url) || {};
        jobs.set(url, {
            url: url,
            projectId: projectMatch ? Number(projectMatch[1]) : existing.projectId || null,
            createdAt: Date.parse(job.createdAt) || existing.createdAt || Date.now(),
            updatedAt: Date.now(),
            expanded: existing.expanded || false,
            job: job
        });
        trimHistory();
        persistJobs();
        renderJobs();
        if (!terminalStatuses.has(job.status)) schedulePoll(url);
        return true;
    }

    function restoreJobs() {
        try {
            const raw = window.localStorage.getItem(storageKey);
            if (!raw) return;
            window.localStorage.removeItem(storageKey);
            const stored = JSON.parse(raw);
            if (!Array.isArray(stored)) return;
            window.TaxonomyPortfolioApi.legacyAnalysisJobReferences(stored).forEach(function (entry) {
                if (!['PENDING', 'RUNNING'].includes(entry.job.status)) return;
                const url = window.TaxonomyPortfolioApi.analysisJobUrl(entry.url, entry.job.projectId, entry.job.id);
                if (!url) return;
                const projectId = Number(new URL(url).pathname.slice(applicationBasePath.length)
                    .match(/^\/api\/projects\/(\d+)\/analysis-jobs\//)[1]);
                // Never render persisted values, even when the location looks valid.
                jobs.set(url, {url, projectId, job: entry.job, awaitingVerification: true});
            });
        } catch (error) {
            // Server discovery also works with unavailable or malformed browser storage.
        }
    }

    function persistJobs() {
        try {
            const references = window.TaxonomyPortfolioApi.legacyAnalysisJobReferences(Array.from(jobs.values()));
            if (references.length) window.localStorage.setItem(storageKey, JSON.stringify(references));
            else window.localStorage.removeItem(storageKey);
        } catch (error) {
            // Storage availability must not prevent analysis.
        }
    }

    function trimHistory() {
        const ordered = Array.from(jobs.values()).sort(function (left, right) {
            return (Date.parse(right.job.completedAt) || right.updatedAt)
                - (Date.parse(left.job.completedAt) || left.updatedAt);
        });
        const retained = new Set(window.TaxonomyPortfolioApi.retainedAnalysisJobs(ordered, entry => entry.job));
        ordered.forEach(function (entry) { if (!retained.has(entry)) jobs.delete(entry.url); });
    }

    function pollActiveJobs() {
        jobs.forEach(function (entry, url) {
            if (!terminalStatuses.has(entry.job.status)) schedulePoll(url, 50);
        });
    }

    function schedulePoll(url, delay) {
        const entry = jobs.get(url);
        if (!pageActive || !entry || jobPolls.has(url) || terminalStatuses.has(entry.job.status)) return;
        const poll = {timer: null, controller: null};
        jobPolls.set(url, poll);
        poll.timer = window.setTimeout(async function () {
            poll.timer = null;
            const current = jobs.get(url);
            if (!pageActive || jobPolls.get(url) !== poll || !current || terminalStatuses.has(current.job.status)) {
                if (jobPolls.get(url) === poll) jobPolls.delete(url);
                return;
            }
            poll.controller = new AbortController();
            let retryDelay = pollIntervalMs;
            function stillCurrent() {
                return pageActive && jobPolls.get(url) === poll && jobs.get(url) === current && !poll.controller.signal.aborted;
            }
            try {
                const nextJob = await window.TaxonomyPortfolioApi.getAnalysisJob(current.projectId,
                    current.job.id, durableJobOptions(current.job, {signal: poll.controller.signal}));
                if (!stillCurrent()) return;
                if (!nextJob || nextJob.id !== current.job.id
                        || !window.TaxonomyPortfolioApi.analysisJobUrl(url, nextJob.projectId, nextJob.id)) {
                    throw new Error(m('jobResponseInvalid'));
                }
                // A legacy hint cannot introduce account-owned jobs from another
                // login or source. Discover those only in the current server scope.
                if (current.awaitingVerification && nextJob.requestedBy) {
                    jobs.delete(url);
                    retryDelay = null;
                    persistJobs();
                    return;
                }
                delete current.awaitingVerification;
                current.createdAt = Date.parse(nextJob.createdAt) || current.createdAt || Date.now();
                const previousStatus = current.job.status;
                current.job = nextJob;
                delete current.lastPollError;
                current.updatedAt = Date.now();
                persistJobs();
                renderJobs();
                if (terminalStatuses.has(current.job.status)) {
                    retryDelay = null;
                    announceTerminal(current.job);
                    refreshCurrentProject(current.projectId);
                }
                if (previousStatus !== current.job.status) announce(statusLabel(current.job.status));
            } catch (error) {
                // The canonical transport can cancel before our pagehide listener runs.
                if (error?.code === 'ABORTED') {
                    retryDelay = null;
                    return;
                }
                if (!stillCurrent()) return;
                if ([401, 403, 404].includes(error?.status)) {
                    jobs.delete(url);
                    retryDelay = null;
                    persistJobs();
                    renderJobs();
                    return;
                }
                current.lastPollError = String(error && error.message || error);
                current.updatedAt = Date.now();
                persistJobs();
                renderJobs();
                retryDelay = Math.min(10000, pollIntervalMs * 3);
            } finally {
                if (jobPolls.get(url) === poll) {
                    jobPolls.delete(url);
                    if (pageActive && retryDelay !== null) schedulePoll(url, retryDelay);
                }
            }
        }, delay == null ? pollIntervalMs : delay);
    }

    function renderJobs() {
        const list = document.getElementById('portfolioJobList');
        const summary = document.getElementById('portfolioJobSummary');
        if (!list || !summary) return;
        const activeElement = document.activeElement;
        const activeJob = activeElement?.closest('.portfolio-job');
        const focusedUrl = activeJob && list.contains(activeJob) ? activeJob.dataset.jobUrl : null;
        const focusedSelector = ['.job-toggle', '.job-retry', '.job-details .table-responsive']
            .find(function (selector) { return activeElement?.matches(selector); });
        const previous = new Map();
        Array.from(list.children).forEach(function (card) {
            if (!card.classList.contains('portfolio-job')) return;
            const table = card.querySelector('.job-details .table-responsive');
            previous.set(card.dataset.jobUrl, {
                card: card, table: table, left: table?.scrollLeft || 0, top: table?.scrollTop || 0
            });
        });
        const filter = document.getElementById('portfolioJobFilter');
        const selectedStatus = filter ? filter.value : '';
        const allEntries = Array.from(jobs.values()).filter(entry => !entry.awaitingVerification);
        const emptyHistory = allEntries.length === 0;
        document.getElementById('portfolioJobCenter').classList.toggle('portfolio-job-center-empty', emptyHistory);
        document.getElementById('portfolioJobCenterHelp').classList.toggle('d-none', emptyHistory);
        if (filter) filter.classList.toggle('d-none', emptyHistory);
        summary.classList.toggle('d-none', emptyHistory);
        const entries = allEntries
            .filter(function (entry) {
                return !selectedStatus || entry.job.status === selectedStatus;
            })
            .sort(function (left, right) { return right.createdAt - left.createdAt; });

        const totals = countStatuses(allEntries.map(function (entry) { return entry.job; }));
        summary.innerHTML = emptyHistory ? '' : statusPills(totals);
        const visibleUrls = new Set(entries.map(function (entry) { return entry.url; }));
        // Remove obsolete cards first so their unchanged neighbours do not
        // have to move (and lose native focus) merely to close a gap.
        Array.from(list.children).forEach(function (card) {
            if (!visibleUrls.has(card.dataset.jobUrl)) card.remove();
        });
        const rendered = new Map();
        if (entries.length === 0) {
            const empty = document.createElement('div');
            empty.className = 'portfolio-job-empty small text-body-secondary';
            empty.textContent = m(emptyHistory ? 'jobsEmpty' : 'jobsFilteredEmpty');
            list.appendChild(empty);
        } else {
            entries.forEach(function (entry, index) {
                const existing = previous.get(entry.url)?.card;
                let card = renderJob(entry);
                if (existing && existing.isEqualNode(card)) {
                    card = existing;
                } else if (existing) {
                    existing.replaceWith(card);
                }
                if (list.children[index] !== card) list.insertBefore(card, list.children[index] || null);
                rendered.set(entry.url, card);
            });
        }
        // Restore reading positions only after replacement tables have their
        // final dimensions. Unchanged tables keep their native state directly.
        rendered.forEach(function (card, url) {
            const saved = previous.get(url);
            const table = card.querySelector('.job-details .table-responsive');
            if (saved && table && table !== saved.table) {
                table.scrollLeft = saved.left;
                table.scrollTop = saved.top;
            }
        });
        // Polls can replace job cards. Keep the decision outside them, bound to its exact item and revision.
        if (jobRecovery) {
            const session = jobRecovery;
            const entry = jobs.get(session.url);
            const item = entry?.job.items?.find(candidate => candidate.id === session.itemId);
            if (!rendered.has(session.url) || !entry.expanded || !item || entry.job.status === 'CANCELLED'
                    || item.status !== 'PARTIAL' || session.identity !== recoveryIdentity(entry.job, item)) {
                const restoreFocus = session.surface.contains(document.activeElement);
                closeJobRecovery(false);
                if (restoreFocus) (rendered.get(session.url)?.querySelector('.job-toggle') || filter)?.focus();
            }
        }
        if (!focusedUrl) return;
        const focusedCard = rendered.get(focusedUrl);
        if (!focusedCard) {
            // A status change can remove the focused card from the filter.
            // Bring the remaining navigation control into view in that case.
            if (filter && filter.getClientRects().length) filter.focus();
            return;
        }
        let target = focusedSelector ? focusedCard.querySelector(focusedSelector) : null;
        if (!target || target.disabled || !target.getClientRects().length) {
            target = focusedCard.querySelector('.job-toggle');
        }
        if (target && target !== document.activeElement) target.focus({ preventScroll: true });
    }

    function renderJob(entry) {
        const job = entry.job;
        const wrapper = document.createElement('article');
        wrapper.className = 'list-group-item portfolio-job';
        wrapper.dataset.jobUrl = entry.url;
        const headingId = 'job-' + String(job.id).replace(/[^A-Za-z0-9_-]/g, '-');
        wrapper.setAttribute('aria-labelledby', headingId);
        const counts = countItemStatuses(job.items || []);
        const total = Number(job.totalItems || (job.items || []).length || 0);
        const completed = resultItems(job);
        const active = !terminalStatuses.has(job.status);
        const completion = total > 0 ? completed === null ? m('resultCountUnavailable')
            : m('completionCount').replace('{completed}', String(completed)).replace('{total}', String(total))
            : active ? m('preparingJob') : '';
        const progress = !active && total > 0 && completed !== null ? progressPercent(completed, total) : null;
        wrapper.innerHTML = '<div class="d-flex flex-wrap justify-content-between align-items-start gap-2">'
            + '<div><h3 id="' + headingId + '" class="h6 mb-1">'
            + escapeHtml(jobTitle(job)) + ' · '
            + escapeHtml(statusLabel(job.status)) + '</h3>'
            + '<div class="small text-body-secondary">'
            + escapeHtml(m('jobProject')) + ' #' + escapeHtml(String(entry.projectId)) + ' · '
            + escapeHtml(formatDate(job.startedAt || job.createdAt)) + '</div></div>'
            + '<div class="d-flex flex-wrap gap-2">'
            + '<button type="button" class="btn btn-sm btn-outline-secondary job-toggle" '
            + 'aria-expanded="' + String(Boolean(entry.expanded)) + '">'
            + escapeHtml(entry.expanded ? m('hideDetails') : m('openDetails')) + '</button>'
            + (Number(job.failedItems || counts.FAILED || 0) > 0
                ? '<button type="button" class="btn btn-sm btn-outline-primary job-retry"'
                    + (pendingRetries.has(entry.url) ? ' disabled' : '') + '>'
                    + escapeHtml(m('retryFailed')) + '</button>' : '')
            + '</div></div>'
            + '<div class="mt-2">' + statusPills(counts) + '</div>'
            + (active || progress !== null ? '<div class="progress mt-2" role="progressbar" aria-labelledby="' + headingId + '" '
                + (active ? 'aria-valuetext="' + escapeHtml(completion + ' · ' + statusLabel(job.status)) + '"'
                    : 'aria-valuemin="0" aria-valuemax="100" aria-valuenow="' + progress + '"')
                + '><div class="progress-bar' + (active ? ' progress-bar-striped progress-bar-animated' : '')
                + '" style="width:' + (active ? 100 : progress) + '%">' + (active ? '' : progress + '%') + '</div></div>' : '')
            + (completion ? '<div class="small text-body-secondary mt-1">' + escapeHtml(completion) + '</div>' : '')
            + (entry.lastPollError ? '<div class="small text-warning mt-2">'
                + escapeHtml(entry.lastPollError) + '</div>' : '')
            + '<div class="job-details mt-3 ' + (entry.expanded ? '' : 'd-none') + '"></div>';
        if (entry.expanded) renderJobDetails(wrapper.querySelector('.job-details'), job, entry.projectId);
        return wrapper;
    }

    function jobTitle(job) {
        const items = job.items || [], total = Number(job.totalItems || items.length || 0);
        if (total === 1 && items.length === 1) {
            const item = items[0], version = item.requirementVersionNumber;
            return (item.requirementKey || m('requirement'))
                + (Number.isSafeInteger(version) && version > 0 ? ' · ' + m('version') + ' ' + version : '');
        }
        return total > 0 ? total + ' ' + m('requirements') : m('jobsTitle');
    }

    function renderJobDetails(target, job, projectId) {
        const diagnostic = document.createElement('p');
        diagnostic.className = 'small text-body-secondary text-break mb-2';
        diagnostic.textContent = m('jobId') + ': ' + job.id + ' · ' + m('jobProject') + ' #' + projectId
            + ' · ' + m('provider') + ': ' + (job.provider || '—');
        target.appendChild(diagnostic);
        const items = (job.items || []).slice(0, maximumRenderedItems);
        if (items.length === 0) {
            const empty = document.createElement('p');
            empty.textContent = '—';
            target.appendChild(empty);
            return;
        }
        const table = document.createElement('div');
        table.className = 'table-responsive';
        table.innerHTML = '<table class="table table-sm align-middle mb-0"><caption class="visually-hidden">'
            + escapeHtml(m('jobsTitle')) + '</caption><thead><tr><th scope="col">'
            + escapeHtml(m('requirement')) + '</th><th scope="col">'
            + escapeHtml(m('status')) + '</th><th scope="col">'
            + escapeHtml(m('attempts')) + '</th><th scope="col">'
            + escapeHtml(m('result')) + '</th></tr></thead><tbody></tbody></table>';
        const body = table.querySelector('tbody');
        items.forEach(function (item) {
            const row = document.createElement('tr');
            row.innerHTML = '<td><code>' + escapeHtml(item.requirementKey || String(item.requirementId))
                + '</code></td><td>' + escapeHtml(statusLabel(item.status)) + '</td><td>'
                + escapeHtml(String(item.attempt == null ? '—' : item.attempt)) + '</td><td>'
                + (item.snapshotId ? '<code>' + escapeHtml(String(item.snapshotId).slice(0, 12)) + '</code>'
                    : escapeHtml(item.errorMessage || '—')) + '</td>';
            body.appendChild(row);
            if (item.status === 'PARTIAL' && item.snapshotId && job.status !== 'CANCELLED') {
                renderItemContinuation(row.lastElementChild, job, item);
            }
        });
        target.appendChild(table);
        if ((job.items || []).length > maximumRenderedItems) {
            const note = document.createElement('p');
            note.className = 'small text-body-secondary mt-2 mb-0';
            note.textContent = m('moreItems');
            target.appendChild(note);
        }
    }

    async function onJobAction(event) {
        const article = event.target.closest('.portfolio-job');
        if (!article) return;
        const entry = jobs.get(article.dataset.jobUrl);
        if (!entry) return;
        if (event.target.closest('.job-toggle')) {
            entry.expanded = !entry.expanded;
            persistJobs();
            renderJobs();
            return;
        }
        const continuation = event.target.closest('.job-continue');
        if (continuation) {
            if (continuation.disabled) return;
            const decision = continuationDecisions.get(continuation.dataset.decisionKey)?.decision;
            const itemId = Number(continuation.dataset.itemId);
            if (decision?.reason?.startsWith('MEMORY_PRESSURE:')) {
                const item = entry.job.items.find(candidate => candidate.id === itemId && candidate.snapshotId === decision.snapshotId);
                if (item) await reviewSavedQuestions(continuation, entry, item);
                return;
            }
            if (!decision?.available) return;
            continuation.disabled = true;
            function registerContinuationUpdate(updated) {
                if (updated?.id !== entry.job.id || updated?.projectId !== entry.job.projectId
                        || (!terminalStatuses.has(updated.status) && !['PENDING', 'RUNNING'].includes(updated.status))
                        || !Array.isArray(updated.items) || !updated.items.some(item => item?.id === itemId)
                        || !registerJob(entry.url, updated)) {
                    throw new Error(m('continuationResponseInvalid'));
                }
            }
            try {
                const updated = await window.TaxonomyPortfolioApi.continueAnalysis(entry.job.projectId,
                    entry.job.id, itemId, decision, durableJobOptions(entry.job));
                registerContinuationUpdate(updated);
            } catch (error) {
                showError(error);
                continuationDecisions.delete(continuation.dataset.decisionKey);
                // Observe a potentially accepted request after connection loss; never resubmit it.
                try {
                    const current = await window.TaxonomyPortfolioApi.getAnalysisJob(entry.job.projectId, entry.job.id, durableJobOptions(entry.job));
                    registerContinuationUpdate(current);
                } catch (statusError) { showError(statusError); }
            }
            return;
        }
        const retry = event.target.closest('.job-retry');
        if (!retry || pendingRetries.has(entry.url)) return;
        pendingRetries.add(entry.url);
        retry.disabled = true;
        try {
            const response = await window.TaxonomyPortfolioApi.retryAnalysisJob(entry.projectId,
                entry.job.id, durableJobOptions(entry.job));
            const job = await response.json();
            const location = response.headers.get('Location') || entry.url;
            registerJob(location, job);
        } catch (error) {
            showError(error);
        } finally {
            pendingRetries.delete(entry.url);
            renderJobs();
        }
    }

    function recoveryIdentity(job, item) {
        return JSON.stringify([job.projectId, job.id, job.workspaceId, job.repositoryId, job.branch, item.id,
            item.requirementId, item.requirementVersionId, item.attempt, item.snapshotId]);
    }

    function closeJobRecovery(restoreFocus) {
        const session = jobRecovery;
        if (!session) return;
        jobRecovery = null;
        session.view.dispose();
        session.surface.hidden = true;
        session.surface.replaceChildren();
        const trigger = Array.from(document.querySelectorAll('.job-continue'))
            .find(button => button.dataset.decisionKey === session.decisionKey);
        trigger?.setAttribute('aria-expanded', 'false');
        if (restoreFocus) trigger?.focus();
    }

    async function reviewSavedQuestions(button, entry, item) {
        const identity = recoveryIdentity(entry.job, item);
        if (jobRecovery?.identity === identity) {
            closeJobRecovery(true);
            return;
        }
        closeJobRecovery(false);
        const surface = document.getElementById('portfolioJobRecovery');
        const heading = document.createElement('h3');
        heading.id = 'portfolioRecoveryHeading';
        heading.className = 'h6';
        heading.tabIndex = -1;
        heading.textContent = m('reviewJournal') + ' · ' + (item.requirementKey || m('requirement'))
            + (item.requirementVersionNumber ? ' · ' + m('version') + ' ' + item.requirementVersionNumber : '');
        const close = document.createElement('button');
        close.type = 'button';
        close.className = 'btn btn-sm btn-outline-secondary';
        close.textContent = m('closeJournal');
        close.addEventListener('click', () => closeJobRecovery(true));
        surface.append(heading, close);
        surface.hidden = false;
        button.setAttribute('aria-expanded', 'true');
        heading.focus();
        const job = entry.job;
        const options = durableJobOptions(job);
        const session = {url: entry.url, itemId: item.id, identity, decisionKey: button.dataset.decisionKey, surface};
        async function observe() {
            const updated = await window.TaxonomyPortfolioApi.getAnalysisJob(job.projectId, job.id, options);
            if (jobRecovery === session && updated.id === job.id && updated.projectId === job.projectId) registerJob(entry.url, updated);
        }
        session.view = window.TaxonomyPortfolioRecovery.attach({
            element: surface, api: window.TaxonomyPortfolioApi, projectId: job.projectId, requirementId: item.requirementId,
            locale, itemLabel: item.requirementKey, requestOptions: options, allowed: () => jobRecovery === session && pageActive
                    && mutationAccess === 'allowed' && analysisExecutionAllowed,
            onRecovered: observe, onObserved: observe
        });
        jobRecovery = session;
        session.view.update({operationId: job.id, status: job.status, jobs: [{...job, items: [item]}]});
        await session.view.refresh();
        if (jobRecovery === session && document.activeElement === heading) {
            (surface.querySelector('input[type="checkbox"], [data-recovery-action]:enabled') || heading).focus();
        }
    }

    function renderItemContinuation(target, job, item) {
        const key = job.id + '/' + item.id + '/' + item.snapshotId + '/' + item.attempt;
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-sm btn-outline-primary job-continue d-block mt-1';
        button.textContent = m('continueAnalysis');
        button.disabled = true;
        button.dataset.itemId = item.id;
        button.dataset.decisionKey = key;
        button.dataset.sessionControl = 'continue-project-analysis';
        button.dataset.sessionTestOutcome = 'operation';
        target.appendChild(button);
        const reason = document.createElement('span');
        reason.className = 'small text-body-secondary d-block';
        target.appendChild(reason);
        let saved = continuationDecisions.get(key);
        if (!saved) {
            saved = {};
            saved.promise = window.TaxonomyPortfolioApi.getAnalysisContinuation(job.projectId, job.id, item.id, durableJobOptions(job))
                .then(function (decision) { saved.decision = decision; return decision; })
                .catch(function (error) {
                    // Keep this failure visible, but let a later render retry the read.
                    continuationDecisions.delete(key);
                    saved.decision = { available: false, reason: error.message || m('continuationUnavailable') };
                    return saved.decision;
                });
            continuationDecisions.set(key, saved);
        }
        function show(decision) {
            const memory = decision?.reason?.startsWith('MEMORY_PRESSURE:');
            button.disabled = decision?.available !== true && !memory;
            button.textContent = memory ? m('reviewJournal') : m('continueAnalysis');
            if (memory) {
                button.setAttribute('aria-controls', 'portfolioJobRecovery');
                button.setAttribute('aria-expanded', String(jobRecovery?.identity === recoveryIdentity(job, item)));
            }
            button.title = decision?.available ? m('continueHint') : decision?.reason || m('continuationUnavailable');
            reason.textContent = decision?.available ? '' : button.title;
        }
        if (saved.decision) show(saved.decision);
        else saved.promise.then(show);
    }

    function countStatuses(jobList) {
        const counts = { PENDING: 0, RUNNING: 0, SUCCESS: 0, PARTIAL: 0, FAILED: 0, CANCELLED: 0 };
        jobList.forEach(function (job) {
            const status = String(job.status || '').toUpperCase();
            if (Object.prototype.hasOwnProperty.call(counts, status)) counts[status] += 1;
        });
        return counts;
    }

    function countItemStatuses(items) {
        const counts = { PENDING: 0, RUNNING: 0, SUCCESS: 0, PARTIAL: 0, FAILED: 0, CANCELLED: 0 };
        items.forEach(function (item) {
            const status = String(item.status || '').toUpperCase();
            if (Object.prototype.hasOwnProperty.call(counts, status)) counts[status] += 1;
        });
        return counts;
    }

    function statusPills(counts) {
        return ['PENDING', 'RUNNING', 'SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']
            .filter(function (status) { return Number(counts[status] || 0) > 0; })
            .map(function (status) {
                return '<span class="badge rounded-pill me-1 ' + statusClass(status) + '">'
                    + escapeHtml(statusLabel(status)) + ': ' + Number(counts[status]) + '</span>';
            }).join('') || '<span class="text-body-secondary">—</span>';
    }

    function progressPercent(results, total) {
        return results === total ? 100 : Math.min(99, Math.round(results * 100 / total));
    }

    function resultItems(job) {
        const total = Number(job.totalItems || (job.items || []).length || 0);
        // Summary counters are updated at batch reconciliation, not at every
        // item commit or retry. The ordinary job projection supplies all items.
        if (!Array.isArray(job.items) || job.items.length !== total) return null;
        return job.items.filter(function (item) {
            return ['SUCCESS', 'PARTIAL'].includes(item.status)
                && typeof item.snapshotId === 'string' && item.snapshotId.trim().length > 0;
        }).length;
    }

    function statusClass(status) {
        switch (status) {
            case 'SUCCESS': return 'text-bg-success';
            case 'PARTIAL': case 'PENDING': return 'text-bg-warning';
            case 'FAILED': case 'CANCELLED': return 'text-bg-danger';
            case 'RUNNING': return 'text-bg-info';
            default: return 'text-bg-secondary';
        }
    }

    function statusLabel(status) {
        switch (String(status || '').toUpperCase()) {
            case 'PENDING': return m('queued');
            case 'RUNNING': return m('running');
            case 'SUCCESS': return m('successful');
            case 'PARTIAL': return m('partial');
            case 'FAILED': return m('failed');
            case 'CANCELLED': return m('cancelled');
            default: return String(status || '—');
        }
    }

    function announceTerminal(job) {
        if (job.status === 'SUCCESS') announce(m('jobCompleted'));
        else if (job.status === 'PARTIAL') announce(m('jobPartial'));
        else if (job.status === 'FAILED') announce(m('jobFailed'));
    }

    function announce(message) {
        const status = document.getElementById('portfolioStatus');
        if (status) status.textContent = message;
        const info = document.getElementById('portfolioInfo');
        if (info) {
            info.textContent = message;
            info.classList.remove('d-none');
        }
    }

    function replacePrematureCompletionMessage() {
        const info = document.getElementById('portfolioInfo');
        if (!info) return;
        const active = Array.from(jobs.values()).some(function (entry) {
            return !entry.awaitingVerification && !terminalStatuses.has(entry.job.status);
        });
        if (active && /(?:finished|abgeschlossen).*0/i.test(info.textContent || '')) {
            info.textContent = m('analysisStarted');
        }
    }

    function refreshCurrentProject(projectId) {
        // Persisted preferences can precede source hydration or belong to another tab.
        // Only the project's actual page selection may receive a background refresh.
        const selectedProject = Number(document.getElementById('projectWorkspace')?.dataset.projectId) || null;
        if (!selectedProject || (projectId && projectId !== selectedProject)) return;
        const refresh = document.getElementById('refreshPortfolioBtn');
        if (refresh && !refresh.disabled) refresh.click();
    }

    function installGuidedReviewHandlers() {
        document.addEventListener('click', function (event) {
            const mapping = event.target.closest('.mapping-review');
            const requirementLink = event.target.closest('.confirm-requirement-link');
            const conflict = event.target.closest('.conflict-review');
            const control = mapping || requirementLink || conflict;
            if (!control) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            if (control.disabled || (mapping ? mutationAccess !== 'allowed' : mutationAccess === 'denied')) return;
            if (mapping) reviewMapping(mapping).catch(showError);
            else if (requirementLink) confirmRequirementLink(requirementLink);
            else reviewConflict(conflict);
        }, true);
    }

    async function reviewMapping(button) {
        const mappingId = Number(button.dataset.mappingId);
        const {snapshotId, status} = button.dataset;
        const projectId = Number(button.dataset.projectId);
        const isSelected = () => button.isConnected && projectId === currentProjectId()
            && document.querySelector('.snapshot-select.active')?.dataset.snapshotId === snapshotId;
        if (mappingReviewPending || !['CONFIRMED', 'REJECTED'].includes(status)
                || !snapshotId || !Number.isSafeInteger(mappingId) || mappingId <= 0 || !isSelected()
                || !document.getElementById('portfolioBusy').classList.contains('d-none')) return;

        mappingReviewPending = true;
        try {
            const decision = await requestDecision({
                title: m('evidenceTitle'), evidenceRequired: status === 'CONFIRMED'
            });
            if (!decision || !isSelected() || mutationAccess !== 'allowed') return;
            await guardedRequest(button,
                body => window.TaxonomyPortfolioApi.updateElementMapping(projectId, mappingId, body), {
                    reviewStatus: status,
                    actionEvidence: decision.evidence || null,
                    comment: decision.comment || null
                }, snapshotId);
        } finally {
            mappingReviewPending = false;
        }
    }

    async function confirmRequirementLink(button) {
        const decision = await requestDecision({
            title: m('evidenceTitle'), evidenceRequired: true
        });
        if (!decision) return;
        await guardedRequest(button,
            body => window.TaxonomyPortfolioApi.linkSolutionRequirement(currentProjectId(), Number(button.dataset.projectSolutionId), body), {
                requirementId: Number(button.dataset.requirementId),
                snapshotId: button.dataset.snapshotId || null,
                coveragePercent: Number(button.dataset.coverage),
                role: 'USES',
                reviewStatus: 'CONFIRMED',
                evidence: decision.evidence
            });
    }

    async function reviewConflict(button) {
        const status = button.dataset.status;
        const decision = await requestDecision({
            title: status === 'RESOLVED' ? m('resolutionTitle') : m('evidenceTitle'),
            evidenceLabel: status === 'RESOLVED' ? m('resolutionNote') : m('evidence'),
            evidenceRequired: status === 'RESOLVED'
        });
        if (!decision) return;
        await guardedRequest(button,
            body => window.TaxonomyPortfolioApi.updateConflict(currentProjectId(), button.dataset.conflictId, body), {
                status: status,
                resolutionNote: decision.evidence || decision.comment || null
            });
    }

    async function guardedRequest(button, execute, body, snapshotId) {
        const isCurrent = window.TaxonomyApiClient.captureContext();
        const projectId = currentProjectId();
        button.disabled = true;
        try {
            await execute(body);
            if (!isCurrent() || currentProjectId() !== projectId) return;
            announce(locale === 'de' ? 'Entscheidung wurde gespeichert.' : 'Decision saved.');
            if (snapshotId) {
                const selected = document.querySelector('.snapshot-select.active');
                if (selected?.dataset.snapshotId === snapshotId) selected.click();
                return;
            }
            refreshCurrentProject(projectId);
            window.setTimeout(function () {
                if (!isCurrent() || currentProjectId() !== projectId) return;
                const selected = document.querySelector('.snapshot-select.active');
                if (selected) selected.click();
            }, 800);
        } catch (error) {
            if (isCurrent() && currentProjectId() === projectId && error.code !== 'ABORTED') showError(error);
        } finally {
            button.disabled = button.getAttribute('aria-disabled') === 'true';
        }
    }

    async function requestDecision(options) {
        if (dialogResolve) return null;
        const isCurrent = window.TaxonomyApiClient.captureContext();
        const projectId = currentProjectId();
        const decision = await showDecisionDialog(options);
        return isCurrent() && projectId === currentProjectId() ? decision : null;
    }

    function ensureDecisionDialog() {
        if (document.getElementById('portfolioDecisionDialog')) return;
        const dialog = document.createElement('div');
        dialog.className = 'modal fade';
        dialog.id = 'portfolioDecisionDialog';
        dialog.tabIndex = -1;
        dialog.setAttribute('aria-labelledby', 'portfolioDecisionDialogTitle');
        dialog.setAttribute('aria-hidden', 'true');
        dialog.innerHTML = '<div class="modal-dialog"><form class="modal-content" id="portfolioDecisionForm">'
            + '<div class="modal-header"><h2 class="modal-title fs-5" id="portfolioDecisionDialogTitle"></h2>'
            + '<button type="button" class="btn-close" data-bs-dismiss="modal"></button></div>'
            + '<div class="modal-body"><div class="mb-3"><label class="form-label" '
            + 'for="portfolioDecisionEvidence" id="portfolioDecisionEvidenceLabel"></label>'
            + '<textarea id="portfolioDecisionEvidence" class="form-control" rows="4" maxlength="2000"></textarea>'
            + '<div class="form-text" id="portfolioDecisionHelp"></div>'
            + '<div class="invalid-feedback" id="portfolioDecisionEvidenceError"></div></div>'
            + '<div><label class="form-label" for="portfolioDecisionComment"></label>'
            + '<textarea id="portfolioDecisionComment" class="form-control" rows="2" maxlength="2000"></textarea></div>'
            + '</div><div class="modal-footer"><button type="button" class="btn btn-outline-secondary" '
            + 'data-bs-dismiss="modal" id="portfolioDecisionCancel"></button>'
            + '<button type="submit" class="btn btn-primary" id="portfolioDecisionSave"></button></div>'
            + '</form></div>';
        document.body.appendChild(dialog);
        dialog.querySelector('.btn-close').setAttribute('aria-label', m('close'));
        dialog.querySelector('label[for="portfolioDecisionComment"]').textContent = m('comment');
        dialog.querySelector('#portfolioDecisionCancel').textContent = m('cancel');
        dialog.querySelector('#portfolioDecisionSave').textContent = m('save');
        dialog.querySelector('#portfolioDecisionHelp').textContent = m('evidenceHelp');
        dialog.querySelector('#portfolioDecisionForm').addEventListener('submit', function (event) {
            event.preventDefault();
            const evidence = dialog.querySelector('#portfolioDecisionEvidence');
            const required = dialog.dataset.evidenceRequired === 'true';
            if (required && !evidence.value.trim()) {
                evidence.classList.add('is-invalid');
                dialog.querySelector('#portfolioDecisionEvidenceError').textContent = m('evidenceRequired');
                evidence.focus();
                return;
            }
            evidence.classList.remove('is-invalid');
            const result = {
                evidence: evidence.value.trim(),
                comment: dialog.querySelector('#portfolioDecisionComment').value.trim()
            };
            const resolver = dialogResolve;
            dialogResolve = null;
            window.bootstrap.Modal.getOrCreateInstance(dialog).hide();
            if (resolver) resolver(result);
        });
        dialog.addEventListener('hidden.bs.modal', function () {
            if (dialogResolve) {
                const resolver = dialogResolve;
                dialogResolve = null;
                resolver(null);
            }
        });
    }

    function showDecisionDialog(options) {
        ensureDecisionDialog();
        const dialog = document.getElementById('portfolioDecisionDialog');
        dialog.dataset.evidenceRequired = String(Boolean(options.evidenceRequired));
        dialog.querySelector('#portfolioDecisionDialogTitle').textContent = options.title || m('evidenceTitle');
        dialog.querySelector('#portfolioDecisionEvidenceLabel').textContent = options.evidenceLabel || m('evidence');
        dialog.querySelector('#portfolioDecisionEvidence').value = '';
        dialog.querySelector('#portfolioDecisionComment').value = '';
        dialog.querySelector('#portfolioDecisionEvidence').classList.remove('is-invalid');
        return new Promise(function (resolve) {
            dialogResolve = resolve;
            const modal = window.bootstrap.Modal.getOrCreateInstance(dialog);
            modal.show();
            dialog.addEventListener('shown.bs.modal', function focusEvidence() {
                dialog.removeEventListener('shown.bs.modal', focusEvidence);
                dialog.querySelector('#portfolioDecisionEvidence').focus();
            });
        });
    }

    function showError(error) {
        const target = document.getElementById('portfolioError');
        const message = error && error.message ? error.message : m('unknownError');
        if (target) {
            target.textContent = message;
            target.classList.remove('d-none');
            target.tabIndex = -1;
            target.focus();
        }
        const alert = document.getElementById('portfolioAlert');
        if (alert) alert.textContent = message;
    }

    function currentProjectId() {
        return Number(document.getElementById('projectWorkspace')?.dataset.projectId) || null;
    }

    function isAnalysisSubmission(url) {
        if (applicationBasePath && !url.pathname.startsWith(applicationBasePath + '/')) return false;
        return url.origin === window.location.origin
            && /^\/api\/projects\/\d+\/(?:analyses|requirements\/\d+\/analyses|analysis-jobs\/[^/]+\/retry-failed)$/
                .test(url.pathname.slice(applicationBasePath.length));
    }

    function resolveUrl(input) {
        const value = input instanceof Request ? input.url : String(input);
        const resolved = window.TaxonomyI18n?.resolveUrl?.(value) || value;
        return new URL(resolved, window.location.href);
    }

    function formatDate(value) {
        if (!value) return '—';
        const date = new Date(value);
        return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString(locale);
    }

    function escapeHtml(value) {
        return String(value == null ? '' : value)
            .replaceAll('&', '&amp;')
            .replaceAll('<', '&lt;')
            .replaceAll('>', '&gt;')
            .replaceAll('"', '&quot;')
            .replaceAll("'", '&#39;');
    }
})();

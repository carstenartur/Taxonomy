/*
 * Server-backed portfolio analysis job synchronization.
 *
 * Refresh the selected project's queue after navigation and analysis actions.
 * Recover the signed-in user's other projects once from the same authorized
 * server scope, without changing the current selection or starting any work.
 */
(function () {
    'use strict';

    const retryDelaysMs = [250, 1500, 4000];
    const timers = new Set();
    const requests = new Set();
    let pageActive = true;
    let generation = 0;
    let visibleProjects = new Set();
    let recovered = false;
    let recovery = null;

    document.addEventListener('click', function (event) {
        if (!event.target.closest('#analyzeAllBtn, .requirement-analyze')) return;
        scheduleSynchronization();
    });
    document.addEventListener('taxonomy:portfolio-project-selected', function (event) {
        visibleProjects = new Set(event.detail?.projectIds || []);
        scheduleSynchronization();
    });
    document.addEventListener('taxonomy:repository-context-changed', function (event) {
        if (event.detail?.selectionChanged !== false) resetDiscovery();
    });
    document.addEventListener('taxonomy-api-auth-failure', function () {
        pageActive = false;
        resetDiscovery();
    });
    document.addEventListener('taxonomy:portfolio-project-selecting', cancelSynchronization);
    window.addEventListener('pagehide', function () {
        pageActive = false;
        recovered = false;
        cancelSynchronization();
    });
    window.addEventListener('pageshow', function (event) {
        if (!event.persisted || pageActive) return;
        pageActive = true;
        scheduleSynchronization();
    });

    function resetDiscovery() {
        visibleProjects.clear();
        recovered = false;
        cancelSynchronization();
    }

    function cancelSynchronization() {
        generation += 1;
        recovery = null;
        timers.forEach(function (timer) { window.clearTimeout(timer); });
        timers.clear();
        requests.forEach(function (controller) { controller.abort(); });
        requests.clear();
    }

    function selectedProjectId() {
        // The current page owns its selection. A second tab may have changed the preference.
        const workspace = document.getElementById('projectWorkspace');
        if (workspace) return Number(workspace.dataset.projectId) || null;
        return Number(window.localStorage.getItem('taxonomy.portfolio.projectId')) || null;
    }

    function stillCurrent(projectId, scheduledGeneration) {
        return pageActive && generation === scheduledGeneration && selectedProjectId() === projectId;
    }

    function scheduleSynchronization() {
        if (!pageActive) return;
        cancelSynchronization();
        const projectId = selectedProjectId();
        if (!projectId) return;
        const scheduledGeneration = generation;
        retryDelaysMs.forEach(function (delay) {
            const timer = window.setTimeout(function () {
                timers.delete(timer);
                const selected = synchronizeCurrentProjectJobs(projectId, scheduledGeneration, false);
                if (visibleProjects.size <= 1 || recovered || recovery) return selected;
                const current = synchronizeCurrentProjectJobs(projectId, scheduledGeneration, true);
                recovery = current;
                return Promise.all([selected, current]).finally(function () {
                    if (recovery === current) recovery = null;
                });
            }, delay);
            timers.add(timer);
        });
    }

    async function synchronizeCurrentProjectJobs(projectId, scheduledGeneration, otherProjects) {
        if (!stillCurrent(projectId, scheduledGeneration)) return;
        if (typeof window.taxonomyPortfolioRegisterJob !== 'function') return;
        const api = window.TaxonomyPortfolioApi;
        if (!api || typeof api.listAnalysisJobs !== 'function') return;

        const controller = new AbortController();
        requests.add(controller);
        try {
            const options = {signal: controller.signal};
            const jobs = await (otherProjects ? api.listRecentAnalysisJobs(options)
                : api.listAnalysisJobs(projectId, options));
            if (!stillCurrent(projectId, scheduledGeneration) || !Array.isArray(jobs)) return;
            if (otherProjects) recovered = true;
            api.retainedAnalysisJobs(jobs, job => job).forEach(function (job) {
                if (!stillCurrent(projectId, scheduledGeneration) || !job || !job.id) return;
                const source = otherProjects ? job.projectId : projectId;
                if (otherProjects && (source === projectId || !visibleProjects.has(source))) return;
                const location = '/api/projects/' + encodeURIComponent(source)
                    + '/analysis-jobs/' + encodeURIComponent(job.id);
                window.taxonomyPortfolioRegisterJob(location, job);
            });
        } catch (error) {
            // The existing job centre exposes poll failures. Initial discovery
            // is best-effort and will be retried by the bounded schedule above.
        } finally {
            requests.delete(controller);
        }
    }
}());

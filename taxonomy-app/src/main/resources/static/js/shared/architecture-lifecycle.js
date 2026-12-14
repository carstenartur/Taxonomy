/* One visible architecture stand. Reads and dialog intents are fenced to that stand. */
(function () {
    'use strict';
    function publishContext(value) { window.TaxonomyAppChrome?.updateContext(value, 'working'); }
    var api = window.TaxonomyArchitectureLifecycleApi;
    var root, summary, status, rows, historyList, historySearch, disclosure, currentButton, reconcileButton;
    var datasetButton, datasetRead, installedDatasets = [];
    var listeners = new Set();
    var pendingRequirements = new Map();
    var requirementPublications = new WeakMap();
    var publishedStand = null;
    var subjectKey = null;
    var overviewRead, interruptedOverviewSequence;
    var state = {suspended:false, overview:null, sequence:0, generation:0, selection:selectionFromUrl(), context:null, observed:null, history:null};
    function t(key) { return window.TaxonomyI18n.t.apply(null, arguments); }
    function preserveWorkspacePin(context, selected) {
        if (context?.workspaceId === undefined && selected?.workspaceId === '__shared__'
                && context?.workspaceScopeKey === '__shared__'
                && (selected.repositoryId == null || context.repositoryId === selected.repositoryId)
                && (selected.branch == null || context.branch === selected.branch)) {
            // Keep transport identity out of the legacy command DTO serialized from this context.
            Object.defineProperty(context, 'workspaceId', {value:selected.workspaceId});
        }
        return context;
    }
    function clone(value) {
        if (value == null) return value;
        var copy = preserveWorkspacePin(JSON.parse(JSON.stringify(value)), value);
        if (copy.context) preserveWorkspacePin(copy.context, value.context);
        return copy;
    }
    function workspaceId(context) {
        return context.workspaceId ?? (context.workspaceScopeKey === '__shared__' ? '' : context.workspaceScopeKey);
    }
    function scope() { return window.TaxonomyArchitectureWorkflow?.getScope() || {}; }
    function scopeKey(value) {
        value = value || {};
        return JSON.stringify([value.repositoryId || '', workspaceId(value) ?? null, value.branch || '']);
    }
    function contextKey(value) {
        value = value || {};
        return JSON.stringify([scopeKey(value), value.commit || null, value.revision, value.actor, value.writeMode]);
    }
    function selectionOf(value) {
        if (value == null) return {commit:null, revision:null};
        if (typeof value === 'object') return {commit:value.commit || null, revision:value.revision == null ? null : String(value.revision)};
        return /^[a-f0-9]{40}$/i.test(String(value)) ? {commit:String(value), revision:null} : {commit:null, revision:String(value)};
    }
    function selectionFromUrl() {
        var params = new URLSearchParams(location.search);
        return selectionOf({commit:params.get('commit'), revision:params.get('revision')});
    }
    function isEditor() { return Boolean(document.getElementById('architectureEditor')); }
    function awaitsPortfolioSource() {
        return Boolean(document.getElementById('portfolioMain') && workspaceId(scope()) === undefined);
    }
    function signalStandChange() { listeners.forEach(function (listener) { listener(); }); }
    function invalidateStand() { state.generation++; signalStandChange(); }
    function historicalSelection() {
        return Boolean(state.selection.commit || state.observed?.projectionState === 'HISTORICAL'
            || state.overview?.projectionState === 'HISTORICAL'
            || (state.selection.revision !== null && !state.overview));
    }
    function clearHistory() {
        state.history = null;
        if (historyList) { historyList.replaceChildren(); historyList.hidden = true; }
    }
    function resetOverview() {
        state.overview = null;
        if (rows) rows.replaceChildren();
        if (summary) summary.textContent = t('lifecycle.title');
        if (reconcileButton) reconcileButton.hidden = true;
        if (datasetButton) datasetButton.disabled = true;
        publishContext({architecture:{modelStand:null}, editable:false, publicationState:null, realizationStatus:null});
    }
    function beginSelection(context, selection) {
        state.suspended=false;
        var next = selectionOf(selection);
        var changed = scopeKey(context) !== scopeKey(state.context) || JSON.stringify(next) !== JSON.stringify(state.selection);
        ++state.sequence;
        state.context = clone(context || scope()); state.selection = next; state.observed = null;
        resetOverview(); if (changed) clearHistory(); invalidateStand();
        publishContext({architecture:{repositoryId:state.context.repositoryId,workspaceId:workspaceId(state.context),workspaceScopeKey:state.context.workspaceScopeKey || state.context.workspaceId,branch:state.context.branch,modelStand:null,commit:null,revision:null}});
        if (root) root.hidden = true;
    }
    function failedSelection(error) {
        if(state.suspended)return;
        ++state.sequence; state.observed = null; resetOverview(); clearHistory(); invalidateStand();
        publishContext({editable:false, publicationState:'UNAVAILABLE', architecture:{modelStand:null}});
        if (root) { root.hidden = false; status.textContent = errorText(error); currentButton.hidden = false; }
    }
    function refresh() {
        overviewRead = readOverview.apply(null, arguments);
        return overviewRead;
    }
    async function readOverview(context, selection, acceptsOverview) {
        if(state.suspended)return null;
        var requested = clone(context || state.context || scope());
        var selected = arguments.length > 1 ? selectionOf(selection) : state.selection;
        var changed = scopeKey(requested) !== scopeKey(state.context) || JSON.stringify(selected) !== JSON.stringify(state.selection);
        var ticket = ++state.sequence;
        state.context = requested; state.selection = selected;
        if (changed) { state.observed = null; resetOverview(); clearHistory(); invalidateStand(); }
        try {
            var value = await api.overview(requested, selected.commit, selected.revision);
            if (ticket !== state.sequence || state.suspended) return null;
            preserveWorkspacePin(value.context, requested);
            if (acceptsOverview && !acceptsOverview(value)) return null;
            if (state.observed) value.mayEdit = Boolean(value.mayEdit && state.observed.mayEdit);
            if (state.overview && (contextKey(value.context) !== contextKey(state.overview.context)
                    || value.source !== state.overview.source || value.mayEdit !== state.overview.mayEdit)) invalidateStand();
            state.overview = value; state.context = clone(value.context);
            window.TaxonomyArchitectureWorkflow?.setScope(value.context);
            render(); signalStandChange();
            return value;
        } catch (error) {
            if (ticket !== state.sequence || state.suspended) return null;
            failedSelection(error);
            if (error?.code === 'ABORTED') interruptedOverviewSequence = state.sequence;
            return null;
        }
    }
    async function ready() {
        await initialized;
        var previousRead = overviewRead;
        await previousRead;
        // Selecting a portfolio project can cancel the initial overview. A form
        // now asking for readiness needs a new read scoped to the current stand.
        if (interruptedOverviewSequence === state.sequence && !state.suspended && !isEditor()) {
            refresh(scope(), state.selection);
        }
        if (overviewRead !== previousRead) await overviewRead;
        return state.suspended ? null : clone(state.overview);
    }
    function observe(documentValue, mayEdit) {
        if (!documentValue?.context) return;
        state.suspended=false;
        var selected = documentValue.source === 'GIT_CHECKPOINT'
            ? selectionOf(documentValue.context.commit) : selectionOf(documentValue.context.revision);
        state.observed = {projectionState:documentValue.projectionState, source:documentValue.source, mayEdit:Boolean(mayEdit)};
        state.context = clone(documentValue.context); state.selection = selected;
        return refresh(documentValue.context, selected);
    }
    function requestStand(selection) {
        var selected = selectionOf(selection);
        if (isEditor()) {
            document.dispatchEvent(new CustomEvent('taxonomy:architecture-stand-requested', {detail:{context:clone(state.context || scope()), selection:selected}}));
            return;
        }
        var url = new URL(location.href);
        url.searchParams.delete('commit'); url.searchParams.delete('revision');
        if (selected.commit) url.searchParams.set('commit', selected.commit);
        if (selected.revision !== null) url.searchParams.set('revision', selected.revision);
        window.history.pushState(window.history.state, '', url); refresh(undefined, selected);
    }
    function captureStand() {
        return {generation:state.generation, context:clone(state.overview?.context), source:state.overview?.source, selection:JSON.stringify(state.selection), subject:subjectKey};
    }
    function matchesStand(captured, requireEditable) {
        return Boolean(captured.context && state.overview && captured.generation === state.generation
            && scopeKey(scope()) === scopeKey(captured.context)
            && contextKey(state.context) === contextKey(captured.context)
            && contextKey(state.overview.context) === contextKey(captured.context)
            && captured.source === state.overview.source && captured.selection === JSON.stringify(state.selection)
            && !historicalSelection() && (!requireEditable || state.overview.mayEdit));
    }
    function matchesRetryScope(captured) {
        var current = state.overview;
        return Boolean(captured.context && current && !historicalSelection()
            && captured.subject === subjectKey && captured.source === current.source
            && ['WORKSPACE_REVISION','WORKSPACE_AND_PORTFOLIO'].includes(current.source)
            && scopeKey(scope()) === scopeKey(captured.context)
            && scopeKey(state.context) === scopeKey(captured.context)
            && scopeKey(current.context) === scopeKey(captured.context)
            && current.context.actor === captured.context.actor && current.context.writeMode === captured.context.writeMode
            && (current.mayEdit || ['CHECKPOINT_PENDING','VERSION_CHANGED','RECONCILIATION_REQUIRED'].includes(current.projectionState)));
    }
    function errorText(error) { return error?.responseBody?.detail || error?.message || t('lifecycle.failed'); }
    function staleError() { return new Error(t('lifecycle.stale')); }
    function node(tag, text, className) {
        var value = document.createElement(tag); if (text != null) value.textContent = text;
        if (className) value.className = className; return value;
    }
    function button(label, callback) {
        var value = node('button', label); value.type = 'button'; value.addEventListener('click', callback); return value;
    }
    function metadata(reason) { var id = crypto.randomUUID(); return {commandId:id, correlationId:id, causationId:id, rationale:reason}; }
    function publicationOf(result) { return result?.publication || result; }
    function pendingPublication(result) { return ['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(publicationOf(result)?.state); }
    function showPublicationRecovery(target, result) {
        var publication = publicationOf(result);
        if (!target || !pendingPublication(result)) return;
        target.querySelector('[data-lifecycle-publication-recovery]')?.remove();
        var message = node('div',null,'taxonomy-lifecycle__publication-recovery');
        message.dataset.lifecyclePublicationRecovery = ''; message.setAttribute('role','status'); message.tabIndex = -1;
        message.append(node('p',t(publication.state === 'RECONCILIATION_REQUIRED' ? 'lifecycle.reconciliationPending' : 'lifecycle.pending')));
        if (publication.state === 'RECONCILIATION_REQUIRED') {
            var expected = clone(publication.context), expectedSubject = subjectKey;
            var expectedSource = state.overview?.source || state.observed?.source;
            function available() {
                var current = state.overview;
                return Boolean(expected && current && !historicalSelection() && subjectKey === expectedSubject
                    && ['WORKSPACE_REVISION','WORKSPACE_AND_PORTFOLIO'].includes(current.source)
                    && (!expectedSource || current.source === expectedSource)
                    && scopeKey(scope()) === scopeKey(expected) && scopeKey(state.context) === scopeKey(expected)
                    && scopeKey(current.context) === scopeKey(expected) && current.context.actor === expected.actor
                    && current.context.writeMode === expected.writeMode
                    && ['VERSION_CHANGED','RECONCILIATION_REQUIRED'].includes(current.projectionState));
            }
            var reconcile = button(t('lifecycle.reconcile'),function () {
                if (available()) openReconciliation();
                else { reconcile.disabled = true; message.firstChild.textContent = t('lifecycle.stale'); }
            });
            reconcile.dataset.lifecyclePublicationReconcile = ''; message.append(reconcile);
            function changed() {
                if (!message.isConnected) { listeners.delete(changed); return; }
                reconcile.disabled = !available();
            }
            listeners.add(changed); reconcile.disabled = !available();
        }
        target.append(message); message.focus();
    }
    function showPublishedCurrentStand(context) {
        if (!context || historicalSelection() || scopeKey(context) !== scopeKey(state.context)
                || scopeKey(scope()) !== scopeKey(state.context)) return;
        var url = new URL(location.href); url.searchParams.delete('commit'); url.searchParams.delete('revision');
        window.history.replaceState(window.history.state,'',url);
        window.TaxonomyAppChrome?.refreshNavigation();
        var promise = refresh(context,null);
        publishedStand = {context:clone(context),promise:promise};
        return promise;
    }
    function publishChanged(result, reconciled) {
        var previous = publishedStand;
        document.dispatchEvent(new CustomEvent(reconciled ? 'taxonomy:architecture-reconciled' : 'taxonomy:lifecycle-changed', {detail:result}));
        if (!isEditor() && reconciled) showPublishedCurrentStand(publicationOf(result)?.context);
        return publishedStand !== previous && contextKey(publishedStand.context) === contextKey(publicationOf(result)?.context)
            ? publishedStand.promise : null;
    }
    function isCurrentRequirementPublication(result) {
        var proof = requirementPublications.get(result);
        return Boolean(proof?.confirmed && state.overview === proof.confirmed && !state.suspended && !historicalSelection()
            && proof.subject === subjectKey && scopeKey(scope()) === scopeKey(proof.context)
            && contextKey(state.context) === contextKey(proof.context)
            && contextKey(state.overview.context) === contextKey(proof.context));
    }
    function selectedProject(value, context) {
        var explicit = Object.prototype.hasOwnProperty.call(context,'project');
        var projectId = explicit ? context.project?.id : new URLSearchParams(location.search).get('projectId');
        var selected = (value.projects || []).find(function (project) { return projectId != null && String(project.id) === String(projectId); });
        var projectKey = context.project?.key || selected?.projectKey;
        if (!projectKey && projectId != null && String(context.source?.projectId) === String(projectId)) projectKey = context.source.projectKey;
        return {id:projectId,key:projectKey,project:selected};
    }
    function filteredRequirements(value) {
        var context = window.TaxonomyAppChrome?.getContext() || {};
        var selected = selectedProject(value,context);
        return (value.requirements || []).filter(function (requirement) {
            return (!selected.id && !selected.key) || (selected.id != null && String(requirement.projectId) === String(selected.id))
                || (selected.key && requirement.projectKey === selected.key)
                || (requirement.contributors || []).some(function (value) {
                    return (selected.id != null && String(value.projectId || value.id || value) === String(selected.id))
                        || (selected.key && (value.projectKey || value) === selected.key);
                });
        });
    }
    function renderContext(value) {
        var c = value.context || {};
        // Keep the exact label already published by the editor: confirming
        // this same stand must not invalidate an in-flight preview.
        var checkpoint = c.commit ? c.commit.substring(0, 12) : t('editor.emptyBranch');
        var stand = value.source === 'GIT_CHECKPOINT' ? t('editor.selectedVersion', checkpoint)
            : t('editor.revision', c.revision) + ' · ' + t('editor.lastCheckpoint', checkpoint);
        var facts = {architecture:{repositoryId:c.repositoryId, title:value.architectureTitle, branch:c.branch,
            workspaceId:workspaceId(c), workspaceScopeKey:c.workspaceScopeKey, modelStand:stand, commit:c.commit, revision:c.revision}, editable:Boolean(value.mayEdit), publicationState:value.publicationState || value.projectionState};
        var current = window.TaxonomyAppChrome?.getContext() || {};
        var project = selectedProject(value,current).project;
        if (!Object.prototype.hasOwnProperty.call(current,'project') && project && !historicalSelection()) facts.project = {id:project.id,key:project.projectKey,title:project.title};
        var requirement = (value.requirements || []).find(function (item) { return String(item.requirementId) === String(current.requirement?.id); });
        // Historical source evidence must not relabel the current business text version.
        if (requirement && !historicalSelection()) facts.requirement = {version:requirement.version, versionId:requirement.versionId};
        if (requirement) facts.realizationStatus = requirement.realization?.state || null;
        publishContext(facts);
    }
    function render() {
        if (!root || !state.overview || state.suspended) return;
        var value = state.overview;
        var visible = filteredRequirements(value);
        summary.textContent = t('lifecycle.summary', visible.length);
        status.textContent = t('lifecycle.state.' + (value.projectionState || value.publicationState || 'READY'));
        currentButton.hidden = !historicalSelection() && !['VERSION_CHANGED','RECONCILIATION_REQUIRED','CHECKPOINT_PENDING'].includes(value.projectionState);
        datasetButton.disabled = historicalSelection() || !value.mayEdit;
        discoverDatasets();
        reconcileButton.hidden = historicalSelection() || !['VERSION_CHANGED','RECONCILIATION_REQUIRED'].includes(value.projectionState);
        rows.replaceChildren();
        visible.forEach(function (requirement) {
            var row = node('tr'); row.dataset.requirementId = requirement.requirementId; row.dataset.requirementKey = requirement.requirementKey;
            var identity = node('td');
            var link = node(requirement.projectId && requirement.requirementId ? 'a' : 'span', [requirement.requirementKey, requirement.title].filter(Boolean).join(' · '));
            if (link.tagName === 'A') link.href = window.TaxonomyArchitectureWorkflow?.scopeUrl(window.TaxonomyI18n.resolveUrl('/projects/' + requirement.projectId + '/requirements/' + requirement.requirementId)) || '#';
            identity.append(link);
            var versionCell = node('td',String(requirement.version)); versionCell.dataset.lifecycleVersion = '';
            var reviewed = requirement.realization?.reviewed;
            var reviewedCell = node('td',reviewed ? String(reviewed.requirementVersion) : t('lifecycle.unreviewed')); reviewedCell.dataset.lifecycleReviewedVersion = '';
            var realization = node('td');
            var code = requirement.realization?.state || 'OPEN';
            realization.dataset.state = code; realization.textContent = t('lifecycle.realization.' + code);
            var action = node('td');
            var review = button(t('lifecycle.review'), function () { openReview(requirement).catch(function (error) { status.textContent = errorText(error); }); });
            review.dataset.lifecycleReview = requirement.requirementId; review.dataset.lifecycleAction = 'review'; review.disabled = !value.mayEdit || historicalSelection();
            var rowHistory = button(t('lifecycle.history'), function () { loadHistory(0,null,{projectKey:requirement.projectKey,requirementKey:requirement.requirementKey,text:historySearch.value.trim()}); });
            rowHistory.dataset.lifecycleAction = 'history';
            var evidence = node('details'); evidence.append(node('summary',t('lifecycle.evidence')));
            var facts = node('dl');
            function fact(label,value) { if (value !== undefined && value !== null) facts.append(node('dt',t('lifecycle.'+label)),node('dd',String(value))); }
            fact('contentHash',requirement.contentHash);
            if (reviewed) {
                fact('reviewedVersion',reviewed.requirementVersion); fact('reviewedHash',reviewed.contentHash);
                fact('contributor',reviewed.contributorProject); fact('actor',reviewed.actor); fact('occurredAt',reviewed.occurredAt); fact('reason',reviewed.rationale);
                var dependencies = node('ul'); (reviewed.dependencies || []).forEach(function (dependency) { dependencies.append(node('li',dependency.id+' · '+dependency.hash)); });
                facts.append(node('dt',t('lifecycle.dependencies')),node('dd')); facts.lastChild.append(dependencies);
            }
            fact('changedDependencies',(requirement.realization?.changedDependencies || []).join(', '));
            evidence.append(facts);
            var contributors = node('ul'); (requirement.contributors || []).forEach(function (value) { contributors.append(node('li',[value.projectKey,t('lifecycle.version',value.requirementVersion),value.contentHash].join(' · '))); });
            evidence.append(node('h3',t('lifecycle.contributions')),contributors);
            var links = node('ul'); (requirement.links || []).forEach(function (value) { links.append(node('li',[value.projectKey,value.requirementKey,t('lifecycle.version',value.requirementVersion),value.contentHash].join(' · '))); });
            evidence.append(node('h3',t('lifecycle.related')),links);
            identity.append(evidence);
            action.append(review,rowHistory); row.append(identity, versionCell, reviewedCell, realization, action); rows.append(row);
        });
        root.hidden = false; renderContext(value);
    }
    async function loadHistory(offset, expectedHead, filters) {
        if (!state.overview) return;
        var current = window.TaxonomyAppChrome?.getContext() || {};
        var paired = current.requirement?.key && current.project?.key;
        var selectedFilters = filters || {projectKey:paired ? current.project.key : null,requirementKey:paired ? current.requirement.key : null,text:historySearch.value.trim()};
        var token = {context:clone(state.context), generation:state.generation, filters:clone(selectedFilters)}; state.history = token;
        historyList.hidden = false; historyList.textContent = t('lifecycle.loading');
        try {
            var result = await api.history(token.context, {projectKey:token.filters.projectKey, requirementKey:token.filters.requirementKey,text:token.filters.text,
                expectedHead:expectedHead || undefined, offset:offset || 0, limit:25, scanLimit:500});
            if (state.history !== token || token.generation !== state.generation) return;
            historyList.replaceChildren();
            historyList.append(node('p', t('lifecycle.history.coverage.' + result.coverage)));
            var list = node('ol');
            (result.entries || result.commits || []).forEach(function (entry) {
                var item = node('li'); var message = entry.message || entry.fullMessage || entry.subject || '';
                var subject = message.split(/\r?\n/, 1)[0];
                var commit = entry.commitId || entry.commit || entry.id;
                var link = node('a', subject || (commit || '').substring(0, 12));
                var url = new URL(window.TaxonomyI18n.resolveUrl('/architecture/editor'), location.href);
                Object.entries(token.context).forEach(function (pair) { if (['repositoryId','workspaceScopeKey','branch'].includes(pair[0])) url.searchParams.set(pair[0],pair[1]); });
                url.searchParams.set('workspaceId', workspaceId(token.context));
                url.searchParams.set('commit',commit); url.searchParams.set('lang',window.TaxonomyI18n.getLocale()); link.href = url.pathname + url.search;
                var details = node('details'); details.append(node('summary', t('lifecycle.history.details')),
                    node('pre', message), node('p', [entry.author, entry.timestamp || entry.occurredAt, commit].filter(Boolean).join(' · ')));
                details.append(node('p',t('lifecycle.history.parents') + ': ' + (entry.parents || []).join(', ')),
                    node('p',t('lifecycle.history.signature') + ': ' + JSON.stringify(entry.signature ?? null)),
                    node('pre',JSON.stringify(entry.changes || [],null,2)));
                item.append(link, details); list.append(item);
            });
            historyList.append(list);
            if (result.hasMore || result.nextOffset != null) historyList.append(button(t('lifecycle.history.more'), function () { loadHistory(result.nextOffset == null ? (offset || 0) + 25 : result.nextOffset, result.head, token.filters); }));
        } catch (error) { if (state.history === token) historyList.textContent = errorText(error); }
    }
    function dialogShell(id, title) {
        var dialog = node('dialog', null, 'taxonomy-lifecycle__dialog'); dialog.id = id;
        var heading = node('h2', title); heading.id = id + 'Title'; dialog.setAttribute('aria-labelledby', heading.id);
        var form = node('form'); form.addEventListener('submit', function (event) { event.preventDefault(); });
        var message = node('div'); message.setAttribute('role', 'status'); message.dataset.lifecycleMessage = '';
        var close = button(t('lifecycle.close'), function () { dialog.close(); });
        close.dataset.lifecycleClose = ''; dialog.append(heading, form, message, close); document.body.append(dialog);
        dialog.addEventListener('close', function () { dialog.remove(); });
        return {dialog:dialog, form:form, message:message, close:close};
    }
    function field(form, id, label, tag) {
        var labelNode = node('label', label); labelNode.htmlFor = id;
        var input = node(tag || 'input'); input.id = id; form.append(labelNode, input); return input;
    }
    function option(select, value, label) { var item = node('option', label); item.value = value; select.append(item); }
    // Both reviewed realizations and reconciliation share this stand fence. Reconciliation
    // deliberately permits VERSION_CHANGED, whose mayEdit is false, but never a historical stand.
    function intentFence(captured, shell, preview, accept, editable, onInvalid) {
        var pending = null, uncertain = false;
        function recoverable() {
            return Boolean(pending?.context && matchesRetryScope(captured));
        }
        function valid() { return matchesStand(captured, editable) || recoverable() || (uncertain && matchesRetryScope(captured)); }
        function ensure() {
            if (valid()) return true;
            preview.disabled = true; accept.disabled = true; accept.hidden = true;
            if (onInvalid) onInvalid();
            shell.message.textContent = t('lifecycle.stale'); return false;
        }
        function changed() {
            if (!ensure()) return;
            if (pending && !shell.message.querySelector('[data-lifecycle-publication-recovery]')) {
                shell.message.textContent = ''; showPublicationRecovery(shell.message,pending);
            }
            if (pending || uncertain) { accept.hidden = false; accept.disabled = false; preview.disabled = true; accept.textContent = t(uncertain ? 'lifecycle.retryUnknown' : 'lifecycle.retry'); }
        }
        listeners.add(changed); shell.dialog.addEventListener('close', function () { listeners.delete(changed); });
        return {valid:valid, ensure:ensure, pending:function (publication) { pending = clone(publication); },
            uncertain:function () { uncertain = true; changed(); },
            rejected:function () { uncertain = false; pending = null; },
            afterSuccess:function (result, reconciled) {
                var current = valid();
                uncertain = false;
                preserveWorkspacePin(publicationOf(result)?.context, captured.context);
                if (pendingPublication(result)) {
                    pending = clone(publicationOf(result)); shell.message.textContent = ''; showPublicationRecovery(shell.message,result);
                    if (current) publishChanged(result, reconciled); else ensure();
                    return false;
                }
                shell.message.textContent = t('lifecycle.saved') + (current ? '' : ' ' + t('lifecycle.stale'));
                if (current) { shell.dialog.close(); publishChanged(result, reconciled); }
                else { preview.disabled = true; accept.disabled = true; accept.hidden = true; }
                return true;
            }};
    }
    function reviewDependencies(dependencies, requirement) {
        return (dependencies || []).filter(function (dependency) {
            return dependency.kind !== 'mapping' || (requirement.id && dependency.mappingRequirementId === requirement.id);
        });
    }
    async function openReview(requirement) {
        var captured = captureStand();
        if (!matchesStand(captured, true)) throw staleError();
        var projects = await api.projects(captured.context);
        if (!matchesStand(captured, true)) throw staleError();
        var detail = await api.requirement(captured.context, requirement.projectId, requirement.requirementId);
        if (!matchesStand(captured, true)) throw staleError();
        var current = detail.requirement || detail;
        var version = current.currentVersion || current;
        var shell = dialogShell('lifecycleReviewDialog', t('lifecycle.review'));
        var disposition = field(shell.form, 'lifecycleReviewStatus', t('lifecycle.disposition'), 'select');
        ['OPEN','PARTIAL','COMPLETE'].forEach(function (value) { option(disposition, value, t('lifecycle.realization.' + value)); });
        var contributor = field(shell.form, 'lifecycleReviewProject', t('lifecycle.contributor'), 'select');
        (projects || []).forEach(function (project) { option(contributor, project.id, [project.projectKey,project.title].filter(Boolean).join(' · ')); });
        contributor.value = requirement.projectId;
        var dependencies = field(shell.form, 'lifecycleReviewDependencies', t('lifecycle.dependencies'), 'select'); dependencies.multiple = true;
        reviewDependencies(state.overview.dependencies, requirement).forEach(function (dependency) {
            option(dependencies, dependency.id, dependency.title || dependency.id);
        });
        var reason = field(shell.form, 'lifecycleReviewReason', t('lifecycle.reason'), 'textarea'); reason.required = true; reason.maxLength = 1000;
        var preview = button(t('lifecycle.preview'), previewReview); preview.id = 'lifecycleReviewPreview';
        var accept = button(t('lifecycle.accept'), acceptReview); accept.id = 'lifecycleReviewAccept'; accept.hidden = true;
        var changes = node('pre'); changes.dataset.lifecyclePreview = ''; shell.form.append(preview, changes, accept);
        var fence = intentFence(captured, shell, preview, accept, true);
        var prepared = null, edit = 0, busy = false, locked = false;
        shell.form.addEventListener('input', invalidate); shell.form.addEventListener('change', invalidate);
        function invalidate() { if (locked) return; edit++; prepared = null; accept.hidden = true; changes.textContent = ''; }
        async function previewReview() {
            if (busy || locked || !fence.ensure() || !shell.form.reportValidity()) return;
            var ticket = edit; busy = true; preview.disabled = true; accept.hidden = true;
            var request = {context:clone(captured.context), metadata:metadata(reason.value), projectId:requirement.projectId,
                requirementId:requirement.requirementId, expectedVersionId:version.id || requirement.versionId,
                expectedContentHash:version.contentHash || requirement.contentHash,
                contributorProjectId:Number(contributor.value), status:disposition.value,
                dependencyIds:Array.from(dependencies.selectedOptions).map(function (item) { return item.value; })};
            try {
                var result = await api.previewReview(request);
                if (!fence.ensure() || ticket !== edit) return;
                prepared = Object.assign(request, {previewFingerprint:result.fingerprint});
                changes.textContent = JSON.stringify(result.changes || result.realization, null, 2);
                accept.hidden = false; accept.disabled = false; shell.message.textContent = t('lifecycle.preview.ready');
            } catch (error) { if (fence.valid()) shell.message.textContent = errorText(error); }
            finally { busy = false; preview.disabled = !fence.valid(); }
        }
        async function acceptReview() {
            if (busy || !prepared || !fence.ensure()) return;
            busy = true; accept.disabled = true; preview.disabled = true;
            try {
                var result = await api.acceptReview(prepared);
                if (pendingPublication(result)) { locked = true; [disposition,contributor,dependencies,reason].forEach(function (input) { input.disabled = true; }); }
                fence.afterSuccess(result, false);
            } catch (error) {
                if ([400,403,404,409,412,422].includes(error.status)) {
                    prepared = null; accept.hidden = true; fence.rejected();
                } else {
                    locked = true; [disposition,contributor,dependencies,reason].forEach(function (input) { input.disabled = true; });
                    fence.uncertain();
                }
                shell.message.textContent = errorText(error) + (fence.valid() ? '' : ' ' + t('lifecycle.stale'));
            } finally { busy = false; accept.disabled = !prepared || !fence.valid(); preview.disabled = locked || !fence.valid(); }
        }
        shell.dialog.showModal(); reason.focus();
    }
    function openReconciliation() {
        var captured = captureStand();
        if (!matchesStand(captured, false)) { status.textContent = t('lifecycle.stale'); return; }
        var shell = dialogShell('lifecycleReconciliationDialog', t('lifecycle.reconcile'));
        shell.dialog.className += ' taxonomy-reconciliation-dialog';
        var reason = field(shell.form, 'lifecycleReconciliationReason', t('lifecycle.reason'), 'textarea'); reason.required = true; reason.maxLength = 1000;
        var conflicts = node('div'); conflicts.dataset.lifecycleConflicts = '';
        var preview = button(t('lifecycle.preview'), previewReconciliation); preview.id = 'lifecycleReconciliationPreview';
        var accept = button(t('lifecycle.accept'), acceptReconciliation); accept.id = 'lifecycleReconciliationAccept'; accept.hidden = true;
        var changes = node('div'); shell.form.append(conflicts, preview, changes, accept);
        var comparison = null;
        function clearComparison() { if (comparison) comparison.destroy(); comparison = null; changes.replaceChildren(); }
        var fence = intentFence(captured, shell, preview, accept, false, clearComparison);
        var prepared = null, choices = {}, headCommit = null, edit = 0, busy = false, locked = false, closed = false;
        shell.form.addEventListener('input', invalidate); shell.form.addEventListener('change', invalidate);
        shell.dialog.addEventListener('close', function () { closed = true; edit++; prepared = null; clearComparison(); });
        function invalidate() { if (locked) return; edit++; prepared = null; accept.hidden = true; clearComparison(); }
        async function previewReconciliation() {
            if (closed || busy || locked || !fence.ensure() || !shell.form.reportValidity()) return;
            var ticket = edit; busy = true; preview.disabled = true; accept.hidden = true;
            prepared = null; clearComparison();
            var request = {context:clone(captured.context), metadata:metadata(reason.value), resolutions:clone(choices), headCommit:headCommit};
            try {
                var result = await api.previewReconciliation(request);
                if (!fence.ensure() || ticket !== edit) return;
                if (contextKey(preserveWorkspacePin(result.context, request.context)) !== contextKey(captured.context)) throw staleError();
                headCommit = result.headCommit; conflicts.replaceChildren();
                (result.conflicts || []).forEach(function (conflict, index) {
                    var group = node('fieldset'); group.append(node('legend', conflict.id));
                    group.append(node('p', conflict.reason));
                    ['base','local','incoming'].forEach(function (part) {
                        var details = node('details'); details.append(node('summary',t('lifecycle.reconcile.' + part)), node('pre',conflict[part] || '')); group.append(details);
                    });
                    var select = field(group, 'lifecycleResolution' + index, t('lifecycle.reconcile.choice'), 'select'); select.dataset.conflictId = conflict.id;
                    option(select,'',t('lifecycle.choose')); option(select,'LOCAL',t('lifecycle.reconcile.local')); option(select,'INCOMING',t('lifecycle.reconcile.incoming'));
                    select.value = choices[conflict.id] || conflict.resolution || '';
                    select.addEventListener('change', function () { if (select.value) choices[conflict.id] = select.value; else delete choices[conflict.id]; });
                    conflicts.append(group);
                });
                comparison = window.TaxonomyArchitectureReconciliation.render(changes, result);
                if (result.canAccept) { prepared = Object.assign(request,{headCommit:result.headCommit,previewFingerprint:result.fingerprint}); accept.hidden = false; accept.disabled = false; }
                shell.message.textContent = t(result.canAccept ? 'lifecycle.preview.ready' : 'lifecycle.reconcile.resolve');
            } catch (error) { if (fence.valid()) shell.message.textContent = errorText(error); }
            finally { busy = false; preview.disabled = !fence.valid(); }
        }
        async function acceptReconciliation() {
            if (closed || busy || !prepared || !fence.ensure()) return;
            busy = true; accept.disabled = true; preview.disabled = true;
            try {
                var result = await api.acceptReconciliation(prepared);
                if (pendingPublication(result)) { locked = true; reason.disabled = true; conflicts.querySelectorAll('select').forEach(function (select) { select.disabled = true; }); }
                fence.afterSuccess(result, true);
            } catch (error) {
                if ([400,403,404,409,412,422].includes(error.status)) {
                    prepared = null; accept.hidden = true; clearComparison(); fence.rejected();
                } else {
                    locked = true; reason.disabled = true; conflicts.querySelectorAll('select').forEach(function (select) { select.disabled = true; });
                    fence.uncertain();
                }
                // A newer read may confirm the current stand; retry still sends this original UUID, body and revision.
                shell.message.textContent = errorText(error) + (fence.valid() ? '' : ' ' + t('lifecycle.stale'));
            } finally { busy = false; accept.disabled = !prepared || !fence.valid(); preview.disabled = locked || !fence.valid(); }
        }
        shell.dialog.showModal(); reason.focus();
    }
    async function saveRequirement(command) {
        if (!state.overview && !historicalSelection()) await refresh();
        var captured = captureStand();
        var intent = Object.assign({},command); delete intent.context; delete intent.metadata;
        var key = JSON.stringify([scopeKey(scope()),intent]);
        var retained = pendingRequirements.get(key);
        if (retained && command.metadata && command.metadata.commandId !== retained.request.metadata.commandId) throw new Error(t('lifecycle.pending'));
        var recovery = Boolean(retained && (retained.publication || retained.uncertain) && matchesRetryScope(retained.stand));
        if (!recovery && (!matchesStand(captured,true) || state.observed?.mayEdit === false)) throw staleError();
        if (!retained) {
            var request = Object.assign({},command,{context:command.context || clone(captured.context),
                metadata:command.metadata || metadata(command.requirement?.changeReason || t('lifecycle.requirement.reason'))});
            if (contextKey(request.context) !== contextKey(captured.context)) throw staleError();
            retained = {request:clone(request),stand:captured,publication:null,uncertain:false}; pendingRequirements.set(key,retained);
        } else if (!recovery && contextKey(retained.request.context) !== contextKey(captured.context)) throw staleError();
        // Expose the captured identity to the owning form so a pending result can retry this exact intent.
        command.context = clone(retained.request.context); command.metadata = clone(retained.request.metadata);
        try {
            // A known completed write awaiting its source confirmation is never sent again.
            var result = retained.completed || await api.saveRequirement(retained.request);
            preserveWorkspacePin(publicationOf(result)?.context, retained.request.context);
            retained.uncertain = false;
            retained.publication = clone(publicationOf(result));
            if (!pendingPublication(result)) retained.completed = result;
            if (matchesStand(captured,!recovery)) {
                var confirmed = await publishChanged(result,false);
                requirementPublications.set(result,{confirmed:confirmed,context:clone(publicationOf(result)?.context),subject:captured.subject});
            }
            if (!pendingPublication(result) && (isEditor() || isCurrentRequirementPublication(result))) pendingRequirements.delete(key);
            return result;
        } catch (error) {
            if ([400,403,404,409,412,422].includes(error.status)) pendingRequirements.delete(key);
            else retained.uncertain = true;
            throw error;
        }
    }
    function discoverDatasets() {
        if (!disclosure.open || !state.overview || state.suspended || !api.projectDataProviders || datasetRead) return;
        datasetRead = api.projectDataProviders().then(function (choices) {
            installedDatasets = choices;
            datasetButton.hidden = !choices.length;
        }).catch(function () { datasetRead = null; });
    }
    function openProjectDataImport() {
        var captured = captureStand();
        if (!matchesStand(captured, true)) return;
        var shell = dialogShell('lifecycleProjectDataDialog', t('lifecycle.dataset.import'));
        var provider = field(shell.form, 'lifecycleImportDataset', t('lifecycle.architecture.dataset'), 'select');
        installedDatasets.forEach(function (choice) { option(provider, choice.id, choice.name + ' (' + choice.id + ')'); });
        var reason = field(shell.form, 'lifecycleImportDatasetReason', t('lifecycle.reason'));
        reason.required = true; reason.maxLength = 1000;
        shell.form.append(node('p', t('lifecycle.dataset.checkpoint')));
        var preview = button(t('lifecycle.preview'), review); preview.id = 'lifecycleProjectDataPreview';
        var accept = button(t('lifecycle.accept'), apply); accept.id = 'lifecycleProjectDataAccept'; accept.hidden = true;
        shell.form.append(preview, accept);
        var fence = intentFence(captured, shell, preview, accept, true);
        var prepared, busy = false;
        function reset() { prepared = null; accept.hidden = true; shell.message.textContent = ''; }
        shell.form.addEventListener('input', reset); shell.form.addEventListener('change', reset);
        async function review() {
            if (busy || !fence.ensure() || !shell.form.reportValidity()) return;
            var request = {context:clone(captured.context), metadata:metadata(reason.value), provider:provider.value};
            busy = true; preview.disabled = true; provider.disabled = true; reason.disabled = true;
            try {
                var result = await api.previewProjectData(request);
                if (!fence.ensure()) return;
                prepared = Object.assign(request, {datasetHash:result.datasetHash});
                shell.message.textContent = t('lifecycle.dataset.review', result.added, result.existing);
                accept.hidden = result.added === 0; accept.disabled = false;
            } catch (error) { reset(); shell.message.textContent = errorText(error); }
            finally { busy = false; preview.disabled = !fence.valid(); provider.disabled = false; reason.disabled = false; }
        }
        async function apply() {
            if (busy || !prepared || !fence.ensure()) return;
            busy = true; preview.disabled = true; accept.disabled = true; provider.disabled = true; reason.disabled = true;
            try {
                var result = await api.importProjectData(prepared);
                fence.afterSuccess(result, false);
            } catch (error) {
                if ([400,403,404,409,412,422].includes(error.status)) {
                    reset(); fence.rejected(); provider.disabled = false; reason.disabled = false; preview.disabled = !fence.valid();
                } else fence.uncertain();
                shell.message.textContent = errorText(error);
            } finally { busy = false; accept.disabled = !prepared || !fence.valid(); }
        }
        shell.dialog.showModal(); provider.focus();
    }
    function openNewArchitecture() {
        var shell = dialogShell('lifecycleArchitectureDialog', t('lifecycle.newArchitecture'));
        var name = field(shell.form, 'lifecycleArchitectureName', t('lifecycle.architecture.name')); name.required = true; name.maxLength = 200;
        var description = field(shell.form, 'lifecycleArchitectureDescription', t('lifecycle.architecture.description'), 'textarea');
        description.maxLength = 1000;
        var datasets = node('div'); datasets.hidden = true; shell.form.append(datasets);
        var provider = field(datasets, 'lifecycleArchitectureDataset', t('lifecycle.architecture.dataset'), 'select');
        option(provider, '', t('lifecycle.architecture.defaultDataset'));
        var create = button(t('lifecycle.architecture.create'), submit); create.id = 'lifecycleArchitectureCreate'; shell.form.append(create);
        var request = null, architecture = null, workspace = null, attempted = false, workspaceName = null, busy = false;
        var openingGeneration = state.generation;
        var recovery = node('section'); recovery.hidden = true;
        var recoveryMessage = node('p'); recoveryMessage.setAttribute('role','status');
        var recoveryList = node('ul');
        var reload = button(t('lifecycle.architecture.refresh'), loadIncomplete); reload.dataset.lifecycleRefreshArchitectures = '';
        recovery.append(node('h3',t('lifecycle.architecture.incomplete')),recoveryMessage,recoveryList,reload); shell.form.append(recovery);
        var readSequence = 0;
        function entries(value) { return value.repositories || value || []; }
        function lifecycle(architecture) { return architecture.lifecycleState || 'ACTIVE'; }
        function updateControls() {
            create.disabled = busy; reload.disabled = busy;
            recoveryList.querySelectorAll('[data-lifecycle-recover-architecture]').forEach(function (control) {
                control.disabled = busy || Boolean(request && control.dataset.slug !== request.slug);
            });
        }
        async function loadIncomplete() {
            if (busy) return;
            var ticket = ++readSequence; reload.disabled = true;
            try {
                var owned = entries(await api.architectures());
                if (ticket !== readSequence || !shell.dialog.open) return;
                recoveryList.replaceChildren(); recoveryMessage.textContent = '';
                owned.filter(function (item) { return item.owned && ['FAILED','PROVISIONING'].includes(lifecycle(item)); }).forEach(function (item) {
                    var entry = node('li');
                    entry.append(node('strong',item.displayName),node('p',t('lifecycle.architecture.state.' + lifecycle(item))));
                    if (item.description) entry.append(node('p',item.description));
                    if (lifecycle(item) === 'FAILED') {
                        var retry = button(t('lifecycle.architecture.retry'),function () { recover(item); });
                        retry.dataset.lifecycleRecoverArchitecture = item.repositoryId; retry.dataset.slug = item.slug; entry.append(retry);
                    } else entry.dataset.lifecycleProvisioningArchitecture = item.repositoryId;
                    recoveryList.append(entry);
                });
                recovery.hidden = recoveryList.children.length === 0;
            } catch (error) {
                if (ticket !== readSequence || !shell.dialog.open) return;
                recovery.hidden = false; recoveryMessage.textContent = errorText(error);
            } finally { if (ticket === readSequence) updateControls(); }
        }
        function recover(item) {
            if (busy || (request && request.slug !== item.slug)) return;
            request = {displayName:item.displayName,slug:item.slug,description:item.description};
            if (item.projectDataProvider) {
                request.projectDataProvider = item.projectDataProvider;
                if (!Array.from(provider.options).some(function (entry) { return entry.value === item.projectDataProvider; }))
                    option(provider, item.projectDataProvider, item.projectDataProvider);
                datasets.hidden = false;
            }
            provider.value = item.projectDataProvider || '';
            name.value = item.displayName; description.value = item.description || '';
            architecture = item; attempted = true;
            submit();
        }
        async function ensureWorkingCopy() {
            var context = {repositoryId:architecture.repositoryId,workspaceScopeKey:'__shared__',branch:architecture.defaultBranch};
            var suffix = ' (' + architecture.repositoryId + ')';
            // The API permits 255 UTF-16 units. Preserve the complete repository ID and any complete character.
            var scopedName = request.displayName.slice(0, 255 - suffix.length).replace(/[\uD800-\uDBFF]$/, '') + suffix;
            async function findExisting() {
                var copies = await api.workspaces(context.repositoryId);
                var matches = (copies.workspaces || copies).filter(function (item) {
                    return item.sourceRepositoryId === context.repositoryId && (item.sourceBranch || item.currentBranch) === context.branch;
                });
                return matches.find(function (item) { return item.displayName === workspaceName; })
                    || matches.find(function (item) { return item.displayName === request.displayName || item.displayName === scopedName; });
            }
            if (workspaceName) {
                var recovered = await findExisting();
                if (recovered) return recovered;
            } else workspaceName = request.displayName;
            try {
                return await api.createWorkspace(context, workspaceName);
            } catch (error) {
                if (error.status !== 409 || error.responseBody?.code !== 'WORKSPACE_NAME_CONFLICT' || workspaceName === scopedName) throw error;
                // A racing request for this project may already have created the copy.
                var existing = await findExisting();
                if (existing) return existing;
                workspaceName = scopedName;
                return api.createWorkspace(context, workspaceName);
            }
        }
        async function submit() {
            if (busy || !shell.form.reportValidity()) return;
            busy = true; updateControls();
            if (!request) {
                request = {displayName:name.value.trim(),description:description.value,slug:'architecture-' + crypto.randomUUID()};
                if (provider.value) request.projectDataProvider = provider.value;
            }
            name.disabled = true; description.disabled = true; provider.disabled = true;
            try {
                if (attempted && (!architecture || lifecycle(architecture) !== 'ACTIVE')) {
                    shell.message.textContent = t('lifecycle.architecture.recover');
                    architecture = entries(await api.architectures()).find(function (item) { return item.owned && item.slug === request.slug; });
                }
                if (architecture && lifecycle(architecture) === 'PROVISIONING') {
                    shell.message.textContent = t('lifecycle.architecture.state.PROVISIONING');
                    return;
                }
                if (!architecture || lifecycle(architecture) === 'FAILED') {
                    attempted = true; architecture = await api.createArchitecture(request);
                }
                if (lifecycle(architecture) !== 'ACTIVE') {
                    shell.message.textContent = t('lifecycle.architecture.state.' + lifecycle(architecture));
                    return;
                }
                if (!workspace) workspace = await ensureWorkingCopy();
                var target = new URL(window.TaxonomyI18n.resolveUrl('/architecture/editor'),location.href);
                target.search = location.search;
                ['commit','revision','element','viewId','layoutRevision','projectId','requirementId'].forEach(function (key) { target.searchParams.delete(key); });
                target.searchParams.set('repositoryId',architecture.repositoryId); target.searchParams.set('workspaceScopeKey',workspace.workspaceId);
                target.searchParams.set('workspaceId',workspace.workspaceId); target.searchParams.set('branch',workspace.currentBranch || architecture.defaultBranch);
                target.searchParams.set('lang',window.TaxonomyI18n.getLocale());
                if (openingGeneration === state.generation) location.assign(target.pathname + target.search);
                else {
                    shell.message.textContent = t('lifecycle.saved') + ' ' + t('lifecycle.stale');
                    var link = node('a',request.displayName); link.href = target.pathname + target.search; shell.form.append(link);
                    create.hidden = true;
                }
            } catch (error) { shell.message.textContent = errorText(error); }
            finally { busy = false; updateControls(); }
        }
        shell.dialog.showModal(); name.focus(); loadIncomplete();
        if (api.projectDataProviders) api.projectDataProviders().then(function (choices) {
            if (!shell.dialog.open || request) return;
            choices.forEach(function (choice) { option(provider, choice.id, choice.name + ' (' + choice.id + ')'); });
            datasets.hidden = choices.length === 0;
        }).catch(function (error) { if (shell.dialog.open && !request) shell.message.textContent = errorText(error); });
    }
    function initialize() {
        root = document.getElementById('architectureLifecycle'); if (!root) return;
        root.replaceChildren();
        disclosure = node('details'); summary = node('summary', t('lifecycle.title')); disclosure.append(summary);
        var body = node('div', null, 'taxonomy-lifecycle__body');
        status = node('p'); status.setAttribute('role','status'); status.dataset.lifecycleStatus = '';
        var commands = node('div', null, 'taxonomy-lifecycle__commands');
        var refreshButton = button(t('lifecycle.refresh'), function () { refresh(); }); refreshButton.dataset.lifecycleRefresh = ''; refreshButton.dataset.lifecycleAction = 'refresh';
        var newArchitecture = button(t('lifecycle.newArchitecture'), openNewArchitecture); newArchitecture.dataset.lifecycleNewArchitecture = ''; newArchitecture.dataset.lifecycleAction = 'new-architecture';
        reconcileButton = button(t('lifecycle.reconcile'), openReconciliation); reconcileButton.dataset.lifecycleReconcile = ''; reconcileButton.dataset.lifecycleAction = 'reconcile'; reconcileButton.hidden = true;
        datasetButton = button(t('lifecycle.dataset.import'), openProjectDataImport); datasetButton.id = 'lifecycleProjectDataButton';
        datasetButton.hidden = true; datasetButton.disabled = true;
        commands.append(refreshButton,newArchitecture,datasetButton,reconcileButton);
        disclosure.addEventListener('toggle', discoverDatasets);
        var table = node('table'); var head = node('thead'); var header = node('tr');
        ['requirement','selectedVersion','reviewedVersion','realization','actions'].forEach(function (key) { var cell = node('th',t('lifecycle.' + key)); cell.scope = 'col'; header.append(cell); });
        head.append(header); rows = node('tbody'); table.append(head,rows);
        var historyButton = button(t('lifecycle.history'),function () { loadHistory(0); }); historyButton.dataset.lifecycleHistory = ''; historyButton.dataset.lifecycleAction = 'history';
        var historyForm = node('form'); historyForm.id = 'lifecycleHistoryForm';
        historySearch = field(historyForm,'lifecycleHistorySearch',t('lifecycle.history.search')); historySearch.type = 'search'; historySearch.maxLength = 300;
        var search = node('button',t('lifecycle.history.searchAction')); search.type = 'submit'; historyForm.append(search);
        historyForm.addEventListener('submit',function (event) {
            event.preventDefault();
            var filters = state.history?.filters ? Object.assign({},state.history.filters,{text:historySearch.value.trim()}) : undefined;
            loadHistory(0,null,filters);
        });
        historyList = node('div'); historyList.dataset.lifecycleHistoryList = ''; historyList.hidden = true;
        var tableContainer = node('div',null,'taxonomy-lifecycle__table'); tableContainer.append(table);
        body.append(status,commands,tableContainer,historyButton,historyForm,historyList); disclosure.append(body);
        currentButton = button(t('lifecycle.currentStand'),function () { requestStand(null); }); currentButton.dataset.lifecycleCurrent = ''; currentButton.dataset.lifecycleAction = 'current'; currentButton.hidden = true;
        root.append(disclosure,currentButton);
        // The portfolio observes its implicit workspace before opening this stand.
        if (!isEditor() && !awaitsPortfolioSource()) return refresh(scope(),selectionFromUrl());
    }
    document.addEventListener('taxonomy:entity-context-changed', function () {
        var value = window.TaxonomyAppChrome?.getContext() || {};
        var next = JSON.stringify([value.project?.id,value.project?.key,value.requirement?.id,value.requirement?.key]);
        if (subjectKey !== next) { subjectKey = next; clearHistory(); invalidateStand(); }
        if (state.overview) render();
    });
    document.addEventListener('taxonomy:lifecycle-changed', function (event) {
        if (isEditor() || historicalSelection()) return;
        var next = publicationOf(event.detail)?.context;
        if (next && scopeKey(next) === scopeKey(state.context)) showPublishedCurrentStand(next);
    });
    window.addEventListener('popstate',function () {
        if (!isEditor() && (state.context || !awaitsPortfolioSource())) refresh(scope(),selectionFromUrl());
    });
    window.TaxonomyArchitectureLifecycle = {state:function () { return clone(state.overview); },
        ready:ready,
        selectedContext:function () { return state.suspended ? null : clone(state.overview?.context || null); },
        selectedAnalysisModel:function () {
            if (state.suspended) return null;
            if (state.selection.commit) return {expectedCommit:state.selection.commit};
            if (state.selection.revision !== null) {
                var revision = Number(state.selection.revision);
                return {expectedSemanticRevision:/^\d+$/.test(state.selection.revision) && Number.isSafeInteger(revision) ? revision : -1};
            }
            var selected = state.overview;
            if (selected?.source === 'GIT_CHECKPOINT' && selected.context?.commit)
                return {expectedCommit:selected.context.commit};
            if (selected?.source === 'WORKSPACE_REVISION' && Number.isSafeInteger(state.context?.revision))
                return {expectedSemanticRevision:state.context.revision};
            return null;
        },
        suspend:function(){state.suspended=true;state.sequence++;clearHistory();invalidateStand();if(root)root.hidden=true;},
        refresh:refresh, beginSelection:beginSelection, observe:observe,
        failedSelection:failedSelection, saveRequirement:saveRequirement,isCurrentRequirementPublication:isCurrentRequirementPublication,
        showPublicationRecovery:showPublicationRecovery, openNewArchitecture:openNewArchitecture};
    window.TaxonomyArchitectureLifecycle.onStandChange = function (listener) {
        listeners.add(listener);
        return function () { listeners.delete(listener); };
    };
    var initialized = window.TaxonomyI18n.ready().then(initialize);
}());

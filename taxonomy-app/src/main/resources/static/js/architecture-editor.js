(function () {
    'use strict';
    function mount(root) {
    if (root.__architectureEditor) return root.__architectureEditor;
    var active = false, activeSource = {}, refreshNeeded = false, draftBaseline = '';
    var api = window.ArchitectureEditorApi;
    var view = null;
    var selected = null;
    var generation = 0;
    var loader = null;
    var pending = null;
    var pendingReview = null;
    var previewed = null;
    var pendingCheckpoint = null;
    var busy = false;
    var loading = false;
    var layout = new URLSearchParams(location.search).get('layout') || 'stable';
    var layoutRevision = new URLSearchParams(location.search).get('layoutRevision');
    var selectedView = new URLSearchParams(location.search).get('viewId');
    var formBaseline = {};
    var dialog = el('editorPreviewDialog');
    var fieldMap = {
        title: 'editorTitle', description: 'editorDescription', 'x-editor-status': 'editorElementStatus',
        'x-owner': 'editorOwner',
        'x-product-reference': 'editorProduct', 'x-system-reference': 'editorSystem',
        'x-admbw-type': 'editorAdmbwType', 'x-admbw-catalogue-guid': 'editorAdmbwCatalogueGuid',
        'x-admbw-catalogue-reference': 'editorAdmbwCatalogueReference'
    };
    var renderer = window.ArchitectureEditorRenderer(el('editorGraph'), selectElement, selectRelation, function (visible, total) {
        el('editorGraphSummary').textContent = t('editor.visible', visible, total);
    }, function (ids) { focusPanel.observe(ids); }, function (id) {
        window.TaxonomyRelationshipReview?.open('focus');
        focusPanel.review(id);
    }, function (state) {
        el('editorFocus').disabled = !state.selectedNodeId;
        el('editorUnfocus').disabled = state.mode !== 'focus';
    });
    var tree = window.TaxonomyResponsibilityTree.create({root: el('editorTree'), t: t, onSelect: selectElement});
    var responsibilityDisplay = window.TaxonomyResponsibilityDisplay;
    var displayedAssignments;
    document.addEventListener('taxonomy:responsibility-display-changed', function () {
        if (active && view) {
            renderTree();
            renderer.render(view.scene, selected, view.schema.typeRoots);
        }
    });
    var directoryRoot = window.TaxonomyOrganizationDirectory && el('editorOrganizationDirectory');
    var directory = directoryRoot && window.TaxonomyOrganizationDirectory?.create({root: directoryRoot, t: t, stage: stage});
    var legacyOption = ':legacy:';
    var briefPanel = window.TaxonomyArchitectureBrief?.create({ root: root, t: t, stage: stage,
        generation: function () { return generation; },
        onPinsAccepted: async function (publication, origin, ticket) {
            if (active && !loading && view && ticket === generation && sameScope(context(), origin) && context().actor === origin.actor)
                await load(preserveWorkspacePin(publication.context, origin), null, true, true);
        }
    });
    var planningPanel = window.TaxonomyPlanningEditor.create({ t: t, stage: stage });
    var focusPanel = window.ArchitectureFocusPanel({ t: t, request: api.suggest, present: renderer.presentFocus,
        language: function () { return document.documentElement.lang === 'de' ? 'de' : 'en'; },
        accept: acceptFocus, acceptSelection: acceptFocusSelection, undo: undoFocus, canUndo: canUndoFocus,
        elementNames: focusElementNames,
        locate: function (id) { if (view && view.model.elements.some(function (e) { return e.id === id; })) { selectElement(id); renderer.focus(); } }
    });
    var adoptionPanel = window.AnalysisSnapshotAdoption({t:t,api:api,
        metadata:function () { var audit = metadata(); if (!audit.rationale.trim()) audit.rationale = t('adoption.rationale'); return audit; },
        report:report,selectedView:function () { return selectedView; },
        onBusy:function (value) { busy = value; permissions(); },
        onSelectView:async function (id) { selectedView = id; await load(context(),view.document.source === 'GIT_CHECKPOINT' ? context().commit : context().revision,true); },
        onAccepted:async function (result, origin) {
            selectedView = result.viewId;
            await load(preserveWorkspacePin(result.checkpoint?.context || result.accepted?.context, origin) || context(), null);
            renderer.fit({initial:true});
        }
    });
    var preparationPanel = window.TaxonomyAdmbwPreparation?.create({root:root, api:api, t:t, report:report,
        openFinding:function (target) {
            if (!active || loading || busy || !view?.mayEdit || view.document.projectionState !== 'READY') return false;
            if (target.panel === 'planning') return planningPanel.openR7(target.id, target.field);
            if (!selectElement(target.id)) return false;
            const field = el(target.field);
            for (let ancestor = field.parentElement; ancestor; ancestor = ancestor.parentElement) {
                if (ancestor.tagName === 'DETAILS') ancestor.open = true;
            }
            field.focus();
            return true;
        },
        generation:function () { return generation; },
        onAccepted:async function (publication, origin, viewId, ticket) {
            if (!active || loading || ticket !== generation || !view || view.document.source !== 'WORKSPACE_REVISION'
                    || view.document.projectionState === 'HISTORICAL' || !sameScope(context(), origin)
                    || context().actor !== origin.actor) return;
            selectedView = viewId;
            await load(preserveWorkspacePin(publication.context, origin), null, true);
        }
    });
    var changeSetPanel = window.TaxonomyArchitectureChangeSet?.create({root:root, api:api, t:t, report:report,
        newMetadata:function (rationale) { return Object.assign(metadata(), {rationale:rationale}); },
        lock:function (value) { busy = value; permissions(); },
        onAccepted:async function (accepted, origin) {
            await load(preserveWorkspacePin(accepted.context, origin), null, hasDraft());
        }
    });
    var buildingBlocksPanel = window.TaxonomyBuildingBlocks?.create({root:root, api:api, t:t, report:report,
        newMetadata:function (rationale) { return Object.assign(metadata(), {rationale:rationale}); },
        lock:function (value) { busy = value; permissions(); },
        onAccepted:async function (result, origin) {
            if (result.viewId) selectedView = result.viewId;
            await load(preserveWorkspacePin(result.accepted?.context || result.checkpoint?.context, origin), null, hasDraft());
        }
    });
    root.addEventListener('input', function (event) {
        if (!event.target.closest('#editorBuildingBlocksPanel')) buildingBlocksPanel?.invalidate();
    });
    root.addEventListener('change', function (event) {
        if (!event.target.closest('#editorBuildingBlocksPanel')) buildingBlocksPanel?.invalidate();
    });
    function el(id) { return id.startsWith('editorLens') ? document.getElementById(id) : root.querySelector('#' + id); }
    function t(key) { return window.TaxonomyI18n.t.apply(null, arguments); }
    function short(commit) { return commit ? commit.substring(0, 12) : t('editor.emptyBranch'); }
    function context() { return view.document.context; }
    function workspaceId(scope) {
        return scope.workspaceId !== undefined ? (scope.workspaceId ?? '')
            : scope.workspaceScopeKey === '__shared__' ? '' : scope.workspaceScopeKey;
    }
    function preserveWorkspacePin(confirmed, origin) {
        // Server contexts retain the legacy display key. Keep the verified
        // transport identity without adding it to the command JSON.
        if (confirmed?.workspaceId === undefined && origin?.workspaceId === '__shared__'
                && confirmed?.workspaceScopeKey === '__shared__'
                && (origin.repositoryId == null || confirmed.repositoryId === origin.repositoryId)
                && (origin.branch == null || confirmed.branch === origin.branch)) {
            Object.defineProperty(confirmed, 'workspaceId', {value:origin.workspaceId});
        }
        return confirmed;
    }
    var admbwUrl = null, admbwRequest = null, admbwScope = null;
    var admbwChecked = false, admbwNativeRequest = null, checkedBasis = null, checkedRoot = null;
    function renderAdmbwExport() {
        var options = el('editorAdmbwOptions');
        options.hidden = !active || loading || !view || view.document.source !== 'GIT_CHECKPOINT' || !context().commit;
        var projectCode = el('editorAdmbwProjectCode').value.trim();
        var link = el('editorAdmbw');
        link.hidden = options.hidden || !/^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$/.test(projectCode);
        var url = link.hidden ? null : api.admbwUrl(context(), projectCode, el('editorAdmbwView').value);
        if (url !== admbwUrl) {
            if (el('editorAdmbwWholeCheckpoint').disabled) el('editorAdmbwWholeCheckpoint').checked = false;
            el('editorAdmbwWholeCheckpoint').disabled = false;
            admbwUrl = url; checkedBasis = checkedRoot = null;
            admbwRequest = null;
            el('editorAdmbwResult').hidden = true;
            admbwChecked = false;
            if (admbwNativeRequest) admbwNativeRequest.abort();
            admbwNativeRequest = null;
            el('editorAdmbwQeaBasis').value = '';
            el('editorAdmbwRootGuid').value = '';
            el('editorAdmbwQeaStatus').hidden = true;
        }
        if (link.hidden) link.removeAttribute('href');
        else link.href = url;
        el('editorAdmbwInspect').disabled = link.hidden || admbwRequest !== null || admbwNativeRequest !== null;
        el('editorAdmbwNativeOptions').hidden = !admbwChecked;
        var basisInput = el('editorAdmbwQeaBasis'), rootInput = el('editorAdmbwRootGuid');
        basisInput.disabled = rootInput.disabled = admbwNativeRequest !== null;
        var basis = basisInput.files?.[0], rootGuid = rootInput.value.trim();
        el('editorAdmbwPreflight').disabled = !admbwChecked || admbwNativeRequest !== null || !basis
            || basis.size === 0 || basis.size > 32 * 1024 * 1024
            || !/^\{[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\}$/i.test(rootGuid);
        el('editorAdmbwQeaDownload').disabled = el('editorAdmbwPreflight').disabled || checkedBasis !== basis || checkedRoot !== rootGuid;
    }
    el('editorAdmbwProjectCode').addEventListener('input', renderAdmbwExport);
    el('editorAdmbwView').addEventListener('change', renderAdmbwExport);
    el('editorAdmbwInspect').addEventListener('click', async function () {
        if (!admbwUrl || admbwRequest || admbwNativeRequest) return;
        var request = admbwRequest = {};
        admbwChecked = false;
        renderAdmbwExport();
        var result = el('editorAdmbwResult');
        try {
            var response = await api.admbwAssessment(context(), el('editorAdmbwProjectCode').value.trim(), el('editorAdmbwView').value);
            if (admbwRequest !== request) return;
            result.replaceChildren();
            result.append(window.TaxonomyAdmbwCoverage.render(response.assessment.coverage, t, selectElement));
            var views = [response.assessment.capabilityToService, response.assessment.requirementDerivation];
            var qeaIssues = response.qeaIssues || [];
            if (response.assessment.requireCompleteCoverage) {
                el('editorAdmbwWholeCheckpoint').checked = true;
                el('editorAdmbwWholeCheckpoint').disabled = true;
            }
            admbwChecked = !!response.assessment.coverage && qeaIssues.length === 0
                && views.every(function (reportView) { return reportView.status === 'REVIEW_REQUIRED'; });
            views.forEach(function (reportView) {
                var title = document.createElement('h3');
                title.textContent = reportView.name + ' · ' + t('editor.admbw.status.' + reportView.status);
                var list = document.createElement('ul');
                reportView.issues.map(function (issue) { return [issue.code, issue.object, issue.detail].filter(Boolean).join(' · '); })
                    .concat(reportView.requiredReviews).forEach(function (detail) {
                        var item = document.createElement('li'); item.textContent = window.TaxonomyAdmbwCoverage.message(detail, t); list.append(item);
                    });
                result.append(title, list);
            });
            qeaIssues.forEach(function (issue) {
                var item = document.createElement('p');
                var key = 'editor.problem.' + issue.code, localized = t(key);
                item.textContent = [issue.code, issue.object, localized === key ? issue.detail : localized].filter(Boolean).join(' · ');
                result.append(item);
            });
            result.hidden = false;
        } catch (error) {
            if (admbwRequest === request) report(error, result);
        } finally {
            if (admbwRequest === request) { admbwRequest = null; renderAdmbwExport(); }
        }
    });
    function invalidateNativeCheck() {
        admbwNativeRequest?.abort(); admbwNativeRequest = null;
        checkedBasis = checkedRoot = null;
        el('editorAdmbwQeaStatus').hidden = true;
        renderAdmbwExport();
    }
    el('editorAdmbwPreflight').addEventListener('click', async function () {
        if (this.disabled) return;
        var ticket = admbwNativeRequest = new AbortController(), status = el('editorAdmbwQeaStatus');
        var basis = el('editorAdmbwQeaBasis').files[0], guid = el('editorAdmbwRootGuid').value.trim();
        checkedBasis = checkedRoot = null;
        renderAdmbwExport();
        status.hidden = false;
        try {
            var result = await api.preflightAdmbw(context(), el('editorAdmbwProjectCode').value.trim(),
                el('editorAdmbwView').value, guid, basis, ticket.signal, el('editorAdmbwWholeCheckpoint').checked);
            if (admbwNativeRequest !== ticket) return;
            checkedBasis = basis; checkedRoot = guid;
            status.textContent = t('editor.prep.preflightReady') + ' · ' + (result.coverage.status || result.coverage);
        } catch (error) { if (admbwNativeRequest === ticket) report(error, status); }
        finally { if (ticket === admbwNativeRequest) { admbwNativeRequest = null; renderAdmbwExport(); } }
    });
    el('editorAdmbwWholeCheckpoint').addEventListener('change', invalidateNativeCheck);
    el('editorAdmbwQeaBasis').addEventListener('change', invalidateNativeCheck);
    el('editorAdmbwRootGuid').addEventListener('input', invalidateNativeCheck);
    el('editorAdmbwQeaDownload').addEventListener('click', async function () {
        if (this.disabled) return;
        var request = admbwNativeRequest = new AbortController();
        var project = el('editorAdmbwProjectCode').value.trim(), status = el('editorAdmbwQeaStatus');
        renderAdmbwExport();
        status.textContent = t('editor.admbw.qeaPreparing');
        status.hidden = false;
        try {
            var blob = await api.admbwQea(context(), project, el('editorAdmbwView').value,
                el('editorAdmbwRootGuid').value.trim(), el('editorAdmbwQeaBasis').files[0], request.signal,
                el('editorAdmbwWholeCheckpoint').checked);
            if (admbwNativeRequest !== request) return;
            var url = URL.createObjectURL(blob), anchor = document.createElement('a');
            anchor.href = url;
            anchor.download = project + '-admbw.qea';
            document.body.appendChild(anchor);
            anchor.click();
            anchor.remove();
            window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
            status.textContent = t('editor.admbw.qeaReady');
        } catch (error) {
            if (admbwNativeRequest === request) report(error, status);
        } finally {
            if (admbwNativeRequest === request) { admbwNativeRequest = null; renderAdmbwExport(); }
        }
    });
    function selectedElement() { return view && view.model.elements.find(function (element) { return element.id === selected; }); }
    function relationId(relation) { return relation.sourceId + ' ' + relation.relationType + ' ' + relation.targetId; }
    function setStatus(message) { el('editorStatus').textContent = message; }
    function report(error, target) {
        var problem = error.responseBody || {};
        var message = problem.code ? t('editor.problem.' + problem.code) : error.message;
        if (!message || message === 'editor.problem.' + problem.code) message = problem.detail || error.message;
        target = target || el('editorError');
        target.textContent = message + (problem.dependencies && problem.dependencies.length ? '\n' + problem.dependencies.join('\n') : '')
            + (problem.currentCommit ? '\n' + short(problem.expectedCommit) + ' → ' + short(problem.currentCommit) : '');
        target.hidden = false;
        target.scrollIntoView({ block: 'nearest' });
    }
    function option(select, value, label) { var item = document.createElement('option'); item.value = value; item.textContent = label || value; select.append(item); }
    function button(label, action, disabled) {
        var node = document.createElement('button'); node.type = 'button'; node.textContent = label;
        node.disabled = Boolean(disabled); node.addEventListener('click', action); return node;
    }
    function scopeFromUrl() {
        var result = {};
        ['repositoryId', 'workspaceId', 'workspaceScopeKey', 'branch'].forEach(function (key) { if (activeSource[key] !== undefined) result[key] = activeSource[key]; });
        if (!result.workspaceScopeKey && activeSource.workspaceId !== undefined) result.workspaceScopeKey = activeSource.workspaceId || '__shared__';
        return result;
    }
    function linkSelection(replace) {
        if (!active || !view) return;
        var url = new URL(location.href);
        ['repositoryId', 'workspaceScopeKey', 'branch'].forEach(function (key) {
            if (context()[key]) url.searchParams.set(key, context()[key]); else url.searchParams.delete(key);
        });
        url.searchParams.set('workspaceId', workspaceId(context()));
        url.searchParams.delete('commit'); url.searchParams.delete('revision');
        if (view.document.source === 'GIT_CHECKPOINT') url.searchParams.set('commit', context().commit);
        else url.searchParams.set('revision', context().revision);
        if (selected) url.searchParams.set('element', selected); else url.searchParams.delete('element');
        if (selectedView) url.searchParams.set('viewId',selectedView); else url.searchParams.delete('viewId');
        url.searchParams.set('layout', layout);
        if (layoutRevision !== null && layoutRevision !== undefined) url.searchParams.set('layoutRevision', layoutRevision);
        else url.searchParams.delete('layoutRevision');
        if (activeSource.adoption === null) url.searchParams.delete('adoption');
        if (replace) history.replaceState(history.state, '', url); else history.pushState(history.state, '', url);
    }
    function permissions() {
        var writable = active && view && view.mayEdit && !busy && !loading;
        el('architectureEditor').setAttribute('aria-busy', String(busy || loading));
        adoptionPanel.setLocked(busy || loading);
        briefPanel?.setEnabled(writable);
        directory?.setEnabled(writable);
        planningPanel.setEnabled(writable);
        preparationPanel?.update(active ? view : null, active && !busy && !loading);
        changeSetPanel?.update(active ? view : null, writable);
        buildingBlocksPanel?.update(active ? view : null, writable);
        focusPanel.setLocked(!active || busy || loading);
        renderAdmbwExport();
        el('editorArrange').disabled = busy || loading || !view;
        el('editorCheckpoint').disabled = !writable;
        el('editorResumeCheckpoint').disabled = busy;
        el('editorRecoverVersion').disabled = busy;
        el('editorNew').disabled = !writable;
        var quick = view?.document.historyTargets || {undo:null, redo:null};
        ['undo', 'redo'].forEach(function (action) {
            var key = action === 'undo' ? 'Undo' : 'Redo';
            var control = el('editorQuick' + key), target = quick[action];
            control.disabled = !writable || !target;
            control.title = target ? t('editor.quickTarget', target.revision, target.rationale) : t('editor.quickUnavailable');
            el('editorQuick' + key + 'Target').textContent = control.title;
        });
        el('editorPackageFields').disabled = !writable;
        el('editorFields').disabled = !writable;
        el('editorJumpToAssignment').disabled = !writable || !selectedElement();
        el('editorRelationFields').disabled = !writable || !selectedElement();
        el('editorDelete').disabled = !writable || !selectedElement();
        el('editorAccept').disabled = busy || !pending || pending !== previewed;
        el('editorCollaborationToggle').disabled = !writable || !view?.collaboration?.mayManage;
    }
    async function load(scope, commit, preserveDraft, preserveBriefDrafts) {
        if (!active) return false;
        var ticket = ++generation;
        loading = true;
        window.TaxonomyArchitectureLifecycle?.beginSelection(scope, commit);
        permissions();
        if (loader) loader.abort();
        loader = new AbortController();
        focusPanel.setLocked(true);
        setStatus(t('editor.loading'));
        el('editorError').hidden = true;
        try {
            if ((view && !sameScope(scope, context())) || /^[a-f0-9]{40}$/i.test(String(commit))) layoutRevision = null;
            var next = await api.load(scope, commit, loader.signal, layout, layoutRevision, selectedView);
            if (ticket !== generation || !active) return false;
            var confirmed = preserveWorkspacePin(next.document.context, scope);
            if (!view || !sameScope(view.document.context, confirmed)) {
                tree.reset();
                directory?.reset();
                el('editorSearch').value = '';
            }
            view = next;
            layout = view.schema.layoutStrategy || 'stable';
            layoutRevision = view.schema.layoutRevision === undefined ? null : view.schema.layoutRevision;
            Object.freeze(view.document.context);
            if (!preserveDraft && !selectedElement()) selected = null;
            render(preserveDraft, preserveBriefDrafts);
            linkSelection(true);
            return true;
        } catch (error) {
            if (ticket === generation) { report(error); view = null; window.TaxonomyArchitectureLifecycle?.failedSelection(error); focusPanel.setContext(null, false); permissions(); }
            return false;
        } finally {
            if (ticket === generation) { loading = false; permissions(); }
        }
    }
    function publishContext() {
        if (!active || !view) return;
        var c = context();
        adoptionPanel.update(view);
        window.TaxonomyArchitectureWorkflow?.showEditor(c,adoptionPanel.getSource());
        var contextLabel = view.document.source === 'GIT_CHECKPOINT' ? t('editor.selectedVersion', short(c.commit))
            : t('editor.revision', c.revision) + ' · ' + t('editor.lastCheckpoint', short(c.commit));
        window.TaxonomyAppChrome?.updateContext({architecture:{repositoryId:c.repositoryId, workspaceId:workspaceId(c), workspaceScopeKey:c.workspaceScopeKey, branch:c.branch, modelStand:contextLabel,commit:c.commit,revision:c.revision}, editable:Boolean(view.mayEdit), source:adoptionPanel.getSource()}, 'working');
        el('editorContext').hidden = Boolean(window.TaxonomyAppChrome);
        el('editorContext').textContent = c.repositoryId + ' / ' + c.workspaceScopeKey + ' / ' + c.branch + ' · ' + contextLabel + ' · ' + c.actor;
        // The overview must capture the identity just published by this editor.
        // Later source changes still invalidate its canonical request context.
        window.TaxonomyArchitectureLifecycle?.observe(view.document, view.mayEdit);
    }
    function render(preserveDraft, preserveBriefDrafts) {
        if (responsibilityDisplay) {
            displayedAssignments = null;
            var controls = el('editorResponsibilityControl');
            if (!controls.firstChild) controls.append(responsibilityDisplay.control(true));
        }
        directory?.render(view.model.organizations || [], view.mayEdit, preserveDraft);
        renderPackages(preserveDraft);
        briefPanel?.render(view, preserveDraft, preserveBriefDrafts);
        planningPanel.render(view, preserveDraft);
        var c = context();
        publishContext();
        var state = view.document.projectionState;
        setStatus(t('editor.projection.' + state));
        el('editorMode').textContent = view.mayEdit ? t(c.writeMode === 'SHARED_WORKSPACE' ? 'editor.collaboration.writable' : 'editor.writable') : t('editor.readOnly');
        renderCollaboration();
        el('editorWorkspace').hidden = c.writeMode !== 'READ_ONLY' || state === 'HISTORICAL';
        el('editorRebuild').hidden = !view.mayEdit || state === 'READY';
        el('editorResumeCheckpoint').hidden = state !== 'CHECKPOINT_PENDING';
        el('editorRecoverVersion').hidden = state !== 'VERSION_CHANGED';
        ['Svg', 'Pdf', 'Vsdx'].forEach(function (format) {
            var link = el('editor' + format); link.hidden = !view.model.elements.length;
            if (!link.hidden) link.href = api.exportUrl(c, format.toLowerCase(), view.document.source, layout, layoutRevision, selectedView);
        });
        var admbwView = el('editorAdmbwView');
        var scope = [c.repositoryId, c.workspaceScopeKey, c.branch, c.commit, selectedView].join('\0');
        var admbwSelection = scope === admbwScope ? admbwView.value : selectedView;
        admbwScope = scope;
        admbwView.replaceChildren();
        option(admbwView, '', t('editor.admbw.allElements'));
        (view.model.views || []).forEach(function (item) { option(admbwView, item.id, item.title || item.id); });
        admbwView.value = admbwSelection || '';
        if (!preserveDraft) {
            el('editorAdmbwType').replaceChildren();
            option(el('editorAdmbwType'), '', t('editor.admbw.unassigned'));
            var admbwProperty = view.schema.properties && view.schema.properties['x-admbw-type'];
            (admbwProperty ? admbwProperty.values : []).forEach(function (type) { option(el('editorAdmbwType'), type); });
            el('editorType').replaceChildren();
            view.schema.elementTypes.forEach(function (type) { option(el('editorType'), type, t('editor.type.' + type)); });
            el('editorRelationType').replaceChildren();
            view.schema.relationTypes.forEach(function (type) { option(el('editorRelationType'), type); });
            el('editorRelationStatus').replaceChildren();
            view.schema.relationStatuses.forEach(function (status) { option(el('editorRelationStatus'), status, t('editor.status.' + status)); });
            el('editorRelationStatus').value = 'proposed';
            renderForm();
        }
        el('editorDsl').value = view.document.dsl;
        renderTree(); renderRelations(); renderHistory(); renderVersions();
        renderer.render(view.scene, selected, view.schema.typeRoots);
        el('editorLayout').value = layout;
        focusPanel.setContext(c, view.mayEdit && state === 'READY' && view.document.source === 'WORKSPACE_REVISION');
        focusPanel.select(selected);
        permissions();
        if (!preserveDraft) draftBaseline = draftValue();
        document.dispatchEvent(new CustomEvent('taxonomy:architecture-diagram-updated'));
    }
    function renderCollaboration() {
        var sharing = view.collaboration;
        el('editorCollaboration').hidden = !sharing || (!sharing.enabled && !sharing.mayManage);
        el('editorCollaborationToggle').hidden = !sharing?.mayManage;
        el('editorCollaborationToggle').textContent = t(sharing?.enabled ? 'editor.collaboration.disable' : 'editor.collaboration.enable');
        el('editorCollaborationState').textContent = t(sharing?.enabled ? 'editor.collaboration.shared' : 'editor.collaboration.private');
        el('editorCollaborationLinkLabel').hidden = !sharing?.enabled;
        el('editorCollaborationLink').hidden = !sharing?.enabled;
        if (!sharing?.enabled) return;
        var url = new URL(location.pathname, location.origin), c = context();
        var language = new URLSearchParams(location.search).get('lang');
        if (language) url.searchParams.set('lang',language);
        ['repositoryId','workspaceScopeKey','branch'].forEach(function (key) { url.searchParams.set(key,c[key]); });
        url.searchParams.set('workspaceId',workspaceId(c));
        url.searchParams.set('architectureSource','working');
        url.hash = 'architecture';
        el('editorCollaborationLink').value = url.href;
    }
    function renderTree() {
        if (responsibilityDisplay?.enabled() && !displayedAssignments) {
            displayedAssignments = responsibilityDisplay.fromEditor(view);
        }
        tree.render({elements: view.model.elements, hierarchy: view.hierarchy, displayTitles: view.displayTitles,
            selected: selected, query: el('editorSearch').value,
            assignments: responsibilityDisplay?.enabled() ? displayedAssignments : null});
    }
    function renderResponsibility(item) {
        var picker = el('editorOrganization');
        var fields = item?.extensions || {};
        var assigned = fields['x-responsible-organization-id'];
        var legacy = fields['x-responsible-organization'];
        var units = view.model.organizations || [];
        picker.replaceChildren();
        option(picker, '', t('editor.inheritOrganization'));
        var choices = directory?.choices() || units.map(function (unit) { return {id: unit.id, label: unit.title}; });
        choices.forEach(function (row) { option(picker, row.id, row.label); });
        if (!assigned && legacy) option(picker, legacyOption, t('editor.legacyOrganization', legacy));
        picker.value = assigned || (legacy ? legacyOption : '');
        formBaseline.editorOrganization = picker.value;
        var effective = item && Object.hasOwn(view.hierarchy || {}, item.id) ? view.hierarchy[item.id] : null;
        var origin = effective && view.model.elements.find(function (e) { return e.id === effective.sourceElementId; });
        var organization = effective && choices.find(function (row) { return row.id === effective.organizationId; });
        var label = effective?.capturedName || organization?.label || effective?.legacyOrganization;
        el('editorResponsibilitySource').textContent = label && effective?.sourceElementId
            ? (origin?.id === item.id && (assigned || legacy) ? t('editor.organizationDirect', label)
                : label + ' · ' + t('responsibility.source', effective.sourceElementId))
            : t('editor.organizationUnassigned');
    }
    function renderForm() {
        var item = selectedElement();
        formBaseline = {};
        el('editorSelection').textContent = item ? item.id : t('editor.newDraft');
        renderCatalogueEntry(item);
        el('editorType').value = item ? item.type : view.schema.elementTypes[0];
        Object.keys(fieldMap).forEach(function (key) {
            var value = item && (key.startsWith('x-') ? item.extensions[key] : item[key]);
            el(fieldMap[key]).value = value || (key === 'x-editor-status' ? 'draft' : '');
            formBaseline[key] = el(fieldMap[key]).value;
        });
        renderResponsibility(item);
        var parent = item && view.scene.nodes.find(function (node) { return node.id === item.id; });
        el('editorParent').value = parent && parent.parentId || '';
        el('editorDraft').hidden = true;
    }
    function renderCatalogueEntry(item) {
        var details = el('editorCatalogue');
        if (!details) return;
        var texts = view.catalogueTexts || {};
        var source = item && Object.hasOwn(texts, item.id) ? texts[item.id] : null;
        details.hidden = !source;
        el('editorCatalogueTitle').textContent = source?.title || '';
        el('editorCatalogueOriginal').textContent = source?.originalTitle ? ' (' + source.originalTitle + ')' : '';
        var description = el('editorCatalogueDescription');
        description.textContent = source?.description || '';
        description.lang = source?.descriptionLanguage || '';
    }
    function selectElement(id, fromHistory) {
        if (!active || busy || loading || !view) return false;
        if (!fromHistory && id === selected) return true;
        if (!fromHistory && hasDraft() && !window.confirm(t('architecture.workspace.discardDraft'))) return false;
        selected = id; clearPending();
        renderForm(); renderRelations(); permissions();
        renderer.select(selected);
        focusPanel.select(selected);
        renderTree();
        var offset = view.document.dsl.indexOf('element ' + selected + ' type ');
        if (offset >= 0) el('editorDsl').setSelectionRange(offset, view.document.dsl.indexOf('\n}', offset) + 2);
        if (!fromHistory) linkSelection(false);
        setStatus(selected ? t('editor.selected', selected) : t('editor.newDraft'));
        draftBaseline = draftValue();
        return true;
    }
    function selectRelation(edge) {
        var sameElement = edge.sourceId === selected;
        if (sameElement && hasDraft() && !window.confirm(t('architecture.workspace.discardDraft'))) return;
        if (!selectElement(edge.sourceId, sameElement)) return;
        el('editorRelationTarget').value = edge.targetId;
        el('editorRelationType').value = edge.relationType;
        var relation = view.model.relations.find(function (item) { return relationId(item) === edge.id; });
        el('editorRelationStatus').value = relation && relation.status || 'proposed';
        renderRelationTargets();
        el('editorRelationType').focus();
        draftBaseline = draftValue();
    }
    var relationTargets = document.createElement('datalist');
    relationTargets.id = 'editorLegalRelationTargets';
    el('editorRelationForm').append(relationTargets);
    el('editorRelationTarget').setAttribute('list', relationTargets.id);

    function taxonomyRoot(type) {
        var roots = view.schema.typeRoots || {};
        return Object.prototype.hasOwnProperty.call(roots, type) ? roots[type]
            : Object.values(roots).includes(type) ? type : null;
    }
    function selectedRelationDomain(type) {
        var source = selectedElement();
        var rootType = source && taxonomyRoot(source.type);
        var declaration = view && view.schema.relationDomains && view.schema.relationDomains[type];
        return declaration && (declaration.sourceDomains && declaration.sourceDomains[rootType] || declaration.defaultDomain)
            || {state:'FORBIDDEN', roots:[]};
    }
    function legalRelationTargets() {
        var domain = selectedRelationDomain(el('editorRelationType').value);
        if (!selectedElement() || domain.state === 'FORBIDDEN') return [];
        return view.model.elements.filter(function (target) {
            return domain.state === 'UNRESTRICTED' || domain.state === 'RESTRICTED'
                && Array.isArray(domain.roots) && domain.roots.includes(taxonomyRoot(target.type));
        });
    }
    function validateRelationTarget() {
        var target = el('editorRelationTarget');
        var valid = legalRelationTargets().some(function (element) { return element.id === target.value.trim(); });
        target.setCustomValidity(valid ? '' : t('editor.relation.invalidTarget'));
        return valid;
    }
    function renderRelationTargets() {
        relationTargets.replaceChildren();
        legalRelationTargets().forEach(function (target) { option(relationTargets, target.id,
            Object.hasOwn(view.displayTitles || {}, target.id) ? view.displayTitles[target.id] : target.title || target.id); });
        validateRelationTarget();
    }
    function renderRelationChoices() {
        var input = el('editorRelationType'), chosen = input.value;
        input.replaceChildren();
        if (selectedElement()) (view.schema.relationTypes || []).filter(function (type) {
            return ['RESTRICTED','UNRESTRICTED'].includes(selectedRelationDomain(type).state);
        }).forEach(function (type) { option(input, type); });
        if (Array.from(input.children).some(function (item) { return item.value === chosen; })) input.value = chosen;
        renderRelationTargets();
    }
    el('editorRelationType').addEventListener('change', renderRelationTargets);
    el('editorRelationTarget').addEventListener('input', validateRelationTarget);

    function renderRelations() {
        var list = el('editorRelations'); list.replaceChildren();
        view.model.relations.filter(function (relation) { return relation.sourceId === selected || relation.targetId === selected; }).slice(0, 50).forEach(function (relation) {
            var row = document.createElement('li'); row.append(document.createTextNode(relationId(relation) + ' · ' + (relation.status || 'proposed') + ' '));
            row.append(button(t('editor.select'), function () { selectRelation({ id: relationId(relation), sourceId: relation.sourceId, targetId: relation.targetId, relationType: relation.relationType }); }));
            row.append(button(t('editor.delete'), function () { stage(Object.assign({ kind: 'DELETE_RELATION' }, relationPayload(relation))); }, !view.mayEdit));
            list.append(row);
        });
        var evidence = view.model.evidence.filter(function (item) { return item.forRelationSource === selected || item.forRelationTarget === selected; });
        var item = selectedElement();
        var relationEvidence = view.model.relations.filter(function (r) { return (r.sourceId === selected || r.targetId === selected) && r.provenance; })
            .map(function (r) { return { relation: relationId(r), provenance: r.provenance, details: r.extensions }; });
        el('editorEvidence').textContent = JSON.stringify({ taxonomy: item && item.taxonomy, extensions: item && item.extensions,
            evidence: evidence, relations: relationEvidence }, null, 2);
        renderRelationChoices();
    }
    function renderPackages(preserveDraft) {
        var packages = view.model.packages || [], chosen = el('editorPackage').value,
            parent = el('editorPackageParent').value;
        el('editorPackage').replaceChildren(); option(el('editorPackage'), '', t('editor.packageNew'));
        el('editorPackageParent').replaceChildren(); option(el('editorPackageParent'), '', t('editor.packageRoot'));
        el('editorPackages').replaceChildren();
        packages.forEach(function (pkg) {
            option(el('editorPackage'), pkg.id, pkg.title + ' · ' + pkg.id);
            option(el('editorPackageParent'), pkg.id, pkg.title + ' · ' + pkg.id);
            var row = document.createElement('li');
            row.textContent = pkg.title + ' · ' + pkg.id + ' → ' + (pkg.parentId || t('editor.packageRoot')) + ' [' + pkg.position + ']';
            el('editorPackages').append(row);
        });
        if (preserveDraft) {
            // Keep stale identities visible: a concurrent deletion must not turn an update into a new package.
            if (chosen && !packages.some(function (p) { return p.id === chosen; }))
                option(el('editorPackage'), chosen, t('editor.packageUnavailable', chosen));
            if (parent && !packages.some(function (p) { return p.id === parent; }))
                option(el('editorPackageParent'), parent, t('editor.packageUnavailable', parent));
            el('editorPackage').value = chosen;
            el('editorPackageParent').value = parent;
        } else {
            el('editorPackage').value = packages.some(function (p) { return p.id === chosen; }) ? chosen : '';
            fillPackage();
        }
    }
    function fillPackage() {
        var pkg = (view.model.packages || []).find(function (p) { return p.id === el('editorPackage').value; });
        el('editorPackageTitle').value = pkg ? pkg.title : '';
        el('editorPackageDescription').value = pkg ? pkg.description || '' : '';
        el('editorPackageParent').value = pkg ? pkg.parentId : '';
        el('editorPackagePosition').value = pkg ? pkg.position : 0;
    }
    function packagePlacement(kind, id, detach) {
        if (!id) return;
        var members = (view.model.packages || []).map(function (p) { return { kind: 'PACKAGE', memberId: p.id, parentPackageId: p.parentId, position: p.position }; });
        view.model.elements.filter(function (e) { return e.packageId !== null && e.packageId !== undefined; }).forEach(function (e) {
            members.push({ kind: 'ELEMENT', memberId: e.id, parentPackageId: e.packageId, position: e.packagePosition });
        });
        var old = members.find(function (p) { return p.kind === kind && p.memberId === id; });
        var parent = detach ? null : el('editorPackageParent').value;
        var scopes = new Set(); if (old) scopes.add(old.parentPackageId); if (parent !== null) scopes.add(parent);
        var finalState = [];
        scopes.forEach(function (scope) {
            var siblings = members.filter(function (p) { return p.parentPackageId === scope && !(p.kind === kind && p.memberId === id); }).sort(function (a, b) { return a.position - b.position; });
            if (scope === parent) siblings.splice(Math.min(Number(el('editorPackagePosition').value), siblings.length), 0, { kind: kind, memberId: id, parentPackageId: parent });
            siblings.forEach(function (p, position) { finalState.push(Object.assign({}, p, { position: position })); });
        });
        if (detach) finalState.push({ kind: kind, memberId: id, parentPackageId: null, position: -1 });
        stage({ kind: 'SET_PACKAGE_PLACEMENTS', placements: finalState, completeParentScopes: Array.from(scopes) });
    }
    function renderHistory() {
        var historyList = el('editorHistory'); historyList.replaceChildren();
        view.document.history.forEach(function (entry) {
            var row = document.createElement('li');
            row.append(document.createTextNode(t('editor.revision', entry.revision) + ' · ' + entry.kind + ' · ' + entry.actor + ' · ' + entry.occurredAt + ' — ' + entry.rationale + ' '));
            row.append(button(t(entry.kind === 'UNDO' ? 'editor.redo' : 'editor.undo'), function () {
                stage({ kind: entry.kind === 'UNDO' ? 'REDO' : 'UNDO', targetOperationId: entry.operationId });
            }, !view.mayEdit || entry.actor !== context().actor));
            historyList.append(row);
        });
    }
    function relationPayload(relation) { return { sourceId: relation.sourceId, relationType: relation.relationType, targetId: relation.targetId }; }
    function renderVersions() {
        var list = el('editorVersions'); list.replaceChildren();
        view.document.versions.forEach(function (version) {
            var row = document.createElement('li');
            var url = new URL(location.href);
            url.searchParams.delete('revision'); url.searchParams.delete('layoutRevision'); url.searchParams.delete('viewId'); url.searchParams.set('commit', version.commitId);
            var link = document.createElement('a'); link.href = url.href;
            link.textContent = short(version.commitId) + ' · ' + version.author + ' · ' + version.message.split('\n')[0];
            row.append(link); list.append(row);
        });
    }
    function metadata(causation, correlation) {
        var id = crypto.randomUUID();
        return { commandId: id, correlationId: correlation || id,
            causationId: causation || id, rationale: el('editorRationale').value };
    }
    function sameScope(a, b) {
        return a && b && workspaceId(a) === workspaceId(b)
            && ['repositoryId', 'workspaceScopeKey', 'branch'].every(function (key) { return a[key] === b[key]; });
    }
    function canUndoFocus(item) {
        return view && view.mayEdit && view.document.source === 'WORKSPACE_REVISION' && !item.undone
            && item.accepted && sameScope(item.accepted.context, context()) && item.accepted.context.actor === context().actor;
    }
    function currentFocusCandidate(item) {
        return view && view.mayEdit && view.document.source === 'WORKSPACE_REVISION' && !item.stale && !item.accepted
            && sameScope(item.context, context())
            && ['actor', 'writeMode', 'revision', 'commit'].every(function (pin) { return item.context[pin] === context()[pin]; });
    }
    function focusElementNames() {
        var titles = view?.displayTitles || {};
        return new Map((view?.model.elements || []).map(function (element) {
            return [element.id, Object.hasOwn(titles, element.id) ? titles[element.id] : element.title];
        }));
    }
    function acceptFocus(item) { return acceptFocusSelection([item]); }
    function acceptFocusSelection(items) {
        if (!items.length || items.length > 32 || !items.every(currentFocusCandidate)) return;
        var relations = items.map(function (item) {
            return Object.assign(relationPayload(item), { properties: Object.assign({}, item.properties) });
        });
        var item = items[0];
        var intent = items.length > 1 ? { kind: 'CREATE_RELATIONS', relations: relations }
            : Object.assign({ kind: 'CREATE_RELATION', status: 'accepted' }, relations[0]);
        var rationale = items.length > 1 ? t('relationshipReview.auditSelected', items.length)
            : t('editor.lens.audit', item.sourceId, item.relationType, item.targetId).substring(0, 1000);
        return stage(intent, null, rationale, { items: items.map(function (value) { return Object.assign({}, value); }), undo: false });
    }
    function undoFocus(item) {
        if (!canUndoFocus(item)) return;
        var items = item.acceptedItems || [item];
        var rationale = items.length > 1 ? t('relationshipReview.undoSelected', items.length)
            : t('editor.lens.undoAudit', item.sourceId, item.relationType, item.targetId).substring(0, 1000);
        return stage({ kind: 'UNDO', targetOperationId: item.accepted.operationId }, null, rationale, { items: items, undo: true });
    }
    function clearPending() {
        pending = null;
        pendingReview = null;
        previewed = null;
    }
    async function stage(intent, rationaleInput, generatedRationale, review) {
        if (busy || loading || dialog.open || !view || !view.mayEdit) return;
        rationaleInput = rationaleInput || el('editorRationale');
        if (!generatedRationale && !rationaleInput.reportValidity()) return;
        var audit = metadata(); audit.rationale = generatedRationale || rationaleInput.value;
        pendingReview = review || null;
        pending = Object.assign({}, intent, { context: context(), metadata: audit });
        await previewPending();
    }
    async function handleStalePreview(error, command, review) {
        previewed = null;
        if (!dialog.open) dialog.showModal();
        report(error, el('editorPreviewError'));
        if (!review) { el('editorReapply').hidden = false; return; }
        // The relationship evidence belongs to the captured revision. A new review must use fresh evidence.
        clearPending();
        el('editorChanges').replaceChildren();
        await load(command.context, null, true);
    }
    function renderFocusPreview(review, container) {
        var names = focusElementNames();
        var list = document.createElement('ul'); list.className = 'editor-focus-preview';
        review.items.forEach(function (item) {
            var row = document.createElement('li');
            var title = document.createElement('strong');
            title.textContent = window.ArchitectureFocusPanel.relationLabel?.(item, function (_, id) { return names.get(id) || id; }, t)
                || (names.get(item.sourceId) || item.sourceId) + ' — ' + item.relationType + ' → ' + (names.get(item.targetId) || item.targetId);
            row.append(title);
            if (item.rationale) {
                var reason = document.createElement('p'); reason.textContent = item.rationale; row.append(reason);
            }
            if (!review.undo && item.evidence?.length) {
                var evidence = document.createElement('details');
                var heading = document.createElement('summary'); heading.textContent = t('relationshipReview.evidence');
                evidence.append(heading);
                item.evidence.forEach(function (excerpt) {
                    var quote = document.createElement('blockquote');
                    quote.textContent = (names.get(excerpt.elementId) || excerpt.elementId) + ' · ' + excerpt.quote;
                    evidence.append(quote);
                });
                row.append(evidence);
            }
            list.append(row);
        });
        container.append(list);
    }
    async function previewPending() {
        var ticket = generation, command = pending, review = pendingReview;
        previewed = null;
        busy = true; permissions();
        el('editorPreviewError').textContent = ''; el('editorReapply').hidden = true;
        el('editorChanges').replaceChildren();
        el('editorPreviewContext').textContent = '';
        var reviewAction = review && (review.undo ? (review.items.length > 1 ? 'relationshipReview.undoSelected' : 'relationshipReview.undoRelation')
            : review.items.length > 1 ? 'relationshipReview.acceptSelected' : 'relationshipReview.acceptRelation');
        el('editorAccept').textContent = reviewAction ? t(reviewAction, review.items.length) : t('editor.accept');
        try {
            var preview = await api.preview(command);
            if (ticket !== generation || pending !== command) return;
            var revision = t('editor.revision', preview.context.revision);
            var contextText = context().repositoryId + ' / ' + context().workspaceScopeKey + ' / ' + context().branch;
            var changes = el('editorChanges');
            el('editorPreviewContext').textContent = review ? t('relationshipReview.previewContext', context().branch, revision)
                : contextText + ' · ' + revision + ' · ' + command.metadata.rationale;
            if (review && preview.change.changes.length) {
                renderFocusPreview(review, changes);
                var details = document.createElement('details');
                var summary = document.createElement('summary'); summary.textContent = t('relationshipReview.technicalChanges');
                var provenance = document.createElement('p'); provenance.textContent = contextText;
                details.append(summary, provenance); changes.append(details); changes = details;
            }
            preview.change.changes.forEach(function (change) {
                var title = document.createElement('h3'); title.textContent = change.id;
                var diff = document.createElement('div'); diff.className = 'editor-diff';
                [change.before, change.after].forEach(function (text, index) {
                    var part = document.createElement('div');
                    var label = document.createElement('p'); label.textContent = t(index === 0 ? 'editor.before' : 'editor.after');
                    var pre = document.createElement('pre'); pre.textContent = text || t('editor.absent'); part.append(label, pre); diff.append(part);
                });
                changes.append(title, diff);
            });
            if (!dialog.open) dialog.showModal();
            if (preview.change.changes.length) previewed = command;
            else { clearPending(); el('editorPreviewError').textContent = t('editor.problem.NO_CHANGE'); }
        } catch (error) {
            if (ticket !== generation || pending !== command) return;
            if (error.status === 412) await handleStalePreview(error, command, review);
            else {
                if (review && !dialog.open) dialog.showModal();
                report(error, dialog.open ? el('editorPreviewError') : el('editorError'));
                clearPending();
            }
        } finally {
            busy = false; permissions();
            if (dialog.open) {
                el(!el('editorReapply').hidden ? 'editorReapply' : previewed ? 'editorAccept' : 'editorCancel').focus();
            }
        }
    }
    el('editorForm').addEventListener('submit', function (event) {
        event.preventDefault();
        // Preserve the target of an unsaved update even when a collaborator deleted it.
        // The command boundary reports NOT_FOUND; it must never silently become CREATE.
        var existing = selected !== null;
        var properties = {};
        Object.keys(fieldMap).forEach(function (key) {
            var value = el(fieldMap[key]).value;
            // Track user edits to the form, including explicit clearing; displayed defaults are not semantic changes.
            if (existing ? value !== formBaseline[key] : value !== '' || key === 'title') properties[key] = value;
        });
        var organization = el('editorOrganization').value;
        if (organization !== formBaseline.editorOrganization && organization !== legacyOption) {
            properties['x-responsible-organization-id'] = organization;
            if (selectedElement()?.extensions?.['x-responsible-organization']) properties['x-responsible-organization'] = '';
        }
        stage({ kind: existing ? 'UPDATE_ELEMENT' : 'CREATE_ELEMENT', id: selected, type: el('editorType').value, properties: properties });
    });
    el('editorForm').addEventListener('input', function () { el('editorDraft').hidden = false; clearPending(); });
    el('editorRelationForm').addEventListener('submit', function (event) {
        event.preventDefault();
        if (el('editorRelationFields').disabled || !validateRelationTarget()) { el('editorRelationTarget').reportValidity(); return; }
        var relation = { sourceId: selected, relationType: el('editorRelationType').value, targetId: el('editorRelationTarget').value.trim() };
        var exists = view.model.relations.some(function (item) { return relationId(item) === relationId(relation); });
        stage(Object.assign({ kind: exists ? 'UPDATE_RELATION' : 'CREATE_RELATION', status: el('editorRelationStatus').value }, relation));
    });
    el('editorDelete').onclick = function () { stage({ kind: 'DELETE_ELEMENT', id: selected }); };
    el('editorPackage').onchange = fillPackage;
    el('editorSavePackage').onclick = function () { stage({ kind: el('editorPackage').value ? 'UPDATE_PACKAGE' : 'CREATE_PACKAGE', id: el('editorPackage').value,
        properties: { title: el('editorPackageTitle').value, description: el('editorPackageDescription').value } }); };
    el('editorDeletePackage').onclick = function () { if (el('editorPackage').value) stage({ kind: 'DELETE_PACKAGE', id: el('editorPackage').value }); };
    el('editorMovePackage').onclick = function () { packagePlacement('PACKAGE', el('editorPackage').value, false); };
    el('editorPlaceElement').onclick = function () { packagePlacement('ELEMENT', selected, false); };
    el('editorDetachElement').onclick = function () { packagePlacement('ELEMENT', selected, true); };
    el('editorMove').onclick = function () { stage({ kind: 'MOVE_ELEMENT', id: selected, parentId: el('editorParent').value.trim() || null }); };
    el('editorDiscard').onclick = function () { clearPending(); renderForm(); };
    el('editorNew').onclick = function () { selectElement(null); el('editorTitle').focus(); };
    function quickInverse(action) {
        if (busy || loading || !view || !view.mayEdit) return;
        var target = view.document.historyTargets?.[action];
        if (!target || (hasDraft() && !window.confirm(t('editor.quickDiscardDraft')))) return;
        stage({kind: action === 'undo' ? 'UNDO' : 'REDO', targetOperationId: target.operationId}, null,
            t(action === 'undo' ? 'editor.quickUndoReason' : 'editor.quickRedoReason', target.revision));
    }
    el('editorQuickUndo').onclick = function () { quickInverse('undo'); };
    el('editorQuickRedo').onclick = function () { quickInverse('redo'); };
    el('editorJumpToAssignment').onclick = function () { el('editorOrganization').focus(); };
    el('editorSearch').oninput = function () { if (view) renderTree(); };
    el('editorZoomIn').onclick = function () { renderer.zoom(1.4); };
    el('editorZoomOut').onclick = function () { renderer.zoom(1 / 1.4); };
    el('editorFit').onclick = function () { renderer.fit(); };
    el('editorFocus').onclick = function () { renderer.focus(); };
    el('editorUnfocus').onclick = function () { renderer.unfocus(); };
    el('editorArrange').onclick = async function () {
        if (busy || !view) return;
        layout = el('editorLayout').value;
        layoutRevision = layout === 'reduce-crossings' && view.document.source === 'WORKSPACE_REVISION' ? context().revision : null;
        busy = true; permissions();
        try { if (await load(context(), view.document.source === 'GIT_CHECKPOINT' ? context().commit : context().revision, true)) renderer.fit(); }
        finally { busy = false; permissions(); }
    };
    el('editorRefresh').onclick = function () {
        var preserve = view && context().writeMode === 'SHARED_WORKSPACE' && hasDraft();
        if (busy || loading || (!preserve && hasDraft() && !window.confirm(t('editor.refreshDiscardDraft')))) return;
        clearPending();
        load(view ? context() : scopeFromUrl(), null, preserve).then(function (ok) { if (ok) renderer.focus(); });
    };
    el('editorCollaborationToggle').onclick = async function () {
        if (busy || loading || !view?.mayEdit || !view.collaboration?.mayManage) return;
        busy = true; permissions();
        try {
            await api.setSharing(context(), !view.collaboration.enabled);
            clearPending();
            await load(context(),null,hasDraft());
        } catch (error) { report(error); }
        finally { busy = false; permissions(); }
    };
    el('editorCancel').onclick = function () { if (!busy) { clearPending(); dialog.close(); } };
    dialog.addEventListener('cancel', function (event) { if (busy) event.preventDefault(); else clearPending(); });
    el('editorAccept').onclick = async function () {
        if (!dialog.open || !pending || pending !== previewed || busy) return;
        var ticket = generation, acceptedCommand = pending, review = pendingReview;
        busy = true; permissions();
        try {
            var accepted = await api.execute(acceptedCommand);
            if (ticket !== generation) return;
            clearPending(); dialog.close();
            if (selectedView && accepted.change?.changes?.some(function (change) { return change.id === 'view:' + selectedView && change.after == null; })) selectedView = null;
            if (acceptedCommand.kind === 'CREATE_ELEMENT') selected = 'arch-' + acceptedCommand.metadata.commandId;
            var confirmed = preserveWorkspacePin(accepted.context, acceptedCommand.context);
            if (review) {
                review.items.forEach(function (item) {
                    if (review.undo) focusPanel.undone(item.id);
                    else focusPanel.accepted(item.id, accepted, review.items);
                });
            }
            var ok = await load(confirmed, confirmed.revision, Boolean(review));
            if (ok) {
                setStatus(t('editor.accepted', accepted.context.revision) + ' · ' + t('editor.projection.' + accepted.projectionState));
                if (!review) renderer.focus();
            }
        } catch (error) {
            if (ticket !== generation) return;
            if (error.status === 412) await handleStalePreview(error, acceptedCommand, review);
            else report(error, el('editorPreviewError'));
            // Keep this exact identity on ambiguous transport failure; never silently replay with a new ID.
        } finally {
            busy = false; permissions();
            if (dialog.open) el(!el('editorReapply').hidden ? 'editorReapply' : previewed ? 'editorAccept' : 'editorCancel').focus();
            else if (!review) el(view && view.mayEdit ? 'editorTitle' : 'editorRefresh').focus();
        }
    };
    el('editorReapply').onclick = async function () {
        if (!pending || pendingReview || busy || el('editorReapply').hidden) return;
        var original = pending; busy = true; permissions();
        var ok = await load(original.context, null, true);
        busy = false;
        if (!ok) { clearPending(); permissions(); return; }
        // Re-review the frozen intent; neither form may replace its rationale after a conflict.
        var audit = { commandId: crypto.randomUUID(), correlationId: original.metadata.correlationId,
            causationId: original.metadata.commandId, rationale: original.metadata.rationale };
        pending = Object.assign({}, original, { context: context(), metadata: audit });
        await previewPending();
    };
    el('editorCheckpoint').onclick = async function () {
        if (busy || !view || !view.mayEdit || !el('editorRationale').reportValidity()) return;
        if (!pendingCheckpoint) pendingCheckpoint = { context: context(), metadata: metadata() };
        busy = true; permissions();
        try {
            await api.checkpoint(pendingCheckpoint); pendingCheckpoint = null;
            await load(context(), null);
        } catch (error) {
            report(error);
            // Definitive client errors reject this intent. Timeouts, throttling and server/transport
            // failures retain its identity because the result may still need an idempotent retry.
            if (error.status >= 400 && error.status < 500 && error.status !== 408 && error.status !== 429) {
                pendingCheckpoint = null;
            }
        }
        finally { busy = false; permissions(); }
    };
    el('editorResumeCheckpoint').onclick = async function () {
        if (busy) return; busy = true; permissions();
        try { await api.resumeCheckpoint(context()); pendingCheckpoint = null; await load(context(), null); }
        catch (error) { report(error); } finally { busy = false; permissions(); }
    };
    el('editorRecoverVersion').onclick = async function () {
        if (busy) return; busy = true; permissions();
        try { await api.recoverVersion(context()); await load(context(), null); }
        catch (error) { report(error); } finally { busy = false; permissions(); }
    };
    el('editorRebuild').onclick = async function () {
        if (busy || !view) return;
        busy = true; permissions();
        try { await api.rebuild(context()); await load(context(), null); } catch (error) { report(error); }
        finally { busy = false; permissions(); }
    };
    el('editorWorkspace').onclick = async function () {
        if (busy || !view) return;
        busy = true; permissions(); el('editorWorkspace').disabled = true;
        try {
            var workspace = await api.createWorkspace(context());
            selected = null; clearPending();
            await load({ repositoryId: workspace.sourceRepositoryId, workspaceId: workspace.workspaceId,
                workspaceScopeKey: workspace.workspaceId, branch: workspace.currentBranch }, null);
            renderer.fit({ initial: true });
        } catch (error) { report(error); }
        finally { busy = false; permissions(); el('editorWorkspace').disabled = false; }
    };
    document.addEventListener('taxonomy:architecture-stand-requested', function (event) {
        if (!active) return;
        if (dialog.open) dialog.close(); clearPending();
        var selection = event.detail?.selection || {};
        load(event.detail?.context || scopeFromUrl(), selection.commit || selection.revision || null, true);
    });
    function applyLifecycleChange(event) {
        if (!active) { refreshNeeded = true; return; }
        var result = event.detail?.publication || event.detail;
        var resultContext = result?.context;
        if (busy || loading || !view || !resultContext || !sameScope(resultContext, context())
                || view.document.source !== 'WORKSPACE_REVISION' || view.document.projectionState === 'HISTORICAL') return;
        // Accepted lifecycle work advances the editor journal. Keep the unrelated form draft.
        load(resultContext, null, true);
    }
    document.addEventListener('taxonomy:lifecycle-changed', applyLifecycleChange);
    document.addEventListener('taxonomy:architecture-reconciled', applyLifecycleChange);
    function draftValue() {
        return JSON.stringify(Array.from(root.querySelectorAll('#editorForm input, #editorForm select, #editorForm textarea, #editorRelationForm input, #editorRelationForm select, #editorPackageFields input, #editorPackageFields select, #editorPackageFields textarea, #editorPlanningForm input, #editorPlanningForm select, #editorPlanningForm textarea, #editorRationale')).map(function (node) { return [node.id,node.value,node.checked]; }));
    }
    function hasDraft() { return Boolean(view && (directory?.hasDraft() || briefPanel?.hasDraft() || draftBaseline && draftValue() !== draftBaseline)); }
    function getSource() {
        var result = Object.assign({}, activeSource, view ? context() : null, {kind:'working',element:selected,viewId:selectedView,layout:layout,layoutRevision:layoutRevision});
        if (view) {
            result.workspaceId = workspaceId(context());
            if (view.document.source === 'GIT_CHECKPOINT') result.revision = null;
            else result.commit = null;
        }
        return result;
    }
    function sameSelection(source) {
        var current = getSource();
        if (view && view.document.source === 'GIT_CHECKPOINT' && source.commit !== current.commit) return false;
        // An unpinned source requests the current branch head, which can have advanced.
        if (view && !source.commit && String(source.revision ?? '') !== String(current.revision ?? '')) return false;
        if ((source.commit || null) !== (current.commit || null)) return false;
        if ((source.viewId || null) !== (current.viewId || null)) return false;
        var requestedWorkspace = workspaceId(source);
        if (requestedWorkspace !== undefined && requestedWorkspace !== current.workspaceId) return false;
        return ['repositoryId','workspaceScopeKey','branch','commit','revision','viewId','layout','layoutRevision'].every(function (key) {
            return source[key] === undefined || String(source[key] ?? '') === String(current[key] ?? '');
        });
    }
    function canLeave(next, settings) {
        if (busy || dialog.open) { if (dialog.open) dialog.focus(); return false; }
        if (settings?.retain || (sameSelection(next) && (next.element || null) === selected)) return true;
        return (!hasDraft() && !changeSetPanel?.hasDraft() && !buildingBlocksPanel?.hasDraft()) || window.confirm(t('architecture.workspace.discardDraft'));
    }
    async function previewRequestedAdoption() {
        if (activeSource?.adoption !== 'preview' || !adoptionPanel.getSource()) return;
        activeSource.adoption = null;
        linkSelection(true);
        await adoptionPanel.showPreview();
    }
    async function activate(source) {
        active = true;
        renderer.setActive(true);
        var reuse = view && sameSelection(source) && !refreshNeeded;
        activeSource = Object.assign({},source);
        await window.TaxonomyI18n.ready();
        root.querySelectorAll('[data-i18n]').forEach(function (node) { node.textContent = t(node.getAttribute('data-i18n')); });
        if (!active) return false;
        if (reuse) {
            var nextElement = source.element && view.model.elements.some(function (item) { return item.id === source.element; }) ? source.element : null;
            if (nextElement !== selected) selectElement(nextElement, true);
            publishContext(); permissions(); linkSelection(true);
            await previewRequestedAdoption();
            return true;
        }
        selected = source.element || null;
        selectedView = source.viewId || null;
        layout = source.layout || 'stable'; layoutRevision = source.layoutRevision ?? null;
        var ok = await load(scopeFromUrl(),source.commit || source.revision,refreshNeeded && hasDraft());
        refreshNeeded = false;
        if (ok) {
            renderer.fit({initial:true}); if(selected) renderer.focus();
            await previewRequestedAdoption();
        }
        return ok;
    }
    var instance = {activate:activate, suspend:function () {
        active = false; renderer.setActive(false); generation++; loader?.abort(); loading = false; window.TaxonomyArchitectureLifecycle?.suspend?.(); focusPanel.setLocked(true); permissions();
    }, canLeave:canLeave, hasDraft:hasDraft, getSource:getSource, getData:function () { return view; },
        getDiagram:function () { return renderer; }, select:selectElement,restoreUrl:function(){linkSelection(true);},
        openLens:function () {
            window.TaxonomyRelationshipReview?.open('focus');
            var title = el('editorLensTitle'), inspect = el('editorLensInspect');
            title?.scrollIntoView({block:'nearest'});
            (inspect?.disabled === false ? inspect : title)?.focus({preventScroll:true});
        }
    };
    el('editorArchitectureLensAction')?.addEventListener('click', instance.openLens);
    root.__architectureEditor = instance;
    return instance;
    }
    window.TaxonomyArchitectureEditor = Object.freeze({mount:mount});
    // Compatibility for standalone templates; the application workspace mounts lazily.
    if (!document.getElementById('architectureWorkspace') && document.getElementById('architectureEditor')) {
        var standalone = mount(document.body);
        function readSelection() {
            var value = {kind:'working'}, params = new URLSearchParams(location.search);
            // Standalone links accept the same source pins as the application workspace.
            ['repositoryId', 'workspaceId', 'workspaceScopeKey', 'branch', 'projectId', 'requirementId',
                'requirementVersionId', 'snapshotId', 'commit', 'revision', 'element', 'viewId', 'layout', 'layoutRevision',
                'sourceRepositoryId', 'sourceWorkspaceId', 'sourceWorkspaceScopeKey', 'sourceBranch', 'sourceProjectId',
                'sourceRequirementId', 'sourceRequirementVersionId', 'sourceSnapshotId', 'adoption'].forEach(function (key) {
                    if (params.has(key)) value[key] = params.get(key);
                });
            return value;
        }
        standalone.activate(readSelection());
        window.addEventListener('popstate',function () { if (standalone.canLeave(readSelection(),{})) standalone.activate(readSelection()); else standalone.restoreUrl(); });
    }
}());

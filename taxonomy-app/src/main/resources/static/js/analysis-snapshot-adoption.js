/* Deliberate frozen-source handoff. The server owns graph retrieval, preview and mutation. */
window.AnalysisSnapshotAdoption = function (options) {
    'use strict';
    var view = null, pending = null, pendingCheckpoint = null, attempted = null;
    var busy = false, locked = false, generation = 0;
    var compositionOptions = [], compositionSelections = {};
    var selectedViewKey = null, retainedViewId = null, retainedCompositions = null, compositionRestoreError = false;
    var source = window.TaxonomyArchitectureWorkflow?.adoptionSource();
    function el(id) { return document.getElementById(id); }
    function t(key) { return options.t.apply(null, arguments); }
    function setBusy(value) { busy = value; if (options.onBusy) options.onBusy(value); render(); }
    function workspaceId(value) {
        return value.workspaceId !== undefined ? (value.workspaceId ?? '')
            : value.workspaceScopeKey === '__shared__' ? '' : value.workspaceScopeKey;
    }
    function sourceKey(value) {
        return JSON.stringify(['repositoryId','workspaceScopeKey','branch','projectId','requirementId','requirementVersionId','snapshotId']
            .map(function (key) { return value?.[key] == null ? null : String(value[key]); }).concat(value && workspaceId(value)));
    }
    function sameBranch(left, right) {
        return left && right && left.repositoryId === right.repositoryId && left.branch === right.branch
            && left.workspaceScopeKey === right.workspaceScopeKey && workspaceId(left) === workspaceId(right);
    }
    function canAccept(request) { return view?.mayEdit && !busy && !locked && request && (!attempted || attempted === request); }
    function compositionsReady() {
        if (compositionRestoreError) return false;
        // A saved selection needs no new candidate choice. The server revalidates its exact source and bindings.
        if (retainedCompositions !== null) return true;
        var names = new Set();
        return Object.values(compositionSelections).every(function (selection) {
            var option = compositionOptions.find(function (item) { return item.block.digest === selection.digest; });
            if (!option || !/^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$/.test(selection.instanceId) || names.has(selection.instanceId)) return false;
            names.add(selection.instanceId);
            return Object.keys(option.interfaceTargets).every(function (member) {
                return option.interfaceTargets[member].some(function (target) { return target.id === selection.interfaceBindings[member]; });
            }) && new Set(Object.values(selection.interfaceBindings)).size === Object.keys(selection.interfaceBindings).length;
        });
    }
    function compositionChanged() { clearPreview(); render(); }
    function restoreCompositions(item) {
        retainedCompositions = null; retainedViewId = null; compositionRestoreError = false;
        if (!sourceFromView(item)) return;
        var provenance = item.extensions;
        if (!Object.prototype.hasOwnProperty.call(provenance, 'x-analysis-instance-plans')) {
            compositionRestoreError = Object.prototype.hasOwnProperty.call(provenance, 'x-analysis-unresolved-instance-relations');
            return;
        }
        try {
            var encoded = provenance['x-analysis-instance-plans'];
            if (typeof encoded !== 'string' || encoded.length > 8000) throw new Error();
            var plans = JSON.parse(encoded), names = new Set();
            if (!Array.isArray(plans) || !plans.length || plans.length > 3) throw new Error();
            var selections = plans.map(function (plan) {
                if (!plan || typeof plan.digest !== 'string' || !/^[a-f0-9]{64}$/.test(plan.digest)
                    || typeof plan.instanceId !== 'string' || !/^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$/.test(plan.instanceId)
                    || names.has(plan.instanceId) || !plan.interfaceBindings || typeof plan.interfaceBindings !== 'object'
                    || Array.isArray(plan.interfaceBindings)) throw new Error();
                names.add(plan.instanceId);
                var bindings = Object.entries(plan.interfaceBindings), identifiers = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$/;
                if (bindings.length > 8 || new Set(Object.values(plan.interfaceBindings)).size !== bindings.length
                    || bindings.some(function (binding) { return !identifiers.test(binding[0])
                        || typeof binding[1] !== 'string' || !identifiers.test(binding[1]); })) throw new Error();
                return Object.freeze({digest:plan.digest,instanceId:plan.instanceId,
                    interfaceBindings:Object.freeze(Object.assign({},plan.interfaceBindings))});
            });
            retainedCompositions = Object.freeze(selections); retainedViewId = item.id;
        } catch (invalid) { compositionRestoreError = true; }
    }
    function showRetainedCompositions() {
        var container = el('adoptionCompositionOptions'); container.replaceChildren();
        el('adoptionCompositions').hidden = false;
        var message = document.createElement('p');
        message.textContent = t(compositionRestoreError ? 'adoption.compositionUnavailable' : 'adoption.compositionRetained');
        container.append(message);
        (retainedCompositions || []).forEach(function (selection) {
            var row = document.createElement('section'), heading = document.createElement('p'), bindings = document.createElement('pre');
            heading.textContent = t('adoption.instanceName') + ': ' + selection.instanceId;
            bindings.textContent = Object.keys(selection.interfaceBindings).sort().map(function (member) {
                return member + ' → ' + selection.interfaceBindings[member];
            }).join('\n');
            row.append(heading, bindings); container.append(row);
        });
    }
    function showCompositionOptions(result) {
        compositionOptions = result.compositionOptions || [];
        if (retainedCompositions !== null || compositionRestoreError) { showRetainedCompositions(); return; }
        var container = el('adoptionCompositionOptions'); container.replaceChildren();
        el('adoptionCompositions').hidden = !compositionOptions.length;
        Object.keys(compositionSelections).forEach(function (digest) {
            if (!compositionOptions.some(function (item) { return item.block.digest === digest; })) delete compositionSelections[digest];
        });
        compositionOptions.forEach(function (option) {
            var block = option.block, chosen = compositionSelections[block.digest];
            var row = document.createElement('section');
            var label = document.createElement('label'), checkbox = document.createElement('input');
            checkbox.type = 'checkbox'; checkbox.checked = Boolean(chosen); checkbox.dataset.compositionDigest = block.digest;
            var heading = document.createElement('span'); heading.textContent = block.title + ' · ' + block.version;
            label.append(checkbox, heading); row.append(label);
            var nameLabel = document.createElement('label'); nameLabel.textContent = t('adoption.instanceName');
            var name = document.createElement('input'); name.type = 'text'; name.maxLength = 64;
            name.value = chosen?.instanceId || 'reuse-' + block.digest.substring(0,24); name.disabled = !chosen;
            nameLabel.append(name); row.append(nameLabel);
            var controls = [name];
            Object.keys(option.interfaceTargets).forEach(function (id) {
                var member = block.instancePlan.members.find(function (candidate) { return candidate.id === id; });
                var bindingLabel = document.createElement('label'); bindingLabel.textContent = t('adoption.interfaceBinding', member.title, id);
                var select = document.createElement('select'); select.dataset.memberId = id; select.disabled = !chosen;
                var empty = document.createElement('option'); empty.value = ''; empty.textContent = t('adoption.chooseInterface'); select.append(empty);
                option.interfaceTargets[id].forEach(function (target) {
                    var item = document.createElement('option'); item.value = target.id; item.textContent = target.title + ' · ' + target.id; select.append(item);
                });
                select.value = chosen?.interfaceBindings[id] || '';
                select.addEventListener('change', function () {
                    if (!compositionSelections[block.digest]) return;
                    if (select.value) compositionSelections[block.digest].interfaceBindings[id] = select.value;
                    else delete compositionSelections[block.digest].interfaceBindings[id];
                    compositionChanged();
                });
                bindingLabel.append(select); row.append(bindingLabel); controls.push(select);
            });
            checkbox.addEventListener('change', function () {
                if (checkbox.checked) compositionSelections[block.digest] = {digest:block.digest,instanceId:name.value,interfaceBindings:{}};
                else delete compositionSelections[block.digest];
                controls.forEach(function (control) { control.disabled = !checkbox.checked; });
                controls.filter(function (control) { return control.tagName === 'SELECT'; }).forEach(function (control) { control.value = ''; });
                compositionChanged();
            });
            name.addEventListener('input', function () {
                if (compositionSelections[block.digest]) compositionSelections[block.digest].instanceId = name.value;
                compositionChanged();
            });
            var details = document.createElement('details'), summary = document.createElement('summary'), graph = document.createElement('pre');
            summary.textContent = t('adoption.instanceMembers');
            graph.textContent = block.instancePlan.members.map(function (member) {
                return member.id + ' · ' + member.title + ' · ' + member.code;
            }).concat(block.instancePlan.relations.map(function (edge) {
                return edge.sourceId + ' ' + edge.type + ' ' + edge.targetId + ' [' + t('adoption.instanceStatus.' + edge.status) + ']';
            }), [t('adoption.instanceSource', block.instancePlan.commit, block.instancePlan.semanticRevision ?? '—')]).join('\n');
            details.append(summary, graph); row.append(details); container.append(row);
        });
    }
    function viewTitle(item) {
        var title = item.title || item.id, prefix = 'archview.policy.title.';
        if (typeof title !== 'string' || !title.startsWith(prefix)) return title;
        var translated = t(title);
        if (translated && translated !== title) return translated;
        return title.substring(prefix.length).replace(/([a-z])([A-Z])/g, '$1 $2')
            .replace(/^./, function (letter) { return letter.toUpperCase(); }) || item.id;
    }
    function render() {
        el('snapshotAdoption').hidden = !source && !(view?.model.views || []).some(function (item) { return item.extensions?.['x-analysis-snapshot-id']; });
        el('adoptionPreview').disabled = !source || !view?.mayEdit || locked || busy || !compositionsReady();
        el('adoptionCompositions').disabled = !view?.mayEdit || locked || busy || Boolean(attempted)
            || retainedCompositions !== null || compositionRestoreError;
        el('adoptionCompositionHelp').hidden = retainedCompositions !== null || compositionRestoreError;
        el('adoptionAccept').disabled = !canAccept(pending);
        el('adoptionAcceptCheckpoint').disabled = !canAccept(pendingCheckpoint);
        el('adoptionAcceptCheckpoint').hidden = !pendingCheckpoint;
        el('adoptionCancel').disabled = busy;
        el('adoptionAccept').hidden = !pending;
        el('adoptionCancel').hidden = !pending;
        el('adoptionSource').textContent = source ? [t('adoption.requirementVersion', source.requirementId,
            source.requirementVersionId), source.branch].join(' · ') : '';
        var context = view?.document.context;
        el('adoptionTarget').textContent = context ? [context.branch,t('editor.revision',context.revision)].join(' · ') : '';
        el('adoptionIdentity').textContent = [source && [source.repositoryId, source.workspaceScopeKey, source.snapshotId].join(' / '),
            context && [context.repositoryId, context.workspaceScopeKey].join(' / ')].filter(Boolean).join('\n');
        el('adoptionHelp').textContent = t(view?.mayEdit ? 'adoption.help' : 'adoption.createCopy');
    }
    function sourceFromView(item) {
        var p = item?.extensions;
        return p?.['x-analysis-snapshot-id'] ? {repositoryId:p['x-analysis-repository-id'],workspaceScopeKey:p['x-analysis-workspace-scope'],
            workspaceId:workspaceId({workspaceId:p['x-analysis-workspace-id'],workspaceScopeKey:p['x-analysis-workspace-scope']}),
            branch:p['x-analysis-branch'],projectId:Number(p['x-analysis-project-id']),requirementId:Number(p['x-analysis-requirement-id']),
            requirementVersionId:Number(p['x-analysis-requirement-version-id']),snapshotId:p['x-analysis-snapshot-id']} : null;
    }
    function showSummary(result) {
        var summary = result.summary;
        var text = [t('adoption.summary',summary.addedElements.length,summary.reusedElements.length,
            summary.addedRelations.length,summary.reusedRelations.length,summary.conflicts.length)];
        if (result.existing) text.push(t('adoption.existing'));
        var differences = summary.differences.map(function (item) {
            return item.id + ' · ' + (item.field === 'responsibility' ? t('responsibility.unit') : item.field)
                + '\n' + t('adoption.preserve') + ': ' + (item.existingValue || '')
                + '\n' + t('adoption.recorded') + ': ' + (item.sourceValue || (item.field === 'responsibility'
                    ? t('editor.organizationUnassigned') : ''));
        });
        summary.conflicts.forEach(function (conflict) { text.push(conflict); });
        if (result.unresolvedDependencies?.length) {
            text.push(t('adoption.unresolvedInstances', result.unresolvedDependencies.length));
            result.unresolvedDependencies.forEach(function (edge) {
                text.push(edge.sourceCode + ' ' + edge.relationType + ' ' + edge.targetCode + '\n'
                    + edge.sourceCandidates.join(', ') + ' → ' + edge.targetCandidates.join(', '));
            });
        }
        el('adoptionSummary').textContent = text.join('\n\n');
        el('adoptionSummary').hidden = false;
        el('adoptionDifferenceDetails').hidden = !differences.length;
        el('adoptionDifferences').textContent = differences.join('\n\n');
        el('adoptionPreview').hidden = Boolean(pending);
    }
    function showCheckpointReview(review, changes) {
        el('adoptionCheckpointTarget').textContent = t('adoption.checkpointTarget',
            review.context.repositoryId, review.context.branch, review.context.commit);
        el('adoptionCheckpointChanges').textContent = changes.map(function (change) {
            return [change.id, t('editor.before'), change.before ?? t('editor.absent'),
                t('editor.after'), change.after ?? t('editor.absent')].join('\n');
        }).join('\n\n');
        el('adoptionCheckpointReview').hidden = false;
    }
    function showCheckpointReceipt(commit) {
        var receipt = el('adoptionCheckpointReceipt');
        receipt.textContent = commit ? t('adoption.checkpointSaved', commit) : '';
        receipt.hidden = !commit;
    }
    function clearPreview() {
        pending = pendingCheckpoint = attempted = null;
        el('adoptionSummary').hidden = true;
        el('adoptionSummary').textContent = '';
        el('adoptionDifferenceDetails').hidden = true;
        el('adoptionDifferenceDetails').open = false;
        el('adoptionDifferences').textContent = '';
        el('adoptionPreview').hidden = false;
        el('adoptionCheckpointReview').hidden = true;
        el('adoptionCheckpointDetails').open = false;
        el('adoptionCheckpointTarget').textContent = '';
        el('adoptionCheckpointChanges').textContent = '';
    }
    async function preview(focusSummary) {
        if (busy || locked || !view?.mayEdit || !source || !compositionsReady()) return;
        clearPreview(); showCheckpointReceipt(); setBusy(true); var ticket = generation;
        try {
            var request = {context:view.document.context,metadata:options.metadata(),source:Object.assign({},source)};
            var selections = retainedCompositions || Object.values(compositionSelections), expectedViewId = retainedViewId;
            if (selections.length) request.compositions = selections.map(function (selection) {
                return {digest:selection.digest,instanceId:selection.instanceId,interfaceBindings:Object.assign({},selection.interfaceBindings)};
            });
            var result = await options.api.previewAdoption(request);
            if (ticket !== generation) return;
            if (expectedViewId && result.viewId !== expectedViewId) throw new Error(t('adoption.compositionViewChanged'));
            showCompositionOptions(result);
            pending = result.summary.conflicts.length ? null : Object.freeze(Object.assign({},request,{previewFingerprint:result.fingerprint}));
            showSummary(result);
            var review = result.checkpointReview;
            var changes = result.preview?.change?.changes;
            var sameTarget = review?.context?.commit && ['repositoryId', 'workspaceScopeKey', 'branch', 'commit', 'revision', 'actor', 'writeMode']
                .every(function (key) { return review.context[key] === request.context[key]; });
            if (pending && review?.fingerprint && sameTarget && changes?.length) {
                pendingCheckpoint = Object.freeze(Object.assign({}, pending, {checkpointFingerprint:review.fingerprint}));
                showCheckpointReview(review, changes);
            }
        } catch (error) { options.report(error); }
        finally {
            setBusy(false);
            if (ticket === generation) el(focusSummary === true && !el('adoptionSummary').hidden
                ? 'adoptionSummary' : pending ? 'adoptionAccept' : 'adoptionPreview').focus();
        }
    }
    async function accept(request) {
        if (!canAccept(request)) return;
        attempted = request;
        var ticket = generation, accepted = false, checkpoint = null;
        setBusy(true);
        try {
            var result = await options.api.adoptSnapshot(request);
            if (ticket !== generation) return;
            checkpoint = result?.checkpoint?.commitId;
            if (request.checkpointFingerprint && !checkpoint) throw new Error(t('adoption.checkpointUnexpected'));
            clearPreview();
            accepted = true;
            if (checkpoint) showCheckpointReceipt(checkpoint);
            if (options.onAccepted) await options.onAccepted(result, request.context);
        } catch (error) {
            if (ticket !== generation) return;
            options.report(error);
            // Timeouts and transport/server failures may follow durable acceptance: retain this exact intent.
            if (error.status >= 400 && error.status < 500 && error.status !== 408 && error.status !== 429) {
                clearPreview();
            }
        } finally {
            setBusy(false);
            if (checkpoint && !el('adoptionCheckpointReceipt').hidden) el('adoptionCheckpointReceipt').focus();
            else if (accepted || ticket === generation) el(pendingCheckpoint && attempted === pendingCheckpoint
                ? 'adoptionAcceptCheckpoint' : pending ? 'adoptionAccept' : 'adoptionPreview').focus();
        }
    }
    el('adoptionPreview').addEventListener('click',preview);
    el('adoptionAccept').addEventListener('click',function () { return accept(pending); });
    el('adoptionAcceptCheckpoint').addEventListener('click',function () { return accept(pendingCheckpoint); });
    el('adoptionCancel').addEventListener('click',function () { if (!busy) { clearPreview(); render(); el('adoptionPreview').focus(); } });
    el('adoptionView').addEventListener('change',function () { if (!busy && options.onSelectView) options.onSelectView(el('adoptionView').value || null); });
    return {
        getSource:function () { return source ? Object.assign({},source) : null; },
        update:function (next) {
            var selectedId = options.selectedView ? options.selectedView() : null;
            var selected = next.model.views.find(function (item) { return item.id === selectedId; });
            var nextSource = sourceFromView(selected) || window.TaxonomyArchitectureWorkflow?.adoptionSource();
            var nextViewKey = JSON.stringify([selectedId || null, selected?.extensions?.['x-analysis-instance-plans'] ?? null,
                selected?.extensions?.['x-analysis-unresolved-instance-relations'] ?? null]);
            var changedSource = sourceKey(source) !== sourceKey(nextSource);
            var changedBranch = view && !sameBranch(view.document.context, next.document.context);
            var changedView = selectedViewKey !== nextViewKey;
            if (changedBranch || changedSource || changedView) showCheckpointReceipt();
            if (!view || changedBranch || changedSource || changedView || JSON.stringify(view.document.context) !== JSON.stringify(next.document.context)) {
                generation++; clearPreview();
                compositionSelections = {}; compositionOptions = [];
                el('adoptionCompositionOptions').replaceChildren(); el('adoptionCompositions').hidden = true;
                restoreCompositions(selected);
                if (retainedCompositions !== null || compositionRestoreError) showRetainedCompositions();
            }
            selectedViewKey = nextViewKey;
            view = next;
            source = nextSource ? Object.assign({},nextSource) : null;
            var selector = el('adoptionView'); selector.replaceChildren();
            var full = document.createElement('option'); full.value = ''; full.textContent = t('adoption.fullModel'); selector.append(full);
            view.model.views.forEach(function (item) { var option = document.createElement('option'); option.value = item.id; option.textContent = viewTitle(item); selector.append(option); });
            selector.value = selectedId || '';
            var provenance = selected?.extensions || {};
            el('adoptionProvenance').textContent = Object.keys(provenance).filter(function (key) { return key.startsWith('x-analysis-') && key !== 'x-analysis-relation-members'; })
                .sort().map(function (key) { return t('adoption.provenance.' + key.substring('x-analysis-'.length)) + ': ' + provenance[key]; }).join('\n');
            var link = el('adoptionSourceLink'); link.hidden = !source;
            if (source) {
                var url = new URL(window.TaxonomyI18n?.resolveUrl('/architecture/workbench') || '/architecture/workbench',window.location.href || 'https://example.test');
                var values = {repositoryId:source.repositoryId,workspaceId:workspaceId(source),
                    branch:source.branch,projectId:source.projectId,snapshotId:source.snapshotId};
                Object.keys(values).forEach(function (key) { url.searchParams.set(key,values[key]); });
                if (window.TaxonomyI18n?.getLocale) url.searchParams.set('lang',window.TaxonomyI18n.getLocale());
                link.href = url.pathname + url.search;
            }
            render();
        },
        setLocked:function (value) { locked = value; render(); },
        showPreview:function () {
            if (!source) return;
            if (view?.mayEdit) return preview(true);
            el('adoptionHeading').focus();
        }
    };
};

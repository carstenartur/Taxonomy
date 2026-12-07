/* Reviewed publication, reuse and updating of versioned architecture subgraphs. */
window.TaxonomyBuildingBlocks = (function () {
    'use strict';
    function create(options) {
        var t = options.t, api = options.api;
        function el(name) { return options.root.querySelector('#editorBuildingBlocks' + name); }
        var panel = el('Panel'), view = null, writable = false, busy = false, locked = false;
        var generation = 0, reviewed = null, catalogue = null, inventory = null, loadedStand = null, dirty = false;
        var currentStand = null, currentScope = null, inventoryStand = null;
        function context() { return view?.document.context; }
        function snapshotContext() { return Object.defineProperties({}, Object.getOwnPropertyDescriptors(context())); }
        function scope(value) {
            return JSON.stringify(['repositoryId','workspaceId','workspaceScopeKey','branch','actor','writeMode']
                .map(key => value?.[key] ?? null));
        }
        function stand(value) { return scope(value) + ':' + value?.revision + ':' + value?.commit; }
        function value(name) { return el(name).value.trim(); }
        function choices(name, items, placeholder) {
            var select = el(name), previous = select.value;
            select.replaceChildren();
            [[ '', placeholder || t('editor.prep.choose') ], ...items].forEach(([id,title]) => {
                var option = document.createElement('option'); option.value = id; option.textContent = title; select.append(option);
            });
            select.value = items.some(item => item[0] === previous) ? previous : '';
        }
        function label(element) { return (view?.displayTitles?.[element.id] || element.title || element.id) + ' · ' + element.id + ' · ' + element.type; }
        function controls() {
            var disabled = !writable || busy || locked;
            ['PublishFields','SourceFields','InstallFields','PolicyFields'].forEach(name => { el(name).disabled = disabled; });
            el('Installed').disabled = disabled; el('Refresh').disabled = disabled;
            el('InstallPreview').disabled = disabled || !selectedBlock();
            el('PolicyPreview').disabled = disabled || !(value('PolicyMode') ? selectedBlock() : selectedDirectPolicy())
                || !(view?.model?.organizations || []).length;
            el('Accept').disabled = disabled || !reviewed || reviewed.conflicts;
            panel.setAttribute('aria-busy', String(busy));
        }
        function invalidate() {
            generation++; reviewed = null; el('Review').hidden = true;
            el('Changes').replaceChildren(); el('Conflicts').replaceChildren(); controls();
        }
        function lock(value) { busy = value; options.lock(value); controls(); }
        function clearError() { el('Error').textContent = ''; el('Error').hidden = true; }
        function report(error) { options.report(error, el('Error')); el('Error').focus(); }
        function selectedBlock() { return catalogue && value('Block') !== '' ? catalogue.blocks[Number(value('Block'))] : null; }
        function policyKey(rule) { return JSON.stringify([rule.ruleOrganizationId,rule.repositoryId,rule.blockId]); }
        function directPolicies() {
            if (inventoryStand !== stand(context())) return [];
            return (inventory?.policies || []).filter(rule => rule.targetOrganizationId === rule.ruleOrganizationId
                && rule.ruleOrganizationId === value('Organization'));
        }
        function selectedDirectPolicy() { return directPolicies().find(rule => policyKey(rule) === value('PolicyToRemove')); }
        function renderPolicyRemoval() {
            var removal = value('PolicyMode') === '';
            el('PolicyRemoval').hidden = !removal;
            el('PolicyToRemove').disabled = !removal; el('PolicyToRemove').required = removal;
            choices('PolicyToRemove', directPolicies().map(rule => [policyKey(rule), t('editor.blocks.directPolicyEntry',
                rule.ruleOrganizationId,rule.repositoryId,rule.blockId,t('editor.blocks.mode.' + rule.mode))]));
        }
        function sourcePin(block) {
            return {repositoryId:catalogue.repositoryId,branch:catalogue.branch,commit:catalogue.commit,
                blockId:block.blockId,version:block.version,digest:block.digest};
        }
        function policyLabel(block) { return block.mode ? t('editor.blocks.catalogue.' + block.mode) : ''; }
        function checkboxes(name, items, selected) {
            var list = el(name); list.replaceChildren();
            items.forEach(item => {
                var row = document.createElement('label'), input = document.createElement('input'), text = document.createElement('span');
                row.className = 'editor-check'; input.type = 'checkbox'; input.value = item.id;
                input.checked = selected.has(item.id); input.disabled = Boolean(item.disabled);
                text.textContent = item.title; row.append(input, text); list.append(row);
            });
            if (!items.length) { var empty = document.createElement('p'); empty.textContent = t('editor.blocks.none'); list.append(empty); }
        }
        function selectedIds(name) { return new Set(Array.from(el(name).querySelectorAll('input:checked')).map(input => input.value)); }
        function relationKey(relation) { return JSON.stringify([relation.sourceId,relation.relationType,relation.targetId]); }
        function renderSelection() {
            var elements = selectedIds('Elements'), interfaces = selectedIds('Interfaces'), relations = selectedIds('Relations');
            checkboxes('Interfaces', (view?.model?.elements || []).filter(item => elements.has(item.id)).map(item => ({id:item.id,title:label(item)})), interfaces);
            checkboxes('Relations', (view?.model?.relations || []).map(relation => ({id:relationKey(relation),
                title:relation.sourceId + ' → ' + relation.relationType + ' → ' + relation.targetId,
                disabled:!elements.has(relation.sourceId) || !elements.has(relation.targetId)})),
            new Set([...relations].filter(key => { var [source,,target] = JSON.parse(key); return elements.has(source) && elements.has(target); })));
        }
        function renderModel() {
            var selected = selectedIds('Elements');
            checkboxes('Elements', (view?.model?.elements || []).map(item => ({id:item.id,title:label(item)})), selected);
            renderSelection();
            choices('Organization', (view?.model?.organizations || []).map(item => [item.id, item.title + ' · ' + item.id]));
            renderBindings(); renderPolicyRemoval();
        }
        function renderBindings() {
            var block = selectedBlock(), container = el('Bindings'), previous = {};
            container.querySelectorAll('select').forEach(select => { previous[select.dataset.interfaceId] = select.value; });
            container.replaceChildren(); el('BlockDescription').textContent = block?.description || '';
            if (!block) return;
            var installed = inventory?.installations.find(item => item.instanceId === value('Installed'));
            (block.interfaceElementIds || []).forEach((id,index) => {
                var source = block.elements.find(item => item.id === id), row = document.createElement('div');
                var caption = document.createElement('label'), select = document.createElement('select');
                select.id = 'editorBuildingBlocksBinding' + index; select.dataset.interfaceId = id; select.required = true;
                caption.htmlFor = select.id; caption.textContent = (source?.title || id) + ' · ' + id + ' · ' + (source?.type || '');
                var available = (view?.model?.elements || []).filter(item => source && item.type === source.type
                    && (source.catalogueUuid == null || source.catalogueUuid.toLowerCase()
                        === String(item.extensions?.['x-catalogue-uuid'] ?? '').toLowerCase()));
                [['', t('editor.blocks.chooseInterface')], ...available.map(item => [item.id,label(item)])].forEach(([value,title]) => {
                    var option = document.createElement('option'); option.value = value; option.textContent = title; select.append(option);
                });
                var chosen = previous[id] || installed?.interfaceBindings?.[id] || '';
                select.value = available.some(item => item.id === chosen) ? chosen : '';
                row.append(caption,select);
                if (!available.length) {
                    var warning = document.createElement('p');
                    warning.textContent = source?.catalogueUuid == null ? t('editor.blocks.noInterface', source?.type || id)
                        : t('editor.blocks.noCatalogueInterface', source.type, source.catalogueUuid);
                    row.append(warning);
                }
                container.append(row);
            });
            el('SourceIdentity').textContent = t('editor.blocks.sourceIdentity', catalogue.repositoryId, catalogue.branch,
                catalogue.commit, block.blockId, block.version) + (block.mode ? '\n' + policyLabel(block) : '');
        }
        function renderInventory() {
            choices('Installed', (inventory?.installations || []).map(item => [item.instanceId,
                item.instanceId + ' · ' + item.source.blockId + ' ' + item.source.version]), t('editor.blocks.newInstance'));
            var policies = el('PolicyInventory'); policies.replaceChildren();
            (inventory?.policies || []).forEach(rule => {
                var item = document.createElement('li');
                item.textContent = t('editor.blocks.policyEntry',rule.targetOrganizationId,rule.ruleOrganizationId,
                    rule.repositoryId,rule.blockId,t('editor.blocks.mode.' + rule.mode)); policies.append(item);
            });
            var obligations = el('Obligations'); obligations.replaceChildren();
            (inventory?.obligations || []).forEach(obligation => {
                var item = document.createElement('li'), rule = obligation.policy, instances = obligation.instanceIds || [];
                var key = rule.mode === 'EXCLUDE' ? (obligation.fulfilled ? 'excludedAbsent' : 'excludedPresent')
                    : obligation.fulfilled ? 'fulfilled' : instances.length ? 'requireReview' : 'unfulfilled';
                item.textContent = t('editor.blocks.' + key, rule.targetOrganizationId,rule.repositoryId,rule.blockId,instances.join(', '));
                obligations.append(item);
            });
            renderPolicyRemoval();
        }
        async function overview() {
            if (panel.hidden || !panel.open || !context() || loadedStand === stand(context())) return;
            var origin = snapshotContext(), identity = stand(origin); loadedStand = identity;
            try {
                var results = await Promise.all([api.buildingBlockSources(origin), api.buildingBlockInstallations(origin)]);
                if (panel.hidden || identity !== stand(context())) return;
                var sources = results[0]; inventory = results[1]; inventoryStand = identity;
                choices('SourceRepository', sources.map(item => [item.repositoryId,item.displayName || item.repositoryId]));
                el('SourceRepository').__sources = sources;
                renderInventory(); renderBindings(); controls();
            } catch (error) { if (!panel.hidden && identity === stand(context())) { loadedStand = null; report(error); } }
        }
        panel.addEventListener('toggle', overview);
        el('Refresh').addEventListener('click', function () { loadedStand = null; clearError(); overview(); });
        function sourceChanged() {
            invalidate(); catalogue = null; choices('Block', []); el('Bindings').replaceChildren();
            el('SourceIdentity').textContent = el('BlockDescription').textContent = ''; controls();
        }
        el('SourceRepository').addEventListener('change', function () {
            var source = (this.__sources || []).find(item => item.repositoryId === this.value);
            el('SourceBranch').value = source?.defaultBranch || ''; el('SourceCommit').value = ''; sourceChanged();
        });
        ['SourceBranch','SourceCommit'].forEach(name => el(name).addEventListener('input', sourceChanged));
        el('SourceForm').addEventListener('submit', async function (event) {
            event.preventDefault(); if (!writable || busy || locked) return;
            sourceChanged(); clearError(); var origin = snapshotContext(), ticket = generation;
            var request = {sourceRepositoryId:value('SourceRepository'),sourceBranch:value('SourceBranch'),sourceCommit:value('SourceCommit')};
            lock(true);
            try {
                var result = await api.buildingBlockCatalogue(origin,request);
                if (ticket !== generation || stand(origin) !== stand(context()) || panel.hidden) return;
                catalogue = result;
                choices('Block', result.blocks.map((block,index) => [String(index),block.title + ' · ' + block.blockId + ' · ' + block.version
                    + (block.mode ? ' · ' + policyLabel(block) : '')]));
                if (!result.blocks.length) el('SourceIdentity').textContent = t('editor.blocks.emptyCatalogue',result.commit);
            } catch (error) { if (ticket === generation && !panel.hidden) report(error); }
            finally { lock(false); }
        });
        el('Block').addEventListener('change', function () { invalidate(); renderBindings(); controls(); });
        el('Installed').addEventListener('change', function () {
            invalidate(); var item = inventory?.installations.find(item => item.instanceId === this.value);
            el('InstanceId').value = item?.instanceId || ''; el('InstanceId').readOnly = Boolean(item);
            el('CurrentVersion').textContent = item ? t('editor.blocks.sourceIdentity',item.source.repositoryId,item.source.branch,
                item.source.commit,item.source.blockId,item.source.version) : '';
            if (item) {
                el('SourceRepository').value = item.source.repositoryId; el('SourceBranch').value = item.source.branch;
                el('SourceCommit').value = item.source.commit; sourceChanged();
            }
            renderBindings(); dirty = true;
        });
        el('Elements').addEventListener('change', renderSelection);
        ['Organization','PolicyMode'].forEach(name => el(name).addEventListener('change', renderPolicyRemoval));
        ['PublishForm','InstallForm','PolicyForm'].forEach(name => {
            ['input','change'].forEach(event => el(name).addEventListener(event, function () { dirty = true; invalidate(); clearError(); }));
        });
        function baseRequest(rationale) { return {context:snapshotContext(),metadata:options.newMetadata(rationale)}; }
        function renderReview(result, request, kind) {
            var review = el('Review'); el('ReviewIdentity').textContent = t('editor.blocks.targetIdentity',request.context.repositoryId,
                request.context.branch,request.context.revision,request.metadata.rationale);
            if (request.source) el('ReviewIdentity').textContent += '\n' + t('editor.blocks.sourceIdentity',request.source.repositoryId,
                request.source.branch,request.source.commit,request.source.blockId,request.source.version);
            if (kind === 'policy') el('ReviewIdentity').textContent += '\n' + t('editor.blocks.policyReviewIdentity',
                request.organizationId,request.sourceRepositoryId,request.blockId,t('editor.blocks.mode.' + (request.mode || 'inherit')));
            var changes = result.preview?.change?.changes || result.preview?.changes || [], container = el('Changes');
            changes.forEach(change => {
                var heading = document.createElement('h4'), diff = document.createElement('div'); heading.textContent = change.id;
                diff.className = 'editor-diff';
                [change.before,change.after].forEach((text,index) => {
                    var column = document.createElement('div'), label = document.createElement('p'), content = document.createElement('pre');
                    label.textContent = t(index ? 'editor.after' : 'editor.before'); content.textContent = text ?? t('editor.absent');
                    column.append(label,content); diff.append(column);
                }); container.append(heading,diff);
            });
            var conflicts = result.conflicts || [];
            conflicts.forEach(conflict => {
                var item = document.createElement('li'); item.textContent = typeof conflict === 'string' ? conflict
                    : [conflict.code,conflict.object,conflict.detail].filter(Boolean).join(' · '); el('Conflicts').append(item);
            });
            reviewed = {kind,request:Object.assign({},request,{previewFingerprint:result.fingerprint}),conflicts:conflicts.length > 0};
            review.hidden = false; controls(); review.focus();
        }
        async function preview(kind, request) {
            if (!writable || busy || locked) return;
            invalidate(); clearError(); el('Receipt').textContent = '';
            var ticket = generation; lock(true);
            try {
                var method = {publication:'previewBuildingBlockPublication',installation:'previewBuildingBlockInstallation',policy:'previewBuildingBlockPolicy'}[kind];
                var result = await api[method](request);
                if (!panel.hidden && ticket === generation && stand(request.context) === stand(context())) renderReview(result,request,kind);
            } catch (error) { if (ticket === generation && !panel.hidden) report(error); }
            finally { lock(false); }
        }
        el('PublishForm').addEventListener('submit', function (event) {
            event.preventDefault(); var ids = selectedIds('Elements');
            if (!ids.size) { report(new Error(t('editor.blocks.chooseElements'))); return; }
            var relations = selectedIds('Relations');
            var definition = {blockId:value('BlockId'),version:value('Version'),title:value('Title'),description:value('Description'),
                elementIds:[...ids],relations:(view.model.relations || []).filter(item => relations.has(relationKey(item)))
                    .map(item => ({sourceId:item.sourceId,relationType:item.relationType,targetId:item.targetId})),
                interfaceElementIds:[...selectedIds('Interfaces')]};
            return preview('publication',Object.assign(baseRequest(value('PublishRationale')),{definition}));
        });
        el('InstallForm').addEventListener('submit', function (event) {
            event.preventDefault(); var block = selectedBlock(); if (!block) return;
            var bindings = {}; el('Bindings').querySelectorAll('select').forEach(select => { bindings[select.dataset.interfaceId] = select.value; });
            return preview('installation',Object.assign(baseRequest(value('InstallRationale')),
                {source:sourcePin(block),instanceId:value('InstanceId'),interfaceBindings:bindings}));
        });
        el('PolicyForm').addEventListener('submit', function (event) {
            event.preventDefault(); var mode = value('PolicyMode');
            if (!mode) {
                var rule = selectedDirectPolicy(); if (!rule) return;
                return preview('policy',Object.assign(baseRequest(value('PolicyRationale')),{organizationId:rule.ruleOrganizationId,
                    sourceRepositoryId:rule.repositoryId,blockId:rule.blockId,mode:null}));
            }
            var block = selectedBlock(); if (!block) return;
            return preview('policy',Object.assign(baseRequest(value('PolicyRationale')),{organizationId:value('Organization'),
                sourceRepositoryId:catalogue.repositoryId,blockId:block.blockId,mode}));
        });
        el('Accept').addEventListener('click', async function () {
            if (!writable || busy || locked || !reviewed || reviewed.conflicts || stand(reviewed.request.context) !== stand(context())) return;
            var accepted = reviewed, origin = accepted.request.context, ticket = generation; clearError(); lock(true);
            try {
                var method = {publication:'publishBuildingBlock',installation:'installBuildingBlock',policy:'setBuildingBlockPolicy'}[accepted.kind];
                var result = await api[method](accepted.request);
                if (panel.hidden || generation !== ticket || stand(origin) !== stand(context())) return;
                invalidate(); dirty = false;
                el('Receipt').textContent = t('editor.blocks.' + accepted.kind + 'Saved'); el('Receipt').focus();
                await options.onAccepted(result,origin);
            } catch (error) {
                if (panel.hidden || generation !== ticket || stand(origin) !== stand(context())) return;
                if (error.status >= 400 && error.status < 500 && ![408,429].includes(error.status)) invalidate();
                report(error);
            } finally { lock(false); }
        });
        el('Cancel').addEventListener('click', invalidate);
        return {
            update:function (next,enabled) {
                var nextStand = stand(next?.document.context), nextScope = scope(next?.document.context);
                var changed = nextStand !== currentStand, changedScope = nextScope !== currentScope;
                currentStand = nextStand; currentScope = nextScope;
                view = next; writable = Boolean(enabled && next?.mayEdit && next.document.source === 'WORKSPACE_REVISION'
                    && next.document.projectionState === 'READY');
                panel.hidden = !next || !next.mayEdit || next.document.source !== 'WORKSPACE_REVISION' || next.document.projectionState !== 'READY';
                if (changed || panel.hidden) invalidate();
                if (changedScope) {
                    ['PublishForm','SourceForm','InstallForm','PolicyForm'].forEach(name => el(name).reset());
                    catalogue = null; inventory = null; inventoryStand = null; loadedStand = null; dirty = false;
                    el('Receipt').textContent = ''; clearError(); choices('Block',[]); renderInventory();
                }
                if (changed) renderModel(); controls(); overview();
            },
            setLocked:function (value) { locked = value; controls(); },
            hasDraft:() => dirty || Boolean(reviewed), invalidate:invalidate
        };
    }
    return {create:create};
}());

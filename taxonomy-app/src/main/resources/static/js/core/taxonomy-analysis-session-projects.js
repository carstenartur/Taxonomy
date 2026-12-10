/* taxonomy-analysis-session-projects.js – project promotion, workspace pinning and startup */
(function () {
    'use strict';
    var C = window.__TaxonomyAnalysisSessionContext;
    if (!C) throw new Error('Analysis session modules must load before startup');
    var S = C.S;
    var runtime = C.runtime;
    var settleInitialization;
    var initialization = new Promise(function (resolve) { settleInitialization = resolve; });
    var CHANGE_POLL_MS = C.CHANGE_POLL_MS;
    var language = C.language;
    var text = C.text;
    var businessTextElement = C.businessTextElement;
    var jsonRequest = C.jsonRequest;
    var rememberedWorkspaceId = C.rememberedWorkspaceId;
    var rememberWorkspaceId = C.rememberWorkspaceId;
    var installWorkspaceFetchRouting = C.installWorkspaceFetchRouting;
    var installWorkspaceEventSourceRouting = C.installWorkspaceEventSourceRouting;
    var currentPayload = C.currentPayload;
    var comparable = C.comparable;
    var meaningful = C.meaningful;
    var isStale = C.isStale;
    var statusArea = C.statusArea;
    var showActionAlert = C.showActionAlert;
    var invalidate = C.invalidate;
    var queueStaleActions = C.queueStaleActions;
    var queueSave = C.queueSave;
    var resetDraft = C.resetDraft;
    var saveDraft = C.saveCurrentDraft || C.saveDraft;
    var loadDraft = C.loadDraft;
    var setDraftDecisionPending = C.setDraftDecisionPending;
    var promotionAttempts = new WeakMap();

    function generateProjectKey() {
        var now = new Date();
        var date = String(now.getFullYear())
            + String(now.getMonth() + 1).padStart(2, '0')
            + String(now.getDate()).padStart(2, '0');
        return 'P-' + date + '-' + String(now.getTime()).slice(-4);
    }

    function deriveTitle(requirementText) {
        var clean = String(requirementText || '').replace(/\s+/g, ' ').trim();
        if (!clean) return language() === 'de' ? 'Neue Architektur' : 'New architecture';
        var firstSentence = clean.split(/(?<=[.!?])\s+/)[0];
        return firstSentence.substring(0, 120);
    }

    function nextRequirementKey(requirements) {
        var maximum = 0;
        (requirements || []).forEach(function (requirement) {
            var match = /^REQ-(\d+)$/.exec(requirement.requirementKey || '');
            if (match) maximum = Math.max(maximum, Number(match[1]));
        });
        return 'REQ-' + String(maximum + 1).padStart(3, '0');
    }

    function createDialog(title) {
        var dialog = document.createElement('dialog');
        dialog.className = 'taxonomy-accessible-dialog';
        dialog.setAttribute('aria-modal', 'true');

        var form = document.createElement('form');
        form.noValidate = true;

        var heading = document.createElement('h2');
        heading.className = 'h5';
        heading.textContent = title;

        var body = document.createElement('div');
        body.className = 'mb-3';

        var error = document.createElement('div');
        error.className = 'alert alert-danger d-none';
        error.setAttribute('role', 'alert');
        error.setAttribute('tabindex', '-1');

        var footer = document.createElement('div');
        footer.className = 'd-flex justify-content-end gap-2';

        var cancel = document.createElement('button');
        cancel.type = 'button';
        cancel.className = 'btn btn-outline-secondary';
        cancel.textContent = text('cancel');
        cancel.addEventListener('click', function () { dialog.close(); });

        var submit = document.createElement('button');
        submit.type = 'submit';
        submit.className = 'btn btn-primary';
        submit.textContent = text('create');

        footer.append(cancel, submit);
        form.append(heading, body, error, footer);
        dialog.appendChild(form);
        document.body.appendChild(dialog);
        dialog.addEventListener('close', function () { dialog.remove(); }, { once: true });
        dialog.showModal();
        return { dialog: dialog, form: form, body: body, error: error, submit: submit };
    }

    function field(labelText, input) {
        var group = document.createElement('div');
        group.className = 'mb-3';
        var label = document.createElement('label');
        label.className = 'form-label';
        if (!input.id) input.id = 'analysis-session-' + Math.random().toString(36).slice(2);
        label.htmlFor = input.id;
        label.textContent = labelText;
        group.append(label, input);
        return group;
    }

    function setDialogBusy(parts, busy) {
        parts.submit.disabled = busy;
        var pending = busy ? text('saving') : parts.savedPending
            ? (language()==='de'?'Gespeicherten Vorgang wiederholen':'Retry saved operation') : null;
        if(window.TaxonomyRequirementIntake?.setPendingLabel)window.TaxonomyRequirementIntake.setPendingLabel(parts.form,pending);
        else {
            parts.submit.textContent=pending||parts.submit.dataset?.intakeLabel||text('create');
            parts.submit.setAttribute?.('aria-label',parts.submit.textContent);
        }
    }

    function safeDialogErrorMessage(error) {
        var message = error && error.message ? String(error.message) : '';
        if (!message) return text('createFailed');
        if (/JSON parse error|Cannot deserialize|PortfolioTypes\$|com\.taxonomy\./i.test(message)) {
            return text('createFailed');
        }
        return message;
    }

    function showDialogError(parts, error) {
        parts.error.textContent = safeDialogErrorMessage(error);
        parts.error.classList.remove('d-none','alert-info');
        parts.error.classList.add('alert-danger');
        parts.error.focus();
    }

    function showSavedEntry(parts,result,message) {
        parts.error.textContent=message;parts.error.classList.remove('d-none','alert-danger');parts.error.classList.add('alert-info');
        var link=document.createElement('a');link.textContent=language()==='de'?'Gespeicherte Anforderung öffnen':'Open saved requirement';link.target='_blank';link.rel='noopener';link.className='ms-2';
        var target=new URL(applicationUrl('/projects/'+result.saved.projectId+'/requirements/'+result.saved.requirementId),window.location.href);
        var context=result.saved.publication?.context||{};
        if(context.repositoryId)target.searchParams.set('repositoryId',context.repositoryId);
        if (context.workspaceId !== undefined) target.searchParams.set('workspaceId', context.workspaceId ?? '');
        else if (context.workspaceScopeKey !== undefined) target.searchParams.set('workspaceId', context.workspaceScopeKey === '__shared__' ? '' : context.workspaceScopeKey);
        if(context.branch)target.searchParams.set('branch',context.branch);link.href=target.href;parts.error.appendChild(link);parts.error.focus();
    }

    function capturePromotionContext() {
        var current = window.TaxonomyApiClient.captureContext();
        function selection() {
            return JSON.stringify([window.location.pathname, window.location.search,
                window.TaxonomyArchitectureWorkspace?.getSource?.()]);
        }
        var captured = selection();
        return function () { return current() && selection() === captured; };
    }

    async function createRequirement(projectId, values, form, options, newProject) {
        // A retry retains its exact command while capturing the currently selected view afresh.
        var current = capturePromotionContext();
        var payload = {
                requirementKey: values.requirementKey,
                title: values.title,
                text: values.text,
                status: 'DRAFT',
                priority: 50,
                criticality: 'MEDIUM',
                requirementType: 'FUNCTIONAL',
                reviewStatus: 'PROPOSED',
                ownerUsername: null,
                changeReason: text('requirementReason'),
                source: null
        };
        var attempt=promotionAttempts.get(form);
        if(!attempt){
            var target=options?.versionTarget;
            var command=target?await window.TaxonomyRequirementIntake.prepareVersion(form,payload,projectId,target.requirementId,target.requirementVersionId,target.contentHash)
                :await window.TaxonomyRequirementIntake.prepare(form,payload,projectId);
            if(!command || !current())return null;
            if(newProject&&(command.choice!=='NEW'||!command.projectId))command.newProject=newProject;
            var captured=await saveBeforePromotion(options);
            if(!current())return null;
            attempt={command:command,captured:captured};promotionAttempts.set(form,attempt);
        }
        try {
            var saved=await window.TaxonomyArchitectureLifecycle.saveRequirement(attempt.command);
            if(!current())return null;
            if(!['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(saved.publication?.state))promotionAttempts.delete(form);
            return{saved:saved,captured:attempt.captured,choice:attempt.command.choice,current:current};
        } catch(error) {
            if(!current() || error?.code==='ABORTED')return null;
            if([400,403,404,409,412,422].includes(error?.status))promotionAttempts.delete(form);
            throw error;
        }
    }

    function applicationUrl(value) {
        return window.TaxonomyI18n
                && typeof window.TaxonomyI18n.resolveUrl === 'function'
            ? window.TaxonomyI18n.resolveUrl(value)
            : value;
    }

    function discardDraftAndNavigate(url, captured, current) {
        captured = captured === undefined ? comparable(currentPayload()) : captured;
        if (current && !current()) return Promise.resolve(false);
        if (comparable(currentPayload()) !== captured) return Promise.resolve(false);
        return resetDraft().then(function (view) {
            if (!view) throw new Error(text('draftSaveFailed'));
            if (comparable(currentPayload()) !== captured) {
                queueSave(0);
                return false;
            }
            if (current && !current()) return false;
            invalidate({
                keepText: false,
                silent: true,
                skipSave: true,
                reason: 'promoted-to-project'
            });
            window.location.assign(applicationUrl(url));
            return true;
        }).catch(function (error) {
            if (current && !current()) return false;
            throw error;
        });
    }

    function saveBeforePromotion(options) {
        if (runtime.draftDecisionPending || runtime.serverUnconfirmed || runtime.conflict || runtime.restoring)
            return Promise.reject(new Error(text('draftSaveFailed')));
        var captured = comparable(currentPayload());
        if (!meaningful(currentPayload()) && !options?.preserveDraft) return Promise.resolve(captured);
        return saveDraft().then(function (saved) {
            if (saved !== true) throw new Error(text('draftSaveFailed'));
            if (comparable(currentPayload()) !== captured) throw new Error(text('draftSaveFailed'));
            return captured;
        });
    }

    function navigateAfterPromotion(url, options, captured, current) {
        if (captured !== undefined && comparable(currentPayload()) !== captured) {
            queueSave(0);
            return Promise.resolve(false);
        }
        if (current && !current()) return Promise.resolve(false);
        if (options?.preserveDraft) {
            window.location.assign(applicationUrl(url));
            return;
        }
        return discardDraftAndNavigate(url, captured, current);
    }

    function startNewAnalysis() {
        var payload = currentPayload();
        if (meaningful(payload) && !window.confirm(text('newAnalysisConfirm'))) {
            return Promise.resolve(false);
        }

        if (window.TaxonomyScoring
                && typeof window.TaxonomyScoring.cancelStreamingAnalysis === 'function') {
            window.TaxonomyScoring.cancelStreamingAnalysis();
        }
        if (typeof C.cancelDerivedRequests === 'function') {
            C.cancelDerivedRequests('new-analysis');
        }

        return resetDraft().then(function (view) {
            if (!view) {
                throw new Error(text('newAnalysisWorkspaceUnavailable'));
            }
            runtime.restoring = false;
            setDraftDecisionPending(false);
            invalidate({
                keepText: false,
                silent: true,
                skipSave: true,
                reason: 'new-analysis'
            });
            if (view) runtime.version = view.version;
            var emptyComparable = comparable(currentPayload());
            runtime.lastSavedComparable = emptyComparable;
            runtime.lastObservedComparable = emptyComparable;
            showActionAlert('success', text('newAnalysisReadyTitle'),
                text('newAnalysisReadyBody'), [], 'new-analysis');
            if (typeof C.updateAnalysisLifecycleControls === 'function') {
                C.updateAnalysisLifecycleControls();
            }
            var input = businessTextElement();
            if (input) input.focus();
            return true;
        }).catch(function (error) {
            showActionAlert('danger', text('newAnalysisFailed'),
                error && error.message ? error.message : '', [], 'new-analysis-error');
            return false;
        });
    }

    function saveDraftNow() {
        return saveDraft().then(function (saved) {
            // A blocked save, or a save completed after a new restore began,
            // must leave the outstanding local-versus-saved choice available.
            if (runtime.restoring || runtime.draftDecisionPending) return false;
            if (saved !== true || runtime.conflict) {
                if (!runtime.conflict) {
                    showActionAlert('danger', text('draftSaveFailed'), '', [],
                        'draft-save-failed');
                }
                return false;
            }
            showActionAlert('success', text('draftSavedNowTitle'),
                text('draftSavedNowBody'), [], 'draft-saved-now');
            return true;
        });
    }

    function installAnalysisIntakeChoices() {
        var choices = document.getElementById('analysisIntakeChoices');
        var input = businessTextElement();
        if (!choices || !input) return;
        var version = document.getElementById('analysisIntakeVersion');
        var enteredText = false;
        function refresh() {
            var context = C.projectContextFromUrl();
            var bound = Boolean(context?.requirementVersionId);
            choices.hidden = !input.value.trim() || (bound && !enteredText);
            version.hidden = !bound;
        }
        document.getElementById('analysisIntakeProject').addEventListener('click', function () {
            var context = C.projectContextFromUrl();
            openRequirementDialog(input.value, {projectId: context?.projectId, preserveDraft: true});
        });
        document.getElementById('analysisIntakeNewProject').addEventListener('click', function () {
            openNewProjectDialog({seedRequirementText: input.value, preserveDraft: true});
        });
        version.addEventListener('click', function () {
            saveAsRequirementVersion(C.projectContextFromUrl(), input.value);
        });
        input.addEventListener('input', function () { enteredText = true; refresh(); });
        document.addEventListener('taxonomy:entity-context-changed', function () {
            refresh();
        });
        document.addEventListener('taxonomy:view-rendered', refresh);
        initialization.then(refresh);
        refresh();
    }

    function installLifecycleCommands() {
        var commands = {
            fileNewAnalysisAction: function () {
                return Promise.resolve(window.navigateToPage ? window.navigateToPage('analyze') : true)
                    .then(function (allowed) { return allowed === false ? false : startNewAnalysis(); });
            },
            fileCancelAnalysisAction: function () {
                return C.cancelCurrentAnalysis();
            },
            cancelAnalysisBtn: function () {
                return C.cancelCurrentAnalysis();
            },
            fileSaveDraftAction: saveDraftNow,
            projectNewAction: function () {
                return openNewProjectDialog({ seedRequirementText: null });
            },
            projectAddRequirementAction: function () {
                var input = businessTextElement();
                return openRequirementDialog(input ? input.value : '');
            }
        };
        Object.keys(commands).forEach(function (id) {
            var control = document.getElementById(id);
            if (!control || control.dataset.analysisLifecycleBound === 'true') return;
            control.dataset.analysisLifecycleBound = 'true';
            control.addEventListener('click', commands[id]);
        });

        ['analyzeSpinner', 'copilotSpinner'].forEach(function (id) {
            var spinner = document.getElementById(id);
            if (!spinner) return;
            new MutationObserver(function () {
                if (typeof C.updateAnalysisLifecycleControls === 'function') {
                    C.updateAnalysisLifecycleControls();
                }
            }).observe(spinner, { attributes: true, attributeFilter: ['class'] });
        });
        if (typeof C.updateAnalysisLifecycleControls === 'function') {
            C.updateAnalysisLifecycleControls();
        }
    }

    function openRequirementDialog(requirementText, options) {
        showActionAlert('info', text('loadingProjects'), '', [], 'loading-projects');
        jsonRequest('/api/projects', { method: 'GET' }).then(function (projects) {
            if (!projects || projects.length === 0) {
                openNewProjectDialog({ seedRequirementText: requirementText, preserveDraft: options?.preserveDraft });
                return;
            }

            var parts = createDialog(text('requirementDialogTitle'));
            var projectSelect = document.createElement('select');
            projectSelect.className = 'form-select';
            projectSelect.required = true;
            projects.forEach(function (project) {
                var option = document.createElement('option');
                option.value = project.id;
                option.textContent = project.projectKey + ' — ' + project.title;
                projectSelect.appendChild(option);
            });
            if (options?.projectId) projectSelect.value = String(options.projectId);

            var keyInput = document.createElement('input');
            keyInput.className = 'form-control';
            keyInput.required = true;
            keyInput.maxLength = 64;
            keyInput.value = 'REQ-001';

            var titleInput = document.createElement('input');
            titleInput.className = 'form-control';
            titleInput.required = true;
            titleInput.maxLength = 240;
            titleInput.value = deriveTitle(requirementText);

            var textInput = document.createElement('textarea');
            textInput.className = 'form-control';
            textInput.rows = 10;
            textInput.required = true;
            textInput.value = requirementText || '';

            parts.body.append(
                field(text('project'), projectSelect),
                field(text('requirementKey'), keyInput),
                field(text('requirementTitle'), titleInput),
                field(text('requirementText'), textInput)
            );
            window.TaxonomyRequirementIntake.attach(parts.form, {
                textElement:textInput, projectId:function () { return Number(projectSelect.value); },versionTarget:options?.versionTarget,
                reviewContainer:parts.body,submitElement:parts.submit
            });

            var keyGeneration = 0;
            var keyEdited = false;
            keyInput.addEventListener('input', function () { keyEdited = true; });

            function refreshKey() {
                if (keyEdited) return;
                var generation = ++keyGeneration;
                var projectId = projectSelect.value;
                var previousKey = keyInput.value;
                var current = capturePromotionContext();

                function applyKey(key) {
                    if (parts.dialog.open && generation === keyGeneration && projectSelect.value === projectId
                            && !keyEdited && keyInput.value === previousKey && current()) {
                        if (keyInput.value !== key) {
                            keyInput.value = key;
                            // Intake captures the complete form. Notify it when a delayed
                            // suggestion changes metadata during an in-flight text review.
                            keyInput.dispatchEvent(new Event('change', {bubbles:true}));
                        }
                    }
                }

                jsonRequest('/api/projects/' + encodeURIComponent(projectId) + '/requirements', {
                    method: 'GET'
                }).then(function (requirements) {
                    applyKey(nextRequirementKey(requirements));
                }).catch(function () { applyKey('REQ-001'); });
            }
            projectSelect.addEventListener('change', refreshKey);
            refreshKey();

            parts.form.addEventListener('submit', function (event) {
                event.preventDefault();
                if (!parts.form.reportValidity()) return;
                setDialogBusy(parts, true);
                createRequirement(Number(projectSelect.value), {
                    requirementKey: keyInput.value.trim(),
                    title: titleInput.value.trim(),
                    text: textInput.value
                }, parts.form, options).then(function (result) {
                    if (!result || !result.current()) { setDialogBusy(parts, false); return; }
                    parts.savedPending=['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(result.saved.publication?.state);
                    if(parts.savedPending){setDialogBusy(parts,false);parts.error.textContent='';parts.error.classList.remove('d-none');window.TaxonomyArchitectureLifecycle.showPublicationRecovery(parts.error,result.saved);return;}
                    if (result.choice === 'LINK') {
                        setDialogBusy(parts,false);
                        showSavedEntry(parts,result,language()==='de'?'Die bestehende Anforderung wurde verknüpft. Ihr eingegebener Text bleibt für eine neue Anforderung oder Version erhalten.':'The existing requirement was linked. Your entered text is retained for a new requirement or version.');return;
                    }
                    if (!window.TaxonomyRequirementIntake.isCurrent(parts.form)) {
                        setDialogBusy(parts,false);
                        showSavedEntry(parts,result,language()==='de'?'Der gewählte Stand wurde gespeichert. Ihre neueren Eingaben bleiben erhalten.':'The selected entry was saved. Your newer edits are retained.');
                        return;
                    }
                    parts.dialog.close();
                    return navigateAfterPromotion('/projects/' + encodeURIComponent(result.saved.projectId)
                        + '/requirements/' + encodeURIComponent(result.saved.requirementId), options, result.captured, result.current);
                }).catch(function (error) {
                    parts.savedPending=promotionAttempts.has(parts.form);
                    setDialogBusy(parts, false);
                    showDialogError(parts, error);
                });
            });
            projectSelect.focus();
        }).catch(function (error) {
            showActionAlert('danger', text('createFailed'), error.message, [], 'project-load-error');
        });
    }

    function openNewProjectDialog(options) {
        options = options || {};
        var seed = options.seedRequirementText;
        var parts = createDialog(text('projectDialogTitle'));

        var keyInput = document.createElement('input');
        keyInput.className = 'form-control';
        keyInput.required = true;
        keyInput.maxLength = 64;
        keyInput.value = generateProjectKey();

        var titleInput = document.createElement('input');
        titleInput.className = 'form-control';
        titleInput.required = true;
        titleInput.maxLength = 240;
        titleInput.value = deriveTitle(seed || '');

        var descriptionInput = document.createElement('textarea');
        descriptionInput.className = 'form-control';
        descriptionInput.rows = 3;
        descriptionInput.maxLength = 4000;

        parts.body.append(
            field(text('projectKey'), keyInput),
            field(text('projectTitle'), titleInput),
            field(text('projectDescription'), descriptionInput)
        );

        var createRequirementCheck = null;
        var seedTextInput = null;
        if (seed) {
            var checkGroup = document.createElement('div');
            checkGroup.className = 'form-check mb-3';
            createRequirementCheck = document.createElement('input');
            createRequirementCheck.type = 'checkbox';
            createRequirementCheck.className = 'form-check-input';
            createRequirementCheck.id = 'analysis-session-create-first-requirement';
            createRequirementCheck.checked = true;
            var checkLabel = document.createElement('label');
            checkLabel.className = 'form-check-label';
            checkLabel.htmlFor = createRequirementCheck.id;
            checkLabel.textContent = text('createFirstRequirement');
            checkGroup.append(createRequirementCheck, checkLabel);
            parts.body.appendChild(checkGroup);
            seedTextInput = document.createElement('textarea');
            seedTextInput.className = 'form-control'; seedTextInput.rows = 8; seedTextInput.value = seed;
            parts.body.appendChild(field(text('requirementText'), seedTextInput));
            window.TaxonomyRequirementIntake.attach(parts.form, {textElement:seedTextInput,projectId:null,
                reviewContainer:parts.body,submitElement:parts.submit,
                enabled:function () { return createRequirementCheck.checked; },inactiveSubmitLabel:text('create')});
            createRequirementCheck.addEventListener('change', function () {
                if (!createRequirementCheck.checked) seedTextInput.setCustomValidity('');
                setDialogBusy(parts,parts.submit.disabled);
            });
        }

        parts.form.addEventListener('submit', function (event) {
            event.preventDefault();
            if (!parts.form.reportValidity()) return;
            setDialogBusy(parts, true);
            var projectRequest = {
                projectKey:keyInput.value.trim(), title:titleInput.value.trim(), description:descriptionInput.value.trim(),
                status:'PLANNING',targetArchitecture:null,targetDate:null,budgetAmount:null,budgetCurrency:null
            };
            if (promotionAttempts.has(parts.form) || (seed && createRequirementCheck && createRequirementCheck.checked)) {
                createRequirement(null, {requirementKey:'REQ-001',title:deriveTitle(seedTextInput.value),text:seedTextInput.value},
                    parts.form, options, projectRequest).then(function (result) {
                    if (!result || !result.current()) { setDialogBusy(parts,false); return; }
                    parts.savedPending=['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(result.saved.publication?.state);
                    if(parts.savedPending){setDialogBusy(parts,false);parts.error.textContent='';parts.error.classList.remove('d-none');window.TaxonomyArchitectureLifecycle.showPublicationRecovery(parts.error,result.saved);return;}
                    if (result.choice === 'LINK') {
                        setDialogBusy(parts,false);
                        showSavedEntry(parts,result,language()==='de'?'Die bestehende Anforderung wurde verknüpft. Ihr eingegebener Text bleibt erhalten.':'The existing requirement was linked. Your entered text is retained.');return;
                    }
                    if (!window.TaxonomyRequirementIntake.isCurrent(parts.form)) {
                        setDialogBusy(parts,false);
                        showSavedEntry(parts,result,language()==='de'?'Der gewählte Stand wurde gespeichert. Ihre neueren Eingaben bleiben erhalten.':'The selected entry was saved. Your newer edits are retained.');return;
                    }
                    parts.dialog.close();
                    return navigateAfterPromotion('/projects/'+encodeURIComponent(result.saved.projectId)+'/requirements/'+encodeURIComponent(result.saved.requirementId),options,result.captured,result.current);
                }).catch(function(error){parts.savedPending=promotionAttempts.has(parts.form);setDialogBusy(parts,false);showDialogError(parts,error);});
                return;
            }
            var promotionCapture;
            saveBeforePromotion(options).then(function (captured) { promotionCapture=captured;return jsonRequest('/api/projects', {
                method: 'POST',
                body: JSON.stringify({
                    projectKey: keyInput.value.trim(),
                    title: titleInput.value.trim(),
                    description: descriptionInput.value.trim(),
                    status: 'PLANNING',
                    targetArchitecture: null,
                    targetDate: null,
                    budgetAmount: null,
                    budgetCurrency: null
                })
            }); }).then(function (project) {
                return '/projects';
            }).then(function (url) {
                parts.dialog.close();
                return navigateAfterPromotion(url, options, promotionCapture);
            }).catch(function (error) {
                setDialogBusy(parts, false);
                showDialogError(parts, error);
            });
        });
        keyInput.focus();
    }

    function saveAsRequirementVersion(context, requirementText) {
        if(!context?.projectId||!context?.requirementId||!context?.requirementVersionId){
            showActionAlert('danger',text('createFailed'),language()==='de'?'Die ursprüngliche Anforderungsversion fehlt. Öffnen Sie die Anforderungsdetails.':'The original requirement version is missing. Open the requirement details.',[],'version-error');return Promise.resolve(false);
        }
        return jsonRequest('/api/projects/'+encodeURIComponent(context.projectId)+'/requirements/'+encodeURIComponent(context.requirementId),{method:'GET'})
            .then(function(requirement){
                if(String(requirement.currentVersion?.id)!==String(context.requirementVersionId))throw new Error(language()==='de'?'Die Anforderung hat sich seit dem geladenen Stand geändert. Öffnen Sie ihre Details.':'The requirement changed since the loaded version. Open its details.');
                return openRequirementDialog(requirementText,{projectId:context.projectId,preserveDraft:true,
                    versionTarget:{projectId:Number(context.projectId),requirementId:Number(context.requirementId),requirementVersionId:Number(context.requirementVersionId),contentHash:requirement.currentVersion.contentHash}});
            }).catch(function(error){showActionAlert('danger',text('createFailed'),error.message,[],'version-error');return false;});
    }

    var sourceRead = null, sourceNotice = null, workspaceResolution = 0, manualWorkspaceRetry = null;
    function notifySourceReady() {
        if (!sourceNotice || sourceNotice.workspace !== runtime.workspaceId
                || !window.TaxonomyAnalysisSession?.state?.().ready) return;
        sourceNotice = null;
        document.dispatchEvent(new CustomEvent('taxonomy:analysis-source-ready', {
            detail: {workspaceId: runtime.workspaceId}
        }));
        window.TaxonomyOnboarding?.syncTaskProgress?.();
    }
    function confirmInitialSource(retry, automatic) {
        if (runtime.sourceReady !== false || !runtime.workspaceResolved) {
            if (runtime.workspaceResolved) notifySourceReady();
            return Promise.resolve(true);
        }
        var workspace = runtime.workspaceId;
        if (sourceRead && sourceRead.workspace === workspace) return sourceRead.promise;
        var task = {workspace:workspace};
        sourceRead = task;
        var bar = window.TaxonomyContextBar;
        var passive = automatic === true && typeof bar?.readiness === 'function';
        function observeContext() {
            return bar?.readiness?.('contextBar', {passive: true});
        }
        // These initial publications change the same source identity captured by
        // the canonical transport. Finish them before admitting an analysis,
        // rather than letting an initial context read revoke its full response.
        task.promise = Promise.resolve()
            .then(async function () {
                // Architecture readiness can itself call ContextBar. Check the
                // poll observation before letting automatic recovery enter it.
                if (passive && !(await observeContext())?.context) return false;
                await window.TaxonomyArchitectureLifecycle?.ready?.();
                var ready = await window.TaxonomyArchitectureWorkspace?.ready?.(retry === true);
                if (ready === false) {
                    var failed = await observeContext();
                    throw failed?.error || new Error('Initial architecture source is unavailable');
                }
                var context;
                if (bar?.readiness) {
                    var result = await bar.readiness('contextBar', {passive: passive});
                    if (result?.error) throw result.error;
                    context = result?.context;
                } else {
                    context = await bar?.fetchAndRender?.('contextBar', {joinCurrent: true});
                }
                if (bar?.fetchAndRender && !context) {
                    if (passive) return false;
                    throw new Error('Initial repository context is unavailable');
                }
                if (workspace !== runtime.workspaceId || sourceRead !== task) return false;
                runtime.sourceReady = true;
                sourceNotice = {workspace: workspace};
                notifySourceReady();
                return true;
            }).catch(function (error) {
                if (workspace === runtime.workspaceId && sourceRead === task) C.serverUnavailable(error);
                return false;
            }).finally(function () { if (sourceRead === task) sourceRead = null; });
        return task.promise;
    }

    function beginDraftResolution() {
        workspaceResolution++;
        runtime.workspaceResolved = false;
        sourceNotice = null;
        runtime.sourceReady = !(window.TaxonomyArchitectureLifecycle?.ready
            || window.TaxonomyArchitectureWorkspace?.ready || window.TaxonomyContextBar?.fetchAndRender);
        runtime.restoring = true;
        setDraftDecisionPending(true);
    }

    function finishDraftResolution() {
        runtime.restoring = false;
        setDraftDecisionPending(false);
    }

    var restoredFromCache = false;
    var retainedDraft = null;

    function historyAnalysisSource() {
        if (!restoredFromCache && window.performance?.getEntriesByType?.('navigation')?.[0]?.type !== 'back_forward') return null;
        if (!window.location?.href) return null;
        var url = new URL(window.location.href);
        if (/\/architecture\/(editor|workbench)$/.test(url.pathname)) return null;
        var query = url.searchParams;
        if (query.get('architectureSource') !== 'analysis') return null;
        var keys = ['architectureSource', 'repositoryId', 'workspaceId', 'workspaceScopeKey', 'branch'];
        if (!keys.every(function (key) {
            var values = query.getAll(key);
            return values.length === 1 && values[0] && values[0] === values[0].trim();
        })) return null;
        var id = query.get('workspaceId');
        if (query.get('workspaceScopeKey') !== id) return null;
        return {workspaceId:id, repositoryId:query.get('repositoryId'), branch:query.get('branch')};
    }

    function hasIndependentArchitectureSelection() {
        if (!window.location?.href) return false;
        var url = new URL(window.location.href);
        if (url.hash !== '#architecture') return false;
        var query = url.searchParams;
        return ['working', 'snapshot'].includes(query.get('architectureSource'))
            && window.TaxonomyArchitectureWorkflow?.hasExactWorkspaceSource?.(query) === true;
    }

    function resolveWorkspaceAndLoad(options) {
        beginDraftResolution();
        var remembered = rememberedWorkspaceId();
        installWorkspaceFetchRouting();
        installWorkspaceEventSourceRouting();

        var historySource = historyAnalysisSource();
        if (historySource) return resolveActiveWorkspaceAndLoad(options, historySource);
        if (remembered) {
            runtime.workspaceId = remembered;
            return loadDraft(Object.assign({}, options, { probe: true })).then(function (view) {
                runtime.workspaceResolved = true;
                rememberWorkspaceId(remembered);
                confirmInitialSource();
                return view;
            }).catch(function (error) {
                runtime.workspaceId = null;
                runtime.version = null;
                rememberWorkspaceId(null);
                if (window.console) {
                    window.console.warn('[Taxonomy] Remembered workspace is no longer available', error);
                }
                return resolveActiveWorkspaceAndLoad(options);
            });
        }
        return resolveActiveWorkspaceAndLoad(options);
    }

    function resolveActiveWorkspaceAndLoad(options, historySource) {
        beginDraftResolution();
        var resolution = workspaceResolution;
        historySource = historySource || historyAnalysisSource();
        // A previous entry may have a different workspace than this tab's most recent switch.
        // Confirm that exact private source before assigning the draft or enabling its actions.
        function current() { return jsonRequest('/api/workspace/current', {method: 'GET', cache: 'no-store'}); }
        var workspaceApi = window.TaxonomyWorkspaceApi;
        var waitForDefault = workspaceApi?.waitForCurrent && !hasIndependentArchitectureSelection();
        var lookup = historySource
            ? workspaceApi.current({pinnedWorkspaceId:historySource.workspaceId})
            : waitForDefault ? workspaceApi.waitForCurrent(current) : current();
        return lookup.then(function (workspace) {
                if (resolution !== workspaceResolution) return null;
                if (historySource && (workspace?.workspaceId !== historySource.workspaceId
                        || workspace.sourceRepositoryId !== historySource.repositoryId
                        || workspace.currentBranch !== historySource.branch
                        || workspace.archived !== false || workspace.shared !== false
                        || workspace.provisioningStatus !== 'READY')) {
                    throw new Error(text('serverWorkspaceMissingTitle'));
                }
                if (workspace?.state === 'INITIAL_SOURCE_PENDING') {
                    // This document can still confirm an explicitly selected Editor or Snapshot.
                    finishDraftResolution();
                    return null;
                }
                runtime.workspaceResolved = true;
                if (!workspace || !workspace.workspaceId) {
                    runtime.workspaceId = null;
                    runtime.serverUnconfirmed = false;
                    finishDraftResolution();
                    return null;
                }
                runtime.workspaceId = workspace.workspaceId;
                rememberWorkspaceId(runtime.workspaceId);
                if (historySource && retainedDraft?.workspaceId === workspace.workspaceId) {
                    // The retained document can contain unsaved input or an unresolved draft choice.
                    // Only the verified source may resume that document's normal reconciliation.
                    runtime.restoring = retainedDraft.restoring;
                    setDraftDecisionPending(retainedDraft.decisionPending);
                    runtime.sourceReady = false;
                    return C.reconcileDraft().then(function (view) {
                        return confirmInitialSource(true).then(function () { return view; });
                    });
                }
                return loadDraft(options);
            }).then(function (view) {
                // Do not await this here: architecture source initialization
                // itself awaits the draft-only whenInitialized() promise.
                if (resolution === workspaceResolution) confirmInitialSource();
                return view;
            })
            .catch(function (error) {
                if (resolution !== workspaceResolution) return null;
                runtime.workspaceResolved = false;
                finishDraftResolution();
                if (historySource) {
                    runtime.workspaceId = null;
                    if (!retainedDraft) runtime.version = null;
                    C.serverUnavailable(error);
                }
                if (options?.probe) throw error;
                if (error?.code === 'ABORTED') return null;
                if (!historySource) {
                    if (error?.status === 409 || error?.code === 'INITIAL_SOURCE_PENDING') {
                        manualWorkspaceRetry = window.TaxonomyApiClient?.captureContext();
                    }
                    C.serverUnavailable(error);
                }
                if (window.console) window.console.warn('[Taxonomy] Workspace draft unavailable', error);
                return null;
            });
    }

    function retryServerState(automatic) {
        if (automatic === true && manualWorkspaceRetry?.()) return Promise.resolve(false);
        manualWorkspaceRetry = null;
        // A retained source can lose confirmation after startup and become usable again.
        if (runtime.workspaceResolved && !window.TaxonomyAnalysisSession.state().ready) {
            sourceNotice = {workspace:runtime.workspaceId};
        }
        var checked = !runtime.workspaceResolved && !runtime.restoring
            ? resolveWorkspaceAndLoad({ reconcile: true }) : C.reconcileDraft();
        return Promise.resolve(checked).then(function (value) {
            return confirmInitialSource(true, automatic).then(function () { return value; });
        });
    }

    function saveLocalDraft() {
        // Lifecycle events flush local edits; they do not publish a pure server observation.
        if (runtime.observedDraftComparable && comparable(currentPayload()) === runtime.observedDraftComparable)
            return Promise.resolve(true);
        return saveDraft();
    }

    function installObservers() {
        var input = businessTextElement();
        if (input) {
            input.addEventListener('input', function () {
                queueStaleActions();
                queueSave();
            });
            new MutationObserver(queueStaleActions).observe(input, {
                attributes: true,
                attributeFilter: ['class']
            });
        }

        var area = statusArea();
        if (area) {
            new MutationObserver(function () {
                if (isStale() && (area.dataset.analysisSessionMessage !== 'stale'
                        || !area.querySelector('[data-analysis-session-action="discard-analysis"]'))) {
                    queueStaleActions();
                }
            }).observe(area, { childList: true, subtree: true });
        }

        // Intercept the legacy one-size-fits-all reset button before its target
        // listener can leave architecture panels and other derived state behind.
        document.addEventListener('click', function (event) {
            var button = event.target.closest && event.target.closest('#statusArea .btn-warning');
            if (!button || button.dataset.analysisSessionAction || !isStale()) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            invalidate({ keepText: true, reason: 'legacy-stale-reset' });
        }, true);

        document.addEventListener('taxonomy:view-rendered', function () {
            queueSave();
            queueStaleActions();
        });
        document.addEventListener('taxonomy:analysis-invalidated', function (event) {
            if (!event.detail || event.detail.skipSave !== true) queueSave(0);
        });

        window.setInterval(function () {
            if (runtime.restoring || runtime.invalidating || runtime.resetting
                    || runtime.conflict) return;
            var serialized = comparable(currentPayload());
            if (serialized !== runtime.lastObservedComparable) {
                runtime.lastObservedComparable = serialized;
                queueSave();
            }
        }, CHANGE_POLL_MS);

        document.addEventListener('visibilitychange', function () {
            if (document.visibilityState === 'hidden') saveLocalDraft();
            else retryServerState(true);
        });
        document.addEventListener('taxonomy:server-contact', function (event) {
            if (document.visibilityState === 'hidden') return;
            if (event.detail?.status === 409) {
                C.serverUnavailable(event.detail);
                return;
            }
            if (event.detail?.available === false) {
                C.serverUnavailable(event.detail);
                // An unavailable pin can mean that the server restarted with an
                // empty database. A scoped draft read distinguishes that from
                // a temporary transport failure without submitting any work.
                if (event.detail.status === 403 || event.detail.status === 404) retryServerState(true);
            } else retryServerState(true);
        });
        document.addEventListener('taxonomy:repository-context-changed', function () {
            if (window.TaxonomyContextBar?.readiness) confirmInitialSource(true, true);
        });
        window.addEventListener('online', function () { return retryServerState(true); });
        window.addEventListener('pageshow', function (event) {
            if (!event.persisted) return;
            restoredFromCache = true;
            var source = historyAnalysisSource();
            if (!source) return retryServerState(true);
            if (runtime.workspaceResolved) {
                retainedDraft = {workspaceId:runtime.workspaceId, restoring:runtime.restoring,
                    decisionPending:runtime.draftDecisionPending};
            }
            return resolveActiveWorkspaceAndLoad({reconcile:true}, source);
        });
        window.addEventListener('pagehide', function () { saveLocalDraft(); });
    }

    function initialize() {
        if (runtime.initialized) return;
        runtime.initialized = true;
        installLifecycleCommands();
        installAnalysisIntakeChoices();
        installObservers();
        resolveWorkspaceAndLoad().then(function () {
            settleInitialization(runtime.workspaceResolved === true);
        }, function () { settleInitialization(false); });
    }

    window.TaxonomyAnalysisSession = Object.freeze({
        whenInitialized: function () { return initialization; },
        invalidate: invalidate,
        saveNow: saveDraft,
        startNewAnalysis: startNewAnalysis,
        cancelCurrentAnalysis: function () { return C.cancelCurrentAnalysis(); },
        reload: function () { runtime.conflict = false; return loadDraft({ force: true }); },
        addAsRequirement: function (options) {
            var input = businessTextElement();
            openRequirementDialog(input ? input.value : '', options);
        },
        startNewProject: function () { openNewProjectDialog({ seedRequirementText: null }); },
        state: function () {
            return Object.freeze({
                workspaceId: runtime.workspaceId,
                ready: runtime.initialized && runtime.workspaceResolved
                    && runtime.sourceReady !== false
                    && !runtime.restoring && !runtime.invalidating && !runtime.resetting
                    && !runtime.conflict && !runtime.serverUnconfirmed,
                version: runtime.version,
                conflict: runtime.conflict,
                restoring: runtime.restoring
            });
        }
    });

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initialize, { once: true });
    } else {
        initialize();
    }

    Object.assign(C, {
        retryServerState: retryServerState,
        generateProjectKey: generateProjectKey,
        deriveTitle: deriveTitle,
        nextRequirementKey: nextRequirementKey,
        createDialog: createDialog,
        field: field,
        setDialogBusy: setDialogBusy,
        safeDialogErrorMessage: safeDialogErrorMessage,
        showDialogError: showDialogError,
        createRequirement: createRequirement,
        discardDraftAndNavigate: discardDraftAndNavigate,
        openRequirementDialog: openRequirementDialog,
        openNewProjectDialog: openNewProjectDialog,
        saveAsRequirementVersion: saveAsRequirementVersion,
        startNewAnalysis: startNewAnalysis,
        saveDraftNow: saveDraftNow,
        installLifecycleCommands: installLifecycleCommands,
        resolveWorkspaceAndLoad: resolveWorkspaceAndLoad,
        resolveActiveWorkspaceAndLoad: resolveActiveWorkspaceAndLoad,
        installObservers: installObservers,
        initialize: initialize
    });
}());

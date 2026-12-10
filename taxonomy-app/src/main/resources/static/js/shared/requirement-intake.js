/* Read-only intake evidence and explicit user choices shared by requirement entry surfaces. */
(function () {
    'use strict';
    var forms = new WeakMap();
    var de = String(document.documentElement.lang || 'en').startsWith('de');
    function label(en, german) { return de ? german : en; }
    function message(key, en, german) { return window.TaxonomyI18n?.t?.(key) || label(en,german); }
    function scope() { return window.TaxonomyArchitectureWorkflow?.getScope() || {}; }
    function workspaceId(value) {
        if (value.workspaceId !== undefined) return value.workspaceId ?? '';
        return value.workspaceScopeKey === '__shared__' ? '' : value.workspaceScopeKey;
    }
    function scopeKey(value) {
        var workspace = workspaceId(value);
        return JSON.stringify([value.repositoryId, workspace, value.workspaceScopeKey ?? (workspace || '__shared__'), value.branch]);
    }
    function project(state) { var value = typeof state.options.projectId === 'function' ? state.options.projectId() : state.options.projectId; return value ? Number(value) : null; }
    function entryFingerprint(state, text, projectId) {
        var controls=Array.from(state.form.querySelectorAll?.('input,textarea,select')||[])
            .map(control=>[control.type,control.type==='checkbox'?control.checked:control.value]);
        return JSON.stringify([text, projectId, controls, state.options.versionTarget||null]);
    }
    function fingerprint(state, text, projectId) {
        return JSON.stringify([entryFingerprint(state,text,projectId),scopeKey(scope())]);
    }
    function resolvesScope(before, after) {
        if (['repositoryId','branch'].some(key=>before[key] != null && before[key] !== after[key])) return false;
        return workspaceId(before) === undefined || workspaceId(before) === workspaceId(after);
    }
    async function awaitInitialContext(state) {
        var captured = entryFingerprint(state,state.options.textElement.value,project(state));
        var initialScope = scope();
        var cancellation = state.cancellation;
        state.section.replaceChildren(node('p',message('lifecycle.intake.contextLoading','Loading the architecture context before reviewing this requirement…',
            'Der Architekturkontext wird vor der Anforderungsprüfung geladen…')));
        try {
            var context = await window.TaxonomyArchitectureLifecycle.ready();
            if (cancellation !== state.cancellation || captured !== entryFingerprint(state,state.options.textElement.value,project(state))
                    || !resolvesScope(initialScope,scope())) return false;
            if (!context) throw new Error('Architecture context unavailable');
            state.contextReady = true;
            return true;
        } catch (error) {
            if (cancellation === state.cancellation && captured === entryFingerprint(state,state.options.textElement.value,project(state))) {
                state.section.replaceChildren(node('p',message('lifecycle.intake.contextUnavailable','The architecture context is unavailable. Refresh the current stand and try again.',
                    'Der Architekturkontext ist nicht verfügbar. Aktualisieren Sie den aktuellen Stand und versuchen Sie es erneut.')));
            }
            return false;
        }
    }
    function node(tag, text) { var value = document.createElement(tag); if (text !== undefined) value.textContent = text; return value; }
    function updateSubmitLabel(state) {
        var enabled = state.options.enabled?.() !== false;
        var reviewing = Boolean(state.pending || state.reviewAttempt);
        state.section.hidden = !enabled;
        state.section.setAttribute('aria-busy',String(enabled && reviewing));
        var submit = state.options.submitElement || state.form.querySelector?.('button[type="submit"]');
        if (!submit) return;
        submit.dataset.intakeLabel = !enabled ? state.options.inactiveSubmitLabel
            : reviewing ? label('Reviewing text…','Text wird geprüft…')
            : state.selected ? label('Save selection','Auswahl speichern') : label('Review text','Text prüfen');
        var value = submit.dataset.intakePendingLabel || submit.dataset.intakeLabel;
        submit.textContent = value; submit.setAttribute('aria-label',value);
    }
    function setPendingLabel(form, value) {
        var state=forms.get(form), submit=state?.options.submitElement || form.querySelector?.('button[type="submit"]');
        if(!submit)return;
        if(!state && value && !submit.dataset.intakePendingLabel) submit.dataset.intakeIdleLabel=submit.textContent;
        if(value)submit.dataset.intakePendingLabel=value;
        else delete submit.dataset.intakePendingLabel;
        if(state)updateSubmitLabel(state);
        else {
            submit.textContent=value || submit.dataset.intakeIdleLabel || submit.textContent;
            submit.setAttribute('aria-label',submit.textContent);
            if(!value)delete submit.dataset.intakeIdleLabel;
        }
    }
    function cancel(state) {
        state.cancellation++; state.selected=null; state.reviewAttempt=null;
        updateSubmitLabel(state);
        if (state.choose) { state.choose(null); state.choose = null; }
    }
    function invalidate(state) {
        state.generation++; state.response = null; state.pending = null; state.commandCapture = null; cancel(state);
        state.section.replaceChildren(node('p', label('Review updates when the text is ready.', 'Die Prüfung wird nach der Texteingabe aktualisiert.')));
        window.clearTimeout(state.timer);
    }
    function edited(state) {
        invalidate(state);
        var capture = fingerprint(state,state.options.textElement.value,project(state));
        var cancellation = state.cancellation;
        state.timer = window.setTimeout(function () {
            if (state.cancellation === cancellation && matching(state,capture)) review(state);
        }, 650);
    }
    function clearFieldError(input) {
        if (input.validity?.customError) input.setCustomValidity('');
    }
    function attach(form, options) {
        if (forms.has(form)) {
            var existing=forms.get(form);
            if(options?.versionTarget && JSON.stringify(existing.options.versionTarget)!==JSON.stringify(options.versionTarget)) {
                existing.options.versionTarget=options.versionTarget;invalidate(existing);review(existing);
            }
            return existing;
        }
        if (!options?.textElement) throw new Error('Requirement intake needs a text field');
        var section = node('section'); section.className = 'requirement-intake-review border rounded p-3 my-3';
        section.tabIndex=-1;
        section.setAttribute('aria-label', label('Requirement review', 'Anforderungsprüfung')); section.setAttribute('aria-live', 'polite');
        var state = {form:form,options:options,section:section,generation:0,cancellation:0,response:null,pending:null,selected:null,choose:null,scope:scope()};
        forms.set(form,state); (options.reviewContainer || form.querySelector?.('.modal-body') || form).append(section);
        updateSubmitLabel(state);
        var submit = options.submitElement || form.querySelector?.('button[type="submit"]');
        // Review needs only the text. Native submission validates all fields, including
        // save-only metadata, before a submit handler ever receives the event.
        submit?.addEventListener('click', function (event) {
            if (state.selected || submit.dataset.intakePendingLabel || options.enabled?.() === false) return;
            event.preventDefault();
            if (!state.reviewAttempt) showReview(state);
        });
        options.textElement.addEventListener('input',function () {
            if (options.textElement.value.trim()) clearFieldError(options.textElement);
            edited(state);
        });
        form.addEventListener('input',function (event) { if(event.target!==options.textElement) edited(state); });
        form.addEventListener('change',function () {
            // Text controls fire change on blur after their input events have already started a review.
            var capture=fingerprint(state,state.options.textElement.value,project(state));
            if(state.response?.capture!==capture&&state.pending?.capture!==capture) edited(state);
        });
        var dialog = form.closest?.('dialog, .modal');
        if (dialog) ['close','cancel','hidden.bs.modal'].forEach(function (event) {
            dialog.addEventListener(event,function () {
                clearFieldError(options.textElement);
                invalidate(state);
            });
        });
        review(state); return state;
    }
    function matching(state, capture) { return capture === fingerprint(state,state.options.textElement.value,project(state)); }
    function scopeChanged() {
        var selected = scope();
        for (var form of document.forms) {
            var state = forms.get(form);
            if (!state) continue;
            if (!resolvesScope(state.scope,selected)) {
                state.contextReady = false;
                invalidate(state);
            }
            state.scope = selected;
        }
    }
    ['taxonomy:entity-context-changed','taxonomy:architecture-source-changed','taxonomy:repository-context-changed']
        .forEach(function (event) { document.addEventListener(event,scopeChanged); });
    function review(state) {
        if(state.options.enabled?.() === false)return Promise.resolve(null);
        var text = state.options.textElement.value;
        if (!text || !text.trim()) return Promise.resolve(null);
        if (!state.contextReady && window.TaxonomyArchitectureLifecycle?.ready) {
            return awaitInitialContext(state).then(function (ready) { return ready ? review(state) : null; });
        }
        var projectId = project(state), capture = fingerprint(state,text,projectId);
        if (state.pending?.capture === capture) return state.pending.promise;
        if (state.response?.capture === capture) return Promise.resolve(state.response.value);
        if (state.response || state.pending) cancel(state);
        state.scope = scope();
        var generation = ++state.generation;
        state.section.replaceChildren(node('p',label('Reviewing possible duplicates, changes, additions and conflicts…','Mögliche Duplikate, Änderungen, Ergänzungen und Konflikte werden geprüft…')));
        var api = window.TaxonomyArchitectureLifecycleApi;
        var operation;
        try { operation = api?.reviewRequirementIntake({projectId:projectId,text:text,analysisLanguage:de?'de':'en'}); }
        catch (error) { operation = Promise.reject(error); }
        var promise = Promise.resolve(operation).then(async function (response) {
            if (!response) throw new Error('Review unavailable');
            if (generation !== state.generation || !matching(state,capture)) return null;
            if (!response.scope || scopeKey(response.scope) !== scopeKey(scope())) throw new Error('Review scope changed');
            if (response.searchScope && (response.searchScope.projectId ?? null) !== projectId) throw new Error('Review project changed');
            if (response.inputHash !== await inputHash(text)) throw new Error('Review input changed');
            if (generation !== state.generation || !matching(state,capture)) return null;
            state.response = {capture:capture,value:response}; render(state,response,capture); return response;
        }).catch(async function () {
            if (generation !== state.generation || !matching(state,capture)) return null;
            var response = {status:'UNAVAILABLE',code:'REVIEW_UNAVAILABLE',inputHash:await inputHash(text),scope:scope(),candidates:[]};
            if (generation !== state.generation || !matching(state,capture)) return null;
            state.response = {capture:capture,value:response}; render(state,response,capture); return response;
        });
        state.pending = {capture:capture,promise:promise};
        updateSubmitLabel(state);
        promise.finally(function () {
            if (state.pending?.promise === promise) {
                state.pending = null;
                updateSubmitLabel(state);
            }
        });
        return promise;
    }
    function choose(state,choice,candidate,capture,response) {
        if (!matching(state,capture)) { invalidate(state); return; }
        state.selected = {choice:choice,projectId:candidate?.projectId ?? project(state),
            requirementId:candidate?.requirementId ?? null,expectedVersionId:candidate?.requirementVersionId ?? null,
            expectedContentHash:candidate?.contentHash ?? null,inputHash:response.inputHash};
        updateSubmitLabel(state);
        if (state.choose) { var finish=state.choose;state.choose=null;finish(state.selected); }
    }
    function button(state,text,choice,candidate,capture,response) {
        var value=node('button',text);value.type='button';value.className='btn btn-outline-primary btn-sm me-2 mt-2';value.dataset.intakeChoice=choice;
        value.addEventListener('click',function(){choose(state,choice,candidate,capture,response);});return value;
    }
    function identity(id,title) {
        return title&&title!==id ? [title,id].filter(Boolean).join(' · ') : id||title;
    }
    function sourceLocation(repositoryId,workspaceId,branch,title) {
        return [
            'Repository '+identity(repositoryId,title),
            workspaceId?label('Workspace ','Arbeitsbereich ')+workspaceId:label('Central stand','Zentraler Stand'),
            'Branch '+branch
        ].join(' · ');
    }
    function evidenceText(text) {
        var paragraph=node('p',text);
        paragraph.className='small text-break mb-1';
        return paragraph;
    }
    function renderSearchScope(section,response) {
        var search=response.searchScope;
        if(!search) return;
        var selected=response.scope;
        section.append(node('h4',label('Search scope','Suchbereich')),
            evidenceText(sourceLocation(selected.repositoryId,selected.workspaceId,selected.branch)),
            evidenceText(search.projectId!=null
                ? label('Current requirements in selected project #','Aktuelle Anforderungen im gewählten Projekt #')+search.projectId
                : label('Eligible projects in this scope and readable central default branches.','Berücksichtigte Projekte in diesem Bereich und lesbare zentrale Standardbranches.')));
        if(response.coverage) section.append(evidenceText(
            label('Scanned for admission ','Für die Aufnahme gesichtet ')+response.coverage.scanned+' · '+
            label('Admitted ','Berücksichtigt ')+response.coverage.admitted+
            (response.coverage.truncated?' · '+label('Coverage limited','Abdeckung begrenzt'):'')));
        if(search.projectId!=null) return;
        if(Array.isArray(search.projects)) {
            renderInspectedList(section,label('Projects considered','Berücksichtigte Projekte'),
                search.projects.map(project=>[project.title,project.projectKey,'#'+project.id].filter(Boolean).join(' · ')));
        }
        var repositories=search.repositories||[];
        renderInspectedList(section,label('Central repositories considered','Berücksichtigte zentrale Repositories'),
            repositories.map(repository=>[
                sourceLocation(repository.repositoryId,null,repository.branch,repository.title),
                repository.sourceCommit?'Commit '+repository.sourceCommit:null,
                repository.modelInspected?label('Model inspected','Modell geprüft'):label('Model not inspected','Modell nicht geprüft')
            ].filter(Boolean).join(' · ')));
    }
    function renderInspectedList(section,title,rows) {
        var count=title+' ('+rows.length+')';
        if(!rows.length) {
            section.append(evidenceText(count));
            return;
        }
        var details=node('details');
        details.className='small mb-2';
        details.append(node('summary',count));
        var items=node('ul');
        rows.forEach(function (text) {
            var item=node('li',text);
            item.className='text-break';
            items.append(item);
        });
        details.append(items);
        section.append(details);
    }
    function admissionReason(kind) {
        var reasons={
            REQUIREMENT:label('Current stored requirement version within the search scope.','Aktuell gespeicherte Anforderungsversion im Suchbereich.'),
            PROJECT:label('Eligible project considered as a destination.','Berücksichtigtes Projekt als mögliches Ziel.'),
            ARCHITECTURE:label('Readable central repository considered as a destination.','Lesbares zentrales Repository als mögliches Ziel.'),
            ARCHITECTURE_REQUIREMENT:label('Requirement text recorded in the source model.','Im Quellmodell erfasster Anforderungstext.'),
            ARCHITECTURE_ELEMENT:label('Element with a recorded name or description in the source model.','Element mit Name oder Beschreibung im Quellmodell.'),
            ARCHITECTURE_RELATION:label('Accepted directed relation with both endpoints in the source model.','Akzeptierte gerichtete Relation mit beiden Endpunkten im Quellmodell.')
        };
        return Object.hasOwn(reasons,kind)?reasons[kind]:null;
    }
    function endpointLabel(endpoint) {
        var organization=endpoint.organization;
        return identity(endpoint.id,endpoint.title)+(organization?' ('+identity(organization.id,organization.title)+')':'');
    }
    function renderCandidate(state,response,capture,candidate) {
        var article=node('article');
        article.className='border-top pt-2 mt-2';
        var key=candidate.requirementKey||candidate.projectKey||candidate.sourceObjectId;
        article.append(node('strong',[key,candidate.title].filter(function(value,index,values){
            return value&&values.indexOf(value)===index;
        }).join(' · ')));
        var repository=response.searchScope?.repositories?.find(item=>item.repositoryId===candidate.repositoryId&&item.branch===candidate.branch);
        var coordinates=[sourceLocation(candidate.repositoryId,candidate.workspaceId,candidate.branch,repository?.title),
            candidate.sourceVersion?label('Source version ','Quellversion ')+candidate.sourceVersion:null,
            candidate.requirementVersionId?label('Requirement version ID ','Anforderungsversion-ID ')+candidate.requirementVersionId:null,
            candidate.sourceObjectId&&candidate.sourceObjectId!==key?label('Source object ','Quellobjekt ')+candidate.sourceObjectId:null,
            candidate.sourceCommit?'Commit '+candidate.sourceCommit:null];
        article.append(evidenceText(coordinates.filter(Boolean).join(' · ')));
        var reason=admissionReason(candidate.kind);
        if(reason) article.append(evidenceText(label('Admission reason','Aufnahmegrund')+' · '+reason));
        if(candidate.organization) article.append(evidenceText(label('Recorded responsible organization','Erfasste verantwortliche Organisation')
            +' · '+identity(candidate.organization.id,candidate.organization.title)));
        if(candidate.relation) {
            var relation=candidate.relation;
            article.append(evidenceText(label('Source ','Quelle ')+endpointLabel(relation.source)+' → '+relation.type
                +' → '+label('Target ','Ziel ')+endpointLabel(relation.target)));
            if(relation.provenance) article.append(evidenceText(label('Recorded relation provenance','Erfasster Relationsbeleg')+' · '+relation.provenance));
        }
        var classifications=de?{DUPLICATE:'Duplikat',CHANGE:'Änderung',ADDITION:'Ergänzung',CONFLICT:'Konflikt',NONE:'Kein Bezug'}
            :{DUPLICATE:'Duplicate',CHANGE:'Change',ADDITION:'Addition',CONFLICT:'Conflict',NONE:'No relationship'};
        var assessment=classifications[candidate.classification]||label('Not assessed','Nicht bewertet');
        article.append(node('p',assessment+(candidate.rationale?' — '+candidate.rationale:'')));
        var quotes=candidate.quotes||[];
        var quoteLabels=quotes.length===1?[label('Exact text in both records','Identischer Wortlaut in beiden Texten')]
            :[label('Incoming text','Eingabetext'),label('Source evidence','Quellbeleg')];
        quotes.forEach(function(quote,index){article.append(evidenceText(quoteLabels[index]),node('blockquote',quote));});
        var local=candidate.repositoryId===response.scope?.repositoryId
            && (candidate.workspaceId||'')===(response.scope?.workspaceId||'') && candidate.branch===response.scope?.branch;
        if(candidate.classification!=='NONE'&&local) {
            if(!state.options.versionTarget&&candidate.requirementId&&candidate.requirementVersionId&&candidate.contentHash){
                article.append(button(state,label('New version','Neue Version'),'CHANGE',candidate,capture,response),
                    button(state,label('Link existing requirement','Bestehende Anforderung verknüpfen'),'LINK',candidate,capture,response));
            } else if(candidate.projectId) article.append(button(state,label('Add to this project','Diesem Projekt hinzufügen'),'NEW',candidate,capture,response));
        }
        var linkText=candidate.kind==='ARCHITECTURE_RELATION'
            ? label('View source element','Quellelement ansehen') : label('View existing','Bestehenden Stand ansehen');
        var link=node('a',linkText);link.target='_blank';link.rel='noopener';link.className='btn btn-link btn-sm';
        var path=candidate.projectId&&candidate.requirementId?'/projects/'+candidate.projectId+'/requirements/'+candidate.requirementId:'/architecture/editor';
        var url=new URL(window.TaxonomyI18n?.resolveUrl?.(path)||path,window.location.href);
        url.searchParams.set('repositoryId',candidate.repositoryId);url.searchParams.set('workspaceId',candidate.workspaceId||'');url.searchParams.set('branch',candidate.branch);
        if(candidate.sourceCommit) url.searchParams.set('commit',candidate.sourceCommit);
        if(candidate.kind==='ARCHITECTURE_ELEMENT'&&candidate.sourceObjectId)
            url.searchParams.set('element',candidate.sourceObjectId);
        if(candidate.kind==='ARCHITECTURE_RELATION'&&candidate.sourceObjectId)
            url.searchParams.set('element',candidate.relation?.source?.id||candidate.sourceObjectId.split(' ')[0]);
        link.href=url.href;
        article.append(link);
        return article;
    }
    function render(state,response,capture) {
        state.section.replaceChildren(node('h3',label('Review before saving','Prüfung vor dem Speichern')));
        var complete=response.status==='COMPLETE';
        state.section.append(node('p',complete
            ? label('Choose how to use this text. Confirm with “Save selection”.','Wählen Sie, wie Sie diesen Text verwenden möchten. Bestätigen Sie danach mit „Auswahl speichern“.')
            : label('The review is incomplete or unavailable. This is not evidence that no match exists. Review the available candidates and choose explicitly.','Die Prüfung ist unvollständig oder nicht verfügbar. Das bedeutet nicht, dass kein Treffer existiert. Prüfen Sie die verfügbaren Kandidaten und wählen Sie ausdrücklich.')));
        renderSearchScope(state.section,response);
        if(state.options.versionTarget) state.section.append(button(state,
            label('Create a new version of this requirement','Neue Version dieser Anforderung erstellen'),
            'CHANGE',state.options.versionTarget,capture,response));
        var unrelated=[];
        (response.candidates||[]).forEach(function(candidate){
            var article=renderCandidate(state,response,capture,candidate);
            if(candidate.classification==='NONE') unrelated.push(article);
            else state.section.append(article);
        });
        if(unrelated.length) {
            var details=node('details');
            details.className='mb-2 mt-2';
            details.append(node('summary',label('Candidates with no supported relationship ','Kandidaten ohne belegten Bezug ')+'('+unrelated.length+')'),
                ...unrelated);
            state.section.append(details);
        }
        state.section.append(button(state,label('Create a separate new requirement','Separate neue Anforderung erstellen'),'NEW',null,capture,response));
        var help=node('a',label('How requirement review works','So funktioniert die Anforderungsprüfung'));
        var helpPath='/?lang='+(de?'de':'en')+'#help/PROJECT_REQUIREMENT_PORTFOLIO/requirement-intake';
        help.href=window.TaxonomyI18n?.resolveUrl?.(helpPath)||helpPath;help.target='_blank';help.rel='noopener noreferrer';
        help.className='d-block mt-2 small';state.section.append(help);
        var stop=node('button',label('Continue editing text','Text weiterbearbeiten'));stop.type='button';stop.className='btn btn-outline-secondary btn-sm mt-2';stop.dataset.intakeAction='edit';
        stop.addEventListener('click',function(){cancel(state);state.options.textElement.focus();});state.section.append(stop);
    }
    function hasReviewText(input) {
        if (input.value.trim()) return true;
        input.setCustomValidity(label('Enter the requirement text.','Geben Sie den Anforderungstext ein.'));
        input.focus();
        input.reportValidity();
        return false;
    }

    async function showReview(state) {
        if (!hasReviewText(state.options.textElement)) return;
        // An explicit retry can recover a failed lookup for unchanged text.
        if (state.response && state.response.value.status !== 'COMPLETE') state.response = null;
        state.section.focus();
        // Focusing the review can commit a text control's native change event.
        window.clearTimeout(state.timer);
        var cancellation = state.cancellation;
        var attempt = {};
        state.reviewAttempt = attempt;
        updateSubmitLabel(state);
        try {
            await review(state);
            if (state.cancellation === cancellation && document.activeElement === state.section) {
                state.section.scrollIntoView?.({block:'start'});
            }
        } finally {
            if (state.reviewAttempt === attempt) {
                state.reviewAttempt = null;
                updateSubmitLabel(state);
            }
        }
    }

    async function prepare(form,payload,projectId) {
        var state=forms.get(form);
        if(!state) throw new Error(label('Requirement review is not ready.','Die Anforderungsprüfung ist nicht bereit.'));
        if(projectId!==undefined && typeof state.options.projectId!=='function') state.options.projectId=projectId;
        if(payload.text!==state.options.textElement.value) return null;
        if (!hasReviewText(state.options.textElement)) return null;
        if (!state.contextReady && window.TaxonomyArchitectureLifecycle?.ready && !await awaitInitialContext(state)) return null;
        var capture=fingerprint(state,payload.text,project(state));
        var response=await review(state);
        if(!response||!matching(state,capture)) return null;
        var choice=state.selected;
        if(!choice){state.section.focus();choice=await new Promise(function(resolve){state.choose=resolve;});}
        if(!choice||!matching(state,capture)) return null;
        state.selected=null;
        updateSubmitLabel(state);
        state.commandCapture=capture;
        return Object.assign({},choice,{requirement:payload});
    }
    function isCurrent(form) { var state=forms.get(form);return Boolean(state?.commandCapture&&matching(state,state.commandCapture)); }
    async function prepareVersion(form,payload,projectId,requirementId,versionId,contentHash) {
        if(!projectId||!requirementId||!versionId||!/^[0-9a-f]{64}$/i.test(contentHash||''))
            throw new Error(label('The original requirement version is required. Reload its details before changing it.','Die ursprüngliche Anforderungsversion ist erforderlich. Laden Sie vor einer Änderung ihre Details neu.'));
        var state=forms.get(form);
        if(!state) throw new Error('Requirement review is not ready');
        attach(form,{versionTarget:{projectId:Number(projectId),requirementId:Number(requirementId),requirementVersionId:Number(versionId),contentHash:contentHash}});
        var command=await prepare(form,payload,projectId);
        if(command?.choice==='CHANGE'&&(command.requirementId!==Number(requirementId)||command.expectedVersionId!==Number(versionId)||command.expectedContentHash!==contentHash))
            throw new Error(label('The reviewed original version changed.','Die geprüfte ursprüngliche Version wurde geändert.'));
        return command;
    }
    // The fallback hashes exact UTF-8 input on deployments without secure-context WebCrypto.
    async function inputHash(text) {
        var bytes=new TextEncoder().encode(text);
        if(window.crypto?.subtle) return Array.from(new Uint8Array(await window.crypto.subtle.digest('SHA-256',bytes)),b=>b.toString(16).padStart(2,'0')).join('');
        var k=[0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2];
        var h=[0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
        var padded=new Uint8Array(Math.ceil((bytes.length+9)/64)*64);padded.set(bytes);padded[bytes.length]=128;
        var view=new DataView(padded.buffer);view.setUint32(padded.length-8,Math.floor(bytes.length/0x20000000));view.setUint32(padded.length-4,bytes.length*8);
        function r(value,bits){return (value>>>bits)|(value<<(32-bits));}
        for(var offset=0;offset<padded.length;offset+=64){var w=new Uint32Array(64);for(var i=0;i<16;i++)w[i]=view.getUint32(offset+i*4);
            for(i=16;i<64;i++){var s0=r(w[i-15],7)^r(w[i-15],18)^(w[i-15]>>>3),s1=r(w[i-2],17)^r(w[i-2],19)^(w[i-2]>>>10);w[i]=(w[i-16]+s0+w[i-7]+s1)>>>0;}
            var a=h[0],b=h[1],c=h[2],d=h[3],e=h[4],f=h[5],g=h[6],hh=h[7];
            for(i=0;i<64;i++){var t1=(hh+(r(e,6)^r(e,11)^r(e,25))+((e&f)^(~e&g))+k[i]+w[i])>>>0;var t2=((r(a,2)^r(a,13)^r(a,22))+((a&b)^(a&c)^(b&c)))>>>0;hh=g;g=f;f=e;e=(d+t1)>>>0;d=c;c=b;b=a;a=(t1+t2)>>>0;}
            [a,b,c,d,e,f,g,hh].forEach(function(value,index){h[index]=(h[index]+value)>>>0;});}
        return h.map(value=>value.toString(16).padStart(8,'0')).join('');
    }
    window.TaxonomyRequirementIntake={attach:attach,prepare:prepare,prepareVersion:prepareVersion,inputHash:inputHash,isCurrent:isCurrent,setPendingLabel:setPendingLabel};
}());

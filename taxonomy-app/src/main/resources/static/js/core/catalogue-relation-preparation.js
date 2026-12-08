/* Catalogue preparation is an explicit, bounded sequence of durable batches. */
(function () {
    'use strict';
    const byId = suffix => document.getElementById('cataloguePreparation' + suffix);
    const panel = byId('Panel');
    if (!panel) return;
    const t = (key, ...args) => window.TaxonomyI18n.t('catalogue.preparation.' + key, ...args);
    const api = window.TaxonomyCatalogueRelationsApi;
    let current = null, busy = false, stop = false, denied = false;
    let findingPreparation = null, findingOffset = 0, readingFindings = false, findingSequence = 0;

    function allowed() { return !denied && window.TaxonomyRoleSurface?.getContext?.()?.administrator === true; }
    function buttons() {
        const access = allowed();
        byId('Start').disabled = busy || !access;
        byId('Resume').disabled = busy || !access || !current || current.status === 'COMPLETE';
        byId('Refresh').disabled = busy || !access;
        byId('Stop').disabled = !busy || stop;
        for (const field of ['Provider','SourceRoots','PerSource']) byId(field).disabled = busy || !access;
        const untilComplete = byId('UntilComplete');
        if (untilComplete) untilComplete.disabled = busy || !access;
        byId('Budget').disabled = busy || !access || untilComplete?.checked === true;
        if (byId('Reassess')) byId('Reassess').disabled = busy || !access;
        panel.setAttribute('aria-busy', String(busy));
    }

    function render() {
        byId('Summary').textContent = current ? t('progress', current.completedPairs, current.totalPairs,
            current.reusedPairs || 0, current.logicalRequests || 0) : '';
        if (current?.skippedInsufficientPairs) byId('Summary').textContent += ' ' + t('skippedInsufficient', current.skippedInsufficientPairs);
        if (current?.skippedPublishedPairs) byId('Summary').textContent += ' ' + t('skippedPublished', current.skippedPublishedPairs);
        const counts = current?.outcomeCounts || {};
        byId('Counts').textContent = current ? t('outcomes', counts.SUPPORTED || 0, counts.UNSUPPORTED || 0,
            counts.INSUFFICIENT_EVIDENCE || 0, counts.SOURCE_CONFLICT || 0) : '';
        if (findingPreparation !== current?.id) {
            findingPreparation = current?.id; findingOffset = 0; findingSequence++;
            readingFindings = false;
            byId('FindingsResults')?.replaceChildren();
            if (byId('FindingsStatus')) byId('FindingsStatus').textContent = '';
            if (byId('FindingsMore')) byId('FindingsMore').hidden = true;
        }
        buttons();
    }

    function node(tag, text, css) {
        const element = document.createElement(tag);
        if (text != null) element.textContent = text;
        if (css) element.className = css;
        return element;
    }

    async function loadFindings(more) {
        if (!allowed() || !current || (more && readingFindings) || !api.outcomes) return;
        const id = current.id, sequence = ++findingSequence;
        const outcome = byId('Outcome').value;
        const offset = more ? findingOffset : 0;
        const results = byId('FindingsResults'), feedback = byId('FindingsStatus'), next = byId('FindingsMore');
        if (!more) {findingOffset = 0; results.replaceChildren(); next.hidden = true;}
        readingFindings = true; next.disabled = true; feedback.textContent = t('loadingFindings');
        try {
            const response = await api.outcomes(id, outcome, offset);
            if (!response.ok) throw Object.assign(new Error('HTTP ' + response.status),{status:response.status});
            const entries = await response.json();
            if (!allowed() || current?.id !== id || sequence !== findingSequence) return;
            if (!Array.isArray(entries)) throw new Error(t('invalidResponse'));
            if (!more) results.replaceChildren();
            for (const entry of entries) {
                const details = node('details',null,'border rounded p-2 mb-2');
                details.append(node('summary', entry.sourceCode + ' → ' + entry.targetCode + ' · ' + t('outcome.' + entry.outcome)));
                details.append(node('p',entry.rationale,'small mt-2'));
                for (const condition of entry.conditions || []) details.append(node('p',condition,'small'));
                for (const evidence of entry.evidence || []) {
                    details.append(node('small', evidence.code + ' · '
                        + window.TaxonomyI18n.t('analysis.preview.evidenceField.' + evidence.field)));
                    details.append(node('blockquote',evidence.quote,'small border-start ps-2 text-break'));
                }
                results.append(details);
            }
            findingOffset = offset + entries.length;
            next.hidden = entries.length < 25;
            feedback.textContent = t(entries.length || more ? 'findingsLoaded' : 'noFindings', findingOffset);
        } catch (error) {
            if (allowed() && current?.id === id && sequence === findingSequence) feedback.textContent = t('failed',error.message);
        } finally {
            if (sequence === findingSequence) {readingFindings = false; next.disabled = false;}
        }
    }

    async function decode(response) {
        if (response.status === 204) return null;
        const body = await response.json().catch(() => ({}));
        if (!response.ok) {
            const error = new Error(errorDetail(body.code || body.message || body.detail || ('HTTP ' + response.status)));
            error.status = response.status;
            throw error;
        }
        if (!body.id || !['READY','RUNNING','FAILED','COMPLETE'].includes(body.status))
            throw new Error(t('invalidResponse'));
        return body;
    }

    function showError(error) {
        if ([401,403].includes(error.status)) {
            denied = true; current = null;
            byId('Status').textContent = t('permission');
        } else {
            byId('Status').textContent = t(error.status === 409 ? 'conflict' : 'failed', error.message || '');
        }
    }

    function errorDetail(value) {
        const key = 'error.' + value, translated = t(key);
        return translated === 'catalogue.preparation.' + key ? value : translated;
    }

    function stateMessage() {
        if (!current) return t('empty');
        return current.status === 'FAILED' ? t('failed', errorDetail(current.lastError || ''))
            : t('state.' + current.status);
    }

    function populateProviders() {
        const select = byId('Provider'), selected = select.value;
        const source = document.getElementById('providerSelect');
        if (!source?.options?.length) return;
        select.replaceChildren();
        const automatic = document.createElement('option');
        automatic.value = ''; automatic.textContent = t('activeProvider'); select.append(automatic);
        for (const item of Array.from(source.options)) {
            if (!item.value || ['LOCAL_ONNX','MANUAL','MOCK'].includes(item.value)) continue;
            const option = document.createElement('option');
            option.value = item.value; option.textContent = item.textContent; select.append(option);
        }
        const values = Array.from(select.options).map(item => item.value);
        select.value = values.includes(selected) ? selected : values.includes(source.value) ? source.value : '';
    }

    function renderRelease(coverage, status) {
        if (!byId('ReleaseStatus')) return;
        byId('ReleaseStatus').textContent = coverage
            ? t('releaseNodes', coverage.catalogueNodes, coverage.nodesWithSourceReference)
            : t(status);
        byId('ReleaseProcesses').textContent = coverage
            ? t('releaseProcesses', coverage.businessProcesses, coverage.processesWithSourceReference,
                coverage.processesWithPublicationEvidence) : '';
        byId('ReleaseRelations').textContent = coverage
            ? t('releaseRelations', coverage.publishedRelations, coverage.relationsWithPublicationEvidence,
                coverage.nispMatches) : '';
        const plan = coverage?.standardPlan;
        if (byId('StandardPlan')) byId('StandardPlan').textContent = plan
            ? t('standardPlan', plan.perSource, plan.total, plan.supported, plan.insufficient, plan.open) : '';
        if (byId('PlanIndex')) byId('PlanIndex').hidden = !plan;
        byId('ReleaseIndex').hidden = !coverage;
        if (byId('ReviewIndex')) byId('ReviewIndex').hidden = !coverage;
        const fitSm = coverage?.fitSm;
        byId('FitSmSummary').textContent = fitSm
            ? t('fitSmSummary', fitSm.processes, fitSm.statements, fitSm.mappedStatements, fitSm.openStatements, fitSm.partiallyMappedStatements || 0) : '';
        byId('FitSmIndex').hidden = !fitSm;
    }

    async function refreshRelease() {
        if (!api.release || !byId('ReleaseStatus')) return;
        renderRelease(null, 'releaseLoading');
        try {
            const response = await api.release();
            if (!response.ok) throw new Error('HTTP ' + response.status);
            const coverage = response.status === 204 ? null : await response.json();
            if (allowed()) renderRelease(coverage, 'releaseUnavailable');
        } catch {
            if (allowed()) renderRelease(null, 'releaseError');
        }
    }

    async function refresh() {
        if (busy || !allowed()) return;
        busy = true; buttons(); byId('Status').textContent = t('loading');
        try {
            const [loaded] = await Promise.all([
                (current ? api.read(current.id) : api.latest()).then(decode), refreshRelease()
            ]);
            if (!allowed()) return;
            current = loaded;
            byId('Status').textContent = stateMessage();
        } catch (error) { showError(error); }
        finally { busy = false; render(); }
    }

    async function run(create) {
        if (busy || !allowed() || (!create && !current)) return;
        const budget = Number(byId('Budget').value), perSource = Number(byId('PerSource').value);
        const untilComplete = byId('UntilComplete')?.checked === true;
        if ((!untilComplete && (!Number.isInteger(budget) || budget < 1 || budget > 100))
                || (create && (!Number.isInteger(perSource) || perSource < 1 || perSource > 12))) {
            byId('Status').textContent = t('invalidBudget'); return;
        }
        busy = true; stop = false; buttons();
        let used = 0;
        try {
            if (create) {
                byId('Status').textContent = t('creating');
                const sourceRoots = [...new Set(byId('SourceRoots').value.split(/[\s,;]+/).filter(Boolean))];
                current = await decode(await api.create({sourceRoots,perSource,provider:byId('Provider').value || null,
                    skipPublished:byId('Reassess')?.checked !== true, skipInsufficientEvidence:byId('Reassess')?.checked !== true}));
                if (!current) throw new Error(t('invalidResponse'));
            }
            while ((untilComplete || used < budget) && !stop && allowed() && current.status !== 'COMPLETE') {
                byId('Status').textContent = untilComplete ? t('runningToEnd', used + 1) : t('running', used + 1, budget);
                const previous = current;
                render();
                current = await decode(await api.advance(current.id));
                if (!current) throw new Error(t('invalidResponse'));
                render();
                if (current.status === 'FAILED' || current.status === 'RUNNING') {
                    byId('Status').textContent = stateMessage(); return;
                }
                if (untilComplete && current.status !== 'COMPLETE' && (current.id !== previous.id
                        || !Number.isInteger(current.completedPairs) || !(current.completedPairs > previous.completedPairs))) {
                    byId('Status').textContent = t('noProgress'); return;
                }
                used++;
            }
            if (!allowed()) { current = null; byId('Status').textContent = t('permission'); }
            else byId('Status').textContent = t(current.status === 'COMPLETE' ? 'complete' : stop ? 'paused' : 'budgetReached');
        } catch (error) { showError(error); }
        finally { busy = false; render(); }
    }

    byId('UntilComplete')?.addEventListener('change', buttons);
    byId('Start').addEventListener('click', () => run(true));
    byId('Resume').addEventListener('click', () => run(false));
    byId('Refresh').addEventListener('click', refresh);
    byId('Stop').addEventListener('click', () => {stop = true; byId('Status').textContent = t('stopping'); buttons();});
    byId('Findings')?.addEventListener('toggle', () => {if (byId('Findings').open) return loadFindings(false);});
    byId('Outcome')?.addEventListener('change', () => loadFindings(false));
    byId('FindingsMore')?.addEventListener('click', () => loadFindings(true));
    panel.addEventListener('toggle', () => {if (panel.open) {populateProviders(); return refresh();}});
    document.addEventListener('taxonomy:roles-ready', () => {
        denied = false;
        if (!allowed()) {stop = true; current = null; byId('Status').textContent = t('permission');}
        render();
    });
    window.TaxonomyRoleSurface?.ready?.then(() => {render(); if (panel.open) refresh();});
    render();
}());

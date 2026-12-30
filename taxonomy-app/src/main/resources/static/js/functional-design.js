/* Explore the captured functional design without deriving paths from the catalogue diagram. */
(function () {
    'use strict';

    function element(tag, value, className) {
        const node = document.createElement(tag);
        if (value) node.textContent = value;
        if (className) node.className = className;
        return node;
    }

    function button(label, activate) {
        const control = element('button', label, 'btn btn-sm btn-outline-primary');
        control.type = 'button';
        control.addEventListener('click', activate);
        return control;
    }

    function render(panel, data, selectNode) {
        if (!panel) return;
        const design = data?.functionalDesign;
        panel.hidden = !design;
        panel.open = false;
        panel.querySelector('.functional-questions')?.remove();
        if (!design) return;

        const t = (key, ...args) => window.TaxonomyI18n.t('workbench.design.' + key, ...args);
        const get = id => panel.querySelector('#' + id);
        const selector = get('functionalStep');
        const detail = get('functionalStepDetail');
        const source = get('functionalSource');
        const sourceText = get('functionalSourceText');
        const original = data.requirementText || '';
        const steps = design.steps || [];
        const byId = new Map(steps.map(step => [step.id, step]));
        const transfers = design.transfers || [];
        const unassessed = design.unassessedSources || [];
        const gaps = design.gaps || [];
        const nodes = data.scene?.nodes || [];

        function validSpan(span) {
            return Number.isInteger(span?.start) && Number.isInteger(span.end) && span.start >= 0
                && span.end > span.start && span.end <= original.length && original.slice(span.start, span.end) === span.exactText;
        }
        function sourceButton(span) {
            const control = button(t('showSource'), () => {
                const marked = element('mark', span.exactText);
                marked.tabIndex = -1;
                sourceText.replaceChildren(document.createTextNode(original.slice(0, span.start)), marked,
                    document.createTextNode(original.slice(span.end)));
                source.hidden = false;
                source.open = true;
                marked.focus();
                marked.scrollIntoView({block: 'nearest'});
            });
            control.setAttribute('aria-controls', 'functionalSourceText');
            return control;
        }
        function closeSource() {
            source.open = false;
            source.hidden = true;
            sourceText.replaceChildren();
        }
        function provenance(record) {
            const origin = record.derivation;
            if (!origin) return '';
            return origin.fragment ? t('origin.FRAGMENT', window.TaxonomyI18n.t(
                'analysis.preview.fragments.' + origin.fragment), origin.version) : t('origin.' + origin.origin);
        }
        // Put the distinguishing object first so a narrow selector still identifies the item.
        const actions = new Set();
        const repeated = new Set();
        for (const step of steps) {
            if (actions.has(step.action)) repeated.add(step.action);
            actions.add(step.action);
        }
        function stepLabel(step) {
            if (step.object && repeated.has(step.action))
                return [step.id, step.object, step.actor, step.role, step.action].filter(Boolean).join(' · ');
            if (step.derivation?.origin === 'EXPLICIT' || step.derivation?.origin === 'PATTERN')
                return [step.id, step.actor, step.role, step.action].filter(Boolean).join(' · ');
            return [step.role || step.actor, step.action].filter(Boolean).join(' · ');
        }
        function showStep(id, focus) {
            detail.replaceChildren();
            closeSource();
            const step = byId.get(id);
            if (!step) return;
            selector.value = id;
            const heading = element('h3', step.action, 'h5');
            heading.id = 'functionalStepHeading';
            heading.tabIndex = -1;
            const fields = element('dl', null, 'functional-fields');
            function row(key, value) {
                if (value) fields.append(element('dt', t(key)), element('dd', value));
            }
            row('kind', t('kind.' + step.kind));
            row('origin', provenance(step));
            const pattern = step.derivation?.origin === 'PATTERN';
            row(pattern ? 'patternActor' : 'actor', step.actor || t('open'));
            row('role', step.role);
            row('object', step.object || t('open'));
            row('input', step.inputState);
            row('output', step.outputState);
            row('condition', step.condition);
            detail.append(heading, fields);
            if (validSpan(step.source)) {
                detail.append(element('blockquote', step.source.exactText, 'functional-quote'), sourceButton(step.source));
            }

            const ordered = steps.filter(other => other.follows === id || step.follows === other.id);
            if (ordered.length) {
                const suggested = pattern || ordered.some(other => other.derivation?.origin === 'PATTERN');
                detail.append(element('h4', t(suggested ? 'patternSequence' : 'sequence'), 'h6 mt-3'));
                const list = element('ul', null, 'functional-links');
                for (const other of ordered) {
                    const forward = other.follows === id;
                    const item = element('li');
                    item.append(button(t(forward ? 'nextStep' : 'previousStep', stepLabel(other)), () => showStep(other.id, true)));
                    const evidence = forward ? other.source : step.source;
                    if (validSpan(evidence)) item.append(sourceButton(evidence));
                    list.append(item);
                }
                detail.append(list);
            }
            const linked = transfers.filter(edge => byId.has(edge.fromStep) && byId.has(edge.toStep)
                && (edge.fromStep === id || edge.toStep === id));
            if (linked.length) {
                detail.append(element('h4', t('transfers'), 'h6 mt-3'));
                const list = element('ul', null, 'functional-links');
                for (const edge of linked) {
                    const outgoing = edge.fromStep === id;
                    const next = byId.get(outgoing ? edge.toStep : edge.fromStep);
                    const item = element('li');
                    item.append(element('span', [edge.object, edge.state, edge.reference, provenance(edge)].filter(Boolean).join(' · ')),
                        button(t(outgoing ? 'to' : 'from', stepLabel(next)), () => showStep(next.id, true)));
                    if (validSpan(edge.source)) item.append(sourceButton(edge.source));
                    list.append(item);
                }
                detail.append(list);
            } else if (step.kind === 'FUNCTION') {
                detail.append(element('p', t('noHandoff'), 'small mt-3 mb-1'));
            }
            // A shared passage is navigable evidence, not a component assignment or a graph edge.
            const related = validSpan(step.source) ? nodes.filter(node =>
                data.nodeEvidence?.[node.id]?.contributions?.some(({quote}) => {
                    if (!quote || !step.source.exactText.includes(quote)) return false;
                    const first = original.indexOf(quote);
                    return first >= step.source.start && first + quote.length <= step.source.end
                        && original.lastIndexOf(quote) === first;
                })) : [];
            if (related.length) {
                detail.append(element('h4', t('catalogue'), 'h6 mt-3'));
                const links = element('div', null, 'd-flex flex-wrap gap-2');
                for (const node of related) links.append(button(node.id + ' · ' + node.label, () => {
                    panel.open = false;
                    selectNode(node.id);
                }));
                detail.append(links);
            }
            if (focus) heading.focus();
        }

        panel.open = true;
        get('downloadFunctionalDesign').hidden = !steps.length;
        const reviewOnly = steps.length && !transfers.length && steps.every(step =>
            step.kind === 'CONSTRAINT' || step.kind === 'QUALITY');
        get('functionalSummary').textContent = reviewOnly
            ? window.TaxonomyI18n.t('analysis.preview.fragments.reviewItems', steps.length)
            : t('summary', steps.length, transfers.length);
        get('functionalStepLabel').textContent = t(reviewOnly ? 'chooseItem' : 'choose');
        const status = t(design.status === 'PARTIAL' ? 'partial' : 'proposed');
        get('functionalStatus').textContent = nodes.length ? status : status + ' ' + t('noCatalogue');
        selector.replaceChildren(...steps.map(step => new Option(stepLabel(step), step.id)));
        selector.hidden = !steps.length;
        get('functionalStepLabel').hidden = !steps.length;
        selector.onchange = () => showStep(selector.value, false);
        showStep(steps[0]?.id, false);

        const openIssues = get('functionalGaps');
        const questions = (design.reviewQuestions || []).filter(item =>
            item?.question?.trim() && validSpan(item.source));
        if (questions.length) {
            const review = element('details', null, 'functional-questions mt-3');
            review.append(element('summary', t('reviewQuestions', questions.length)));
            const items = element('ul', null, 'functional-links my-2');
            for (const {source, question} of questions) {
                const row = element('li', question + ' ');
                const jump = sourceButton(source);
                jump.setAttribute('aria-label', t('questionSource', question));
                row.append(jump);
                items.append(row);
            }
            review.append(items);
            openIssues.before(review);
        }
        openIssues.hidden = !gaps.length && !unassessed.length;
        openIssues.open = false;
        get('functionalGapSummary').textContent = t('gaps', gaps.length, unassessed.length);
        const list = get('functionalGapList');
        list.replaceChildren(...gaps.map(gap => element('li', gap)));
        for (const span of unassessed) {
            if (!validSpan(span)) continue;
            const row = element('li', span.exactText);
            row.append(document.createTextNode(' '), sourceButton(span));
            list.append(row);
        }
        const clarify = get('functionalClarify');
        const link = window.TaxonomyArchitectureWorkflow?.snapshotLinks(data)?.architectureQuestions;
        clarify.hidden = !link;
        if (link) clarify.href = link;
        else clarify.removeAttribute('href');
    }

    window.TaxonomyFunctionalDesign = Object.freeze({render});
})();

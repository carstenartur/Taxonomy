/* Reusable preview hosts. The caller owns retrieval, scope selection and the editor. */
(function () {
    'use strict';

    // A view change within a source keeps its camera. A new source gets a fresh controller.
    function graph(host, options) {
        let owner, lastModel, source, active = false;

        function destroy() {
            owner?.destroy();
            owner = lastModel = source = null;
            active = false;
            host?.replaceChildren();
        }

        function present(model, {visible = true, sourceKey = model.sourceKey, layoutNodes, fitIfUnchanged = false} = {}) {
            if (owner && source !== sourceKey) destroy();
            if (!owner) {
                if (!visible || !host || !window.TaxonomyImpactMap?.render) return;
                owner = window.TaxonomyImpactMap.render(host, model.includedElements, model.includedRelationships,
                    {...options, layoutNodes});
                source = sourceKey;
                lastModel = model;
                active = Boolean(owner);
                return;
            }
            if (active && !visible) owner.setActive(false);
            if (model !== lastModel) {
                owner.update(model.includedElements, model.includedRelationships, {layoutNodes, fitIfUnchanged});
                lastModel = model;
            }
            if (!active && visible) owner.setActive(true);
            active = visible;
        }

        return Object.freeze({present, destroy});
    }

    // Each edition inherits the previous files and replaces only the models it republishes.
    // Resolve only the declared edition and IDs, never a path supplied by a review.
    function publishedModels(editions) {
        const index = new Map(), latest = new Map();
        for (const [edition, ids] of editions) {
            for (const id of ids) latest.set(id, '/architecture-fragments/' + edition + '/' + id + '.xml');
            index.set(edition, new Map(latest));
        }
        return match => match.status === 'SUGGESTED' && index.get(match.version)?.get(match.id);
    }

    const firstPublished = ['APPLICATION_DECISION', 'EVIDENCE_ASSIGNMENT', 'WAITLIST_OFFER', 'RESOURCE_BOOKING'];
    const referencePath = publishedModels([
        ['c3-fragments-v2', firstPublished],
        ['c3-fragments-v3', [...firstPublished, 'ARCHIVE_TRANSFER', 'PROCUREMENT_AWARD', 'DATA_CATALOGUE', 'ATTRIBUTE_ACCESS_DECISION']],
        ['c3-fragments-v4', ['PROCUREMENT_AWARD', 'BACKGROUND_JOB']],
        ['c3-fragments-v5', ['CONTINUITY_ACCESS', 'PROTECTED_COLLABORATION', 'SERVICE_RECOVERY']],
        ['c3-fragments-v6', []],
        ['c3-fragments-v7', []]
    ]);

    // No global element IDs. The same projection can be used in a read-only surface
    // by leaving out the optional callback that selects an exact passage in an editor.
    function fragments(region, model, {enabled, submittedText = '', element, label, t, onSource}) {
        if (!region) return;
        region.replaceChildren();
        region.hidden = !enabled;
        if (region.hidden) return;
        const questions = (model.functionalPreview?.reviewQuestions || []).filter(item =>
            item?.question?.trim() && validSource(item.source));
        const origins = new Set((model.functionalPreview?.steps || []).map(step => step.derivation?.origin));
        renderFragments(model.architectureFragments, model.nodes);
        if (questions.length) {
            const details = element('details', null, 'mb-2');
            details.append(element('summary', t('fragments.reviewQuestions', questions.length)));
            const list = element('ul', null, 'small text-break');
            for (const {source, question} of questions) {
                const item = element('li', question + ' ');
                item.append(fragmentSourceButton(source, question)
                    || element('q', source.exactText, 'd-block'));
                list.append(item);
            }
            details.append(list);
            region.append(details);
        }
        renderReusableDesign(model.functionalPreview, model.organizationBlocks);

        function validSource(span) {
            return Number.isInteger(span?.start) && Number.isInteger(span.end) && span.start >= 0
                && span.end > span.start && span.end <= submittedText.length
                && submittedText.slice(span.start, span.end) === span.exactText;
        }

        function fragmentSourceButton(span, roleName) {
            if (!onSource || !validSource(span)) return null;
            const button = element('button', t('fragments.showSource'), 'btn btn-link btn-sm px-0');
            button.type = 'button';
            button.setAttribute('aria-label', t('fragments.showRoleSource', roleName));
            button.addEventListener('click', () => onSource(span, submittedText));
            return button;
        }

        function catalogueStateLabel(state) {
            return state === 'draft' || state === 'approved' ? t('fragments.catalogueState.' + state) : state;
        }

        function renderReferenceKnowledge(details, match) {
            const german = (window.TaxonomyI18n.getLocale?.() || document.documentElement.lang).toLowerCase().startsWith('de');
            const sections = [
                ['referenceKnowledge', match.references, reference => {
                    const item = element('li', t('fragments.role.' + reference.role) + ' · '
                        + (german ? reference.statementDe : reference.statementEn));
                    const citation = [reference.title, reference.edition, reference.locator].filter(Boolean).join(' · ');
                    const linked = /^https:\/\/[a-z0-9]/i.test(reference.url);
                    const source = element(linked ? 'a' : 'span', citation);
                    if (linked) source.href = reference.url;
                    item.append(element('br'), source);
                    return item;
                }],
                ['checks', match.checks, text => element('li', german ? text.de : text.en)],
                ['questions', match.questions, text => element('li', german ? text.de : text.en)]
            ];
            for (const [key, records, renderItem] of sections) {
                if (!records?.length) continue;
                details.append(element('h3', t('fragments.' + key), 'h6 mt-2'));
                const list = element('ul', null, 'small');
                records.forEach(record => list.append(renderItem(record)));
                details.append(list);
            }
        }

        function renderReusableDesign(design, blocks) {
            function itemWithSource(label, span) {
                const item = element('li', label + ' ');
                const button = span && fragmentSourceButton(span, label);
                if (button) item.append(button);
                return item;
            }
            for (const block of blocks || []) {
                const details = element('details', null, 'mb-2');
                const title = block.title + ' · ' + block.version;
                details.append(element('summary', title), element('p',
                    t('fragments.org.' + block.policy, block.targetOrgId, block.ruleOrgId), 'small mb-1'));
                const list = element('ul', null, 'small');
                list.append(itemWithSource(block.evidence.exactText, block.evidence));
                for (const node of block.elements) list.append(element('li', node.code + ' · ' + node.title));
                for (const edge of block.relations) {
                    list.append(element('li', [edge.sourceCode, edge.type, edge.targetCode].join(' → ')));
                }
                details.append(list);
                region.append(details);
            }
            if (!design?.steps?.length) return;
            const details = element('details', null, 'mb-2');
            const review = origins.has('PATTERN') ? 'fragments.patternReview'
                : origins.has('EXPLICIT') ? 'fragments.sequenceReview' : 'fragments.workflowReview';
            const transfers = design.transfers || [];
            const reviewOnly = !transfers.length && design.steps.every(step =>
                step.kind === 'CONSTRAINT' || step.kind === 'QUALITY');
            const title = reviewOnly ? t('fragments.reviewItems', design.steps.length)
                : t('fragments.workflow', design.steps.length, transfers.length);
            details.append(element('summary', title),
                element('p', t(reviewOnly ? 'fragments.reviewCriteria' : review), 'small mb-1'));
            // One statement about several objects needs one source link. Never group repeated
            // wording at a different offset or hide a connector, state or change of responsibility.
            const first = design.steps[0];
            const shared = !transfers.length && design.steps.length > 1 && validSource(first.source)
                && design.steps.every(step => step.derivation?.origin === 'PATTERN'
                    && step.object && !step.follows && !step.inputState && !step.outputState
                    && validSource(step.source) && step.source.start === first.source.start && step.source.end === first.source.end
                    && ['actor', 'role', 'kind', 'action', 'condition'].every(key => step[key] === first[key]));
            if (shared) {
                const label = [first.actor, first.role, first.action, first.condition].filter(Boolean).join(' · ');
                const kind = reviewOnly ? 'fragments.kind.' + first.kind : 'fragments.patternStep';
                const common = element('p', label, 'small mb-1 text-break');
                common.prepend(element('strong', t(kind) + ' · '));
                const objects = element('ul', null, 'small mb-1 text-break');
                for (const step of design.steps) objects.append(element('li', step.object));
                details.append(common, objects);
                const button = fragmentSourceButton(first.source, label);
                if (button) details.append(button);
                region.append(details);
                return;
            }
            const list = element(reviewOnly ? 'ul' : 'ol', null, 'small text-break');
            for (const step of design.steps) {
                const label = [step.actor, step.role, step.action, step.object, step.condition].filter(Boolean).join(' · ');
                const item = itemWithSource(label, step.source);
                if (step.kind === 'CONSTRAINT' || step.kind === 'QUALITY') {
                    item.prepend(element('strong', t('fragments.kind.' + step.kind) + ' · '));
                } else if (step.derivation?.origin === 'PATTERN') {
                    item.prepend(element('strong', t('fragments.patternStep') + ' · '));
                }
                const prior = step.follows && design.steps.find(other => other.id === step.follows);
                if (prior) {
                    const previous = [prior.id, prior.actor, prior.role, prior.action].filter(Boolean).join(' · ');
                    item.append(element('div', t('fragments.follows', previous), 'text-body-secondary'));
                }
                for (const edge of transfers.filter(link => link.fromStep === step.id)) {
                    const next = design.steps.find(target => target.id === edge.toStep);
                    if (next) item.append(element('div', edge.state + ' → ' + next.action, 'text-body-secondary'));
                }
                list.append(item);
            }
            details.append(list);
            region.append(details);
        }

        function renderFragments(matches, nodes) {
            const textOnly = !matches?.length && !model.organizationBlocks?.length;
            const title = textOnly && (questions.length || origins.has('PATTERN')) ? 'fragments.requirementReview'
                : textOnly && model.functionalPreview?.steps?.length ? 'fragments.sequenceTitle' : 'fragments.heading';
            region.append(element('h2', t(title), 'h6'));
            if (!matches?.length) {
                if (textOnly && !questions.length && !model.functionalPreview?.steps?.length)
                    region.append(element('p', t('fragments.empty'), 'small'));
                return;
            }
            const catalogue = new Map(nodes.map(node => [node.code, node]));
            const ordered = [...matches].sort((left, right) => Number(right.status === 'SUGGESTED') - Number(left.status === 'SUGGESTED'));
            for (const match of ordered) {
                const details = element('details', null, 'mb-2');
                details.append(element('summary', t('fragments.' + match.id) + ' · ' + t('fragments.' + match.status)));
                if (match.localImplementation) {
                    const use = match.localImplementation;
                    details.append(element('p', t('fragments.localUse', use.elementTitle, use.elementId,
                        use.targetOrgTitle, use.ruleOrgTitle), 'small'));
                }
                const list = element('ul', null, 'small mt-1');
                for (const role of match.roles || []) {
                    if (!role.required && !role.evidence) continue;
                    const roleName = t('fragments.role.' + role.id);
                    const item = element('li', roleName + ' · ' + t(role.reviewRole ? 'fragments.specified' : 'fragments.' + role.finding));
                    if (role.evidence) {
                        item.append(element('q', role.evidence.exactText.trim(), 'd-block'));
                        const source = fragmentSourceButton(role.evidence, roleName);
                        if (source) item.append(source);
                    }
                    list.append(item);
                }
                if (list.childElementCount) details.append(element('h3', t('fragments.projectEvidence'), 'h6 mt-2'), list);
                if (match.status === 'SUGGESTED' || match.status === 'INCOMPLETE') renderReferenceKnowledge(details, match);
                if (match.candidates?.length) {
                    details.append(element('p', t('fragments.catalogue'), 'small mb-0'));
                    const bindings = element('ul', null, 'small');
                    for (const candidate of match.candidates) {
                        const node = catalogue.get(candidate.code);
                        bindings.append(element('li', t('fragments.role.' + candidate.role) + ' · '
                            + (node ? label(node) : candidate.code)
                            + (candidate.catalogueState ? ' · ' + catalogueStateLabel(candidate.catalogueState) : '')));
                    }
                    details.append(bindings);
                }
                for (const edge of match.recordedRelationships || []) {
                    details.append(element('p', edge.sourceCode + ' ' + edge.relationType
                        + (edge.bidirectional ? ' ↔ ' : ' → ') + edge.targetCode, 'small'));
                }
                const path = referencePath(match);
                if (path) {
                    const link = element('a', t('fragments.downloadReference'), 'small');
                    link.href = window.TaxonomyI18n.resolveUrl?.(path) || path;
                    link.download = match.id + '.xml';
                    details.append(link);
                }
                region.append(details);
            }
        }
    }

    window.TaxonomyArchitecturePreview = Object.freeze({graph, fragments});
}());

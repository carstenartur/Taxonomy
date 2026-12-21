/* Live architecture presentation. Keep the confirmed source separate from mutable display projections. */
(function () {
    'use strict';

    function create({byId, t, selection, explainNode, selectFragmentSource, rememberPreviewMode,
                     canImport, imports}) {
        let localStatus;
        const current = () => selection.matches(selection.basis);
        const status = byId('analysisPreviewStatus');
        const results = byId('analysisPreviewResults');
        const emptyActions = byId('analysisPreviewEmptyActions');
        const tree = byId('analysisPreviewTree');
        const associations = byId('analysisPreviewAssociations');
        const relationshipView = window.TaxonomyRelationshipEvidence.disclosures(byId('analysisPreviewRelationships'), {
            translate: (key, ...args) => window.TaxonomyI18n.t(key, ...args), label,
            // Prepared-only hypotheses have their own import and review controls below.
            include: edge => edge.previewEvidence.some(item => item.kind === 'RECORDED' || item.kind === 'REVIEWED')
        });
        const preparedRelationships = byId('analysisPreviewPreparedRelationships');
        const retry = byId('analysisPreviewRetry');
        const components = byId('analysisPreviewComponents');
        const graph = byId('analysisPreviewGraph'), graphButton = byId('analysisPreviewGraphButton');
        const layersButton = byId('analysisPreviewLayersButton'), treeButton = byId('analysisPreviewTreeButton');
        const graphFallback = byId('analysisPreviewGraphFallback');
        const graphView = window.TaxonomyArchitecturePreview.graph(graph, {profile:'live', onExplain:requestExplanation});
        let previewModel, architectureMode = 'graph';
        const question = byId('analysisPreviewQuestion'), questionStatus = byId('analysisPreviewQuestionStatus');
        const impactNode = byId('analysisPreviewImpactNode'), impactAction = byId('analysisPreviewImpact');
        let chosenQuestion = false;
        let displayedModel, displayedBasis, displayedQuestion;
        const assessedLabels = new Map();
        const reasonDisclosures = new Map();
        const branchLabels = new Map();
        const componentGroups = new Map();
        let layoutSource;
        const decimal = new Intl.NumberFormat(document.documentElement.lang, {maximumFractionDigits:1});
        const localScore = value => t('localScore', window.TaxonomyPreviewModel.formatLocalScore(value, decimal));
        const unreviewed = node => node.architectureCandidate === true ? t('reviewUnassessed') : '';

        function assessmentLabelText(node, span, assessed = node.architectureCandidate && previewModel?.includedElements.find(item => item.nodeCode === node.code)) {
            const label = assessed?.assessmentLabel || (assessed?.assessedRelevance != null
                ? t('assessed', decimal.format(assessed.assessedRelevance * 100)) : unreviewed(node));
            span.textContent = assessed?.reviewProvisional ? t('reviewProvisional', label) : label;
        }

        function assessmentLabel(node, span = element('span', '', 'analysis-preview-assessed d-inline-block ms-2')) {
            assessmentLabelText(node, span);
            if (!assessedLabels.has(node.code)) assessedLabels.set(node.code, []);
            assessedLabels.get(node.code).push(span);
            return span;
        }

        function requestExplanation(code, button, progress) {
            return explainNode(selection.confirmed, code, key => {
                button.disabled = key === 'reason.generating';
                if (button.disabled) button.setAttribute('aria-busy','true');
                else button.removeAttribute('aria-busy');
                if (progress) progress.textContent = key ? t(key) : '';
            });
        }

        function nodeReasons(code, details = element('details', null, 'analysis-preview-node-reasons')) {
            let body;
            if (!details.children.length) {
                const summary = element('summary', t('reason.show'), 'small');
                summary.setAttribute('aria-label', t('reason.showFor', code));
                body = element('dl', null, 'small mb-1');
                const generate = element('button', t('reason.generate'), 'btn btn-sm btn-outline-secondary');
                generate.type = 'button';
                const progress = element('p', '', 'small mb-1');
                progress.setAttribute('role','status');
                generate.addEventListener('click', () => requestExplanation(code, generate, progress));
                details.append(summary, body, generate, progress);
                details.addEventListener('toggle', () => { if (details.open) fillReasons(code, body); });
            }
            if (!reasonDisclosures.has(code)) reasonDisclosures.set(code, []);
            reasonDisclosures.get(code).push(details);
            if (details.open) fillReasons(code, details.children[1]);
            return details;
        }

        function fillReasons(code, body) {
            const node = selection.confirmed && current() && previewModel?.includedElements.find(item => item.nodeCode === code);
            body.replaceChildren();
            if (!node) return;
            for (const [heading, value] of window.TaxonomyPreviewModel.reasonRows(node, t)) {
                body.append(element('dt', heading), element('dd', value));
            }
        }

        function updateReasons() {
            for (const [code, disclosures] of reasonDisclosures) {
                for (const details of disclosures) if (details.open) fillReasons(code, details.children[1]);
            }
        }

        function responsibility(node, existing = element('small', '', 'taxonomy-responsibility-label d-block')) {
            const assignment = node.responsibility;
            existing.textContent = assignment?.name
                ? window.TaxonomyI18n.t('views.diagram.responsibleUnit', assignment.name) : t('reason.noUnit');
            existing.title = assignment?.sourceId ? window.TaxonomyI18n.t('responsibility.source', assignment.sourceId) : '';
            const unit = window.TaxonomyResponsibilityDisplay?.unit?.(assignment);
            if (unit) existing.style.setProperty('--responsible-unit-color',unit.color);
            return existing;
        }

        function projection() {
            if (!previewModel) return null;
            const selected = question?.value || 'overview';
            if (displayedBasis !== previewModel || displayedQuestion !== selected) {
                displayedModel = window.TaxonomyPreviewModel.perspective(previewModel, selected);
                displayedBasis = previewModel; displayedQuestion = selected;
            }
            const counts = displayedModel.perspective;
            if (questionStatus) questionStatus.textContent = t('questionCounts', counts.nodes, counts.totalNodes,
                counts.relationships, counts.totalRelationships)
                + (selected === 'open' && counts.unknownAssessments ? ' ' + t('unknownAssessments', counts.unknownAssessments) : '')
                + (selected === 'conditions' && counts.unknownConditions ? ' ' + t('unknownConditions', counts.unknownConditions) : '')
                + (selected === 'conditions' && !counts.complete ? ' ' + t('conditionsPartial') : '')
                + (selected !== 'overview' && !counts.nodes ? ' ' + t('questionEmpty') : '');
            return displayedModel;
        }

        function updateImpactAction() {
            if (impactAction) impactAction.disabled = selection.confirmed?.publishedCheckpoint !== true || !selection.confirmed.commit || !current() || !impactNode?.value
                || !window.TaxonomyGraph?.openForNode;
        }

        function renderOtherQuestions(model) {
            if (impactNode) {
                const selected = impactNode.value;
                impactNode.replaceChildren();
                const empty = element('option', t('chooseImpactOrigin')); empty.value = '';
                impactNode.append(empty);
                for (const node of model.includedElements) {
                    const option = element('option', node.title + ' (' + node.nodeCode + ')'); option.value = node.nodeCode;
                    impactNode.append(option);
                }
                impactNode.value = model.includedElements.some(node => node.nodeCode === selected) ? selected : '';
                updateImpactAction();
                const status = byId('analysisPreviewImpactStatus');
                if (status) status.textContent = (selection.confirmed?.publishedCheckpoint !== true || !selection.confirmed.commit) ? t('impactNeedsVersion') : '';
            }
            updateSavedLink();
        }

        function updateSavedLink() {
            const saved = byId('analysisPreviewSavedChanges');
            if (saved) {
                const context = window.TaxonomyAppChrome?.getContext?.();
                const project = context?.project?.id, requirement = context?.requirement?.id;
                const path = /^\d+$/.test(String(project)) && /^\d+$/.test(String(requirement))
                    ? '/projects/' + project + '/requirements/' + requirement : '/projects';
                const url = new URL(window.TaxonomyI18n.resolveUrl?.(path) || path, window.location.href);
                url.searchParams.set('lang', window.TaxonomyI18n.getLocale?.() || document.documentElement.lang || 'en');
                saved.href = window.TaxonomyArchitectureWorkflow?.scopeUrl?.(url.href) || url.href;
            }
        }

        function position(parent, child, index) {
            if (parent.children[index] === child) return;
            const before = parent.children[index];
            if (before) parent.insertBefore(child, before);
            else parent.append(child);
        }

        function matchCaption(node) {
            const kind = window.TaxonomyPreviewModel.hitKind(node);
            const description = node.retrievalProvenance === 'PREPARED_RELATION' ? t('preparedOrigin')
                : node.retrievalProvenance === 'ARCHITECTURE_FRAGMENT' ? t('fragments.origin')
                : node.score == null ? '' : localScore(node.score);
            return [kind && t('hit.' + kind), description].filter(Boolean).join(' · ');
        }

        // Reserve the wrapping height of a provisional percentage in the actual language and
        // font. The CSS sizing text stays outside the displayed and accessible assessment.
        function assessmentSlot(value) {
            const slot = element('small', '', 'analysis-preview-assessed');
            slot.dataset.measure = t('reviewProvisional', t('assessed', decimal.format(99.9)));
            slot.append(value);
            return slot;
        }

        function componentLayout(nodes, byCode, source) {
            if (!components) return;
            const groups = new Map();
            const candidates = nodes.filter(node => node.architectureCandidate === true);
            candidates.sort((a,b) => a.taxonomyRoot.localeCompare(b.taxonomyRoot)
                || (a.sourceOrder ?? Infinity) - (b.sourceOrder ?? Infinity) || a.code.localeCompare(b.code));
            for (const node of candidates) {
                if (!groups.has(node.taxonomyRoot)) groups.set(node.taxonomyRoot, []);
                groups.get(node.taxonomyRoot).push(node);
            }
            const selected = JSON.stringify([window.TaxonomyArchitectureWorkflow?.getScope?.(),
                source.catalogueRevision, source.commit, source.semanticRevision]);
            if (selected !== layoutSource) {
                components.replaceChildren();
                componentGroups.clear();
                layoutSource = selected;
            }
            for (const [root, group] of componentGroups) {
                if (!groups.has(root)) { group.section.remove(); componentGroups.delete(root); }
            }
            if (!groups.size) { components.textContent = t('noComponents'); return; }
            if (!componentGroups.size) components.replaceChildren();
            let column = 0;
            for (const [root, entries] of groups) {
                let group = componentGroups.get(root);
                if (!group) {
                    group = {section:element('section'), list:element('ul'), cards:new Map()};
                    group.section.append(element('h3', byCode.has(root) ? label(byCode.get(root)) : root, 'h6'), group.list);
                    componentGroups.set(root, group);
                }
                position(components, group.section, column++);
                const retained = new Set(entries.map(node => node.code));
                for (const [code, card] of group.cards) {
                    if (!retained.has(code)) { card.row.remove(); group.cards.delete(code); }
                }
                entries.forEach((node, index) => {
                    let card = group.cards.get(node.code);
                    if (!card) {
                        card = {row:element('li'), local:element('small'), assessed:element('span'),
                            responsibility:element('small', '', 'taxonomy-responsibility-label d-block')};
                        card.row.dataset.code = node.code;
                        card.row.append(element('span',label(node),'d-block'), card.local, assessmentSlot(card.assessed), card.responsibility);
                        card.reasons = element('details', null, 'analysis-preview-node-reasons');
                        card.row.append(card.reasons);
                        group.cards.set(node.code,card);
                    }
                    card.local.textContent = matchCaption(node);
                    assessmentLabel(node, card.assessed);
                    responsibility(node,card.responsibility);
                    nodeReasons(node.code, card.reasons);
                    position(group.list, card.row, index);
                });
            }
        }

        function presentArchitecture() {
            const available = Boolean(graph && window.d3 && window.TaxonomyImpactMap?.render);
            const showGraph = available && architectureMode === 'graph';
            const visible = showGraph && !results.hidden;
            const showTree = architectureMode === 'tree';
            if (graph) graph.hidden = !visible;
            if (components) components.hidden = showGraph || showTree;
            tree.hidden = Boolean(treeButton) && !showTree;
            if (byId('analysisPreviewTreeHeading')) byId('analysisPreviewTreeHeading').hidden = !showTree;
            if (byId('analysisPreviewComponentsHeading')) byId('analysisPreviewComponentsHeading').hidden = showTree;
            if (graphButton) {
                graphButton.disabled = !available;
                graphButton.setAttribute('aria-pressed', String(showGraph));
            }
            layersButton?.setAttribute('aria-pressed', String(!showGraph && !showTree));
            treeButton?.setAttribute('aria-pressed', String(showTree));
            for (const button of [graphButton,layersButton,treeButton]) {
                const selected = button?.getAttribute('aria-pressed') === 'true';
                button?.classList.toggle('btn-primary', selected);
                button?.classList.toggle('btn-outline-secondary', !selected);
            }
            if (graphFallback) graphFallback.hidden = available || showTree;
            const view = projection();
            if (!view) return;
            relationshipView.present(view);
            const branches = window.TaxonomyPreviewModel.previewShares(view);
            for (const [code,label] of branchLabels) {
                const share = branches.shares.get(code);
                label.textContent = share > 0 ? t('share.' + branches.kind,decimal.format(share)) : '';
            }
            graphView.present(view, {visible, layoutNodes:previewModel.includedElements});
        }

        function verifiedCount() {
            return previewModel.includedRelationships.filter(edge =>
                edge.previewEvidence.some(item => item.kind === 'REVIEWED')).length;
        }

        function reviewSummary(statusKey, count) {
            // The separate architecture link already announces availability.
            return t(statusKey, count) + ' ' + t('verifiedCount', verifiedCount());
        }

        function applyReview(assessments, report, provisional) {
            if (!previewModel || !selection.confirmed) return;
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, assessments, report?.result?.edges, provisional, true);
            const assessed = new Map(previewModel.includedElements.map(item => [item.nodeCode,item]));
            for (const node of selection.confirmed.nodes) {
                for (const span of assessedLabels.get(node.code) || []) assessmentLabelText(node, span, assessed.get(node.code) || null);
            }
            updateReasons();
            if (question?.value && question.value !== 'overview') renderProjection();
            else presentArchitecture();
        }

        function element(tag, text, className) {
            const node = document.createElement(tag);
            if (text != null) node.textContent = text;
            if (className) node.className = className;
            return node;
        }

        function label(node) {
            const german = (window.TaxonomyContentLanguage?.uiLanguage?.() || document.documentElement.lang).toLowerCase().startsWith('de');
            const name = german ? node.nameDe || node.nameEn : node.nameEn || node.nameDe;
            return name && name !== node.code ? name + ' (' + node.code + ')' : node.code;
        }

        function renderTree(nodes) {
            const byCode = new Map(nodes.map(node => [node.code, node]));
            const children = new Map();
            for (const node of nodes) {
                const parent = byCode.has(node.parentCode) ? node.parentCode : null;
                if (!children.has(parent)) children.set(parent, []);
                children.get(parent).push(node);
            }
            // Put the path to the strongest match first at every level of a wide catalogue.
            const strongest = new Map();
            for (const hit of nodes) {
                let node = hit;
                while (node && hit.score != null && (strongest.get(node.code) ?? -1) < hit.score) {
                    strongest.set(node.code, hit.score);
                    node = byCode.get(node.parentCode);
                }
            }
            for (const group of children.values()) group.sort((a,b) => strongest.get(b.code) - strongest.get(a.code));
            const shares = window.TaxonomyPreviewModel.previewShares(projection());
            function list(parent) {
                const group = element('ul');
                for (const node of children.get(parent) || []) {
                    const item = element('li');
                    item.append(element('span', label(node)));
                    const hit = matchCaption(node);
                    if (hit) item.append(element('small', ' ' + hit, node.score == null ? 'text-body-secondary' : 'analysis-preview-score'));
                    item.append(assessmentLabel(node));
                    const share = shares.shares.get(node.code);
                    const branch = element('small',share > 0 ? t('share.' + shares.kind,decimal.format(share)) : '', 'd-block text-body-secondary');
                    branchLabels.set(node.code,branch);
                    item.append(branch);
                    if (node.architectureCandidate || node.responsibility) item.append(responsibility(node));
                    if (node.architectureCandidate) item.append(nodeReasons(node.code));
                    if (children.has(node.code)) item.append(list(node.code));
                    group.append(item);
                }
                return group;
            }
            tree.replaceChildren(element('p', t('share.help'), 'small text-body-secondary'), list(null));
            return byCode;
        }

        function matchSummary(displayed, recordedCount) {
            let direct = 0, fragments = 0, prepared = 0, other = 0;
            for (const node of displayed) {
                if (node.retrievalProvenance === 'ARCHITECTURE_FRAGMENT') fragments++;
                else if (node.retrievalProvenance === 'PREPARED_RELATION') prepared++;
                else if (window.TaxonomyPreviewModel.hitKind(node) === 'direct') direct++;
                else other++;
            }
            const parts = [t('directMatches', direct)];
            if (fragments) parts.push(t('fragmentElements', fragments));
            if (prepared) parts.push(t('preparedNeighbors', prepared));
            if (other) parts.push(t('otherSuggestions', other));
            if (recordedCount != null) parts.push(t('recordedCount', recordedCount));
            return parts.join(' · ');
        }

        function render(data, model, submittedText, displayed) {
            previewModel = model;
            const methods = {CATALOGUE_LEXICAL:'lexical',CATALOGUE_ONNX:'semantic',CATALOGUE_HYBRID:'hybrid'};
            if (!Object.hasOwn(methods, data.method) || !Array.isArray(data.nodes) || !Array.isArray(data.associations)) {
                throw new Error('Unsupported catalogue preview');
            }
            const fragmentQuestion = byId('analysisPreviewFragmentQuestion');
            if (fragmentQuestion && question) {
                const hasFragment = data.architectureFragments?.some(f => f.status === 'SUGGESTED' && f.candidates?.length);
                fragmentQuestion.hidden = fragmentQuestion.disabled = !hasFragment;
                if (!hasFragment && question.value === 'fragments') question.value = 'overview';
                if (hasFragment && !chosenQuestion && question.value === 'overview') question.value = 'fragments';
            }
            const count = displayed.length;
            retry.hidden = data.method !== 'CATALOGUE_LEXICAL';
            const recordedCount = Array.isArray(data.relationships) ? previewModel.relationships.length : null;
            status.textContent = t('method.' + methods[data.method]) + ' · '
                + (count ? matchSummary(displayed, recordedCount) : t('noMatches'));
            const firstResults = results.hidden;
            results.hidden = !count;
            if (emptyActions) emptyActions.hidden = Boolean(count);
            results.setAttribute('aria-busy', 'false');
            assessedLabels.clear();
            window.TaxonomyAdministrativeCatalogue?.render(data.publicAdministrationRevision, data.administrativeSources);
            window.TaxonomyArchitecturePreview.fragments(byId('analysisPreviewFragments'), data, {
                enabled:byId('analysisArchitectureFragments')?.checked, submittedText,
                element, label, t, onSource:selectFragmentSource
            });
            if (!count) {
                clearResultRegions();
                presentArchitecture();
            } else renderProjection();
            localStatus = status.textContent;
            return firstResults;
        }

        function showConfirmed() {
            status.textContent = localStatus;
            results.hidden = !selection.confirmed;
        }

        function renderProjection() {
            const view = projection();
            if (!view) return;
            reasonDisclosures.clear();
            branchLabels.clear();
            assessedLabels.clear();
            const scroll = [tree, components].filter(Boolean).map(region => [region, region.scrollTop, region.scrollLeft]);
            const byCode = renderTree(view.nodes);
            componentLayout(view.nodes, byCode, view);
            renderPreparedRelationships(view.preparedFocus, byCode, selection.confirmed);
            renderOtherQuestions(view);
            presentArchitecture();
            associations.replaceChildren();
            const pairs = view.associations;
            if (pairs.length) {
                const list = element('ul', null, 'ps-3 mb-0');
                for (const pair of pairs) {
                    const source = byCode.get(pair.sourceCode), target = byCode.get(pair.targetCode);
                    const item = element('li', t('pair', label(source), label(target)));
                    item.append(element('small', t('sharedTerms', pair.sharedTerms.join(', ')), 'd-block text-body-secondary'));
                    list.append(item);
                }
                associations.append(list);
            } else {
                associations.textContent = t(selection.roots.length === 1 ? 'singleRoot' : 'noAssociations');
            }
            const revision = view.catalogueRevision;
            const source = [t('catalogue', /^[0-9a-f]{64}$/.test(revision) ? revision.slice(0,12) : revision)];
            if (view.commit) source.push(t('commit', view.commit.slice(0, 12)));
            if (view.semanticRevision != null) source.push(t('revision', view.semanticRevision));
            byId('analysisPreviewSource').textContent = source.join(' · ');
            byId('analysisPreviewSource').title = [revision,view.commit].filter(Boolean).join(' · ');
            for (const [region, top, left] of scroll) {
                if (top != null) region.scrollTop = top;
                if (left != null) region.scrollLeft = left;
            }
        }

        function renderPreparedRelationships(focus, byCode, source) {
            if (!preparedRelationships) return;
            preparedRelationships.replaceChildren();
            const hypotheses = focus?.hypotheses?.filter(edge => byCode.has(edge.sourceCode) && byCode.has(edge.targetCode)) || [];
            const importKey = hypothesis => JSON.stringify([previewModel?.sourceKey,
                hypothesis.preparationId, hypothesis.id, hypothesis.catalogueRevision]);
            const displayedImports = new Set(hypotheses.map(importKey));
            imports.retain(displayedImports);
            if (!hypotheses.length) {preparedRelationships.textContent = t('noPreparedLinks'); return;}
            const bundledOnly = hypotheses.every(h => h.preparationId === focus.preparationId
                && window.TaxonomyPreviewModel.preparedSourceKey(h) === 'analysis.preview.bundledSource');
            const coverage = bundledOnly ? 'bundledSelection' : focus.complete ? 'preparedComplete' : 'preparedPartial';
            preparedRelationships.append(element('p', t(coverage), 'form-text'));
            for (const hypothesis of hypotheses) {
                const details = element('details', null, 'border rounded p-2 mb-2');
                const key = 'mermaid.relation.' + hypothesis.relationType.toLowerCase().replaceAll('_','.');
                const translated = window.TaxonomyI18n.t(key);
                const type = translated && translated !== key ? translated : hypothesis.relationType;
                details.append(element('summary', t('recordedLink', label(byCode.get(hypothesis.sourceCode)), type, '→',
                    label(byCode.get(hypothesis.targetCode)))));
                details.append(element('small', window.TaxonomyI18n.t(window.TaxonomyPreviewModel.preparedSourceKey(hypothesis)),
                    'd-block text-body-secondary mt-2'));
                const content = window.TaxonomyContentLanguage?.preparedText?.(hypothesis) || hypothesis;
                details.append(element('p', content.rationale, 'small mt-2 mb-1'));
                if (content.conditions?.length) {
                    details.append(element('strong', t('preparedConditions'), 'small'));
                    const conditions = element('ul', null, 'small');
                    content.conditions.forEach(condition => conditions.append(element('li', condition)));
                    details.append(conditions);
                }
                for (const evidence of hypothesis.evidence || []) {
                    details.append(element('small', evidence.code + ' · ' + t('evidenceField.' + evidence.field), 'text-body-secondary'));
                    details.append(element('blockquote', evidence.quote, 'small border-start ps-2 text-break'));
                }
                const publications = window.TaxonomyCataloguePublications?.list(hypothesis);
                if (publications) details.append(publications);
                details.append(element('small', t('preparedRequirementCheck'), 'd-block text-body-secondary'));
                if (canImport()) {
                    const button = element('button', t('preparedImport'), 'btn btn-sm btn-outline-primary mt-2');
                    button.type = 'button'; button.dataset.preparedHypothesis = hypothesis.id; button.disabled = !source;
                    const feedback = element('p', '', 'small mt-1 mb-0'); feedback.setAttribute('role','status');
                    const key = importKey(hypothesis);
                    const submit = imports.bind(key, source, hypothesis, (phase, disabled) => {
                        button.disabled = disabled;
                        feedback.textContent = phase === 'done' ? t('preparedImported')
                            : phase === 'pending' ? t('preparedImporting')
                            : phase === 'failed' ? t('preparedImportFailed') : '';
                    });
                    button.addEventListener('click', () => { if (!button.disabled) return submit(); });
                    details.append(button, feedback);
                }
                preparedRelationships.append(details);
            }
        }

        function clearResultRegions() {
            relationshipView.clear();
            for (const region of [tree, components, associations, preparedRelationships, byId('analysisPreviewSource')])
                region?.replaceChildren();
            if (byId('analysisPreviewSource')) byId('analysisPreviewSource').title = '';
            componentGroups.clear();
            layoutSource = null;
            if (questionStatus) questionStatus.textContent = '';
            impactNode?.replaceChildren();
            if (byId('analysisPreviewImpactStatus')) byId('analysisPreviewImpactStatus').textContent = '';
            updateImpactAction();
        }

        function clearDisplay() {
            window.TaxonomyAdministrativeCatalogue?.render(null, []);
            const fragments = byId('analysisPreviewFragments');
            if (fragments) { fragments.hidden = true; fragments.replaceChildren(); }
            graphView.destroy();
            previewModel = displayedModel = displayedBasis = displayedQuestion = null;
            results.hidden = true;
            results.setAttribute('aria-busy', 'false');
            clearResultRegions();
        }

        function clearDetail() {
            for (const disclosures of reasonDisclosures.values()) for (const details of disclosures) {
                const button = details.children[2];
                if (button) { button.disabled = false; button.removeAttribute('aria-busy'); }
                if (details.children[3]) details.children[3].textContent = '';
            }
            const hadExplanation = previewModel?.includedElements.some(node => node.llmExplanation);
            if (hadExplanation)
                previewModel = window.TaxonomyPreviewModel.withExplanation(previewModel,null,null);
            updateReasons();
            reasonDisclosures.clear();
            updateImpactAction();
            for (const node of previewModel?.nodes || []) {
                for (const span of assessedLabels.get(node.code) || []) span.textContent = unreviewed(node);
            }
            assessedLabels.clear();
            if (hadExplanation || previewModel?.includedElements.some(node => node.assessmentState !== 'UNREVIEWED')
                || previewModel?.includedRelationships.some(edge => edge.previewEvidence.some(item => item.kind === 'REVIEWED'))) {
                previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, {});
                if (question?.value && question.value !== 'overview') renderProjection();
                else presentArchitecture();
            }
            for (const button of preparedRelationships?.querySelectorAll('button') || []) button.disabled = true;
        }

        function explain(code, justification) {
            previewModel = window.TaxonomyPreviewModel.withExplanation(previewModel,code,justification);
            updateReasons();
            presentArchitecture();
        }

        function restoreReview(review) {
            previewModel = window.TaxonomyPreviewModel.withAssessments(previewModel, review.assessments, review.report.result?.edges, false, true);
            renderProjection();
        }

        for (const [button, mode] of [[graphButton,'graph'],[treeButton,'tree'],[layersButton,'layers']]) {
            button?.addEventListener('click', () => {
                if (button.disabled) return;
                architectureMode = mode;
                rememberPreviewMode(mode);
                presentArchitecture();
            });
        }
        question?.addEventListener('change', () => { chosenQuestion = true; renderProjection(); });
        byId('analysisArchitectureFragments')?.addEventListener('change', () => { chosenQuestion = false; });
        impactNode?.addEventListener('change', updateImpactAction);
        impactAction?.addEventListener('click', async () => {
            updateImpactAction();
            if (impactAction.disabled) return;
            const selected = selection.confirmed, code = impactNode.value;
            const expectedContext = {...window.TaxonomyArchitectureWorkflow.getScope(), commit:selection.confirmed.commit};
            impactAction.disabled = true;
            try {
                await window.TaxonomyGraph.openForNode(code, {mode:'enriched',expectedContext,trigger:impactAction});
            } catch (_) {
                if (selected === selection.confirmed && current()) byId('analysisPreviewImpactStatus').textContent = t('impactFailed');
            } finally { updateImpactAction(); }
        });
        byId('analysisWorkspacePreviewJump')?.addEventListener('click', () => {
            const region = architectureMode === 'tree' ? tree : graph && !graph.hidden ? graph : components;
            const target = emptyActions && !emptyActions.hidden ? status : region?.querySelector('svg') || region;
            target?.focus({preventScroll:true});
            target?.scrollIntoView({block:'nearest', behavior:'instant'});
        });

        return Object.freeze({
            render, showConfirmed, clearDetail, clearDisplay, renderProjection, applyReview, restoreReview, explain,
            updateSavedLink, reviewSummary, verifiedCount,
            get mode() { return architectureMode; },
            set mode(mode) { architectureMode = mode; }
        });
    }

    window.TaxonomyPreviewView = Object.freeze({create});
}());

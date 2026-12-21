/* Immutable, source-bound projection shared by the live preview's presentations. */
(function () {
    'use strict';
    const copy = value => Array.isArray(value) ? value.map(copy) : value && typeof value === 'object'
        ? Object.fromEntries(Object.entries(value).map(([key, item]) => [key, copy(item)])) : value;
    function freeze(value) {
        if (value && typeof value === 'object' && !Object.isFrozen(value)) {
            Object.values(value).forEach(freeze);
            Object.freeze(value);
        }
        return value;
    }
    const numeric = (value, maximum) => typeof value === 'number' && Number.isFinite(value)
        && value >= 0 && value <= maximum ? value : null;
    const formatLocalScore = (value, decimal) => value > 0 && value < 0.1
        ? '<' + decimal.format(0.1) : decimal.format(value);

    function create(data, options = {}) {
        const snapshot = copy(data), roots = new Set(options.roots || []);
        const nodes = (snapshot.nodes || []).filter(node => !roots.size || roots.has(node.taxonomyRoot));
        const codes = new Set(nodes.map(node => node.code));
        const associations = (snapshot.associations || []).filter(pair => codes.has(pair.sourceCode) && codes.has(pair.targetCode));
        const sharedTerms = new Map();
        for (const pair of associations) {
            for (const code of [pair.sourceCode, pair.targetCode]) {
                if (!sharedTerms.has(code)) sharedTerms.set(code, new Set());
                for (const term of pair.sharedTerms || []) sharedTerms.get(code).add(term);
            }
        }
        const fragmentSources = new Map();
        for (const fragment of snapshot.architectureFragments || []) {
            if (fragment.status !== 'SUGGESTED') continue;
            for (const candidate of fragment.candidates || []) {
                if (!codes.has(candidate.code)) continue;
                const span = fragment.roles?.find(role => role.id === candidate.role)?.evidence;
                const exact = span && Number.isInteger(span.start) && Number.isInteger(span.end)
                    && span.start >= 0 && span.end > span.start && span.end <= (options.requirement?.length || 0)
                    && options.requirement.slice(span.start, span.end) === span.exactText;
                if (!fragmentSources.has(candidate.code)) fragmentSources.set(candidate.code, []);
                fragmentSources.get(candidate.code).push({id:fragment.id, role:candidate.role, quote:exact ? span.exactText : null});
            }
        }
        const includedElements = nodes.filter(node => node.architectureCandidate === true).map(node => ({
            nodeCode: node.code, taxonomySheet: node.taxonomyRoot,
            title: (String(options.language || 'en').toLowerCase().startsWith('de')
                ? node.nameDe || node.nameEn : node.nameEn || node.nameDe) || node.code,
            localMatchScore: numeric(node.score, 100), assessedRelevance: null, assessmentLabel: null,
            assessmentState: 'UNREVIEWED', retrievalMethod: snapshot.method,
            ...(Number.isInteger(node.searchRank) && node.searchRank > 0 ? {searchRank: node.searchRank} : {}),
            matchedTerms: [...(sharedTerms.get(node.code) || [])], fragmentSources: fragmentSources.get(node.code) || [], ...(node.catalogueOrigin ? {catalogueOrigin: node.catalogueOrigin} : {}),
            ...(node.catalogueTerm ? {catalogueTerm: node.catalogueTerm} : {}),
            ...(node.responsibility ? {responsibility:node.responsibility} : {}),
            retrievalProvenance: node.retrievalProvenance || (node.score != null ? 'DIRECT' : null), sourceOrder: node.sourceOrder
        }));
        const candidates = new Set(includedElements.map(node => node.nodeCode));
        const admitted = edge => candidates.has(edge.sourceCode) && candidates.has(edge.targetCode) && edge.relationType;
        const relationships = (snapshot.relationships || []).filter(admitted);
        const hypotheses = (snapshot.preparedFocus?.hypotheses || []).filter(admitted);
        return freeze({...snapshot, nodes, relationships,
            associations,
            preparedFocus: snapshot.preparedFocus ? {...snapshot.preparedFocus, hypotheses} : null,
            sourceKey: options.sourceKey, textVersion: options.textVersion,
            includedElements, includedRelationships: groupRelationships(relationships, hypotheses, candidates)});
    }

    // Keep rank separate from percentages. A hit stays direct even when it is also
    // another hit's neighbour. Only the original search rows can anchor a lookup.
    function fromRankedHits(hits, relationships, catalogue, options) {
        const nodes = new Map();
        hits.forEach((hit, index) => {
            if (!hit.code || nodes.has(hit.code)) return;
            nodes.set(hit.code, {code:hit.code, nameEn:hit.nameEn || hit.name, nameDe:hit.nameDe,
                taxonomyRoot:hit.taxonomyRoot, architectureCandidate:true, retrievalProvenance:'DIRECT',
                searchRank:index + 1, sourceOrder:index});
        });
        function addNeighbor(code, name) {
            if (!nodes.has(code)) nodes.set(code, {code, nameEn:name, architectureCandidate:true,
                retrievalProvenance:'RECORDED_RELATION', sourceOrder:hits.length + nodes.size});
        }
        for (const edge of relationships) {
            addNeighbor(edge.sourceCode, edge.sourceName);
            addNeighbor(edge.targetCode, edge.targetName);
        }
        // The relation DTO has English display names only. Resolve translated
        // titles and layers from the browser's existing reference catalogue.
        function localize(entries) {
            for (const entry of entries || []) {
                const node = nodes.get(entry.code);
                if (node) {
                    node.taxonomyRoot ||= entry.taxonomyRoot;
                    node.nameDe ||= entry.nameDe;
                    node.nameEn ||= entry.nameEn || entry.name;
                }
                if (entry.children) localize(entry.children);
            }
        }
        if (relationships.length) localize(catalogue);
        return create({method:'CATALOGUE_HYBRID', nodes:[...nodes.values()], relationships}, options);
    }

    function edgeKey(edge) {
        return JSON.stringify([edge.sourceCode, edge.targetCode, edge.relationType, edge.bidirectional === true]);
    }

    // Every snapshot replaces the previous review. Catalogue and prepared evidence retain
    // their identity, even when the same directed edge later acquires requirement evidence.
    function groupRelationships(relationships, hypotheses, candidates, findings, provisional) {
        const edges = new Map();
        function include(edge, kind) {
            const key = edgeKey(edge);
            if (!edges.has(key)) edges.set(key, {
                id: 'preview-' + encodeURIComponent(key), sourceCode: edge.sourceCode, targetCode: edge.targetCode,
                relationType: edge.relationType, bidirectional: edge.bidirectional === true, previewEvidence: []
            });
            edges.get(key).previewEvidence.push({...edge, kind});
        }
        relationships.forEach(edge => include(edge, 'RECORDED'));
        hypotheses.forEach(edge => include(edge, 'PREPARED'));
        for (const edge of Array.isArray(findings) ? findings : []) {
            const part = edge?.contribution, proof = edge?.evidence;
            const source = part?.source?.id, target = edge?.target?.id;
            if (proof?.outcome !== 'VERIFIED' || proof.targetId !== target || !edge.type
                || !['INCOMING','OUTGOING'].includes(edge.direction) || source === target
                || !candidates.has(source) || !candidates.has(target)) continue;
            const incoming = edge.direction === 'INCOMING';
            const preparedEvidence = catalogueGuards(proof, incoming ? target : source, incoming ? source : target, edge.type);
            const conditions = [...new Set([part.condition, proof.condition, ...preparedEvidence.flatMap(item => item.hypothesis.conditions)]
                .filter(value => typeof value === 'string' && value.trim()))];
            include({sourceCode:incoming ? target : source, targetCode:incoming ? source : target,
                relationType:edge.type, status:proof.outcome, provisional:provisional === true,
                reviewedSource:source, reviewedTarget:target, sourceContribution:part.text, sourceQuote:part.quote, sourceCondition:part.condition,
                rationale:proof.rationale, contribution:proof.contribution, quote:proof.quote, necessity:proof.necessity,
                condition:proof.condition, conditions, preparedEvidence, alternativeGroup:proof.alternativeGroup}, 'REVIEWED');
        }
        return [...edges.values()];
    }

    // Final reports include the original endpoints. Compact progress carries the already
    // validated checks without the catalogue document. Never freeze or modify the report itself.
    function catalogueGuards(proof, source, target, type) {
        if (!Array.isArray(proof.preparedEvidence)) return [];
        const guards = [];
        for (const origin of proof.preparedEvidence) {
            const h = origin?.hypothesis;
            if (!h || !Array.isArray(h.conditions) || !Array.isArray(origin.applicability)
                    || h.sourceCode != null && h.sourceCode !== source || h.targetCode != null && h.targetCode !== target
                    || h.relationType != null && h.relationType !== type) continue;
            const {id, preparationId, rationale, conditions, english} = h;
            guards.push(copy({hypothesis:{id, preparationId, rationale, conditions, english}, applicability:origin.applicability}));
        }
        return guards;
    }

    function preparedRows(entry, t) {
        const rows = [];
        function add(label, text) {
            if (typeof text === 'string' && text.trim()) rows.push([t('workbench.ui.detail.' + label), text]);
        }
        for (const {hypothesis, applicability} of entry.preparedEvidence || []) {
            const content = window.TaxonomyContentLanguage?.preparedText?.(hypothesis) || hypothesis;
            add('catalogueHypothesis', hypothesis.id);
            add('preparation', hypothesis.preparationId);
            add('reason', content.rationale);
            for (const [index, condition] of content.conditions.entries()) {
                add('catalogueCondition', condition);
                const check = applicability.find(item => item?.conditionIndex === index);
                if (check?.disposition) add('conditionStatus', t('ui.enum.' + check.disposition));
                add('evidence', check?.requirementQuote);
                add('reason', check?.rationale);
            }
        }
        return rows;
    }

    const assessmentStates = new Set(['UNREVIEWED','QUESTIONED','SUPPORTED','REJECTED','ASSESSED']);
    // Expand only the displayed review. Never feed discoveries into the next request.
    // Each report is authoritative, so withdrawn edges cannot leave orphaned cards.
    function withAssessments(model, assessments, findings, provisional = false, expand = false) {
        const elements = model.includedElements.filter(node => !node.reviewDiscovery);
        const nodes = model.nodes.filter(node => !node.reviewDiscovery);
        const candidates = new Set(elements.map(node => node.nodeCode));
        if (expand && Array.isArray(findings)) {
            const adjacent = new Map(), endpoints = new Map();
            for (const edge of findings) {
                const a = edge?.contribution?.source, b = edge?.target;
                if (edge?.evidence?.outcome !== 'VERIFIED' || edge.evidence.targetId !== b?.id ||
                    !edge.type || !['INCOMING','OUTGOING'].includes(edge.direction) ||
                    ![a?.id,b?.id].every(id => typeof id === 'string' && id.trim())) continue;
                for (const [from,to] of [[a,b],[b,a]]) {
                    if (!adjacent.has(from.id)) adjacent.set(from.id, new Set());
                    adjacent.get(from.id).add(to.id);
                    endpoints.set(to.id,to);
                }
            }
            // Set iteration visits appended IDs as well, including multi-hop findings.
            for (const id of candidates) for (const code of adjacent.get(id) || []) {
                if (candidates.has(code)) continue;
                candidates.add(code);
                const endpoint = endpoints.get(code);
                const title = endpoint.name || endpoint.title || code;
                const taxonomyRoot = endpoint.taxonomyRoot || code.split('-')[0];
                // Relationship evidence resolves labels from model.nodes. Keep the
                // transient catalogue row aligned with the transient layout node.
                nodes.push({code, nameEn:title, nameDe:title, taxonomyRoot,
                    architectureCandidate:true, reviewDiscovery:true, sourceOrder:nodes.length});
                elements.push({nodeCode:code, title, taxonomySheet:taxonomyRoot,
                    reviewDiscovery:true, localMatchScore:null, matchedTerms:[], fragmentSources:[],
                    sourceOrder:elements.length});
            }
        }
        const includedRelationships = groupRelationships(model.relationships, model.preparedFocus?.hypotheses || [],
            candidates, findings, provisional);
        return freeze({...model, nodes, includedRelationships, includedElements: elements.map(node => {
            const assessment = Object.hasOwn(assessments, node.nodeCode) ? assessments[node.nodeCode] : null;
            return {...node, assessmentLabel: assessment?.label || null,
                reviewProvisional: provisional && Boolean(assessment) && assessment.state !== 'UNREVIEWED',
                reviewReason: assessment?.reason || '', reviewQuestion: assessment?.question || '',
                reviewContributions: copy(assessment?.contributions || []),
                assessmentState: !assessment ? 'UNREVIEWED' : assessmentStates.has(assessment.state) ? assessment.state : 'UNKNOWN',
                assessedRelevance: numeric(assessment?.relevance, 1)};
        })});
    }

    function withExplanation(model, code, explanation) {
        return freeze({...model, includedElements:model.includedElements.map(node => code == null || node.nodeCode === code
            ? {...node, llmExplanation:explanation} : node)});
    }

    /** Derived display shares, never a relevance assessment. Each direct candidate contributes once to its path. */
    function branchShares(nodes, weights) {
        const byCode = new Map(nodes.map(node => [node.code,node])), totals = new Map();
        let overall = 0;
        for (const [code, weight] of weights) {
            if (!byCode.has(code) || !Number.isFinite(weight) || weight <= 0) continue;
            overall += weight;
            let current = code;
            const visited = new Set();
            while (byCode.has(current) && !visited.has(current)) {
                visited.add(current);
                totals.set(current, (totals.get(current) || 0) + weight);
                current = byCode.get(current).parentCode;
            }
        }
        return new Map(nodes.map(node => {
            const denominator = byCode.has(node.parentCode) ? totals.get(node.parentCode) : overall;
            return [node.code, denominator > 0 ? 100 * (totals.get(node.code) || 0) / denominator : null];
        }));
    }

    function previewShares(model) {
        // Positive reviews are the stronger basis once present. Otherwise display only local retrieval share.
        const reviewed = model.includedElements.filter(node => node.reviewContributions?.length > 0);
        const weights = new Map((reviewed.length ? reviewed : model.includedElements).map(node =>
            [node.nodeCode, reviewed.length ? node.reviewContributions.length : node.localMatchScore]));
        return {kind:reviewed.length ? 'contributions' : 'local', shares:branchShares(model.nodes, weights)};
    }

    // A hit stays direct when a relationship also points to it. A missing score is not a classification.
    function hitKind(node) {
        const origin = node.retrievalProvenance;
        if (origin === 'DIRECT' || !origin && (node.score != null || node.localMatchScore != null)) return 'direct';
        if (['PREPARED_RELATION', 'RECORDED_RELATION', 'ARCHITECTURE_FRAGMENT'].includes(origin)) return 'indirect';
        return null;
    }

    // Labels identify the provenance of each original statement, even for a scoreless or negative review.
    function reasonRows(node, translate) {
        const method = {CATALOGUE_LEXICAL:'lexical', CATALOGUE_ONNX:'semantic', CATALOGUE_HYBRID:'hybrid'}[node.retrievalMethod];
        const origin = {ARCHITECTURE_FRAGMENT:'fragment', PREPARED_RELATION:'prepared', RECORDED_RELATION:'recorded', ANCESTOR:'ancestor'}[node.retrievalProvenance];
        const rows = [[translate('reason.origin'), translate('reason.' + (origin || method || 'catalogue'))]];
        function add(key, value) {
            if (typeof value === 'string' && value.trim()) rows.push([translate(key), value]);
        }
        if (node.matchedTerms?.length) add('reason.terms', node.matchedTerms.join(', '));
        for (const source of node.fragmentSources || []) {
            add('reason.fragmentRole', [source.id, source.role].filter(Boolean).join(' · '));
            add('reason.fragmentQuote', source.quote);
        }
        const retrievalRows = rows.length;
        add('reason.rationale', node.reviewReason);
        for (const part of node.reviewContributions || []) {
            add('reason.contribution', part.text);
            add('reason.quote', part.quote);
            add('reason.condition', part.condition);
        }
        add('reason.question', node.reviewQuestion);
        if (rows.length === retrievalRows) rows.push([translate('reason.assessment'), translate(node.assessmentState === 'UNREVIEWED'
            ? 'reason.unreviewed' : 'reason.noRecordedText')]);
        add('reason.generated', node.llmExplanation);
        return rows;
    }

    // These questions change only the admitted presentation. They never retrieve,
    // assess or infer a relationship, and never widen the selected taxonomies.
    function perspective(model, question = 'overview') {
        const id = ['overview','open','conditions','fragments'].includes(question) ? question : 'overview';
        const conditionState = edge => {
            const evidence = edge.previewEvidence || [];
            if (evidence.some(item => (Array.isArray(item.conditions) ? item.conditions : [item.condition])
                .some(value => typeof value === 'string' && value.trim()))) return 'CONDITIONAL';
            return evidence.length && evidence.every(item => Array.isArray(item.conditions) && item.conditions.every(value => typeof value === 'string')
                || typeof item.condition === 'string') ? 'EMPTY' : 'UNKNOWN';
        };
        const edges = model.includedRelationships;
        const conditional = new Set(edges.filter(edge => conditionState(edge) === 'CONDITIONAL').map(edge => edge.id));
        const endpoints = new Set(edges.filter(edge => conditional.has(edge.id)).flatMap(edge => [edge.sourceCode,edge.targetCode]));
        const fragments = id === 'fragments' ? (model.architectureFragments || []).filter(f => f.status === 'SUGGESTED') : [];
        const fragmentCodes = new Set(fragments.flatMap(f => f.candidates.map(c => c.code)));
        const fragmentEdges = new Set(fragments.flatMap(f => (f.recordedRelationships || []).map(edgeKey)));
        const elements = model.includedElements.filter(node => id === 'overview'
            || id === 'open' && ['UNREVIEWED','QUESTIONED'].includes(node.assessmentState)
            || id === 'conditions' && endpoints.has(node.nodeCode)
            || id === 'fragments' && fragmentCodes.has(node.nodeCode));
        const codes = new Set(elements.map(node => node.nodeCode));
        const includedRelationships = edges.filter(edge => codes.has(edge.sourceCode) && codes.has(edge.targetCode)
            && (id !== 'conditions' || conditional.has(edge.id)))
            .map(edge => {
                if (id !== 'fragments') return edge;
                // Keep checks between visible roles, but do not import unrelated catalogue
                // links or prepared hypotheses that happen to have the same endpoints.
                const recorded = fragmentEdges.has(edgeKey(edge));
                return {...edge, previewEvidence:edge.previewEvidence.filter(item =>
                    item.kind === 'REVIEWED' || recorded && item.kind === 'RECORDED')};
            }).filter(edge => edge.previewEvidence.length);
        const admittedEdges = new Set(includedRelationships.map(edgeKey));
        const admittedEdge = edge => admittedEdges.has(edgeKey(edge));
        const paths = new Set(codes), byCode = new Map(model.nodes.map(node => [node.code,node]));
        for (const code of codes) {
            const visited = new Set([code]);
            let parent = byCode.get(code)?.parentCode;
            while (parent && byCode.has(parent) && !visited.has(parent)) {
                paths.add(parent); visited.add(parent); parent = byCode.get(parent).parentCode;
            }
        }
        return freeze({...model,
            nodes: id === 'overview' ? model.nodes : model.nodes.filter(node => paths.has(node.code)).map(node =>
                codes.has(node.code) ? node : {...node, architectureCandidate:false, score:null, perspectiveContext:true}),
            includedElements:elements, includedRelationships,
            relationships:model.relationships.filter(edge => admittedEdge(edge) && (id !== 'fragments' || fragmentEdges.has(edgeKey(edge)))),
            preparedFocus:model.preparedFocus ? {...model.preparedFocus,
                hypotheses:id === 'fragments' ? [] : model.preparedFocus.hypotheses.filter(admittedEdge)} : null,
            associations:id === 'fragments' ? [] : id === 'overview' ? model.associations : model.associations.filter(pair => codes.has(pair.sourceCode) && codes.has(pair.targetCode)),
            perspective:{id, nodes:elements.length, totalNodes:model.includedElements.length,
                relationships:includedRelationships.length, totalRelationships:edges.length,
                unknownAssessments:model.includedElements.filter(node => node.assessmentState === 'UNKNOWN').length,
                unknownConditions:edges.filter(edge => conditionState(edge) === 'UNKNOWN').length,
                complete:model.preparedFocus?.complete === true}
        });
    }
    function preparedSourceKey(hypothesis) {
        const bundled = globalThis.document?.body?.dataset?.bundledEditorialSource;
        return bundled && hypothesis.modelFingerprint === bundled
            ? 'analysis.preview.bundledSource' : 'analysis.preview.localSource';
    }
    window.TaxonomyPreviewModel = Object.freeze({create, withAssessments, withExplanation, branchShares, previewShares,
        perspective, formatLocalScore, hitKind, reasonRows, preparedSourceKey, preparedRows, fromRankedHits, edgeKey});
}());

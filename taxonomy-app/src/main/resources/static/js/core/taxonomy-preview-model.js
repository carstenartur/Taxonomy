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
        const includedElements = nodes.filter(node => node.architectureCandidate === true).map(node => ({
            nodeCode: node.code, taxonomySheet: node.taxonomyRoot,
            title: (String(options.language || 'en').toLowerCase().startsWith('de')
                ? node.nameDe || node.nameEn : node.nameEn || node.nameDe) || node.code,
            localMatchScore: numeric(node.score, 100), assessedRelevance: null, assessmentLabel: null,
            retrievalProvenance: node.retrievalProvenance || 'DIRECT', sourceOrder: node.sourceOrder
        }));
        const candidates = new Set(includedElements.map(node => node.nodeCode));
        const admitted = edge => candidates.has(edge.sourceCode) && candidates.has(edge.targetCode) && edge.relationType;
        const relationships = (snapshot.relationships || []).filter(admitted);
        const hypotheses = (snapshot.preparedFocus?.hypotheses || []).filter(admitted);
        const edges = new Map();
        function include(edge, kind) {
            const key = JSON.stringify([edge.sourceCode, edge.targetCode, edge.relationType, edge.bidirectional === true]);
            if (!edges.has(key)) edges.set(key, {
                id: 'preview-' + encodeURIComponent(key), sourceCode: edge.sourceCode, targetCode: edge.targetCode,
                relationType: edge.relationType, bidirectional: edge.bidirectional === true, previewEvidence: []
            });
            edges.get(key).previewEvidence.push({...edge, kind});
        }
        relationships.forEach(edge => include(edge, 'RECORDED'));
        hypotheses.forEach(edge => include(edge, 'PREPARED'));
        return freeze({...snapshot, nodes, relationships,
            associations: (snapshot.associations || []).filter(pair => codes.has(pair.sourceCode) && codes.has(pair.targetCode)),
            preparedFocus: snapshot.preparedFocus ? {...snapshot.preparedFocus, hypotheses} : null,
            sourceKey: options.sourceKey, textVersion: options.textVersion,
            includedElements, includedRelationships: [...edges.values()]});
    }

    function withAssessments(model, assessments) {
        return freeze({...model, includedElements: model.includedElements.map(node => {
            const assessment = Object.hasOwn(assessments, node.nodeCode) ? assessments[node.nodeCode] : null;
            return {...node, assessmentLabel: assessment?.label || null,
                assessedRelevance: numeric(assessment?.relevance, 1)};
        })});
    }
    window.TaxonomyPreviewModel = Object.freeze({create, withAssessments, formatLocalScore});
}());

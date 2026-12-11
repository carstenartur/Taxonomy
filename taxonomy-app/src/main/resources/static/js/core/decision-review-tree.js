/* Project recorded reviews and derived contribution shares without assigning relevance scores. */
(function () {
    'use strict';

    const t = (key, ...args) => window.TaxonomyI18n.t('views.review.' + key, ...args);
    const text = value => typeof value === 'string' && value.trim() ? value : '';
    function current(state) {
        const analysis = {analysisScope:state?.lastAnalysisScope, candidateCohortSize: state?.currentCandidateCohortSize,
            requirement:state?.lastAnalyzedText ?? state?.storedBusinessText, scores:state?.currentScores,
            nodeAssessments:state?.currentNodeAssessments,
            relationSearchReport: state?.currentRelationSearchReport, architectureView: state?.currentArchView};
        return window.TaxonomyCandidateEvidence?.isCandidate(analysis) ? analysis : null;
    }

    // Keep the browser cross-reference aligned with the passage register's closed-claim rule.
    function verifiedRelationship(edge, requirement, sources) {
        const source = edge?.contribution?.source, target = edge?.target, proof = edge?.evidence;
        if (!source?.id || !target?.id || source.id === target.id || source.container || target.container
                || !text(edge.type) || !['INCOMING', 'OUTGOING'].includes(edge.direction)
                || proof?.outcome !== 'VERIFIED' || proof.targetId !== target.id || text(proof.question)
                || proof.questionOwner != null || !text(proof.contribution) || !text(proof.rationale)
                || !text(proof.quote) || !requirement?.includes(proof.quote)) return false;
        const alternative = proof.necessity === 'ALTERNATIVE';
        if (!['REQUIRED', 'OPTIONAL', 'ALTERNATIVE'].includes(proof.necessity)
                || alternative !== Boolean(text(proof.alternativeGroup))
                || (proof.necessity === 'OPTIONAL' && !text(proof.condition))) return false;
        const supported = (proof.preparedEvidence || []).every(origin => {
            const guards = origin?.hypothesis?.conditions;
            const checks = origin?.applicability;
            return Array.isArray(guards) && Array.isArray(checks) && guards.length === checks.length
                && checks.every((item, index) => item?.conditionIndex === index && text(guards[index])
                    && item.disposition === 'SATISFIED' && text(item.rationale)
                    && text(item.requirementQuote) && requirement.includes(item.requirementQuote));
        });
        const contribution = edge.contribution;
        return supported && (sources.get(source.id)?.contributions || []).some(part => part.text === contribution.text
            && text(part.quote) && requirement.includes(part.quote) && part.quote === contribution.quote
            && (part.condition || '') === (contribution.condition || ''));
    }

    function project(tree, analysis, filter) {
        const report = analysis.relationSearchReport ?? analysis.architectureView?.relationSearchReport;
        const catalogue = new Set();
        function collect(node) {
            catalogue.add(node.code);
            (node.children || []).forEach(collect);
        }
        tree.forEach(collect);
        const entries = new Map();
        function entry(code) {
            if (!entries.has(code)) entries.set(code, {reviewed:false, contributions:0, questions:0, labels:new Set(), notes:[]});
            return entries.get(code);
        }
        function note(row, ...values) {
            const line = values.filter(Boolean).join('\n');
            if (line) row.notes.push(line);
        }
        const quote = value => text(value) ? t('quote', value) : '';
        const condition = value => text(value) ? t('condition', value) : '';
        const sources = new Map();
        for (const source of report?.sources || []) {
            const id = text(source?.node?.id);
            if (!id) continue;
            sources.set(id, source);
            const row = entry(id);
            row.reviewed = true;
            note(row, text(source.rationale));
            for (const part of source.contributions || []) {
                row.contributions++;
                row.labels.add(text(part.condition) ? 'conditional' : 'contribution');
                note(row, text(part.text), quote(part.quote), condition(part.condition));
            }
            if (text(source.question)) {
                row.questions++;
                row.labels.add('question');
                note(row, t('openQuestion', source.question));
            }
            if (!row.labels.size) row.labels.add(text(source.rationale) ? 'noContribution' : 'undecided');
        }
        // A verified relation can also concern an endpoint that was never reviewed as a source.
        for (const edge of report?.result?.edges || []) {
            const from = edge.contribution?.source?.id, to = edge.target?.id, proof = edge.evidence;
            if (!catalogue.has(from) || !catalogue.has(to) || !verifiedRelationship(edge, analysis.requirement, sources)) continue;
            const path = edge.direction === 'INCOMING' ? [to, edge.type, from] : [from, edge.type, to];
            const conditions = [...new Set([edge.contribution.condition, proof.condition].filter(text))].map(condition);
            for (const origin of proof.preparedEvidence || []) {
                for (const check of origin.applicability) {
                    conditions.push(t('catalogueCondition', origin.hypothesis.conditions[check.conditionIndex]),
                        quote(check.requirementQuote), check.rationale);
                }
            }
            for (const id of new Set([from, to])) {
                const row = entry(id);
                row.labels.add('relation');
                note(row, path.join(' → '), text(proof.rationale), quote(proof.quote), ...conditions,
                    t('necessity', t(proof.necessity)), text(proof.alternativeGroup) ? t('alternativeGroup', proof.alternativeGroup) : '');
            }
        }

        // A legacy or manually edited result can contain both kinds of evidence.
        for (const [code, score] of Object.entries(analysis.scores || {})) {
            if (Number.isFinite(score)) entry(code).labels.add('scoreRecorded');
        }
        for (const [code, claims] of Object.entries(analysis.nodeAssessments || {})) {
            if (Array.isArray(claims) && claims.length) entry(code).labels.add('nodeAssessment');
        }
        // Compute before filtering so a display filter cannot turn a small branch into a misleading 100%.
        const totals = new Map(), parents = new Map();
        function contributionTotal(node, parent) {
            parents.set(node.code,parent);
            const total = (entries.get(node.code)?.contributions || 0)
                + (node.children || []).reduce((sum,child) => sum + contributionTotal(child,node.code),0);
            totals.set(node.code,total);
            return total;
        }
        const overall = tree.reduce((sum,node) => sum + contributionTotal(node,null),0);
        const decimal = new Intl.NumberFormat(window.TaxonomyI18n.getLocale?.() || 'en',{maximumFractionDigits:1});
        const counted = [];
        function visit(node) {
            const row = entries.get(node.code);
            if (row) counted.push(row);
            const children = (node.children || []).map(visit).filter(Boolean);
            const included = row && (filter === 'contributions' ? row.contributions > 0
                : filter === 'questions' ? row.questions > 0 : filter === 'reviewed' ? row.reviewed : true);
            if (!included && !children.length) return null;
            const decisionReview = included ? {label:[...row.labels].map(key => t(key)).join(' · '),
                reason:row.notes.join('\n\n'), finding:true} : {label:t('context'), finding:false};
            const total = totals.get(node.code), parent = parents.get(node.code);
            const denominator = parent == null ? overall : totals.get(parent);
            if (total > 0 && denominator > 0) {
                decisionReview.contributionShare = 100 * total / denominator;
                decisionReview.label += ' · ' + t('branchShare',decimal.format(decisionReview.contributionShare));
            }
            return {...node, children, decisionReview};
        }
        const nodes = tree.map(visit).filter(Boolean);
        const reviewed = counted.filter(row => row.reviewed).length;
        const withContribution = counted.filter(row => row.contributions).length;
        const contributions = counted.reduce((sum, row) => sum + row.contributions, 0);
        const count = analysis.candidateCohortSize;
        const roots = analysis.analysisScope?.taxonomyRoots || [];
        const completeScope = roots.every(root => catalogue.has(root)) && reviewed === (report?.sources || []).length;
        const summary = completeScope && Number.isSafeInteger(count) && count >= reviewed
            ? t('summary', reviewed, count, withContribution, contributions)
            : t('summaryUnknown', reviewed, withContribution, contributions);
        const hasRelationQuestions = (report?.result?.unfinished || []).some(item => item.reason === 'UNRESOLVED'
            && catalogue.has(item.sourceId) && text(item.question));
        return {nodes, summary, shareExplanation:overall > 0 ? t('shareExplanation') : null, hasRelationQuestions};
    }

    window.TaxonomyDecisionReviewTree = Object.freeze({current, project});
}());

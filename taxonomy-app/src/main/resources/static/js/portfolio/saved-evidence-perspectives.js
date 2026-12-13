(function () {
    'use strict';

    const openReview = new Set(['PROPOSED', 'UNREVIEWED']);
    const completedReview = new Set(['CONFIRMED', 'REJECTED']);
    const validSnapshotId = /^[A-Za-z0-9._-]{1,128}$/;
    const array = value => Array.isArray(value) ? value : [];
    const literal = value => typeof value === 'string' && value.trim() ? value : null;
    const scopeToken = value => literal(value) && value === value.trim();

    function reviewEvidence(detail) {
        const elements = array(detail.elementMappings);
        const relations = array(detail.relationMappings);
        const open = item => openReview.has(item?.reviewStatus);
        const unknown = item => item && !open(item) && !completedReview.has(item.reviewStatus);
        return {
            openElements: elements.filter(open), openRelations: relations.filter(open),
            unknownElements: elements.filter(unknown), unknownRelations: relations.filter(unknown)
        };
    }

    function emptyArchitectureMessage(detail) {
        const analysis = detail.analysis || {};
        const view = analysis.architectureView;
        if (analysis.functionalDesign || array(view?.includedElements).some(item => literal(item?.nodeCode))) return null;
        if (analysis.analysisScope?.mode === 'TAXONOMIES_ONLY') return 'emptyArchitecture';
        const report = Object.hasOwn(analysis, 'relationSearchReport')
            ? analysis.relationSearchReport : view?.relationSearchReport;
        const progress = report?.progress;
        const completed = view && detail.summary?.status === 'SUCCESS' && report?.searchExhausted === true
            && Number.isSafeInteger(progress?.totalSources) && progress.totalSources > 0
            && progress.assessedSources === progress.totalSources && progress.pendingSearches === 0
            && progress.unresolvedSearches === 0 && progress.completedSearches === progress.totalSearches;
        return completed ? 'emptyArchitectureReviewed' : 'emptyArchitectureUnresolved';
    }

    function conditionalEvidence(detail) {
        const analysis = detail.analysis || {};
        const report = (Object.hasOwn(analysis, 'relationSearchReport')
            ? analysis.relationSearchReport : analysis.architectureView?.relationSearchReport) ?? null;
        const known = [], unknown = [];
        for (const edge of array(report?.result?.edges)) {
            if (!edge) continue;
            const {contribution, target, direction, evidence} = edge;
            const contributionCondition = literal(contribution?.condition);
            const evaluationCondition = literal(evidence?.condition);
            const prepared = array(evidence?.preparedEvidence);
            const outgoing = direction === 'OUTGOING', incoming = direction === 'INCOMING';
            const row = {edge, contributionCondition, evaluationCondition, prepared,
                sourceCode: (outgoing ? contribution?.source?.id : incoming ? target?.id : null) ?? null,
                targetCode: (outgoing ? target?.id : incoming ? contribution?.source?.id : null) ?? null};
            const hasPreparedCondition = prepared.some(item => array(item?.hypothesis?.conditions).some(literal));
            (contributionCondition || evaluationCondition || hasPreparedCondition ? known : unknown).push(row);
        }
        const partial = detail.summary?.status === 'PARTIAL' || report?.searchExhausted === false
            || array(report?.result?.unfinished).length > 0 || array(report?.warnings).length > 0
            || Boolean(literal(report?.stopReason));
        return {report, partial, known, unknown};
    }

    function authorizedSnapshot(snapshots, id, {projectId, requirementId}) {
        if (typeof id !== 'string' || !validSnapshotId.test(id)) return null;
        return array(snapshots).find(snapshot => snapshot?.id === id
            && Number(snapshot.projectId) === projectId && Number(snapshot.requirementId) === requirementId) || null;
    }

    function workspace(snapshot) {
        const value = snapshot?.workspaceId;
        if (value === null || value === '') return '';
        return scopeToken(value) ? value : undefined;
    }

    function sameSnapshot(left, right) {
        return Boolean(left && right && left.id === right.id
            && Number(left.projectId) === Number(right.projectId) && Number(left.requirementId) === Number(right.requirementId)
            && workspace(left) === workspace(right) && left.branchName === right.branchName
            && left.commitSha === right.commitSha && left.createdAt === right.createdAt);
    }

    function baselines(snapshots, selected, route) {
        const authorized = authorizedSnapshot(snapshots, selected?.id, route);
        if (!sameSnapshot(authorized, selected) || workspace(selected) === undefined || !scopeToken(selected.branchName)) return [];
        const selectedTime = Date.parse(selected.createdAt);
        return array(snapshots).filter(candidate => candidate && candidate.id !== selected.id
            && typeof candidate.id === 'string' && validSnapshotId.test(candidate.id) && Number(candidate.projectId) === route.projectId
            && Number(candidate.requirementId) === route.requirementId && workspace(candidate) === workspace(selected)
            && candidate.branchName === selected.branchName && Date.parse(candidate.createdAt) < selectedTime);
    }

    async function compare({snapshots, selected, projectId, requirementId, baselineId, isCurrent, request}) {
        const baseline = baselines(snapshots, selected, {projectId, requirementId}).find(item => item.id === baselineId);
        if (!baseline || !isCurrent()) return null;
        try {
            const diff = await request(projectId, requirementId, selected.id, baseline.id);
            return isCurrent() && diff?.olderSnapshotId === baseline.id && diff.newerSnapshotId === selected.id
                ? {baseline, diff} : null;
        } catch (error) {
            if (isCurrent()) throw error;
            return null;
        }
    }

    function hasPublishedCheckpoint(binding) {
        return binding?.modelSource === 'GIT_CHECKPOINT' || (binding?.modelSource === 'WORKSPACE_REVISION'
            && ['RESOLVED', 'BRIEF_UNASSIGNED', 'PROFILE_UNRESOLVED'].includes(binding.state));
    }

    function affectedRequirementsUrl({selected, binding, elements, code, appRoot, returnUrl, workbenchUrl}) {
        if (!hasPublishedCheckpoint(binding) || binding.commit !== selected?.commitSha
                || !literal(code) || !elements.includes(code) || !workbenchUrl || !/^[a-f0-9]{40}$/.test(selected?.commitSha)
                || workspace(selected) === undefined || !scopeToken(selected.branchName)) return null;
        const back = new URL(returnUrl);
        const graph = new URL(appRoot, back);
        const workbench = new URL(workbenchUrl, back);
        const pins = workbench.searchParams;
        const scopeKey = workspace(selected) || '__shared__';
        if (binding.repositoryId !== pins.get('repositoryId') || binding.workspaceScopeKey !== scopeKey
                || binding.branch !== selected.branchName || graph.origin !== back.origin || workbench.origin !== back.origin
                || pins.get('projectId') !== String(selected.projectId) || pins.get('snapshotId') !== selected.id
                || !scopeToken(pins.get('repositoryId')) || pins.get('workspaceId') !== workspace(selected)
                || pins.get('branch') !== selected.branchName
                || (pins.has('workspaceScopeKey') && pins.get('workspaceScopeKey') !== scopeKey)) return null;
        const scope = {repositoryId: pins.get('repositoryId'), workspaceId: workspace(selected),
            workspaceScopeKey: scopeKey, branch: selected.branchName};
        for (const [key, value] of Object.entries(scope)) {
            graph.searchParams.set(key, value);
            back.searchParams.set(key, value);
        }
        back.searchParams.set('snapshot', selected.id);
        back.searchParams.set('element', code);
        back.hash = 'savedEvidenceQuestions';
        const language = back.searchParams.get('lang');
        if (language) graph.searchParams.set('lang', language);
        graph.searchParams.set('architectureSource', 'working');
        graph.searchParams.set('commit', selected.commitSha);
        graph.searchParams.set('graphNode', code);
        graph.searchParams.set('graphMode', 'enriched');
        graph.searchParams.set('graphReturn', back.pathname + back.search + back.hash);
        graph.hash = 'graph';
        return graph.pathname + graph.search + graph.hash;
    }

    window.TaxonomySavedEvidencePerspectives = Object.freeze({
        reviewEvidence, emptyArchitectureMessage, conditionalEvidence, authorizedSnapshot, sameSnapshot, baselines, compare, hasPublishedCheckpoint, affectedRequirementsUrl
    });
}());

/* Assessment rules and state transitions. Each instance owns only the state supplied by its caller. */
window.TaxonomyScoreState = (function () {
    'use strict';
    function isProductScore(detail) {
        return detail && detail.kind === 'PRODUCT_SUITABILITY';
    }

    function clampScore(value) {
        // Do not coerce null/booleans/strings to measured evidence or round decimals.
        return typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= 100
            ? value : NaN;
    }

    function requireScore(value) {
        var score = clampScore(value);
        if (!Number.isFinite(score)) throw new Error('Invalid numeric percentage; this assessment remains open.');
        return score;
    }

    function scoreText(value) {
        var score = clampScore(value);
        if (!Number.isFinite(score)) return '—';
        if (score > 0 && score < 0.000001) return '<0.000001';
        return String(Number(score.toFixed(6)));
    }

    function percentageProduct(parent, suitability) {
        parent = requireScore(parent); suitability = requireScore(suitability);
        // Use decimal coefficients like the server. 0.1 * 0.2 / 100 must not
        // acquire an extra binary rounding digit in a subsequently saved score.
        function decimal(value) {
            var parts = String(value).split(/[eE]/), digits = parts[0].split('.');
            return { coefficient: BigInt(digits.join('')),
                exponent: Number(parts[1] || 0) - (digits[1] || '').length };
        }
        var a = decimal(parent), b = decimal(suitability);
        var value = Number(String(a.coefficient * b.coefficient) + 'e' + (a.exponent + b.exponent - 2));
        if (parent > 0 && suitability > 0 && value === 0)
            throw new Error('Unsupported percentage precision; this assessment remains open.');
        return requireScore(value);
    }

    function create(S) {
        function productParentScore(detail, incoming) {
            if (detail?.parentCode && Number.isFinite(incoming?.[detail.parentCode])) return incoming[detail.parentCode];
            var parentScore = detail && detail.parentCode
                ? (S.currentRawScores || {})[detail.parentCode] : null;
            // Null, blank text and booleans are not measured zeroes.
            if (Number.isFinite(parentScore)) return parentScore;
            return detail && Number.isFinite(detail.parentScore) ? detail.parentScore : null;
        }

        function productRelevancePending(detail) {
            return isProductScore(detail) && productParentScore(detail) === null
                && !Number.isFinite(detail.effectiveRelevance);
        }

        function productWeightUnknown(detail) {
            return isProductScore(detail) && detail.parentScore === null && productParentScore(detail) === null
                && detail.effectiveRelevance === 0 && Number.isFinite(detail.rawScore);
        }

        function effectiveProductScore(rawScore, detail, incoming) {
            var parentScore = productParentScore(detail, incoming);
            if (parentScore === null) return 0;
            return percentageProduct(parentScore, rawScore);
        }

        function effectiveIncrementalScores(rawScores, details) {
            var effective = {};
            Object.entries(rawScores || {}).forEach(function ([code, raw]) {
                const detail = details[code] || S.currentScoreDetails[code];
                effective[code] = isProductScore(detail)
                    ? effectiveProductScore(raw, detail, rawScores)
                    : requireScore(raw);
            });
            return effective;
        }

        function applyScoreEnvelope(envelope = {}, local = false) {
            // Batches edit the top-level maps. Keep those maps private even when two
            // surfaces read the same journal or a legacy response has only "scores".
            const own = entries => local ? entries : {...entries};
            S.currentRawScores = own(envelope.rawScores || envelope.scores);
            S.currentEffectiveScores = own(envelope.effectiveScores || envelope.scores);
            S.currentScoreDetails = own(envelope.scoreDetails);
            S.currentProductSuitabilityScores = own(envelope.productSuitabilityScores);
            S.scoreSemanticsVersion = envelope.scoreSemanticsVersion || 0;
            S.currentScoreSemanticsWarnings = envelope.scoreSemanticsWarnings || [];
            S.currentScores = S.currentEffectiveScores;
            S.lastAnalysisDurationMillis = Number.isSafeInteger(envelope.analysisDurationMillis)
                && envelope.analysisDurationMillis >= 0 ? envelope.analysisDurationMillis : null;
        }

        // Explicit compatibility boundary for interactive provider batches and expert-entered raw
        // scores. All browser consumers receive comparable relevance, including report requests and
        // saved drafts. Resolve the role/parent once from the loaded catalogue, never from percentages.
        function applyLocalRawScores(scores, replace, allowUnresolvedProviderKeys, livePreview) {
            var raw = replace ? {} : Object.assign({}, S.currentRawScores || {});
            Object.entries(scores || {}).forEach(function ([code, value]) {
                raw[code] = requireScore(value);
            });
            var contexts = new Map();
            var visited = new Set();
            function index(nodes, parentCode) {
                (nodes || []).forEach(function (node) {
                    var code = String(node.code || '').trim();
                    if (!code || visited.has(node) || contexts.has(code)) {
                        throw new Error('Cannot interpret scores from an ambiguous taxonomy.');
                    }
                    visited.add(node);
                    contexts.set(code, {
                        parentCode: String(node.parentCode || '').trim() || parentCode || null,
                        role: String(node.analysisRole || 'CATEGORY').trim().toUpperCase()
                    });
                    index(node.children, code);
                });
            }
            index(S.taxonomyData, null);
            var effective = {}, details = {}, suitability = {}, warnings = [];
            Object.entries(raw).forEach(function ([code, value]) {
                var context = contexts.get(code);
                if (!context) {
                    if (!allowUnresolvedProviderKeys && Object.prototype.hasOwnProperty.call(scores || {}, code)) {
                        throw new Error('Cannot resolve taxonomy score ' + code + '.');
                    }
                    // Retained unresolved provider evidence must not prevent a valid local edit.
                    // Only newly entered keys are subject to the strict expert-input boundary.
                    // Match AnalysisScoreSemantics at the provider boundary without inventing a catalogue node.
                    // Expert-entered local scores retain the strict identity check above.
                    effective[code] = value;
                    details[code] = { nodeCode: code, kind: 'HIERARCHICAL_RELEVANCE',
                        rawScore: value, effectiveRelevance: value, parentCode: null, parentScore: null };
                    if (warnings.length < 100) warnings.push('Score semantics could not resolve taxonomy node ' + code
                        + '; treating its value as hierarchical relevance.');
                    else if (warnings.length === 100) warnings.push('Additional score-semantics warnings were suppressed.');
                    return;
                }
                var parentScore = context.parentCode && Number.isFinite(raw[context.parentCode])
                    ? raw[context.parentCode] : null;
                var product = context.role === 'PRODUCT';
                var pending = product && parentScore === null && livePreview === true;
                var relevance = product
                    ? (parentScore === null ? 0 : percentageProduct(parentScore, value)) : value;
                if (product) {
                    suitability[code] = value;
                    if (parentScore === null && warnings.length < 100) {
                        warnings.push('Concrete product ' + code
                            + ' has no evaluated direct family score; its effective relevance is '
                            + (pending ? 'pending.' : '0.'));
                    }
                }
                effective[code] = relevance;
                details[code] = {
                    nodeCode: code,
                    kind: product ? 'PRODUCT_SUITABILITY'
                        : (context.parentCode ? 'HIERARCHICAL_RELEVANCE' : 'ROOT_RELEVANCE'),
                    // Keep the numeric preview placeholder separate from authoritative zero evidence.
                    rawScore: value, effectiveRelevance: pending ? null : relevance,
                    parentCode: context.parentCode, parentScore: parentScore
                };
            });
            applyScoreEnvelope({ rawScores: raw, effectiveScores: effective, scoreDetails: details,
                productSuitabilityScores: suitability, scoreSemanticsVersion: 2,
                scoreSemanticsWarnings: warnings }, true);
            return effective;
        }

        // A live preview can omit an explanation; absence does not erase saved evidence.
        function mergeAnalysisReasons(reasons, assessments) {
            var changed = [];
            S.currentReasons = S.currentReasons || {};
            Object.entries(reasons || {}).forEach(function ([code, reason]) {
                if (typeof reason !== 'string' || !reason.trim() || S.currentReasons[code] === reason) return;
                S.currentReasons[code] = reason;
                changed.push(code);
            });
            S.currentNodeAssessments = S.currentNodeAssessments || {};
            Object.entries(assessments || {}).forEach(function ([code, claims]) {
                if (!Array.isArray(claims) || JSON.stringify(S.currentNodeAssessments[code]) === JSON.stringify(claims)) return;
                S.currentNodeAssessments[code] = claims;
                changed.push(code);
            });
            return Array.from(new Set(changed));
        }

        function mergeSiblingAssessmentReviews(reviews) {
            if (!Array.isArray(reviews) || reviews.length === 0) return;
            const groups = new Map();
            for (const review of (S.currentSiblingAssessmentReviews || []).concat(reviews)) {
                groups.set(JSON.stringify([review.parentCode, review.nodeCodes]), review);
            }
            S.currentSiblingAssessmentReviews = Array.from(groups.values());
        }

        // A single setting describes the reasons only while every contributing batch
        // records that same setting. Do not relabel older or mixed interactive evidence.
        function acceptAnalysisReasonLength(result, replace) {
            var language = ['de', 'en'].includes(result?.analysisLanguage) ? result.analysisLanguage : null;
            if (replace || Object.keys(S.currentReasons || {}).length === 0) {
                S.lastAnalysisLanguage = language;
            } else if (Object.keys(result?.reasons || {}).length > 0 && S.lastAnalysisLanguage !== language) {
                S.lastAnalysisLanguage = null;
            }
            if (language) S.activeAnalysisLanguage = language;
            var value = ['short', 'standard', 'detailed'].includes(result?.analysisReasonLength)
                ? result.analysisReasonLength : null;
            if (replace || Object.keys(S.currentReasons || {}).length === 0) {
                S.lastAnalysisReasonLength = value;
            } else if (Object.keys(result?.reasons || {}).length > 0
                    && S.lastAnalysisReasonLength !== value) {
                S.lastAnalysisReasonLength = null;
            }
        }

        // A new attempt clears stale evidence together. Retry and extension commands
        // deliberately keep their source until a result is available.
        function begin({businessText = null, provider = null, operationId = null, analysisScope = null,
                        analysisLanguage = null, analysisReasonLength = null, keepRecovery = false, interactive = false} = {}) {
            applyScoreEnvelope({});
            S.currentReasons = {};
            S.currentSiblingAssessmentReviews = [];
            S.currentRequirementEvidence = null;
            S.currentFunctionalDesign = null;
            S.currentNodeAssessments = {};
            S.currentDiscrepancies = [];
            S.currentProductCoverageGaps = [];
            S.currentModelBinding = null;
            S.currentCopilot = null;
            S.currentArchView = null;
            S.currentCandidateCohortSize = null;
            S.currentRelationSearchReport = null;
            S.evaluatedNodes = new Set();
            S.pendingProposalNodeCode = null;
            S.analysisCoverage = null;
            S.storedBusinessText = businessText;
            S.lastAnalyzedText = interactive ? businessText : null;
            S.lastAnalysisScope = analysisScope;
            S.lastAnalysisProvider = provider;
            S.analysisProviderId = provider;
            S.analysisOperationId = operationId;
            S.lastAnalysisReasonLength = analysisReasonLength;
            S.lastAnalysisLanguage = interactive ? null : analysisLanguage;
            S.activeAnalysisLanguage = analysisLanguage;
            S.lastAnalysisStatus = 'IN_PROGRESS';
            if (!keepRecovery) {
                S.analysisRecovery = null;
                S.recoveryContext = null;
            }
        }

        // One authoritative projection for both the originating browser and a later
        // journal read. View retention and adoption decisions stay with the caller.
        function acceptResult(result, request = {}) {
            if (Array.isArray(result.tree) && result.tree.length) S.taxonomyData = result.tree;
            applyScoreEnvelope(result);
            S.analysisCoverage = result.analysisCoverage || null;
            S.lastAnalysisScope = result.analysisScope || request.analysisScope || null;
            S.analysisRecovery = result.recovery || request.recovery || null;
            S.currentCopilot = result.copilot || null;
            S.currentModelBinding = result.modelBinding || null;
            S.activeAnalysisLanguage = null;
            acceptAnalysisReasonLength(result, true);
            S.currentReasons = {...result.reasons};
            S.currentRequirementEvidence = result.requirementEvidence || null;
            S.currentFunctionalDesign = result.functionalDesign || null;
            S.currentNodeAssessments = {...result.nodeAssessments};
            S.currentSiblingAssessmentReviews = result.siblingAssessmentReviews || [];
            S.currentDiscrepancies = result.discrepancies || [];
            S.currentProductCoverageGaps = result.productCoverageGaps || [];
            S.lastAnalysisProvider = result.provider || request.provider || null;
            S.analysisProviderId = result.analysisProviderId || request.provider || null;
            S.analysisOperationId = result.analysisOperationId || request.operationId || null;
            S.lastAnalysisStatus = result.status || 'UNKNOWN';
            S.storedBusinessText = request.businessText;
            S.lastAnalyzedText = request.businessText;
        }

        function projectProgress(snapshot, accumulate) {
            var previous = S.currentEffectiveScores || {};
            var previousRaw = S.currentRawScores || {};
            var previousDetails = S.currentScoreDetails || {};
            applyLocalRawScores(accumulate
                ? Object.assign({}, previousRaw, snapshot.rawScores || {}) : snapshot.rawScores || {}, true, true, true);
            mergeSiblingAssessmentReviews(snapshot.siblingAssessmentReviews);
            const reasonChanges = mergeAnalysisReasons(snapshot.reasons, snapshot.nodeAssessments);
            const codes = Object.keys(S.currentScores || {}).concat(accumulate ? [] : Object.keys(previous));
            return Array.from(new Set(codes.filter(function (code) {
                const before = previousDetails[code] || {}, after = S.currentScoreDetails[code] || {};
                return previous[code] !== S.currentScores[code] || previousRaw[code] !== S.currentRawScores[code]
                    || before.effectiveRelevance !== after.effectiveRelevance || before.parentScore !== after.parentScore;
            }).concat(reasonChanges)));
        }

        function acceptIdentity(data) {
            if (data.operationId) S.analysisOperationId = data.operationId;
            if (data.analysisProviderId) S.analysisProviderId = data.analysisProviderId;
        }

        function applyBatch(data) {
            const rawScores = data.rawScores || data.scores || {};
            Object.values(rawScores).forEach(requireScore);
            var details = data.scoreDetails || {};
            // Validate every derived product before committing any raw score, reason or
            // language. A valid input can still be outside the supported product precision.
            const changedScores = {...rawScores};
            for (const [code, previous] of Object.entries(S.currentScoreDetails)) {
                const detail = details[code] || previous;
                if (isProductScore(detail) && Object.prototype.hasOwnProperty.call(S.currentRawScores, code)
                        && Object.prototype.hasOwnProperty.call(rawScores, detail.parentCode)
                        && !Object.prototype.hasOwnProperty.call(rawScores, code)) {
                    changedScores[code] = S.currentRawScores[code];
                }
            }
            const effectiveScores = effectiveIncrementalScores(changedScores, details);
            Object.assign(S.currentRawScores, rawScores);
            Object.assign(S.currentScoreDetails, details);
            acceptAnalysisReasonLength(data, false);
            mergeSiblingAssessmentReviews(data.siblingAssessmentReviews);
            const reasonChanges = mergeAnalysisReasons(data.reasons, data.nodeAssessments);
            Object.assign(S.currentEffectiveScores, effectiveScores);
            Object.assign(S.currentScores, effectiveScores);
            if (data.provider) { S.lastAnalysisProvider = data.provider; }
            if (data.scoreSemanticsVersion) {
                S.scoreSemanticsVersion = data.scoreSemanticsVersion;
            }
            Object.entries(changedScores).forEach(function ([code, raw]) {
                if (isProductScore(S.currentScoreDetails[code])) S.currentProductSuitabilityScores[code] = clampScore(raw);
            });
            return Array.from(new Set(Object.keys(changedScores).concat(
                reasonChanges.filter(code => Object.prototype.hasOwnProperty.call(S.currentRawScores, code)))));
        }

        function finishStream(data, text, failed) {
            if (failed && data.scoreSemanticsUnavailable) {
                // Recover comparable relevance from the loaded catalogue before display.
                applyLocalRawScores({...S.currentRawScores, ...data.rawScores}, true, true);
                S.lastAnalysisDurationMillis = Number.isSafeInteger(data.analysisDurationMillis)
                    && data.analysisDurationMillis >= 0 ? data.analysisDurationMillis : null;
            } else {
                applyScoreEnvelope({...data, scores:failed ? data.partialScores : data.totalScores});
            }
            acceptAnalysisReasonLength(data, false);
            S.currentRequirementEvidence = data.requirementEvidence || null;
            S.currentFunctionalDesign = data.functionalDesign || null;
            if (Array.isArray(data.siblingAssessmentReviews)) S.currentSiblingAssessmentReviews = data.siblingAssessmentReviews;
            mergeAnalysisReasons(data.reasons, data.nodeAssessments);
            if (Object.prototype.hasOwnProperty.call(data, 'analysisCoverage')) S.analysisCoverage = data.analysisCoverage;
            S.currentDiscrepancies = data.discrepancies || [];
            S.currentProductCoverageGaps = data.productCoverageGaps || [];
            S.lastAnalysisStatus = data.status || (failed ? 'PARTIAL' : 'SUCCESS');
            S.currentModelBinding = data.modelBinding || null;
            S.lastAnalysisScope = data.analysisScope || null;
            if (!failed) S.storedBusinessText = S.lastAnalyzedText = text;
        }

        return Object.freeze({begin, acceptResult, applyLocalRawScores, projectProgress,
            applyBatch, finishStream, acceptIdentity, mergeSiblingAssessmentReviews,
            acceptAnalysisReasonLength, effectiveProductScore, productRelevancePending, productWeightUnknown});
    }

    return Object.freeze({create, scoreText, isProductScore,
        acceptResult: (state, result, request) => create(state).acceptResult(result, request)});
}());

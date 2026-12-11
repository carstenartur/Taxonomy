/* taxonomy-onboarding.js – Welcome overlay, task hierarchy and progressive disclosure */

(function () {
    'use strict';
    var t = TaxonomyI18n.t;

    var STORAGE_KEY = 'taxonomy_onboarded';
    var welcomeDismissed = false;
    var reviewAcknowledged = false;
    var overlayLaneObserver = null;
    var overlayLaneRefreshFrame = null;
    var expertShortcutsInstalled = false;
    var TASK_STAGES = [
        {
            id: 'taskStageDescribe',
            labelKey: 'analysis.task.stage.describe.label',
            descriptionKey: 'analysis.task.stage.describe.description'
        },
        {
            id: 'taskStageAnalyze',
            labelKey: 'analysis.task.stage.analyze.label',
            descriptionKey: 'analysis.task.stage.analyze.description'
        },
        {
            id: 'taskStageReview',
            labelKey: 'analysis.task.stage.review.label',
            descriptionKey: 'analysis.task.stage.review.description'
        },
        {
            id: 'taskStageContinue',
            labelKey: 'analysis.task.stage.continue.label',
            descriptionKey: 'analysis.task.stage.continue.description'
        }
    ];

    function focusableDialogElements(dialog) {
        return Array.from(dialog.querySelectorAll(
            'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), ' +
            'textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
        )).filter(function (element) {
            return element.getClientRects().length > 0 &&
                getComputedStyle(element).visibility !== 'hidden';
        });
    }

    function trapDialogFocus(dialog, event) {
        if (event.key !== 'Tab') return;
        var focusable = focusableDialogElements(dialog);
        if (!focusable.length) {
            event.preventDefault();
            dialog.focus();
            return;
        }
        var first = focusable[0];
        var last = focusable[focusable.length - 1];
        if (event.shiftKey && document.activeElement === first) {
            event.preventDefault();
            last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault();
            first.focus();
        }
    }

    function initWelcomeOverlay(databasePrompt) {
        if (welcomeDismissed || (localStorage.getItem(STORAGE_KEY) && !databasePrompt)
                || document.getElementById('onboardingOverlay')) {
            return;
        }

        var returnFocus = document.activeElement instanceof HTMLElement
            ? document.activeElement : null;
        var dialog = document.createElement('dialog');
        dialog.className = 'onboarding-overlay';
        dialog.id = 'onboardingOverlay';
        dialog.setAttribute('role', 'dialog');
        dialog.setAttribute('aria-modal', 'true');
        dialog.setAttribute('aria-labelledby', 'onboardingTitle');
        dialog.setAttribute('aria-describedby', 'onboardingIntro');
        dialog.innerHTML =
            '<div class="onboarding-card">' +
            '  <h2 id="onboardingTitle">' + t('onboarding.title') + '</h2>' +
            '  <p id="onboardingIntro">' + t('onboarding.intro') + '</p>' +
            '  <div class="steps">' +
            '    <div class="step-item"><span class="step-number" aria-hidden="true">1</span><span>' + t('onboarding.step1') + '</span></div>' +
            '    <div class="step-item"><span class="step-number" aria-hidden="true">2</span><span>' + t('onboarding.step2') + '</span></div>' +
            '    <div class="step-item"><span class="step-number" aria-hidden="true">3</span><span>' + t('onboarding.step3') + '</span></div>' +
            '  </div>' +
            '  <div class="onboarding-actions">' +
            '    <button id="onboardingDismiss" type="button" class="btn btn-primary">' + t('onboarding.dismiss') + '</button>' +
            '  </div>' +
            '</div>';

        document.body.appendChild(dialog);
        if (databasePrompt) window.TaxonomyDatabaseSetup.decorateWelcome(dialog);
        var dismissBtn = document.getElementById('onboardingDismiss');
        dismissBtn.addEventListener('click', dismiss);
        dialog.addEventListener('cancel', function (event) {
            event.preventDefault();
            dismiss();
        });
        dialog.addEventListener('click', function (event) {
            if (event.target === dialog) dismiss();
        });
        dialog.addEventListener('keydown', function (event) {
            trapDialogFocus(dialog, event);
        });
        dialog.addEventListener('close', function () {
            dialog.remove();
            if (returnFocus && returnFocus.isConnected && typeof returnFocus.focus === 'function') {
                requestAnimationFrame(function () {
                    // A subsequent user action may already have moved focus to another control.
                    if (document.activeElement === document.body && returnFocus.isConnected) {
                        returnFocus.focus({ preventScroll: true });
                    }
                });
            }
        }, { once: true });

        // Native modal dialogs make the rest of the document inert, constrain
        // focus to the dialog and expose the correct platform accessibility tree.
        dialog.showModal();
        requestAnimationFrame(function () { dismissBtn.focus(); });
    }

    function dismiss() {
        welcomeDismissed = true;
        localStorage.setItem(STORAGE_KEY, '1');
        var dialog = document.getElementById('onboardingOverlay');
        if (!dialog) return;
        if (dialog.dataset.databaseSetupPrompt === 'true') window.TaxonomyDatabaseSetup.dismissPrompt();
        if (dialog.open) dialog.close('dismissed');
        else dialog.remove();
    }

    function reset() {
        welcomeDismissed = false;
        localStorage.removeItem(STORAGE_KEY);
    }

    function isVisibleElement(element) {
        if (!element || element.hidden || !element.isConnected) return false;
        var style = getComputedStyle(element);
        return style.display !== 'none' && style.visibility !== 'hidden' &&
            element.getClientRects().length > 0;
    }

    function rectanglesOverlap(left, right, margin) {
        var spacing = margin || 0;
        return left.left < right.right + spacing &&
            left.right > right.left - spacing &&
            left.top < right.bottom + spacing &&
            left.bottom > right.top - spacing;
    }

    function isElementUnobscured(element) {
        if (!isVisibleElement(element)) return false;
        var rect = element.getBoundingClientRect();
        var x = Math.min(window.innerWidth - 1, Math.max(0, rect.left + rect.width / 2));
        var y = Math.min(window.innerHeight - 1, Math.max(0, rect.top + rect.height / 2));
        var topElement = document.elementFromPoint(x, y);
        return Boolean(topElement && (topElement === element || element.contains(topElement)));
    }

    function ensureOverlayLane() {
        var lane = document.getElementById('taxonomyOverlayLane');
        if (lane) return lane;
        lane = document.createElement('div');
        lane.id = 'taxonomyOverlayLane';
        lane.className = 'taxonomy-overlay-lane';
        lane.dataset.position = 'bottom-end';
        document.body.appendChild(lane);
        return lane;
    }

    function protectedOverlayTargets(lane) {
        var targets = [
            document.activeElement,
            document.getElementById('analyzeBtn'),
            document.getElementById('taskNextAction'),
            document.querySelector('.help-back-to-top:not([hidden])')
        ];
        return Array.from(new Set(targets)).filter(function (element) {
            return element instanceof HTMLElement && element !== document.body &&
                element !== document.documentElement && !lane.contains(element) && isVisibleElement(element);
        });
    }

    function refreshOverlayLane() {
        if (overlayLaneRefreshFrame !== null) {
            cancelAnimationFrame(overlayLaneRefreshFrame);
        }
        overlayLaneRefreshFrame = requestAnimationFrame(function () {
            overlayLaneRefreshFrame = null;
            var lane = document.getElementById('taxonomyOverlayLane');
            if (!lane) return;
            var visibleChildren = Array.from(lane.children).filter(isVisibleElement);
            if (!visibleChildren.length) {
                lane.dataset.position = 'bottom-end';
                return;
            }
            var targets = protectedOverlayTargets(lane);
            var positions = ['bottom-end', 'bottom-start', 'top-end', 'top-start'];
            var copilotPlacement = window.TaxonomyOnboarding.overlayPlacement;
            if (copilotPlacement) {
                targets = Array.from(new Set(targets.concat(copilotPlacement.targets(lane))));
                positions = copilotPlacement.positions;
            }
            var focused = document.activeElement;
            var focusRect = targets.includes(focused) && focused.closest('#mainContent')
                ? focused.getBoundingClientRect() : null;
            var keepFocusInView = focusRect && focusRect.bottom > 0 && focusRect.top < window.innerHeight;
            for (var index = 0; index < positions.length; index++) {
                lane.dataset.position = positions[index];
                // At high zoom opening or closing the side rail reflows the entire task.
                // Keep the current layout if a corner would move the visible focused control.
                if (keepFocusInView) {
                    var offset = focused.getBoundingClientRect().top - focusRect.top;
                    if (Math.abs(offset) >= 1) {
                        if (index < positions.length - 1) continue;
                        window.scrollBy({ top: offset, behavior: 'instant' });
                    }
                }
                var laneRect = lane.getBoundingClientRect();
                var collides = targets.some(function (target) {
                    return rectanglesOverlap(laneRect, target.getBoundingClientRect(), 8);
                });
                if (!collides) break;
            }
            lane.dataset.refreshVersion = String(
                Number.parseInt(lane.dataset.refreshVersion || '0', 10) + 1);
        });
    }

    function routeOverlayNode(node, lane) {
        if (!(node instanceof Element)) return;
        var candidates = [];
        if (node.matches('.undo-toast')) candidates.push(node);
        node.querySelectorAll('.undo-toast').forEach(function (toast) {
            candidates.push(toast);
        });
        candidates.forEach(function (toast) {
            if (toast.parentElement === lane) return;
            if (!toast.hasAttribute('role')) toast.setAttribute('role', 'status');
            toast.setAttribute('aria-live', 'polite');
            lane.appendChild(toast);
        });
    }

    function installOverlayLane() {
        var lane = ensureOverlayLane();
        document.querySelectorAll('.undo-toast').forEach(function (toast) {
            routeOverlayNode(toast, lane);
        });
        if (overlayLaneObserver) return;
        overlayLaneObserver = new MutationObserver(function (mutations) {
            mutations.forEach(function (mutation) {
                mutation.addedNodes.forEach(function (node) {
                    routeOverlayNode(node, lane);
                });
            });
            refreshOverlayLane();
        });
        // Undo toasts are mounted as direct body children. Observe only that boundary;
        // routeOverlayNode still handles a newly added wrapper containing a toast.
        overlayLaneObserver.observe(document.body, { childList: true });
        window.addEventListener('resize', refreshOverlayLane);
        document.addEventListener('focusin', refreshOverlayLane);
        document.addEventListener('shown.bs.tab', refreshOverlayLane);
        refreshOverlayLane();
    }

    function createTaskProgress() {
        var analyzePane = document.getElementById('tab-analyze');
        var workspace = analyzePane && (analyzePane.querySelector('#analysisLiveWorkspace') || analyzePane.querySelector('.card'));
        if (!workspace || document.getElementById('analysisTaskProgress')) {
            return;
        }

        var progress = document.createElement('section');
        progress.id = 'analysisTaskProgress';
        progress.className = 'analysis-task-progress card shadow-sm mb-3';
        progress.setAttribute('aria-label', t('analysis.task.progress.label'));

        var list = document.createElement('ol');
        list.className = 'analysis-task-stages';
        TASK_STAGES.forEach(function (stage, index) {
            var item = document.createElement('li');
            item.id = stage.id;
            item.className = 'analysis-task-stage';
            item.dataset.state = index === 0 ? 'current' : 'upcoming';
            if (index === 0) {
                item.setAttribute('aria-current', 'step');
            }

            var number = document.createElement('span');
            number.className = 'analysis-task-number';
            number.textContent = String(index + 1);
            number.setAttribute('aria-hidden', 'true');

            var copy = document.createElement('span');
            copy.className = 'analysis-task-copy';
            var label = document.createElement('strong');
            label.textContent = t(stage.labelKey);
            var description = document.createElement('small');
            description.className = 'visually-hidden';
            description.textContent = t(stage.descriptionKey);
            copy.append(label, description);
            item.append(number, copy);
            list.appendChild(item);
        });

        var guidance = document.createElement('p');
        guidance.id = 'taskGuidance';
        guidance.className = 'visually-hidden';
        guidance.textContent = t(TASK_STAGES[0].descriptionKey);

        var next = document.createElement('div');
        next.className = 'analysis-next-action';
        var nextAction = document.createElement('button');
        nextAction.id = 'taskNextAction';
        nextAction.type = 'button';
        nextAction.className = 'btn btn-sm btn-outline-primary';
        nextAction.disabled = true;
        nextAction.setAttribute('aria-describedby', 'taskGuidance');
        nextAction.textContent = t('analysis.task.next.enter');
        nextAction.addEventListener('click', performNextAction);
        next.appendChild(nextAction);

        // The traceable Word report is a primary result of a completed evaluation,
        // not a secondary expert tool. Move the existing guarded action instead of
        // duplicating export logic, permission checks or event handlers.
        var reportAction = document.getElementById('exportDecisionReportDocx');
        if (reportAction) {
            reportAction.classList.remove('btn-outline-primary');
            reportAction.classList.add('btn-primary', 'btn-sm', 'd-none');
            reportAction.setAttribute('aria-describedby', 'analysisTaskProgress');
            next.appendChild(reportAction);
        }

        progress.append(list, guidance, next);
        workspace.parentElement.insertBefore(progress, workspace);
    }

    function createOperationalContext() {
        var slot = document.getElementById('applicationSystemStatus');
        if (!slot || document.getElementById('operationalContextDetails')) {
            return;
        }

        var details = document.createElement('details');
        details.id = 'operationalContextDetails';
        details.className = 'taxonomy-system-status';
        var summary = document.createElement('summary');
        var title = document.createElement('span');
        title.textContent = t('app.status.system');
        var hint = document.createElement('span');
        hint.className = 'operational-context-hint visually-hidden';
        hint.textContent = t('analysis.task.operational.hint');
        summary.append(title, hint);
        var body = document.createElement('div');
        body.className = 'operational-context-content';
        details.append(summary, body);

        slot.appendChild(details);

        [
            document.getElementById('aiStatusBadge'),
            document.getElementById('embeddingStatusBadge'),
            document.getElementById('workspaceUserBadge'),
            document.getElementById('gitStatusBar'),
            document.getElementById('contextBar')
        ].filter(Boolean).forEach(function (surface) {
            body.appendChild(surface);
        });

        monitorOperationalState(details, body);
    }

    function monitorOperationalState(details, body) {
        function refresh() {
            var text = body.textContent || '';
            // Optional capabilities can be unavailable by configuration. Keep that neutral state
            // collapsed; explicit warnings, conflicts, failures and danger styling remain actionable.
            var actionable = /error|failed|conflict|warning|degraded|fehler|fehlgeschlagen|konflikt|warnung|beeinträchtigt/i.test(text);
            var danger = Boolean(body.querySelector(
                '.bg-danger, .text-danger, .alert-danger, .git-status-error, [data-state="error"]'));
            details.classList.toggle('has-actionable-status', actionable || danger);
            var badge = document.getElementById('aiStatusBadge');
            var summary = details.querySelector('summary');
            var readiness = summary.querySelector('.taxonomy-status-readiness');
            if (!readiness) { readiness = document.createElement('span'); readiness.className = 'taxonomy-status-readiness'; summary.appendChild(readiness); }
            readiness.textContent = badge && !badge.classList.contains('d-none') ? badge.textContent : '';
            summary.setAttribute('aria-label', [t('app.status.system'), readiness.textContent].filter(Boolean).join(': '));
            // A status update must not override the user's open/close decision.
            summary.title = t(actionable || danger ? 'navbar.status.attention' : 'navbar.status');
        }
        new MutationObserver(refresh).observe(body, {
            attributes: true,
            attributeFilter: ['class', 'style'],
            childList: true,
            subtree: true,
            characterData: true
        });
        refresh();
    }

    function createSecondaryToolsDisclosure() {
        var analyzePane = document.getElementById('tab-analyze');
        if (!analyzePane || document.getElementById('analysisSecondaryTools')) {
            return;
        }

        var details = document.createElement('details');
        details.id = 'analysisSecondaryTools';
        details.className = 'analysis-secondary-tools mt-3';
        var summary = document.createElement('summary');
        summary.className = 'fw-semibold';
        summary.textContent = t('analysis.task.secondary.summary');
        var body = document.createElement('div');
        body.className = 'analysis-secondary-tools-content';
        details.append(summary, body);

        [
            'analysisLog',
            'llmCommLog',
            'gapAnalysisPanel',
            'patternDetectionPanel',
            'recommendationPanel',
            'documentImportPanel',
            'provenancePanel'
        ].forEach(function (id) {
            var tool = document.getElementById(id);
            if (tool) {
                body.appendChild(tool);
            }
        });
        analyzePane.appendChild(details);
    }

    function setTaskState(activeIndex, state) {
        var guidance = document.getElementById('taskGuidance');
        if (guidance) {
            guidance.removeAttribute('role');
            guidance.textContent = t(TASK_STAGES[activeIndex].descriptionKey);
            // Input labels and action hints already explain the first two steps.
            // Reserve visible guidance for reviewing and using the actual results.
            guidance.className = activeIndex >= 2 ? 'small text-body-secondary mb-2' : 'visually-hidden';
        }
        TASK_STAGES.forEach(function (stage, index) {
            var item = document.getElementById(stage.id);
            if (!item) {
                return;
            }
            item.removeAttribute('aria-current');
            if (index < activeIndex) {
                item.dataset.state = 'complete';
            } else if (index === activeIndex) {
                item.dataset.state = state || 'current';
                item.setAttribute('aria-current', 'step');
            } else {
                item.dataset.state = 'upcoming';
            }
        });
    }

    function hasReviewedCandidates() {
        var state = window.TaxonomyState;
        if (!state) return false;
        // An explicitly cleared report cannot be replaced by an older projection.
        var report = Object.prototype.hasOwnProperty.call(state, 'currentRelationSearchReport')
            ? state.currentRelationSearchReport : state.currentArchView?.relationSearchReport;
        var review = {candidateCohortSize: state.currentCandidateCohortSize,
            architectureView: state.currentArchView, relationSearchReport: report};
        return window.TaxonomyCandidateEvidence?.isCandidate(review) === true
            && Array.isArray(report?.sources) && report.sources.some(source => source?.node?.id);
    }

    function syncTaskProgress() {
        var input = document.getElementById('businessText');
        var analyzeButton = document.getElementById('analyzeBtn');
        var spinner = document.getElementById('analyzeSpinner');
        var nextAction = document.getElementById('taskNextAction');
        var reportAction = document.getElementById('exportDecisionReportDocx');
        if (!input || !analyzeButton || !nextAction) {
            return;
        }

        var text = input.value.trim();
        var scores = window.TaxonomyState && window.TaxonomyState.currentScores;
        var hasScores = scores && Object.keys(scores).length > 0;
        var hasCandidates = hasReviewedCandidates();
        var hasResults = hasScores || hasCandidates;
        var stale = input.classList.contains('stale-results');
        var running = spinner && !spinner.classList.contains('d-none');
        var session = window.TaxonomyAnalysisSession?.state?.();
        var recovery = window.TaxonomyAnalysisRecovery;
        var managed = recovery?.isManaged?.() === true;
        var admissionRejected = managed && recovery.isAdmissionRejected?.() === true;
        // A passive status read does not invalidate an already confirmed result.
        // Keep its read-only review route stable while mutation guards remain strict.
        var confirmedObservation = typeof recovery?.hasConfirmedObservation === 'function'
            ? recovery.hasConfirmedObservation() : recovery?.isStatusKnown?.();
        var unconfirmed = managed && !admissionRejected && confirmedObservation === false;
        var unavailable = analyzeButton.disabled || session?.ready === false;
        var error = admissionRejected || ['ERROR', 'FAILED'].includes(window.TaxonomyState?.lastAnalysisStatus)
            || Boolean(document.getElementById('copilotContent')?.querySelector('[data-operation-status="FAILED"]'));
        var reportReady = Boolean(hasResults && !stale && !running && !error);

        if (reportAction) {
            reportAction.classList.toggle('d-none', !reportReady);
            reportAction.setAttribute('aria-hidden', reportReady ? 'false' : 'true');
            reportAction.tabIndex = reportReady ? 0 : -1;
        }

        nextAction.className = 'btn btn-sm btn-outline-primary';
        nextAction.disabled = false;
        if (!text) {
            reviewAcknowledged = false;
            setTaskState(0, 'current');
            nextAction.textContent = t('analysis.task.next.enter');
            nextAction.disabled = true;
            nextAction.dataset.action = 'focus-input';
        } else if (running) {
            reviewAcknowledged = false;
            setTaskState(1, 'current');
            nextAction.textContent = t('analysis.task.next.running');
            nextAction.disabled = true;
            nextAction.dataset.action = 'running';
        } else if (unconfirmed) {
            reviewAcknowledged = false;
            setTaskState(1, 'current');
            nextAction.textContent = t('analysis.task.next.checkStatus');
            nextAction.dataset.action = 'check-analysis-status';
            nextAction.disabled = session?.ready === false;
            var guidance = document.getElementById('taskGuidance');
            if (guidance) {
                guidance.className = 'small text-body-secondary mb-2';
                guidance.textContent = t('analysis.task.status.unconfirmed');
            }
        } else if (unavailable && (!hasResults || stale || error)) {
            reviewAcknowledged = false;
            setTaskState(1, 'current');
            nextAction.textContent = t('analysis.task.next.unavailable');
            nextAction.disabled = true;
            nextAction.dataset.action = 'unavailable';
        } else if (error && !stale) {
            reviewAcknowledged = false;
            setTaskState(1, 'error');
            nextAction.textContent = t('analysis.task.next.retry');
            nextAction.className = 'btn btn-sm btn-danger';
            nextAction.dataset.action = 'analyze';
        } else if (stale) {
            reviewAcknowledged = false;
            setTaskState(1, 'current');
            nextAction.textContent = t('analysis.task.next.update');
            nextAction.dataset.action = 'analyze';
        } else if (hasResults && reviewAcknowledged) {
            setTaskState(3, 'current');
            nextAction.textContent = t('analysis.task.next.continue');
            nextAction.dataset.action = 'open-architecture';
        } else if (hasResults) {
            setTaskState(2, 'current');
            var strongest = strongestKnownMatch(scores);
            nextAction.textContent = t(strongest && strongest.score > 0
                ? 'analysis.task.next.results' : 'analysis.task.next.assessments');
            if (strongest && strongest.score === 0) {
                document.getElementById('taskGuidance').textContent = t('analysis.task.review.noMatch');
            } else if (!strongest) {
                var area = strongestKnownAssessment(scores, true);
                if (area) {
                    document.getElementById('taskGuidance').textContent = area.code + ' · '
                        + t('browse.container.relevance', area.score);
                }
            }
            nextAction.dataset.action = 'review-results';
        } else {
            reviewAcknowledged = false;
            setTaskState(1, 'current');
            nextAction.textContent = t('analysis.task.next.run');
            nextAction.dataset.action = 'analyze';
        }
    }

    function strongestKnownMatch(scores) {
        return strongestKnownAssessment(scores, false);
    }

    function strongestKnownAssessment(scores, containersOnly) {
        var selected = null;
        function visit(nodes) {
            (nodes || []).forEach(function (node) {
                var score = scores && scores[node.code];
                if (window.TaxonomyUtils.isTaxonomyContainer(node) === containersOnly
                        && typeof score === 'number' && Number.isFinite(score)
                        && score >= 0 && (!selected || score > selected.score)) {
                    selected = { code: node.code, score: score };
                }
                visit(node.children);
            });
        }
        visit(window.TaxonomyState && window.TaxonomyState.taxonomyData);
        return selected;
    }

    function performNextAction() {
        var button = document.getElementById('taskNextAction');
        var action = button && button.dataset.action;
        if (action === 'analyze') {
            document.getElementById('analyzeBtn')?.click();
        } else if (action === 'check-analysis-status') {
            var recovery = window.TaxonomyAnalysisRecovery;
            if (recovery?.isManaged?.() && window.TaxonomyAnalysisSession?.state?.().ready !== false) recovery.open();
            else syncTaskProgress();
        } else if (action === 'review-results') {
            var state = window.TaxonomyState;
            if (hasReviewedCandidates()) {
                // Candidate assessments can contain questions or a justified rejection
                // without numeric relevance. Review their retained evidence directly.
                var report = document.getElementById('relationSearchReportPanel');
                if (!report || report.hidden || !report.textContent.trim()) {
                    showReviewUnavailable();
                    return;
                }
                var details = report.querySelector('details.relation-search-report');
                if (details) details.open = true;
                report.tabIndex = -1;
                report.scrollIntoView({block: 'center'});
                report.focus({preventScroll: true});
                reviewAcknowledged = true;
                syncTaskProgress();
                return;
            }
            var match = strongestKnownMatch(state && state.currentScores);
            // Area-only analysis has an existing assessment to review, but no
            // catalogue match. Keep that distinction in selection and focus.
            var assessment = match || strongestKnownAssessment(state && state.currentScores, true);
            var browse = window.TaxonomyBrowse;
            var scoring = window.TaxonomyScoring;
            if (assessment && browse && scoring) {
                // The text tree exposes the score and rationale, including deferred
                // descendants. Expanding it through the browse API never starts an LLM call.
                browse.switchView('list');
                scoring.expandNodeByCode(assessment.code, true);
                var target = browse.findRenderedNode ? browse.findRenderedNode(assessment.code)
                    : document.querySelector('#taxonomyTree .tax-node[data-code="'
                        + CSS.escape(assessment.code) + '"]');
                if (!match && target) {
                    target = target.querySelector('.tax-container-toggle')
                        || target.querySelector('.tax-container-heading');
                } else if (target) {
                    target = target.querySelector(':scope > .tax-node-header[role="treeitem"]');
                }
                if (!target) {
                    showReviewUnavailable();
                    return;
                }
                if (match) {
                    var targetTree = target.closest('[role="tree"]')
                        || document.getElementById('taxonomyTree');
                    if (targetTree) {
                        targetTree.querySelectorAll('[role="treeitem"][tabindex="0"]').forEach(function (node) {
                            node.tabIndex = -1;
                        });
                    }
                    target.tabIndex = 0;
                } else if (target.tagName !== 'BUTTON') {
                    target.tabIndex = -1;
                }
                target.scrollIntoView({ block: 'center' });
                target.focus({ preventScroll: true });
                reviewAcknowledged = true;
                syncTaskProgress();
            } else {
                showReviewUnavailable();
            }
        } else if (action === 'open-architecture') {
            if (typeof window.navigateToPage === 'function') {
                window.navigateToPage('architecture');
            } else {
                document.getElementById('applicationArchitectureLink')?.click();
            }
        } else {
            document.getElementById('businessText')?.focus();
        }
    }

    function showReviewUnavailable() {
        var guidance = document.getElementById('taskGuidance');
        if (guidance) {
            guidance.className = 'small text-body-secondary mb-2';
            guidance.textContent = t('analysis.task.review.unavailable');
            guidance.setAttribute('role', 'status');
        }
    }

    function monitorTaskProgress() {
        var input = document.getElementById('businessText');
        var analyzeButton = document.getElementById('analyzeBtn');
        var status = document.getElementById('statusArea');
        var tree = document.getElementById('taxonomyTree');
        if (input) {
            input.addEventListener('input', function () {
                reviewAcknowledged = false;
                syncTaskProgress();
            });
        }
        if (analyzeButton) {
            analyzeButton.addEventListener('click', function () {
                reviewAcknowledged = false;
                setTaskState(1, 'current');
                requestAnimationFrame(syncTaskProgress);
            });
        }
        [status, tree, analyzeButton].filter(Boolean).forEach(function (surface) {
            new MutationObserver(syncTaskProgress).observe(surface, {
                attributes: true,
                childList: true,
                subtree: true,
                characterData: true
            });
        });
        document.addEventListener('taxonomy:analysis-recovery-updated', syncTaskProgress);
        syncTaskProgress();
    }

    function installExpertShortcuts() {
        var analyzeLink = document.getElementById('applicationRequirementLink');
        var operationalSummary = document.querySelector('#operationalContextDetails > summary');
        if (analyzeLink) {
            analyzeLink.title = t('analysis.task.shortcut.analyze');
        }
        if (operationalSummary) {
            operationalSummary.title = t('analysis.task.shortcut.operational');
        }
        if (expertShortcutsInstalled) {
            return;
        }
        expertShortcutsInstalled = true;
        document.addEventListener('keydown', function (event) {
            if (!event.altKey || !event.shiftKey) {
                return;
            }
            if (event.key.toLowerCase() === 'a') {
                event.preventDefault();
                analyzeLink?.click();
                document.getElementById('businessText')?.focus();
            } else if (event.key.toLowerCase() === 'o') {
                event.preventDefault();
                var details = document.getElementById('operationalContextDetails');
                if (details) {
                    details.open = !details.open;
                    details.querySelector('summary')?.focus();
                }
            }
        });
    }

    function initTaskHierarchy() {
        createTaskProgress();
        createOperationalContext();
        createSecondaryToolsDisclosure();
        monitorTaskProgress();
        installExpertShortcuts();
    }

    function init(automatic) {
        installOverlayLane();
        var preparation = window.TaxonomyDatabaseSetup
            ? window.TaxonomyDatabaseSetup.prepareWelcome() : Promise.resolve(false);
        return preparation.then(function (databasePrompt) {
            // A direct architecture entry already identifies the user's task.
            // Leave the guide available on demand without marking it as seen.
            if (!automatic || window.location.hash !== '#architecture') {
                initWelcomeOverlay(databasePrompt);
            }
            initTaskHierarchy();
        });
    }

    function scheduleInit(automatic) {
        return TaxonomyI18n.ready().then(function () { return init(automatic === true); });
    }

    function scheduleAutomaticInit() {
        return scheduleInit(true);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', scheduleAutomaticInit);
    } else {
        scheduleAutomaticInit();
    }

    window.TaxonomyOnboarding = {
        init: scheduleInit,
        dismiss: dismiss,
        reset: reset,
        syncTaskProgress: syncTaskProgress,
        refreshOverlayLane: refreshOverlayLane,
        isElementUnobscured: isElementUnobscured
    };
})();

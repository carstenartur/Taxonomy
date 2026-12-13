/**
 * DSL Editor — Frontend logic for the Architecture DSL panel.
 *
 * Calls /api/dsl/* endpoints for:
 *  - Editing, parsing, validating DSL text
 *  - Committing versions (with branch, author, message)
 *  - Browsing commit history & computing diffs
 *  - Managing branches (list, create, fork)
 *  - Materialising DSL into the database (full & incremental)
 *
 * The editor uses CodeMirror 6 (loaded via taxonomy-dsl-codemirror.mjs).
 * window.dslCmView is the EditorView instance once the module has initialised.
 */
(function () {
    'use strict';

    var t = TaxonomyI18n.t;

    // ── DOM references ──────────────────────────────────────────────
    var parseBtn, validateBtn, formatBtn, commitBtn, materializeBtn, loadCurrentBtn;
    var branchSelect, newBranchBtn, authorInput, messageInput;
    var validationOutput, historyBody, diffOutput, statusArea;
    var materializeIncrBtn, mergeBtn;
    var editorContainer;
    var statusTimer = null;

    document.addEventListener('DOMContentLoaded', init);

    // ── CodeMirror helpers ──────────────────────────────────────────
    function getEditorContent() {
        var view = window.dslCmView;
        return view ? view.state.doc.toString() : '';
    }

    function setEditorContent(text, preserveReadingState) {
        var view = window.dslCmView;
        window.TaxonomyDslExternal?.clearProvenance();
        if (view && window.dslReadingTools) {
            window.dslReadingTools.replaceDocument(text, { preserve: preserveReadingState === true });
        } else if (view) {
            view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } });
        }
    }

    // Expose format callback so the CodeMirror Shift+Alt+F keymap can call it
    window.dslFormatContent = function () { return formatDsl(); };

    function init() {
        editorContainer   = document.getElementById('dslEditorContainer');
        parseBtn          = document.getElementById('dslParseBtn');
        validateBtn       = document.getElementById('dslValidateBtn');
        formatBtn         = document.getElementById('dslFormatBtn');
        commitBtn         = document.getElementById('dslCommitBtn');
        materializeBtn    = document.getElementById('dslMaterializeBtn');
        materializeIncrBtn = document.getElementById('dslMaterializeIncrBtn');
        loadCurrentBtn    = document.getElementById('dslLoadCurrentBtn');
        branchSelect      = document.getElementById('dslBranchSelect');
        newBranchBtn      = document.getElementById('dslNewBranchBtn');
        mergeBtn          = document.getElementById('dslMergeBtn');
        authorInput       = document.getElementById('dslAuthorInput');
        messageInput      = document.getElementById('dslMessageInput');
        validationOutput  = document.getElementById('dslValidationOutput');
        historyBody       = document.getElementById('dslHistoryBody');
        diffOutput        = document.getElementById('dslDiffOutput');
        statusArea        = document.getElementById('dslStatusArea');

        if (!editorContainer) return; // tab not rendered yet

        // Bind buttons
        if (parseBtn)          parseBtn.addEventListener('click', parseDsl);
        if (validateBtn)       validateBtn.addEventListener('click', validateDsl);
        if (formatBtn)         formatBtn.addEventListener('click', formatDsl);
        if (commitBtn)         commitBtn.addEventListener('click', commitDsl);
        if (materializeBtn)    materializeBtn.addEventListener('click', materializeDsl);
        if (materializeIncrBtn) materializeIncrBtn.addEventListener('click', materializeIncremental);
        if (loadCurrentBtn)    loadCurrentBtn.addEventListener('click', loadCurrent);
        document.getElementById('dslCompareCatalogueBtn')?.addEventListener('click', function () {
            return readEditorText(options => window.TaxonomyDslApi.compareCatalogue(getEditorContent(), options), {
                loading:t('dsl.loading'), success:(_, response) => t('dsl.comparison.preview', response.headers.get('X-Taxonomy-Comparison-Catalogue')),
                failure:'dsl.load.failed'
            }, true, false);
        });
        if (newBranchBtn)      newBranchBtn.addEventListener('click', createBranch);
        if (mergeBtn)          mergeBtn.addEventListener('click', mergeBranch);
        if (branchSelect)      branchSelect.addEventListener('change', onBranchChange);

        // CodeMirror, workspace routing and the context bar initialize independently.
        if (window.dslCmView) {
            loadInitialCurrent();
        } else {
            editorContainer.addEventListener('cm-ready', loadInitialCurrent, { once: true });
        }
    }

    // ── Status helper ───────────────────────────────────────────────
    function showStatus(msg, type) {
        if (!statusArea) return;
        if (statusTimer !== null) clearTimeout(statusTimer);
        statusTimer = null;
        var cls = type === 'error' ? 'alert-danger' : type === 'success' ? 'alert-success' : 'alert-info';
        statusArea.className = 'alert ' + cls + ' py-2 small mb-2';
        statusArea.textContent = msg;
        statusArea.classList.remove('d-none');
        if (type !== 'error') {
            statusTimer = setTimeout(function () {
                statusTimer = null;
                statusArea.classList.add('d-none');
            }, 6000);
        }
    }

    // The canonical transport rejects HTTP failures before a command can report
    // success. Mutations must not be retried automatically.
    function requestDslJson(pending) {
        return pending.then(function (response) { return response.json(); });
    }

    function showCommandFailure(error, messageKey, validationKey, resultTitleKey) {
        if (error?.code === 'ABORTED') return;
        var data = error.responseBody;
        if (data && data.valid === false) {
            renderValidation(data);
            if (error.status === 400 && validationKey) {
                showStatus(t(validationKey), 'error');
                return;
            }
        }
        showStatus(t(messageKey, error.message), 'error');
        if (resultTitleKey && window.TaxonomyOperationResult) {
            window.TaxonomyOperationResult.showError(t(resultTitleKey), error.message);
        }
    }

    // ── Load current architecture as DSL ────────────────────────────
    var textRequest = 0, textAbort = null, textSuspended = false;
    window.addEventListener('pagehide', function () {
        textSuspended = true; textRequest++; if (textAbort) textAbort.abort();
    });
    window.addEventListener('pageshow', function () { textSuspended = false; });

    function selectedProject() {
        var runtime = window.__TaxonomyAnalysisSessionContext?.runtime;
        var route = window.TaxonomyArchitectureWorkflow?.getScope() || {};
        var navigation = window.TaxonomyContextBar?.getCurrentContext();
        var lifecycle = window.TaxonomyArchitectureLifecycle;
        var selected = lifecycle?.selectedContext?.();
        var visible = window.TaxonomyAppChrome?.getContext()?.architecture;
        var scope = Object.assign({}, route);
        if (scope.workspaceId == null) scope.workspaceId = runtime?.workspaceId;
        if (navigation?.mode === 'READ_ONLY' && navigation.commitId) {
            scope.branch = navigation.branch;
            scope.commit = navigation.commitId;
        } else if (selected && (!visible || (visible.repositoryId === selected.repositoryId
                && visible.branch === selected.branch && visible.workspaceScopeKey === selected.workspaceScopeKey))) {
            scope.repositoryId = selected.repositoryId;
            scope.workspaceId = selected.workspaceId ?? (selected.workspaceScopeKey === '__shared__' ? '' : selected.workspaceScopeKey);
            scope.branch = selected.branch;
            if (lifecycle.state()?.source === 'GIT_CHECKPOINT') scope.commit = selected.commit;
            else scope.revision = selected.revision;
        } else if (visible?.repositoryId && visible.branch) {
            scope.repositoryId = visible.repositoryId;
            scope.workspaceId = visible.workspaceId ?? (visible.workspaceScopeKey === '__shared__' ? '' : visible.workspaceScopeKey);
            scope.branch = visible.branch;
            scope.commit = visible.commit;
        } else {
            scope.branch = navigation?.branch || scope.branch;
            scope.commit = navigation?.commitId;
        }
        return scope;
    }
    function editorScope() {
        var runtime = window.__TaxonomyAnalysisSessionContext?.runtime;
        var context = window.TaxonomyContextBar?.getCurrentContext();
        return JSON.stringify([runtime?.workspaceId, runtime?.analysisGeneration,
            context?.branch, context?.commitId, branchSelect?.value, selectedProject()]);
    }

    // An external preview is a read. Its explicit acceptance may replace only
    // the same editor document in the same selected architecture. Existing
    // in-flight reads must not replace the accepted text afterwards.
    function externalTarget() {
        var view = window.dslCmView, project = selectedProject();
        if (!view || textSuspended || !project.repositoryId) return null;
        return {repositoryId: project.repositoryId, branch: project.branch,
            view: view, document: view.state.doc, scope: editorScope(), request: textRequest};
    }
    function externalTargetCurrent(target) {
        return Boolean(target && !textSuspended && target.view === window.dslCmView
            && target.document === target.view.state.doc && target.scope === editorScope()
            && target.request === textRequest);
    }
    window.TaxonomyDslEditor = Object.freeze({
        externalTarget: externalTarget,
        externalTargetCurrent: externalTargetCurrent,
        acceptExternal: function (target, text) {
            if (!externalTargetCurrent(target) || typeof text !== 'string' || !text.trim()) return false;
            textRequest++;
            if (textAbort) textAbort.abort();
            textAbort = null;
            setEditorContent(text, false);
            showStatus(t('dsl.external.loaded'), 'success');
            return true;
        }
    });

    function sessionInitialization() {
        if (window.TaxonomyAnalysisSession?.whenInitialized) return window.TaxonomyAnalysisSession.whenInitialized();
        if (window.TaxonomyAnalysisSessionReady) return window.TaxonomyAnalysisSessionReady;
        var loader = document.querySelector('script[data-taxonomy-analysis-session]');
        if (!loader) return Promise.resolve(true); // Standalone editor without session lifecycle.
        return new Promise(function (resolve) {
            function finish(value) {
                loader.removeEventListener('load', loaded);
                loader.removeEventListener('error', failed);
                resolve(value);
            }
            function loaded() { finish(window.TaxonomyAnalysisSessionReady || false); }
            function failed() { finish(false); }
            loader.addEventListener('load', loaded, { once: true });
            loader.addEventListener('error', failed, { once: true });
        });
    }

    async function loadInitialCurrent() {
        var view = window.dslCmView;
        if (!view || textSuspended) return;
        var original = view.state.doc, request = textRequest;
        function current() {
            return !textSuspended && request === textRequest && window.dslCmView === view && view.state.doc === original;
        }
        function workspaceScope() {
            var runtime = window.__TaxonomyAnalysisSessionContext?.runtime;
            return JSON.stringify([runtime?.workspaceId, runtime?.analysisGeneration]);
        }
        try {
            var ready = await sessionInitialization();
            if (!current()) return;
            if (!ready) throw new Error(t('workspace.provisioning.failed'));
            var workspace = workspaceScope();
            // The architecture workspace publishes the selected repository after restoring its source.
            var architecture = window.TaxonomyArchitectureWorkspace;
            if (architecture?.ready && await architecture.ready() === false) {
                throw new Error(t('dsl.reading.invalidResponse'));
            }
            if (!current() || workspace !== workspaceScope()) return;
            // Refetch after routing is pinned; discard any earlier unscoped context response.
            if (window.TaxonomyContextBar && !await window.TaxonomyContextBar.fetchAndRender('contextBar')) {
                throw new Error(t('dsl.reading.invalidResponse'));
            }
            if (!current() || workspace !== workspaceScope()) return;
            await loadBranches();
            if (current() && workspace === workspaceScope()) await loadCurrent();
        } catch (error) {
            if (error?.code === 'ABORTED') return;
            if (current()) showStatus(t('dsl.load.failed', error.message), 'error');
        }
    }

    async function readEditorText(read, labels, preserve, json) {
        var view = window.dslCmView;
        if (!view || textSuspended) return;
        var original = view.state.doc, scope = editorScope(), request = ++textRequest;
        if (textAbort) textAbort.abort();
        var controller = new AbortController(); textAbort = controller;
        showStatus(labels.loading, 'info');
        function current() {
            return request === textRequest && !textSuspended && !controller.signal.aborted
                && window.dslCmView === view && editorScope() === scope;
        }
        try {
            var response = await read({signal:controller.signal, timeoutMillis:10000});
            if (!response.ok) throw new Error('HTTP ' + response.status);
            var contentType = response.headers.get('Content-Type') || '';
            var text;
            if (json) {
                if (!contentType.toLowerCase().startsWith('application/json')) throw new Error(t('dsl.reading.invalidResponse'));
                text = (await response.json()).dslText;
            } else {
                if (!contentType.toLowerCase().startsWith('text/plain')) throw new Error(t('dsl.reading.invalidResponse'));
                text = await response.text();
            }
            if (typeof text !== 'string' || (preserve && original.toString().trim() && !text.trim())) {
                throw new Error(t('dsl.reading.invalidResponse'));
            }
            if (!current()) return;
            if (view.state.doc !== original) {
                showStatus(t('dsl.reading.newerDraft'), 'info'); return;
            }
            setEditorContent(text, preserve);
            showStatus(labels.success(text, response), 'success');
        } catch (error) {
            if (error?.code === 'ABORTED') return;
            if (current()) showStatus(t(labels.failure, error.message), 'error');
        } finally {
            if (request === textRequest) textAbort = null;
        }
    }

    function loadCurrent() {
        return readEditorText(options => window.TaxonomyDslApi.projectText(selectedProject(), options), {
            loading: t('dsl.loading'), success: (text, response) => {
                var generation = response.headers.get('X-Taxonomy-Catalogue-Revision');
                return generation ? t('dsl.loaded.catalogue', text.length, generation)
                    : t('dsl.loaded.unknownCatalogue', text.length);
            }, failure: 'dsl.load.failed'
        }, false, false);
    }

    // ── Parse ───────────────────────────────────────────────────────
    function parseDsl() {
        showStatus(t('dsl.parsing'), 'info');
        window.TaxonomyDslApi.parse(getEditorContent())
            .then(function (r) { return r.json(); })
            .then(function (data) {
                renderValidation(data);
                if (data.valid === false) showStatus(t('dsl.invalid'), 'error');
                else showStatus(t('dsl.parsed', data.elements, data.relations), 'success');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return; showStatus(t('dsl.parse.error', e.message), 'error'); });
    }

    // ── Validate ────────────────────────────────────────────────────
    function validateDsl() {
        showStatus(t('dsl.validating'), 'info');
        window.TaxonomyDslApi.validate(getEditorContent())
            .then(function (r) { return r.json(); })
            .then(function (data) {
                renderValidation(data);
                showStatus(data.valid ? t('dsl.valid') : t('dsl.invalid'), data.valid ? 'success' : 'error');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return; showStatus(t('dsl.validate.error', e.message), 'error'); });
    }

    // ── Format ──────────────────────────────────────────────────────
    function formatDsl() {
        return readEditorText(options => window.TaxonomyDslApi.format(getEditorContent(), options), { loading: t('dsl.formatting'), success: () => t('dsl.formatted'), failure: 'dsl.format.error' }, true, false);
    }

    function renderValidation(data) {
        if (!validationOutput) return;
        var html = '';
        if (data.valid) {
            html = '<span class="text-success">' + escapeHtml(t('views.valid')) + '</span>';
            if (data.elements !== undefined) {
                html += escapeHtml(' — ' + data.elements + ' elements, ' + data.relations + ' relations');
            }
        } else {
            html = '<span class="text-danger">' + escapeHtml(t('dsl.invalid')) + '</span><ul class="mb-0 mt-1">';
            (data.errors || []).forEach(function (e) {
                html += '<li class="text-danger small">' + escapeHtml(e) + '</li>';
            });
            html += '</ul>';
        }
        if (data.warnings && data.warnings.length > 0) {
            html += '<ul class="mb-0 mt-1">';
            data.warnings.forEach(function (w) {
                html += '<li class="text-warning small">⚠ ' + escapeHtml(w) + '</li>';
            });
            html += '</ul>';
        }
        validationOutput.innerHTML = html;
    }

    // ── Commit ──────────────────────────────────────────────────────
    function commitDsl() {
        var branch = branchSelect ? branchSelect.value : 'draft';
        var submittedMessage = messageInput ? messageInput.value : '';
        var message = submittedMessage.trim();
        if (!message) { message = t('dsl.commit.default.message'); }
        showStatus(t('dsl.committing', branch), 'info');
        return requestDslJson(window.TaxonomyDslApi.commit(branch, message, getEditorContent()))
            .then(function (data) {
                if (data.valid === false) {
                    showStatus(t('dsl.commit.rejected'), 'error');
                    renderValidation(data);
                    return;
                }
                showStatus(t('dsl.committed', data.commitId || data.documentId), 'success');
                if (messageInput && messageInput.value === submittedMessage) messageInput.value = '';
                loadHistory(branch);
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return; showCommandFailure(e, 'dsl.commit.error', 'dsl.commit.rejected'); });
    }

    // ── Materialize (full) ──────────────────────────────────────────
    function materializeDsl() {
        var branch = branchSelect ? branchSelect.value : '';
        showStatus(t('dsl.materializing'), 'info');
        return requestDslJson(window.TaxonomyDslApi.materialize(branch, getEditorContent()))
            .then(function (data) {
                if (data.valid === false) {
                    showStatus(t('dsl.materialize.validation.failed'), 'error');
                    renderValidation(data);
                    return;
                }
                showStatus(t('dsl.materialized', data.relationsCreated, data.hypothesesCreated), 'success');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return;
                showCommandFailure(e, 'dsl.materialize.error', 'dsl.materialize.validation.failed');
            });
    }

    // ── Materialize incremental ─────────────────────────────────────
    function materializeIncremental() {
        // Get the last two documents from history to do an incremental materialization
        var branch = branchSelect ? branchSelect.value : 'draft';
        showStatus(t('dsl.incremental.loading'), 'info');
        return requestDslJson(window.TaxonomyDslApi.history(branch))
            .then(function (response) {
                var docs = response.commits || response;
                if (docs.length < 2) {
                    showStatus(t('dsl.incremental.need.commits', branch), 'error');
                    return;
                }
                var afterId = docs[0].documentId;
                var beforeId = docs[1].documentId;
                return requestDslJson(window.TaxonomyDslApi.materializeIncremental(afterId, beforeId));
            })
            .then(function (data) {
                if (!data) return;
                if (data.valid === false) {
                    showStatus(t('dsl.materialize.validation.failed'), 'error');
                    renderValidation(data);
                    return;
                }
                showStatus(t('dsl.incremental.done', data.relationsCreated, data.hypothesesCreated), 'success');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return;
                showCommandFailure(e, 'dsl.incremental.error', 'dsl.materialize.validation.failed');
            });
    }

    // ── Branches ────────────────────────────────────────────────────
    function loadBranches() {
        return window.TaxonomyDslApi.branches()
            .then(function (r) { return r.json(); })
            .then(function (branches) {
                if (!branchSelect) return;
                var current = branchSelect.value || 'draft';
                branchSelect.innerHTML = '';
                // Always include draft
                var hasDraft = false;
                branches.forEach(function (b) {
                    var opt = document.createElement('option');
                    opt.value = b.name;
                    opt.textContent = b.name + (b.headCommitId ? ' (' + b.headCommitId.substring(0, 8) + ')' : '');
                    branchSelect.appendChild(opt);
                    if (b.name === 'draft') hasDraft = true;
                });
                if (!hasDraft) {
                    var opt = document.createElement('option');
                    opt.value = 'draft';
                    opt.textContent = t('dsl.branch.draft.new');
                    branchSelect.insertBefore(opt, branchSelect.firstChild);
                }
                branchSelect.value = current;
                loadHistory(current);
            })
            .catch(function () {
                // Fallback: just show draft
                if (branchSelect) {
                    branchSelect.innerHTML = '<option value="draft">draft</option>';
                }
            });
    }

    function onBranchChange() {
        var branch = branchSelect ? branchSelect.value : 'draft';
        loadHistory(branch);
    }

    function createBranch() {
        var name = prompt(t('dsl.branch.prompt'));
        if (!name || !name.trim()) return;
        name = name.trim();
        var fromBranch = branchSelect ? branchSelect.value : 'draft';
        showStatus(t('dsl.branch.creating', name, fromBranch), 'info');
        return requestDslJson(window.TaxonomyDslApi.createBranch(name, fromBranch))
            .then(function (data) {
                if (data.error) {
                    showStatus(t('dsl.branch.create.failed', data.error), 'error');
                    return;
                }
                showStatus(t('dsl.branch.create.success', name), 'success');
                loadBranches();
                if (branchSelect) branchSelect.value = name;
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return; showCommandFailure(e, 'dsl.branch.error'); });
    }

    // ── History ─────────────────────────────────────────────────────
    function loadHistory(branch) {
        if (!historyBody) return;
        window.TaxonomyDslApi.history(branch)
            .then(function (r) { return r.json(); })
            .then(function (response) {
                var docs = response.commits || response;
                renderHistory(docs);
            })
            .catch(function () {
                historyBody.innerHTML = '<tr><td colspan="4" class="text-muted">' + t('dsl.history.failed') + '</td></tr>';
            });
    }

    function renderHistory(docs) {
        if (!historyBody) return;
        if (!docs || docs.length === 0) {
            historyBody.innerHTML = '<tr><td colspan="4" class="text-muted">' + t('dsl.history.empty') + '</td></tr>';
            return;
        }
        var html = '';
        docs.forEach(function (d, i) {
            var ts = d.timestamp ? new Date(d.timestamp).toLocaleString() : '—';
            var commitShort = d.commitId ? d.commitId.substring(0, 8) : '—';
            html += '<tr>';
            html += '<td><code class="small">' + escapeHtml(commitShort) + '</code></td>';
            html += '<td class="small">' + escapeHtml(d.branch || '') + '</td>';
            html += '<td class="small">' + escapeHtml(ts) + '</td>';
            html += '<td>';
            if (d.commitId) {
                html += '<button class="btn btn-sm btn-outline-secondary me-1 dsl-load-commit" data-commit-id="' + escapeHtml(d.commitId) + '" title="Load this version">📂</button>';
                html += '<button class="btn btn-sm btn-outline-warning me-1 dsl-cherry-pick-btn" data-commit-id="' + escapeHtml(d.commitId) + '" title="Cherry-pick this commit onto another branch">🍒</button>';
            }
            if (i < docs.length - 1 && d.commitId && docs[i + 1].commitId) {
                html += '<button class="btn btn-sm btn-outline-info dsl-diff-btn" data-before="' + escapeHtml(docs[i + 1].commitId) + '" data-after="' + escapeHtml(d.commitId) + '" title="Diff with previous">🔍</button>';
            }
            html += '</td>';
            html += '</tr>';
        });
        historyBody.innerHTML = html;

        // Bind load-commit buttons (reads from JGit)
        historyBody.querySelectorAll('.dsl-load-commit').forEach(function (btn) {
            btn.addEventListener('click', function () {
                loadCommitById(this.getAttribute('data-commit-id'));
            });
        });

        // Bind diff buttons (uses Git commit SHAs)
        historyBody.querySelectorAll('.dsl-diff-btn').forEach(function (btn) {
            btn.addEventListener('click', function () {
                var before = this.getAttribute('data-before');
                var after = this.getAttribute('data-after');
                loadDiff(before, after);
            });
        });

        // Bind cherry-pick buttons
        historyBody.querySelectorAll('.dsl-cherry-pick-btn').forEach(function (btn) {
            btn.addEventListener('click', function () {
                cherryPickCommit(this.getAttribute('data-commit-id'));
            });
        });
    }

    function loadCommitById(commitId) {
        return readEditorText(options => window.TaxonomyDslApi.gitCommit(commitId, options), {
            loading: t('dsl.commit.loading', commitId.substring(0, 8)),
            success: () => t('dsl.commit.loaded', commitId.substring(0, 8)), failure: 'dsl.load.error'
        }, false, true);
    }

    // ── Diff ────────────────────────────────────────────────────────
    function loadDiff(beforeId, afterId) {
        if (!diffOutput) return;
        showStatus(t('dsl.diff.computing'), 'info');
        window.TaxonomyDslApi.diff(beforeId, afterId)
            .then(function (r) { return r.json(); })
            .then(function (data) {
                renderDiff(data, beforeId, afterId);
                showStatus(t('dsl.diff.changes', data.totalChanges), 'success');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return;
                diffOutput.innerHTML = '<span class="text-danger">' + escapeHtml(t('dsl.diff.failed', e.message)) + '</span>';
                showStatus(t('dsl.diff.error', e.message), 'error');
            });
    }

    function loadTextDiff(beforeId, afterId) {
        if (!diffOutput) return;
        showStatus(t('dsl.diff.text.computing'), 'info');
        window.TaxonomyDslApi.textDiff(beforeId, afterId)
            .then(function (r) {
                if (!r.ok) throw new Error('Text diff failed');
                return r.text();
            })
            .then(function (patch) {
                var html = '<div class="d-flex justify-content-between align-items-center mb-2">';
                html += '<strong class="small">Unified Diff</strong>';
                html += '<button class="btn btn-sm btn-outline-info dsl-semantic-diff-toggle" data-before="' + escapeHtml(beforeId) + '" data-after="' + escapeHtml(afterId) + '">Semantic Diff</button>';
                html += '</div>';
                html += '<pre class="small bg-light p-2 rounded" style="max-height:400px; overflow:auto; white-space:pre-wrap;">' + escapeHtml(patch || '(no changes)') + '</pre>';
                diffOutput.innerHTML = html;
                diffOutput.querySelector('.dsl-semantic-diff-toggle').addEventListener('click', function () {
                    loadDiff(this.getAttribute('data-before'), this.getAttribute('data-after'));
                });
                showStatus(t('dsl.textdiff.loaded'), 'success');
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return;
                diffOutput.innerHTML = '<span class="text-danger">' + escapeHtml(t('dsl.textdiff.failed', e.message)) + '</span>';
                showStatus(t('dsl.diff.text.error', e.message), 'error');
            });
    }

    function renderDiff(data, beforeId, afterId) {
        if (!diffOutput) return;
        if (data.isEmpty) {
            diffOutput.innerHTML = '<span class="text-muted">' + TaxonomyUtils.escapeHtml(t('dsl.diff.no.changes')) + '</span>';
            return;
        }
        var html = '<div class="small">';

        // Toggle button for text diff view
        if (beforeId && afterId) {
            html += '<div class="d-flex justify-content-between align-items-center mb-2">';
            html += '<strong>' + data.totalChanges + ' change(s)</strong>';
            html += '<button class="btn btn-sm btn-outline-secondary dsl-text-diff-toggle" data-before="' + escapeHtml(beforeId) + '" data-after="' + escapeHtml(afterId) + '">Text Diff</button>';
            html += '</div>';
        } else {
            html += '<strong>' + data.totalChanges + ' change(s)</strong><br>';
        }

        if (data.addedElements > 0) html += '<span class="text-success"><span aria-hidden="true">✅</span> ' + t('dsl.incr.elements.added', data.addedElements) + '</span><br>';
        if (data.removedElements > 0) html += '<span class="text-danger"><span aria-hidden="true">❌</span> − ' + data.removedElements + ' ' + t('dsl.diff.elements.removed') + '</span><br>';
        if (data.changedElements > 0) html += '<span class="text-warning"><span aria-hidden="true">⚠️</span> ~ ' + data.changedElements + ' ' + t('dsl.diff.elements.changed') + '</span><br>';
        if (data.addedRelations > 0) html += '<span class="text-success"><span aria-hidden="true">✅</span> ' + t('dsl.incr.relations.added', data.addedRelations) + '</span><br>';
        if (data.removedRelations > 0) html += '<span class="text-danger"><span aria-hidden="true">❌</span> − ' + data.removedRelations + ' ' + t('dsl.diff.relations.removed') + '</span><br>';
        if (data.changedRelations > 0) html += '<span class="text-warning"><span aria-hidden="true">⚠️</span> ~ ' + data.changedRelations + ' ' + t('dsl.diff.relations.changed') + '</span><br>';

        // Show details if present
        if (data.details) {
            var d = data.details;
            if (d.addedElements && d.addedElements.length > 0) {
                html += '<details class="mt-2"><summary class="text-success"><span aria-hidden="true">+</span> ' + t('dsl.incr.section.elements', d.addedElements.length) + '</summary><ul>';
                d.addedElements.forEach(function (e) {
                    html += '<li><code>' + escapeHtml(e.id) + '</code> ' + escapeHtml(e.title || '') + ' <small class="text-muted">(' + escapeHtml(e.type || '') + ')</small></li>';
                });
                html += '</ul></details>';
            }
            if (d.removedElements && d.removedElements.length > 0) {
                html += '<details class="mt-1"><summary class="text-danger"><span aria-hidden="true">−</span> Removed Elements (' + d.removedElements.length + ')</summary><ul>';
                d.removedElements.forEach(function (e) {
                    html += '<li><code>' + escapeHtml(e.id) + '</code> ' + escapeHtml(e.title || '') + '</li>';
                });
                html += '</ul></details>';
            }
            if (d.addedRelations && d.addedRelations.length > 0) {
                html += '<details class="mt-1"><summary class="text-success"><span aria-hidden="true">+</span> ' + t('dsl.incr.section.relations', d.addedRelations.length) + '</summary><ul>';
                d.addedRelations.forEach(function (r) {
                    html += '<li><code>' + escapeHtml(r.sourceId) + '</code> —[' + escapeHtml(r.relationType) + ']→ <code>' + escapeHtml(r.targetId) + '</code></li>';
                });
                html += '</ul></details>';
            }
            if (d.removedRelations && d.removedRelations.length > 0) {
                html += '<details class="mt-1"><summary class="text-danger"><span aria-hidden="true">−</span> Removed Relations (' + d.removedRelations.length + ')</summary><ul>';
                d.removedRelations.forEach(function (r) {
                    html += '<li><code>' + escapeHtml(r.sourceId) + '</code> —[' + escapeHtml(r.relationType) + ']→ <code>' + escapeHtml(r.targetId) + '</code></li>';
                });
                html += '</ul></details>';
            }
        }
        html += '</div>';
        diffOutput.innerHTML = html;

        // Bind text diff toggle
        var toggleBtn = diffOutput.querySelector('.dsl-text-diff-toggle');
        if (toggleBtn) {
            toggleBtn.addEventListener('click', function () {
                loadTextDiff(this.getAttribute('data-before'), this.getAttribute('data-after'));
            });
        }
    }

    // ── Cherry-pick ───────────────────────────────────────────────
    function cherryPickCommit(commitId) {
        var targetBranch = prompt(t('dsl.cherrypick.prompt', commitId.substring(0, 8)), 'review');
        if (!targetBranch || !targetBranch.trim()) return;
        targetBranch = targetBranch.trim();

        // Use preview dialog if available
        if (window.TaxonomyActionGuards) {
            window.TaxonomyActionGuards.showCherryPickPreview(commitId, targetBranch, function (targetHead) {
                executeCherryPick(commitId, targetBranch, targetHead);
            });
        } else {
            showStatus(t('guard.cherrypick.preview.unavailable'), 'error');
        }
    }

    function executeCherryPick(commitId, targetBranch, targetHead) {
        showStatus(t('dsl.cherrypick.progress', commitId.substring(0, 8), targetBranch), 'info');
        return requestDslJson(window.TaxonomyDslApi.cherryPick(commitId, targetBranch, targetHead))
            .then(function (data) {
                if (data.error) {
                    showStatus(t('dsl.cherrypick.failed', data.error), 'error');
                    if (window.TaxonomyOperationResult) {
                        window.TaxonomyOperationResult.showError(t('dsl.cherrypick.failed.title'), data.error);
                    }
                    return;
                }
                showStatus(t('dsl.cherrypick.success', data.targetBranch, data.commitId.substring(0, 8)), 'success');
                if (window.TaxonomyOperationResult) {
                    window.TaxonomyOperationResult.showSuccess(t('dsl.cherrypick.success.title'),
                        t('dsl.cherrypick.success.message', data.targetBranch, data.commitId.substring(0, 8)));
                }
                loadBranches();
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return;
                showCommandFailure(e, 'dsl.cherrypick.error', null, 'dsl.cherrypick.failed.title');
            });
    }

    // ── Merge ───────────────────────────────────────────────────────
    function mergeBranch() {
        var fromBranch = branchSelect ? branchSelect.value : 'draft';
        var intoBranch = prompt(t('dsl.merge.prompt', fromBranch), 'accepted');
        if (!intoBranch || !intoBranch.trim()) return;
        intoBranch = intoBranch.trim();

        // Use preview dialog if available
        if (window.TaxonomyActionGuards) {
            window.TaxonomyActionGuards.showMergePreview(fromBranch, intoBranch, function () {
                executeMerge(fromBranch, intoBranch);
            });
        } else {
            executeMerge(fromBranch, intoBranch);
        }
    }

    function executeMerge(fromBranch, intoBranch) {
        showStatus(t('dsl.merge.progress', fromBranch, intoBranch), 'info');
        return requestDslJson(window.TaxonomyDslApi.merge(fromBranch, intoBranch))
            .then(function (data) {
                if (data.error) {
                    showStatus(t('dsl.merge.failed', data.error), 'error');
                    if (window.TaxonomyOperationResult) {
                        window.TaxonomyOperationResult.showError(t('dsl.merge.failed.title'), data.error);
                    }
                    return;
                }
                showStatus(t('dsl.merge.success', data.fromBranch, data.intoBranch, data.commitId.substring(0, 8)), 'success');
                if (window.TaxonomyOperationResult) {
                    window.TaxonomyOperationResult.showSuccess(t('dsl.merge.success.title'),
                        t('dsl.merge.success.message', data.fromBranch, data.intoBranch, data.commitId.substring(0, 8)));
                }
                loadBranches();
            })
            .catch(function (e) { if (e?.code === 'ABORTED') return; showCommandFailure(e, 'dsl.merge.error', null, 'dsl.merge.failed.title'); });
    }

    // ── Util ────────────────────────────────────────────────────────
    var escapeHtml = TaxonomyUtils.escapeHtml;
}());

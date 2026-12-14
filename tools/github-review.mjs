#!/usr/bin/env node
// A read-only Taxonomy client. Only the explicit publish command writes to GitHub.
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {mkdir, readFile, writeFile} from 'node:fs/promises';
import {join} from 'node:path';
import {parseArgs} from 'node:util';

const usage = `node tools/github-review.mjs prepare|check|publish|verify-remote
  --base https://taxonomy.example --repository REPOSITORY_ID --workspace WORKSPACE_ID
  --branch BRANCH --project PROJECT_KEY --requirement REQUIREMENT_KEY
  --issue https://github.com/OWNER/REPO/issues/N --out NEW_DIRECTORY
  [--pr https://github.com/OWNER/REPO/pull/N] [--propose element:ID ...]
Set TAXONOMY_REVIEW_AUTHORIZATION to the full Basic or Bearer header value.`;

const sha256 = value => createHash('sha256').update(value, 'utf8').digest('hex');
const artifactPrefix = json => 'taxonomy-' + sha256(json).slice(0, 20);
const sha = /^[a-f0-9]{40}$/;
const escape = value => String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;');

function options(args) {
    const required = ['base', 'repository', 'workspace', 'branch', 'project', 'requirement', 'issue', 'out'];
    const {values: opts} = parseArgs({args, options: {
        ...Object.fromEntries([...required, 'pr'].map(key => [key, {type: 'string'}])),
        propose: {type: 'string', multiple: true, default: []}
    }});
    if (required.some(key => !opts[key]?.trim())) throw new Error(usage);
    const base = new URL(opts.base);
    const loopback = ['localhost', '127.0.0.1', '[::1]'].includes(base.hostname);
    if ((base.protocol !== 'https:' && !(base.protocol === 'http:' && loopback))
            || base.search || base.hash || base.username || base.password) {
        throw new Error('Use an HTTPS Taxonomy base URL without credentials, query or fragment (HTTP on loopback only).');
    }
    opts.base = base.href.replace(/\/+$/, '');
    const issue = /^(https:\/\/github\.com\/[A-Za-z0-9-]+\/[A-Za-z0-9_.-]+)\/issues\/[1-9]\d*$/.exec(opts.issue);
    if (!issue || new URL(opts.issue).href !== opts.issue || (opts.pr !== undefined
            && (!opts.pr.startsWith(issue[1] + '/pull/') || !/^[1-9]\d*$/.test(opts.pr.slice(issue[1].length + 6))))) {
        throw new Error('Use a GitHub.com issue URL and an optional pull request URL in the same repository.');
    }
    return opts;
}

function scopedUrl(opts, path, commit) {
    const url = new URL(opts.base + path);
    url.search = new URLSearchParams({repositoryId: opts.repository, workspaceId: opts.workspace,
        workspaceScopeKey: opts.workspace, branch: opts.branch});
    if (commit) url.searchParams.set('commit', commit);
    return url.href;
}

async function overview(opts, commit) {
    const authorization = process.env.TAXONOMY_REVIEW_AUTHORIZATION;
    if (!/^(Basic|Bearer) [^\s]+$/.test(authorization ?? '')) throw new Error(usage);
    const response = await fetch(scopedUrl(opts, '/api/architecture/lifecycle', commit), {
        headers: {authorization, 'X-Taxonomy-Workspace-Id': opts.workspace, accept: 'application/json'},
        redirect: 'error', signal: AbortSignal.timeout(30000)
    });
    if (!response.ok) throw new Error('Taxonomy read failed (HTTP ' + response.status + ').');
    const result = await response.json();
    const c = result.context;
    if (c.repositoryId !== opts.repository || c.workspaceScopeKey !== opts.workspace || c.branch !== opts.branch) {
        throw new Error('Taxonomy returned a different repository, workspace or branch.');
    }
    if (commit) {
        if (result.source !== 'GIT_CHECKPOINT' || result.projectionState !== 'HISTORICAL' || c.commit !== commit) {
            throw new Error('Taxonomy did not return the exact committed source.');
        }
    } else if (result.source !== 'WORKSPACE_REVISION' || result.projectionState !== 'READY'
            || result.publicationState !== 'CHECKPOINTED' || !sha.test(c.commit)
            || !Number.isSafeInteger(c.revision) || c.revision < 0) {
        throw new Error('A ready workspace with a completed Git checkpoint is required. Review pending changes.');
    }
    return result;
}

async function currentReview(opts, expected) {
    // Historical reads carry revision zero. Take the semantic revision from the
    // checkpointed workspace, and the actual evidence from its exact Git source.
    const {context: {commit, revision}} = await overview(opts);
    if (expected && (expected.commit !== commit || expected.modelRevision !== revision)) {
        throw new Error('STALE: Git checkpoint or model revision changed. Review a fresh export.');
    }
    const source = await overview(opts, commit);
    const matches = source.requirements.filter(row =>
        row.projectKey === opts.project && row.requirementKey === opts.requirement);
    if (matches.length !== 1) throw new Error('Expected exactly one matching requirement at the checkpoint.');
    const {id, title, version, text, contentHash, realization} = matches[0];
    if (!Number.isSafeInteger(version) || version < 1 || typeof text !== 'string' || sha256(text) !== contentHash) {
        throw new Error('Invalid requirement version or source hash.');
    }
    const {state, reviewed, changedDependencies} = realization;
    if (!['OPEN', 'COMPLETE', 'PARTIAL', 'REVIEW_REQUIRED'].includes(state)
            || (!reviewed && state !== 'OPEN')) throw new Error('Invalid realization evidence.');
    const dependencies = new Map(source.dependencies.map(d => [d.id, d]));
    const proposed = [...new Set(opts.propose)].sort().map(key => {
        const element = dependencies.get(key);
        if (!element) throw new Error('A proposed dependency is absent from the checkpoint.');
        if (element.kind === 'mapping' && (!id || element.mappingRequirementId !== id))
            throw new Error('A proposed mapping must belong to this requirement.');
        return {id: key, kind: element.kind, title: element.title};
    });
    const latest = (await overview(opts)).context;
    if (latest.commit !== commit || latest.revision !== revision) throw new Error('STALE: workspace moved during export.');
    return {
        schema: 'taxonomy.github-review/v1', repositoryId: opts.repository,
        workspaceId: opts.workspace, branch: opts.branch, commit, modelRevision: revision,
        requirement: {projectKey: opts.project, requirementKey: opts.requirement, id, title, version, contentHash, text},
        proposed, decisionStatus: state, changedDependencies,
        reviewed: reviewed ? {
            version: reviewed.requirementVersion, contentHash: reviewed.contentHash, status: reviewed.status,
            rationale: reviewed.rationale, occurredAt: reviewed.occurredAt,
            dependencies: reviewed.dependencies.map(({id, hash}) => ({id, hash}))
        } : null,
        links: {checkpoint: scopedUrl(opts, '/architecture/editor', commit), issue: opts.issue, pr: opts.pr}
    };
}

function render(review) {
    const {requirement: req, reviewed, links, proposed, decisionStatus} = review;
    const fields = [
        ['Decision at checkpoint', decisionStatus], ['Repository', review.repositoryId],
        ['Workspace', review.workspaceId], ['Branch', review.branch], ['Git checkpoint', review.commit],
        ['Model revision', review.modelRevision], ['Requirement version', req.version], ['Text SHA-256', req.contentHash],
        ['Changed dependencies', review.changedDependencies.join(', ') || '—']
    ];
    const html = `<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Taxonomy architecture review</title>
<style>body{font:1rem/1.5 system-ui;margin:2em auto;max-width:52rem;padding:0 1em;overflow-wrap:anywhere}
dt{font-weight:bold}dd{margin:0 0 .4em}p{white-space:pre-wrap}code{font-size:.95em}</style>
<h1>${escape(req.projectKey)} / ${escape(req.requirementKey)} · ${escape(req.title)}</h1>
<p>${escape(req.text)}</p>
<dl>${fields.map(([key, value]) => `<dt>${key}</dt><dd>${escape(value)}</dd>`).join('\n')}</dl>
<h2>Proposed for discussion</h2>
${proposed.length ? '<ul>' + proposed.map(d => `<li>${escape(d.title)} · <code>${escape(d.id)}</code></li>`).join('') + '</ul>'
        : '<p>No additional model dependencies proposed.</p>'}
<h2>Recorded review</h2>
${reviewed ? `<p>Version ${escape(reviewed.version)} · ${escape(reviewed.status)} · ${escape(reviewed.occurredAt)}</p>
<p>${escape(reviewed.rationale)}</p>
<ul>${reviewed.dependencies.map(d => `<li><code>${escape(d.id)} · ${escape(d.hash)}</code></li>`).join('')}</ul>`
        : '<p>No review recorded.</p>'}
<p>Check freshness in Taxonomy before deciding. Feedback here leaves the model unchanged.</p>
<nav>${Object.entries(links).filter(([, url]) => url)
        .map(([key, url]) => `<a href="${escape(url)}" rel="noreferrer">${key}</a>`).join(' · ')}</nav></html>`;
    // The generic GitHub document is Markdown. Keep the payload parseable JSON
    // while escaping embedded markup, image references and mentions in strings.
    const json = JSON.stringify(review, null, 2).replace(/"(?:[^"\\]|\\.)*"/g,
        token => token.replace(/[<>&@\[\]`]/g, ch => '\\u' + ch.charCodeAt(0).toString(16).padStart(4, '0')));
    const prefix = artifactPrefix(json);
    const markdown = `Taxonomy review for [the issue](${links.issue}) · requirement version ${req.version} · ${decisionStatus}

Taxonomy Git checkpoint \`${review.commit}\` · model revision ${review.modelRevision}

Review \`${prefix}.html\` and \`${prefix}.json\` on the issue and verify freshness before accepting changes in Taxonomy.\n`;
    return {'review.json': json, 'review.html': html, 'pr.md': markdown};
}

function gh(args, input) {
    const env = {...process.env, GH_PROMPT_DISABLED: '1'};
    delete env.TAXONOMY_REVIEW_AUTHORIZATION;
    try {
        return execFileSync('gh', ['issue', 'artifact', ...args], {env, input, encoding: 'utf8',
            timeout: 60000, maxBuffer: 16 * 1024 * 1024, stdio: ['pipe', 'pipe', 'pipe']});
    } catch {
        throw new Error('gh issue artifact ' + args[0] + ' failed. Check CLI support, authentication and the issue before retrying.');
    }
}

function remote(issue, files, publish, invoke) {
    const prefix = artifactPrefix(files['review.json']);
    const artifacts = [['json', 'generic'], ['html', 'embedded_html']].map(([ext, type]) =>
        ({name: prefix + '.' + ext, type, body: files['review.' + ext]}));
    const missing = () => {
        const existing = JSON.parse(invoke(['list', issue, '--json', 'name,type,body']));
        return artifacts.filter(item => {
            const matches = existing.filter(other => other.name === item.name);
            if (matches.length === 0) return true;
            if (matches.length > 1 || matches[0].type !== item.type || matches[0].body !== item.body) {
                throw new Error('Ambiguous or altered GitHub artifact ' + item.name + '. No replacement attempted.');
            }
            return false;
        });
    };
    if (publish) {
        for (const {name, type, body} of missing()) {
            invoke(['create', issue, '--name', name, '--type', type, '--body-file', '-'], body);
        }
    }
    if (missing().length) throw new Error('Missing GitHub artifact. Check the issue for partial publication.');
    console.log('Verified both issue artifacts for ' + prefix);
}

export async function run([action, ...args], invoke = gh) {
    if (!['prepare', 'check', 'publish', 'verify-remote'].includes(action)) throw new Error(usage);
    const opts = options(args);
    const expected = action === 'prepare' ? null : JSON.parse(await readFile(join(opts.out, 'review.json'), 'utf8'));
    const review = await currentReview(opts, expected);
    const files = render(review);
    if (action === 'prepare') {
        await mkdir(opts.out, {mode: 0o700});
        for (const [file, body] of Object.entries(files)) {
            await writeFile(join(opts.out, file), body, {flag: 'wx', mode: 0o600});
        }
    } else {
        for (const [file, body] of Object.entries(files)) {
            if (await readFile(join(opts.out, file), 'utf8') !== body) {
                throw new Error('STALE or modified ' + file + '. Review a fresh export before publishing.');
            }
        }
        if (action !== 'check') {
            remote(opts.issue, files, action === 'publish', invoke);
            const latest = (await overview(opts)).context;
            if (latest.commit !== review.commit || latest.revision !== review.modelRevision) {
                throw new Error('STALE: workspace moved during GitHub access. Inspect the issue.');
            }
        }
    }
    console.log(action + ' OK · ' + review.commit + ' · model revision ' + review.modelRevision);
}

if (import.meta.main) run(process.argv.slice(2)).catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});

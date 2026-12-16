import {readFileSync} from 'node:fs';
import vm from 'node:vm';

// Public entry points come last, as in index.html and taxonomy-analysis-session.js.
// Keep URLs relative to static/js so browser and VM fixtures exercise the same modules.
export const scoringModules = Object.freeze([
    'core/taxonomy-score-state.js',
    'core/taxonomy-score-view.js',
    'core/taxonomy-analysis-log.js',
    'core/taxonomy-analysis-result.js',
    'core/taxonomy-analysis-execution.js',
    'core/taxonomy-assessment-reports.js',
    'core/taxonomy-assessment-relations.js',
    'core/taxonomy-assessment-view.js',
    'core/taxonomy-scoring.js'
]);

export const progressModules = Object.freeze([
    'core/taxonomy-progress-monitor.js',
    'core/taxonomy-progress-work.js',
    'core/taxonomy-progress-view.js',
    'core/taxonomy-analysis-progress.js'
]);

export const recoveryModules = Object.freeze([
    'core/taxonomy-score-state.js',
    'core/taxonomy-recovery-evidence.js',
    'core/taxonomy-recovery-plan.js',
    'core/taxonomy-recovery-presentation.js',
    'core/taxonomy-recovery-observer.js',
    'core/taxonomy-analysis-recovery.js'
]);

export const previewModules = Object.freeze([
    'core/taxonomy-preview-model.js',
    'shared/architecture-preview.js',
    'portfolio/candidate-review-evidence.js',
    'core/taxonomy-preview-query.js',
    'core/taxonomy-preview-review.js',
    'core/taxonomy-preview-refinement.js',
    'core/taxonomy-preview-view.js',
    'core/taxonomy-preview-workspace.js',
    'core/taxonomy-analysis-preview.js'
]);

export function readAnalysisModules(scripts) {
    const root = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
    return new Map(scripts.map(path => [path, readFileSync(new URL(path, root), 'utf8')]));
}

// Keep each script's filename and execution boundary for VM stack traces.
export function runAnalysisModules(modules, sandbox) {
    const context = vm.createContext(sandbox);
    for (const [filename, source] of modules) vm.runInContext(source, context, {filename});
}

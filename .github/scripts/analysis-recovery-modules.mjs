// Some VM fixtures evaluate a single recovery source, others load each file in order.
import { readAnalysisModules, recoveryModules } from './analysis-module-fixture.mjs';

export const recoveryScripts = readAnalysisModules(recoveryModules);
export const recoveryFiles = recoveryModules.map(path => path.replace(/^core\//, ''));
export const recoverySource = Array.from(recoveryScripts.values()).join('\n');

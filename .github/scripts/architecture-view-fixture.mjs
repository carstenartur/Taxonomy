import {scoringModules} from './analysis-module-fixture.mjs';
import path from 'node:path';

// Keep the optional graph separate so that the text-only fixtures really run without D3.
export const impactScripts = Object.freeze(['shared/impact-map-model.js', 'shared/relationship-evidence.js',
    'shared/taxonomy-impact-map.js']);
export const graphScripts = Object.freeze(['shared/architecture-diagram.js', ...impactScripts]);
export const scoringScripts = Object.freeze(['shared/architecture-projection.js', ...scoringModules]);

export async function loadViewScripts(page, resources, scripts) {
    for (const script of scripts) {
        await page.addScriptTag({path: path.join(resources, 'static/js', script)});
    }
}

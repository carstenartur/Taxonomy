import {readFileSync} from 'node:fs';
import {inventory} from './inventory.mjs';
import {review, coverage} from './review.mjs';

const path = new URL('../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json', import.meta.url);
const catalogue = JSON.parse(readFileSync(path, 'utf8'));
const result = inventory(catalogue);
if (result.problems.length || !result.directedEdges) process.exitCode = 1;
if (process.argv.length > 3) throw Error('Expected at most one selection file');
if (!process.exitCode && process.argv[2] === '--coverage') {
    result.paths = coverage(catalogue);
} else if (!process.exitCode && process.argv[2]) {
    const selection = JSON.parse(readFileSync(process.argv[2], 'utf8'));
    result.review = review(catalogue, selection);
}
console.log(JSON.stringify(result, null, 2));

import {readFileSync} from 'node:fs';
import {inventory} from './inventory.mjs';

const path = new URL('../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json', import.meta.url);
const result = inventory(JSON.parse(readFileSync(path, 'utf8')));
console.log(JSON.stringify(result, null, 2));
if (result.problems.length || !result.directedEdges) process.exitCode = 1;
